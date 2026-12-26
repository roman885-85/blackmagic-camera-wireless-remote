// Той самий двигун (src/motion.*) для перевірки на справжній голові з Mac: Python через ctypes.
//   c++ -std=c++11 -O2 -shared -o motion.dylib tools/motion/capi.cpp src/motion.cpp
#include "../../src/motion.h"
using namespace motion;
struct Ctx { Head h; Program p; Point pts[Program::MAX]; int n = 0; uint32_t last = 0; };
extern "C" {
Ctx* m_new() { return new Ctx(); }
void m_free(Ctx* c) { delete c; }
void m_put(Ctx* c, float p, float t) { c->h.put(p, t); }
void m_point(Ctx* c, float pan, float tilt, int speed, int accel10, int smooth, int hold10, int time10) {
  if (c->n >= Program::MAX) return;
  Point& q = c->pts[c->n++]; q.pan = pan; q.tilt = tilt; q.speed = (uint8_t)speed; q.accel10 = (uint8_t)accel10; q.smooth = (uint8_t)smooth; q.hold10 = (uint16_t)hold10; q.time10 = (uint16_t)time10; }
void m_clear(Ctx* c) { c->n = 0; }
void m_start(Ctx* c, int from, int only, int align, uint32_t ms) { c->p.start(c->pts, c->n, from, only, align, c->h, ms); }
void m_stop(Ctx* c) { c->p.stop(); }
// один такт: фаза програми, ступені осей; положення рахується з минулого такту
int m_tick(Ctx* c, uint32_t ms, int loop, int* out, float* pos) {
  const bool on = c->p.tick(c->h, ms, loop, out);
  const float dt = c->last ? (ms - c->last) / 1000.0f : 0; c->last = ms;
  c->h.feed(out[0], out[1], dt > .2f ? .2f : dt); pos[0] = c->h.pos(0); pos[1] = c->h.pos(1);
  return on ? (int)c->p.phase() : 0; }
int m_at(Ctx* c) { return c->p.at(); }
int m_tries(Ctx* c) { return c->p.tries(); }
int m_see(Ctx* c, float pan, float tilt, float age) { return c->h.see(pan, tilt, age); }
void m_feed(Ctx* c, int p, int t, float dt) { c->h.feed(p, t, dt); }
float m_pos(Ctx* c, int a) { return c->h.pos(a); }
int m_low(Ctx* c, int a, int sign) { return c->h.low(a, sign); }
float m_eta(Ctx* c, float fp, float ft, int i) { return estimate(c->h, fp, ft, c->pts[i]); }
float m_speed(Ctx* c, int a, int d, int k) { return c->h.ax[a].v[d][k]; }
}
