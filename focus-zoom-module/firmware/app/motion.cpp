// FZ-1 — рух. Щомілісекунди (motionTick) для кожної осі:
//   1) «хід» p іде до заданої швидкості з обмеженим прискоренням і гальмує рівно так, щоб стати в точці чи на межі;
//   2) ковзне середнє ходу за вікно 32·ts мс робить із трапеції S-криву: старт, зміна швидкості й зупинка — без ривка.
//      Середнє ніколи не виходить за місця, де був хід, тож межі тримаються точно;
//   3) кроки (step.S) ідуть за середнім зі сталою часу 16 мс.
// Лише цілі числа: місце — Q8 мікрокроку, швидкість — Q16 мікрокроку/мс, прискорення — Q16 мікрокроку/мс².
#include "app.h"

#define HARD (4000000L << 8)             // межі не задані: ±4 млн мікрокроків (десятки обертів кільця) — запас розрядності
enum : uint8_t { M_IDLE, M_SPEED, M_POS };

struct Axis {
  int32_t p, v;                          // хід і його швидкість
  int32_t want;                          // M_SPEED — задана швидкість зі знаком; M_POS — найбільша
  int32_t goal, lo, hi;
  int32_t ref, pav, inc;                 // вихід: місце зараз; середнє вікна й останній його приріст (Q8)
  int32_t step, vel, dv;                 // той самий приріст за мс; швидкість виходу і її зміна щомілісекунди (Q16)
  int32_t sum, acc;                      // сума вікна; хід, ще не переданий у вікно
  int16_t ring[32];                      // прирости ходу за ts мс, Q4
  uint16_t a, amax;                      // прискорення: за плавністю і найбільше
  uint16_t local, dead;                  // мс: ручку крутили; без команди моста ще можна їхати (0,4 с)
  uint8_t ts, req, k, i, vr, sr, rem;    // ts — чинне, req — замовлене; vr, sr, rem — остачі
  uint8_t mode, src;
  bool ready, free;
  volatile bool moving;
  uint8_t inv;                           // реверс, з яким вісь їде зараз; замовлений — cfg.ax[].inv (motionFlip)
};
static Axis s_ax[2];

// Поки змінюють рух, motionTick не заходить (step.S рахує пропуски) — і наздоганяє одразу після.
struct Hold {
  Hold() { g_busy = 1; __asm__ __volatile__("" ::: "memory"); }
  ~Hold() {
    __asm__ __volatile__("" ::: "memory");
    for (;;) { cli(); if (!g_miss) { g_busy = 0; sei(); return; } g_miss--; sei(); motionTick(); }
  }
};

static int32_t vmaxQ(uint8_t ax) { return (int32_t)(((uint32_t)cfg.ax[ax].vmax * 67109UL) >> 7); }   // повних кроків/с → Q16

static int32_t brake(uint16_t a, int32_t room) {          // найбільша швидкість, з якої ще можна стати за room
  if (room <= 0) return 0;
  uint32_t r = (uint32_t)room, v;
  if (r < 0x40000UL) v = (uint32_t)isqrt30(r * a >> 1) << 5;
  else { r >>= 8; if (r > 0xFFFF) r = 0xFFFF; v = (uint32_t)isqrt30(r * a >> 1) << 9; }
  if (room < 0x1000 && v > (uint32_t)room << 8) v = (uint32_t)room << 8;   // за одну мс — не далі цілі
  return (int32_t)v;
}

static void out(uint8_t ax, uint16_t rate, bool back) {   // швидкість кроків і DIR — разом, між двома тактами
  volatile Dda& d = g_dda[ax];
  const uint8_t z = back && rate ? 0xFF : 0;
  if (z) rate = (uint16_t)-rate;
  const bool dir = back != (s_ax[ax].inv != 0);
  cli();
  d.rate[0] = (uint8_t)rate; d.rate[1] = (uint8_t)(rate >> 8); d.rate[2] = z;
  if (rate) {
    if (ax == AX_Z) { if (dir) PORTD |= _BV(P_DIR_Z); else PORTD &= (uint8_t)~_BV(P_DIR_Z); }
    else { if (dir) PORTD |= _BV(P_DIR_F); else PORTD &= (uint8_t)~_BV(P_DIR_F); }
  }
  sei();
}

void motionTick() {
  for (uint8_t ax = 0; ax < 2; ax++) {
    Axis& s = s_ax[ax];
    if (s.local) s.local--;
    if (s.mode == M_IDLE) continue;
    if (s.mode == M_SPEED && s.src == SRC_RADIO && s.want) { if (s.dead) s.dead--; else s.want = 0; }   // міст замовк

    // ---- 1. хід (рахуємо «в бік цілі», знак — neg)
    int32_t w = s.want, room;
    bool neg;
    if (s.mode == M_POS) { room = s.goal - s.p; neg = room < 0; }
    else { neg = w < 0 || (!w && s.v < 0); room = (neg ? s.lo : s.hi) - s.p; if (w < 0) w = -w; }
    if (neg) room = -room;
    int32_t v = neg ? -s.v : s.v;
    if (v || (w && room)) {
      const int32_t lim = brake(s.a, room);
      if (w > lim) w = lim;
      int32_t d = w - v;
      const int16_t a = (int16_t)(v > lim ? s.amax : s.a);          // м’якого гальмування вже не вистачить — міцніше
      if (d > a) d = a; else if (d < -a) d = -a;
      v += d;
      const uint16_t ah = s.amax + (s.amax >> 3);                   // і понад усе — не проскочити
      if (v > 0) { const int32_t h = brake(ah, room); if (v > h) v = h; }
      else if (v < 0) { const int32_t h = -brake(ah, neg ? s.hi - s.p : s.p - s.lo); if (v < h) v = h; }
      s.v = neg ? -v : v;
      const int32_t t = s.v + s.vr;
      s.vr = (uint8_t)t;
      s.p += t >> 8; s.acc += t >> 8;
    }

    // ---- 2. ковзне середнє
    if (++s.k >= s.ts) {
      s.k = 0;
      const int16_t q = (int16_t)(s.acc >> 4);
      s.acc &= 15;
      int16_t& o = s.ring[s.i];
      s.i = (uint8_t)((s.i + 1) & 31);
      s.sum += q - o; o = q;
      const int32_t t = s.sum + s.rem, inc = t >> 1;                // сума / 32, Q4 → Q8
      s.rem = (uint8_t)(t & 1);
      const int32_t n = (inc * 256) / s.ts;                         // відрізок — від середини до середини: швидкість іде
      s.ref = s.pav - (s.inc >> 1); s.sr = 0;                       // похилою від попереднього приросту до нового, без сходинок
      s.pav += inc; s.inc = inc;
      s.dv = (n - s.step) / s.ts;
      s.vel = s.step + (s.dv >> 1);
      s.step = n;
    }
    const int32_t t = s.vel + s.sr;
    s.sr = (uint8_t)t;
    s.ref += t >> 8;
    s.vel += s.dv;

    const bool path = s.v || s.sum || s.acc >> 4 || s.inc || s.dv;
    // ---- 3. кроки: швидкість — різниця місць / 16 мс (40 тактів на мс); ціль — середина мікрокроку
    volatile Dda& d = g_dda[ax];
    cli(); const int32_t pos = d.pos; const uint8_t fh = d.frac[1]; sei();
    int32_t e = s.ref + 128 - ((pos << 8) | fh);
    const bool back = e < 0;
    if (back) e = -e;
    const uint16_t rate = e > 56000 ? 22312 : (uint16_t)((uint32_t)e * 102 >> 8);
    out(ax, rate, back);
    s.moving = path || rate;                                        // решта — менше 3/256 мікрокроку: стоїмо
    if (!s.moving && (s.mode == M_POS || !s.want)) s.mode = M_IDLE;
  }
}

// ---- команди
static const uint8_t TS[11] PROGMEM = {2, 6, 8, 10, 12, 16, 20, 27, 34, 47, 62};   // плавність → вікно 32·ts: 0,06 … 2 с

static bool may(uint8_t ax, uint8_t src) {                // реверс щойно змінили, а вісь ще не стала — нових команд не беремо
  const Axis& s = s_ax[ax];
  return s.ready && s.inv == cfg.ax[ax].inv && (src != SRC_RADIO || !(cfg.lock || s.local));
}

static void unclean(const Axis& s) {                      // перший рух після чистого вимкнення: записане місце вже не вірне
  if (cfg.clean && !s.moving) { cfg.clean = 0; storeSave(); }
}

// Почати чи продовжити рух із вікном 32·ts мс (під Hold). На ходу — без стрибка швидкості: нове вікно заповнюється нинішньою
// швидкістю виходу. toGoal — ціль s.goal; замало місця до цілі чи межі — вікно коротше, ніж просили.
static void shape(Axis& s, uint8_t ax, uint8_t ts, int32_t vm, bool toGoal) {
  s.amax = (uint16_t)((uint32_t)cfg.accel * 34360UL >> 16);
  const uint16_t a = (uint16_t)(vm / (32 * ts));
  s.a = a < s.amax ? a : s.amax;
  if (!s.moving) {
    memset(s.ring, 0, sizeof s.ring);
    s.p = s.ref = s.pav = g_dda[ax].pos * 256;            // вісь стоїть — місце не міняється
    s.v = s.step = s.vel = s.dv = s.inc = s.sum = s.acc = 0;
    s.vr = s.sr = s.rem = s.k = 0;
    s.ts = s.req = ts;
  }
  const AxisCfg& c = cfg.ax[ax];
  const bool lim = c.cal && !s.free;
  s.lo = lim ? c.lo * 256 : -HARD; s.hi = lim ? c.hi * 256 : HARD;
  if (s.p < s.lo) s.lo = s.p;                             // уже за межею — назад не тягнути, але й далі не пускати
  if (s.p > s.hi) s.hi = s.p;
  if (s.req == ts) return;
  s.req = ts;
  const bool neg = s.vel < 0;
  int32_t room = neg ? s.ref - s.lo : s.hi - s.ref;
  if (toGoal) { const int32_t g = neg ? s.ref - s.goal : s.goal - s.ref; if (g >= 0 && g < room) room = g; }
  if (room < 0) room = 0;
  const uint32_t w = (uint32_t)(neg ? -s.vel : s.vel);
  int32_t q;
  for (;; ts >>= 1) { q = (int32_t)(w * ts >> 12); if (ts < 4 || q * 528 <= room) break; }
  if (q * 272 > room) q = room / 272;
  if (neg) q = -q;
  for (uint8_t i = 0; i < 32; i++) s.ring[i] = (int16_t)q;
  s.sum = q * 32; s.acc = 0;
  s.vr = s.sr = s.rem = s.k = 0;
  s.ts = ts;
  s.inc = q * 16; s.pav = s.ref + q * 24;                 // найближчі ts мс — та сама швидкість (q·16), далі — від середини
  s.step = s.vel = q * 4096 / ts; s.dv = 0;
  s.p = s.ref + q * 272; s.v = s.step;                    // хід випереджає вихід на пів вікна
}

void motionSpeed(uint8_t ax, int16_t v, uint8_t src) {
  Axis& s = s_ax[ax];
  if (!may(ax, src)) return;
  if (!v) {                                               // відпустили — зупинка з тією самою плавністю
    Hold h;
    if (s.mode == M_SPEED || (s.mode == M_POS && s.src == src)) { s.mode = M_SPEED; s.want = 0; }
    return;
  }
  unclean(s);
  const int32_t vm = vmaxQ(ax);
  const int32_t w = (vm >> 4) * v / 625;
  Hold h;
  shape(s, ax, pgm_read_byte(&TS[smooth(ax)]), vm, false);
  s.mode = M_SPEED; s.src = src; s.dead = 400;
  s.want = w ? w : v < 0 ? -1 : 1;
}

bool motionGoto(uint8_t ax, uint16_t p10k, uint16_t v, uint8_t sm, uint8_t src) {
  Axis& s = s_ax[ax];
  const AxisCfg& c = cfg.ax[ax];
  if (!may(ax, src) || !c.cal || s.free) return false;
  if (p10k > 10000) p10k = 10000;
  if (v > 10000) v = 10000;
  const uint32_t span = (uint32_t)(c.hi - c.lo);
  const int32_t to = c.lo + (int32_t)(span / 10000 * p10k + (span % 10000 * p10k + 5000) / 10000);
  unclean(s);
  const int32_t vm = vmaxQ(ax);
  const int32_t w = (vm >> 4) * v / 625;
  Hold h;
  s.goal = to * 256;
  shape(s, ax, pgm_read_byte(&TS[sm > 10 ? smooth(ax) : sm]), vm, true);
  s.mode = M_POS; s.src = src;
  s.want = w ? w : 1;
  return true;
}

void motionJog(uint8_t ax, int32_t d) {
  Axis& s = s_ax[ax];
  const bool go = d && may(ax, SRC_LOCAL);
  if (go) unclean(s);
  const int32_t vm = vmaxQ(ax);
  Hold h;
  s.local = 1000;                                         // ручка важливіша: міст секунду не перебиває
  if (!go) return;
  shape(s, ax, 2, vm, false);
  d *= 256;
  int32_t g = (s.mode == M_POS && s.src == SRC_LOCAL ? s.goal : s.p) + d;
  int32_t lead = d < 0 ? -d : d;                          // ручка швидша за мотор: після неї їхати не довше 0,75 с
  if (lead < vm * 3) lead = vm * 3;
  if (g > s.p + lead) g = s.p + lead; else if (g < s.p - lead) g = s.p - lead;
  s.goal = g > s.hi ? s.hi : g < s.lo ? s.lo : g;
  s.want = vm;
  s.mode = M_POS; s.src = SRC_LOCAL;
}

void motionStop(uint8_t ax) {
  Axis& s = s_ax[ax];
  Hold h;
  if (s.mode == M_IDLE) return;
  shape(s, ax, 2, vmaxQ(ax), false);
  s.mode = M_SPEED; s.want = 0;
}

void motionHalt(uint8_t ax) {
  Axis& s = s_ax[ax];
  Hold h;
  out(ax, 0, false);
  s.mode = M_IDLE; s.moving = false; s.v = 0;
}

void motionReady(uint8_t ax, bool r) { if (!r && s_ax[ax].ready) motionHalt(ax); s_ax[ax].ready = r; }
bool motionIsReady(uint8_t ax) { return s_ax[ax].ready; }
void motionFree(uint8_t ax, bool on) { s_ax[ax].free = on; }
bool motionMoving(uint8_t ax) { return s_ax[ax].moving || s_ax[ax].mode == M_POS; }
bool motionLocal(uint8_t ax) { cli(); const uint16_t l = s_ax[ax].local; sei(); return l != 0; }
int32_t motionPos(uint8_t ax) { cli(); const int32_t p = g_dda[ax].pos; sei(); return p; }

static void setPos(uint8_t ax, int32_t p) {
  const int32_t h = HARD >> 8;
  if (p > h) p = h; else if (p < -h) p = -h;
  cli(); g_dda[ax].pos = p; sei();
}

// Реверс мотора (його поставили на об’єктив розвернутим): вісь стала — далі мотор крутить навпаки. Кільце з місця не рушить, а
// лік перевертаємо навколо середини між межами: межі лишаються на тих самих краях кільця, 0 % і 100 % міняються місцями.
void motionFlip() {
  for (uint8_t ax = 0; ax < 2; ax++) {
    Axis& s = s_ax[ax];
    const AxisCfg& c = cfg.ax[ax];
    if (s.inv == c.inv || s.mode != M_IDLE) continue;
    s.inv = c.inv;
    const int32_t sum = c.lo + c.hi;                      // меж немає — обидві 0
    setPos(ax, sum - motionPos(ax));
    cfg.pos[ax] = sum - cfg.pos[ax];                      // і записане місце (воно ж, якщо запис чинний)
    uiFlip(ax, sum);
    g_dirty = true;
  }
}

uint16_t motionPos10k(uint8_t ax) {
  const AxisCfg& c = cfg.ax[ax];
  if (!c.cal) return 0xFFFF;
  int32_t p = motionPos(ax) - c.lo;
  uint32_t span = (uint32_t)(c.hi - c.lo);
  if (p <= 0) return 0;
  if ((uint32_t)p >= span) return 10000;
  uint32_t u = (uint32_t)p;
  while (span > 400000UL) { span >>= 1; u >>= 1; }        // щоб u·10000 вмістилося в 32 біти
  return (uint16_t)((u * 10000 + span / 2) / span);
}

int8_t encTake() {                                        // клацання: 4 переходи; у спокої (обидва контакти розімкнені) — вирівняти
  static uint8_t rest;
  static uint16_t at;
  cli();
  int8_t e = g_enc, n = e / ENC_PER_DETENT;
  g_enc = e -= (int8_t)(n * ENC_PER_DETENT);
  sei();
  if ((PIND & 0x0C) != 0x0C || !e) { rest = 0; return n; }
  if (!rest) { rest = 1; at = now16(); }
  else if (past(at, 30)) { cli(); g_enc = 0; sei(); rest = 0; if (e > 1) n++; else if (e < -1) n--; }   // перехід загубився
  return n;
}

void motionBegin() {
  for (uint8_t i = 0; i < 2; i++) {
    setPos(i, cfg.pos[i]);
    g_dda[i].frac[1] = 0x80;
    s_ax[i].inv = cfg.ax[i].inv;
  }
  TCCR1A = 0; TCNT1 = 0; OCR1A = F_CPU / 40000 - 1;       // 40 кГц
  TCCR1B = _BV(WGM12) | _BV(CS10);
  TIMSK1 = _BV(OCIE1A);
}
