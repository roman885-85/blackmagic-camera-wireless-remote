#include "nrf24.h"

#include <driver/gpio.h>

namespace nrf {

// ---- команди й регістри (документ nRF24L01+ Product Specification v1.0)
enum : uint8_t {
  R_REGISTER = 0x00, W_REGISTER = 0x20, R_RX_PAYLOAD = 0x61, W_TX_PAYLOAD = 0xA0, FLUSH_TX = 0xE1, FLUSH_RX = 0xE2,
  R_RX_PL_WID = 0x60, ACTIVATE = 0x50, NOP = 0xFF,
  CONFIG = 0x00, EN_AA = 0x01, EN_RXADDR = 0x02, SETUP_AW = 0x03, SETUP_RETR = 0x04, RF_CH = 0x05, RF_SETUP = 0x06,
  STATUS = 0x07, OBSERVE_TX = 0x08, RPD = 0x09, RX_ADDR_P0 = 0x0A, TX_ADDR = 0x10, RX_PW_P0 = 0x11, FIFO_STATUS = 0x17, DYNPD = 0x1C,
  FEATURE = 0x1D,
};
enum : uint8_t { PRIM_RX = 0x01, PWR_UP = 0x02, CRCO = 0x04, EN_CRC = 0x08, MAX_RT = 0x10, TX_DS = 0x20, RX_DR = 0x40 };

static int s_sck = -1, s_mosi = -1, s_miso = -1, s_csn = -1, s_ce = -1, s_irq = -1;
static bool s_present = false, s_listen = false, s_beacon = false;
static uint32_t s_again = 0;
uint32_t again() { return s_again; }
static Radio s_r;

static inline void pin(int p, int v) { gpio_set_level((gpio_num_t)p, v); }
static inline void tick() { for (volatile int i = 0; i < 6; i++) {} }   // ~0,2 мкс: nRF24 тримає до 10 МГц, нам досить ~1 МГц

static uint8_t xfer(uint8_t v) {                 // SPI режим 0, старший біт першим
  uint8_t r = 0;
  for (int i = 7; i >= 0; i--) {
    pin(s_mosi, (v >> i) & 1);
    tick();
    pin(s_sck, 1);
    r = (uint8_t)((r << 1) | (gpio_get_level((gpio_num_t)s_miso) & 1));
    tick();
    pin(s_sck, 0);
  }
  return r;
}
static uint8_t cmd(uint8_t c, const uint8_t* tx = nullptr, uint8_t* rx = nullptr, int n = 0) {
  pin(s_csn, 0);
  tick();
  const uint8_t st = xfer(c);
  for (int i = 0; i < n; i++) { const uint8_t b = xfer(tx ? tx[i] : NOP); if (rx) rx[i] = b; }
  pin(s_csn, 1);
  tick();
  return st;
}
uint8_t reg(uint8_t r) { uint8_t v = 0; cmd(R_REGISTER | (r & 0x1F), nullptr, &v, 1); return v; }
static void wreg(uint8_t r, uint8_t v) { cmd(W_REGISTER | (r & 0x1F), &v, nullptr, 1); }
static void wregN(uint8_t r, const uint8_t* v, int n) { cmd(W_REGISTER | (r & 0x1F), v, nullptr, n); }
static uint8_t status() { return cmd(NOP); }

const char* txName(Tx r) {
  switch (r) { case Tx::Ok: return "ok"; case Tx::NoAck: return "noack"; case Tx::Timeout: return "timeout"; default: return "no_module"; }
}

static bool probe() {
  // Без модуля лінія MISO підтягнута резистором картки microSD до 3,3 В — читаються 0xFF. Перевіряємо запис/читання.
  wreg(SETUP_AW, 0x01);
  const bool a = reg(SETUP_AW) == 0x01;
  wreg(SETUP_AW, 0x03);
  const bool b = reg(SETUP_AW) == 0x03;
  return a && b && status() != 0xFF;
}

bool begin(int sck, int mosi, int miso, int csn, int ce, int irq) {
  s_sck = sck; s_mosi = mosi; s_miso = miso; s_csn = csn; s_ce = ce; s_irq = irq;
  pinMode(s_sck, OUTPUT); digitalWrite(s_sck, LOW);
  pinMode(s_mosi, OUTPUT); digitalWrite(s_mosi, LOW);
  pinMode(s_csn, OUTPUT); digitalWrite(s_csn, HIGH);
  pinMode(s_miso, INPUT);
  if (s_ce >= 0) { pinMode(s_ce, OUTPUT); digitalWrite(s_ce, LOW); }
  if (s_irq >= 0) pinMode(s_irq, INPUT);
  if (millis() < 120) delay(120 - millis());     // після ввімкнення живлення модулю треба до 100 мс
  s_present = probe();
  if (s_present) configure(s_r);
  return s_present;
}
bool present() { return s_present; }
bool recheck() {
  if (s_sck < 0) return false;
  const bool was = s_present;
  s_present = probe();
  if (s_present && !was) configure(s_r);
  return s_present;
}

static uint8_t configBits() {
  const uint8_t crc = s_r.ack ? max<uint8_t>(s_r.crc, 1) : s_r.crc;   // з автопідтвердженням CRC обов’язковий
  return crc == 0 ? 0 : crc == 1 ? EN_CRC : (EN_CRC | CRCO);
}
// Пауза перед повтором: 500 мкс, а на 250 кбіт/с — 1500 мкс (підтвердження з даними йде довше; менше — модуль повторює, не
// дочекавшись ACK, і рахує «втрату», хоча пакет отримано)
static uint8_t retrBits(bool ack, uint8_t rate, uint8_t retries) { return ack ? (uint8_t)((rate == R250K ? 0x50 : 0x10) | (retries & 0x0F)) : 0; }
// Молодший біт RF_SETUP на nRF24L01+ нічого не значить, а в Si24R1 (він у наших модулях) це третій розряд потужності: 110 — 4 дБм,
// 111 — 7 (та сама таблиця — в описі RF24::setPALevel, стовпець lnaEnable = 1). 29.12.2026 до FZ-1 доходила половина спроб на
// 4 дБм, 15 % на 1 дБм і жодної на −4: зв’язок на межі чутності, і ці 3 дБ потрібні.
static uint8_t rfBits(uint8_t rate, uint8_t power) { return (uint8_t)((rate == R2M ? 0x08 : rate == R250K ? 0x20 : 0x00) | (power > 3 ? 7 : power << 1)); }
// Перейти в режим (TX — Standby-II у очікуванні пакета, RX — прийом). З CE на 3,3 В — через power-down.
static void mode(bool rx) {
  if (s_ce >= 0) digitalWrite(s_ce, LOW);
  wreg(CONFIG, configBits());                     // power-down
  wreg(CONFIG, configBits() | PWR_UP | (rx ? PRIM_RX : 0));
  delayMicroseconds(2000);                        // запуск генератора (до 1,5 мс) + 130 мкс налаштування
  if (s_ce >= 0 && rx) { digitalWrite(s_ce, HIGH); delayMicroseconds(150); }
  s_listen = rx;
}

void configure(const Radio& r) {
  s_r = r;
  s_beacon = false;
  if (!s_present) return;
  if (s_ce >= 0) digitalWrite(s_ce, LOW);
  wreg(CONFIG, configBits());
  wreg(EN_AA, r.ack ? 0x01 : 0x00);
  wreg(EN_RXADDR, 0x01);
  // 2 байти (SETUP_AW = 0) за документацією «заборонено», але nRF24L01+ так працює — це відомий прийом пошуку чужих
  // пакетів: адреса 00 AA / 00 55 збігається з «тишею» перед преамбулою, і модуль ловить кадри з будь-якою адресою.
  const uint8_t aw = constrain(r.aw, 2, 5);
  wreg(SETUP_AW, (uint8_t)(aw - 2));
  wreg(SETUP_RETR, retrBits(r.ack, r.rate, r.retries));
  wreg(RF_CH, r.ch & 0x7F);
  wreg(RF_SETUP, rfBits(r.rate, r.power));
  uint8_t a[5];
  for (int i = 0; i < aw; i++) a[i] = r.addr[aw - 1 - i];                   // у регістр — молодший байт першим
  wregN(TX_ADDR, a, aw);
  wregN(RX_ADDR_P0, a, aw);
  const bool dpl = r.payload == 0;
  wreg(FEATURE, dpl ? 0x04 : 0x00);
  if (dpl && reg(FEATURE) != 0x04) {             // nRF24L01 без «+»: FEATURE відкривається командою ACTIVATE 0x73
    const uint8_t k = 0x73;
    cmd(ACTIVATE, &k, nullptr, 1);
    wreg(FEATURE, 0x04);
  }
  wreg(DYNPD, dpl ? 0x01 : 0x00);
  wreg(RX_PW_P0, dpl ? 32 : (uint8_t)constrain(r.payload, 1, 32));
  wreg(STATUS, RX_DR | TX_DS | MAX_RT);
  cmd(FLUSH_TX);
  cmd(FLUSH_RX);
  mode(s_listen);
}

void beaconOn(const uint8_t addr[4], uint8_t power) {
  if (!s_present) return;
  if (s_ce >= 0) digitalWrite(s_ce, LOW);
  wreg(CONFIG, 0);
  wreg(EN_AA, 0); wreg(SETUP_RETR, 0); wreg(FEATURE, 0); wreg(DYNPD, 0); wreg(SETUP_AW, 2);
  wreg(RF_SETUP, rfBits(R1M, power));
  wregN(TX_ADDR, addr, 4);
  wreg(STATUS, RX_DR | TX_DS | MAX_RT);
  cmd(FLUSH_TX);
  wreg(CONFIG, PWR_UP);
  delayMicroseconds(2000);                        // запуск генератора
  s_beacon = true;
}
void beacon(uint8_t ch, const uint8_t* data, uint8_t len) {
  if (!s_beacon) return;
  wreg(RF_CH, ch & 0x7F);
  wreg(STATUS, TX_DS);
  cmd(W_TX_PAYLOAD, data, nullptr, len);
  if (s_ce >= 0) { digitalWrite(s_ce, HIGH); delayMicroseconds(15); digitalWrite(s_ce, LOW); }
  delayMicroseconds(130 + (5 + len) * 8 + 40);    // налаштування синтезатора, преамбула з адресою й пакет
}
void beaconOff() { if (s_beacon) configure(s_r); }

Tx send(const uint8_t* data, uint8_t len) {
  if (!s_present) return Tx::NotPresent;
  beaconOff();
  const bool back = s_listen;
  if (s_listen) mode(false);
  uint8_t buf[32] = {0};
  const uint8_t n = s_r.payload ? s_r.payload : (uint8_t)constrain(len, 1, 32);
  memcpy(buf, data, min<uint8_t>(len, n));
  wreg(STATUS, RX_DR | TX_DS | MAX_RT);
  cmd(FLUSH_TX);
  cmd(W_TX_PAYLOAD, buf, nullptr, n);
  if (s_ce >= 0) { digitalWrite(s_ce, HIGH); delayMicroseconds(15); digitalWrite(s_ce, LOW); }
  Tx res = Tx::Timeout;
  const uint32_t t0 = micros();
  // Пакет 5 байт на 250 кбіт/с + підтвердження ≈ 1 мс: спершу коротко опитуємо (швидка відповідь), далі — спимо по
  // 1 мс, а не крутимося 60-мкс циклом (раніше задача займала ядро до 12 мс на пакет — пакети йшли з паузами).
  while (micros() - t0 < 12000) {               // 32 байти на 250 кбіт/с + повтори з підтвердженням — до ~10 мс
    const uint8_t st = status();
    if (st & TX_DS) { res = Tx::Ok; break; }
    if (st & MAX_RT) { res = Tx::NoAck; break; }
    if (micros() - t0 < 1500) delayMicroseconds(100); else vTaskDelay(1);
  }
  if (res != Tx::Ok) cmd(FLUSH_TX); else if (s_r.ack && (reg(OBSERVE_TX) & 0x0F)) s_again++;
  wreg(STATUS, TX_DS | MAX_RT);
  if (back) mode(true);
  return res;
}

// Пакет на іншу адресу на тому ж каналі (модуль зуму): лише TX_ADDR і RX_ADDR_P0 (для підтвердження) — дві короткі
// записи, ~0,1 мс; потім адреса голови повертається. Канал/швидкість/CRC не чіпаємо — голова не чекає довше.
Tx sendTo(const uint8_t addr[5], const uint8_t* data, uint8_t len) {
  if (!s_present) return Tx::NotPresent;
  beaconOff();
  const uint8_t aw = constrain(s_r.aw, 3, 5);
  uint8_t a[5], b[5];
  for (int i = 0; i < aw; i++) { a[i] = addr[aw - 1 - i]; b[i] = s_r.addr[aw - 1 - i]; }
  wregN(TX_ADDR, a, aw); wregN(RX_ADDR_P0, a, aw);
  const Tx r = send(data, len);
  wregN(TX_ADDR, b, aw); wregN(RX_ADDR_P0, b, aw);
  return r;
}

// Дочекатися кінця обміну, не чіпаючи модуль: звертання по SPI, поки він передає чи приймає, може заважати йому самому (так
// припускають і автори бібліотеки RF24 про копії Si24R1, issue 949; у нас не доведено, але й не шкодить). Тривалості відомі
// з точністю до мікросекунд, тож стан питаємо в паузах: коли підтвердження (11 байтів) уже мало прийти і перед самою наступною спробою.
// Довгу низку повторів — здебільшого проспати.
static Tx quietWait(uint32_t t0, uint8_t len, const Via& v) {
  const uint32_t byte = v.rate == R250K ? 32 : v.rate == R2M ? 4 : 8, ard = v.rate == R250K ? 1500 : 500;   // мкс
  const uint32_t one = byte * (len + 9) + byte / 8, step = one + ard, reply = 130 + byte * 20 + byte / 8 + 20;   // преамбула, адреса, службові 9 бітів, CRC
  uint8_t k = 0;                                  // спроба, кінця якої чекаємо
  bool late = false;                              // друга пауза тієї самої спроби
  for (;;) {
    const uint32_t end = 130 + one + k * step, at = end + (!late ? reply : k < v.retries ? ard - 35 : ard + 15);
    int32_t left;
    while ((left = (int32_t)(at - (micros() - t0))) > 1200) vTaskDelay(1);
    delayMicroseconds(left > 0 ? left : 60);
    const uint8_t st = status();
    if (st & TX_DS) return Tx::Ok;
    if (st & MAX_RT) return Tx::NoAck;
    const uint32_t el = micros() - t0;
    if (el > 130 + one + v.retries * step + ard + 1500) return Tx::Timeout;
    if (!late) late = true;
    else if (k < 2 && k < v.retries) { k++; late = false; }
    else k = min<uint8_t>(k + 3, v.retries);
    while (k < v.retries && el > 130 + one + k * step + ard) k++;   // задачу затримали — наздогнати
  }
}

// Канал, швидкість і повтори міняються лише між пакетами голови: черга порожня, модуль чекає (Standby-II) — запис регістрів
// тоді дозволено, а синтезатор однаково налаштовується заново перед кожною передачею (130 мкс). Увесь обмін на 1 Мбіт/с —
// ≈1,3 мс, загублений без повторів — ≈1,4 мс: уміщується в паузу між пакетами голови (3 мс).
Tx sendDpl(const uint8_t addr[5], const uint8_t* data, uint8_t len, uint8_t* ack, uint8_t& ackLen, const Via& via, Seen& seen) {
  ackLen = 0; seen = {0, false};
  if (!s_present) return Tx::NotPresent;
  beaconOff();
  uint8_t a[5], b[5];
  const uint8_t aw = constrain(s_r.aw, 2, 5);
  for (int i = 0; i < 5; i++) a[i] = addr[4 - i];
  for (int i = 0; i < aw; i++) b[i] = s_r.addr[aw - 1 - i];
  const bool back = s_listen, dpl = s_r.payload == 0, tune = via.ch != s_r.ch || via.rate != s_r.rate || via.power != s_r.power;
  const uint8_t cf = configBits() | PWR_UP, cf2 = EN_CRC | CRCO | PWR_UP;
  const uint8_t rt = retrBits(s_r.ack, s_r.rate, s_r.retries), rt2 = retrBits(true, via.rate, via.retries);
  if (s_listen) mode(false);
  if (tune) { wreg(RF_CH, via.ch & 0x7F); wreg(RF_SETUP, rfBits(via.rate, via.power)); }
  if (cf != cf2) wreg(CONFIG, cf2);
  if (aw != 5) wreg(SETUP_AW, 0x03);
  if (!s_r.ack) wreg(EN_AA, 0x01);
  if (rt != rt2) wreg(SETUP_RETR, rt2);
  wregN(TX_ADDR, a, 5); wregN(RX_ADDR_P0, a, 5);
  wreg(FEATURE, 0x06);                            // EN_DPL | EN_ACK_PAY
  if (reg(FEATURE) != 0x06) { const uint8_t k = 0x73; cmd(ACTIVATE, &k, nullptr, 1); wreg(FEATURE, 0x06); }
  wreg(DYNPD, 0x01);
  wreg(STATUS, RX_DR | TX_DS | MAX_RT);
  cmd(FLUSH_TX);
  cmd(FLUSH_RX);
  len = (uint8_t)constrain(len, 1, 32);
  cmd(W_TX_PAYLOAD, data, nullptr, len);
  if (s_ce >= 0) { digitalWrite(s_ce, HIGH); delayMicroseconds(15); digitalWrite(s_ce, LOW); }
  const Tx res = quietWait(micros(), len, via);
  if (res == Tx::Ok) seen.tries = (uint8_t)((reg(OBSERVE_TX) & 0x0F) + 1);
  seen.loud = reg(RPD) & 1;                       // модуль запам’ятав його в кінці приймання: сила відповіді, а без неї — чужа несуча
  if (res == Tx::Ok && !(reg(FIFO_STATUS) & 0x01)) {   // у підтвердженні були дані
    uint8_t w = 0;
    cmd(R_RX_PL_WID, nullptr, &w, 1);
    if (w >= 1 && w <= 32) { cmd(R_RX_PAYLOAD, nullptr, ack, w); ackLen = w; }
  }
  if (res != Tx::Ok) cmd(FLUSH_TX);
  cmd(FLUSH_RX);
  wreg(STATUS, RX_DR | TX_DS | MAX_RT);
  wreg(FEATURE, dpl ? 0x04 : 0x00);               // назад — як у configure()
  wreg(DYNPD, dpl ? 0x01 : 0x00);
  if (rt != rt2) wreg(SETUP_RETR, rt);
  if (!s_r.ack) wreg(EN_AA, 0x00);
  if (aw != 5) wreg(SETUP_AW, (uint8_t)(aw - 2));
  if (cf != cf2) wreg(CONFIG, cf);
  wregN(TX_ADDR, b, aw); wregN(RX_ADDR_P0, b, aw);
  if (tune) { wreg(RF_SETUP, rfBits(s_r.rate, s_r.power)); wreg(RF_CH, s_r.ch & 0x7F); }
  // модуль завис або завада на дротах збила регістр — голова не повинна лишитися на чужому каналі
  if (res == Tx::Timeout || (tune && reg(RF_CH) != (s_r.ch & 0x7F))) configure(s_r);
  else if (back) mode(true);
  return res;
}

void listen(bool on) {
  if (!s_present) { s_listen = false; return; }
  beaconOff();
  if (on != s_listen) mode(on);
  if (on) { cmd(FLUSH_RX); wreg(STATUS, RX_DR); }
}
bool listening() { return s_listen; }

int receive(uint8_t* buf, uint8_t maxLen) {
  if (!s_present || !s_listen) return -1;
  if (reg(FIFO_STATUS) & 0x01) return -1;        // RX FIFO порожній
  uint8_t n = s_r.payload;
  if (!n) { uint8_t w = 0; cmd(R_RX_PL_WID, nullptr, &w, 1); n = w; if (n > 32) { cmd(FLUSH_RX); wreg(STATUS, RX_DR); return -1; } }
  uint8_t tmp[32];
  cmd(R_RX_PAYLOAD, nullptr, tmp, n);
  wreg(STATUS, RX_DR);
  memcpy(buf, tmp, min(n, maxLen));
  return n;
}

void scan(uint8_t counts[126], int sweeps) {
  memset(counts, 0, 126);
  if (!s_present) return;
  beaconOff();
  const bool back = s_listen;
  const uint8_t ch0 = s_r.ch;
  wreg(EN_AA, 0x00);
  for (int s = 0; s < sweeps; s++) {
    for (int ch = 0; ch < 126; ch++) {
      if (s_ce >= 0) {                            // CE на GPIO — швидко: CE↓, канал, CE↑
        digitalWrite(s_ce, LOW);
        wreg(RF_CH, (uint8_t)ch);
        if (!s_listen) mode(true); else { digitalWrite(s_ce, HIGH); delayMicroseconds(200); }
      } else {                                    // CE на 3,3 В — канал міняємо в power-down
        wreg(CONFIG, configBits());
        wreg(RF_CH, (uint8_t)ch);
        wreg(CONFIG, configBits() | PWR_UP | PRIM_RX);
        delayMicroseconds(1800);
        s_listen = true;
      }
      if (reg(RPD) & 1) counts[ch]++;
    }
  }
  wreg(RF_CH, ch0);
  wreg(EN_AA, s_r.ack ? 0x01 : 0x00);
  cmd(FLUSH_RX);
  wreg(STATUS, RX_DR | TX_DS | MAX_RT);
  mode(back);
}

}  // namespace nrf
