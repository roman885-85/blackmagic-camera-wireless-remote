// Общее для клетки и ручки Tilta: оси клетки → оси FZ-1, резьбовые отверстия, головки винтов, плавная кривая
#pragma once
#include "sdf.h"
static const v3 SH{2.5, 2.4, 4.7};
template <class F> void cp(const char* n, const char* m, v3 lo, v3 hi, D cell, const F& f, D fine = 0) { part(n, m, lo - SH, hi - SH, cell, [&](v3 p) { return f(p + SH); }, fine); }
template <class F> void cdec(const char* n, const char* t, v3 o, v3 ux, v3 nn, D w, D h, const F& f, int nx = 8, int ny = 4) { decal(n, t, o - SH, ux, nn, w, h, [&](v3 p) { return f(p + SH); }, nx, ny, .02, 8); }
struct Hole { Fr f; D d, p, h, cs; };
static D cut(v3 p, const std::vector<Hole>& hs) { D c = 1e9; for (auto& h : hs) { v3 q = h.f(p); D r = max(fabs(q.x), fabs(q.y)) - h.d; if (r > 3 || q.z > 4 || q.z < -h.h - 4) { c = min(c, max(max(r * .7 + 1.4, .6), 0.)); continue; } c = min(c, h.p > 0 ? thread(q, h.d, h.p, h.h, h.cs) : hole(q, h.d, h.h, h.cs)); } return c; }
static Hole Q(v3 o, v3 n, D h = 9) { return {frame(o, n), 6.35, 1.27, h, .55}; }                 // 1/4"-20
static Hole T8(v3 o, v3 n, D h = 9) { return {frame(o, n), 9.53, 1.5875, h, .6}; }               // 3/8"-16
static Hole M(v3 o, v3 n, D d, D h = 9) { return {frame(o, n), d, d > 3.5 ? .7 : .5, h, .4}; }
static const v3 XP{1, 0, 0}, XN{-1, 0, 0}, YP{0, 1, 0}, YN{0, -1, 0}, ZP{0, 0, 1}, ZN{0, 0, -1};
// плавная кривая y(z) по точкам (кубическая, без выбросов)
struct Curve { std::vector<v2> p; D operator()(D x) const { int n = p.size(); if (x <= p[0].x) return p[0].y; if (x >= p[n - 1].x) return p[n - 1].y; int i = 0; while (x > p[i + 1].x) i++; auto sl = [&](int k) { if (k <= 0 || k >= n - 1) { int a = k <= 0 ? 0 : n - 2; return (p[a + 1].y - p[a].y) / (p[a + 1].x - p[a].x); } D a = (p[k].y - p[k - 1].y) / (p[k].x - p[k - 1].x), b = (p[k + 1].y - p[k].y) / (p[k + 1].x - p[k].x); return a * b <= 0 ? 0. : 2 * a * b / (a + b); }; D h = p[i + 1].x - p[i].x, t = (x - p[i].x) / h, m0 = sl(i) * h, m1 = sl(i + 1) * h; return (2 * t * t * t - 3 * t * t + 1) * p[i].y + (t * t * t - 2 * t * t + t) * m0 + (-2 * t * t * t + 3 * t * t) * p[i + 1].y + (t * t * t - t * t) * m1; } };
struct Scr { Fr f; D R, h, s; };
static D cap(v3 q, D R, D h, D s) { D r = hypot(q.x, q.y); D d = ext2(r - R, q.z, 0, h, .1, .35); d = min(d, max(r - R * .58, max(q.z - .1, -5 - q.z))); return Sr(d, max(hexsock({q.x, q.y}, s), h * .42 - q.z), .08); }
static D csk(v3 q, D R, D s) { D r = hypot(q.x, q.y); D d = Ir(max(q.z, (r - R - q.z * 1.) * .707), -R + 1 - q.z, .12); return Sr(d, max(hexsock({q.x, q.y}, s), -1.7 - q.z), .08); }
static D pan(v3 q, D R, D h) { D r = hypot(q.x, q.y), Rs = (R * R + h * h) / (2 * h); D d = Ir(max(r - R, len(v3{q.x, q.y, q.z + Rs - h}) - Rs), -1.5 - q.z, .12); return Sr(d, phillips(v3{q.x, q.y, q.z - h}, R * 1.16, R * .3, h + .4), .06); }
