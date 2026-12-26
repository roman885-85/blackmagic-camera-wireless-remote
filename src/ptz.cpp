#include "ptz.h"

#include <Preferences.h>

#include "config.h"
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

// ---- блок FZ-1 — фокус і зум мотором на об’єктиві (focus-zoom-module/, 06.12.2026). Протокол v2 (повний опис —
// focus-zoom-module/firmware/FZ1/radio.h): адреса модуля зуму, але останній байт ^ 0x7F; довжина змінна (DPL); у
// підтвердженні — стан блока (ACK payload).  [0xB3, номер, команда, …, XOR]: 1 MOVE [зум int8, фокус int8, маска],
// 2 STOP [маска], 3 GOTO [вісь 0 — зум / 1 — фокус, u16 0..10000, швидкість %], 4 POLL.  Відповідь, 11 байт:
// [0xB4, номер, прапорці, зум u16, фокус u16, живлення ×0,1 В, прошивка, прапорці2, XOR].
// Міст шукає блок сам: POLL раз на 2 с (поки голова їде — ні: пауза в пакетах голови — ривок); блок є — раз на 0,25 с
// (під час руху голови — раз на 1 с). Є блок — зум іде йому (не модулю v1), фокус — лише йому. Блок і сам стає, якщо
// 0,3 с не було пакетів, а з ручкою на блоці міст 1 с не сперечається.
struct FzState { bool present; uint8_t st[11]; uint32_t stAt, seenAt, ok, noack; };
static FzState s_fz = {};
static float s_fzV[2] = {0, 0};              // швидкість −1..1: [0] зум, [1] фокус
static uint8_t s_fzTail[2] = {0, 0};          // скільки ще пакетів «0» після відпускання (плавний стоп)
static uint8_t s_fzSeq = 0, s_fzStopLeft = 0, s_fzGotoLeft = 0, s_fzGoto[4];
static uint32_t s_fzLastSend = 0;

static uint8_t xorN(const uint8_t* d, int n) { uint8_t x = 0; while (n-- > 0) x ^= *d++; return x; }
static bool fzSend(uint8_t cmd, const uint8_t* args, uint8_t n) {
  uint8_t pk[12] = {0xB3, ++s_fzSeq, cmd};
  if (n) memcpy(pk + 3, args, n);
  pk[3 + n] = xorN(pk, 3 + n);
  uint8_t a[5];
  memcpy(a, s_zoomAddr, 5);
  a[4] ^= 0x7F;
  uint8_t ack[32], al = 0;
  const nrf::Tx r = nrf::sendDpl(a, pk, (uint8_t)(4 + n), ack, al);
  const uint32_t now = millis();
  s_fzLastSend = now;
  if (r != nrf::Tx::Ok) {
    s_fz.noack++;
    if (s_fz.present && now - s_fz.seenAt > 3000) { s_fz.present = false; Serial.println("[FZ] lens unit lost"); }
    return false;
  }
  s_fz.ok++;
  s_fz.seenAt = now;
  if (!s_fz.present) { s_fz.present = true; Serial.println("[FZ] lens unit FZ-1 found"); }
  if (al >= 11 && ack[0] == 0xB4 && xorN(ack, 10) == ack[10]) { memcpy(s_fz.st, ack, 11); s_fz.stAt = now; }
  return true;
}
static uint8_t fzMask() { return (uint8_t)((s_fzV[0] != 0 || s_fzTail[0] ? 1 : 0) | (s_fzV[1] != 0 || s_fzTail[1] ? 2 : 0)); }
static void fzMove() {
  const uint8_t m = fzMask();
  if (!m) return;
  const uint8_t a[3] = {(uint8_t)(int8_t)lroundf(s_fzV[0] * 100), (uint8_t)(int8_t)lroundf(s_fzV[1] * 100), m};
  fzSend(1, a, 3);
  for (int i = 0; i < 2; i++) if (s_fzV[i] == 0 && s_fzTail[i]) s_fzTail[i]--;
}
// true — ось щойно рушила (перший пакет — одразу, не чекаючи такту задачі)
static bool fzSpeed(int ax, float v) {
  v = fabsf(v) > 0.02f ? constrain(v, -1.0f, 1.0f) : 0;
  const bool start = v != 0 && s_fzV[ax] == 0;
  if (v == 0 && s_fzV[ax] != 0) s_fzTail[ax] = 5;
  if (v != 0) { s_fzTail[ax] = 0; if (s_fzGotoLeft && s_fzGoto[0] == ax) s_fzGotoLeft = 0; }
  s_fzV[ax] = v;
  return start;
}

static nrf::Tx sendMove(float p, float t, float z) {
  uint8_t pkt[32];
  const uint8_t n = s_proto->encode(p, t, z, pkt, sizeof(pkt));
  if (!n) return nrf::Tx::NotPresent;
  const nrf::Tx r = nrf::send(pkt, n);
  countTx(r, pkt, n);
  s_lastSend = millis();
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
  p.end();
  s_proto = ptzProtocolById(s_protoId);
  if (s_proto && s_proto->radio) s_proto->radio(s_radio);
}
static void saveSettings() {
  Preferences p;
  p.begin("ptz", false);
  p.putUChar("ch", s_radio.ch); p.putUChar("rate", s_radio.rate); p.putUChar("pwr", s_radio.power); p.putUChar("aw", s_radio.aw);
  p.putBytes("addr", s_radio.addr, 5); p.putUChar("pl", s_radio.payload); p.putUChar("crc", s_radio.crc);
  p.putBool("ack", s_radio.ack); p.putUChar("retr", s_radio.retries); p.putString("proto", s_protoId);
  p.putBool("zon", s_zoomOn); p.putBytes("zaddr", s_zoomAddr, 5);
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
      Lock l;
      const uint32_t now = millis();
      // оцінка положення: лише поки голова підтверджує пакети (якщо підтвердження ввімкнено) — вимкнена голова не «їде»
      if (s_lastInt) {
        const bool hears = s_moving && s_proto && (!s_radio.ack || ago(now, s_lastAck) < 60);
        s_head.feed(hears ? stepOf(s_pan) : 0, hears ? stepOf(s_tilt) : 0, fminf((now - s_lastInt) / 1000.0f, 0.1f));
      }
      if (s_moving) s_posSavedAt = now;
      s_lastInt = now;
      progTick(now);
      if (!nrf::present()) {
        s_stopping = false;
        if (now - s_lastProbe > 3000) { s_lastProbe = now; if (nrf::recheck()) { nrf::configure(s_radio); Serial.println("[PTZ] nRF24 found"); } }
      } else if (s_proto) {
        if (s_moving && ago(now, s_lastCmd) > s_deadman) {             // клієнт замовк — зупиняємо
          s_pan = s_tilt = s_zoom = 0; s_moving = false; s_nDeadman++;
          Serial.println("[PTZ] no commands — stop");
          stopBegin();
        }
        if (s_moving && millis() - s_lastSend >= s_proto->repeatMs) sendMove(s_pan, s_tilt, s_zoom);
        else if (!s_moving && s_stopping && millis() - s_lastSend >= s_proto->repeatMs) stopSend();
      } else s_stopping = false;
      if (nrf::present()) {                                 // FZ-1: рух кожні 20 мс, «стоп», точка, опит стану
        if ((s_fzV[0] != 0 || s_fzV[1] != 0) && ago(now, s_lastCmd) > s_deadman) { fzSpeed(0, 0); fzSpeed(1, 0); }
        if (now - s_fzLastSend >= 20) {
          if (fzMask()) fzMove();
          else if (s_fzStopLeft) { const uint8_t m = 3; fzSend(2, &m, 1); s_fzStopLeft--; }
          else if (s_fzGotoLeft) { if (fzSend(3, s_fzGoto, 4)) s_fzGotoLeft = 0; else s_fzGotoLeft--; }
          else if (!nrf::listening() && (s_fz.present || !s_moving) &&
                   now - s_fzLastSend >= (s_fz.present ? (s_moving ? 1000u : 250u) : 2000u)) fzSend(4, nullptr, 0);
        }
      }
      if (nrf::present() && s_zoomOn && !s_fz.present) {   // модуль зуму v1: пакет кожні 20 мс, «стоп» ×5, «мертва рука»
        if (s_zv != 0 && ago(now, s_lastCmd) > s_deadman) { s_zv = 0; s_zStopLeft = 5; }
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
    vTaskDelay((s_moving || s_stopping) ? 1 : pdMS_TO_TICKS(5));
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
  // смикалася. Вище за екран і loop() (1), нижче за веб-сервер (5); чекаючи підтвердження, задача спить (nrf::send).
  // стек: за заміром 02.12.2026 використано ~0,7 КБ із 4 (+ запис положення в NVS ~1–1,5 КБ) — 3 КБ
  xTaskCreatePinnedToCore(ptzTask, "ptz", 3072, nullptr, 4, nullptr, 1);
}

bool ptzPresent() { return nrf::present(); }
bool ptzReady() { return nrf::present() && s_proto && s_proto->encode; }

const char* ptzMove(float pan, float tilt, float zoom, uint32_t seq, uint16_t deadmanMs, uint32_t src, float focus) {
  Lock l;
  if (staleSeq(seq, src)) { s_nStale++; return "stale"; }
  s_deadman = deadmanMs ? deadmanMs : DEADMAN_MS;
  if (!nrf::present()) return "no_module";
  if (s_fz.present) {                               // блок FZ-1: зум і фокус — йому
    const bool a = fzSpeed(0, zoom), b = fzSpeed(1, focus);
    s_lastCmd = millis();
    if (a || b) fzMove();
    zoom = 0;
    if (!s_proto || !s_proto->encode) return fabsf(pan) > 0.01f || fabsf(tilt) > 0.01f ? "no_protocol" : "";
  }
  if (!s_proto || !s_proto->encode) return "no_protocol";
  if (s_zoomOn && !s_fz.present) {                  // зум — модулю v1 на об’єктиві
    const float zv = fabsf(zoom) > 0.02f ? constrain(zoom, -1.0f, 1.0f) : 0;
    if (zv != 0 && s_zv == 0) { s_zv = zv; sendZoom(zv); } else if (zv == 0 && s_zv != 0) { s_zv = 0; s_zStopLeft = 5; sendZoom(0); } else s_zv = zv;
    s_lastCmd = millis(); s_deadman = deadmanMs ? deadmanMs : DEADMAN_MS;
    zoom = 0;
  }
  pan = constrain(pan, -1.0f, 1.0f); tilt = constrain(tilt, -1.0f, 1.0f); zoom = s_proto->hasZoom ? constrain(zoom, -1.0f, 1.0f) : 0;
  const bool move = fabsf(pan) > 0.01f || fabsf(tilt) > 0.01f || fabsf(zoom) > 0.01f;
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

bool ptzStop(uint32_t seq, uint32_t src) {
  Lock l;
  if (staleSeq(seq, src)) { s_nStale++; return false; }
  if (s_runBank >= 0) progEnd();
  if (s_zv != 0) { s_zv = 0; s_zStopLeft = 5; if (nrf::present()) sendZoom(0); }
  if (s_fz.present && (s_fzV[0] != 0 || s_fzV[1] != 0)) {   // кільця, що їдуть від ручки клієнта (точку — не чіпати)
    s_fzV[0] = s_fzV[1] = 0; s_fzTail[0] = s_fzTail[1] = 0; s_fzStopLeft = 3;
  }
  // «стоп» шлемо й тоді, коли міст уже вважає голову нерухомою: попередній «стоп» міг не дійти. Поки він ще
  // повторюється, наступний запит нового не починає.
  s_pan = s_tilt = s_zoom = 0; s_moving = false;
  if (!s_stopping && s_proto && s_proto->encode && nrf::present()) stopBegin();
  return true;
}

// Стан блока FZ-1 для /api/ptz ("fz"): положення 0..1 між межами (null — меж нема), рух, драйвери, живлення.
static String fzJson() {
  String s = "{\"present\":"; s += s_fz.present ? "true" : "false";
  s += ",\"ok\":"; s += s_fz.ok; s += ",\"noack\":"; s += s_fz.noack;
  s += ",\"v\":["; s += String(s_fzV[0], 2); s += ','; s += String(s_fzV[1], 2); s += ']';
  if (s_fz.stAt) {
    const uint8_t* t = s_fz.st;
    const uint8_t f = t[2], f2 = t[9];
    const uint16_t z = t[3] | t[4] << 8, fo = t[5] | t[6] << 8;
    s += ",\"age\":"; s += millis() - s_fz.stAt;
    s += ",\"zoom\":"; if (z > 10000) s += "null"; else s += String(z / 10000.0f, 4);
    s += ",\"focus\":"; if (fo > 10000) s += "null"; else s += String(fo / 10000.0f, 4);
    s += ",\"moving\":["; s += (f & 4) ? "true" : "false"; s += ','; s += (f & 8) ? "true" : "false";
    s += "],\"drv\":["; s += (f & 0x10) ? "true" : "false"; s += ','; s += (f & 0x20) ? "true" : "false";
    s += "],\"vin\":"; s += String(t[7] / 10.0f, 1); s += ",\"vinOk\":"; s += (f & 0x40) ? "true" : "false";
    s += ",\"local\":"; s += (f & 0x80) ? "true" : "false";
    s += ",\"trusted\":"; s += (f2 & 1) ? "false" : "true";
    s += ",\"locked\":"; s += (f2 & 2) ? "true" : "false";
    s += ",\"fw\":"; s += t[8];
  }
  s += '}';
  return s;
}

const char* ptzLens(int axis, float pos, int speed) {
  Lock l;
  if (!nrf::present()) return "no_module";
  if (!s_fz.present) return "no_unit";
  if (axis < 0) { s_fzV[0] = s_fzV[1] = 0; s_fzTail[0] = s_fzTail[1] = 0; s_fzGotoLeft = 0; s_fzStopLeft = 3; return ""; }
  if (axis > 1) return "axis";
  const uint8_t ax = (uint8_t)axis;
  if (s_fz.stAt && !(s_fz.st[2] & (ax ? 2 : 1))) return "no_limits";   // межі ще не задані на блоці
  const uint16_t p = (uint16_t)lroundf(constrain(pos, 0.0f, 1.0f) * 10000);
  s_fzV[ax] = 0; s_fzTail[ax] = 0;
  s_fzGoto[0] = ax; s_fzGoto[1] = (uint8_t)p; s_fzGoto[2] = (uint8_t)(p >> 8); s_fzGoto[3] = (uint8_t)constrain(speed, 1, 100);
  s_fzGotoLeft = 3;
  if (fzSend(3, s_fzGoto, 4)) s_fzGotoLeft = 0;
  return "";
}

String ptzDiagJson() {
  char b[80];
  snprintf(b, sizeof b, "{\"deadman\":%lu,\"stopLost\":%lu,\"stale\":%lu}", (unsigned long)s_nDeadman, (unsigned long)s_nStopLost, (unsigned long)s_nStale);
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
  if (has("proto")) {
    const String id = arg("proto");
    const PtzProtocol* pr = id.length() ? ptzProtocolById(id) : nullptr;
    if (id.length() && !pr) return "proto: unknown";
    s_protoId = id; s_proto = pr;
    if (pr && pr->radio) pr->radio(r);
  }
  s_radio = r;
  if (!has("save") || arg("save") != "0") saveSettings();     // save=0 — пробні налаштування (пошук пакетів) не зберігати
  nrf::configure(s_radio);
  return "";
}

String ptzStatusJson() {
  Lock l;
  static const char* RATES[] = {"1M", "2M", "250k"};
  String s;
  s.reserve(1100);
  s += "{\"present\":"; s += nrf::present() ? "true" : "false";
  s += ",\"ready\":"; s += (nrf::present() && s_proto && s_proto->encode) ? "true" : "false";
  s += ",\"protocol\":";
  if (s_proto) { s += "{\"id\":"; jsonEscapeAppend(s, s_proto->id); s += ",\"name\":"; jsonEscapeAppend(s, s_proto->name); s += ",\"zoom\":"; s += (s_proto->hasZoom || s_zoomOn || s_fz.present) ? "true" : "false"; s += '}'; }
  else s += "null";
  int n = 0;
  const PtzProtocol* all = ptzProtocols(n);
  s += ",\"protocols\":[";
  for (int i = 0; i < n; i++) { if (i) s += ','; s += "{\"id\":"; jsonEscapeAppend(s, all[i].id); s += ",\"name\":"; jsonEscapeAppend(s, all[i].name); s += '}'; }
  s += "],\"radio\":{\"ch\":"; s += s_radio.ch;
  s += ",\"rate\":\""; s += RATES[s_radio.rate % 3]; s += '"';
  s += ",\"pwr\":"; s += s_radio.power;
  s += ",\"addr\":\""; hexAppend(s, s_radio.addr, s_radio.aw); s += '"';
  s += ",\"payload\":"; s += s_radio.payload;
  s += ",\"crc\":"; s += s_radio.crc;
  s += ",\"ack\":"; s += s_radio.ack ? "true" : "false";
  s += ",\"retries\":"; s += s_radio.retries;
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
  s += ",\"fz\":"; s += fzJson();
  static const char* PHASES[] = {"idle", "move", "settle", "align", "hold"};
  const bool run = s_runBank >= 0;
  const uint32_t now = millis();
  s += ",\"pos\":["; s += String(s_head.pos(0), 2); s += ','; s += String(s_head.pos(1), 2);
  s += "],\"cal\":["; s += String(s_head.maxSpeed(0), 2); s += ','; s += String(s_head.maxSpeed(1), 2);
  // motion — новий двигун (23.12.2026): за цим полем програми бачать, що міст розуміє see / pos / time / eye;
  // seen — скільки мс тому картинка востаннє уточнила положення (−1 — після запуску моста ще ні разу)
  s += "],\"motion\":{\"v\":2,\"seen\":"; if (s_seenAt) s += now - s_seenAt; else s += "-1"; s += ",\"taught\":"; s += s_head.taught;
  s += ",\"idle\":"; s += ptzYtIdle() ? 1 : 0;
  s += ",\"creep\":["; s += String(s_head.ax[0].creep, 2); s += ','; s += String(s_head.ax[1].creep, 2); s += ']';
  s += ",\"odo\":["; s += String(s_head.odo(0), 2); s += ','; s += String(s_head.odo(1), 2); s += ']';
  s += ",\"speed\":[";
  for (int a = 0; a < 2; a++) { if (a) s += ','; s += '['; for (int i = 0; i < motion::STEPS; i++) { if (i) s += ','; s += String((s_head.ax[a].v[0][i] + s_head.ax[a].v[1][i]) / 2, 2); } s += ']'; }
  s += "]},\"prog\":{\"bank\":"; s += s_runBank; s += ",\"step\":"; s += run ? s_prog.at() : -1; s += ",\"n\":"; s += s_prog.count();
  s += ",\"phase\":\""; s += PHASES[run ? s_prog.phase() : 0]; s += "\",\"left\":"; s += String(run ? s_prog.left(now) : 0.0f, 1);
  // link — пуск і «стоп» можна й каналом Link ('K' 4 і 5, link.cpp): програма дізнається про це звідси
  s += ",\"tries\":"; s += s_prog.tries(); s += ",\"eye\":"; s += run && s_eye ? "true" : "false"; s += ",\"err\":\""; s += s_progErr;
  s += "\",\"link\":1,\"loop\":"; s += s_loop ? "true" : "false"; s += ",\"banks\":[";
  for (int b = 0; b < PBANKS; b++) { if (b) s += ','; s += s_bankN[b]; }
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
