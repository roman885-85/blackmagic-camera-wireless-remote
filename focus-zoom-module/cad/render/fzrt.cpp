// fzrt — рендер деталей FZ-1 трассировкой лучей на процессоре (без сторонних программ).
// Вход — текстовая сцена (см. render.py): сетки OFF/STL из OpenSCAD, материал = цвет детали, провода — сплайнами.
// Выход — PNG (свет, отражения, мягкие тени, слои печати, тонкий контур) и JSON с точками для номеров позиций.
// Сборка: clang++ -O3 -mavx2 -mfma -std=c++17 fzrt.cpp -lz -o fzrt      Запуск: nice -n 19 ./fzrt scene.txt
#include <immintrin.h>
#include <zlib.h>
#include <algorithm>
#include <atomic>
#include <climits>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <string>
#include <thread>
#include <unordered_map>
#include <vector>
using std::max; using std::min; using std::string; using std::vector;
static const float PI = 3.14159265358979f, INF = 1e30f;

struct V3 { float x, y, z; };
static inline V3 operator+(V3 a, V3 b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
static inline V3 operator-(V3 a, V3 b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
static inline V3 operator*(V3 a, V3 b) { return {a.x * b.x, a.y * b.y, a.z * b.z}; }
static inline V3 operator*(V3 a, float s) { return {a.x * s, a.y * s, a.z * s}; }
static inline V3 operator*(float s, V3 a) { return a * s; }
static inline V3 operator/(V3 a, float s) { return a * (1.f / s); }
static inline V3 operator-(V3 a) { return {-a.x, -a.y, -a.z}; }
static inline V3& operator+=(V3& a, V3 b) { a = a + b; return a; }
static inline float dot(V3 a, V3 b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
static inline V3 cross(V3 a, V3 b) { return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x}; }
static inline float len(V3 a) { return sqrtf(dot(a, a)); }
static inline V3 norm(V3 a) { float l = len(a); return l > 0 ? a / l : V3{0, 0, 1}; }
static inline V3 lerp(V3 a, V3 b, float t) { return a * (1 - t) + b * t; }
static inline float maxc(V3 a) { return max(a.x, max(a.y, a.z)); }
static inline float lum(V3 a) { return 0.2126f * a.x + 0.7152f * a.y + 0.0722f * a.z; }
static inline float clampf(float x, float a, float b) { return x < a ? a : x > b ? b : x; }
static inline float axis(V3 a, int i) { return i == 0 ? a.x : i == 1 ? a.y : a.z; }
static void onb(V3 n, V3& t, V3& b) {
  float s = n.z >= 0 ? 1.f : -1.f, a = -1.f / (s + n.z), c = n.x * n.y * a;
  t = {1 + s * n.x * n.x * a, s * c, -s * n.x}; b = {c, s + n.y * n.y * a, -n.y};
}
static float s2l(float c) { return c <= 0.04045f ? c / 12.92f : powf((c + 0.055f) / 1.055f, 2.4f); }
static float l2s(float c) { c = clampf(c, 0, 1); return c <= 0.0031308f ? 12.92f * c : 1.055f * powf(c, 1 / 2.4f) - 0.055f; }

// ---------------------------------------------------------------- случайные числа: Соболь с перемешиванием Оуэна
static inline uint32_t rev32(uint32_t x) { x = __builtin_bswap32(x); x = ((x & 0x0F0F0F0F) << 4) | ((x >> 4) & 0x0F0F0F0F);
  x = ((x & 0x33333333) << 2) | ((x >> 2) & 0x33333333); return ((x & 0x55555555) << 1) | ((x >> 1) & 0x55555555); }
static inline uint32_t hash32(uint32_t x) { x ^= x >> 16; x *= 0x21f0aaad; x ^= x >> 15; x *= 0xd35a2d97; x ^= x >> 15; return x; }
static inline uint32_t hash2(uint32_t a, uint32_t b) { return hash32(a ^ (b * 0x9E3779B9u + 0x7F4A7C15u + (a << 6) + (a >> 2))); }
static inline uint32_t lk(uint32_t x, uint32_t s) { x ^= x * 0x3d20adea; x += s; x *= (s >> 16) | 1; x ^= x * 0x05526c56; x ^= x * 0x53a22864; return x; }
static inline uint32_t owen(uint32_t x, uint32_t s) { return rev32(lk(rev32(x), s)); }
static inline uint32_t sob1(uint32_t i) { uint32_t r = 0; for (uint32_t v = 1u << 31; i; i >>= 1, v ^= v >> 1) if (i & 1) r ^= v; return r; }
struct Rng {
  uint32_t seed, idx, dim = 0;
  Rng(uint32_t px, uint32_t py, uint32_t i, uint32_t salt) { seed = hash2(hash2(px, py), salt); idx = i; }
  void next2(float& a, float& b) {
    uint32_t s = hash2(seed, dim++), i = owen(idx, s);
    a = min((owen(rev32(i), hash2(s, 1))) * 2.3283064e-10f, 0.99999994f);
    b = min((owen(sob1(i), hash2(s, 2))) * 2.3283064e-10f, 0.99999994f);
  }
  float next1() { uint32_t s = hash2(seed, dim++), i = owen(idx, s); return min(owen(rev32(i), hash2(s, 1)) * 2.3283064e-10f, 0.99999994f); }
};

// ---------------------------------------------------------------- материалы, объекты, сцена
struct Mat {
  string name; V3 col{0.5f, 0.5f, 0.5f}, emit{0, 0, 0}; float metal = 0, rough = 0.5f, spec = 1, coat = 0, coatRough = 0.08f;
  float bevel = 0, alpha = 1, nAmp = 0, nScale = 1, cVar = 0; bool fdm = false; float brush = 0; V3 brushDir{0, 0, 1};
};
struct Xf { float m[12] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0};
  V3 p(V3 v) const { return {m[0] * v.x + m[1] * v.y + m[2] * v.z + m[3], m[4] * v.x + m[5] * v.y + m[6] * v.z + m[7], m[8] * v.x + m[9] * v.y + m[10] * v.z + m[11]}; }
  V3 d(V3 v) const { return {m[0] * v.x + m[1] * v.y + m[2] * v.z, m[4] * v.x + m[5] * v.y + m[6] * v.z, m[8] * v.x + m[9] * v.y + m[10] * v.z}; }
  V3 dT(V3 v) const { return {m[0] * v.x + m[4] * v.y + m[8] * v.z, m[1] * v.x + m[5] * v.y + m[9] * v.z, m[2] * v.x + m[6] * v.y + m[10] * v.z}; }   // обратный поворот
  float det() const { return m[0] * (m[5] * m[10] - m[6] * m[9]) - m[1] * (m[4] * m[10] - m[6] * m[8]) + m[2] * (m[4] * m[9] - m[5] * m[8]); }
  V3 inv(V3 q) const { return dT(q - V3{m[3], m[7], m[11]}); } };
struct Obj { string name; Xf x; V3 fd{0, 0, 1}; float fh = 0, fo = 0; float alpha = 1; bool lines = true; };
struct Tri { V3 a, b, c, na, nb, nc; uint16_t mat, obj; };
struct Light { V3 c, u, v, n, e; float area; };
static vector<Mat> mats; static vector<Obj> objs; static vector<Tri> tris; static vector<Light> lights;
static std::map<uint32_t, int> cmap; static std::map<string, int> mname;
static int W = 1200, HH = 800, spp = 64, nthreads = 14, maxDepth = 6;
static V3 cE{0, -300, 200}, cT{0, 0, 0}, cU{0, 0, 1}, cF, cR, cV; static bool ortho = false; static float cam = 30, lensR = 0, focusD = 0;
static V3 bgc{1, 1, 1}, envZ{0.9f, 0.92f, 0.95f}, envH{0.65f, 0.65f, 0.65f}, envN{0.35f, 0.35f, 0.35f}; static bool hasGround = false;
static float groundZ = 0, groundAlb = 0.8f, exposure = 1, lineK = 0, lineW = 1.0f, creaseLine = 28; static bool pure = false, denoiseOn = true; static bool anyAlpha = false;
static string outp = "out.png"; static float groundFade = 0; static V3 shadowTint{1, 1, 1};

// ---------------------------------------------------------------- BVH8 (AVX2)
struct AB { V3 lo{INF, INF, INF}, hi{-INF, -INF, -INF};
  void g(V3 p) { lo = {min(lo.x, p.x), min(lo.y, p.y), min(lo.z, p.z)}; hi = {max(hi.x, p.x), max(hi.y, p.y), max(hi.z, p.z)}; }
  void g(const AB& b) { if (b.lo.x > b.hi.x) return; g(b.lo); g(b.hi); }  // порожній кошик не розтягує коробку до безкінечності
  float area() const { V3 d = hi - lo; return d.x < 0 ? 0 : d.x * d.y + d.y * d.z + d.z * d.x; } };
struct alignas(32) Node8 { float b[2][3][8]; int child[8]; };
struct alignas(32) Tri8 { float v0[3][8], e1[3][8], e2[3][8]; int id[8]; };
static vector<Node8> nodes; static vector<Tri8> blocks; static vector<int> order_;
struct B2 { AB b; int l = -1, r = -1, first = 0, count = 0; };
static vector<B2> b2; static vector<AB> tb; static vector<V3> tc;
static int build2(int first, int count) {
  int me = (int)b2.size(); b2.emplace_back(); AB b, cb;
  for (int i = 0; i < count; i++) { int t = order_[first + i]; b.g(tb[t]); cb.g(tc[t]); }
  b2[me].b = b; b2[me].first = first; b2[me].count = count;
  if (count <= 4) return me;
  const int NB = 16; float best = INF; int bax = -1, bsp = 0; V3 ext = cb.hi - cb.lo;
  for (int ax = 0; ax < 3; ax++) {
    float e = axis(ext, ax), lo = axis(cb.lo, ax); if (e < 1e-7f) continue;
    AB bb[NB]; int cn[NB] = {0};
    for (int i = 0; i < count; i++) { int t = order_[first + i]; int k = min(NB - 1, (int)((axis(tc[t], ax) - lo) / e * NB)); cn[k]++; bb[k].g(tb[t]); }
    float ra[NB]; int rc[NB]; AB acc; int c = 0;
    for (int k = NB - 1; k > 0; k--) { acc.g(bb[k]); c += cn[k]; ra[k] = acc.area(); rc[k] = c; }
    AB la; c = 0;
    for (int k = 0; k < NB - 1; k++) { la.g(bb[k]); c += cn[k]; if (!c || !rc[k + 1]) continue;
      float cost = la.area() * c + ra[k + 1] * rc[k + 1]; if (cost < best) { best = cost; bax = ax; bsp = k; } }
  }
  if (bax < 0) { if (count <= 8) return me; }
  else if (count <= 8 && best >= b.area() * count) return me;
  int mid;
  if (bax < 0) mid = first + count / 2;
  else { float e = axis(ext, bax), lo = axis(cb.lo, bax);
    auto it = std::partition(order_.begin() + first, order_.begin() + first + count, [&](int t) { return min(NB - 1, (int)((axis(tc[t], bax) - lo) / e * NB)) <= bsp; });
    mid = (int)(it - order_.begin()); }
  if (mid == first || mid == first + count) mid = first + count / 2;
  int l = build2(first, mid - first), r = build2(mid, first + count - mid);
  b2[me].l = l; b2[me].r = r; b2[me].count = 0; return me;
}
static int mkLeaf(const B2& n) {
  int id = (int)blocks.size(); Tri8 t; memset(&t, 0, sizeof t); for (int i = 0; i < 8; i++) t.id[i] = -1;
  for (int i = 0; i < n.count; i++) { const Tri& q = tris[order_[n.first + i]]; V3 e1 = q.b - q.a, e2 = q.c - q.a;
    for (int a = 0; a < 3; a++) { t.v0[a][i] = axis(q.a, a); t.e1[a][i] = axis(e1, a); t.e2[a][i] = axis(e2, a); } t.id[i] = order_[n.first + i]; }
  blocks.push_back(t); return ~id;
}
static int collapse(int n2) {
  int me = (int)nodes.size(); nodes.emplace_back(); vector<int> ch;
  if (b2[n2].l < 0) ch = {n2}; else ch = {b2[n2].l, b2[n2].r};
  while (ch.size() < 8) { int bi = -1; float ba = -1; for (size_t i = 0; i < ch.size(); i++) if (b2[ch[i]].l >= 0 && b2[ch[i]].b.area() > ba) { ba = b2[ch[i]].b.area(); bi = (int)i; }
    if (bi < 0) break; int c = ch[bi]; ch[bi] = b2[c].l; ch.push_back(b2[c].r); }
  Node8 N; for (int i = 0; i < 8; i++) { bool ok = i < (int)ch.size();
    for (int a = 0; a < 3; a++) { N.b[0][a][i] = ok ? axis(b2[ch[i]].b.lo, a) : INF; N.b[1][a][i] = ok ? axis(b2[ch[i]].b.hi, a) : -INF; } N.child[i] = INT_MIN; }
  for (size_t i = 0; i < ch.size(); i++) N.child[i] = b2[ch[i]].l < 0 ? mkLeaf(b2[ch[i]]) : collapse(ch[i]);
  nodes[me] = N; return me;
}
static void buildBvh() {
  size_t n = tris.size(); tb.resize(n); tc.resize(n); order_.resize(n);
  for (size_t i = 0; i < n; i++) { AB b; b.g(tris[i].a); b.g(tris[i].b); b.g(tris[i].c); tb[i] = b; tc[i] = (b.lo + b.hi) * 0.5f; order_[i] = (int)i; }
  b2.reserve(n); if (n) { build2(0, (int)n); collapse(0); } b2.clear(); b2.shrink_to_fit(); tb.clear(); tc.clear(); tb.shrink_to_fit(); tc.shrink_to_fit();
}
struct Hit { float t = INF, u = 0, v = 0; int id = -1; };
template <bool ANY> static bool trace(V3 o, V3 d, float tmin, Hit& h, int onlyObj = -1) {
  if (nodes.empty()) return false;
  V3 id = {1 / (fabsf(d.x) > 1e-12f ? d.x : copysignf(1e-12f, d.x)), 1 / (fabsf(d.y) > 1e-12f ? d.y : copysignf(1e-12f, d.y)), 1 / (fabsf(d.z) > 1e-12f ? d.z : copysignf(1e-12f, d.z))};
  int sx = id.x < 0, sy = id.y < 0, sz = id.z < 0;
  __m256 ox = _mm256_set1_ps(o.x), oy = _mm256_set1_ps(o.y), oz = _mm256_set1_ps(o.z), ix = _mm256_set1_ps(id.x), iy = _mm256_set1_ps(id.y), iz = _mm256_set1_ps(id.z);
  __m256 dx = _mm256_set1_ps(d.x), dy = _mm256_set1_ps(d.y), dz = _mm256_set1_ps(d.z), tm = _mm256_set1_ps(tmin), sc = _mm256_set1_ps(1.0000004f);
  int st[256]; float sd[256]; int sp = 0; st[sp] = 0; sd[sp++] = 0; bool found = false;
  while (sp) {
    --sp; if (sd[sp] > h.t) continue; int n = st[sp];
    if (n >= 0) {
      const Node8& N = nodes[n];
      __m256 t0 = _mm256_max_ps(_mm256_max_ps(_mm256_mul_ps(_mm256_sub_ps(_mm256_load_ps(N.b[sx][0]), ox), ix), _mm256_mul_ps(_mm256_sub_ps(_mm256_load_ps(N.b[sy][1]), oy), iy)),
                                _mm256_max_ps(_mm256_mul_ps(_mm256_sub_ps(_mm256_load_ps(N.b[sz][2]), oz), iz), tm));
      __m256 t1 = _mm256_min_ps(_mm256_min_ps(_mm256_mul_ps(_mm256_sub_ps(_mm256_load_ps(N.b[!sx][0]), ox), ix), _mm256_mul_ps(_mm256_sub_ps(_mm256_load_ps(N.b[!sy][1]), oy), iy)),
                                _mm256_min_ps(_mm256_mul_ps(_mm256_sub_ps(_mm256_load_ps(N.b[!sz][2]), oz), iz), _mm256_set1_ps(h.t)));
      int mask = _mm256_movemask_ps(_mm256_cmp_ps(t0, _mm256_mul_ps(t1, sc), _CMP_LE_OQ)); if (!mask) continue;
      alignas(32) float td[8]; _mm256_store_ps(td, t0); int base = sp;
      while (mask) { int i = __builtin_ctz(mask); mask &= mask - 1; int c = N.child[i]; if (c == INT_MIN) continue;
        int j = sp++; float t = td[i]; while (j > base && sd[j - 1] < t) { sd[j] = sd[j - 1]; st[j] = st[j - 1]; j--; } sd[j] = t; st[j] = c; }
    } else {
      const Tri8& T = blocks[~n];
      __m256 e1x = _mm256_load_ps(T.e1[0]), e1y = _mm256_load_ps(T.e1[1]), e1z = _mm256_load_ps(T.e1[2]), e2x = _mm256_load_ps(T.e2[0]), e2y = _mm256_load_ps(T.e2[1]), e2z = _mm256_load_ps(T.e2[2]);
      __m256 px = _mm256_fmsub_ps(dy, e2z, _mm256_mul_ps(dz, e2y)), py = _mm256_fmsub_ps(dz, e2x, _mm256_mul_ps(dx, e2z)), pz = _mm256_fmsub_ps(dx, e2y, _mm256_mul_ps(dy, e2x));
      __m256 det = _mm256_fmadd_ps(e1x, px, _mm256_fmadd_ps(e1y, py, _mm256_mul_ps(e1z, pz)));
      __m256 inv = _mm256_div_ps(_mm256_set1_ps(1), det);
      __m256 tx = _mm256_sub_ps(ox, _mm256_load_ps(T.v0[0])), ty = _mm256_sub_ps(oy, _mm256_load_ps(T.v0[1])), tz = _mm256_sub_ps(oz, _mm256_load_ps(T.v0[2]));
      __m256 u = _mm256_mul_ps(_mm256_fmadd_ps(tx, px, _mm256_fmadd_ps(ty, py, _mm256_mul_ps(tz, pz))), inv);
      __m256 qx = _mm256_fmsub_ps(ty, e1z, _mm256_mul_ps(tz, e1y)), qy = _mm256_fmsub_ps(tz, e1x, _mm256_mul_ps(tx, e1z)), qz = _mm256_fmsub_ps(tx, e1y, _mm256_mul_ps(ty, e1x));
      __m256 v = _mm256_mul_ps(_mm256_fmadd_ps(dx, qx, _mm256_fmadd_ps(dy, qy, _mm256_mul_ps(dz, qz))), inv);
      __m256 t = _mm256_mul_ps(_mm256_fmadd_ps(e2x, qx, _mm256_fmadd_ps(e2y, qy, _mm256_mul_ps(e2z, qz))), inv);
      __m256 z = _mm256_set1_ps(-1e-6f), one = _mm256_set1_ps(1.000001f);
      __m256 m = _mm256_and_ps(_mm256_and_ps(_mm256_cmp_ps(u, z, _CMP_GE_OQ), _mm256_cmp_ps(v, z, _CMP_GE_OQ)), _mm256_and_ps(_mm256_cmp_ps(_mm256_add_ps(u, v), one, _CMP_LE_OQ),
                 _mm256_and_ps(_mm256_cmp_ps(t, tm, _CMP_GT_OQ), _mm256_cmp_ps(t, _mm256_set1_ps(h.t), _CMP_LT_OQ))));
      int mask = _mm256_movemask_ps(m); if (!mask) continue;
      alignas(32) float ts[8], us[8], vs[8]; _mm256_store_ps(ts, t); _mm256_store_ps(us, u); _mm256_store_ps(vs, v);
      while (mask) { int i = __builtin_ctz(mask); mask &= mask - 1; int k = T.id[i]; if (k < 0 || ts[i] >= h.t) continue;
        if (onlyObj >= 0 && tris[k].obj != onlyObj) continue;
        h.t = ts[i]; h.u = us[i]; h.v = vs[i]; h.id = k; found = true; if (ANY) return true; }
    }
  }
  return found;
}

// ---------------------------------------------------------------- шум для матовых и литых поверхностей
static float vh(int x, int y, int z) { return (hash32((uint32_t)x * 73856093u ^ (uint32_t)y * 19349663u ^ (uint32_t)z * 83492791u) & 0xFFFFFF) / 16777215.f; }
static float vnoise(V3 p) {
  int x = (int)floorf(p.x), y = (int)floorf(p.y), z = (int)floorf(p.z); float fx = p.x - x, fy = p.y - y, fz = p.z - z;
  fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy); fz = fz * fz * (3 - 2 * fz);
  auto L = [](float a, float b, float t) { return a + (b - a) * t; };
  return L(L(L(vh(x, y, z), vh(x + 1, y, z), fx), L(vh(x, y + 1, z), vh(x + 1, y + 1, z), fx), fy),
           L(L(vh(x, y, z + 1), vh(x + 1, y, z + 1), fx), L(vh(x, y + 1, z + 1), vh(x + 1, y + 1, z + 1), fx), fy), fz);
}

// ---------------------------------------------------------------- поверхность в точке
struct Surf { V3 p, ng, ns, col, emit; float metal, a, F0s, coat, ca, alpha; int obj, mat; };
static float triAlpha(int id) { const Tri& t = tris[id]; return mats[t.mat].alpha * objs[t.obj].alpha; }
static V3 smoothN(const Hit& h) { const Tri& t = tris[h.id]; return norm(t.na * (1 - h.u - h.v) + t.nb * h.u + t.nc * h.v); }
static void surface(V3 o, V3 d, const Hit& h, Rng& r, bool primary, Surf& s) {
  const Tri& t = tris[h.id]; const Mat& m = mats[t.mat]; const Obj& ob = objs[t.obj];
  s.p = o + d * h.t; s.ng = norm(cross(t.b - t.a, t.c - t.a)); s.ns = smoothN(h); if (dot(s.ns, s.ng) < 0) s.ns = -s.ns;
  if (dot(s.ng, d) > 0) { s.ng = -s.ng; s.ns = -s.ns; }
  s.col = m.col; s.emit = m.emit; s.metal = m.metal; float rough = m.rough; s.coat = m.coat; s.ca = max(m.coatRough * m.coatRough, 1e-3f); s.F0s = 0.04f * m.spec; s.obj = t.obj; s.mat = t.mat;
  s.alpha = m.alpha * ob.alpha;
  V3 n = s.ns;
  if (primary && m.bevel > 0) {                                  // фаска рёбер: нормаль усредняется с соседней гранью той же детали
    V3 T, B; onb(s.ng, T, B); V3 sum = n; float R = m.bevel;
    for (int k = 0; k < 4; k++) {
      float u1, u2; r.next2(u1, u2); float pick = r.next1(); V3 aN = s.ng, aT = T, aB = B; float pN = 0.5f, pT = 0.25f, pB = 0.25f;
      if (pick >= 0.75f) { aN = B; aB = s.ng; pN = 0.25f; pB = 0.5f; } else if (pick >= 0.5f) { aN = T; aT = s.ng; pN = 0.25f; pT = 0.5f; }
      float rr = R * sqrtf(u1), ph = 2 * PI * u2, ht = sqrtf(max(0.f, R * R - rr * rr)); if (r.next1() < 0.5f) aN = -aN;
      Hit q; q.t = 2 * ht; V3 po = s.p + aN * ht + aT * (rr * cosf(ph)) + aB * (rr * sinf(ph));
      if (ht > 1e-4f && trace<false>(po, -aN, 0, q, t.obj)) {
        if (tris[q.id].mat != t.mat) continue; const Tri& qt = tris[q.id]; V3 qg = norm(cross(qt.b - qt.a, qt.c - qt.a)), qn = smoothN(q); if (dot(qn, qg) < 0) qn = -qn;
        if (dot(qn, d) > 0.35f) continue; float wn = pN * fabsf(dot(aN, qg)), wt = pT * fabsf(dot(aT, qg)), wb = pB * fabsf(dot(aB, qg)); float w = wn / (wn * wn + wt * wt + wb * wb + 1e-6f);
        sum += qn * w * 0.5f;
      }
    }
    n = norm(sum); if (dot(n, d) > -0.02f) n = s.ns;
  }
  V3 lp{0, 0, 0}; if (m.fdm || m.nAmp > 0 || m.brush > 0 || m.cVar > 0) lp = ob.x.inv(s.p);
  if (m.fdm && ob.fh > 0) {                                      // слои печати
    float q = (dot(s.p, ob.fd) - ob.fo) / ob.fh, k = floorf(q), u = (q - k) * 2 - 1, c = dot(s.ng, ob.fd), wall = sqrtf(max(0.f, 1 - c * c));
    uint32_t hk = hash32((uint32_t)(int)k * 2654435761u); float rnd = (hk & 1023) / 1023.f - 0.5f;
    if (wall > 0.12f) { float til = 0.55f * u * fabsf(u) * wall + 0.05f * rnd; n = norm(n + ob.fd * til); s.col = s.col * (1 + 0.05f * rnd); }
    else { V3 e1, e2; onb(ob.fd, e1, e2); float ang = ((int)k & 1) ? 0.7854f : -0.7854f; V3 dr = e1 * cosf(ang) + e2 * sinf(ang); float w = dot(s.p, dr) / 0.45f, wu = (w - floorf(w)) * 2 - 1;
      if (c > 0) n = norm(n + dr * (0.10f * wu * fabsf(wu))); else { float g = 2.2f; V3 z = lp * g; n = norm(n + V3{vnoise(z) - 0.5f, vnoise(z + V3{31, 7, 3}) - 0.5f, vnoise(z + V3{5, 43, 17}) - 0.5f} * 0.16f); } }
  }
  if (m.nAmp > 0) { V3 z = lp * m.nScale; n = norm(n + V3{vnoise(z) - 0.5f, vnoise(z + V3{31, 7, 3}) - 0.5f, vnoise(z + V3{5, 43, 17}) - 0.5f} * m.nAmp); }
  if (m.brush > 0) { V3 bd = ob.x.d(m.brushDir); V3 z = lp * 1.0f; float f = dot(z, m.brushDir); float nn = vnoise(V3{f * 14, 3.1f, 7.7f}) + 0.5f * vnoise(V3{f * 37, 1.1f, 2.7f}) - 0.75f; n = norm(n + bd * (nn * m.brush)); }
  if (m.cVar > 0) s.col = s.col * (1 + m.cVar * (vnoise(lp * 1.7f) + 0.6f * vnoise(lp * 7.f) - 0.8f));
  if (dot(n, d) > -0.01f) n = norm(n - d * (dot(n, d) + 0.02f));
  s.ns = n; s.a = max(rough * rough, 2e-3f);
}

// ---------------------------------------------------------------- BSDF: ламберт + GGX + лак
static float ggxD(float c, float a) { float a2 = a * a, q = c * c * (a2 - 1) + 1; return a2 / (PI * q * q); }
static float lam(float c, float a) { float c2 = c * c; return (-1 + sqrtf(1 + a * a * max(0.f, 1 - c2) / max(c2, 1e-7f))) * 0.5f; }
static V3 fres(V3 f0, float c) { float k = powf(clampf(1 - c, 0, 1), 5); return f0 + (V3{1, 1, 1} - f0) * k; }
static V3 sampVndf(V3 v, float a, float u1, float u2) {
  V3 w = norm(V3{v.x * a, v.y * a, v.z}); float ph = 2 * PI * u1, z = (1 - u2) * (1 + w.z) - w.z, st = sqrtf(clampf(1 - z * z, 0, 1)); V3 c{st * cosf(ph), st * sinf(ph), z}; V3 h = c + w; return norm(V3{h.x * a, h.y * a, h.z});
}
struct Bs { V3 t, b, n, v; V3 F0, kd; float a, ca, coat, ps, pc, pd; };
static void mkBs(const Surf& s, V3 wo, Bs& q) {
  q.n = s.ns; onb(q.n, q.t, q.b); q.v = {dot(wo, q.t), dot(wo, q.b), max(dot(wo, q.n), 1e-3f)}; q.a = s.a; q.ca = s.ca; q.coat = s.coat;
  q.F0 = lerp(V3{s.F0s, s.F0s, s.F0s}, s.col, s.metal); q.kd = s.col * (1 - s.metal);
  float fs = lum(fres(q.F0, q.v.z)), fc = q.coat * fres({0.04f, 0.04f, 0.04f}, q.v.z).x, fd = lum(q.kd) * (1 - fs); fs = max(fs, 0.05f); float S = fs * (1 - fc) + fc + fd * (1 - fc) + 1e-6f;
  q.ps = fs * (1 - fc) / S; q.pc = fc / S; q.pd = max(0.f, 1 - q.ps - q.pc);
}
static V3 evalBs(const Bs& q, V3 l, float& pdf) {               // f·cos, l — в локальных осях
  pdf = 0; if (l.z <= 1e-5f) return {0, 0, 0}; V3 h = norm(l + q.v); float vh_ = max(dot(q.v, h), 1e-4f);
  float D = ggxD(h.z, q.a), lv = lam(q.v.z, q.a), ll = lam(l.z, q.a); V3 F = fres(q.F0, vh_); V3 f = F * (D / ((1 + lv + ll) * 4 * q.v.z)); pdf += q.ps * D / ((1 + lv) * 4 * q.v.z);
  V3 Fd = fres(q.F0, max(q.v.z, 0.f)), Fl = fres(q.F0, l.z); V3 kd = q.kd * (V3{1, 1, 1} - Fd) * (V3{1, 1, 1} - Fl); f += kd * (l.z / PI * 1.05f); pdf += q.pd * l.z / PI;
  if (q.coat > 0) { float Dc = ggxD(h.z, q.ca), cv = lam(q.v.z, q.ca), cl = lam(l.z, q.ca), Fc = q.coat * fres({0.04f, 0.04f, 0.04f}, vh_).x; f = f * (1 - Fc); float g = Fc * Dc / ((1 + cv + cl) * 4 * q.v.z); f += V3{g, g, g}; pdf += q.pc * Dc / ((1 + cv) * 4 * q.v.z); }
  return f;
}
static V3 envL(V3 d) {
  float z = d.z; V3 c = z >= 0 ? lerp(envH, envZ, powf(z, 0.6f)) : lerp(envH, envN, powf(-z, 0.5f)); return c;
}
static bool hitLight(V3 o, V3 d, float tmax, int& li, float& t) {
  bool f = false; for (size_t i = 0; i < lights.size(); i++) { const Light& L = lights[i]; float c = dot(d, L.n); if (c >= -1e-6f) continue; float q = dot(L.c - o, L.n) / c; if (q <= 1e-3f || q >= tmax) continue;
    V3 p = o + d * q - L.c; float a = dot(p, L.u) / dot(L.u, L.u), b = dot(p, L.v) / dot(L.v, L.v); if (fabsf(a) <= 1 && fabsf(b) <= 1) { tmax = q; t = q; li = (int)i; f = true; } }
  return f;
}
static float visible(V3 o, V3 d, float tmax) {                  // доля света (полупрозрачные детали пропускают)
  if (!anyAlpha) { Hit h; h.t = tmax; return trace<true>(o, d, 1.5e-3f, h) ? 0.f : 1.f; }
  float k = 1; float t0 = 1.5e-3f; for (int i = 0; i < 24; i++) { Hit h; h.t = tmax; if (!trace<false>(o, d, t0, h)) return k; k *= 1 - triAlpha(h.id); if (k < 0.01f) return 0; t0 = h.t + 1.5e-3f; } return k;
}
struct Lsum { V3 L; };
static float groundT(V3 o, V3 d) { if (!hasGround || d.z >= -1e-6f) return INF; float t = (groundZ - o.z) / d.z; return t > 1.5e-3f ? t : INF; }

// свет в точке пути; первый луч уже пересёк сцену
static V3 radiance(V3 o, V3 d, Rng& r, int depth0, float pdfPrev, bool prevDelta) {
  V3 L{0, 0, 0}, T{1, 1, 1};
  for (int depth = depth0; depth < maxDepth; depth++) {
    Hit h; bool ok = trace<false>(o, d, 1.5e-3f, h); float tg = groundT(o, d), tend = min(ok ? h.t : INF, tg); int li; float tl;
    if (hitLight(o, d, tend, li, tl)) { const Light& q = lights[li]; float pl = tl * tl / (-dot(d, q.n) * q.area * lights.size()), w = prevDelta ? 1 : pdfPrev * pdfPrev / (pdfPrev * pdfPrev + pl * pl); V3 c = T * q.e * w; float mx = maxc(c); if (mx > 6 && depth > 1) c = c * (6 / mx); L += c; return L; }
    if (tend >= INF) { L += T * envL(d); return L; }
    Surf s; bool gr = tg < (ok ? h.t : INF);
    if (gr) { s.p = o + d * tg; s.ng = s.ns = {0, 0, 1}; s.col = V3{groundAlb, groundAlb, groundAlb} * bgc; s.emit = {0, 0, 0}; s.metal = 0; s.a = 0.5f; s.F0s = 0; s.coat = 0; s.ca = 0.01f; s.alpha = 1; s.obj = -1; }
    else surface(o, d, h, r, false, s);
    if (s.alpha < 1 && r.next1() >= s.alpha) { o = s.p; continue; }
    L += T * s.emit; Bs q; mkBs(s, -d, q);
    if (!lights.empty()) {                                       // прямой свет от софтбоксов
      float u1, u2; r.next2(u1, u2); int k = min((int)(r.next1() * lights.size()), (int)lights.size() - 1); const Light& Q = lights[k]; V3 lp = Q.c + Q.u * (2 * u1 - 1) + Q.v * (2 * u2 - 1), w = lp - s.p; float d2 = dot(w, w), dl = sqrtf(d2); w = w / dl; float cl = -dot(w, Q.n);
      if (cl > 0 && dot(w, s.ng) > 0) { float pb; V3 f = evalBs(q, {dot(w, q.t), dot(w, q.b), dot(w, q.n)}, pb); if (pb > 0) { float pl = d2 / (cl * Q.area * lights.size()), mw = pl * pl / (pl * pl + pb * pb); V3 c = T * f * Q.e * (mw / pl); if (maxc(c) > 1e-5f) { float vv = visible(s.p + s.ng * 1e-3f, w, dl - 2e-3f); float mx = maxc(c); if (mx > 6 && depth > 0) c = c * (6 / mx); L += c * vv; } } }
    }
    float u1, u2; r.next2(u1, u2); float pk = r.next1(); V3 l;
    if (pk < q.pd) { float ra = sqrtf(u1), ph = 2 * PI * u2; l = {ra * cosf(ph), ra * sinf(ph), sqrtf(max(0.f, 1 - u1))}; }
    else { V3 hh = sampVndf(q.v, pk < q.pd + q.ps ? q.a : q.ca, u1, u2); l = hh * (2 * dot(q.v, hh)) - q.v; }
    float pdf; V3 f = evalBs(q, l, pdf); if (pdf <= 1e-9f) return L; V3 wi = q.t * l.x + q.b * l.y + q.n * l.z; if (dot(wi, s.ng) <= 0) return L;
    T = T * f * (1 / pdf); o = s.p + s.ng * 1e-3f; d = norm(wi); pdfPrev = pdf; prevDelta = false;
    if (depth > 2) { float k = clampf(maxc(T), 0.05f, 0.95f); if (r.next1() >= k) return L; T = T / k; }
  }
  return L;
}

// ---------------------------------------------------------------- камера
static void camRay(float px, float py, float u1, float u2, V3& o, V3& d) {
  float sx = (2 * px / W - 1) * W / HH, sy = 1 - 2 * py / HH;
  if (ortho) { o = cE + cR * (sx * cam / 2) + cV * (sy * cam / 2); d = cF; return; }
  float k = tanf(cam * PI / 360); d = norm(cF + cR * (sx * k) + cV * (sy * k)); o = cE;
  if (lensR > 0) { float ft = focusD / dot(d, cF); V3 f = o + d * ft; float r = lensR * sqrtf(u1), a = 2 * PI * u2; o = o + cR * (r * cosf(a)) + cV * (r * sinf(a)); d = norm(f - o); }
}

// ---------------------------------------------------------------- загрузка сеток
struct RawMesh { vector<V3> v; vector<int> f; vector<uint32_t> c; };
static bool readAll(const string& p, vector<char>& b) { FILE* f = fopen(p.c_str(), "rb"); if (!f) return false; fseek(f, 0, SEEK_END); long n = ftell(f); fseek(f, 0, SEEK_SET); b.resize(n + 1); size_t k = fread(b.data(), 1, n, f); fclose(f); b[k] = 0; return true; }
static bool loadOff(const string& p, RawMesh& m) {
  vector<char> b; if (!readAll(p, b)) return false; char* s = b.data(); while (*s && !(*s >= '0' && *s <= '9')) s++;
  long nv = strtol(s, &s, 10), nf = strtol(s, &s, 10); strtol(s, &s, 10); m.v.resize(nv); for (long i = 0; i < nv; i++) { m.v[i].x = strtof(s, &s); m.v[i].y = strtof(s, &s); m.v[i].z = strtof(s, &s); }
  for (long i = 0; i < nf; i++) { long k = strtol(s, &s, 10); int id[64]; for (long j = 0; j < k; j++) { int q = (int)strtol(s, &s, 10); if (j < 64) id[j] = q; } uint32_t c = 0xFFFFFFFF; int cc[4], nc = 0; while (*s && *s != '\n') { while (*s == ' ' || *s == '\r') s++; if (*s && *s != '\n') { char* e; long q = strtol(s, &e, 10); if (e == s) { s++; continue; } s = e; if (nc < 4) cc[nc++] = (int)q; } }
    if (nc >= 3) c = (cc[0] << 16) | (cc[1] << 8) | cc[2]; for (long j = 2; j < min(k, 64L); j++) { m.f.push_back(id[0]); m.f.push_back(id[j - 1]); m.f.push_back(id[j]); m.c.push_back(c); } }
  return true;
}
static bool loadStl(const string& p, RawMesh& m) {
  vector<char> b; if (!readAll(p, b) || b.size() < 84) return false; uint32_t n; memcpy(&n, &b[80], 4); std::unordered_map<string, int> mp; mp.reserve(n);
  for (uint32_t i = 0; i < n; i++) { const char* q = &b[84 + i * 50 + 12]; for (int k = 0; k < 3; k++) { V3 v; memcpy(&v, q + 12 * k, 12); v.x += 0.f; v.y += 0.f; v.z += 0.f; string key((char*)&v, 12); auto it = mp.find(key); int id; if (it == mp.end()) { id = (int)m.v.size(); m.v.push_back(v); mp[key] = id; } else id = it->second; m.f.push_back(id); } m.c.push_back(0xFFFFFFFF); }
  return true;
}
static void addMesh(RawMesh& m, const Xf& x, int obj, int forceMat, float crease, const vector<uint32_t>& skip, const vector<uint32_t>& only) {
  size_t nf = m.c.size(); bool flip = x.det() < 0; vector<V3> P(m.v.size()); for (size_t i = 0; i < P.size(); i++) P[i] = x.p(m.v[i]);
  if (flip) for (size_t i = 0; i < nf; i++) std::swap(m.f[3 * i + 1], m.f[3 * i + 2]);
  vector<V3> fn(nf); vector<int> st(P.size() + 1, 0); for (size_t i = 0; i < nf; i++) { fn[i] = cross(P[m.f[3 * i + 1]] - P[m.f[3 * i]], P[m.f[3 * i + 2]] - P[m.f[3 * i]]); for (int k = 0; k < 3; k++) st[m.f[3 * i + k] + 1]++; }
  for (size_t i = 0; i < P.size(); i++) st[i + 1] += st[i]; vector<int> adj(nf * 3), pos(st.begin(), st.end() - 1); for (size_t i = 0; i < nf; i++) for (int k = 0; k < 3; k++) adj[pos[m.f[3 * i + k]]++] = (int)(i * 3 + k);
  float cc = cosf(crease * PI / 180); static std::map<uint32_t, int> unk;
  for (size_t i = 0; i < nf; i++) {
    uint32_t c = m.c[i]; if (!only.empty() && std::find(only.begin(), only.end(), c) == only.end()) continue; if (std::find(skip.begin(), skip.end(), c) != skip.end()) continue;
    if (len(fn[i]) < 1e-12f) continue; V3 n = norm(fn[i]); Tri t; V3* ns[3] = {&t.na, &t.nb, &t.nc}; t.a = P[m.f[3 * i]]; t.b = P[m.f[3 * i + 1]]; t.c = P[m.f[3 * i + 2]];
    for (int k = 0; k < 3; k++) { int v = m.f[3 * i + k]; V3 s{0, 0, 0}; for (int q = st[v]; q < st[v + 1]; q++) { int j = adj[q] / 3, kk = adj[q] % 3; if (m.c[j] != c) continue; float l = len(fn[j]); if (l < 1e-12f || dot(fn[j], n) < cc * l) continue;
        V3 e1 = norm(P[m.f[3 * j + (kk + 1) % 3]] - P[v]), e2 = norm(P[m.f[3 * j + (kk + 2) % 3]] - P[v]); s += fn[j] * acosf(clampf(dot(e1, e2), -1, 1)); } *ns[k] = len(s) > 0 ? norm(s) : n; }
    int mt = forceMat; if (mt < 0) { auto it = cmap.find(c); if (it != cmap.end()) mt = it->second; else { if (!unk[c]++) fprintf(stderr, "нет материала для цвета %06x (%s)\n", c, objs[obj].name.c_str()); Mat q; q.name = "auto"; q.col = {s2l((c >> 16 & 255) / 255.f), s2l((c >> 8 & 255) / 255.f), s2l((c & 255) / 255.f)}; if (c == 0xFFFFFFFF) q.col = {0.4f, 0.4f, 0.4f}; mats.push_back(q); cmap[c] = mt = (int)mats.size() - 1; } }
    t.mat = (uint16_t)mt; t.obj = (uint16_t)obj; tris.push_back(t);
  }
}
static V3 catmull(V3 a, V3 b, V3 c, V3 d, float t) {            // центростремительный сплайн — без петель на коротких участках
  auto kn = [](V3 p, V3 q) { return max(powf(dot(q - p, q - p), 0.25f), 1e-3f); }; float t0 = 0, t1 = t0 + kn(a, b), t2 = t1 + kn(b, c), t3 = t2 + kn(c, d), u = t1 + (t2 - t1) * t;
  V3 A1 = a * ((t1 - u) / (t1 - t0)) + b * ((u - t0) / (t1 - t0)), A2 = b * ((t2 - u) / (t2 - t1)) + c * ((u - t1) / (t2 - t1)), A3 = c * ((t3 - u) / (t3 - t2)) + d * ((u - t2) / (t3 - t2));
  V3 B1 = A1 * ((t2 - u) / (t2 - t0)) + A2 * ((u - t0) / (t2 - t0)), B2 = A2 * ((t3 - u) / (t3 - t1)) + A3 * ((u - t1) / (t3 - t1)); return B1 * ((t2 - u) / (t2 - t1)) + B2 * ((u - t1) / (t2 - t1));
}
static void addTube(vector<V3> p, float R, int mat, int obj, bool spline, int sides) {
  vector<V3> c; if (spline && p.size() > 2) { V3 a = p[0] * 2 - p[1], z = p.back() * 2 - p[p.size() - 2]; vector<V3> q; q.push_back(a); for (V3 v : p) q.push_back(v); q.push_back(z);
    for (size_t i = 1; i + 2 < q.size(); i++) { int n = max(4, min(40, (int)(len(q[i + 1] - q[i]) / (R * 0.9f)) + 3)); for (int k = 0; k < n; k++) c.push_back(catmull(q[i - 1], q[i], q[i + 1], q[i + 2], (float)k / n)); } c.push_back(p.back()); } else c = p;
  int n = (int)c.size(); if (n < 2) return; V3 T = norm(c[1] - c[0]), N, B; onb(T, N, B); vector<V3> ring, nr;
  for (int i = 0; i < n; i++) { V3 t = norm(i == 0 ? c[1] - c[0] : i == n - 1 ? c[n - 1] - c[n - 2] : c[i + 1] - c[i - 1]); V3 ax = cross(T, t); float s = len(ax), co = dot(T, t); if (s > 1e-6f) { ax = ax / s; auto rot = [&](V3 v) { return v * co + cross(ax, v) * s + ax * (dot(ax, v) * (1 - co)); }; N = rot(N); } T = t; N = norm(N - T * dot(N, T)); B = cross(T, N);
    for (int k = 0; k < sides; k++) { float a = 2 * PI * k / sides; V3 d = N * cosf(a) + B * sinf(a); ring.push_back(c[i] + d * R); nr.push_back(d); } }
  auto tri = [&](V3 a, V3 b, V3 cc, V3 na, V3 nb, V3 nc) { Tri t{a, b, cc, na, nb, nc, (uint16_t)mat, (uint16_t)obj}; tris.push_back(t); };
  for (int i = 0; i + 1 < n; i++) for (int k = 0; k < sides; k++) { int a = i * sides + k, b = i * sides + (k + 1) % sides, e = a + sides, f = b + sides; tri(ring[a], ring[b], ring[f], nr[a], nr[b], nr[f]); tri(ring[a], ring[f], ring[e], nr[a], nr[f], nr[e]); }
  V3 t0 = norm(c[0] - c[1]), t1 = norm(c[n - 1] - c[n - 2]); for (int k = 1; k + 1 < sides; k++) { tri(ring[0], ring[k + 1], ring[k], t0, t0, t0); int q = (n - 1) * sides; tri(ring[q], ring[q + k], ring[q + k + 1], t1, t1, t1); }
}

// ---------------------------------------------------------------- PNG
static void be32(vector<uint8_t>& o, uint32_t v) { for (int i = 3; i >= 0; i--) o.push_back(v >> (8 * i) & 255); }
static void chunk(FILE* f, const char* t, const vector<uint8_t>& d) { vector<uint8_t> b; be32(b, (uint32_t)d.size()); b.insert(b.end(), t, t + 4); b.insert(b.end(), d.begin(), d.end()); be32(b, (uint32_t)crc32(0, &b[4], (uInt)(b.size() - 4))); fwrite(b.data(), 1, b.size(), f); }
static void writePng(const string& p, int w, int h, int ch, const vector<uint8_t>& px) {
  FILE* f = fopen(p.c_str(), "wb"); if (!f) { fprintf(stderr, "не пишется %s\n", p.c_str()); return; } const uint8_t sig[8] = {137, 80, 78, 71, 13, 10, 26, 10}; fwrite(sig, 1, 8, f); vector<uint8_t> d; be32(d, w); be32(d, h); d.push_back(8); d.push_back(ch == 1 ? 0 : ch == 3 ? 2 : 6); d.push_back(0); d.push_back(0); d.push_back(0); chunk(f, "IHDR", d);
  size_t st = (size_t)w * ch; vector<uint8_t> raw((st + 1) * h); vector<uint8_t> tr(st); for (int y = 0; y < h; y++) { const uint8_t *r = &px[y * st], *u = y ? r - st : nullptr; long best = LONG_MAX; for (int ft = 0; ft < 5; ft++) { long s = 0; for (size_t x = 0; x < st; x++) { int a = x >= (size_t)ch ? r[x - ch] : 0, b = u ? u[x] : 0, c = (u && x >= (size_t)ch) ? u[x - ch] : 0, pr = 0; if (ft == 1) pr = a; else if (ft == 2) pr = b; else if (ft == 3) pr = (a + b) / 2; else if (ft == 4) { int q = a + b - c, pa = abs(q - a), pb = abs(q - b), pc = abs(q - c); pr = pa <= pb && pa <= pc ? a : pb <= pc ? b : c; } tr[x] = (uint8_t)(r[x] - pr); s += abs((int8_t)tr[x]); } if (s < best) { best = s; raw[y * (st + 1)] = ft; memcpy(&raw[y * (st + 1) + 1], tr.data(), st); } } }
  uLongf cl = compressBound(raw.size()); vector<uint8_t> z(cl); compress2(z.data(), &cl, raw.data(), raw.size(), 7); z.resize(cl); chunk(f, "IDAT", z); chunk(f, "IEND", {}); fclose(f);
}

template <class F> static void par(int n, F fn) { std::atomic<int> k{0}; vector<std::thread> th; for (int t = 0; t < nthreads; t++) th.emplace_back([&] { for (int i; (i = k++) < n;) fn(i); }); for (auto& t : th) t.join(); }

// ---------------------------------------------------------------- шумоподавление: нелокальные средние с опорой на нормали и цвет детали
static void denoise(vector<float>& C, const vector<float>& Var, const vector<float>& Ft, int NC, int NF) {
  int R = 6, P = 1; size_t N = (size_t)W * HH; vector<float> out(N * NC, 0.f); const float kc = 0.55f, kf = 0.45f; int band = 32, nb = (HH + band - 1) / band;
  par(nb, [&](int bi) {
    int y0 = bi * band, y1 = min(HH, y0 + band), h0 = max(0, y0 - P), h1 = min(HH, y1 + P); int hh = h1 - h0; vector<float> D(W * hh), S(W * hh), w(W * (y1 - y0), 0.f), sw(W * (y1 - y0), 0.f), wm(W * (y1 - y0), 0.f), acc((size_t)W * (y1 - y0) * NC, 0.f);
    for (int dy = -R; dy <= R; dy++) for (int dx = -R; dx <= R; dx++) { if (!dx && !dy) continue;
      for (int y = h0; y < h1; y++) { int yy = y + dy; float* dr = &D[(y - h0) * W]; if (yy < 0 || yy >= HH) { std::fill(dr, dr + W, 1e4f); continue; } for (int x = 0; x < W; x++) { int xx = x + dx; if (xx < 0 || xx >= W) { dr[x] = 1e4f; continue; } size_t a = (size_t)y * W + x, b = (size_t)yy * W + xx; float s = 0; for (int c = 0; c < NC; c++) { float df = C[a * NC + c] - C[b * NC + c], va = Var[a * NC + c], vb = Var[b * NC + c]; s += (df * df - (va + min(va, vb))) / (1e-5f + kc * kc * (va + vb)); } dr[x] = s / NC; } }
      for (int y = 0; y < hh; y++) for (int x = 0; x < W; x++) { float s = 0; int n = 0; for (int k = -P; k <= P; k++) { int q = x + k; if (q >= 0 && q < W) { s += D[y * W + q]; n++; } } S[y * W + x] = s / n; }
      for (int y = y0; y < y1; y++) { int yy = y + dy; if (yy < 0 || yy >= HH) continue; for (int x = 0; x < W; x++) { int xx = x + dx; if (xx < 0 || xx >= W) continue; float s = 0; int n = 0; for (int k = -P; k <= P; k++) { int q = y + k; if (q >= h0 && q < h1) { s += S[(q - h0) * W + x]; n++; } } s /= n;
          size_t a = (size_t)y * W + x, b = (size_t)yy * W + xx; float f = 0; for (int c = 0; c < NF; c++) { float df = Ft[a * NF + c] - Ft[b * NF + c]; f += df * df; } f /= kf * kf * 0.02f; float ww = expf(-max(0.f, max(s, f))); if (ww < 1e-4f) continue; size_t i = (size_t)(y - y0) * W + x; for (int c = 0; c < NC; c++) acc[i * NC + c] += C[b * NC + c] * ww; sw[i] += ww; wm[i] = max(wm[i], ww); } } }
    for (int y = y0; y < y1; y++) for (int x = 0; x < W; x++) { size_t a = (size_t)y * W + x, i = (size_t)(y - y0) * W + x; float ws = max(wm[i], 1e-3f), t = sw[i] + ws; for (int c = 0; c < NC; c++) out[a * NC + c] = (acc[i * NC + c] + C[a * NC + c] * ws) / t; }
  });
  C.swap(out);
}
static V3 neutral(V3 c) {
  const float sc = 0.76f, ds = 0.15f; float x = min(c.x, min(c.y, c.z)), of = x < 0.08f ? x - 6.25f * x * x : 0.04f; c = c - V3{of, of, of}; float pk = maxc(c); if (pk < sc) return c; float d = 1 - sc, np = 1 - d * d / (pk + d - sc); c = c * (np / pk); float g = 1 - 1 / (ds * (pk - np) + 1); return lerp(c, V3{np, np, np}, g);
}

// ---------------------------------------------------------------- разбор сцены
static V3 hexc(const string& s) { unsigned v = strtoul(s.c_str() + (s[0] == '#'), nullptr, 16); return {s2l((v >> 16 & 255) / 255.f), s2l((v >> 8 & 255) / 255.f), s2l((v & 255) / 255.f)}; }
static uint32_t hexu(const string& s) { return (uint32_t)strtoul(s.c_str() + (s[0] == '#'), nullptr, 16); }
int main(int ac, char** av) {
  if (ac < 2) { fprintf(stderr, "fzrt scene.txt\n"); return 1; } vector<char> b; if (!readAll(av[1], b)) { fprintf(stderr, "нет сцены\n"); return 1; } std::map<string, RawMesh> cache;
  char* save; for (char* ln = strtok_r(b.data(), "\n", &save); ln; ln = strtok_r(nullptr, "\n", &save)) {
    vector<string> t; { char* s2; for (char* q = strtok_r(ln, " \t\r", &s2); q; q = strtok_r(nullptr, " \t\r", &s2)) t.push_back(q); } if (t.empty() || t[0][0] == '%') continue; auto F = [&](size_t i) { return i < t.size() ? strtof(t[i].c_str(), nullptr) : 0.f; }; auto V = [&](size_t i) { return V3{F(i), F(i + 1), F(i + 2)}; }; const string& k = t[0];
    if (k == "size") { W = (int)F(1); HH = (int)F(2); } else if (k == "spp") spp = (int)F(1); else if (k == "threads") nthreads = (int)F(1); else if (k == "depth") maxDepth = (int)F(1); else if (k == "out") outp = t[1]; else if (k == "camera") { ortho = t[1] == "ortho"; cE = V(2); cT = V(5); cU = V(8); cam = F(11); } else if (k == "dof") { lensR = F(1); focusD = F(2); }
    else if (k == "bg") bgc = hexc(t[1]); else if (k == "env") { envZ = V(1); envH = V(4); envN = V(7); } else if (k == "light") { Light L; L.c = V(1); L.u = V(4); L.v = V(7); L.e = V(10); V3 n = cross(L.u, L.v); L.area = 4 * len(n); L.n = norm(n); lights.push_back(L); } else if (k == "ground") { hasGround = true; groundZ = F(1); if (t.size() > 2) groundAlb = F(2); } else if (k == "exposure") exposure = F(1);
    else if (k == "lines") { lineK = F(1); if (t.size() > 2) lineW = F(2); if (t.size() > 3) creaseLine = F(3); } else if (k == "pure") pure = true; else if (k == "nodenoise") denoiseOn = false;
    else if (k == "mat") { Mat m; m.name = t[1]; for (size_t i = 2; i < t.size();) { const string& q = t[i]; if (q == "col") { m.col = hexc(t[i + 1]); i += 2; } else if (q == "metal") { m.metal = F(i + 1); i += 2; } else if (q == "rough") { m.rough = F(i + 1); i += 2; } else if (q == "spec") { m.spec = F(i + 1); i += 2; } else if (q == "coat") { m.coat = F(i + 1); m.coatRough = F(i + 2); i += 3; } else if (q == "emit") { m.emit = hexc(t[i + 1]) * F(i + 2); i += 3; } else if (q == "bevel") { m.bevel = F(i + 1); i += 2; } else if (q == "alpha") { m.alpha = F(i + 1); i += 2; } else if (q == "noise") { m.nAmp = F(i + 1); m.nScale = F(i + 2); i += 3; } else if (q == "var") { m.cVar = F(i + 1); i += 2; } else if (q == "brush") { m.brush = F(i + 1); m.brushDir = V(i + 2); i += 5; } else if (q == "fdm") { m.fdm = true; i++; } else { fprintf(stderr, "mat: %s?\n", q.c_str()); i++; } } if (m.alpha < 1) anyAlpha = true; mats.push_back(m); mname[m.name] = (int)mats.size() - 1; }
    else if (k == "raw") { vector<char> d; if (!readAll(t[1], d)) { fprintf(stderr, "нет %s\n", t[1].c_str()); return 2; } size_t p = 4; int no; memcpy(&no, &d[p], 4); p += 4; for (int i = 0; i < no; i++) { int h[3]; memcpy(h, &d[p], 12); p += 12; Obj o; o.name = string(&d[p], h[0]); p += h[0]; o.lines = h[1] != 0; objs.push_back(o); if (mats.empty()) mats.push_back(Mat()); for (int q = 0; q < h[2]; q++, p += 72) { Tri z; memcpy(&z.a, &d[p], 72); z.mat = 0; z.obj = (uint16_t)(objs.size() - 1); tris.push_back(z); } } }
    else if (k == "map") { auto it = mname.find(t[2]); if (it == mname.end()) fprintf(stderr, "map: нет материала %s\n", t[2].c_str()); else cmap[hexu(t[1])] = it->second; }
    else if (k == "mesh" || k == "tube") { Obj o; o.name = t[1]; int mt = -1; float crease = 32; vector<uint32_t> skip, only; size_t i = 3; float R = 1; bool spl = true; int sides = 14; vector<V3> pts; V3 fd{0, 0, 1};
      for (; i < t.size();) { const string& q = t[i]; if (q == "xf") { for (int j = 0; j < 12; j++) o.x.m[j] = F(i + 1 + j); i += 13; } else if (q == "mat") { auto it = mname.find(t[i + 1]); if (it == mname.end()) fprintf(stderr, "нет материала %s\n", t[i + 1].c_str()); else mt = it->second; i += 2; } else if (q == "crease") { crease = F(i + 1); i += 2; } else if (q == "fdm") { fd = V(i + 1); o.fh = F(i + 4); i += 5; } else if (q == "alpha") { o.alpha = F(i + 1); if (o.alpha < 1) anyAlpha = true; i += 2; } else if (q == "skip") { skip.push_back(hexu(t[i + 1])); i += 2; } else if (q == "only") { only.push_back(hexu(t[i + 1])); i += 2; } else if (q == "nolines") { o.lines = false; i++; } else if (q == "r") { R = F(i + 1); i += 2; } else if (q == "straight") { spl = false; i++; } else if (q == "sides") { sides = (int)F(i + 1); i += 2; } else if (q == "pts") { for (size_t j = i + 1; j + 2 < t.size() + 0 && j + 2 <= t.size() - 1; j += 3) pts.push_back(V(j)); i = t.size(); } else { fprintf(stderr, "%s: %s?\n", o.name.c_str(), q.c_str()); i++; } }
      o.fd = norm(o.x.d(fd)); o.fo = dot(o.x.p({0, 0, 0}), o.fd); objs.push_back(o); int oi = (int)objs.size() - 1;
      if (k == "tube") { if (mt < 0) mt = 0; addTube(pts, R, mt, oi, spl, sides); } else { auto it = cache.find(t[2]); if (it == cache.end()) { RawMesh m; bool ok = t[2].size() > 4 && t[2].substr(t[2].size() - 4) == ".stl" ? loadStl(t[2], m) : loadOff(t[2], m); if (!ok) { fprintf(stderr, "нет сетки %s\n", t[2].c_str()); return 2; } it = cache.emplace(t[2], m).first; } RawMesh m = it->second; addMesh(m, o.x, oi, mt, crease, skip, only); } }
    else fprintf(stderr, "сцена: %s?\n", k.c_str());
  }
  cF = norm(cT - cE); cR = norm(cross(cF, cU)); cV = cross(cR, cF); buildBvh(); fprintf(stderr, "%s: треугольников %zu, деталей %zu\n", outp.c_str(), tris.size(), objs.size());
  size_t N = (size_t)W * HH; const int NC = 6, NF = 6; vector<float> C(N * NC, 0.f), C2(N * NC, 0.f), F(N * NF, 0.f), A(N, 0.f);
  if (!pure) {
    int ts = 32, tw = (W + ts - 1) / ts, th = (HH + ts - 1) / ts; std::atomic<int> done{0};
    par(tw * th, [&](int ti) {
      int x0 = (ti % tw) * ts, y0 = (ti / tw) * ts;
      for (int y = y0; y < min(HH, y0 + ts); y++) for (int x = x0; x < min(W, x0 + ts); x++) {
        size_t i = (size_t)y * W + x; float sum[NC] = {0}, sq[NC] = {0}, ft[NF] = {0}; float al = 0; V3 S0{0, 0, 0}, S1{0, 0, 0}; const int G = 8; float gr[G][NC]; memset(gr, 0, sizeof gr); V3 gs0[G], gs1[G]; int gb[G] = {0}; for (int g = 0; g < G; g++) gs0[g] = gs1[g] = {0, 0, 0}; int per = max(1, spp / G);
        for (int s = 0; s < spp; s++) {
          int g = min(G - 1, s / per); Rng r(x, y, s, 77); float a, bb, u1, u2; r.next2(a, bb); r.next2(u1, u2); auto tent = [](float u) { return u < 0.5f ? sqrtf(2 * u) - 1 : 1 - sqrtf(2 - 2 * u); }; V3 o, d; camRay(x + 0.5f + tent(a) * 0.8f, y + 0.5f + tent(bb) * 0.8f, u1, u2, o, d);
          V3 L{0, 0, 0}; bool obj = false; V3 oo = o;
          for (int pass = 0; pass < 32; pass++) {
            Hit h; bool ok = trace<false>(oo, d, 1e-3f, h); float tg = groundT(oo, d);
            if (!ok || tg < h.t) {                               // фон: белый лист, на нём — только тень и отсвет деталей
              if (tg < INF) { V3 p = oo + d * tg, n{0, 0, 1}; V3 num{0, 0, 0}, den{0, 0, 0};
                if (!lights.empty()) { float q1, q2; r.next2(q1, q2); int k = min((int)(r.next1() * lights.size()), (int)lights.size() - 1); const Light& Q = lights[k]; V3 lp = Q.c + Q.u * (2 * q1 - 1) + Q.v * (2 * q2 - 1), w = lp - p; float d2 = dot(w, w), dl = sqrtf(d2); w = w / dl; float cl = -dot(w, Q.n); if (cl > 0 && w.z > 0) { V3 c = Q.e * (w.z * cl * Q.area * lights.size() / (d2 * PI)); den += c; num += c * visible(p + n * 1e-3f, w, dl - 2e-3f); } }
                float q1, q2; r.next2(q1, q2); float ra = sqrtf(q1), ph = 2 * PI * q2; V3 w{ra * cosf(ph), ra * sinf(ph), sqrtf(max(0.f, 1 - q1))}; int li; float tl; bool toL = hitLight(p, w, INF, li, tl); V3 e = envL(w); if (!toL) den += e; Hit hh; if (trace<true>(p, w, 2e-3f, hh)) { V3 q = radiance(p + n * 1e-3f, w, r, 1, 1e9f, false); float mx = maxc(q); if (mx > 2) q = q * (2 / mx); num += q * 0.85f; } else if (!toL) num += e;
                gs0[g] += den; gs1[g] += num; } else { gs0[g] += V3{1, 1, 1}; gs1[g] += V3{1, 1, 1}; }
              gb[g]++; if (pass == 0) { ft[5] += 1; ft[2] += 0; } break; }
            Surf sf; surface(oo, d, h, r, true, sf); if (sf.alpha < 1) { float fr = powf(1 - fabsf(dot(sf.ns, d)), 2.5f); float al2 = clampf(sf.alpha + (1 - sf.alpha) * fr * 0.55f, 0, 1); if (r.next1() >= al2) { oo = oo + d * (h.t + 1e-3f); continue; } }
            obj = true; ft[0] += sf.ns.x * 0.5f; ft[1] += sf.ns.y * 0.5f; ft[2] += sf.ns.z * 0.5f; float lc = l2s(lum(sf.col)); ft[3] += lc; ft[4] += sf.metal > 0.5f ? 0.3f : 0; ft[5] += -0.3f;
            // первый отскок считаем прямо здесь, чтобы фаска и слои печати работали на видимой поверхности
            Bs q; mkBs(sf, -d, q); L = sf.emit; V3 T{1, 1, 1};
            if (!lights.empty()) for (size_t k = 0; k < lights.size(); k++) { float q1, q2; r.next2(q1, q2); const Light& Q = lights[k]; V3 lp = Q.c + Q.u * (2 * q1 - 1) + Q.v * (2 * q2 - 1), w = lp - sf.p; float d2 = dot(w, w), dl = sqrtf(d2); w = w / dl; float cl = -dot(w, Q.n); if (cl <= 0 || dot(w, sf.ng) <= 0) continue; float pb; V3 f = evalBs(q, {dot(w, q.t), dot(w, q.b), dot(w, q.n)}, pb); if (pb <= 0) continue; float pl = d2 / (cl * Q.area), mw = pl * pl / (pl * pl + pb * pb); V3 c = f * Q.e * (mw / pl); if (maxc(c) > 1e-5f) L += c * visible(sf.p + sf.ng * 1e-3f, w, dl - 2e-3f); }
            { float q1, q2; r.next2(q1, q2); float pk = r.next1(); V3 l; if (pk < q.pd) { float ra = sqrtf(q1), ph = 2 * PI * q2; l = {ra * cosf(ph), ra * sinf(ph), sqrtf(max(0.f, 1 - q1))}; } else { V3 hh = sampVndf(q.v, pk < q.pd + q.ps ? q.a : q.ca, q1, q2); l = hh * (2 * dot(q.v, hh)) - q.v; }
              float pdf; V3 f = evalBs(q, l, pdf); V3 wi = q.t * l.x + q.b * l.y + q.n * l.z; if (pdf > 1e-9f && dot(wi, sf.ng) > 0) { wi = norm(wi); V3 o2 = sf.p + sf.ng * 1e-3f; int li; float tl; Hit h2; T = f * (1 / pdf);
                // попадание в софтбокс — с весом против прямой выборки (по одному лучу на каждый источник)
                bool blocked = trace<false>(o2, wi, 1.5e-3f, h2); float tg2 = groundT(o2, wi), te = min(blocked ? h2.t : INF, tg2); if (hitLight(o2, wi, te, li, tl)) { const Light& Q = lights[li]; float pl = tl * tl / (-dot(wi, Q.n) * Q.area), w = pdf * pdf / (pdf * pdf + pl * pl); L += T * Q.e * w; } else { V3 in = te >= INF ? envL(wi) : radiance(o2, wi, r, 1, 1e9f, false); float mx = maxc(in); if (mx > 8) in = in * (8 / mx); L += T * in; } } }
            break; }
          if (obj) { al += 1; L = L * exposure; float mx = maxc(L); if (mx > 12) L = L * (12 / mx); gr[g][0] += L.x; gr[g][1] += L.y; gr[g][2] += L.z; } }
        float n = (float)per * G; for (int g = 0; g < G; g++) { S0 += gs0[g]; S1 += gs1[g]; } float nbk = 0; for (int g = 0; g < G; g++) nbk += gb[g]; V3 dn = nbk > 0 ? S0 / nbk : V3{1, 1, 1};
        for (int g = 0; g < G; g++) { gr[g][3] = gs1[g].x / max(dn.x, 1e-6f); gr[g][4] = gs1[g].y / max(dn.y, 1e-6f); gr[g][5] = gs1[g].z / max(dn.z, 1e-6f); if (gb[g] == 0) gr[g][3] = gr[g][4] = gr[g][5] = 0; for (int c = 0; c < NC; c++) { float v = gr[g][c] / per; sum[c] += v; sq[c] += v * v; } }
        (void)n; for (int c = 0; c < NC; c++) { float m = sum[c] / G; C[i * NC + c] = m; C2[i * NC + c] = max(0.f, sq[c] / G - m * m) / (G - 1); } for (int c = 0; c < NF; c++) F[i * NF + c] = ft[c] / spp; A[i] = al / spp; }
      int k = ++done; if (k % max(1, tw * th / 10) == 0) fprintf(stderr, "."); });
    fprintf(stderr, "\n");
    if (denoiseOn) { vector<float> V(N * NC); par(HH, [&](int y) { for (int x = 0; x < W; x++) for (int c = 0; c < NC; c++) { float s = 0, w = 0; for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) { int xx = x + dx, yy = y + dy; if (xx < 0 || yy < 0 || xx >= W || yy >= HH) continue; float k = (dx ? 1.f : 2.f) * (dy ? 1.f : 2.f); s += k * C2[((size_t)yy * W + xx) * NC + c]; w += k; } V[((size_t)y * W + x) * NC + c] = s / w; } }); denoise(C, V, F, NC, NF); }
  }
  // контур и номера деталей
  const int SS = 3; int LW = W * SS, LH = HH * SS; vector<uint16_t> ids((size_t)LW * LH, 0xFFFF); vector<V3> nn(lineK > 0 ? (size_t)LW * LH : 0); vector<float> dp(lineK > 0 ? (size_t)LW * LH : 0, INF);
  par(LH, [&](int y) { for (int x = 0; x < LW; x++) { V3 o, d; float lr = lensR; (void)lr; camRay((x + 0.5f) / SS, (y + 0.5f) / SS, 0, 0, o, d); float acc = 0; for (int q = 0; q < 24; q++) { Hit h; if (!trace<false>(o, d, 1e-3f, h)) break; float al = triAlpha(h.id); if (al < 0.5f) { o = o + d * (h.t + 1e-3f); acc += h.t; continue; } size_t i = (size_t)y * LW + x; ids[i] = tris[h.id].obj; if (lineK > 0) { V3 n = smoothN(h); if (dot(n, d) > 0) n = -n; nn[i] = n; dp[i] = acc + h.t; } break; } } });
  vector<uint8_t> px(N * 3); vector<float> ln(N, 0.f);
  if (lineK > 0) {
    float cs = cosf(creaseLine * PI / 180), pxmm = ortho ? cam / LH : 0; vector<uint8_t> e((size_t)LW * LH, 0);
    par(LH, [&](int y) { for (int x = 0; x < LW; x++) { size_t i = (size_t)y * LW + x; for (int k = 0; k < 2; k++) { int xx = x + (k == 0), yy = y + (k == 1); if (xx >= LW || yy >= LH) continue; size_t j = (size_t)yy * LW + xx; bool oi = ids[i] != 0xFFFF, oj = ids[j] != 0xFFFF; if (!oi && !oj) continue; if ((oi && !objs[ids[i]].lines) || (oj && !objs[ids[j]].lines)) { if (oi && oj) continue; } bool ed = false; if (ids[i] != ids[j]) ed = true; else { if (dot(nn[i], nn[j]) < cs) ed = true; else { float z = min(dp[i], dp[j]), step = ortho ? pxmm : z * 2 * tanf(cam * PI / 360) / LH; V3 o, d; camRay((x + 0.5f) / SS, (y + 0.5f) / SS, 0, 0, o, d); float c = max(0.08f, fabsf(dot(nn[i], d))); if (fabsf(dp[i] - dp[j]) > step * (6.f / c + 6.f)) ed = true; } } if (ed) { e[dp[i] <= dp[j] ? i : j] = 1; } } } });
    float rad = lineW * SS * 0.5f; int ir = (int)ceilf(rad); par(HH, [&](int y) { for (int x = 0; x < W; x++) { float s = 0; for (int sy = 0; sy < SS; sy++) for (int sx = 0; sx < SS; sx++) { int cx = x * SS + sx, cy = y * SS + sy; bool hit = false; for (int dy = -ir; dy <= ir && !hit; dy++) for (int dx = -ir; dx <= ir; dx++) { if (dx * dx + dy * dy > rad * rad + 0.25f) continue; int xx = cx + dx, yy = cy + dy; if (xx >= 0 && yy >= 0 && xx < LW && yy < LH && e[(size_t)yy * LW + xx]) { hit = true; break; } } s += hit; } ln[(size_t)y * W + x] = s / (SS * SS); } });
  }
  par(HH, [&](int y) { for (int x = 0; x < W; x++) { size_t i = (size_t)y * W + x; V3 c = bgc; if (!pure) { float a = clampf(A[i], 0, 1); V3 o{C[i * NC], C[i * NC + 1], C[i * NC + 2]}; V3 g{min(1.f, C[i * NC + 3]), min(1.f, C[i * NC + 4]), min(1.f, C[i * NC + 5])}; V3 ob = a > 1e-4f ? neutral(o / a) * a : V3{0, 0, 0}; c = ob + g * bgc; } float k = 1 - lineK * ln[i]; if (lineK > 0) c = lerp(V3{0.012f, 0.013f, 0.015f}, c, k); uint32_t h = hash2(x, y); float dt = ((h & 255) / 255.f - 0.5f) * 0.8f; px[i * 3] = (uint8_t)clampf(l2s(c.x) * 255 + 0.5f + dt * (c.x < 0.999f), 0, 255); px[i * 3 + 1] = (uint8_t)clampf(l2s(c.y) * 255 + 0.5f + dt * (c.y < 0.999f), 0, 255); px[i * 3 + 2] = (uint8_t)clampf(l2s(c.z) * 255 + 0.5f + dt * (c.z < 0.999f), 0, 255); } });
  writePng(outp, W, HH, 3, px);
  // точки для выносок: самое «глубокое» видимое место каждой детали
  vector<uint16_t> id1(N); for (int y = 0; y < HH; y++) for (int x = 0; x < W; x++) id1[(size_t)y * W + x] = ids[((size_t)y * SS + 1) * LW + x * SS + 1]; vector<float> dt(N, 0.f);
  auto at = [&](int x, int y) -> int { return x < 0 || y < 0 || x >= W || y >= HH ? -1 : id1[(size_t)y * W + x]; }; for (int y = 0; y < HH; y++) for (int x = 0; x < W; x++) { int q = at(x, y); float v = INF; const int dx[4] = {-1, 0, 1, -1}, dy[4] = {-1, -1, -1, 0}; const float wv[4] = {1.414f, 1, 1.414f, 1}; for (int k = 0; k < 4; k++) { int p = at(x + dx[k], y + dy[k]); v = min(v, (p == q ? dt[(size_t)(y + dy[k]) * W + x + dx[k]] : 0) + wv[k]); } dt[(size_t)y * W + x] = v; }
  for (int y = HH - 1; y >= 0; y--) for (int x = W - 1; x >= 0; x--) { int q = at(x, y); float v = dt[(size_t)y * W + x]; const int dx[4] = {1, 0, -1, 1}, dy[4] = {1, 1, 1, 0}; const float wv[4] = {1.414f, 1, 1.414f, 1}; for (int k = 0; k < 4; k++) { int p = at(x + dx[k], y + dy[k]); v = min(v, (p == q ? dt[(size_t)(y + dy[k]) * W + x + dx[k]] : 0) + wv[k]); } dt[(size_t)y * W + x] = v; }
  struct St { long n = 0; int x = 0, y = 0; float d = 0; int x0 = 1 << 30, y0 = 1 << 30, x1 = -1, y1 = -1; }; vector<St> st(objs.size()); for (int y = 0; y < HH; y++) for (int x = 0; x < W; x++) { size_t i = (size_t)y * W + x; if (id1[i] == 0xFFFF) continue; St& s = st[id1[i]]; s.n++; if (dt[i] > s.d) { s.d = dt[i]; s.x = x; s.y = y; } s.x0 = min(s.x0, x); s.x1 = max(s.x1, x); s.y0 = min(s.y0, y); s.y1 = max(s.y1, y); }
  string jp = outp.substr(0, outp.rfind('.')) + ".json"; FILE* f = fopen(jp.c_str(), "w"); if (f) { fprintf(f, "{\"w\":%d,\"h\":%d,\"ortho\":%s,\"cam\":%g,\"eye\":[%g,%g,%g],\"f\":[%g,%g,%g],\"r\":[%g,%g,%g],\"u\":[%g,%g,%g],\"parts\":[", W, HH, ortho ? "true" : "false", cam, cE.x, cE.y, cE.z, cF.x, cF.y, cF.z, cR.x, cR.y, cR.z, cV.x, cV.y, cV.z); bool first = true; for (size_t i = 0; i < objs.size(); i++) { fprintf(f, "%s\n{\"name\":\"%s\",\"n\":%ld,\"x\":%d,\"y\":%d,\"d\":%.1f,\"box\":[%d,%d,%d,%d]}", first ? "" : ",", objs[i].name.c_str(), st[i].n, st[i].x, st[i].y, st[i].d, st[i].n ? st[i].x0 : 0, st[i].n ? st[i].y0 : 0, st[i].x1, st[i].y1); first = false; } fprintf(f, "\n]}\n"); fclose(f); }
  return 0;
}
