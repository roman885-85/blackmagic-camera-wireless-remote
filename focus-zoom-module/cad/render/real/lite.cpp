// Полегшені копії точних моделей для USDZ: той самий вигляд, у кілька разів менше трикутників.
// Ребра зливаються за квадриками (Garland — Heckbert), поки нова вершина не далі eps мм від кожної з початкових граней; грані з поворотом до 38° лишаються плавними.
//   clang++ -O3 -march=native -std=c++17 lite.cpp -o lite && FZ_THREADS=6 ./lite <eps, мм> <звідки> <куди> [імена…]
//   звідки, куди — теки з *.fzm; без імен — усі. Наклейки (частини з малюнком) переписуються як є.
#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <queue>
#include <string>
#include <thread>
#include <vector>
using namespace std;
struct V3 { double x, y, z; V3 operator+(V3 o) const { return {x + o.x, y + o.y, z + o.z}; } V3 operator-(V3 o) const { return {x - o.x, y - o.y, z - o.z}; } V3 operator*(double k) const { return {x * k, y * k, z * k}; } };
static double dot(V3 a, V3 b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
static V3 cross(V3 a, V3 b) { return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x}; }
static double len(V3 a) { return sqrt(dot(a, a)); }
struct Q { double a = 0, b = 0, c = 0, d = 0, e = 0, f = 0, g = 0, h = 0, i = 0, j = 0;                                // симетрична 4 × 4: xx xy xz xw yy yz yw zz zw ww
  void plane(V3 n, double w, double k) { a += k * n.x * n.x; b += k * n.x * n.y; c += k * n.x * n.z; d += k * n.x * w; e += k * n.y * n.y; f += k * n.y * n.z; g += k * n.y * w; h += k * n.z * n.z; i += k * n.z * w; j += k * w * w; }
  Q operator+(const Q &o) const { Q r = *this; r.a += o.a; r.b += o.b; r.c += o.c; r.d += o.d; r.e += o.e; r.f += o.f; r.g += o.g; r.h += o.h; r.i += o.i; r.j += o.j; return r; }
  double at(V3 v) const { return a * v.x * v.x + e * v.y * v.y + h * v.z * v.z + 2 * (b * v.x * v.y + c * v.x * v.z + f * v.y * v.z + d * v.x + g * v.y + i * v.z) + j; } };
struct Part { string name, mat, tex; vector<float> v, uv; vector<int> f; vector<int16_t> n; int was = 0; };

static void simplify(Part &P, double eps) {
  const int nv = P.v.size() / 3, nf = P.f.size() / 3; if (nf < 64) return;
  vector<V3> v(nv); V3 o{0, 0, 0}; for (int i = 0; i < nv; i++) v[i] = {P.v[3 * i], P.v[3 * i + 1], P.v[3 * i + 2]}, o = o + v[i] * (1.0 / nv);
  for (auto &p : v) p = p - o;                                                                  // від середини: менші числа — точніші квадрики
  vector<array<int, 3>> f(nf); vector<char> dead(nf, 0); vector<vector<int>> at(nv); vector<Q> q(nv); vector<int> ver(nv, 0), mark(nv, 0); int tick = 0;
  auto nrm = [&](V3 a, V3 b, V3 c) { return cross(b - a, c - a); };
  for (int t = 0; t < nf; t++) { f[t] = {P.f[3 * t], P.f[3 * t + 1], P.f[3 * t + 2]}; if (f[t][0] == f[t][1] || f[t][1] == f[t][2] || f[t][0] == f[t][2]) { dead[t] = 1; continue; }
    V3 n = nrm(v[f[t][0]], v[f[t][1]], v[f[t][2]]); double l = len(n); for (int k : f[t]) at[k].push_back(t); if (l < 1e-14) continue; n = n * (1 / l); double w = -dot(n, v[f[t][0]]); for (int k : f[t]) q[k].plane(n, w, 1); }
  // край відкритої поверхні: площина впоперек — щоб край не з'їхав
  for (int t = 0; t < nf; t++) if (!dead[t]) for (int k = 0; k < 3; k++) { int a = f[t][k], b = f[t][(k + 1) % 3], c = 0; for (int s : at[a]) if (!dead[s] && (f[s][0] == b || f[s][1] == b || f[s][2] == b)) c++;
    if (c == 1) { V3 n = nrm(v[f[t][0]], v[f[t][1]], v[f[t][2]]), m = cross(v[b] - v[a], n); double l = len(m); if (l > 1e-14) { m = m * (1 / l); double w = -dot(m, v[a]); q[a].plane(m, w, 4); q[b].plane(m, w, 4); } } }
  struct E { double c; int a, b, va, vb; V3 p; bool operator<(const E &o) const { return c > o.c; } }; priority_queue<E> h; const double lim = eps * eps;
  auto push = [&](int a, int b) { Q s = q[a] + q[b]; V3 p = (v[a] + v[b]) * .5; double L2 = dot(v[a] - v[b], v[a] - v[b]);
    double A = s.a, B = s.b, C = s.c, D = s.e, F = s.f, G = s.h, det = A * (D * G - F * F) - B * (B * G - F * C) + C * (B * F - D * C), tr = A + D + G; V3 best = p; double eb = s.at(p);
    for (V3 c : {v[a], v[b]}) { double e = s.at(c); if (e < eb - 1e-15) eb = e, best = c; }
    if (fabs(det) > 1e-4 * tr * tr * tr) { V3 r{-s.d, -s.g, -s.i}; double id = 1 / det; V3 c{id * (r.x * (D * G - F * F) - B * (r.y * G - F * r.z) + C * (r.y * F - D * r.z)), id * (A * (r.y * G - F * r.z) - r.x * (B * G - F * C) + C * (B * r.z - r.y * C)), id * (A * (D * r.z - r.y * F) - B * (B * r.z - r.y * C) + r.x * (B * F - D * C))};
      double e = s.at(c); if (e < eb && dot(c - p, c - p) < 4 * L2) eb = e, best = c; }
    if (eb > lim) return; h.push({max(eb, 0.0) + 1e-5 * lim * L2, a, b, ver[a], ver[b], best}); };
  for (int t = 0; t < nf; t++) if (!dead[t]) for (int k = 0; k < 3; k++) { int a = f[t][k], b = f[t][(k + 1) % 3]; if (a < b) push(a, b); else { bool two = false; for (int s : at[a]) if (s != t && !dead[s] && (f[s][0] == b || f[s][1] == b || f[s][2] == b)) two = true; if (!two) push(b, a); } }
  while (!h.empty()) {
    E e = h.top(); h.pop(); if (ver[e.a] != e.va || ver[e.b] != e.vb) continue; int a = e.a, b = e.b, sh = 0, com = 0; bool ok = true;
    ++tick; for (int t : at[a]) if (!dead[t]) for (int k : f[t]) mark[k] = tick; mark[a] = mark[b] = 0;
    ++tick; for (int t : at[b]) if (!dead[t]) { bool has = f[t][0] == a || f[t][1] == a || f[t][2] == a; sh += has; for (int k : f[t]) if (k != b && mark[k] == tick - 1) com++, mark[k] = tick; }
    if (com != sh || sh == 0) continue;                                                       // інакше поверхня склеїлась би сама із собою
    for (int w = 0; w < 2 && ok; w++) { int s = w ? b : a, u = w ? a : b; for (int t : at[s]) { if (dead[t]) continue; auto &g = f[t]; if (g[0] == u || g[1] == u || g[2] == u) continue; V3 p[3]; for (int k = 0; k < 3; k++) p[k] = g[k] == s ? e.p : v[g[k]];
        V3 n0 = nrm(v[g[0]], v[g[1]], v[g[2]]), n1 = nrm(p[0], p[1], p[2]); double l0 = len(n0), l1 = len(n1), mx = max({dot(p[1] - p[0], p[1] - p[0]), dot(p[2] - p[1], p[2] - p[1]), dot(p[0] - p[2], p[0] - p[2])}); if (l1 < .012 * mx || (l0 > 1e-12 && dot(n0, n1) < .5 * l0 * l1)) { ok = false; break; } } }
    if (!ok) continue;
    v[a] = e.p; q[a] = q[a] + q[b]; vector<int> r; for (int t : at[a]) if (!dead[t]) { if (f[t][0] == b || f[t][1] == b || f[t][2] == b) dead[t] = 1; else r.push_back(t); }
    for (int t : at[b]) if (!dead[t]) { for (int &k : f[t]) if (k == b) k = a; r.push_back(t); }
    at[a].swap(r); vector<int>().swap(at[b]); ver[a]++; ver[b] = -1;
    ++tick; for (int t : at[a]) for (int k : f[t]) if (k != a && mark[k] != tick) { mark[k] = tick; push(min(a, k), max(a, k)); }
  }
  // нормалі: у кожному куті — середнє сусідніх граней (за площею й кутом), повернутих не більше ніж на 38°
  vector<int> id(nv, -1), ff; vector<float> vv; vector<V3> fn(nf); vector<double> fa(nf); const double cs = cos(38 * M_PI / 180); vector<int16_t> nn;
  for (int t = 0; t < nf; t++) if (!dead[t]) { V3 n = nrm(v[f[t][0]], v[f[t][1]], v[f[t][2]]); double l = len(n); fa[t] = l; fn[t] = l > 0 ? n * (1 / l) : V3{0, 0, 1}; }
  for (int t = 0; t < nf; t++) if (!dead[t]) for (int k : f[t]) {
    if (id[k] < 0) { id[k] = vv.size() / 3; V3 p = v[k] + o; vv.insert(vv.end(), {(float)p.x, (float)p.y, (float)p.z}); } ff.push_back(id[k]); V3 s{0, 0, 0};
    for (int u : at[k]) if (!dead[u] && dot(fn[u], fn[t]) > cs) { int i = f[u][0] == k ? 0 : f[u][1] == k ? 1 : 2; V3 e1 = v[f[u][(i + 1) % 3]] - v[k], e2 = v[f[u][(i + 2) % 3]] - v[k]; double a = acos(max(-1.0, min(1.0, dot(e1, e2) / (len(e1) * len(e2) + 1e-30)))); s = s + fn[u] * (fa[u] * a); }
    double l = len(s); s = l > 0 ? s * (1 / l) : fn[t]; for (double c : {s.x, s.y, s.z}) nn.push_back((int16_t)lround(max(-1.0, min(1.0, c)) * 32767)); }
  P.v.swap(vv); P.f.swap(ff); P.n.swap(nn);
}

int main(int c, char **a) {
  if (c < 4) { fprintf(stderr, "lite <eps, мм> <звідки> <куди> [імена…]\n"); return 2; }
  double eps = atof(a[1]); string src = a[2], dst = a[3]; vector<string> names(a + 4, a + c); int J = getenv("FZ_THREADS") ? atoi(getenv("FZ_THREADS")) : 6; filesystem::create_directories(dst);
  if (names.empty()) for (auto &e : filesystem::directory_iterator(src)) if (e.path().extension() == ".fzm") names.push_back(e.path().stem()); sort(names.begin(), names.end());
  for (auto &nm : names) {
    ifstream i(src + "/" + nm + ".fzm", ios::binary); char mg[4]; i.read(mg, 4); if (!i || string(mg, 4) != "FZM1") { fprintf(stderr, "немає або не той файл: %s\n", nm.c_str()); return 1; }
    auto i32 = [&] { int v; i.read((char *)&v, 4); return v; }; auto st = [&] { string s(i32(), 0); i.read(&s[0], s.size()); return s; }; vector<Part> p(i32()); size_t was = 0, now = 0;
    for (auto &q : p) { q.name = st(); q.mat = st(); q.tex = st(); int nv = i32(), nt = i32(), uv = i32(); q.v.resize(nv * 3); q.f.resize(nt * 3); q.n.resize(nt * 9); i.read((char *)q.v.data(), nv * 12); i.read((char *)q.f.data(), nt * 12); i.read((char *)q.n.data(), nt * 18); if (uv) q.uv.resize(nt * 6), i.read((char *)q.uv.data(), nt * 24); q.was = nt; was += nt; }
    if (!i) { fprintf(stderr, "файл обірвано: %s\n", nm.c_str()); return 1; }
    vector<int> ord(p.size()); for (size_t k = 0; k < p.size(); k++) ord[k] = k; sort(ord.begin(), ord.end(), [&](int x, int y) { return p[x].was > p[y].was; }); atomic<size_t> nx{0}; vector<thread> th;
    for (int j = 0; j < J; j++) th.emplace_back([&] { for (size_t k; (k = nx++) < p.size();) if (p[ord[k]].uv.empty()) simplify(p[ord[k]], eps); }); for (auto &t : th) t.join();
    ofstream o(dst + "/" + nm + ".fzm", ios::binary); auto w32 = [&](int v) { o.write((char *)&v, 4); }; auto ws = [&](const string &s) { w32(s.size()); o.write(s.data(), s.size()); }; o.write("FZM1", 4); w32(p.size());
    for (auto &q : p) { ws(q.name); ws(q.mat); ws(q.tex); w32(q.v.size() / 3); w32(q.f.size() / 3); w32(q.uv.empty() ? 0 : 1); o.write((char *)q.v.data(), q.v.size() * 4); o.write((char *)q.f.data(), q.f.size() * 4); o.write((char *)q.n.data(), q.n.size() * 2); o.write((char *)q.uv.data(), q.uv.size() * 4); now += q.f.size() / 3; }
    printf("%-12s %8.1f → %7.1f тис. трикутників\n", nm.c_str(), was / 1e3, now / 1e3); fflush(stdout);
  }
}
