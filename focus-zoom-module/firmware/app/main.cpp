// FZ-1 — старт, головний цикл, живлення, драйвери, консоль. Опис програми — app.h.
#include "app.h"
#include <avr/wdt.h>

uint16_t g_mv = 0;
bool g_vinOk = false, g_trust = false;

static bool s_dry = false;                                // консоль: рух без живлення моторів (перевірка на столі)
static uint8_t s_cur = 0, s_low = 0;                      // струми чекають запису; низьких замірів поспіль
static uint8_t s_vinFor = 0, s_drv = 0;                   // живлення є стільки сотих секунди (до 255); до перевірки драйверів
static bool s_slaves = false;                             // драйверам уже сказано про паузу перед відповіддю

uint16_t now16() { cli(); const uint16_t t = g_ms; sei(); return t; }

// ---- виміри: опора 4,096 В, 12 біт, два перетворення з протилежним знаком зсуву (як у ядрі lgt8fx)
static uint16_t conv() { ADCSRA |= _BV(ADSC); while (ADCSRA & _BV(ADSC)) {} return ADC; }
uint16_t adcRead(uint8_t ch) {
  ADMUX = ch;
  ADCSRC_ |= _BV(5);
  uint16_t v = conv();
  ADCSRC_ &= (uint8_t)~_BV(5);
  v = (uint16_t)((v + conv()) >> 1);
  return (uint16_t)(v - (v >> 7));
}

static bool standing() { return !motionMoving(AX_Z) && !motionMoving(AX_F); }
static void keep() {                                      // місця кілець — у «EEPROM», якщо змінилися
  motionFlip();
  const int32_t z = motionPos(AX_Z), f = motionPos(AX_F);
  if (cfg.clean && cfg.pos[AX_Z] == z && cfg.pos[AX_F] == f && !g_dirty) return;
  cfg.pos[AX_Z] = z; cfg.pos[AX_F] = f; cfg.clean = 1;
  storeSave();
}

static void power() {                                     // щомілісекунди
  adcRead(CH_VIN);                                        // перше після іншого каналу — відкинути
  const uint16_t v = (uint16_t)((uint32_t)adcRead(CH_VIN) * 23347UL / 4095);   // 4096 мВ · 57 / 10
  g_mv = g_mv ? (uint16_t)(((uint32_t)g_mv * 3 + v) / 4) : v;
  if (!g_vinOk) {
    if (v > 7500) { g_vinOk = true; s_vinFor = 0; s_drv = 0; s_slaves = false; }
  } else if (v >= 6800) s_low = 0;
  else if (++s_low >= 3) {                                // зникло: мотори стали — записати місця, поки плата ще жива
    s_low = 0; g_vinOk = false;
    motionHalt(AX_Z); motionHalt(AX_F);
    PORTB |= _BV(P_EN);
    g_tmcOk = 0;
    keep();
  }
}

void applyCurrents() { s_cur = 3; }
void driversReset() { g_tmcOk = 0; s_drv = 0; }

static void drivers() {                                   // кожні 10 мс
  if (s_drv) s_drv--;
  if (g_vinOk && s_vinFor < 15) { s_vinFor++; s_drv = 0; }   // 0,15 с після ввімкнення: конденсатори, старт драйверів
  else if (g_vinOk && standing() && !motionLocal(AX_Z) && !motionLocal(AX_F)) {
    if (s_cur) { for (uint8_t i = 0; i < 2; i++) if (g_tmcOk >> i & 1) tmcCurrent(i); s_cur = 0; }
    if (!s_drv) {
      s_drv = 200;                                        // що 2 с: справні — перевірити, решту — налаштувати
      if (!s_slaves) { s_slaves = true; tmcSlaves(); }
      for (uint8_t i = 0; i < 2; i++) {
        const uint8_t b = (uint8_t)(1 << i);
        if (g_tmcOk & b && !tmcCheck(i)) { g_tmcOk &= (uint8_t)~b; tmcSlaves(); }   // перезапускався — і пауза скинута
        if (!(g_tmcOk & b) && tmcInit(i)) g_tmcOk |= b;
      }
    }
  }
  if (g_vinOk && g_tmcOk) PORTB &= (uint8_t)~_BV(P_EN); else PORTB |= _BV(P_EN);
  for (uint8_t i = 0; i < 2; i++) motionReady(i, axOn(i) && (s_dry || (g_vinOk && (g_tmcOk >> i & 1))));
}

void enterLoader(uint8_t why) {                           // оновлення: м’яко стати, запам’ятати місця, далі — резидент
  motionStop(AX_Z); motionStop(AX_F);
  const uint16_t t = now16();
  while (!standing() && !past(t, 1500)) wdt_reset();
  motionHalt(AX_Z); motionHalt(AX_F);
  PORTB |= _BV(P_EN);
  wdt_reset();
  keep();
  cli();
  TIMSK1 = 0; UCSR0B = 0;
  r_loader(why);
}

// ---- консоль: 115200, 8N1. Прийом — через переривання (один запис), відповідь — на місці
static volatile uint8_t s_in = 0;
static char s_ring[64];
static volatile uint8_t s_out = 0;
static volatile bool s_lost = false;
static uint8_t s_len = 0;
static char s_line[48];
extern "C" void uart_isr() __attribute__((signal, used, externally_visible));
void uart_isr() {
  if (UCSR0A & (_BV(DOR0) | _BV(FE0))) s_lost = true;     // запис у «EEPROM» зупиняє процесор на 12 мс — знаки пропали
  const uint8_t i = s_in, n = (uint8_t)((i + 1) & 63);
  s_ring[i] = (char)UDR0;
  if (n == s_out) s_lost = true; else s_in = n;
}

static void ch(char c) { while (!(UCSR0A & _BV(UDRE0))) {} UDR0 = c; }
void say(const char* p) { char c; while ((c = (char)pgm_read_byte(p++))) ch(c); }
static void ram(const char* p) { while (*p) ch(*p++); }
void sayNum(int32_t v) { char b[12]; dec(b, v); ram(b); }
void sayHex(uint32_t v, uint8_t digits) {
  uint8_t k = 8;
  while (k > digits && !(v >> 28)) { v <<= 4; k--; }
  while (k--) { const uint8_t d = (uint8_t)(v >> 28); v <<= 4; ch((char)(d < 10 ? '0' + d : 'A' - 10 + d)); }
}
static void val(const char* p, int32_t v) { say(p); sayNum(v); }
static void nl() { say(PSTR("\r\n")); }
static void ok(bool y, const char* no) { if (y) say(PSTR("ok")); else { say(PSTR("no: ")); say(no); } nl(); }

static void hello(bool loaded) {
  val(PSTR("FZ-1 fw"), FZ_FW);
  say(loaded ? PSTR(" cfg ok") : PSTR(" cfg defaults"));
  val(PSTR(" nrf="), g_radio); val(PSTR(" oled="), g_oled);
  say(PSTR(" ver=")); say((const char*)(APP_BASE + 12));
  nl();
}

static void status() {
  for (uint8_t i = 0; i < 2; i++) {
    const AxisCfg& c = cfg.ax[i];
    val(i ? PSTR(" | focus pos=") : PSTR("zoom pos="), motionPos(i));
    val(PSTR(" p10k="), motionPos10k(i));
    val(PSTR(" lim="), c.lo); val(PSTR(".."), c.hi); say(c.cal ? PSTR(" cal") : PSTR(" nocal"));
    val(PSTR(" mv="), motionMoving(i)); val(PSTR(" rdy="), motionIsReady(i));
  }
  nl();
  val(PSTR("vin="), g_mv); val(PSTR("mV ok="), g_vinOk); val(PSTR(" tmc="), g_tmcOk);
  val(PSTR(" nrf="), g_radio); val(PSTR(" rx="), (int32_t)g_rxN); val(PSTR(" bad="), g_rxBad); val(PSTR(" proto="), g_rxProto);
  val(PSTR(" ch="), cfg.ch); say(PSTR(" addr="));
  for (uint8_t i = 0; i < 5; i++) sayHex(cfg.addr[i], 2);
  val(PSTR(" oled="), g_oled); val(PSTR(" clean="), cfg.clean); val(PSTR(" trust="), g_trust);
  val(PSTR(" lock="), cfg.lock); val(PSTR(" dry="), s_dry); val(PSTR(" mode="), cfg.mode);
  nl();
}

static void tmcDump() {
  static const uint8_t R[] PROGMEM = {0x00, 0x01, 0x02, 0x06, 0x6C, 0x6F};   // GCONF GSTAT IFCNT IOIN CHOPCONF DRV_STATUS
  for (uint8_t ax = 0; ax < 2; ax++) {
    say(ax ? PSTR("focus(0):") : PSTR("zoom(1):"));
    for (uint8_t i = 0; i < sizeof R; i++) {
      const uint8_t r = pgm_read_byte(&R[i]);
      uint32_t v;
      ch(' '); sayHex(r, 2); ch('=');
      if (tmcRead(ax, r, v)) sayHex(v, 1); else ch('-');
    }
    nl();
  }
}

static uint8_t hexBytes(const char* s, uint8_t* out, uint8_t max) {
  uint8_t n = 0;                                          // пів-байтів
  for (; *s && n < max * 2; s++) {
    if (*s == ' ') continue;
    uint8_t d = (uint8_t)(*s - '0');
    if (d > 9) { d = (uint8_t)((*s | 0x20) - 'a' + 10); if (d < 10 || d > 15) break; }
    out[n >> 1] = n & 1 ? (uint8_t)(out[n >> 1] | d) : (uint8_t)(d << 4);
    n++;
  }
  return n >> 1;
}
static int32_t num(const char*& s, uint8_t frac) {        // число зі знаком; frac — стільки цифр після крапки
  while (*s == ' ') s++;
  const bool neg = *s == '-';
  if (neg || *s == '+') s++;
  int32_t v = 0;
  bool dot = false;
  for (;; s++) {
    if (*s == '.' && frac && !dot) { dot = true; continue; }
    const uint8_t d = (uint8_t)(*s - '0');
    if (d > 9) break;
    if (dot) { if (!frac) continue; frac--; }
    v = v * 10 + d;
  }
  while (frac--) v *= 10;
  return neg ? -v : v;
}

static const char CMDS[] PROGMEM = "? z f gz gf x lz lf r1 r2 nrf tmc addr ch save dry set";
enum : uint8_t { C_ST, C_Z, C_F, C_GZ, C_GF, C_X, C_LZ, C_LF, C_R1, C_R2, C_NRF, C_TMC, C_ADDR, C_CH, C_SAVE, C_DRY, C_SET };
static void changedNow() { changed(); storeSave(); }

static void command(const char* l) {
  const char* p = CMDS;
  uint8_t k = 0;
  for (;; k++) {                                          // слово до пробілу — у списку
    const char* a = l;
    char c;
    while ((c = (char)pgm_read_byte(p)) > ' ' && c == *a) { p++; a++; }
    if (c <= ' ' && (*a == ' ' || !*a)) { l = a; break; }
    while ((c = (char)pgm_read_byte(p)) > ' ') p++;
    if (!c) { say(CMDS); nl(); return; }
    p++;
  }
  const char* e = l;
  uint8_t d[32];
  const uint8_t ax = !(k & 1);                            // z — непарні номери, f — парні
  switch (k) {
    case C_ST: status(); break;
    case C_Z: case C_F: { const int32_t v = num(e, 2); motionSpeed(ax, v > 10000 ? 10000 : v < -10000 ? -10000 : (int16_t)v, SRC_CONSOLE); break; }
    case C_GZ: case C_GF: {
      const int32_t v = num(e, 0);
      ok(motionGoto(ax, v < 0 ? 0 : v > 10000 ? 10000 : (uint16_t)v, 5000, SM_OWN, SRC_CONSOLE), PSTR("limits not set or axis not ready"));
      break;
    }
    case C_X: motionStop(AX_Z); motionStop(AX_F); break;
    case C_LZ: case C_LF: {
      const int32_t a = num(e, 0), b = num(e, 0);
      const bool y = b - a >= 200;
      if (y) { AxisCfg& c = cfg.ax[k == C_LZ ? AX_Z : AX_F]; c.lo = a; c.hi = b; c.cal = 1; g_trust = true; changedNow(); }
      ok(y, PSTR("need B - A >= 200"));
      break;
    }
    case C_R1: case C_R2: {
      radioPacket((uint8_t)(k - C_R1 + 1), d, hexBytes(l, d, sizeof d));
      say(PSTR("ack: "));
      const uint8_t n = radioStatus(d);
      for (uint8_t i = 0; i < n; i++) sayHex(d[i], 2);
      nl();
      break;
    }
    case C_NRF: radioDump(); break;
    case C_TMC: tmcDump(); break;
    case C_ADDR: {
      const bool y = hexBytes(l, d, 5) == 5;
      if (y) { memcpy(cfg.addr, d, 5); radioBegin(); changedNow(); }
      ok(y, PSTR("10 hex digits"));
      break;
    }
    case C_CH: {
      const int32_t v = num(e, 0);
      const bool y = v >= 0 && v <= 125;
      if (y) { cfg.ch = (uint8_t)v; radioBegin(); changedNow(); }
      ok(y, PSTR("0..125"));
      break;
    }
    case C_SAVE: storeSave(); ok(true, nullptr); break;
    case C_DRY: s_dry = !s_dry; val(PSTR("dry="), s_dry); nl(); break;
    case C_SET: {                                         // set N V — пункт меню N (app.h) = V
      const int32_t n = num(e, 0), v = num(e, 0);
      const bool y = n >= I_MODE && n <= I_LANG;
      if (y) {
        int16_t lo, hi, st;
        rangeOf((uint8_t)n, lo, hi, st);
        setVal((uint8_t)n, v < lo ? lo : v > hi ? hi : (int16_t)v);
        changed();
      }
      ok(y, PSTR("item"));
      break;
    }
  }
}

static void console() {
  while (s_out != s_in) {
    const char c = s_ring[s_out];
    s_out = (uint8_t)((s_out + 1) & 63);
    if (c == '\r' || c == '\n') {
      s_line[s_len] = 0;
      if (s_lost) { s_lost = false; say(PSTR("again\r\n")); }              // половину команди не виконувати
      else if (s_len) command(s_line);
      s_len = 0;
    }
    else if (s_len < sizeof s_line - 1) s_line[s_len++] = c;
  }
}

int main() {
  UCSR0A = _BV(U2X0); UBRR0 = 34;                         // 114 286 бод
  UCSR0B = _BV(RXCIE0) | _BV(RXEN0) | _BV(TXEN0);
  ADCSRD_ = (uint8_t)((ADCSRD_ & 0xF0) | _BV(6));         // опора 4,096 В
  DACON_ = (uint8_t)((DACON_ & 0x0C) | 2);
  VCAL_ = VCAL3_;
  ADCSRA = _BV(ADEN) | _BV(ADPS2);
  adcRead(CH_VIN);

  const bool loaded = storeLoad();
  const uint8_t mark = pgm_read_byte(APP_BASE + 4);       // молодший байт CRC програми: інша — щойно оновили
  const bool fresh = loaded && cfg.r3 != mark;
  if (cfg.r3 != mark) { cfg.r3 = mark; g_dirty = true; }
  g_trust = cfg.clean;
  motionBegin();
  sei();
  radioBegin();
  uiBegin(fresh);
  hello(loaded);

  uint16_t ms = now16(), sec = ms, ten = ms;
  uint8_t alive = 0;
  for (;;) {
    wdt_reset();
    if (now16() != ms) {
      ms = now16();
      motionFlip();
      power();
      if (past(ten, 10)) { ten = ms; drivers(); }
      if (past(sec, 1000)) {
        sec += 1000;
        radioCheck();
        if (alive < 5 && ++alive == 5) *(volatile uint16_t*)RAM_NOTE = 0;   // прожила 5 с — справна (резидент рахує перезапуски)
        if (g_dirty && !uiEditing() && standing()) storeSave();
      }
    }
    radioPoll();
    uiTick();
    console();
  }
}
