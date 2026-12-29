// FZ-1 — блок привода фокуса и зума для BMPCC Control.
// Плата Nano LGT8F328P (внутренние 32 МГц), 2 × TMC2209, nRF24L01+ / Si24R1, экран SH1106 1,3" + ручка EC11 + ОК/НАЗАД.
// Управление: с блока (ручка, меню), по радио от моста BMPCC (программа, веб, пульт Fomako KC608 Pro через программу).
// Сборка и прошивка — ../build.sh и ../upload.sh (см. ЧИТАЙ.md, раздел «Прошивка»).
//
// Консоль USB, 115200, строки:
//   ?            состояние              z N / f N    зум / фокус со скоростью N % (−100..100, 0 — стоп)
//   gz N / gf N  в точку N (0..10000)   x            стоп обоих
//   lz A B / lf A B  пределы в микрошагах вручную   r1 HEX / r2 HEX  «пришёл пакет» v1 / v2 (печатает ответ)
//   nrf          регистры радио         tmc          регистры драйверов
//   addr HEX10   адрес в эфире          ch N         канал радио
//   save         записать настройки     dry          проверка на столе: оси «готовы» без 12 В (драйверы не отвечают)
#include <avr/wdt.h>
#include "config.h"
#include "motion.h"
#include "oled.h"
#include "radio.h"
#include "store.h"
#include "tmc.h"
#include "ui.h"

uint16_t g_vinMv = 0;                    // питание моторов, мВ
bool g_vinOk = false;                    // есть (больше 7,5 В)
bool g_posTrusted = false;               // положения с прошлого включения верны (записаны при выключении)

static bool s_dry = false;
static uint8_t s_curPending = 0;         // ток поменяли в меню — записать в драйверы, когда оси встанут
static uint8_t s_low = 0;
static uint16_t s_starts = 0;
static uint32_t s_tick, s_vinAt, s_vinOkAt, s_tmcAt, s_radioAt;

void applyCurrents() { s_curPending = 3; }

// ---- питание моторов: A6 через 47k/10k, опора АЦП — внутренние 4,096 В (не зависит от USB / 5 В)
static uint16_t readVin() {              // 4096 мВ · 57/10; первое чтение после ОК (A7) — отбросить
  analogRead(P_VIN);
  return (uint16_t)((uint32_t)analogRead(P_VIN) * 23347UL / 4095);
}

static void powerFail() {                // моторы встали без питания — запомнить положения, пока плата ещё жива
  motionHalt(AX_Z); motionHalt(AX_F);
  digitalWrite(P_EN, HIGH);
  g_tmcOk = 0;
  const int32_t z = motionPos(AX_Z), f = motionPos(AX_F);
  if (!cfg.clean || cfg.pos[AX_Z] != z || cfg.pos[AX_F] != f) {
    cfg.pos[AX_Z] = z; cfg.pos[AX_F] = f; cfg.clean = 1;
    storeSave();
  }
}

static void power(uint32_t now) {
  if (now - s_vinAt < 2) return;
  s_vinAt = now;
  const uint16_t v = readVin();
  g_vinMv = g_vinMv ? (uint16_t)(((uint32_t)g_vinMv * 3 + v) / 4) : v;   // показ — сглаженное
  if (g_vinOk) {
    if (v < 6800) { if (++s_low >= 2) { g_vinOk = false; s_low = 0; powerFail(); } }   // решает «сырое»: быстрее
    else s_low = 0;
  } else if (v > 7500) { g_vinOk = true; s_vinOkAt = now; s_tmcAt = 0; }
}

// ---- драйверы: настроить после появления питания, потом раз в 2 с проверять (пропал, перезапустился)
static void drivers(uint32_t now) {
  const bool idle = !motionMoving(AX_Z) && !motionMoving(AX_F);
  if (s_curPending && idle) {
    for (uint8_t i = 0; i < 2; i++) if ((s_curPending >> i & 1) && (g_tmcOk >> i & 1)) tmcCurrent(i);
    s_curPending = 0;
  }
  if (g_vinOk && idle && now - s_vinOkAt >= 150 && (s_tmcAt == 0 || now - s_tmcAt >= 2000) &&
      !motionLocal(AX_Z) && !motionLocal(AX_F)) {
    s_tmcAt = now;
    for (uint8_t i = 0; i < 2; i++) {
      const uint8_t b = (uint8_t)(1 << i);
      if (g_tmcOk & b) { if (!tmcCheck(i)) g_tmcOk &= (uint8_t)~b; }
      if (!(g_tmcOk & b) && tmcInit(i)) g_tmcOk |= b;
    }
  }
  digitalWrite(P_EN, (g_vinOk && g_tmcOk) ? LOW : HIGH);
  for (uint8_t i = 0; i < 2; i++) motionReady(i, s_dry || (g_vinOk && (g_tmcOk >> i & 1)));
}

// ---- консоль
static char s_line[48];
static uint8_t s_len = 0;

static int8_t nib(char c) {
  if (c >= '0' && c <= '9') return (int8_t)(c - '0');
  c = (char)(c | 0x20);
  return (c >= 'a' && c <= 'f') ? (int8_t)(c - 'a' + 10) : (int8_t)-1;
}
static uint8_t hexBytes(const char* s, uint8_t* out, uint8_t max) {
  uint8_t n = 0;
  for (;;) {
    while (*s == ' ') s++;
    const int8_t a = nib(s[0]);
    if (a < 0) break;
    const int8_t b = nib(s[1]);
    if (b < 0 || n >= max) break;
    out[n++] = (uint8_t)(a << 4 | b);
    s += 2;
  }
  return n;
}
static long num(const char*& s) {         // целое со знаком; s — за ним
  while (*s == ' ') s++;
  const bool neg = *s == '-';
  if (neg || *s == '+') s++;
  long v = 0;
  while (*s >= '0' && *s <= '9') v = v * 10 + (*s++ - '0');
  return neg ? -v : v;
}
static void hex8(uint8_t v) { if (v < 16) Serial.print('0'); Serial.print(v, HEX); }

static void printAxis(uint8_t ax) {
  Serial.print(ax == AX_Z ? F("zoom pos=") : F(" | focus pos="));
  Serial.print(motionPos(ax));
  Serial.print(F(" p10k=")); Serial.print(motionPos10k(ax));
  Serial.print(F(" lim=")); Serial.print(cfg.ax[ax].lo); Serial.print(F("..")); Serial.print(cfg.ax[ax].hi);
  Serial.print(cfg.ax[ax].cal ? F(" cal") : F(" nocal"));
  Serial.print(F(" mv=")); Serial.print(motionMoving(ax));
  Serial.print(F(" rdy=")); Serial.print(motionIsReady(ax));
}

static void status() {
  printAxis(AX_Z); printAxis(AX_F);
  Serial.print(F("\nvin=")); Serial.print(g_vinMv); Serial.print(F("mV ok=")); Serial.print(g_vinOk);
  Serial.print(F(" tmc=")); Serial.print(g_tmcOk);
  Serial.print(F(" nrf=")); Serial.print(g_radioPresent);
  Serial.print(F(" rx=")); Serial.print(g_radioRx); Serial.print(F(" bad=")); Serial.print(g_radioBad);
  Serial.print(F(" proto=")); Serial.print(g_radioProto);
  Serial.print(F(" ch=")); Serial.print(cfg.ch); Serial.print(F(" addr="));
  for (uint8_t i = 0; i < 5; i++) hex8(cfg.addr[i]);
  Serial.print(F(" oled=")); Serial.print(oledOk());
  Serial.print(F(" clean=")); Serial.print(cfg.clean); Serial.print(F(" trust=")); Serial.print(g_posTrusted);
  Serial.print(F(" lock=")); Serial.print(cfg.lock); Serial.print(F(" dry=")); Serial.println(s_dry);
}

static void tmcDump() {
  static const uint8_t R[] = {0x00, 0x01, 0x02, 0x06, 0x6C, 0x6F};   // GCONF GSTAT IFCNT IOIN CHOPCONF DRV_STATUS
  for (uint8_t ax = 0; ax < 2; ax++) {
    Serial.print(ax == AX_Z ? F("zoom(1):") : F("focus(0):"));
    for (uint8_t i = 0; i < sizeof R; i++) {
      uint32_t v;
      Serial.print(' '); hex8(R[i]); Serial.print('=');
      if (tmcRead(ax, R[i], v)) Serial.print(v, HEX); else Serial.print('-');
    }
    Serial.println();
  }
}

static void command(char* l) {
  char* a = strchr(l, ' ');
  if (a) *a++ = 0; else a = l + strlen(l);
  const char* e = a;
  const long n = num(e);
  const long n2 = num(e);
  const int8_t sp = (int8_t)constrain(n, -100, 100);
  uint8_t d[32];
  if (!strcmp_P(l, PSTR("?"))) status();
  else if (!strcmp_P(l, PSTR("z"))) motionSpeed(AX_Z, sp, SRC_CONSOLE);
  else if (!strcmp_P(l, PSTR("f"))) motionSpeed(AX_F, sp, SRC_CONSOLE);
  else if (!strcmp_P(l, PSTR("gz")) || !strcmp_P(l, PSTR("gf")))
    Serial.println(motionGoto(l[1] == 'z' ? AX_Z : AX_F, (uint16_t)constrain(n, 0, 10000), 50, SRC_CONSOLE)
                       ? F("ok") : F("no: limits not set or axis not ready"));
  else if (!strcmp_P(l, PSTR("x"))) { motionStop(AX_Z); motionStop(AX_F); }
  else if (!strcmp_P(l, PSTR("lz")) || !strcmp_P(l, PSTR("lf"))) {
    if (n2 - n < 200) { Serial.println(F("no: need B - A >= 200")); return; }
    AxisCfg& c = cfg.ax[l[1] == 'z' ? AX_Z : AX_F];
    c.lo = n; c.hi = n2; c.cal = 1;
    g_posTrusted = true;
    storeSave();
    Serial.println(F("ok"));
  }
  else if (!strcmp_P(l, PSTR("r1")) || !strcmp_P(l, PSTR("r2"))) radioInject((uint8_t)(l[1] - '0'), d, hexBytes(a, d, sizeof d));
  else if (!strcmp_P(l, PSTR("nrf"))) radioDump();
  else if (!strcmp_P(l, PSTR("tmc"))) tmcDump();
  else if (!strcmp_P(l, PSTR("addr"))) {
    if (hexBytes(a, d, 5) != 5) { Serial.println(F("no: 10 hex digits")); return; }
    memcpy(cfg.addr, d, 5); radioBegin(); storeSave(); Serial.println(F("ok"));
  }
  else if (!strcmp_P(l, PSTR("ch"))) {
    if (n < 0 || n > 125) { Serial.println(F("no: 0..125")); return; }
    cfg.ch = (uint8_t)n; radioBegin(); storeSave(); Serial.println(F("ok"));
  }
  else if (!strcmp_P(l, PSTR("save"))) { storeSave(); Serial.println(F("ok")); }
  else if (!strcmp_P(l, PSTR("dry"))) { s_dry = !s_dry; Serial.print(F("dry=")); Serial.println(s_dry); }
  else if (*l) Serial.println(F("? z f gz gf x lz lf r1 r2 nrf tmc addr ch save dry"));
}

static void console() {
  while (Serial.available()) {
    const char c = (char)Serial.read();
    if (c == '\r' || c == '\n') { s_line[s_len] = 0; if (s_len) command(s_line); s_len = 0; }
    else if (s_len < sizeof s_line - 1) s_line[s_len++] = c;
  }
}

void setup() {
  pinMode(P_EN, OUTPUT);
  digitalWrite(P_EN, HIGH);              // драйверы выключены, пока не настроены
  Serial.begin(115200);
  analogReference(INTERNAL4V096);
  analogReadResolution(12);
  const bool loaded = storeLoad();
  if (!loaded) storeDefaults();
  g_posTrusted = cfg.clean;
  motionBegin();
  tmcBegin();
  uiBegin();
  radioBegin();
  analogRead(P_VIN);                     // первое чтение после смены опоры — отбросить
  Serial.print(F("FZ-1 fw")); Serial.print(FZ_FW);
  Serial.print(loaded ? F(" cfg ok") : F(" cfg defaults"));
  Serial.print(F(" nrf=")); Serial.print(g_radioPresent);
  Serial.print(F(" oled=")); Serial.println(oledOk());
  wdt_enable(WDTO_1S);                   // программа зависла (шина, сбой) — перезапуск: моторы встанут
}

void loop() {
  wdt_reset();
  const uint32_t now = millis();
  if (now != s_tick) {                   // раз в 1 мс
    s_tick = now;
    motionUpdate();
    power(now);
    drivers(now);
    if (g_motionStarts != s_starts) {    // первое движение после «чистой» записи — пометить «положение не записано»
      s_starts = g_motionStarts;
      if (cfg.clean) { cfg.clean = 0; storeSave(); }
    }
    if (now - s_radioAt >= 1000) { s_radioAt = now; radioCheck(); }
  }
  radioPoll();
  uiTick();
  console();
}
