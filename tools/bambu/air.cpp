// air — чи має кожна надрукована лінія опору під собою і чи надруковано все, що є в моделі.
//
//   air <plate.gcode> <список деталей> [-v] [-s [мм]] [-p ключ z x0 y0 x1 y1 файл.ppm]…
//
// Список: рядок на деталь — масштаб <TAB> ключ <TAB> шлях до STL (пише check.py). Читає G-код Bambu Studio (мітки об'єктів, шарів і ліній),
// для кожної деталі й кожного шару малює надруковане растром 0,05 мм і порівнює з попереднім шаром (опора) та з перерізом STL (чи все на місці).
// Зауваження (будь-яке — код виходу 1):
//   у повітрі      лінія від початку до кінця не має опори і далі за 0,47 мм від неї — друкується на нитках;
//   вільний кінець лінія виходить з опори в повітря і там закінчується (> 0,8 мм; для ліній усередині деталі — від 3 мм або далі за 0,9 мм від опори);
//   дуга           крива лінія висить між двома опорами (> 2,5 мм, далі за 1 мм від опори) — її стягне в пряму;
//   місток         пряма лінія між двома опорами, довша за BR мм (коротші друкуються нормально);
//   полиця         лінія вздовж краю лежить поруч з опорою, а не на ній (> 5 мм, вище 0,6 мм від столу);
//   немає          ділянка моделі біля контуру деталі, якої у друці немає: тонка стінка, перемичка (від 1,5 мм² або 3 мм завдовжки; дрібніше —
//                  острівці всередині літер і гострі кутики).
// Підтримки (якщо увімкнені) рахуються опорою. Ключ -s замість перевірки міряє порожнини не далі 2,2 мм (або стільки, скільки вказано) від контуру:
// чи суцільні зуби. Ключ -p малює вибраний шар: зелене — лежить на опорі, помаранчеве — висить, червоне — не надруковано.
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <iostream>
#include <map>
#include <sstream>
#include <string>
#include <vector>
using namespace std;
typedef vector<unsigned char> Bmp;
const double PX = 0.05, BR = 12.0;                       // растр; найдовший прямий місток без зауваження, мм

struct Seg { double x0, y0, x1, y1, w; int f, path; };   // відрізок лінії: ширина, вид (FEATURE), номер неперервної лінії
struct Layer { double z, h; vector<Seg> s; };
struct Obj { vector<Layer> L; double bx0 = 1e9, by0 = 1e9, bx1 = -1e9, by1 = -1e9; };
struct Tri { float v[3][3]; };
struct Part { double scale; string key; vector<Tri> t; double lo[3], hi[3]; };
struct Shot { string k; double z, w[4]; string f; };
struct Hit { int kind; double z, len, far, sev; string txt; };
struct Grid { double x0, y0; int nx, ny; size_t n() const { return (size_t)nx * ny; } };

vector<string> FN;                                       // назви видів ліній
int fid(const string& s) { for (size_t i = 0; i < FN.size(); i++) if (FN[i] == s) return (int)i; FN.push_back(s); return (int)FN.size() - 1; }
bool isSupport(int f) { return FN[f].find("upport") != string::npos; }
bool isSkip(int f) { return isSupport(f) || FN[f] == "Brim" || FN[f] == "Skirt" || FN[f] == "Prime tower" || FN[f] == "Flush" || FN[f] == "Custom" || FN[f] == "Sparse infill"; }
bool isWall(int f) { return FN[f] == "Outer wall" || FN[f] == "Inner wall" || FN[f] == "Overhang wall"; }

void stamp(Bmp& b, const Grid& g, const Seg& s, double r) {          // лінія шириною 2r — на растр
  int i0 = max(0, (int)floor((min(s.x0, s.x1) - r - g.x0) / PX)), i1 = min(g.nx - 1, (int)ceil((max(s.x0, s.x1) + r - g.x0) / PX));
  int j0 = max(0, (int)floor((min(s.y0, s.y1) - r - g.y0) / PX)), j1 = min(g.ny - 1, (int)ceil((max(s.y0, s.y1) + r - g.y0) / PX));
  double dx = s.x1 - s.x0, dy = s.y1 - s.y0, l2 = dx * dx + dy * dy, r2 = r * r;
  for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) {
    double x = g.x0 + (i + .5) * PX, y = g.y0 + (j + .5) * PX, t = l2 > 0 ? ((x - s.x0) * dx + (y - s.y0) * dy) / l2 : 0;
    t = t < 0 ? 0 : t > 1 ? 1 : t; double ex = x - s.x0 - t * dx, ey = y - s.y0 - t * dy;
    if (ex * ex + ey * ey <= r2) b[(size_t)j * g.nx + i] = 1;
  }
}
bool at(const Bmp& b, const Grid& g, double x, double y) {
  int i = (int)floor((x - g.x0) / PX), j = (int)floor((y - g.y0) / PX);
  return i >= 0 && j >= 0 && i < g.nx && j < g.ny && b[(size_t)j * g.nx + i];
}
double nearest(const Bmp& b, const Grid& g, double x, double y, double mx) {   // відстань до найближчої опори, не далі mx
  int ci = (int)floor((x - g.x0) / PX), cj = (int)floor((y - g.y0) / PX), R = (int)(mx / PX); double best = 1e18;
  for (int r = 0; r <= R && best > (double)r * r; r++) for (int k = -r; k <= r; k++) {
    const int c[4][2] = {{k, -r}, {k, r}, {-r, k}, {r, k}};
    for (auto& q : c) { int i = ci + q[0], j = cj + q[1]; if (i >= 0 && j >= 0 && i < g.nx && j < g.ny && b[(size_t)j * g.nx + i]) best = min(best, (double)(q[0] * q[0] + q[1] * q[1])); }
  }
  return best > 1e17 ? mx : sqrt(best) * PX;
}
void section(const Part& p, double z, Bmp& b, const Grid& g, double ox, double oy) {   // переріз STL на висоті z (правило парності)
  const double E = 3.7e-5;                              // рядки растра трохи зсунуті: вершина моделі не має лежати точно на рядку
  vector<vector<double>> X(g.ny);
  for (auto& t : p.t) {
    double q[2][2]; int n = 0;
    for (int e = 0; e < 3; e++) { const float *u = t.v[e], *w = t.v[(e + 1) % 3]; if (lexicographical_compare(w, w + 3, u, u + 3)) swap(u, w); if ((u[2] < z) != (w[2] < z) && n < 2) { double k = (z - u[2]) / (w[2] - u[2]); q[n][0] = (u[0] + k * (w[0] - u[0])) * p.scale + ox; q[n++][1] = (u[1] + k * (w[1] - u[1])) * p.scale + oy; } }
    if (n < 2) continue;
    if (q[0][1] > q[1][1]) { swap(q[0][0], q[1][0]); swap(q[0][1], q[1][1]); }
    int j0 = max(0, (int)ceil((q[0][1] - g.y0 - E) / PX - .5)), j1 = min(g.ny - 1, (int)ceil((q[1][1] - g.y0 - E) / PX - .5) - 1);
    for (int j = j0; j <= j1; j++) { double y = g.y0 + (j + .5) * PX + E; X[j].push_back(q[0][0] + (y - q[0][1]) / (q[1][1] - q[0][1]) * (q[1][0] - q[0][0])); }
  }
  for (int j = 0; j < g.ny; j++) { auto& v = X[j]; sort(v.begin(), v.end());
    for (size_t k = 0; k + 1 < v.size(); k += 2) { int i0 = max(0, (int)ceil((v[k] - g.x0) / PX - .5)), i1 = min(g.nx - 1, (int)ceil((v[k + 1] - g.x0) / PX - .5) - 1); for (int i = i0; i <= i1; i++) b[(size_t)j * g.nx + i] = 1; } }
}

vector<Part> readParts(const char* list) {
  vector<Part> P; ifstream f(list); string ln;
  while (getline(f, ln)) {
    stringstream ss(ln); string a, k, path; if (!getline(ss, a, '\t') || !getline(ss, k, '\t') || !getline(ss, path, '\t')) continue;
    Part q; q.scale = atof(a.c_str()); q.key = k; for (int c = 0; c < 3; c++) q.lo[c] = 1e9, q.hi[c] = -1e9;
    ifstream s(path, ios::binary); if (!s) { fprintf(stderr, "немає файлу %s\n", path.c_str()); exit(2); }
    unsigned n = 0; s.seekg(80); s.read((char*)&n, 4); q.t.resize(n);
    for (auto& t : q.t) { float r[12]; short at_; s.read((char*)r, 48); s.read((char*)&at_, 2); for (int v = 0; v < 3; v++) for (int c = 0; c < 3; c++) { t.v[v][c] = r[3 + v * 3 + c]; q.lo[c] = min(q.lo[c], (double)t.v[v][c]); q.hi[c] = max(q.hi[c], (double)t.v[v][c]); } }
    P.push_back(q);
  }
  return P;
}
map<int, Obj> readGcode(const char* file) {
  map<int, Obj> O; ifstream f(file); if (!f) { fprintf(stderr, "немає файлу %s\n", file); exit(2); }
  string ln; bool labels = false; while (!labels && getline(f, ln)) labels = !ln.compare(0, 24, "; start printing object,");
  f.clear(); f.seekg(0); int none = -1, cur = -1, path = 0, ft = fid(""); double x = 0, y = 0, z = 0, h = .2, w = .42; bool open = false;
  while (getline(f, ln)) {
    if (ln.empty()) continue;
    if (ln[0] == ';') {
      if (!ln.compare(0, 11, "; Z_HEIGHT:")) { z = atof(ln.c_str() + 11); if (!labels) none = cur = 0; }          // стіл з однією деталлю міток не має
      else if (!ln.compare(0, 15, "; LAYER_HEIGHT:")) h = atof(ln.c_str() + 15);
      else if (!ln.compare(0, 13, "; LINE_WIDTH:")) w = atof(ln.c_str() + 13);
      else if (!ln.compare(0, 10, "; FEATURE:")) ft = fid(ln.substr(11));          // вид лінії міняється і посеред лінії (стінка → місток)
      else if (!ln.compare(0, 24, "; start printing object,")) { cur = atoi(ln.substr(ln.rfind(':') + 1).c_str()); open = false; }
      else if (!ln.compare(0, 23, "; stop printing object,")) { cur = none; open = false; }
      continue;
    }
    if (ln[0] != 'G' || ln[1] < '0' || ln[1] > '3' || ln[2] != ' ') continue;
    double nx = x, ny = y, e = 0, I = 0, J = 0; bool xy = false; const char* c = ln.c_str() + 2;
    while (*c && *c != ';') switch (*c) { case 'X': nx = strtod(c + 1, (char**)&c); xy = true; break; case 'Y': ny = strtod(c + 1, (char**)&c); xy = true; break; case 'E': e = strtod(c + 1, (char**)&c); break; case 'I': I = strtod(c + 1, (char**)&c); break; case 'J': J = strtod(c + 1, (char**)&c); break; default: c++; }
    if (!xy) continue;
    if (e <= 0 || cur < 0) { open = false; x = nx; y = ny; continue; }
    if (!open) { path++; open = true; }
    Obj& o = O[cur]; if (o.L.empty() || fabs(o.L.back().z - z) > 1e-6) { Layer l; l.z = z; l.h = h; o.L.push_back(l); }
    auto add = [&](double ax, double ay, double bx, double by) {
      if (hypot(bx - ax, by - ay) < 1e-6) return; o.L.back().s.push_back({ax, ay, bx, by, w, ft, path});
      if (isWall(ft)) { o.bx0 = min(o.bx0, min(ax, bx) - w / 2); o.bx1 = max(o.bx1, max(ax, bx) + w / 2); o.by0 = min(o.by0, min(ay, by) - w / 2); o.by1 = max(o.by1, max(ay, by) + w / 2); }
    };
    if (ln[1] >= '2' && (I || J)) {                                                 // дуга G2/G3 — на відрізки
      double cx = x + I, cy = y + J, R = hypot(I, J), a0 = atan2(y - cy, x - cx), a1 = atan2(ny - cy, nx - cx), d = ln[1] == '2' ? a0 - a1 : a1 - a0;
      while (d <= 1e-9) d += 2 * M_PI; while (d > 2 * M_PI) d -= 2 * M_PI;
      int n = max(max(1, (int)ceil(d * R / .1)), (int)ceil(d / .15)); double px = x, py = y;
      for (int k = 1; k <= n; k++) { double a = a0 + (ln[1] == '2' ? -1 : 1) * d * k / n, qx = k == n ? nx : cx + R * cos(a), qy = k == n ? ny : cy + R * sin(a); add(px, py, qx, qy); px = qx; py = qy; }
    } else add(x, y, nx, ny);
    x = nx; y = ny;
  }
  return O;
}

const char* KIND[6] = {"у повітрі", "вільний кінець", "дуга", "місток", "полиця", "немає"};

// лінії шару l над тим, що надруковано раніше
void checkLines(const Layer& l, const Bmp& prev, const Grid& g, vector<Hit>& hits, double* br, double sx, double ox, double oy) {
  for (size_t a = 0; a < l.s.size();) {
    size_t b = a; while (b < l.s.size() && l.s[b].path == l.s[a].path) b++;
    vector<double> X, Y; vector<char> ok; vector<int> F; bool any = false;
    for (size_t k = a; k < b; k++) { const Seg& s = l.s[k]; double L = hypot(s.x1 - s.x0, s.y1 - s.y0), ux = (s.x1 - s.x0) / L, uy = (s.y1 - s.y0) / L; int n = max(1, (int)ceil(L / .1));
      for (int i = k == a ? 0 : 1; i <= n; i++) { double t = L * i / n, cx = s.x0 + ux * t, cy = s.y0 + uy * t; bool sup = isSkip(s.f); for (int q = -2; q <= 2 && !sup; q++) sup = at(prev, g, cx - uy * s.w * .2 * q, cy + ux * s.w * .2 * q); X.push_back(cx); Y.push_back(cy); F.push_back(s.f); ok.push_back(sup); any |= !sup; } }
    a = b; if (!any) continue;
    size_t n = ok.size(), st = 0; bool closed = n > 3 && hypot(X[0] - X[n - 1], Y[0] - Y[n - 1]) < .35, anch = count(ok.begin(), ok.end(), 1) > 0;
    if (closed && anch) while (!ok[st]) st++;                                        // замкнений контур починаємо з опертої точки
    auto id = [&](size_t i) { return (st + i) % n; };
    for (size_t i = 0; i < n;) {
      if (ok[id(i)]) { i++; continue; }
      size_t j = i; while (j < n && !ok[id(j)]) j++;
      double len = 0, dev = 0, far = 0; for (size_t k = i; k + 1 < j; k++) len += hypot(X[id(k + 1)] - X[id(k)], Y[id(k + 1)] - Y[id(k)]);
      bool left = i > 0 || (closed && anch), right = j < n || (closed && anch); size_t p0 = id(i), p1 = id(j - 1), pm = id((i + j - 1) / 2); i = j;
      if (len <= .8) continue;
      double vx = X[p1] - X[p0], vy = Y[p1] - Y[p0], ch = hypot(vx, vy); size_t cnt = (p1 + n - p0) % n + 1, step = max<size_t>(1, cnt / 80);
      for (size_t k = 0; k < cnt; k++) { size_t q = (p0 + k) % n; dev = max(dev, ch > .05 ? fabs((X[q] - X[p0]) * vy - (Y[q] - Y[p0]) * vx) / ch : hypot(X[q] - X[p0], Y[q] - Y[p0])); if (k % step == 0) far = max(far, nearest(prev, g, X[q], Y[q], 20)); }
      if (!left && nearest(prev, g, X[p0], Y[p0], 1) < .3) left = true;             // кінець лінії впирається в край опори — теж опертий
      if (!right && nearest(prev, g, X[p1], Y[p1], 1) < .3) right = true;
      int kind = -1;
      bool wall = isWall(F[pm]), bridge = left && right && dev <= .35;
      if (FN[F[pm]] == "Gap infill" && len < 2.5 && far < 1) continue;              // коротка доливка щілини у склепінні отвору
      if (!wall && (left || right) && len < 3 && far < .9) continue;                     // початок зигзага у вузькому місці між стінками: другий рядок від опори, його тримають сусідні
      if (far <= .6) { if (wall && !bridge && len > 5 && l.z > .65 && far > .25) kind = 4; }
      else if (!left && !right) kind = 0; else if (!left || !right) kind = 1; else if (dev > .35) { if (len > 2.5 && far > 1) kind = 2; }
      else { if (len > br[0]) br[0] = len, br[1] = l.z; if (len > BR) kind = 3; }
      if (kind < 0) continue;
      char t[400]; snprintf(t, 400, "z %6.2f  %s: %.1f мм, до опори %.2f мм — %s, біля (%.1f, %.1f)", l.z, KIND[kind], len, far, FN[F[pm]].c_str(), (X[pm] - ox) / sx, (Y[pm] - oy) / sx);
      hits.push_back({kind, l.z, len, far, far * 100 + len, t});
    }
  }
}
// ділянки перерізу sec, далі за 0,14 мм від надрукованого (wide) і не далі за 0,3 мм від контуру деталі
void checkMissing(Bmp& sec, const Bmp& wide, const Grid& g, double z, vector<Hit>& hits, double sx, double ox, double oy) {
  static const int D8[8][2] = {{6, 0}, {-6, 0}, {0, 6}, {0, -6}, {4, 4}, {-4, 4}, {4, -4}, {-4, -4}}, D4[4][2] = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}; vector<size_t> st;
  auto in = [&](int i, int j) { return i >= 0 && j >= 0 && i < g.nx && j < g.ny; };
  for (size_t q = 0; q < g.n(); q++) if (sec[q] == 1 && !wide[q]) {
    st.assign(1, q); sec[q] = 2; size_t cnt = 0; bool rim = false; int i0 = 1 << 30, i1 = -1, j0 = 1 << 30, j1 = -1;
    while (!st.empty()) { size_t c = st.back(); st.pop_back(); cnt++; int i = (int)(c % g.nx), j = (int)(c / g.nx); i0 = min(i0, i); i1 = max(i1, i); j0 = min(j0, j); j1 = max(j1, j);
      for (auto& d : D8) if (!rim) rim = !in(i + d[0], j + d[1]) || !sec[(size_t)(j + d[1]) * g.nx + i + d[0]];
      for (auto& d : D4) if (in(i + d[0], j + d[1])) { size_t c2 = (size_t)(j + d[1]) * g.nx + i + d[0]; if (sec[c2] == 1 && !wide[c2]) sec[c2] = 2, st.push_back(c2); } }
    double area = cnt * PX * PX, len = hypot(i1 - i0 + 1, j1 - j0 + 1) * PX; if (!rim || (area < 1.5 && len < 3) || (area < .2 && len < 4)) continue;
    char t[300]; snprintf(t, 300, "z %6.2f  немає: %.2f мм², довжина %.1f мм, біля (%.1f, %.1f)", z, area, len, (g.x0 + (i0 + i1 + 1) * PX / 2 - ox) / sx, (g.y0 + (j0 + j1 + 1) * PX / 2 - oy) / sx);
    hits.push_back({5, z, len, 0, area, t});
  }
}
// порожнини, замкнені надрукованими лініями, не далі за D мм від контуру: площа на шар і найбільша
void voids(const Bmp& sec, const Bmp& now, const Grid& g, double D, double& area, double& big, double& band) {
  int R = (int)(D / PX), W = g.nx, H = g.ny; Bmp a(g.n()), core(g.n());
  for (int j = 0; j < H; j++) { int run = 0; for (int i = 0; i < W; i++) { run = sec[(size_t)j * W + i] ? run + 1 : 0; if (run >= 2 * R + 1) a[(size_t)j * W + i - R] = 1; } }
  for (int i = 0; i < W; i++) { int run = 0; for (int j = 0; j < H; j++) { run = a[(size_t)j * W + i] ? run + 1 : 0; if (run >= 2 * R + 1) core[(size_t)(j - R) * W + i] = 1; } }
  Bmp m(g.n()); for (size_t k = 0; k < g.n(); k++) { m[k] = sec[k] && !now[k] ? 1 : 0; if (sec[k] && !core[k]) band += PX * PX; }
  vector<size_t> st; static const int D4[4][2] = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
  for (size_t q = 0; q < g.n(); q++) if (m[q] == 1) { st.assign(1, q); m[q] = 2; size_t cnt = 0, in = 0; bool open = false;
    while (!st.empty()) { size_t c = st.back(); st.pop_back(); cnt++; if (core[c]) in++; int i = (int)(c % W), j = (int)(c / W);
      for (auto& d : D4) { int x = i + d[0], y = j + d[1]; if (x < 0 || y < 0 || x >= W || y >= H) continue; size_t c2 = (size_t)y * W + x; if (!sec[c2] && !now[c2]) open = true; if (m[c2] == 1) m[c2] = 2, st.push_back(c2); } }
    double A = cnt * PX * PX; if (open || in * 2 > cnt || A < .015) continue; area += A; big = max(big, A); }
}
void picture(const Shot& q, const Bmp& sec, const Bmp& now, const Bmp* prev, const Grid& g, double sx, double ox, double oy) {
  int i0 = (int)((q.w[0] * sx + ox - g.x0) / PX), i1 = (int)((q.w[2] * sx + ox - g.x0) / PX), j0 = (int)((q.w[1] * sx + oy - g.y0) / PX), j1 = (int)((q.w[3] * sx + oy - g.y0) / PX);
  FILE* f = fopen(q.f.c_str(), "wb"); fprintf(f, "P6\n%d %d\n255\n", i1 - i0, j1 - j0);
  for (int j = j1 - 1; j >= j0; j--) for (int i = i0; i < i1; i++) { unsigned char c[3] = {255, 255, 255};
    if (i >= 0 && j >= 0 && i < g.nx && j < g.ny) { size_t t = (size_t)j * g.nx + i; bool s = sec[t] != 0, n = now[t], v = prev ? (*prev)[t] != 0 : true; auto set = [&](int r, int gg, int b) { c[0] = r; c[1] = gg; c[2] = b; };
      if (s && n) v ? set(90, 150, 90) : set(240, 120, 0); else if (n) v ? set(170, 210, 170) : set(255, 190, 120); else if (s) set(220, 20, 60); else if (v && prev) set(225, 225, 225); }
    fwrite(c, 1, 3, f); }
  fclose(f);
}

int main(int argc, char** argv) {
  if (argc < 3) { fprintf(stderr, "air <plate.gcode> <список> [-v] [-s [мм]] [-p ключ z x0 y0 x1 y1 файл.ppm]…\n"); return 2; }
  bool verbose = false, solid = false; double near = 2.2; vector<Shot> shots;
  for (int i = 3; i < argc; i++) { if (!strcmp(argv[i], "-v")) verbose = true; if (!strcmp(argv[i], "-s")) { solid = true; if (i + 1 < argc && atof(argv[i + 1]) > 0) near = atof(argv[++i]); } if (!strcmp(argv[i], "-p") && i + 7 < argc) { Shot q; q.k = argv[i + 1]; q.z = atof(argv[i + 2]); for (int k = 0; k < 4; k++) q.w[k] = atof(argv[i + 3 + k]); q.f = argv[i + 7]; shots.push_back(q); i += 7; } }
  vector<Part> P = readParts(argv[2]); map<int, Obj> O = readGcode(argv[1]); vector<char> used(P.size(), 0); int total = 0; size_t seen = 0;
  for (auto& kv : O) {
    Obj& o = kv.second; double W = o.bx1 - o.bx0, H = o.by1 - o.by0, be = 1e9; int best = -1;                 // яка це деталь: за габаритом
    for (size_t i = 0; i < P.size(); i++) { double e = fabs((P[i].hi[0] - P[i].lo[0]) * P[i].scale - W) + fabs((P[i].hi[1] - P[i].lo[1]) * P[i].scale - H) + (used[i] ? .01 : 0); if (e < be) be = e, best = (int)i; }
    if (best < 0 || be > 2.5) { printf("!! об'єкт %d, %.2f × %.2f мм — не впізнано (різниця %.2f)\n", kv.first, W, H, be); total++; continue; }
    seen++; bool rep = used[best]; used[best] = 1; Part& p = P[best]; if (rep) continue;                          // друга така сама деталь — той самий друк
    if (!shots.empty() && none_of(shots.begin(), shots.end(), [&](Shot& q) { return q.k == p.key; })) continue;
    double sx = p.scale, ox = (o.bx0 + o.bx1) / 2 - (p.lo[0] + p.hi[0]) / 2 * sx, oy = (o.by0 + o.by1) / 2 - (p.lo[1] + p.hi[1]) / 2 * sx;
    Grid g; g.x0 = o.bx0 - 1.5; g.y0 = o.by0 - 1.5; g.nx = (int)ceil((W + 3) / PX); g.ny = (int)ceil((H + 3) / PX);
    Bmp prev(g.n()), now(g.n()), wide(g.n()), sec(g.n()); vector<Hit> hits; double br[2] = {0, 0}; vector<pair<double, Bmp>> supp; bool first = true; int nl = 0; double va = 0, vb = 0, vz = 0, vs = 0;
    for (auto& l : o.L) {
      if (!shots.empty() && none_of(shots.begin(), shots.end(), [&](Shot& q) { return q.k == p.key && l.z > q.z - .5 && l.z < q.z + 1e-3; })) continue;
      bool hasS = false, hasM = false; for (auto& s : l.s) (isSupport(s.f) ? hasS : hasM) = true;
      if (hasS) { Bmp b(g.n()); for (auto& s : l.s) if (isSupport(s.f)) stamp(b, g, s, s.w / 2 + .01); supp.emplace_back(l.z, std::move(b)); if (supp.size() > 4) supp.erase(supp.begin()); }
      if (!hasM) continue;
      for (auto& q : supp) if (q.first < l.z - l.h + .02 && q.first > l.z - l.h - .36) for (size_t k = 0; k < g.n(); k++) prev[k] |= q.second[k];
      fill(now.begin(), now.end(), 0); fill(wide.begin(), wide.end(), 0); fill(sec.begin(), sec.end(), 0); nl++;
      for (auto& s : l.s) if (!isSupport(s.f) && FN[s.f] != "Brim") { stamp(now, g, s, s.w / 2 + .01); stamp(wide, g, s, s.w / 2 + .14); }
      section(p, p.lo[2] + l.z - l.h / 2, sec, g, ox, oy);
      if (solid) { double ar = 0, bg = 0; voids(sec, now, g, near, ar, bg, vs); va += ar; if (bg > vb) vb = bg, vz = l.z; }
      if (shots.empty()) { if (!first) checkLines(l, prev, g, hits, br, sx, ox, oy); checkMissing(sec, wide, g, l.z, hits, sx, ox, oy); }
      for (auto& q : shots) if (q.k == p.key && fabs(l.z - q.z) < 1e-3) picture(q, sec, now, first ? nullptr : &prev, g, sx, ox, oy);
      swap(prev, now); first = false;
    }
    if (!shots.empty()) continue;
    if (solid) { printf("%s\tпорожнини біля контуру: %.2f %% площі, найбільша %.3f мм² на z %.2f\n", p.key.c_str(), 100 * va / vs, vb, vz); continue; }
    int c[6] = {0}; for (auto& q : hits) c[q.kind]++;
    printf("%s\t%d\t%.1f\t%.2f", p.key.c_str(), nl, br[0], br[1]); for (int k = 0; k < 6; k++) printf("\t%d", c[k]); printf("\n"); total += (int)hits.size();
    stable_sort(hits.begin(), hits.end(), [](const Hit& a, const Hit& b) { return a.sev > b.sev; }); int k[6] = {0};
    for (auto& q : hits) if (k[q.kind]++ < (verbose ? 60 : 3)) printf("    %s\n", q.txt.c_str());
  }
  if (shots.empty() && seen < P.size()) { printf("!! у G-коді %zu деталей, у списку %zu\n", seen, P.size()); total++; }
  return total ? 1 : 0;
}
