// Двигун програм моста (src/motion.*) окремим процесом — для clients/tools/mock-bridge.mjs: щоб програми й веб можна було
// перевірити з точними рухами без прошивання моста. Голова — модель (head.h) або справжня (тоді імітатор шле ступені мосту).
//   c++ -std=c++11 -O2 -o motion-rig tools/motion/rig.cpp src/motion.cpp
// Рядки на вході: hand <ступінь пан> <нахил> | run <eye> <only> <from> <n> <точки ×7: pan tilt speed accel10 smooth hold10 time10>
//   | loop 0|1 | stop | see <pan> <tilt> <вік мс> | put <pan> <tilt> | bump <pan> <tilt> | cal <pan> <tilt> | reset | eta <номер> <n> <точки>
//   | tune <сповзання пан> <нахил> (°; −1 — заводське)
// На виході щотакту (40 на с): «T ступінь ступінь pos pos фаза точка всього лишилось спроб stuck seen taught | справжнє пан нахил, одометр, скільки «run» прочитано»;
//   «V …» — таблиця швидкостей (коли змінилась), «E номер …» — відповідь на eta, «U 0|1» — чи прийнято замір.
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>
#include <chrono>
#include <sstream>
#include <string>
#include <vector>

#include "head.h"

static uint32_t ms() { return (uint32_t)std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count(); }
static Head est; static Real real; static Program prog;
static bool loop_ = false; static int hand[2] = {0, 0}, now_[2] = {0, 0}, runs = 0;       // runs — скільки «run» уже прочитано

static std::vector<Point> points(std::istringstream& in) {
  int n = 0; in >> n; std::vector<Point> v;
  for (int i = 0; i < n && i < Program::MAX; i++) { Point p; int s = 60, a = 10, m = 70, h = 10, t = 0; in >> p.pan >> p.tilt >> s >> a >> m >> h >> t; p.speed = s; p.accel10 = a; p.smooth = m; p.hold10 = h; p.time10 = t; v.push_back(p); }
  return v;
}
static void table() {
  printf("V"); for (int a = 0; a < 2; a++) for (int i = 0; i < STEPS; i++) printf(" %.2f", (est.ax[a].v[0][i] + est.ax[a].v[1][i]) / 2);
  printf(" %.2f %.2f\n", est.maxSpeed(0), est.maxSpeed(1));
}
static void line(const std::string& l) {
  std::istringstream in(l); std::string c; in >> c;
  if (c == "hand") { in >> hand[0] >> hand[1]; if (prog.phase() != Program::Idle) prog.stop(); }
  else if (c == "run") { int eye = 0, only = 0, from = 0; in >> eye >> only >> from; std::vector<Point> v = points(in); hand[0] = hand[1] = 0; runs++; est.fresh(); if (!v.empty()) prog.start(v.data(), (int)v.size(), from, only, eye, est, ms()); }
  else if (c == "loop") { int v = 0; in >> v; loop_ = v; }
  else if (c == "stop") { prog.stop(); hand[0] = hand[1] = 0; }
  else if (c == "see") { float p = 0, t = 0; int age = 0; in >> p >> t >> age; printf("U %d\n", est.see(p, t, age / 1000.f)); }
  else if (c == "bump") { float p = 0, t = 0; in >> p >> t; real.cam[0] += p; real.cam[1] += t; }      // голову повернули рукою
  else if (c == "put") { float p = 0, t = 0; in >> p >> t; est.put(p, t); }
  else if (c == "cal") { float p = 0, t = 0; in >> p >> t; if (p > 0) est.scale(0, p); if (t > 0) est.scale(1, t); table(); }
  else if (c == "reset") { const float cr[2] = {est.ax[0].creep, est.ax[1].creep}; est.reset(); est.ax[0].creep = cr[0]; est.ax[1].creep = cr[1]; table(); }
  else if (c == "tune") { float p = -1, t = -1; in >> p >> t; est.ax[0].creep = p >= 0 ? p : factory(0).creep; est.ax[1].creep = t >= 0 ? t : factory(1).creep; }   // сповзання: −1 — заводське
  else if (c == "eta") { std::string id; in >> id; std::vector<Point> v = points(in); printf("E %s", id.c_str()); const int n = (int)v.size(); for (int i = 0; i < n; i++) printf(" %.1f", n > 1 ? estimate(est, v[i ? i - 1 : n - 1].pan, v[i ? i - 1 : n - 1].tilt, v[i]) : 0.f); printf("\n"); }
}
int main(int argc, char** argv) {
  if (argc > 1) { rng.seed((unsigned)atoi(argv[1])); real.spoil(.1f, .06f); real.rough = true; }      // «зіпсована» голова: інші швидкості, розкид
  fcntl(0, F_SETFL, O_NONBLOCK); setvbuf(stdout, nullptr, _IOLBF, 0);
  std::string buf; char tmp[4096]; uint32_t last = ms(), tick = 0; uint32_t taught = 0; table();
  for (;;) {
    const ssize_t r = read(0, tmp, sizeof tmp);
    if (r == 0) return 0;                          // імітатор закрився
    if (r > 0) { buf.append(tmp, (size_t)r); size_t e; while ((e = buf.find('\n')) != std::string::npos) { line(buf.substr(0, e)); buf.erase(0, e + 1); } }
    const uint32_t t = ms(); const float dt = (t - last) / 1000.f;
    if (dt <= 0) { usleep(500); continue; }
    last = t; est.feed(now_[0], now_[1], dt); real.step(now_[0], now_[1], dt);
    if (t - tick >= 25) {
      tick = t; int out[2] = {hand[0], hand[1]}; bool ended = false, stuck = false;
      if (prog.phase() != Program::Idle) { ended = !prog.tick(est, t, loop_, out); stuck = prog.stuck(); if (ended) hand[0] = hand[1] = 0; }
      now_[0] = out[0]; now_[1] = out[1];
      printf("T %d %d %.3f %.3f %d %d %d %.1f %d %d %.0f %u | %.3f %.3f %.3f %.3f %d\n", now_[0], now_[1], est.pos(0), est.pos(1), (int)prog.phase(), prog.at(), prog.count(), prog.left(t), prog.tries(), stuck, fminf(est.seenAgo(), 9.9f) * 1000, est.taught, real.cam[0], real.cam[1], est.odo(0), est.odo(1), runs);
      if (est.taught != taught) { taught = est.taught; table(); }
    }
    usleep(1000);
  }
}
