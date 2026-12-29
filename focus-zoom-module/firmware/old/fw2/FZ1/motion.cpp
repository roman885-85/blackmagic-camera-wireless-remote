#include "motion.h"
#include <util/atomic.h>
#include "store.h"

static volatile int32_t s_pos[2];
static volatile uint16_t s_rate[2];      // шагов за такт × 65536
static volatile uint8_t s_neg[2];        // 1 — идём к меньшим номерам
static volatile int16_t s_enc;           // переходы квадратуры
volatile uint16_t g_motionStarts = 0;

enum : uint8_t { M_IDLE, M_SPEED, M_POS };
struct Ax {
  float v;                               // скорость сейчас, микрошаг/с (со знаком)
  float vt;                              // цель режима скорости
  float vpos;                            // предел скорости режима «в точку»
  int32_t tgt;                           // цель режима «в точку»
  uint32_t last;                         // последняя команда (мёртвая рука радио)
  uint32_t localAt;                      // последнее касание ручки
  uint8_t mode, src;
  bool free, ready;
};
static Ax s_ax[2];
static uint32_t s_us;

static const int8_t ENC_T[16] PROGMEM = {0, -1, 1, 0, 1, 0, 0, -1, -1, 0, 0, 1, 0, 1, -1, 0};

ISR(TIMER1_COMPA_vect) {
  static uint16_t a0, a1;
  static uint8_t div, est;
  uint16_t r = s_rate[0];
  if (r) { const uint16_t n = a0 + r; if (n < a0) { PORTD ^= _BV(6); if (s_neg[0]) s_pos[0]--; else s_pos[0]++; } a0 = n; }
  r = s_rate[1];
  if (r) { const uint16_t n = a1 + r; if (n < a1) { PORTD ^= _BV(4); if (s_neg[1]) s_pos[1]--; else s_pos[1]++; } a1 = n; }
  if (++div >= (uint8_t)(TICK_HZ / 1000)) {             // 1 кГц — ручка
    div = 0;
    est = (uint8_t)(((est << 2) | ((PIND >> 2) & 3)) & 0x0F);
    s_enc += (int8_t)pgm_read_byte(&ENC_T[est]);
  }
}

static void dirPin(uint8_t ax, uint8_t hi) {             // sbi/cbi — не мешают прерыванию, что щёлкает STEP на PORTD
  if (ax == AX_Z) { if (hi) PORTD |= _BV(7); else PORTD &= (uint8_t)~_BV(7); }
  else { if (hi) PORTD |= _BV(5); else PORTD &= (uint8_t)~_BV(5); }
}

void motionBegin() {
  pinMode(P_STEP_Z, OUTPUT); pinMode(P_DIR_Z, OUTPUT);
  pinMode(P_STEP_F, OUTPUT); pinMode(P_DIR_F, OUTPUT);
  pinMode(P_ENC_A, INPUT_PULLUP); pinMode(P_ENC_B, INPUT_PULLUP);
  for (uint8_t i = 0; i < 2; i++) {
    s_pos[i] = cfg.pos[i];
    s_neg[i] = 0;
    dirPin(i, cfg.ax[i].inv);
  }
  TCCR1A = 0;
  TCCR1B = _BV(WGM12) | _BV(CS10);                       // CTC, без делителя
  OCR1A = (uint16_t)(F_CPU / TICK_HZ - 1);
  TCNT1 = 0;
  TIMSK1 = _BV(OCIE1A);
  s_us = micros();
}

int32_t motionPos(uint8_t ax) {
  int32_t p;
  ATOMIC_BLOCK(ATOMIC_RESTORESTATE) { p = s_pos[ax]; }
  return p;
}

uint16_t motionPos10k(uint8_t ax) {
  const AxisCfg& c = cfg.ax[ax];
  if (!c.cal || c.hi <= c.lo) return 0xFFFF;
  const int32_t p = motionPos(ax);
  if (p <= c.lo) return 0;
  if (p >= c.hi) return 10000;
  return (uint16_t)((float)(p - c.lo) * 10000.0f / (float)(c.hi - c.lo) + 0.5f);
}

bool motionMoving(uint8_t ax) { return s_ax[ax].v != 0 || s_ax[ax].mode == M_POS; }   // у предела под командой — стоит
bool motionIsReady(uint8_t ax) { return s_ax[ax].ready; }
bool motionLocal(uint8_t ax) { return millis() - s_ax[ax].localAt < 1000; }

void motionHalt(uint8_t ax) {
  Ax& x = s_ax[ax];
  cli(); s_rate[ax] = 0; sei();
  x.v = 0; x.vt = 0; x.mode = M_IDLE;
}

void motionReady(uint8_t ax, bool r) {
  if (!r && s_ax[ax].ready) motionHalt(ax);
  s_ax[ax].ready = r;
}

void motionFree(uint8_t ax, bool f) { s_ax[ax].free = f; }

void motionApplyDir() {
  for (uint8_t i = 0; i < 2; i++) { cli(); dirPin(i, s_neg[i] ^ cfg.ax[i].inv); sei(); }
}

static bool blocked(uint8_t ax, uint8_t src) {           // мост не перебивает ручку и отключённый приём
  return src == SRC_RADIO && (cfg.lock || motionLocal(ax));
}

static void start(Ax& x) { if (x.mode == M_IDLE && x.v == 0) g_motionStarts++; }

void motionSpeed(uint8_t ax, int8_t pct, uint8_t src) {
  Ax& x = s_ax[ax];
  if (blocked(ax, src)) return;
  if (pct == 0) {
    if (x.mode == M_SPEED || (x.mode == M_POS && x.src == src)) { x.mode = M_SPEED; x.vt = 0; }
    x.last = millis();
    return;
  }
  if (!x.ready) return;
  if (pct > 100) pct = 100;
  if (pct < -100) pct = -100;
  start(x);
  x.mode = M_SPEED; x.src = src; x.last = millis();
  x.vt = pct * 0.01f * cfg.ax[ax].vmax * USTEP;
}

void motionJog(uint8_t ax, int32_t d) {
  Ax& x = s_ax[ax];
  x.localAt = millis();
  if (!x.ready || d == 0) return;
  if (x.mode != M_POS || x.src != SRC_LOCAL) { start(x); x.tgt = motionPos(ax); }
  x.tgt += d;
  const AxisCfg& c = cfg.ax[ax];
  if (c.cal && !x.free) {                 // не за предел; а если ось уже за ним — не тянуть её назад против ручки
    const int32_t p = motionPos(ax);
    const int32_t hi = c.hi > p ? c.hi : p, lo = c.lo < p ? c.lo : p;
    if (x.tgt > hi) x.tgt = hi;
    if (x.tgt < lo) x.tgt = lo;
  }
  x.vpos = (float)c.vmax * USTEP;
  x.mode = M_POS; x.src = SRC_LOCAL;
}

bool motionGoto(uint8_t ax, uint16_t p10k, uint8_t sp, uint8_t src) {
  Ax& x = s_ax[ax];
  const AxisCfg& c = cfg.ax[ax];
  if (!c.cal || !x.ready || blocked(ax, src)) return false;
  if (p10k > 10000) p10k = 10000;
  if (sp < 1) sp = 1;
  if (sp > 100) sp = 100;
  start(x);
  x.tgt = c.lo + (int32_t)((float)(c.hi - c.lo) * p10k / 10000.0f + 0.5f);
  x.vpos = sp * 0.01f * c.vmax * USTEP;
  x.mode = M_POS; x.src = src; x.last = millis();
  return true;
}

void motionStop(uint8_t ax) {
  Ax& x = s_ax[ax];
  if (x.mode != M_IDLE) { x.mode = M_SPEED; x.vt = 0; }
}

static __attribute__((noinline)) float brake(float a, int32_t room) {   // скорость, с которой ещё можно встать через room шагов
  return room > 0 ? sqrtf(2.0f * a * (float)room) : 0.0f;
}

void motionUpdate() {
  const uint32_t now = micros();
  float dt = (now - s_us) * 1e-6f;
  s_us = now;
  if (dt > 0.02f) dt = 0.02f;
  const float a = (float)cfg.accel * USTEP;
  const uint32_t ms = millis();
  for (uint8_t i = 0; i < 2; i++) {
    Ax& x = s_ax[i];
    const AxisCfg& c = cfg.ax[i];
    if (!x.ready) continue;
    const int32_t p = motionPos(i);
    if (x.mode == M_SPEED && x.src == SRC_RADIO && ms - x.last > 300) x.vt = 0;   // мост замолчал — стоп
    // наибольшая скорость вверх (up) и вниз (dn) по положению: успеть встать на пределе и в цели
    float up = 1e9f, dn = 1e9f, vd = 0;
    if (c.cal && !x.free) { up = brake(a, c.hi - p); dn = brake(a, p - c.lo); }
    if (x.mode == M_SPEED) vd = x.vt;
    else if (x.mode == M_POS) {
      const int32_t d = x.tgt - p;
      if (d == 0) { x.v = 0; x.mode = M_IDLE; }
      else if (d > 0) { const float b = brake(a, d); if (b < up) up = b; vd = x.vpos; }
      else { const float b = brake(a, -d); if (b < dn) dn = b; vd = -x.vpos; }
    }
    if (vd > up) vd = up;
    if (vd < -dn) vd = -dn;
    float dv = vd - x.v;
    const float lim = a * dt;
    if (dv > lim) dv = lim; else if (dv < -lim) dv = -lim;
    float v = x.v + dv;
    if (v > up) v = up;                    // торможение запаздывает на такт — не проскочить цель и предел
    if (v < -dn) v = -dn;
    x.v = v;
    if (x.mode == M_SPEED && x.vt == 0 && x.v > -2.0f && x.v < 2.0f) { x.v = 0; x.mode = M_IDLE; }
    const uint8_t neg = x.v < 0;
    const float av = neg ? -x.v : x.v;
    const uint16_t r = av >= (float)TICK_HZ ? 65535 : (uint16_t)(av * (65536.0f / TICK_HZ));
    cli();
    if (neg != s_neg[i]) { s_neg[i] = neg; dirPin(i, neg ^ c.inv); }
    s_rate[i] = r;
    sei();
  }
}

int16_t encTake() {
  static int16_t rem;
  int16_t raw;
  ATOMIC_BLOCK(ATOMIC_RESTORESTATE) { raw = s_enc; s_enc = 0; }
  rem += raw;
  const int16_t d = rem / ENC_PER_DETENT;
  rem -= d * ENC_PER_DETENT;
  return d;
}
