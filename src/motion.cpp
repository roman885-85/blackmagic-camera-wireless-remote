#include "motion.h"

#include <math.h>
#include <string.h>

namespace motion {

// Заміряно 23.12.2026 на справжній голові по живій картинці камери (37 мм; фазова кореляція кадрів, ~250 пусків від 0,1 до
// 3 с; криві «команда → рух у кадрі»). Швидкість однієї ступені «дихає» на 5–10 % (нахил — ще й від кута: вагу камери то
// тягне, то штовхає), найнижча ступінь униз часом не рушає зовсім — тому без картинки точніше ніж ±0,3–1° не буває.
static const Axis PAN = {
  {{0.67f, 0.95f, 1.60f, 2.06f, 2.68f, 6.55f, 12.4f, 18.8f}, {0.67f, 0.95f, 1.60f, 2.06f, 2.68f, 6.55f, 12.4f, 18.8f}},
  {{0.32f, 0.36f, 0.32f, 0.32f, 0.22f, 0.05f, 0.03f, 0.03f}, {0.32f, 0.36f, 0.32f, 0.32f, 0.22f, 0.05f, 0.03f, 0.03f}},
  {{0.06f, 0.13f, 0.22f, 0.30f, 0.35f, 0.36f, 0.40f, 0.70f}, {0.06f, 0.13f, 0.22f, 0.30f, 0.35f, 0.36f, 0.40f, 0.70f}}, 0.125f, 3, 0};
static const Axis TILT = {
  {{1.45f, 3.00f, 3.85f, 4.20f, 4.45f, 4.58f, 4.65f, 4.72f}, {1.30f, 2.75f, 3.50f, 3.80f, 4.05f, 4.18f, 4.28f, 4.36f}},
  {{0.22f, 0.10f, 0.09f, 0.07f, 0.06f, 0.05f, 0.04f, 0.03f}, {0.32f, 0.10f, 0.09f, 0.07f, 0.06f, 0.05f, 0.04f, 0.03f}},
  {{0.12f, 0.40f, 0.60f, 0.65f, 0.72f, 0.85f, 0.90f, 0.95f}, {0.05f, 0.20f, 0.35f, 0.55f, 0.65f, 0.72f, 0.75f, 0.80f}}, 0.03f, 1, 0.45f};
const Axis& factory(int axis) { return axis ? TILT : PAN; }

static inline int absi(int v) { return v < 0 ? -v : v; }
static inline int sgn(int v) { return (v > 0) - (v < 0); }
static inline float clampf(float v, float a, float b) { return v < a ? a : v > b ? b : v; }
static inline float sec(uint32_t from, uint32_t to) { return (int32_t)(to - from) * 1e-4f; }     // різниця годинника Head, с
static inline uint32_t tenth(float s) { return (uint32_t)lroundf(s * 1e4f); }
static inline float runOf(const Axis& A, int dir, int k) { return k ? A.run[dir][k - 1] : 0; }
static const float COAST = 0.12f, CREEP = 0.4f;      // сталі часу накату й сповзання, с

Head::Head() { ax[0] = PAN; ax[1] = TILT; }

void Head::feed(int p, int t, float dt) {
  const int in[2] = {p, t};
  const float from[2] = {x_[0], x_[1]};
  for (int a = 0; a < 2; a++) {
    const Axis& A = ax[a];
    const int k = in[a], was = k_[a];
    if (k != was) {
      if (was) {                                     // гальмує: до нижчої ступені або до нуля (розворот — теж через нуль)
        const int dir = was < 0, now = sgn(k) == sgn(was) ? absi(k) : 0;
        if (now < absi(was)) c_[a] += sgn(was) * (runOf(A, dir, absi(was)) - runOf(A, dir, now));
        if (!now && absi(was) > A.slow) { c_[a] += s_[a]; s_[a] = 0; }
        e_[a] = now ? 0 : sgn(was) * A.creep;
      }
      if (k) {                                       // рушає (або розвертається) — «мертвий» час; далі швидша ступінь скорочує його
        const float w = A.dead[k < 0][absi(k) - 1];
        wait_[a] = sgn(k) != sgn(was) || w < wait_[a] ? w : wait_[a];
        const float sl = slackLeft(a, sgn(k));
        steady_[a] = clk_ + tenth(wait_[a] + (sl > 0 ? sl / A.v[k < 0][absi(k) - 1] : 0) + 0.2f);
      }
      gauge_[a] = false;
      k_[a] = (int8_t)k;
    }
    if (dt <= 0) continue;
    if (c_[a] != 0) {
      const float d = c_[a] * (dt < COAST ? dt / COAST : 1);
      x_[a] += d; c_[a] -= d;
      if (fabsf(c_[a]) < 0.002f) { x_[a] += c_[a]; c_[a] = 0; }
    }
    if (k) e_[a] = 0;
    else if (e_[a] != 0) {
      const float d = e_[a] * (dt < CREEP ? dt / CREEP : 1);
      if (in[1 - a]) x_[a] += d;                     // сповзає лише поки їде друга вісь
      e_[a] = fabsf(e_[a]) < 0.01f ? 0 : e_[a] - d;
    }
    if (!k) continue;
    float left = dt;
    if (wait_[a] > 0) { const float u = left < wait_[a] ? left : wait_[a]; wait_[a] -= u; left -= u; if (left <= 0) continue; }
    const int s = sgn(k);
    float d = A.v[k < 0][absi(k) - 1] * left;
    const float slack = slackLeft(a, s);
    if (slack > 0) { const float u = d < slack ? d : slack; s_[a] += s * u; d -= u; }
    x_[a] += s * d;
  }
  for (int a = 0; a < 2; a++) { odo_[a] += x_[a] - from[a]; if (fabsf(odo_[a]) > 500) odo_[a] = 0; }
  if (dt <= 0) return;
  clk_ += tenth(dt);
  if (ago_ < 1000) ago_ += dt;
  if (!hn_ || clk_ - h_[hi_].t >= TICK) {
    hi_ = (hi_ + 1) % HIST;
    if (hn_ < HIST) hn_++;
    h_[hi_].t = clk_; h_[hi_].x[0] = x_[0]; h_[hi_].x[1] = x_[1];
  }
}

bool Head::past(uint32_t t, float out[2]) const {
  uint32_t tb = clk_;
  float b[2] = {x_[0], x_[1]};
  if ((int32_t)(t - tb) >= 0) { out[0] = b[0]; out[1] = b[1]; return true; }
  for (int i = 0; i < hn_; i++) {
    const Past& q = h_[(hi_ - i + HIST) % HIST];
    if ((int32_t)(t - q.t) >= 0) {
      const float u = tb != q.t ? sec(q.t, t) / sec(q.t, tb) : 0;
      for (int a = 0; a < 2; a++) out[a] = q.x[a] + (b[a] - q.x[a]) * u;
      return true;
    }
    tb = q.t; b[0] = q.x[0]; b[1] = q.x[1];
  }
  return false;
}

bool Head::see(float pan, float tilt, float age) {
  if (!(age >= 0)) age = 0;
  const float m[2] = {pan, tilt};
  const uint32_t at = clk_ - tenth(age < 100 ? age : 100);
  float was[2];
  if (!past(at, was)) return false;
  float e[2] = {m[0] - was[0], m[1] - was[1]}, gain = 0.7f;
  if (fabsf(e[0]) > 2 || fabsf(e[1]) > 2) {          // великий стрибок — лише коли його підтвердив другий замір
    const bool same = isOdd_ && fabsf(e[0] - odd_[0]) < 0.6f && fabsf(e[1] - odd_[1]) < 0.6f;
    isOdd_ = !same; odd_[0] = e[0]; odd_[1] = e[1];
    if (!same) return false;
    gain = 1; gauge_[0] = gauge_[1] = false;
  } else isOdd_ = false;
  for (int a = 0; a < 2; a++) {
    const int k = k_[a], dir = k < 0;
    if (k && (int32_t)(at - steady_[a]) >= 0) {      // рівний хід на одній ступені: яка вона насправді?
      float& v = ax[a].v[dir][absi(k) - 1];
      if (!gauge_[a]) { gauge_[a] = true; fromAt_[a] = at; from_[a] = m[a]; }
      else {
        const float way = v * sec(fromAt_[a], at), r = way > 0 ? (m[a] - from_[a]) * sgn(k) / way : 1;
        if (way > 0.3f && r < 0.25f) {               // не їде: ступінь заслабка для цієї ваги й кута
          if (absi(k) < 3 && low_[a][dir] <= absi(k)) low_[a][dir] = (uint8_t)(absi(k) + 1);
        } else if (way > 0.6f) {
          const float f = factory(a).v[dir][absi(k) - 1] * maxSpeed(a) / ((factory(a).v[0][STEPS - 1] + factory(a).v[1][STEPS - 1]) / 2);
          if (r > 0.5f && r < 1.8f) { v = clampf(v * (1 + 0.15f * (r - 1)), f * 0.65f, f * 1.45f); taught++; }
          fromAt_[a] = at; from_[a] = m[a];
        }
      }
    }
    x_[a] += gain * e[a];
    for (int i = 0; i < hn_; i++) h_[i].x[a] += gain * e[a];
  }
  ago_ = sec(at, clk_);
  return true;
}

float Head::rest(int a) const {
  const int k = k_[a];
  return pos(a) + (k ? sgn(k) * runOf(ax[a], k < 0, absi(k)) + (absi(k) > ax[a].slow ? s_[a] : 0) : 0);
}

void Head::put(float pan, float tilt) {
  const float m[2] = {pan, tilt};
  for (int a = 0; a < 2; a++) {
    const float e = m[a] - pos(a);
    x_[a] += e;
    for (int i = 0; i < hn_; i++) h_[i].x[a] += e;
  }
  gauge_[0] = gauge_[1] = false; isOdd_ = false;
}

void Head::scale(int a, float top) {
  const float m = maxSpeed(a);
  if (top <= 0 || m <= 0) return;
  for (int d = 0; d < 2; d++) for (int i = 0; i < STEPS; i++) ax[a].v[d][i] *= top / m;
}

// ---- один переїзд
// Частка швидкості в момент u (0..1) розгону: суміш прямої й S-кривої.
static float curve(float u, float sm) { u = clampf(u, 0, 1); return (1 - sm) * u + sm * (1 - cosf(3.14159265f * u)) / 2; }
static float invert(float y, float sm) {
  float a = 0, b = 1;
  for (int i = 0; i < 18; i++) { const float m = (a + b) / 2; if (curve(m, sm) < y) a = m; else b = m; }
  return (a + b) / 2;
}

// Розклад розгону до ступені top за ramp секунд: коли входити в кожну ступінь (up), скільки на ній бути (dwell), а гальмуючи —
// land. З картинкою останні пів секунди — найнижчою ступенню: замір приходить на ~0,2 с пізніше і встигає виправити зупинку.
void Move::shape(const Head& h, int a, int top, float ramp, float smooth, Leg& g) const {
  const float* v = h.ax[a].v[g.sign < 0];
  const int low = h.low(a, g.sign);
  if (top < low) top = low;
  g.top = top;
  for (int i = 0; i <= STEPS; i++) g.up[i] = g.dwell[i] = g.land[i] = 0;
  if (top > low && ramp >= 0.05f) {
    const float peak = v[top - 1];
    float from = 0;
    for (int i = low + 1; i <= top; i++) {
      const float t = ramp * invert((v[i - 2] + v[i - 1]) / 2 / peak, smooth);
      g.up[i] = t; g.dwell[i - 1] = g.land[i - 1] = t - from; from = t;
      if (g.land[i - 1] < 0.03f) g.land[i - 1] = 0;
    }
  }
  if (eye_ && top > low && g.land[low] < 0.5f) g.land[low] = 0.5f;
}

int Move::next(const Leg& g, int k) const { for (int i = k - 1; i > 0; i--) if (g.land[i] > 0) return i; return 0; }

float Move::limit(const Head& h, int a, const Leg& g, int k, float creep) const {
  const Axis& A = h.ax[a];
  const int dir = g.sign < 0;
  float d = 0;
  while (k > 0) {
    const int n = next(g, k);
    d += runOf(A, dir, k) - runOf(A, dir, n);
    if (n) d += A.v[dir][n - 1] * g.land[n];
    else d += (k > A.slow ? A.slack : 0) + creep;    // швидка зупинка вибирає люфт інерцією
    k = n;
  }
  return d;
}

// Скільки секунд ще їхати dist градусів, якщо найбільша ступінь — k (fresh — ще зі спокою, з розгоном).
float Move::time(const Head& h, int a, const Leg& g, int k, float dist, bool fresh) const {
  if (dist <= 0 || k < 1) return 0;
  const float* v = h.ax[a].v[g.sign < 0];
  const int low = h.low(a, g.sign);
  float up = 0, tup = 0, tdn = 0;
  for (int i = low; i < k; i++) { if (fresh) { up += v[i - 1] * g.dwell[i]; tup += g.dwell[i]; } }
  for (int i = next(g, k); i > 0; i = next(g, i)) tdn += g.land[i];
  const float rest = dist - up - limit(h, a, g, k);
  if (rest >= 0) return (fresh ? h.deadLeft(a, g.sign, k > low && g.dwell[low] < 0.03f ? k : low) : 0) + tup + tdn + rest / v[k - 1];
  return k > low ? time(h, a, g, k - 1, dist, fresh)                  // не встигає розігнатися — менша найбільша ступінь
                 : (fresh ? h.deadLeft(a, g.sign, low) : 0) + dist / v[low - 1];
}

void Move::start(const Head& h, const Point& p, bool eye) {
  const float to[2] = {p.pan, p.tilt}, ramp = p.accel10 / 10.0f, sm = clampf(p.smooth / 100.0f, 0, 1);
  int top = (int)ceilf(clampf(p.speed / 100.0f, 0.02f, 1) * STEPS - 0.01f);
  if (top < 1) top = 1;
  eye_ = eye;
  float dist[2], need[2] = {0, 0};
  for (int a = 0; a < 2; a++) {
    Leg& g = leg_[a];
    g = Leg();
    const float d = to[a] - h.pos(a);
    g.goal = to[a];
    if (fabsf(d) < 0.06f) { dist[a] = 0; continue; }
    g.sign = d > 0 ? 1 : -1; g.done = false;
    dist[a] = fabsf(d) + h.slackLeft(a, g.sign);
    shape(h, a, top, ramp, sm, g);
    need[a] = time(h, a, g, g.top, dist[a], true);
  }
  total_ = fmaxf(need[0], need[1]);
  if (p.time10 / 10.0f > total_) total_ = p.time10 / 10.0f;
  // вісь, якій треба менше часу, їде повільнішою ступенню: найменшою, з якою ще встигає разом із другою
  for (int a = 0; a < 2; a++) {
    Leg& g = leg_[a];
    if (g.done) continue;
    int k = g.top;
    for (int i = h.low(a, g.sign); i <= g.top; i++) { Leg t = g; shape(h, a, i, ramp, sm, t); if (time(h, a, t, i, dist[a], true) <= total_ + 0.02f) { k = i; break; } }
    shape(h, a, k, ramp, sm, g);
    const float t = time(h, a, g, k, dist[a], true);
    if (k == h.low(a, g.sign) && total_ - t > 0.4f) g.delay = (total_ - t) / 2;      // зовсім малий хід — посередині переїзду
  }
}

bool Move::tick(const Head& h, float now, int out[2]) {
  for (int a = 0; a < 2; a++) {
    Leg& g = leg_[a];
    out[a] = 0;
    if (g.done) {
      // вісь уже спинилась, а друга ще їде: картинка показала, що стали не зовсім там, — доїхати зараз, поки це непомітно
      const float e = g.goal - h.pos(a);
      if (!eye_ || leg_[1 - a].done || !h.step(1 - a) || now - g.idle < 1.0f || h.seenAgo() > now - g.idle - 0.8f || fabsf(e) <= (a ? 0.17f : 0.12f) || total_ - now < 1.5f) continue;
      Leg n; n.goal = g.goal; n.sign = e > 0 ? 1 : -1; n.done = false; n.delay = now;
      shape(h, a, h.low(a, n.sign), 0, 0, n);
      g = n;
    }
    if (now < g.delay) continue;
    const float t = now - g.delay, slack = h.slackLeft(a, g.sign);
    const float dist = (g.goal - h.pos(a)) * g.sign + (slack > 0 ? slack : 0);      // скільки ще проїхати (з люфтом)
    const float* v = h.ax[a].v[g.sign < 0];
    const int low = h.low(a, g.sign);
    float cr = 0;
    const Leg& o = leg_[1 - a];
    if (h.ax[a].creep > 0 && h.step(1 - a) && !o.done) {              // скільки ще їхатиме друга вісь — стільки й сповзатиме ця
      const float so = h.slackLeft(1 - a, o.sign), d = (o.goal - h.pos(1 - a)) * o.sign + (so > 0 ? so : 0);
      cr = h.ax[a].creep * (1 - expf(-time(h, 1 - a, o, o.cur, d, false) / CREEP));
    }
    for (int i = 1; i < low; i++) if (g.land[i] > 0) {                // нижча ступінь виявилась заслабкою — гальмуємо без неї
      g.land[i] = 0;
      if (g.land[low] < (eye_ ? 0.5f : 0)) g.land[low] = 0.5f;
    }
    if (g.top < low) g.top = low;
    if (!g.cur && cr > 0 && dist <= limit(h, a, g, low, cr) + v[low - 1] * 0.1f) continue;   // зовсім дрібний хід — коли друга вісь майже стала
    if (g.cur < low) g.cur = low;                                     // рушаємо; або ця ступінь виявилась заслабкою
    // розгін за розкладом — поки лишається відстань, щоб побути на вищій ступені й загальмувати; після гальмування знов
    // піддати ходу можна (картинка показала, що ще далеко), але лише коли є куди
    while (g.cur < g.top && t >= g.up[g.cur + 1] && dist > limit(h, a, g, g.cur + 1) + v[g.cur] * (g.braked ? 0.5f : 0.03f)) g.cur++;
    // друга вісь спершу їде швидшою зі своїх двох ступенів, а щойно встигає й повільнішою — переходить на неї
    if (g.cur == g.top && g.top > low && !g.braked && now > 0.3f) {
      const float left = total_ - now;
      if (left > 0.5f && time(h, a, g, g.top - 1, dist, false) <= left && time(h, a, g, g.top, dist, false) < left - 0.25f) g.cur = --g.top;
    }
    // гальмуємо: на ступінь нижче — коли решти шляху якраз вистачає на неї та на всі нижчі
    while (g.cur > 0 && dist <= limit(h, a, g, g.cur, cr) + v[g.cur - 1] * 0.0005f) { g.cur = next(g, g.cur); g.braked = true; }
    if (!g.cur) { g.done = true; g.idle = now; continue; }
    out[a] = g.sign * g.cur;
  }
  return !leg_[0].done || !leg_[1].done;
}

float estimate(Head& h, float fromPan, float fromTilt, const Point& to) {
  // голова «ніби стоїть» у першій точці; пам’ять положень (HIST) не чіпаємо — копіювати її на стек задачі задорого
  const float from[2] = {fromPan, fromTilt};
  float x[2], c[2], s[2], w[2];
  int8_t k[2];
  for (int a = 0; a < 2; a++) {
    x[a] = h.x_[a]; c[a] = h.c_[a]; s[a] = h.s_[a]; w[a] = h.wait_[a]; k[a] = h.k_[a];
    h.x_[a] = from[a]; h.c_[a] = h.s_[a] = h.wait_[a] = 0; h.k_[a] = 0;
  }
  Move m;
  m.start(h, to, false);
  for (int a = 0; a < 2; a++) { h.x_[a] = x[a]; h.c_[a] = c[a]; h.s_[a] = s[a]; h.wait_[a] = w[a]; h.k_[a] = k[a]; }
  return m.eta();
}

// ---- програма
static const uint32_t SETTLE_MS = 600, ALIGN_MS = 1500, LEAD_MS = 3000;   // спинившись: докотитися; чекати знімка, зробленого вже в спокої
static const float NEAR[2] = {0.12f, 0.17f};              // ближче поправляти немає сенсу: найменший рух голови не дрібніший
static const int TRIES = 4;

void Program::start(const Point* pts, int n, int from, bool only, bool eye, Head& h, uint32_t ms) {
  n_ = n > MAX ? MAX : n;
  for (int i = 0; i < n_; i++) pts_[i] = pts[i];
  i_ = from >= 0 && from < n_ ? from : 0;
  only_ = only; eye_ = eye; lead_ = true;
  h.fresh();
  go(h, ms);
  // голова вже стоїть у першій точці — рушати одразу, без повторної звірки («Пуск» за командою режисера)
  if (!h.step(0) && !h.step(1) && fabsf(pts_[i_].pan - h.pos(0)) <= NEAR[0] && fabsf(pts_[i_].tilt - h.pos(1)) <= NEAR[1]) hold(ms);
}
void Program::go(const Head& h, uint32_t ms) { mv_.start(h, pts_[i_], eye_); t0_ = ms; tries_ = 0; stuck_ = false; ph_ = Moving; }
void Program::hold(uint32_t ms) { ph_ = Holding; until_ = ms + (only_ ? 0 : pts_[i_].hold10 * 100UL); }

// Дрібна поправка на місці: вісь, що вже в точці, не чіпаємо.
void Program::nudge(const Head& h, uint32_t ms) {
  Point c = pts_[i_];
  const float e[2] = {c.pan - h.pos(0), c.tilt - h.pos(1)};
  if (fabsf(e[0]) <= NEAR[0]) c.pan = h.pos(0);
  if (fabsf(e[1]) <= NEAR[1]) c.tilt = h.pos(1);
  const float ep = fabsf(e[0]), et = fabsf(e[1]);
  if (ep < 4 && et < 5) { c.speed = ep > 1 || et > 1.5f ? 37 : 12; c.accel10 = 0; }
  c.time10 = 0;
  mv_.start(h, c, true); t0_ = ms; ph_ = Moving; tries_++;
}

bool Program::tick(Head& h, uint32_t ms, bool loop, int out[2]) {
  out[0] = out[1] = 0;
  switch (ph_) {
    case Idle: return false;
    case Moving:
      // не доїхали і за півтора розрахункового часу — уперлась в обмежувач або її тримають: далі не тиснемо
      if ((ms - t0_) / 1000.0f > mv_.eta() * 1.5f + 6) { tries_ = TRIES; stuck_ = true; }
      else if (mv_.tick(h, (ms - t0_) / 1000.0f, out)) return true;
      out[0] = out[1] = 0;
      still_ = ms;
      // без паузи — одразу далі: інакше голова «запинається» на прохідній точці. Але початок програми й останню точку
      // (кадр, у якому голова лишиться) звіряємо завжди.
      if (!pts_[i_].hold10 && !only_ && !lead_ && (loop || i_ < n_ - 1)) { hold(ms); return true; }
      ph_ = Settling; until_ = ms + SETTLE_MS;
      return true;
    case Settling:
      if ((int32_t)(ms - until_) < 0) return true;
      // картинки немає — далі за розрахунком. На початку програми зачекати довше: захоплення могло щойно ввімкнутися, а від
      // першої точки залежить уся програма
      if (eye_ && (lead_ || h.seenAgo() < 2.5f)) { ph_ = Aligning; until_ = ms + (h.seenAgo() < 2.5f ? ALIGN_MS : LEAD_MS); } else hold(ms);
      return true;
    case Aligning:
      // знімок, зроблений щонайменше через 0,5 с після «стоп»: голова вже справді стоїть
      if (h.seenAgo() < (ms - still_) / 1000.0f - 0.5f) {
        const bool ok = fabsf(pts_[i_].pan - h.pos(0)) <= NEAR[0] && fabsf(pts_[i_].tilt - h.pos(1)) <= NEAR[1];
        if (ok || tries_ >= TRIES) hold(ms); else nudge(h, ms);
      } else if ((int32_t)(ms - until_) >= 0) hold(ms);
      return true;
    case Holding:
      if ((int32_t)(ms - until_) < 0) return true;
      if (only_) { ph_ = Idle; return false; }
      lead_ = false;
      if (++i_ >= n_) { if (!loop || n_ < 2) { i_ = n_ - 1; ph_ = Idle; return false; } i_ = 0; }
      go(h, ms);
      return true;
  }
  return false;
}

float Program::left(uint32_t ms) const {
  if (ph_ == Moving) { const float t = mv_.eta() - (ms - t0_) / 1000.0f; return t > 0 ? t : 0; }
  if (ph_ == Holding) { const int32_t t = (int32_t)(until_ - ms); return t > 0 ? t / 1000.0f : 0; }
  return 0;
}

}  // namespace motion
