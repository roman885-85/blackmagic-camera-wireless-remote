// Перевірка двигуна програм (src/motion.*) на Mac: та сама програма, що піде в міст, їздить моделлю голови.
// Модель «справжньої» голови має власні швидкості ступенів (інші, ніж у таблиці), запізнення, вибіг і люфт.
//   c++ -std=c++11 -O2 -Wall -Wextra -o /tmp/motion-sim tools/motion/sim.cpp src/motion.cpp && /tmp/motion-sim
#include <math.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <algorithm>
#include <deque>
#include <random>
#include <string>
#include <vector>

#include "head.h"

struct Rig {
  Real real; Head h; Program pr; uint32_t ms = 1000; bool picture = false; float noise = 0.02f, sight = 12; int moves = 0, stuck = 0, every = 3;
  struct Shot { uint32_t due; float p, t; }; std::deque<Shot> eye; uint32_t shotAt = 0;
  std::vector<Point> pts; std::vector<float> errP, errT, secs; int lastPh = -1, lastAt = -1; uint32_t moveAt = 0; bool verbose = false;
  // одна мілісекунда; true — програма йде
  bool tick(bool loop) {
    static int hold[2]; if (every > 1 && ms % every) { h.feed(hold[0], hold[1], 0.001f); real.step(hold[0], hold[1], 0.001f); ms++; return true; }
    int out[2]; const bool on = pr.tick(h, ms, loop, out); hold[0] = out[0]; hold[1] = out[1];
    const int ph = pr.phase(), at = pr.at();
    if (ph == Program::Moving && (lastPh != ph || at != lastAt) && lastPh != Program::Aligning) moveAt = ms;
    if (ph == Program::Settling && lastPh == Program::Moving && lastAt == at && !pr.tries()) secs.push_back((ms - moveAt) / 1000.0f);
    if ((ph == Program::Holding || ph == Program::Idle) && lastPh != ph && lastPh != Program::Idle && lastPh >= 0) {
      errP.push_back(real.cam[0] - pts[at].pan); errT.push_back(real.cam[1] - pts[at].tilt); moves += pr.tries(); stuck += pr.stuck();
      if (verbose) printf("    точка %d: справжня (%.2f, %.2f), треба (%.2f, %.2f), поправок %d\n", at + 1, real.cam[0], real.cam[1], pts[at].pan, pts[at].tilt, pr.tries());
    }
    lastPh = ph; lastAt = at;
    if (picture && on) {
      if (ms >= shotAt) { shotAt = ms + 120; bool near = false; for (const Point& q : pts) near |= fabsf(real.cam[0] - q.pan) < sight && fabsf(real.cam[1] - q.tilt) < sight * .6f; if (near) eye.push_back({ms + (uint32_t)uni(170, 230), real.cam[0] + uni(-noise, noise), real.cam[1] + uni(-noise, noise)}); }
      if (!eye.empty() && ms >= eye.front().due) { h.see(eye.front().p, eye.front().t, 0.2f); eye.pop_front(); }
    }
    h.feed(out[0], out[1], 0.001f); real.step(out[0], out[1], 0.001f); ms++;
    return on;
  }
  void run(int from, bool only, bool align, bool loop, int maxSec) { lastPh = -1; pr.start(pts.data(), (int)pts.size(), from, only, align, h, ms); for (int i = 0; i < maxSec * 1000; i++) if (!tick(loop)) break; }
};
static float worst(const std::vector<float>& v) { float m = 0; for (float x : v) m = fmaxf(m, fabsf(x)); return m; }
static float pct(std::vector<float> v, float q) { if (v.empty()) return 0; for (float& x : v) x = fabsf(x); std::sort(v.begin(), v.end()); return v[(size_t)(q * (v.size() - 1))]; }
static int bad = 0, good = 0;
static void check(bool ok, const char* name, const char* fmt, ...) {
  char b[300]; va_list l; va_start(l, fmt); vsnprintf(b, sizeof b, fmt, l); va_end(l);
  printf("%s %s — %s\n", ok ? "✓" : "✗", name, b); (ok ? good : bad)++;
}

int main() {
  // 1. Точна таблиця: приїзд у точку за одним розрахунком, без картинки
  { std::vector<float> ep, et, dt; int never = 0;
    for (int i = 0; i < 1500; i++) {
      Rig r; Point p; p.pan = uni(-60, 60) * (i % 3 ? 1 : 0.05f); p.tilt = uni(-25, 25) * (i % 4 ? 1 : 0.05f);
      p.speed = (uint8_t)uni(5, 100); p.accel10 = (uint8_t)uni(0, 40); p.smooth = (uint8_t)uni(0, 100); p.hold10 = 0; r.pts = {p};
      const float eta = estimate(r.h, 0, 0, p); r.run(0, true, false, false, 300); for (int k = 0; k < 1500; k++) { r.h.feed(0, 0, .001f); r.real.step(0, 0, .001f); } if (!r.errP.empty()) { r.errP[0] = r.real.cam[0] - p.pan; r.errT[0] = r.real.cam[1] - p.tilt; }
      if (r.errP.empty()) { if (fabsf(p.pan) > .12f || fabsf(p.tilt) > .17f) never++; continue; }      // ближче — голова вже «в точці» й не рушає
      ep.push_back(r.errP[0]); et.push_back(r.errT[0]); if (!r.secs.empty()) dt.push_back(r.secs[0] - eta);
    }
    check(!never && worst(ep) < 0.12f && pct(et, .99f) < 0.16f && worst(et) < 0.3f, "точна таблиця, 1500 переїздів", "найбільша похибка %.3f° / %.3f° (нахил 99 %% — до %.3f°), не доїхало %d", worst(ep), worst(et), pct(et, .99f), never);
    check(pct(dt, .95f) < 0.6f, "час переїзду збігається з показаним", "95 %% розбіжностей до %.2f с, найбільша %.2f с", pct(dt, .95f), worst(dt)); }
  // 2. Обидві осі приходять разом; якщо навіть найповільніша ступінь задовга для малого ходу — він посередині переїзду
  { std::vector<float> d, mid;
    for (int i = 0; i < 800; i++) {
      Rig r; Point p; p.pan = (i & 1 ? 1 : -1) * uni(2, 60); p.tilt = (i & 2 ? 1 : -1) * uni(1, 25); p.speed = (uint8_t)uni(15, 100); p.accel10 = 10; p.hold10 = 0; r.pts = {p};
      uint32_t last[2] = {0, 0}, first[2] = {0, 0}; r.pr.start(r.pts.data(), 1, 0, true, false, r.h, r.ms);
      for (int k = 0; k < 200000; k++) { int out[2]; if (!r.pr.tick(r.h, r.ms, false, out)) break; for (int a = 0; a < 2; a++) if (out[a]) { last[a] = r.ms; if (!first[a]) first[a] = r.ms; } r.h.feed(out[0], out[1], 0.001f); r.ms++; }
      const int lng = last[0] >= last[1] ? 0 : 1, sh = 1 - lng; const float len = (last[lng] - first[lng]) / 1000.0f;
      const float way = sh ? p.tilt : p.pan, least = fabsf(way) / r.h.ax[sh].v[way < 0][r.h.low(sh, way < 0 ? -1 : 1) - 1];
      if (least > len - 0.5f) d.push_back(((float)last[lng] - (float)last[sh]) / 1000.0f / fmaxf(1, len));
      else mid.push_back((((float)first[sh] - first[lng]) - ((float)last[lng] - last[sh])) / 1000.0f / len); }
    check(pct(d, .95f) < 0.1f, "осі приходять разом", "%d переїздів: різниця приходу — половина до %.1f %%, 95 %% до %.1f %%, найбільша %.1f %% часу переїзду", (int)d.size(), 100 * pct(d, .5f), 100 * pct(d, .95f), 100 * worst(d));
    check(pct(mid, .95f) < 0.1f, "малий хід другої осі — посередині", "%d переїздів: зсув від середини 95 %% до %.1f %%, найбільший %.1f %%", (int)mid.size(), 100 * pct(mid, .95f), 100 * worst(mid)); }
  // 3. Програма на 4 точки, 12 кіл підряд, швидкості «пливуть»: без картинки й із нею
  for (int mode = 0; mode < 3; mode++) {
    const bool pic = mode == 2; std::vector<float> e1, e2, first; int fx = 0, n = 0, st = 0;
    for (int s = 0; s < 40; s++) {
      Rig r; r.real.rough = true; if (mode) r.real.spoil(0.10f, 0.06f); else r.real.spoil(0.03f, 0.03f); r.picture = pic;
      auto P = [](float a, float b, int sp) { Point p; p.pan = a; p.tilt = b; p.speed = (uint8_t)sp; p.hold10 = 5; return p; };
      r.pts = {P(0, 0, 60), P(uni(8, 25), uni(-4, 4), (int)uni(20, 100)), P(uni(-6, 6), uni(4, 9), (int)uni(20, 100)), P(uni(-20, -8), uni(-6, 0), (int)uni(20, 100))};
      r.run(0, false, pic, true, 330); n += (int)r.errP.size(); fx += r.moves; st += r.stuck;
      for (size_t i = 0; i < r.errP.size(); i++) { const float e = hypotf(r.errP[i], r.errT[i]); if (i < 4) first.push_back(e); else (i < r.errP.size() / 2 ? e1 : e2).push_back(e); if (pic && e > .4f) printf("    ! програма %d, приїзд %d: %.2f / %.2f\n", s, (int)i, r.errP[i], r.errT[i]); }
    }
    if (pic) check(pct(e2, .95f) < 0.2f && worst(e2) < 0.5f && !st, "40 програм по колу з картинкою", "похибка в точці: перше коло 90 %% до %.2f°, далі 95 %% до %.2f°, найбільша %.2f°; поправок на точку %.1f, не доїхало %d", pct(first, .9f), pct(e2, .95f), worst(e2), (float)fx / n, st);
    else printf("  без картинки (лише розрахунок; кожен пуск трохи інший, а таблиця помиляється на %s): перше коло половина до %.2f°, 90 %% до %.2f°; друга половина 5 хвилин 90 %% до %.2f°\n", mode ? "±6…10 %" : "±3 %", pct(first, .5f), pct(first, .9f), pct(e2, .9f));
  }
  // 4. Навчання: таблиця швидкостей наближається до справжніх швидкостей цієї голови (тих ступенів, якими їздили)
  { std::vector<float> b, a;
    for (int s = 0; s < 40; s++) {
      Rig r; r.real.rough = true; r.real.spoil(0.12f, 0.12f); Point p, q; p.speed = q.speed = (uint8_t)uni(15, 100); p.accel10 = q.accel10 = 0; q.pan = 20; q.tilt = 9; p.hold10 = q.hold10 = 2; r.pts = {p, q};
      const Head h0 = r.h; r.picture = true; r.run(0, false, true, true, 260);
      for (int x = 0; x < 2; x++) for (int d = 0; d < 2; d++) for (int i = 0; i < STEPS; i++) if (fabsf(r.h.ax[x].v[d][i] - h0.ax[x].v[d][i]) > 1e-4f) { b.push_back(h0.ax[x].v[d][i] / r.real.ax[x].v[d][i] - 1); a.push_back(r.h.ax[x].v[d][i] / r.real.ax[x].v[d][i] - 1); } }
    check(pct(a, .5f) < 0.75f * pct(b, .5f) && pct(a, .9f) < 0.8f * pct(b, .9f), "навчання швидкостей", "%d ступенів: помилка таблиці до навчання половина до %.1f %% (90 %% %.1f %%), після — %.1f %% (%.1f %%)", (int)a.size(), 100 * pct(b, .5f), 100 * pct(b, .9f), 100 * pct(a, .5f), 100 * pct(a, .9f)); }
  // 5. Час переїзду, заданий користувачем
  { std::vector<float> d;
    for (int i = 0; i < 400; i++) { Rig r; Point p; p.pan = uni(5, 40); p.tilt = uni(-10, 10); p.speed = 100; p.accel10 = 10; p.hold10 = 0; r.pts = {p}; const float least = estimate(r.h, 0, 0, p); const float want = least + uni(1, 15); if (want > p.pan / 0.8f) continue; r.pts[0].time10 = (uint16_t)(want * 10); r.run(0, true, false, false, 300); if (!r.secs.empty()) d.push_back(r.secs[0] - want); }
    check(d.size() > 150 && pct(d, .9f) < 0.7f, "заданий час переїзду", "%d переїздів: 90 %% розбіжностей до %.2f с, найбільша %.2f с", (int)d.size(), pct(d, .9f), worst(d)); }
  // 6. Крайні випадки
  { Rig r; Point p; r.pts = {p}; r.run(0, true, false, false, 10); check(r.real.way == 0, "вже в точці", "голова не ворухнулась"); }
  { Rig r; Point a, b, c; a.hold10 = b.hold10 = c.hold10 = 0; b.pan = 10; c.pan = 20; r.pts = {a, b, c}; int stop = 0, was = 0; r.pr.start(r.pts.data(), 3, 0, false, false, r.h, r.ms); for (int i = 0; i < 60000; i++) { int o[2]; if (!r.pr.tick(r.h, r.ms, false, o)) break; if (was && !o[0]) stop++; was = o[0]; r.h.feed(o[0], o[1], .001f); r.real.step(o[0], o[1], .001f); r.ms++; } for (int i = 0; i < 1500; i++) r.real.step(0, 0, .001f); check(fabsf(r.real.cam[0] - 20) < .15f, "точки без паузи", "кінець %.2f° (треба 20), зупинок %d", r.real.cam[0], stop); }
  // «Пуск» здалеку, розрахунок до того ж збився, пауз немає зовсім: початок і кінець усе одно звірено за картинкою
  { std::vector<float> a0, a1; int st = 0; for (int s = 0; s < 40; s++) { Rig r; r.real.rough = true; r.real.spoil(0.06f, 0.05f); r.picture = true; for (int i = 0; i < 1500; i++) { r.h.feed(-6, 3, .001f); r.real.step(-6, 3, .001f); r.ms++; } r.h.put(r.h.pos(0) + uni(-4, 4), r.h.pos(1) + uni(-2, 2));
      Point a, b, c; a.hold10 = b.hold10 = c.hold10 = 0; b.pan = uni(6, 14); b.tilt = 3; c.pan = uni(16, 26); c.tilt = -4; r.pts = {a, b, c}; r.run(0, false, true, false, 90); st += r.stuck; if (r.errP.size() >= 3) { a0.push_back(hypotf(r.errP[0], r.errT[0])); a1.push_back(hypotf(r.errP.back(), r.errT.back())); } }
    check(a0.size() == 40 && worst(a0) < .3f && worst(a1) < .3f && !st, "«Пуск» здалеку, без пауз, з картинкою", "%d пусків: у початку 90 %% до %.2f° (найбільше %.2f°), наприкінці 90 %% до %.2f° (%.2f°)", (int)a0.size(), pct(a0, .9f), worst(a0), pct(a1, .9f), worst(a1)); }
  { Rig r; Point a, b; a.hold10 = 0; b.pan = 9; r.pts = {a, b}; r.picture = true; r.pr.start(r.pts.data(), 2, 0, false, true, r.h, r.ms); int t = 0, o[2] = {0, 0}; while (t < 3000 && r.pr.tick(r.h, r.ms, false, o) && !o[0]) { r.h.feed(0, 0, .001f); r.ms++; t++; } check(t < 60, "«Пуск», коли голова вже на початку", "рушила через %d мс", t); }
  { Rig r; Point a; a.pan = 30; r.pts = {a}; r.pr.start(r.pts.data(), 1, 0, false, true, r.h, r.ms); for (int i = 0; i < 3000; i++) r.tick(false); r.pr.stop(); int o[2] = {9, 9}; const bool on = r.pr.tick(r.h, r.ms, false, o); check(!on && !o[0] && !o[1], "зупинка посеред ходу", "ступені 0"); for (int i = 0; i < 1500; i++) { r.h.feed(0, 0, .001f); r.real.step(0, 0, .001f); } check(fabsf(r.h.pos(0) - r.real.cam[0]) < .12f, "після зупинки положення правильне", "за розрахунком %.2f°, насправді %.2f°", r.h.pos(0), r.real.cam[0]); }
  { std::vector<float> e; for (int s = 0; s < 200; s++) { Rig r; for (int m = 0; m < 12; m++) { const int p = (int)uni(-8.9f, 8.9f), t = (int)uni(-8.9f, 8.9f), n = (int)uni(60, 2500); for (int i = 0; i < n; i++) { r.h.feed(p, t, .001f); r.real.step(p, t, .001f); } } for (int i = 0; i < 2500; i++) { r.h.feed(0, 0, .001f); r.real.step(0, 0, .001f); } e.push_back(r.h.pos(0) - r.real.cam[0]); e.push_back(r.h.pos(1) - r.real.cam[1]); } check(worst(e) < .3f, "ручне кермування: розрахунок іде за головою", "200 сеансів по 12 рухів: 90 %% до %.3f°, найбільша %.3f°", pct(e, .9f), worst(e)); }
  printf("\n%d перевірок добре, %d погано\n", good, bad); return bad ? 1 : 0;
}
