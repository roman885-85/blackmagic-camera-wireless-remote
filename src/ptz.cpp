#include "ptz.h"

#include <Preferences.h>

#include "config.h"
#include "fz.h"
#include "json_util.h"
#include "mem.h"
#include "motion.h"
#include "nrf24.h"
#include "ptz_protocol.h"

static SemaphoreHandle_t s_mx = nullptr;
static nrf::Radio s_radio;
static const PtzProtocol* s_proto = nullptr;
static String s_protoId;

static float s_pan = 0, s_tilt = 0, s_zoom = 0;
static uint32_t s_lastCmd = 0, s_lastSend = 0, s_lastProbe = 0;
static bool s_moving = false;
// «стоп» повторюється, доки пішли щонайменше stopRepeats пакетів і голова підтвердила STOP_ACKS з них, але не довше
// STOP_MAX_MS. До 05.12.2026 пакети «стоп» ішли всліпу: якщо їх з’їдала завада, голова могла їхати далі, а повторний
// «стоп» клієнта міст уже пропускав («залипання»).
static bool s_stopping = false;
static uint16_t s_stopSent = 0;
static uint8_t s_stopAcks = 0;
static uint32_t s_stopAt = 0;
static const uint8_t STOP_ACKS = 3;
static const uint32_t STOP_MAX_MS = 1500;
static uint32_t s_nDeadman = 0, s_nStopLost = 0, s_nStale = 0;   // лічильники для /api/diag
static uint32_t s_txOk = 0, s_txNoAck = 0, s_txFail = 0;
static char s_lastTx[48] = "";      // останній пакет текстом (char, не String: пакети йдуть кожні ~3 мс)
static uint32_t s_lensAt = 0, s_lensDead = 1000;                  // те саме для зуму й фокуса: їх веде своя рука (під час програми голови — теж)
static uint32_t s_deadman = 1000;     // «мертва рука» останнього джерела: HTTP — 1 с, BMPCC Link — 0,4 с      // номер останньої команди клієнта (seq) — старі, що спізнилися, не перебивають новіші

// ---- рух за програмою (побажання 01.12.2026: «программированное управление позицией — со скоростью, ускорением,
// плавностью… 10 банков памяти»; 23.12.2026: «программируемое движение головы не запоминает исходное положение… не
// соответствует заложенной программе»). Голова не повідомляє, де вона, тож міст рахує сам — за командами, які вона
// ПІДТВЕРДИЛА, і за заміряними швидкостями її ступенів (motion.h); програма на Mac, що бачить картинку камери, на ходу
// підказує, де голова насправді (ptzSee). Банки 1–10 (до 16 точок) — у NVS «ptzm», спільні для веба й програм; програму
// виконує сам міст — рівно, без залежності від Wi-Fi.
// До 23.12.2026 точки лежали в «ptzp»: їхні координати порахував старий, хибний розрахунок (усі ступені — рівні частки
// найбільшої швидкості), тож вони не переносяться; старий простір не чіпаємо — попередня прошивка знайде там усе своє.
static const int PBANKS = 10, PMAX = motion::Program::MAX;
static const uint32_t PTICK = 3;                                 // мс між кроками двигуна програм
static_assert(sizeof(motion::Point) == 16, "NVS");
static motion::Head s_head;
static motion::Program s_prog;
static uint32_t s_lastInt = 0, s_lastAck = 0, s_posSavedAt = 0, s_lastTick = 0, s_seenAt = 0, s_tabSaved = 0, s_tabAt = 0;
static bool s_posDirty = false, s_loop = false, s_eye = false;
static float s_posSaved[2] = {0, 0};
static uint8_t s_bankN[PBANKS];
static int8_t s_runBank = -1;
static const char* s_progErr = "";                               // чому програма спинилась сама: no_head / stuck
// Скільки мс минуло від позначки t. Позначку могли поставити ПІСЛЯ того, як у цьому проході задачі взято now: drive() і
// відправлення пакета пишуть millis() пізніше. Тоді беззнакова різниця «завертається» у 49 діб, і перевірки «давно не
// було» спрацьовували хибно. 24.12.2026 на живій голові: програма з переїздом, довшим за 3 с, зупинялась із «no_head»
// (голова при цьому відповідала), а «мертва рука» слала голові «стоп» ~20 разів на секунду посеред руху за програмою
// (лічильник deadman: 324 за хвилину перевірки; у попередній прошивці — 30 за добу).
// «З майбутнього» — лише позначка, новіша за now не більш ніж на 65 с; давніша за 25 діб лишається давньою (інакше міст,
// що місяць працював без голови, не помітив би, що вона вимкнена, — tools/motion/bridge_test.cpp, сценарій 10).
static inline uint32_t ago(uint32_t now, uint32_t t) { const uint32_t d = now - t; return d >= 0xFFFF0000u ? 0 : d; }

// ---- модуль зуму на об’єктив (побажання 01.12.2026: «зум с помощью nrf24 — цепляемый внешний модуль на объектив,
// пока его реально нет, но он в разработке»). Свій відкритий протокол — для того, хто робить модуль:
//   радіо — як у голови (той самий канал, швидкість, CRC, підтвердження, довжина пакета; для Zifon — канал 10,
//   250 кбіт/с, CRC 2 байти, 5 байт); адреса модуля — своя (за замовчуванням 42 5A 4F 4F 4D, «BZOOM»; налаштовується);
//   пакет: [0] 0xB2 — ознака, [1] команда: 1 — зум зі швидкістю, 0 — стоп, [2] швидкість int8 −100…+100 (плюс —
//   «довше», tele), [3] лічильник пакетів, [4] XOR байтів 0..3; поки зумують — пакет кожні 20 мс, «стоп» — 5 разів;
//   модуль має зупинитися сам, якщо 300 мс не було пакетів (обрив зв’язку).
static bool s_zoomOn = false;
static uint8_t s_zoomAddr[5] = {0x42, 0x5A, 0x4F, 0x4F, 0x4D};
static float s_zv = 0;                 // швидкість зуму −1..1
static uint8_t s_zStopLeft = 0, s_zSeq = 0;
static uint32_t s_zLastSend = 0, s_zOk = 0, s_zNoAck = 0;

struct RxItem { uint32_t seq, ms; uint8_t len; uint8_t d[32]; };
static RxItem s_rx[24];
static uint32_t s_rxSeq = 0;

// «Мертва рука»: без команд 1 с — стоп. Було 0,6 с: команди йдуть по HTTP раз на ~0,12 с, і пара затриманих Wi-Fi
// запитів зупиняла голову посеред руху (ривок). 1 с — запас на затримки, а голова без клієнта їде щонайбільше 1 с.
static const uint32_t DEADMAN_MS = 1000;

struct Lock {
  Lock() { xSemaphoreTake(s_mx, portMAX_DELAY); }
  ~Lock() { xSemaphoreGive(s_mx); }
};

static void hexAppend(String& s, const uint8_t* d, int n) {
  static const char* H = "0123456789abcdef";
  for (int i = 0; i < n; i++) { s += H[d[i] >> 4]; s += H[d[i] & 15]; }
}
static int hexParse(const String& in, uint8_t* out, int max) {
  int n = 0, hi = -1;
  for (size_t i = 0; i < in.length(); i++) {
    const char c = in[i];
    int v = c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1;
    if (v < 0) { if (c == ' ' || c == ':' || c == ',' || c == '-') continue; return -1; }
    if (hi < 0) hi = v; else { if (n >= max) return -1; out[n++] = (uint8_t)(hi << 4 | v); hi = -1; }
  }
  return hi < 0 ? n : -1;
}

static void countTx(nrf::Tx r, const uint8_t* d, uint8_t n) {
  if (r == nrf::Tx::Ok) { s_txOk++; s_lastAck = millis(); } else if (r == nrf::Tx::NoAck) s_txNoAck++; else s_txFail++;
  static const char* H = "0123456789abcdef";
  int k = 0;
  for (int i = 0; i < n && k < 40; i++) { s_lastTx[k++] = H[d[i] >> 4]; s_lastTx[k++] = H[d[i] & 15]; }
  snprintf(s_lastTx + k, sizeof(s_lastTx) - k, " %s", nrf::txName(r));
}
// seq — номер команди від клієнта (мс за його годинником, по модулю 10^9). Команда, що спізнилася (менший номер, ніж
// уже виконана), відкидається: інакше «рух», затриманий Wi-Fi, приходив ПІСЛЯ «стоп» і голова їхала знову («залипала»).
// Номери порівнюються лише в межах одного пристрою (src — його IP): годинники телефона й комп’ютера різні, і раніше
// «стоп» чи рух з одного пристрою міг відкидатися як «спізнілий» після команди з іншого (05.12.2026).
struct SeqSrc { uint32_t src, seq, seen; };
static SeqSrc s_seqs[4];
static bool staleSeq(uint32_t seq, uint32_t src) {
  if (!seq) return false;                                            // старі клієнти без номера — як раніше
  SeqSrc* e = nullptr;
  SeqSrc* oldest = &s_seqs[0];
  for (SeqSrc& x : s_seqs) {
    if (x.seen && x.src == src) { e = &x; break; }
    if (x.seen < oldest->seen) oldest = &x;
  }
  if (!e) { e = oldest; e->src = src; e->seq = 0; }
  e->seen = millis() | 1;
  if (e->seq && seq < e->seq && e->seq - seq < 600000) return true;  // спізнилася (до 10 хв різниці)
  e->seq = seq;
  return false;
}

static void sendZoom(float v) {
  const int8_t sp = (int8_t)constrain(lroundf(v * 100), -100, 100);
  uint8_t pk[5] = {0xB2, (uint8_t)(sp ? 1 : 0), (uint8_t)sp, s_zSeq++, 0};
  pk[4] = pk[0] ^ pk[1] ^ pk[2] ^ pk[3];
  const nrf::Tx r = nrf::sendTo(s_zoomAddr, pk, 5);
  if (r == nrf::Tx::Ok) s_zOk++; else if (r == nrf::Tx::NoAck) s_zNoAck++;
  s_zLastSend = millis();
}

// ---- блок FZ-1 — фокус і зум мотором на об’єктиві (focus-zoom-module/): протокол, пошук, налаштування й оновлення — fz.cpp.
// Тут — лише коли його пакет виходить в ефір і де зберігається його канал. Голова чутлива до пауз (> 3 мс — ривок), тож поки
// вона їде, пакет блока йде одразу за її пакетом і вміщується в паузу до наступного: ритм голови від блока не залежить.
// Є блок — зум іде йому (не модулю v1), фокус — лише йому.
static uint8_t s_fzCh = 82, s_fzRate = nrf::R1M, s_fzPwr = 4;
static void fzRadio() {
  fz::setAddr(s_zoomAddr);
  fz::setRadio(s_fzCh, s_fzRate, s_fzPwr, s_proto ? s_radio.ch : 10, s_proto ? s_radio.rate : (uint8_t)nrf::R250K, s_radio.power);
}

// Ритм пакетів голови під час руху — найдовша пауза й число довгих (/api/diag): видно, чи їй щось заважає.
static uint32_t s_gapAt = 0, s_gapMax = 0, s_gapLong = 0, s_gapN = 0, s_waitMax = 0, s_gapHist[8] = {0};     // s_waitMax — скільки задача чекала блокування, мкс
static bool s_gapRun = false;
static void countGap(uint32_t us) {
  static const uint16_t TO[7] = {4000, 5000, 6000, 8000, 12000, 20000, 30000};
  int i = 0;
  while (i < 7 && us > TO[i]) i++;
  s_gapHist[i]++;
}
static nrf::Tx sendMove(float p, float t, float z) {
  uint8_t pkt[32];
  const uint8_t n = s_proto->encode(p, t, z, pkt, sizeof(pkt));
  if (!n) return nrf::Tx::NotPresent;
  const uint32_t us = micros();
  if (s_gapRun) { const uint32_t g = us - s_gapAt; s_gapN++; if (g > s_gapMax) s_gapMax = g; if (g > 8000) s_gapLong++; countGap(g); }
  s_gapAt = us; s_gapRun = s_moving;
  // Крок — від початку пакета до початку наступного. До 2.2.20 лічили від кінця: виходило ~4 мс, а після повтору чи пакета без
  // відповіді — понад 8. Тепер рівно repeatMs, а запізнілий пакет іде одразу.
  s_lastSend = millis();
  const nrf::Tx r = nrf::send(pkt, n);
  countTx(r, pkt, n);
  return r;
}
static void stopSend() {
  if (sendMove(0, 0, 0) == nrf::Tx::Ok && s_stopAcks < 255) s_stopAcks++;
  if (++s_stopSent < s_proto->stopRepeats) return;
  if (s_radio.ack && s_stopAcks < STOP_ACKS && millis() - s_stopAt < STOP_MAX_MS) return;   // голова ще не підтвердила
  if (s_radio.ack && !s_stopAcks) { s_nStopLost++; Serial.println("[PTZ] stop not acknowledged by the head"); }
  s_stopping = false;
}
static void stopBegin() { s_stopping = true; s_stopSent = 0; s_stopAcks = 0; s_stopAt = millis(); stopSend(); }

// ---- налаштування (NVS "ptz")
static void loadSettings() {
  Preferences p;
  p.begin("ptz", false);                          // false — простір створюється, без помилки NOT_FOUND у журналі
  s_radio.ch = p.getUChar("ch", s_radio.ch);
  s_radio.rate = p.getUChar("rate", s_radio.rate);
  s_radio.power = p.getUChar("pwr", s_radio.power);
  s_radio.aw = p.getUChar("aw", s_radio.aw);
  if (p.isKey("addr")) p.getBytes("addr", s_radio.addr, 5);
  s_radio.payload = p.getUChar("pl", s_radio.payload);
  s_radio.crc = p.getUChar("crc", s_radio.crc);
  s_radio.ack = p.getBool("ack", s_radio.ack);
  s_radio.retries = p.getUChar("retr", s_radio.retries);
  s_protoId = p.isKey("proto") ? p.getString("proto", "") : String("");
  s_zoomOn = p.getBool("zon", false);
  if (p.isKey("zaddr")) p.getBytes("zaddr", s_zoomAddr, 5);
  s_fzCh = p.getUChar("fzch", s_fzCh);
  s_fzRate = p.getUChar("fzrate", s_fzRate);
  s_fzPwr = p.getUChar("fzpwr", s_fzPwr);
  if (s_fzPwr == 3 || s_fzPwr > 4) s_fzPwr = 4;        // до 2.2.18 найбільшою була 3
  p.end();
  s_proto = ptzProtocolById(s_protoId);
  if (s_proto && s_proto->radio) s_proto->radio(s_radio);
  fzRadio();
}
static void saveSettings() {
  Preferences p;
  p.begin("ptz", false);
  p.putUChar("ch", s_radio.ch); p.putUChar("rate", s_radio.rate); p.putUChar("pwr", s_radio.power); p.putUChar("aw", s_radio.aw);
  p.putBytes("addr", s_radio.addr, 5); p.putUChar("pl", s_radio.payload); p.putUChar("crc", s_radio.crc);
  p.putBool("ack", s_radio.ack); p.putUChar("retr", s_radio.retries); p.putString("proto", s_protoId);
  p.putBool("zon", s_zoomOn); p.putBytes("zaddr", s_zoomAddr, 5);
  p.putUChar("fzch", s_fzCh); p.putUChar("fzrate", s_fzRate); p.putUChar("fzpwr", s_fzPwr);
  p.end();
}

// ---- двигун програм (усе — під Lock)
// Ступінь, яку отримає голова (як у кодуванні Zifon: |v| ≤ 0,02 — стоп, інакше ceil(|v|·8)).
static int stepOf(float v) {
  const float a = fabsf(v);
  if (a <= 0.02f) return 0;
  const int k = constrain((int)ceilf(a * motion::STEPS - 0.01f), 1, motion::STEPS);
  return v < 0 ? -k : k;
}
static void drive(int pan, int tilt) {            // ступені від двигуна (як ptzMove, але без номера й «мертвої руки» клієнта)
  if (!s_proto || !nrf::present()) return;
  s_lastCmd = millis(); s_deadman = DEADMAN_MS;
  const float p = (float)pan / motion::STEPS, t = (float)tilt / motion::STEPS;
  if (pan || tilt) {
    const bool change = !s_moving || p != s_pan || t != s_tilt;
    s_pan = p; s_tilt = t; s_zoom = 0; s_moving = true; s_stopping = false;
    if (change) sendMove(p, t, 0);                // ступінь змінилась — одразу, не чекаючи такту
  } else if (s_moving) { s_pan = s_tilt = s_zoom = 0; s_moving = false; stopBegin(); }
}
static bool loadBank(int b, motion::Point* pts, uint8_t& n) {
  n = 0;
  Preferences p;
  if (!p.begin("ptzm", true)) return false;
  char k[4] = {'b', (char)('0' + b), 0};
  const size_t len = p.isKey(k) ? p.getBytesLength(k) : 0;
  if (len && len <= sizeof(motion::Point) * PMAX && len % sizeof(motion::Point) == 0) { p.getBytes(k, pts, len); n = (uint8_t)(len / sizeof(motion::Point)); }
  p.end();
  return true;
}
static void saveBank(int b, const motion::Point* pts, uint8_t n) {
  Preferences p;
  p.begin("ptzm", false);
  char k[4] = {'b', (char)('0' + b), 0};
  if (n) p.putBytes(k, pts, n * sizeof(motion::Point)); else if (p.isKey(k)) p.remove(k);
  p.end();
  s_bankN[b] = n;
}
static void saveTable() {                         // швидкості ступенів: уточнені за картинкою або калібруванням
  float v[2][2][motion::STEPS];
  { Lock l; for (int a = 0; a < 2; a++) memcpy(v[a], s_head.ax[a].v, sizeof v[a]); s_tabSaved = s_head.taught; }
  Preferences p; p.begin("ptzm", false); p.putBytes("tab1", v, sizeof v); p.end();
  s_tabAt = millis();
}
// Доведення руху, які не входять у таблицю швидкостей: код стоячої осі (ptz_protocol.cpp) і «сповзання» осі, що стала, поки
// друга ще їде (motion::Axis::creep). −1 — заводське значення. Заводське скидання швидкостей (cal?reset=1) їх не чіпає.
static float s_creep[2] = {-1, -1};
static void applyTune() { for (int a = 0; a < 2; a++) s_head.ax[a].creep = s_creep[a] >= 0 ? s_creep[a] : motion::factory(a).creep; }
static void loadMotion() {
  Preferences p;
  p.begin("ptzm", false);
  s_loop = p.getBool("loop", false);
  ptzYtIdle(p.getBool("idle1", false));
  s_creep[0] = p.getFloat("crP", -1); s_creep[1] = p.getFloat("crT", -1);
  for (int a = 0; a < 2; a++) if (!(s_creep[a] >= 0 && s_creep[a] <= 3)) s_creep[a] = -1;      // NaN чи сміття — заводське
  applyTune();
  s_posSaved[0] = p.getFloat("posP", 0); s_posSaved[1] = p.getFloat("posT", 0);
  s_head.put(s_posSaved[0], s_posSaved[1]);
  float v[2][2][motion::STEPS];
  if (p.isKey("tab1") && p.getBytesLength("tab1") == sizeof v) {
    p.getBytes("tab1", v, sizeof v);
    bool ok = true;                               // зіпсований запис — лишаються заводські
    for (int a = 0; a < 2; a++) for (int d = 0; d < 2; d++) for (int i = 0; i < motion::STEPS; i++) ok = ok && v[a][d][i] > 0.05f && v[a][d][i] < 400;
    if (ok) for (int a = 0; a < 2; a++) memcpy(s_head.ax[a].v, v[a], sizeof v[a]);
  }
  for (int b = 0; b < PBANKS; b++) { char k[4] = {'b', (char)('0' + b), 0}; s_bankN[b] = p.isKey(k) ? (uint8_t)(p.getBytesLength(k) / sizeof(motion::Point)) : 0; }
  p.end();
}
static void progEnd(const char* err = "") { s_prog.stop(); s_runBank = -1; s_progErr = err; s_posDirty = true; }
static void progTick(uint32_t now) {
  if (s_runBank < 0 || now - s_lastTick < PTICK) return;
  s_lastTick = now;
  if (!nrf::present()) { progEnd("no_head"); return; }
  int out[2];
  const bool on = s_prog.tick(s_head, now, s_loop, out);
  drive(out[0], out[1]);
  if (!on) { progEnd(s_prog.stuck() ? "stuck" : ""); return; }
  // голова 3 с не підтверджує жодної команди: вимкнена чи далеко — чекати далі немає чого
  if (s_moving && s_radio.ack && ago(now, s_lastAck) > 3000 && s_prog.sinceStart(now) > 3000) { drive(0, 0); progEnd("no_head"); }
}


// ---- задача: повтор команди під час руху, «стоп», автозупинка, прийом, підключення модуля «на ходу»
static void ptzTask(void*) {
  for (;;) {
    {
      const uint32_t asked = micros();
      Lock l;
      if (s_moving) { const uint32_t w = micros() - asked; if (w > s_waitMax) s_waitMax = w; }
      const uint32_t now = millis();
      // оцінка положення: лише поки голова підтверджує пакети (якщо підтвердження ввімкнено) — вимкнена голова не «їде»
      if (s_lastInt) {
        const bool hears = s_moving && s_proto && (!s_radio.ack || ago(now, s_lastAck) < 60);
        s_head.feed(hears ? stepOf(s_pan) : 0, hears ? stepOf(s_tilt) : 0, fminf((now - s_lastInt) / 1000.0f, 0.1f));
      }
      if (s_moving) s_posSavedAt = now;
      s_lastInt = now;
      progTick(now);
      bool sent = false;                                      // щойно пішов пакет голови
      if (!s_moving) s_gapRun = false;
      if (!nrf::present()) {
        s_stopping = false;
        if (now - s_lastProbe > 3000) { s_lastProbe = now; if (nrf::recheck()) { nrf::configure(s_radio); Serial.println("[PTZ] nRF24 found"); } }
      } else if (s_proto) {
        if (s_moving && ago(now, s_lastCmd) > s_deadman) {             // клієнт замовк — зупиняємо
          s_pan = s_tilt = s_zoom = 0; s_moving = false; s_nDeadman++;
          Serial.println("[PTZ] no commands — stop");
          stopBegin();
        }
        if (s_moving && millis() - s_lastSend >= s_proto->repeatMs) { sendMove(s_pan, s_tilt, s_zoom); sent = true; }
        else if (!s_moving && s_stopping && millis() - s_lastSend >= s_proto->repeatMs) { stopSend(); sent = true; }
      } else s_stopping = false;
      if (nrf::present()) {                                   // FZ-1: рух кожні 20 мс, «стоп», точка, налаштування, стан
        if (!fz::idle() && ago(now, s_lensAt) > s_lensDead) { fz::speed(0, 0); fz::speed(1, 0); }
        const bool head = s_moving || s_stopping;
        if (!head || sent) fz::task(millis(), head, nrf::listening());
      }
      if (nrf::present() && s_zoomOn && !fz::state().present) {   // модуль зуму v1: пакет кожні 20 мс, «стоп» ×5, «мертва рука»
        if (s_zv != 0 && ago(now, s_lensAt) > s_lensDead) { s_zv = 0; s_zStopLeft = 5; }
        if (s_zv != 0 && now - s_zLastSend >= 20) sendZoom(s_zv);
        else if (s_zv == 0 && s_zStopLeft && now - s_zLastSend >= 20) { sendZoom(0); s_zStopLeft--; }
      }
      if (nrf::listening()) {
        // Не більше 3 кадрів за прохід (FIFO модуля — 3): з адресою-приманкою й без CRC кадри йдуть безперервно, і
        // цикл «поки FIFO не порожній» міг не скінчитися — задача тримала б блокування, а всі /api/ptz* чекали б вічно
        // (01.12.2026 міст після такого приймання перестав відповідати, і його довелося перезапускати).
        uint8_t buf[32];
        int n;
        for (int k = 0; k < 3 && (n = nrf::receive(buf, sizeof(buf))) >= 0; k++) {
          RxItem& it = s_rx[s_rxSeq % 24];
          it.seq = ++s_rxSeq; it.ms = now; it.len = (uint8_t)n; memcpy(it.d, buf, min(n, 32));
        }
      }
    }
    // положення — у NVS, коли голова постояла 3 с (запис у флеш — поза блокуванням, рідко)
    if (s_posDirty && !s_moving && s_runBank < 0 && millis() - s_posSavedAt > 3000) {
      float pp, tt; { Lock l; pp = s_head.pos(0); tt = s_head.pos(1); s_posDirty = false; }
      // картинка уточнює положення 8 разів на секунду й у спокої — писати лише коли воно справді інше (ресурс флешу)
      if (fabsf(pp - s_posSaved[0]) > 0.1f || fabsf(tt - s_posSaved[1]) > 0.1f) {
        Preferences p; p.begin("ptzm", false); p.putFloat("posP", pp); p.putFloat("posT", tt); p.end();
        s_posSaved[0] = pp; s_posSaved[1] = tt; s_posSavedAt = millis();
      }
      // швидкості, уточнені за картинкою, — теж, але не частіше разу на 10 хв (ресурс флешу)
      if (s_head.taught - s_tabSaved >= 10 && (!s_tabAt || millis() - s_tabAt > 600000)) saveTable();
    }
    // мінімум вільної купи з останнього скидання (/api/diag?reset=1) — дешевий замір раз на 5 мс для пошуку провалів
    const uint32_t fh = dramFree();                 // звичайна пам’ять (mem.h)
    if (fh < g_heapLow) g_heapLow = fh;
    // Під час руху (і поки шлемо «стоп») — прокидаємося щомілісекунди: пакети мають іти рівно, кожні repeatMs
    // (оригінальний пульт шле безперервно; пауза > 3 мс — і голова смикається). У спокої — раз на 5 мс.
    vTaskDelay((s_moving || s_stopping || fz::updating() || fz::airBusy()) ? 1 : pdMS_TO_TICKS(5));
  }
}

volatile uint32_t g_heapLow = UINT32_MAX;

void ptzBegin() {
  s_mx = xSemaphoreCreateMutex();
  loadSettings();
  loadMotion();
  const bool ok = nrf::begin(PIN_NRF_SCK, PIN_NRF_MOSI, PIN_NRF_MISO, PIN_NRF_CSN, PIN_NRF_CE, PIN_NRF_IRQ);
  if (ok) nrf::configure(s_radio);
  s_lastProbe = millis();
  Serial.printf("[PTZ] nRF24 %s, protocol: %s\n", ok ? "found" : "not connected", s_proto ? s_proto->name : "not set yet");
  // Ядро 1, пріоритет 4: на ядрі 0 з пріоритетом 1 задачу перебивали Wi-Fi і Bluetooth — пакети йшли з паузами й голова
  // смикалася. Вище за екран і loop() (1), за веб-сервер і BMPCC Link (3); чекаючи підтвердження, задача спить (nrf::send).
  // стек: за заміром 02.12.2026 використано ~0,7 КБ із 4 (+ запис положення в NVS ~1–1,5 КБ) — 3 КБ
  xTaskCreatePinnedToCore(ptzTask, "ptz", 3072, nullptr, 4, nullptr, 1);
}

bool ptzPresent() { return nrf::present(); }
bool ptzReady() { return nrf::present() && s_proto && s_proto->encode; }

// Зум веде сама голова (протокол уміє) — тоді «лише об’єктив» стосується і її.
static uint8_t whom(uint8_t what) {
  what &= PTZ_ALL;
  return !what || (what == PTZ_LENS && s_proto && s_proto->hasZoom && !s_zoomOn && !fz::state().present) ? (uint8_t)PTZ_ALL : what;
}

const char* ptzMove(float pan, float tilt, float zoom, uint32_t seq, uint16_t deadmanMs, uint32_t src, float focus, uint8_t what) {
  Lock l;
  if (staleSeq(seq, src)) { s_nStale++; return "stale"; }
  what = whom(what);
  const uint32_t dm = deadmanMs ? deadmanMs : DEADMAN_MS;
  if (what & PTZ_HEAD) s_deadman = dm;
  if (!nrf::present()) return "no_module";
  if (what & PTZ_LENS) {
    if (fz::state().present) {                      // блок FZ-1: зум і фокус — йому (надішле задача — одразу за пакетом голови)
      if (fz::usable()) { fz::speed(0, zoom); fz::speed(1, focus); }
      s_lensAt = millis(); s_lensDead = dm;
      zoom = 0;
    } else if (s_zoomOn && s_proto && s_proto->encode) {    // зум — модулю v1 на об’єктиві
      const float zv = fabsf(zoom) > 0.02f ? constrain(zoom, -1.0f, 1.0f) : 0;
      if (zv != 0 && s_zv == 0) { s_zv = zv; sendZoom(zv); } else if (zv == 0 && s_zv != 0) { s_zv = 0; s_zStopLeft = 5; sendZoom(0); } else s_zv = zv;
      s_lensAt = millis(); s_lensDead = dm;
      zoom = 0;
    }
  } else zoom = 0;
  if (!(what & PTZ_HEAD)) return s_proto && s_proto->encode ? "" : fz::state().present ? "" : "no_protocol";
  if (!s_proto || !s_proto->encode) return fz::state().present && fabsf(pan) <= 0.01f && fabsf(tilt) <= 0.01f ? "" : "no_protocol";
  pan = constrain(pan, -1.0f, 1.0f); tilt = constrain(tilt, -1.0f, 1.0f); zoom = s_proto->hasZoom ? constrain(zoom, -1.0f, 1.0f) : 0;
  const bool move = fabsf(pan) > 0.01f || fabsf(tilt) > 0.01f || fabsf(zoom) > 0.01f;
  // Програма веде голову, а клієнт стоїть (старі програми під час зуму шлють «0, 0»): це не «стоп» — голову не чіпаємо. До 28.12.2026
  // кожна така команда гальмувала голову посеред ходу, і програма тут же рушала знову — ривок.
  if (!move && s_runBank >= 0) return "";
  if (move && s_runBank >= 0) progEnd();            // рука перебиває програму
  if (move) s_posDirty = true;
  s_lastCmd = millis();
  if (move) {
    const bool start = !s_moving;
    s_pan = pan; s_tilt = tilt; s_zoom = zoom; s_moving = true; s_stopping = false;
    if (start) sendMove(pan, tilt, zoom);         // перший пакет — одразу
  } else if (s_moving) {
    s_pan = s_tilt = s_zoom = 0; s_moving = false;
    stopBegin();
  }
  return "";
}

bool ptzStop(uint32_t seq, uint32_t src, uint8_t what) {
  Lock l;
  if (staleSeq(seq, src)) { s_nStale++; return false; }
  what = whom(what);
  if (what & PTZ_LENS) {
    if (s_zv != 0) { s_zv = 0; s_zStopLeft = 5; if (nrf::present()) sendZoom(0); }
    // Відпустили кільця (who=lens): зупиняються лише ті, що їдуть від руки, — рух «у положення» триває. «Стоп» (усе) — і його.
    for (int i = 0; i < 2; i++) { if (what == PTZ_ALL) fz::rest(i); else fz::speed(i, 0); }
  }
  if (!(what & PTZ_HEAD)) return true;
  if (s_runBank >= 0) progEnd();
  // «стоп» шлемо й тоді, коли міст уже вважає голову нерухомою: попередній «стоп» міг не дійти. Поки він ще
  // повторюється, наступний запит нового не починає.
  s_pan = s_tilt = s_zoom = 0; s_moving = false;
  if (!s_stopping && s_proto && s_proto->encode && nrf::present()) stopBegin();
  return true;
}

const char* ptzLens(int axis, float pos, float speed, int smooth) {
  Lock l;
  if (!nrf::present()) return "no_module";
  if (!fz::state().present) return "no_unit";
  if (axis < 0) { fz::stop(); return ""; }
  return fz::go(axis, pos, speed, smooth);
}
// Одна вісь (0 — зум, 1 — фокус): зупинити плавно, друга їде далі.
const char* ptzLensRest(int axis) {
  Lock l;
  if (!nrf::present()) return "no_module";
  if (axis < 0 || axis > 1) return "axis";
  fz::rest(axis);
  return "";
}
const char* ptzLensSet(uint8_t key, uint16_t value) { Lock l; return nrf::present() ? fz::set(key, value) : "no_module"; }
void ptzFzJson(char* out, int cap) { fz::Live v; { Lock l; fz::snap(v); } fz::json(v, out, cap); }
const char* ptzAirPoints(const char* c, int packets) {
  fz::Point* p = (fz::Point*)calloc(fz::AIR_POINTS, sizeof(fz::Point));
  if (!p) return "busy";
  int n = 0; bool good = true;
  while (*c && good) {
    int v[4], i = 0;
    for (; i < 4 && isdigit((unsigned char)*c); i++) { v[i] = (int)strtoul(c, (char**)&c, 10); if (i < 3 && *c == '.') c++; }
    good = i == 4 && n < fz::AIR_POINTS && v[0] <= 125 && v[1] <= 2 && v[2] <= 4 && v[3] <= 4 && (!*c || *c == ';');
    if (good) { p[n].ch = (uint8_t)v[0]; p[n].rate = (uint8_t)v[1]; p[n].mine = (uint8_t)v[2]; p[n].its = (uint8_t)v[3]; n++; if (*c) c++; }
  }
  const char* e = "points";
  if (good && n) { Lock l; e = !nrf::present() ? "no_module" : s_moving || s_stopping || s_runBank >= 0 ? "moving" : fz::airStart(p, n, packets); }
  free(p);
  return e;
}
const char* ptzAirBeacon(bool unit, int power, int ms) {
  Lock l;
  return !nrf::present() ? "no_module" : s_moving || s_stopping || s_runBank >= 0 ? "moving" : fz::airBeacon(unit, (uint8_t)constrain(power, 0, 4), ms / 100);
}
void ptzAirJson(char* out, int cap) { Lock l; fz::airJson(out, cap); }
bool ptzBusy() { return s_moving || s_stopping || s_runBank >= 0; }
const char* ptzLensUpdate(bool start) {
  Lock l;
  if (!start) { fz::updCancel(); return ""; }
  if (!nrf::present()) return "no_module";
  return s_moving || s_runBank >= 0 ? "moving" : fz::updStart();
}

String ptzDiagJson(bool reset) {
  char b[400];
  int n = snprintf(b, sizeof b, "{\"deadman\":%lu,\"stopLost\":%lu,\"stale\":%lu,\"gaps\":%lu,\"gapMax\":%.1f,\"gapLong\":%lu,\"lockMax\":%.1f", (unsigned long)s_nDeadman, (unsigned long)s_nStopLost,
           (unsigned long)s_nStale, (unsigned long)s_gapN, s_gapMax / 1000.0f, (unsigned long)s_gapLong, s_waitMax / 1000.0f);
  // again — команди, що дійшли лише з повтору; hist — скільки пауз до 4, 5, 6, 8, 12, 20, 30 мс і довших
  n += snprintf(b + n, sizeof b - n, ",\"again\":%lu,\"hist\":[", (unsigned long)nrf::again());
  for (int i = 0; i < 8; i++) n += snprintf(b + n, sizeof b - n, i ? ",%lu" : "%lu", (unsigned long)s_gapHist[i]);
  snprintf(b + n, sizeof b - n, "]}");
  if (reset) { s_gapN = s_gapMax = s_gapLong = s_waitMax = 0; memset(s_gapHist, 0, sizeof s_gapHist); }
  return b;
}

const char* ptzSendRaw(const uint8_t* data, uint8_t len) {
  Lock l;
  const nrf::Tx r = nrf::send(data, len);
  if (r != nrf::Tx::NotPresent) countTx(r, data, len);
  return nrf::txName(r);
}

void ptzListen(bool on) { Lock l; nrf::listen(on); }

String ptzConfigure(const std::function<String(const char*)>& arg, const std::function<bool(const char*)>& has) {
  Lock l;
  nrf::Radio r = s_radio;
  if (has("ch")) { const int v = arg("ch").toInt(); if (v < 0 || v > 125) return "ch: 0..125"; r.ch = (uint8_t)v; }
  if (has("rate")) {
    const String v = arg("rate");
    if (v == "1M" || v == "0") r.rate = nrf::R1M; else if (v == "2M" || v == "1") r.rate = nrf::R2M; else if (v == "250k" || v == "250K" || v == "2") r.rate = nrf::R250K;
    else return "rate: 250k / 1M / 2M";
  }
  if (has("pwr")) { const int v = arg("pwr").toInt(); if (v < 0 || v > 3) return "pwr: 0..3"; r.power = (uint8_t)v; }
  if (has("addr")) {
    uint8_t a[5]; const int n = hexParse(arg("addr"), a, 5);
    if (n < 2 || n > 5) return "addr: 2..5 bytes hex";      // 2 байти — лише для пошуку чужих пакетів (приманка 00AA/0055)
    r.aw = (uint8_t)n; memset(r.addr, 0, 5); memcpy(r.addr, a, n);
  }
  if (has("payload")) { const int v = arg("payload").toInt(); if (v < 0 || v > 32) return "payload: 0 (dynamic) or 1..32"; r.payload = (uint8_t)v; }
  if (has("crc")) { const int v = arg("crc").toInt(); if (v < 0 || v > 2) return "crc: 0..2"; r.crc = (uint8_t)v; }
  if (has("ack")) r.ack = arg("ack") == "1" || arg("ack") == "true";
  if (has("retries")) r.retries = (uint8_t)constrain(arg("retries").toInt(), 0, 15);
  if (has("zoom")) s_zoomOn = arg("zoom") == "1" || arg("zoom") == "true";
  if (has("zaddr")) { uint8_t a[5]; if (hexParse(arg("zaddr"), a, 5) != 5) return "zaddr: 5 bytes hex"; memcpy(s_zoomAddr, a, 5); }
  if (has("fzch")) { const int v = arg("fzch").toInt(); if (v < 0 || v > 125) return "fzch: 0..125"; s_fzCh = (uint8_t)v; }
  if (has("fzrate")) { const String v = arg("fzrate"); s_fzRate = v == "250k" ? nrf::R250K : v == "2M" ? nrf::R2M : nrf::R1M; }
  if (has("fzpwr")) { const int v = arg("fzpwr").toInt(); if (v < 0 || v > 4) return "fzpwr: 0..4"; s_fzPwr = (uint8_t)v; }
  if (has("proto")) {
    const String id = arg("proto");
    const PtzProtocol* pr = id.length() ? ptzProtocolById(id) : nullptr;
    if (id.length() && !pr) return "proto: unknown";
    s_protoId = id; s_proto = pr;
    if (pr && pr->radio) pr->radio(r);
  }
  s_radio = r;
  fzRadio();
  if (!has("save") || arg("save") != "0") saveSettings();     // save=0 — пробні налаштування (пошук пакетів) не зберігати
  nrf::configure(s_radio);
  return "";
}

// Числа знімаємо під блокуванням (мить), текст складаємо вже без нього: він займає до десятка мілісекунд, а голові потрібен пакет кожні 3
struct Look {
  nrf::Radio radio; const PtzProtocol* proto; fz::Live fz; const char* err;
  float pos[2], cal[2], creep[2], odo[2], speed[2][motion::STEPS], left;
  uint32_t taught, seen, now; int bank, at, count, tries; uint8_t phase, bankN[PBANKS];
};
static void look(Look& v) {
  v.radio = s_radio; v.proto = s_proto; fz::snap(v.fz); v.err = s_progErr; v.now = millis();
  for (int a = 0; a < 2; a++) {
    v.pos[a] = s_head.pos(a); v.cal[a] = s_head.maxSpeed(a); v.creep[a] = s_head.ax[a].creep; v.odo[a] = s_head.odo(a);
    for (int i = 0; i < motion::STEPS; i++) v.speed[a][i] = (s_head.ax[a].v[0][i] + s_head.ax[a].v[1][i]) / 2;
  }
  v.taught = s_head.taught; v.seen = s_seenAt; v.bank = s_runBank;
  v.at = s_prog.at(); v.count = s_prog.count(); v.tries = s_prog.tries(); v.phase = s_prog.phase(); v.left = s_runBank >= 0 ? s_prog.left(v.now) : 0;
  memcpy(v.bankN, s_bankN, sizeof v.bankN);
}
String ptzStatusJson() {
  Look v;
  { Lock l; look(v); }
  static const char* RATES[] = {"1M", "2M", "250k"};
  String s;
  s.reserve(2300);
  s += "{\"present\":"; s += nrf::present() ? "true" : "false";
  s += ",\"ready\":"; s += (nrf::present() && v.proto && v.proto->encode) ? "true" : "false";
  s += ",\"protocol\":";
  if (v.proto) { s += "{\"id\":"; jsonEscapeAppend(s, v.proto->id); s += ",\"name\":"; jsonEscapeAppend(s, v.proto->name); s += ",\"zoom\":"; s += (v.proto->hasZoom || s_zoomOn || v.fz.s.present) ? "true" : "false"; s += '}'; }
  else s += "null";
  int n = 0;
  const PtzProtocol* all = ptzProtocols(n);
  s += ",\"protocols\":[";
  for (int i = 0; i < n; i++) { if (i) s += ','; s += "{\"id\":"; jsonEscapeAppend(s, all[i].id); s += ",\"name\":"; jsonEscapeAppend(s, all[i].name); s += '}'; }
  s += "],\"radio\":{\"ch\":"; s += v.radio.ch;
  s += ",\"rate\":\""; s += RATES[v.radio.rate % 3]; s += '"';
  s += ",\"pwr\":"; s += v.radio.power;
  s += ",\"addr\":\""; hexAppend(s, v.radio.addr, v.radio.aw); s += '"';
  s += ",\"payload\":"; s += v.radio.payload;
  s += ",\"crc\":"; s += v.radio.crc;
  s += ",\"ack\":"; s += v.radio.ack ? "true" : "false";
  s += ",\"retries\":"; s += v.radio.retries;
  s += "},\"move\":{\"pan\":"; s += String(s_pan, 2); s += ",\"tilt\":"; s += String(s_tilt, 2); s += ",\"zoom\":"; s += String(s_zoom, 2);
  s += ",\"active\":"; s += s_moving ? "true" : "false";
  s += "},\"tx\":{\"ok\":"; s += s_txOk; s += ",\"noack\":"; s += s_txNoAck; s += ",\"fail\":"; s += s_txFail;
  s += ",\"last\":"; jsonEscapeAppend(s, s_lastTx);
  s += "},\"listen\":"; s += nrf::listening() ? "true" : "false";
  s += ",\"rxSeq\":"; s += s_rxSeq;
  s += ",\"wiring\":{\"mosi\":" + String(PIN_NRF_MOSI) + ",\"miso\":" + String(PIN_NRF_MISO) + ",\"sck\":" + String(PIN_NRF_SCK) +
       ",\"csn\":" + String(PIN_NRF_CSN) + ",\"ce\":" + String(PIN_NRF_CE) + ",\"irq\":" + String(PIN_NRF_IRQ) + "}";
  s += ",\"deadmanMs\":"; s += DEADMAN_MS;
  s += ",\"zoomDev\":{\"on\":"; s += s_zoomOn ? "true" : "false"; s += ",\"addr\":\""; hexAppend(s, s_zoomAddr, 5);
  s += "\",\"v\":"; s += String(s_zv, 2); s += ",\"ok\":"; s += s_zOk; s += ",\"noack\":"; s += s_zNoAck; s += '}';
  s += ",\"fz\":";
  if (char* b = (char*)malloc(1400)) { fz::json(v.fz, b, 1400); s += b; free(b); } else s += "null";
  s += ",\"fzRadio\":{\"ch\":"; s += s_fzCh; s += ",\"rate\":\""; s += RATES[s_fzRate % 3]; s += "\",\"pwr\":"; s += s_fzPwr; s += "}";
  static const char* PHASES[] = {"idle", "move", "settle", "align", "hold"};
  const bool run = v.bank >= 0;
  s += ",\"pos\":["; s += String(v.pos[0], 2); s += ','; s += String(v.pos[1], 2);
  s += "],\"cal\":["; s += String(v.cal[0], 2); s += ','; s += String(v.cal[1], 2);
  // motion — новий двигун (23.12.2026): за цим полем програми бачать, що міст розуміє see / pos / time / eye;
  // seen — скільки мс тому картинка востаннє уточнила положення (−1 — після запуску моста ще ні разу)
  s += "],\"motion\":{\"v\":2,\"seen\":"; if (v.seen) s += v.now - v.seen; else s += "-1"; s += ",\"taught\":"; s += v.taught;
  s += ",\"idle\":"; s += ptzYtIdle() ? 1 : 0;
  s += ",\"creep\":["; s += String(v.creep[0], 2); s += ','; s += String(v.creep[1], 2); s += ']';
  s += ",\"odo\":["; s += String(v.odo[0], 2); s += ','; s += String(v.odo[1], 2); s += ']';
  s += ",\"speed\":[";
  for (int a = 0; a < 2; a++) { if (a) s += ','; s += '['; for (int i = 0; i < motion::STEPS; i++) { if (i) s += ','; s += String(v.speed[a][i], 2); } s += ']'; }
  s += "]},\"prog\":{\"bank\":"; s += v.bank; s += ",\"step\":"; s += run ? v.at : -1; s += ",\"n\":"; s += v.count;
  s += ",\"phase\":\""; s += PHASES[run ? v.phase : 0]; s += "\",\"left\":"; s += String(v.left, 1);
  // link — пуск і «стоп» можна й каналом Link ('K' 4 і 5, link.cpp): програма дізнається про це звідси
  s += ",\"tries\":"; s += v.tries; s += ",\"eye\":"; s += run && s_eye ? "true" : "false"; s += ",\"err\":\""; s += v.err;
  s += "\",\"link\":1,\"loop\":"; s += s_loop ? "true" : "false"; s += ",\"banks\":[";
  for (int b = 0; b < PBANKS; b++) { if (b) s += ','; s += v.bankN[b]; }
  s += "]}";
  s += '}';
  return s;
}

String ptzRxJson(uint32_t since) {
  Lock l;
  String s = "{\"seq\":" + String(s_rxSeq) + ",\"items\":[";
  bool first = true;
  const uint32_t from = s_rxSeq > 24 ? s_rxSeq - 24 : 0;
  for (uint32_t q = max(from, since) + 1; q <= s_rxSeq; q++) {
    const RxItem& it = s_rx[(q - 1) % 24];
    if (it.seq != q) continue;
    if (!first) s += ',';
    first = false;
    s += '['; s += it.seq; s += ','; s += it.ms; s += ",\""; hexAppend(s, it.d, it.len); s += "\"]";
  }
  s += "]}";
  return s;
}

String ptzScanJson(int sweeps) {
  Lock l;
  uint8_t c[126];
  nrf::scan(c, constrain(sweeps, 1, 10));     // з CE на 3,3 В один прохід ≈ 0,25 с
  String s = "{\"present\":"; s += nrf::present() ? "true" : "false";
  s += ",\"sweeps\":"; s += constrain(sweeps, 1, 10); s += ",\"counts\":[";
  for (int i = 0; i < 126; i++) { if (i) s += ','; s += c[i]; }
  s += "]}";
  return s;
}

// ---- банки й програма (API)
String ptzBankJson(int b) {
  if (b < 0 || b >= PBANKS) return "{\"ok\":false,\"error\":\"bank: 0..9\"}";
  motion::Point pts[PMAX]; uint8_t n = 0;
  float eta[PMAX];
  {
    Lock l;
    loadBank(b, pts, n);
    // скільки секунд їхати до точки від попередньої (до першої — від останньої: так вона повертається в повторі)
    for (int i = 0; i < n; i++) { const motion::Point& f = pts[i ? i - 1 : n - 1]; eta[i] = n > 1 ? motion::estimate(s_head, f.pan, f.tilt, pts[i]) : 0; }
  }
  String s;
  s.reserve(60 + n * 48);
  s = "{\"bank\":"; s += b; s += ",\"points\":[";
  for (int i = 0; i < n; i++) {
    if (i) s += ',';
    s += '['; s += String(pts[i].pan, 2); s += ','; s += String(pts[i].tilt, 2); s += ','; s += pts[i].speed; s += ',';
    s += String(pts[i].accel10 / 10.0f, 1); s += ','; s += pts[i].smooth; s += ','; s += String(pts[i].hold10 / 10.0f, 1); s += ',';
    s += String(pts[i].time10 / 10.0f, 1); s += ']';
  }
  s += "],\"eta\":[";
  for (int i = 0; i < n; i++) { if (i) s += ','; s += String(eta[i], 1); }
  s += "]}";
  return s;
}

// Дії з точками: add (нова точка тут або з pan/tilt; параметри — як в останньої; i — вставити перед точкою i), here
// (точку i — сюди), del, up, down, clear, set (speed / accel / smooth / hold / time / pan / tilt). "" або опис помилки.
String ptzPointOp(int b, const String& op, int i, const std::function<String(const char*)>& arg, const std::function<bool(const char*)>& has) {
  if (b < 0 || b >= PBANKS) return "bank: 0..9";
  Lock l;
  motion::Point pts[PMAX]; uint8_t n = 0;
  loadBank(b, pts, n);
  if (s_runBank == b) { drive(0, 0); progEnd(); }                       // редагують банк, що йде, — стоп
  auto params = [&](motion::Point& p) {
    if (has("speed")) p.speed = (uint8_t)constrain(arg("speed").toInt(), 10, 100);
    if (has("accel")) p.accel10 = (uint8_t)constrain(lroundf(arg("accel").toFloat() * 10), 0, 100);
    if (has("smooth")) p.smooth = (uint8_t)constrain(arg("smooth").toInt(), 0, 100);
    if (has("hold")) p.hold10 = (uint16_t)constrain(lroundf(arg("hold").toFloat() * 10), 0, 36000);
    if (has("time")) p.time10 = (uint16_t)constrain(lroundf(arg("time").toFloat() * 10), 0, 36000);
    if (has("pan")) p.pan = arg("pan").toFloat();
    if (has("tilt")) p.tilt = arg("tilt").toFloat();
  };
  if (op == "add") {
    if (n >= PMAX) return "max 16 points";
    motion::Point p;
    if (n) p = pts[n - 1];
    p.pan = s_head.pos(0); p.tilt = s_head.pos(1); p.time10 = 0;
    params(p);
    const int at = i >= 0 && i < n ? i : n;
    for (int k = n; k > at; k--) pts[k] = pts[k - 1];
    pts[at] = p; n++;
  } else if (op == "clear") n = 0;
  else {
    if (i < 0 || i >= n) return "point: no such";
    if (op == "here") { pts[i].pan = s_head.pos(0); pts[i].tilt = s_head.pos(1); }
    else if (op == "del") { for (int k = i; k < n - 1; k++) pts[k] = pts[k + 1]; n--; }
    else if (op == "up" || op == "down") { const int j = op == "up" ? i - 1 : i + 1; if (j < 0 || j >= n) return "point: edge"; const motion::Point t = pts[i]; pts[i] = pts[j]; pts[j] = t; }
    else if (op == "set") params(pts[i]);
    else return "op: add / here / del / up / down / set / clear";
  }
  saveBank(b, pts, n);
  return "";
}

// Пуск банку (step — з якої точки; only — лише поїхати до цієї точки; eye — клієнт слатиме ptzSee). "" або помилка.
const char* ptzRun(int b, int step, bool only, bool eye) {
  Lock l;
  if (!nrf::present()) return "no_module";
  if (!s_proto || !s_proto->encode) return "no_protocol";
  if (b < 0 || b >= PBANKS) return "bank";
  static motion::Point pts[PMAX]; uint8_t n = 0;      // під замком; не на стеку — пуск приходить і в задачу link
  loadBank(b, pts, n);
  if (!n) return "empty";
  if (s_moving) drive(0, 0);
  s_runBank = (int8_t)b; s_eye = eye; s_progErr = ""; s_lastTick = 0;
  s_prog.start(pts, n, step >= 0 && step < n ? step : 0, only, eye, s_head, millis());
  return "";
}

void ptzSetLoop(bool on) { Lock l; s_loop = on; Preferences p; p.begin("ptzm", false); p.putBool("loop", on); p.end(); }
void ptzPut(float pan, float tilt) { Lock l; s_head.put(pan, tilt); s_posDirty = true; s_posSavedAt = 0; }
bool ptzSee(float pan, float tilt, uint32_t ageMs) {
  Lock l;
  if (!isfinite(pan) || !isfinite(tilt) || !s_head.see(pan, tilt, ageMs / 1000.0f)) return false;
  s_seenAt = millis() | 1; s_posDirty = true;
  return true;
}
void ptzSetCal(float pan, float tilt, bool factory) {
  {
    Lock l;
    if (factory) { s_head.reset(); applyTune(); }
    if (pan >= 1 && pan <= 360) s_head.scale(0, pan);
    if (tilt >= 1 && tilt <= 360) s_head.scale(1, tilt);
  }
  saveTable();
}
void ptzSetTune(int idle, float creepPan, float creepTilt) {
  const float in[2] = {creepPan, creepTilt};
  bool set[2] = {false, false};
  {
    Lock l;
    if (idle == 0 || idle == 1) ptzYtIdle(idle == 1);
    for (int a = 0; a < 2; a++) if (isfinite(in[a]) && in[a] <= 3) { s_creep[a] = in[a] < 0 ? -1 : in[a]; set[a] = true; }   // < 0 — заводське
    applyTune();
  }
  Preferences p; p.begin("ptzm", false);
  if (idle == 0 || idle == 1) p.putBool("idle1", idle == 1);
  if (set[0]) p.putFloat("crP", s_creep[0]);
  if (set[1]) p.putFloat("crT", s_creep[1]);
  p.end();
}
