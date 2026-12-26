#include "nrf24.h"

#include <driver/gpio.h>

namespace nrf {

// ---- команди й регістри (документ nRF24L01+ Product Specification v1.0)
enum : uint8_t {
  R_REGISTER = 0x00, W_REGISTER = 0x20, R_RX_PAYLOAD = 0x61, W_TX_PAYLOAD = 0xA0, FLUSH_TX = 0xE1, FLUSH_RX = 0xE2,
  R_RX_PL_WID = 0x60, ACTIVATE = 0x50, NOP = 0xFF,
  CONFIG = 0x00, EN_AA = 0x01, EN_RXADDR = 0x02, SETUP_AW = 0x03, SETUP_RETR = 0x04, RF_CH = 0x05, RF_SETUP = 0x06,
  STATUS = 0x07, RPD = 0x09, RX_ADDR_P0 = 0x0A, TX_ADDR = 0x10, RX_PW_P0 = 0x11, FIFO_STATUS = 0x17, DYNPD = 0x1C,
  FEATURE = 0x1D,
};
enum : uint8_t { PRIM_RX = 0x01, PWR_UP = 0x02, CRCO = 0x04, EN_CRC = 0x08, MAX_RT = 0x10, TX_DS = 0x20, RX_DR = 0x40 };

static int s_sck = -1, s_mosi = -1, s_miso = -1, s_csn = -1, s_ce = -1, s_irq = -1;
static bool s_present = false, s_listen = false;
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
  if (!s_present) return;
  if (s_ce >= 0) digitalWrite(s_ce, LOW);
  wreg(CONFIG, configBits());
  wreg(EN_AA, r.ack ? 0x01 : 0x00);
  wreg(EN_RXADDR, 0x01);
  // 2 байти (SETUP_AW = 0) за документацією «заборонено», але nRF24L01+ так працює — це відомий прийом пошуку чужих
  // пакетів: адреса 00 AA / 00 55 збігається з «тишею» перед преамбулою, і модуль ловить кадри з будь-якою адресою.
  const uint8_t aw = constrain(r.aw, 2, 5);
  wreg(SETUP_AW, (uint8_t)(aw - 2));
  // пауза перед повтором: 500 мкс, а на 250 кбіт/с — 1500 мкс (підтвердження з даними йде довше; менше — модуль
  // повторює, не дочекавшись ACK, і рахує «втрату», хоча голова пакет отримала)
  const uint8_t ard = r.rate == R250K ? 0x50 : 0x10;
  wreg(SETUP_RETR, r.ack ? (uint8_t)(ard | (r.retries & 0x0F)) : 0);
  wreg(RF_CH, r.ch & 0x7F);
  const uint8_t rate = r.rate == R2M ? 0x08 : r.rate == R250K ? 0x20 : 0x00;
  wreg(RF_SETUP, (uint8_t)(rate | ((r.power & 3) << 1)));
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

Tx send(const uint8_t* data, uint8_t len) {
  if (!s_present) return Tx::NotPresent;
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
  if (res != Tx::Ok) cmd(FLUSH_TX);
  wreg(STATUS, TX_DS | MAX_RT);
  if (back) mode(true);
  return res;
}

// Пакет на іншу адресу на тому ж каналі (модуль зуму): лише TX_ADDR і RX_ADDR_P0 (для підтвердження) — дві короткі
// записи, ~0,1 мс; потім адреса голови повертається. Канал/швидкість/CRC не чіпаємо — голова не чекає довше.
Tx sendTo(const uint8_t addr[5], const uint8_t* data, uint8_t len) {
  if (!s_present) return Tx::NotPresent;
  const uint8_t aw = constrain(s_r.aw, 3, 5);
  uint8_t a[5], b[5];
  for (int i = 0; i < aw; i++) { a[i] = addr[aw - 1 - i]; b[i] = s_r.addr[aw - 1 - i]; }
  wregN(TX_ADDR, a, aw); wregN(RX_ADDR_P0, a, aw);
  const Tx r = send(data, len);
  wregN(TX_ADDR, b, aw); wregN(RX_ADDR_P0, b, aw);
  return r;
}

Tx sendDpl(const uint8_t addr[5], const uint8_t* data, uint8_t len, uint8_t* ack, uint8_t& ackLen) {
  ackLen = 0;
  if (!s_present) return Tx::NotPresent;
  const uint8_t aw = constrain(s_r.aw, 3, 5);
  uint8_t a[5], b[5];
  for (int i = 0; i < aw; i++) { a[i] = addr[aw - 1 - i]; b[i] = s_r.addr[aw - 1 - i]; }
  const bool back = s_listen;
  if (s_listen) mode(false);
  wregN(TX_ADDR, a, aw); wregN(RX_ADDR_P0, a, aw);
  wreg(FEATURE, 0x06);                            // EN_DPL | EN_ACK_PAY
  if (reg(FEATURE) != 0x06) { const uint8_t k = 0x73; cmd(ACTIVATE, &k, nullptr, 1); wreg(FEATURE, 0x06); }
  wreg(DYNPD, 0x01);
  if (!s_r.ack) { wreg(EN_AA, 0x01); wreg(SETUP_RETR, (uint8_t)((s_r.rate == R250K ? 0x50 : 0x10) | 1)); }
  wreg(STATUS, RX_DR | TX_DS | MAX_RT);
  cmd(FLUSH_TX);
  cmd(FLUSH_RX);
  cmd(W_TX_PAYLOAD, data, nullptr, (uint8_t)constrain(len, 1, 32));
  if (s_ce >= 0) { digitalWrite(s_ce, HIGH); delayMicroseconds(15); digitalWrite(s_ce, LOW); }
  Tx res = Tx::Timeout;
  const uint32_t t0 = micros();
  while (micros() - t0 < 12000) {
    const uint8_t st = status();
    if (st & TX_DS) { res = Tx::Ok; break; }
    if (st & MAX_RT) { res = Tx::NoAck; break; }
    if (micros() - t0 < 1500) delayMicroseconds(100); else vTaskDelay(1);
  }
  if (res == Tx::Ok && !(reg(FIFO_STATUS) & 0x01)) {   // у підтвердженні були дані
    uint8_t w = 0;
    cmd(R_RX_PL_WID, nullptr, &w, 1);
    if (w >= 1 && w <= 32) { cmd(R_RX_PAYLOAD, nullptr, ack, w); ackLen = w; }
  }
  if (res != Tx::Ok) cmd(FLUSH_TX);
  cmd(FLUSH_RX);
  wreg(STATUS, RX_DR | TX_DS | MAX_RT);
  const bool dpl = s_r.payload == 0;               // назад — як у configure()
  wreg(FEATURE, dpl ? 0x04 : 0x00);
  wreg(DYNPD, dpl ? 0x01 : 0x00);
  if (!s_r.ack) { wreg(EN_AA, 0x00); wreg(SETUP_RETR, 0); }
  wregN(TX_ADDR, b, aw); wregN(RX_ADDR_P0, b, aw);
  if (back) mode(true);
  return res;
}

void listen(bool on) {
  if (!s_present) { s_listen = false; return; }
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
