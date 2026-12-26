#pragma once
// Модель «справжньої» голови Zifon для перевірок на Mac: власні швидкості ступенів, запізнення, вибіг, люфт, сповзання.
// Користуються sim.cpp (стенд двигуна) і rig.cpp (двигун моста за імітатором для програм).
#include <math.h>
#include <stdlib.h>
#include <deque>
#include <random>
#include <utility>

#include "../../src/motion.h"
using namespace motion;

static std::mt19937 rng(20261223);
static float uni(float a, float b) { return std::uniform_real_distribution<float>(a, b)(rng); }

// Голова «насправді»: команда доходить із запізненням; рушає не одразу; люфт; вибіг. rough — кожен пуск трохи інший, як
// заміряно на справжній голові: швидкість ±6 % (ступені 1–2 ±10 %), «мертвий» час ×0,6…1,5, люфт ×0,6…1,2.
struct Real {
  Axis ax[2]; float cam[2] = {0, 0}, gear[2] = {0, 0}, run[2] = {0, 0}, creep[2] = {0, 0}, wait[2] = {0, 0}, f[2] = {1, 1}, sl[2] = {0, 0}; int k[2] = {0, 0}; float lag = 0.05f; bool rough = false, stuck[2] = {false, false};
  std::deque<std::pair<float, std::pair<int, int>>> q; float t = 0; double way = 0;
  Real() { ax[0] = factory(0); ax[1] = factory(1); sl[0] = ax[0].slack; sl[1] = ax[1].slack; }
  void spoil(float slow, float fast) {      // справжні швидкості відрізняються від таблиці
    for (int a = 0; a < 2; a++) for (int d = 0; d < 2; d++) for (int i = 0; i < STEPS; i++) ax[a].v[d][i] *= 1 + (i < 2 ? uni(-slow, slow) : uni(-fast, fast));
  }
  void push(int a, float d) {               // шестерня пройшла d
    const float s = sl[a]; gear[a] += d;
    if (gear[a] > s) { cam[a] += gear[a] - s; gear[a] = s; } else if (gear[a] < -s) { cam[a] += gear[a] + s; gear[a] = -s; }
  }
  void step(int p, int tl, float dt) {
    q.push_back({t + lag, {p, tl}}); t += dt;
    while (!q.empty() && q.front().first <= t) {
      const int n[2] = {q.front().second.first, q.front().second.second}; q.pop_front();
      for (int a = 0; a < 2; a++) if (n[a] != k[a]) {
        const int was = k[a], now = (n[a] > 0) == (was > 0) ? abs(n[a]) : 0;
        if (was && now < abs(was)) run[a] += (was > 0 ? 1 : -1) * (ax[a].run[was < 0][abs(was) - 1] - (now ? ax[a].run[was < 0][now - 1] : 0));
        if (was && !now && abs(was) > ax[a].slow) { cam[a] += gear[a]; gear[a] = 0; }
        creep[a] = was && !now ? (was > 0 ? 1 : -1) * ax[a].creep * (rough ? uni(.7f, 1.3f) : 1) : 0;
        if (n[a]) { stuck[a] = rough && a == 1 && n[a] == -1 && uni(0, 1) < .3f; const float w = ax[a].dead[n[a] < 0][abs(n[a]) - 1] * (rough ? uni(.6f, 1.5f) : 1); if (!was || (n[a] > 0) != (was > 0)) { wait[a] = w; f[a] = 1; if (rough) { f[a] = 1 + (abs(n[a]) < 3 ? uni(-.1f, .1f) : uni(-.06f, .06f)); sl[a] = ax[a].slack * uni(.6f, 1.2f); if (gear[a] > sl[a]) gear[a] = sl[a]; if (gear[a] < -sl[a]) gear[a] = -sl[a]; } } else if (w < wait[a]) wait[a] = w; }
        k[a] = n[a];
      }
    }
    for (int a = 0; a < 2; a++) {
      float left = dt; if (k[a] && wait[a] > 0) { const float u = fminf(left, wait[a]); wait[a] -= u; left -= u; }
      float d = k[a] && !stuck[a] ? (k[a] > 0 ? 1 : -1) * f[a] * ax[a].v[k[a] < 0][abs(k[a]) - 1] * left : 0;
      const float r = run[a] * dt / 0.25f; run[a] -= r; if (fabsf(run[a]) < 1e-4f) { cam[a] += run[a]; run[a] = 0; }
      if (!k[a] && creep[a] != 0) { const float u = creep[a] * dt / 0.4f; if (k[1 - a]) cam[a] += u; creep[a] -= u; }
      way += fabs(d); if (d != 0) push(a, d); cam[a] += r;
    }
  }
};
