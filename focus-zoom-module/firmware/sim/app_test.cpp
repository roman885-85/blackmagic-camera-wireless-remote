// Випробування програми блока на стенді: справжній FZ1.hex на імітаторі, модулі, код моста. Запуск: build/app_test сценарій [зерно] [v]
#include "bridge.hpp"
#include <map>
#include <cmath>
static std::map<std::string, int> SYM; static int V = false; static int bad = 0;
#define CHECK(c, ...) do { if (!(c)) { bad++; printf("  ✗ %d: ", __LINE__); printf(__VA_ARGS__); puts(""); } else if (V) { printf("  ✓ "); printf(__VA_ARGS__); puts(""); } } while (0)
static int sym(const char* n) { auto i = SYM.find(n); if (i == SYM.end()) { printf("немає символа %s\n", n); exit(2); } return i->second; }
static void loadSym() { FILE* f = fopen("build/app.sym", "r"); char a[32], t[8], n[200]; while (f && fscanf(f, "%31s %7s %199s", a, t, n) == 3) SYM[n] = (int)(strtol(a, 0, 16) & 0xFFFF); if (f) fclose(f); }
static int32_t ram(int a, int n, bool sg = true) { uint32_t v = 0; for (int i = 0; i < n; i++) v |= (uint32_t)W->mcu.d[a + i] << (8 * i); if (sg && n < 4 && (v >> (8 * n - 1) & 1)) v |= ~0u << (8 * n); return (int32_t)v; }
static int32_t cnt(int ax) { return ram(sym("g_dda") + 9 * ax + 5, 4); }       // місце за лічильником програми
static u8 crc8(const u8* d, int n) { u8 c = 0xFF; while (n--) { c ^= *d++; for (int i = 0; i < 8; i++) c = c & 0x80 ? (u8)(c << 1 ^ 0x31) : (u8)(c << 1); } return c; }
struct Ax { int32_t lo = 0, hi = 40000; int vmax = 500, cal = 1, inv = 0, cs = 3, csh = 1, sm = 0; };
struct Set { int knob = 1, accel = 1500, ch = 82, rate = 0, flip = 0, encInv = 0, clean = 1, lock = 0, lang = 0, mode = 0, r3 = -1; int32_t pos[2] = {20000, 20000}; Ax ax[2]; };
static void le(u8* p, uint32_t v, int n) { while (n--) { *p++ = (u8)v; v >>= 8; } }
static std::string imgVer() { char b[21] = ""; if (FILE* f = fopen("build/FZ1.fz1", "rb")) { (void)!fread(b, 1, 21, f); fclose(f); } return std::string(b + 12, strnlen(b + 12, 9)); }   // версія з заголовка образу
static void put(const Set& s, int slot = 0, int seq = 1) {
  u8 c[64] = {0}; le(c, 0xF21A, 2); c[2] = 1; c[3] = (u8)s.knob;
  for (int i = 0; i < 2; i++) { u8* a = c + 4 + 16 * i; le(a, s.ax[i].lo, 4); le(a + 4, s.ax[i].hi, 4); le(a + 8, s.ax[i].vmax, 2); a[10] = (u8)s.ax[i].cal; a[11] = (u8)s.ax[i].inv; a[12] = (u8)s.ax[i].cs; a[13] = (u8)s.ax[i].csh; a[14] = (u8)s.ax[i].sm; }
  le(c + 36, s.accel, 2); c[38] = (u8)s.ch; c[39] = (u8)s.rate; c[40] = 3; c[41] = 7; c[42] = (u8)s.flip; c[43] = (u8)s.encInv; memcpy(c + 44, "\x42\x5A\x4F\x4F\x4D", 5);
  c[49] = (u8)s.clean; c[50] = (u8)s.lock; c[51] = (u8)seq; le(c + 52, s.pos[0], 4); le(c + 56, s.pos[1], 4); c[60] = (u8)s.lang; c[61] = (u8)s.mode; c[62] = s.r3 < 0 ? W->mcu.fl[0xC04] : (u8)s.r3;
  c[63] = crc8(c, 63); memcpy(W->mcu.fl + 0x7800 + 64 * slot, c, 64);
}
static const u8* saved() { const u8 *a = W->mcu.fl + 0x7800, *b = a + 64; const bool va = a[0] == 0x1A && crc8(a, 63) == a[63], vb = b[0] == 0x1A && crc8(b, 63) == b[63]; return va && vb ? ((i8)(b[51] - a[51]) > 0 ? b : a) : va ? a : vb ? b : nullptr; }
static int s_again = 0;
static std::string cmd(const std::string& s, double wait = 30) {   // рядок, що потрапив на запис у пам'ять, блок просить повторити
  for (int k = 0;; k++) {
    const size_t at = W->con.size(); W->mcu.uartSend(s + "\n", W->mcu.t); W->ms(wait + s.size() * 0.1);
    for (int i = 0; i < 30 && W->con.find('\n', at) == std::string::npos; i++) W->ms(2);
    const std::string r = W->con.substr(at); if (k > 3 || (!r.empty() && r.find("again") == std::string::npos)) return r;
    s_again++;
  }
}
static bool has(const std::string& s, const char* p) { return s.find(p) != std::string::npos; }
static void start(const Set& s, double ms = 700) { put(s); W->on(); W->ms(ms); W->steps[0] = s.pos[0]; W->steps[1] = s.pos[1]; }
enum { A_SIZE = 141, A_LOCAL = 124, A_MODE = 135, A_MOVING = 139, A_P = 0, A_READY = 137, A_REF = 24, A_TS = 128, A_V = 4, A_WANT = 8 };
static int32_t axv(int ax, int off, int n) { return ram(sym("_ZL4s_ax") + A_SIZE * ax + off, n); }
static bool still(int ax) { return !axv(ax, A_MODE, 1) && !axv(ax, A_MOVING, 1); }
static u64 s_irq = 0;
static double waitStop(int ax, double lim = 60000) { const u64 t0 = W->T; while (!still(ax) && W->T - t0 < lim * MS) { W->mcu.irqMaxOff = 0; W->ms(2); if (!still(0) || !still(1)) s_irq = std::max(s_irq, W->mcu.irqMaxOff); } return (W->T - t0) / (double)MS; }
static void same(const char* w, int inv = 0, long from = 20000) { for (int i = 0; i < 2; i++) { const long n = inv >> i & 1 ? 2 * from - cnt(i) : cnt(i); CHECK(W->steps[i] == n, "%s: вісь %d — крокiв %ld, за лiчильником %ld", w, i, W->steps[i], n); } }
static void calm() { W->mcu.irqMaxOff = 0; W->minStep[0] = W->minStep[1] = W->minDirSetup = ~0ull; }
// ручка: вперед — B, AB, A за опущеними контактами (3 → 1 → 0 → 2 → 3)
static std::vector<std::pair<u64, u8>> s_enc; static size_t s_encAt = 0; static u8 s_encNow = 3;
static u8 encNow() { while (s_encAt < s_enc.size() && s_enc[s_encAt].first <= W->mcu.t) s_encNow = s_enc[s_encAt++].second; return (u8)(s_encNow << 2); }
static void knob(int det, double msEach) { static const u8 F[4] = {1, 0, 2, 3}, R[4] = {2, 0, 1, 3}; u64 t = W->T; for (int i = 0; i < abs(det); i++) for (int k = 0; k < 4; k++) { t += (u64)(msEach * MS / 4); s_enc.push_back({t, det > 0 ? F[k] : R[k]}); } W->go(t - W->T + MS); }
static void key(char k, double hold = 60) { if (k == 'o') W->ok = true; else W->btn &= (u8)~(k == 'e' ? 1 : 8); W->ms(hold); W->ok = false; W->btn = 0xFF; W->ms(60); }

static void t_goto(int seed) {
  Set s; s.ax[1].lo = -3001; s.ax[1].hi = 57012; s.ax[1].sm = 8; s.ax[1].vmax = 1500; s.accel = 5000; start(s, 800); calm();
  const int P[] = {10000, 2500, 0, 3333, 3334, 9999, 10000, 10000, 1, 5000};
  const int ax = seed & 1; for (int k = 0; k < 10; k++) { if (seed / 2 % 3 != k / 4) continue; const int p = P[k];
    const long o = W->steps[!ax]; const double span = s.ax[ax].hi - s.ax[ax].lo; const long goal = s.ax[ax].lo + (long)floor(span * p / 10000 + 0.5), from = W->steps[ax];
    W->stepLog[ax].clear(); W->logSteps = true;
    const std::string r = cmd((ax ? "gf " : "gz ") + std::to_string(p)); CHECK(has(r, "ok"), "відповідь %s", r.c_str());
    const double t = waitStop(ax); W->logSteps = false; long x = from, over = 0; for (auto& e : W->stepLog[ax]) { x += e.second; const long d = goal >= from ? x - goal : goal - x; if (d > over) over = d; }
    CHECK(W->steps[ax] == goal, "вісь %d у %d: %ld, треба %ld (%.0f мс)", ax, p, W->steps[ax], goal, t);
    CHECK(over == 0, "вісь %d у %d: перелiт %ld", ax, p, over); CHECK(W->steps[!ax] == o, "друга вісь стоїть");
  }
  same("goto"); CHECK(W->minStep[1] > 60 * US, "найменший промiжок крокiв %.1f мкс", W->minStep[1] / (double)US);
  CHECK(W->minDirSetup > 1 * US, "DIR перед STEP %.1f мкс", W->minDirSetup / (double)US); CHECK(s_irq < 60 * US, "пiд час руху переривання вимкненi до %.1f мкс", s_irq / (double)US);
}
// Профіль: місце виходу (Q8) щомілісекунди. Перевірити час розгону, найбільше прискорення, стрибки прискорення і що кроки йдуть слідом.
static void ramp(int sm, int vmax, int accel) {
  Set s; s.ax[0].sm = sm + 1; s.ax[0].vmax = vmax; s.accel = accel; s.ax[0].lo = -400000; s.ax[0].hi = 400000; s.pos[0] = 0; start(s, 800); calm(); W->stepLog[0].clear(); W->logSteps = true;
  static const int TS[11] = {2, 6, 8, 10, 12, 16, 20, 27, 34, 47, 62};
  const double win = TS[sm] * 0.033, ta = std::max(win, (double)vmax / accel), full = win + ta, vm = vmax * 8.0;   // мкк/с
  W->mcu.uartSend("z 100\n", W->mcu.t); while (!axv(0, A_MODE, 1)) W->go(100 * US);
  W->go(500 * US); const u64 t0 = W->T; std::vector<double> x; double worst = 0; int skipped = 0; u16 m0 = (u16)ram(sym("g_ms"), 2);
  const int run = (int)((full + 0.6) * 1000), tail = (int)((full + 0.4) * 1000);
  for (int i = 0; i < run + tail; i++) {
    if (i == run) W->mcu.uartSend("z 0\n", W->mcu.t);
    x.push_back(axv(0, A_REF, 4) / 256.0); const double v = x.size() > 1 ? (x.back() - x[x.size() - 2]) * 1000 : 0; worst = std::max(worst, fabs(W->steps[0] - x.back()) - fabs(v) * 0.0165); W->ms(1); const u16 m = (u16)ram(sym("g_ms"), 2); if ((u16)(m - m0) != 1 && !still(0)) { skipped++; if (V) printf("  · мс %d: +%d\n", i, (u16)(m - m0)); } m0 = m; }
  const double got = 2 * ((run - 1) / 1000.0 - x[run - 1] / vm);                     // відставання S-кривої = пів розгону
  const double alim0 = vm / ta * 1.08 + 200; std::vector<double> a; double amax = 0, jump = 0; for (size_t i = 41; i + 1 < x.size(); i += 20) a.push_back((x[i] - 2 * x[i - 20] + x[i - 40]) / 0.0004);
  for (size_t i = 0; i < a.size(); i++) { if (V && fabs(a[i]) > alim0) printf("  · прискорення %.0f на %zu мс: %.2f %.2f %.2f\n", a[i], 41 + 20 * i, x[1 + 20 * i], x[21 + 20 * i], x[41 + 20 * i]); amax = std::max(amax, fabs(a[i])); if (i) jump = std::max(jump, fabs(a[i] - a[i - 1])); }
  const double alim = vm / ta * 1.08 + 200, jl = vm / ta * std::min(1.0, 0.02 / win) * 1.35 + 300;
  CHECK(fabs(got - full) < 0.03 + full * 0.02, "плавність %d, %d кр/с, %d: розгін %.2f с (треба %.2f)", sm, vmax, accel, got, full);
  CHECK(amax < alim, "  прискорення до %.0f мкк/с² (межа %.0f)", amax, alim); CHECK(sm == 0 || jump < jl, "  зміна прискорення за 20 мс до %.0f (межа %.0f)", jump, jl);
  CHECK(worst < 2.5 + accel * 8 * 0.00028, "  кроки відстають від кривої щонайбільше на %.2f мкк понад 16 мс", worst); CHECK(!skipped, "  пропущено мс: %d", skipped);
  waitStop(0); same("ramp"); (void)t0;
}
static void t_ramp(int seed) { ramp((seed - 1) % 11, seed > 22 ? 1500 : seed > 11 ? 200 : 500, seed > 22 ? 5000 : seed > 11 ? 5000 : 1500); }
static void t_fine(int seed) {
  Set s; s.ax[0].lo = -400000; s.ax[0].hi = 400000; s.pos[0] = 0; start(s, 800);
  const double P[] = {0.01, 0.03, 0.1, 0.33, 1, 3.7, 10, 33.33, 77.77, 100};
  for (int k = (seed - 1) * 2; k < seed * 2; k++) for (int sg = 1; sg >= -1; sg -= 2) { const double p = P[k];
    char b[24]; snprintf(b, sizeof b, "z %.2f", sg * p); cmd(b); W->ms(900); W->stepLog[0].clear(); W->logSteps = true;
    const double T = p < 0.05 ? 12 : p < 0.5 ? 6 : 2, x0 = axv(0, A_REF, 4) / 256.0; W->ms(T * 1000); const double v = (axv(0, A_REF, 4) / 256.0 - x0) / T, need = sg * p / 100 * 4000; W->logSteps = false;
    CHECK(fabs(v - need) < fabs(need) * 0.012 + 0.004, "%.2f %%: %.3f мкк/с, треба %.3f", sg * p, v, need);
    if (V && p < 0.02) { for (size_t i = 0; i < W->stepLog[0].size() && i < 12; i++) printf("    крок %zu: %.3f мс %+d\n", i, W->stepLog[0][i].first / (double)MS, W->stepLog[0][i].second); }
    auto& l = W->stepLog[0]; double mn = 1e9, mx = 0; for (size_t i = 2; i < l.size(); i++) { const double d = (l[i].first - l[i - 1].first) / (double)US; mn = std::min(mn, d); mx = std::max(mx, d); if (l[i].second != sg) { CHECK(false, "крок назад"); break; } }
    if (l.size() > 20) CHECK(mx - mn < 60 + mn * 0.05, "  %.2f %%: промiжки крокiв %.0f…%.0f мкс", sg * p, mn, mx);
  }
  cmd("z 0"); waitStop(0); same("fine");
}
static void t_limits(int seed) {
  if (seed <= 3) { const int sm = (seed - 1) * 5;
    Set s; s.ax[0].sm = sm + 1; s.pos[0] = 20000; start(s, 800); W->logSteps = true;
    for (int k = 0; k < 3; k++) { const int d = k & 1 ? -1 : 1; cmd(d > 0 ? "z 100" : "z -100"); W->ms((k ? 11200 : 6200) + sm * 400); const long e = d > 0 ? 40000 : 0; CHECK(W->steps[0] == e, "плавність %d: межа %ld, вісь %ld", sm, e, W->steps[0]); if (k < 1) cmd("z 0"); }
    long x = 20000, lo = x, hi = x; for (auto& e : W->stepLog[0]) { x += e.second; lo = std::min(lo, x); hi = std::max(hi, x); } CHECK(lo == 0 && hi == 40000, "за межі не виходила: %ld…%ld", lo, hi); same("limits"); return;
  }
  Set s; s.pos[0] = 41500; start(s, 800); cmd("z 50"); W->ms(1500); CHECK(W->steps[0] == 41500, "за межею далі не йде: %ld", W->steps[0]); cmd("z -50"); W->ms(3000); CHECK(W->steps[0] < 40000, "а назад — так: %ld", W->steps[0]); cmd("z 0"); waitStop(0);
  cmd("gz 10000"); waitStop(0); CHECK(W->steps[0] == 40000, "і в точку: %ld", W->steps[0]);
}
static void t_knob() {
  W->encoder = encNow; Set s; s.ax[1].inv = 1; start(s, 2200); long f = W->steps[1]; const long z = W->steps[0];   // після заставки
  knob(5, 100); waitStop(1); CHECK(W->steps[1] == f - 800, "5 клацань → %ld мкк (вісь обернена)", W->steps[1] - f); CHECK(cnt(1) == f + 800, "за лічильником +800");
  knob(-3, 100); waitStop(1); CHECK(cnt(1) == f + 320, "3 назад → %ld", cnt(1) - f);
  cmd("r2 B3 01 01 64 64 03 B0"); W->ms(200); CHECK(cnt(1) == f + 320, "міст не перебиває ручку"); CHECK(W->steps[0] != z, "а другу вісь веде"); W->ms(600); waitStop(0);
  W->ms(1000); key('e'); const long z1 = W->steps[0]; knob(1, 100); waitStop(0); CHECK(W->steps[0] == z1 + 160, "натиснули ручку — крутить зум: %ld", W->steps[0] - z1);
  key('e', 900); knob(1, 100); W->ms(1200); CHECK(W->steps[0] == z1 + 800, "довго — крок ручки великий: %ld", W->steps[0] - z1); W->ms(1500);
  const u8* c = saved(); CHECK(c && c[3] == 2, "крок ручки записано"); const long z2 = W->steps[0]; knob(20, 14); const long g = W->steps[0]; waitStop(0); CHECK(W->steps[0] - z2 > 2500 && W->steps[0] - z2 < 4600 && W->steps[0] <= 40000, "швидко крутять — вісь їде з найбільшою швидкістю і стає < 1 с після ручки (%ld мкк, під час обертання %ld)", W->steps[0] - z2, g - z2);
  // переходи з брязкотом і недокручене клацання
  const long q = cnt(0); u64 t = W->T; for (int i = 0; i < 9; i++) { t += 700 * US; s_enc.push_back({t, (u8)(i & 1 ? 3 : 1)}); } s_enc.push_back({t + MS, 3}); W->ms(400); waitStop(0); CHECK(labs(cnt(0) - q) <= 640, "брязкіт без клацання: %ld", cnt(0) - q); same("knob", 2);
}
static void t_safe() {
  Set s; start(s, 800);
  cmd("r2 B3 01 01 64 00 01 D6"); long a = W->steps[0]; W->ms(250); CHECK(W->steps[0] > a, "міст повів зум"); W->ms(1200); CHECK(still(0), "міст замовк — вісь стала (%ld мкк)", W->steps[0] - a); CHECK(W->steps[0] - a < 4000, "і недалеко");
  a = W->steps[0]; cmd("r1 B2 01 64 05 D2"); W->ms(200); CHECK(W->steps[0] > a, "v1 (модуль зуму) теж веде"); cmd("r1 B2 00 00 06 B4"); { const double q = waitStop(0, 3000); CHECK(q < 900, "v1 стоп: %.0f мс", q); }
  cmd("f 100"); W->ms(900); a = W->steps[1]; cmd("x"); const double t = waitStop(1); CHECK(t < 480, "«стоп» — %.0f мс, шлях %ld", t, W->steps[1] - a);
  cmd("z 60"); cmd("f -60"); W->ms(1000); W->vin = 0; W->ms(12); const long z = W->steps[0], f = W->steps[1]; W->ms(100); CHECK(W->steps[0] == z && W->steps[1] == f, "живлення зникло — мотори стоять");
  CHECK(W->mcu.d[0x25] & 1, "драйвери вимкнено"); const u8* c = saved(); int32_t p[2]; memcpy(p, c + 52, 8); CHECK(c[49] == 1 && p[0] == cnt(0) && p[1] == cnt(1), "місця записано: %d %d (%d %d)", p[0], p[1], cnt(0), cnt(1)); same("safe");
  W->off(); W->ms(300); W->vin = 12; W->con.clear(); W->on(); W->ms(600); CHECK(cnt(0) == p[0] && cnt(1) == p[1], "після ввімкнення — ті самі"); CHECK(has(cmd("?"), "trust=1"), "і їм можна вірити");
  cmd("z 30"); W->ms(200); c = saved(); CHECK(c[49] == 0, "поїхали — запис позначено застарілим"); W->off(); W->ms(300); W->con.clear(); W->on(); W->ms(600); CHECK(has(cmd("?"), "trust=0"), "вимкнули все разом посеред руху — «перевірте позицію»");
}
static void t_fuzz(int seed) {
  Set s; s.ax[0] = {-5000, 9000, 300 + rand() % 24 * 50, 1, rand() & 1, 3, 1, 1 + rand() % 11}; s.ax[1] = {0, 26000, 300 + rand() % 24 * 50, 1, rand() & 1, 3, 1, 1 + rand() % 11}; s.accel = 200 + rand() % 48 * 100; s.pos[0] = 1000; s.pos[1] = 5000; start(s, 800); calm(); W->logSteps = true; int goal[2] = {-1, -1};
  long base[2] = {W->steps[0], W->steps[1]};
  for (int i = 0; i < (seed >= 100 ? 45 : 50); i++) {
    const int ax = rand() & 1; char b[64]; const int k = rand() % 12; goal[ax] = -1;
    if (k < 5) snprintf(b, sizeof b, "%c %d.%02d", ax ? 'f' : 'z', rand() % 201 - 100, rand() % 100);
    else if (k < 8) { goal[ax] = rand() % 10001; snprintf(b, sizeof b, "g%c %d", ax ? 'f' : 'z', goal[ax]); }
    else if (k == 8) { snprintf(b, sizeof b, "x"); goal[0] = goal[1] = -1; }
    else if (k == 9) snprintf(b, sizeof b, "set %d %d", ax ? 5 : 6, rand() % 11);
    else if (k == 10) { u8 d[10] = {0xB3, (u8)i, 6, (u8)ax}; const int p = rand() % 10001, v = seed >= 100 ? 1 + rand() % 400 : 300 + rand() % 9701; d[4] = (u8)p; d[5] = (u8)(p >> 8); d[6] = (u8)v; d[7] = (u8)(v >> 8); d[8] = (u8)(rand() % 12); u8 x = 0; for (int j = 0; j < 9; j++) x ^= d[j]; d[9] = x; int n = snprintf(b, sizeof b, "r2 "); for (u8 y : d) n += snprintf(b + n, sizeof b - n, "%02X", y); goal[ax] = p; }
    else snprintf(b, sizeof b, "%c 0", ax ? 'f' : 'z');
    cmd(b, 5); W->ms(rand() % 5 == 0 ? rand() % 1500 : rand() % 200);
    if (V) for (int q = 0; q < 2; q++) { static int bad = 0; const int c = cnt(q); if ((c < s.ax[q].lo || c > s.ax[q].hi) && bad++ < 3) printf("  !! крок %d «%s»: вісь %d у %d; p %.1f v %.1f\n", i, b, q, c, axv(q, A_P, 4) / 256.0, axv(q, A_V, 4) / 65.536); }
    if (V > 1) printf("  крок %d «%s» → %d %d, p %.1f %.1f v %.0f %.0f ts %lld %lld\n", i, b, cnt(0), cnt(1), axv(0, A_P, 4) / 256.0, axv(1, A_P, 4) / 256.0, axv(0, A_V, 4) / 65.536, axv(1, A_V, 4) / 65.536, (long long)axv(0, A_TS, 1), (long long)axv(1, A_TS, 1));
    if (seed < 100 && rand() % 8 == 0) { for (int q = 0; q < 2; q++) if (goal[q] >= 0) { waitStop(q, 60000); const double sp = s.ax[q].hi - s.ax[q].lo; const long g = s.ax[q].lo + (long)floor(sp * goal[q] / 10000 + 0.5); CHECK(cnt(q) == g, "крок %d: вісь %d у %d: %d, треба %ld", i, q, goal[q], cnt(q), g); } }
  }
  cmd("x"); waitStop(0); waitStop(1);
  for (int ax = 0; ax < 2; ax++) { const int sg = s.ax[ax].inv ? -1 : 1; CHECK((W->steps[ax] - base[ax]) * sg == cnt(ax) - s.pos[ax], "вісь %d: кроки %ld, лічильник %d", ax, (W->steps[ax] - base[ax]) * sg, cnt(ax) - s.pos[ax]);
    long x = s.pos[ax], lo = x, hi = x; for (auto& e : W->stepLog[ax]) { x += e.second * sg; lo = std::min(lo, x); hi = std::max(hi, x); } CHECK(lo >= s.ax[ax].lo && hi <= s.ax[ax].hi, "вісь %d у межах: %ld…%ld (%d…%d)", ax, lo, hi, s.ax[ax].lo, s.ax[ax].hi);
    const double need = 1e6 / (s.ax[ax].vmax * 8 * 1.13) - 26; CHECK(W->minStep[ax] / (double)US > need, "вісь %d: найменший промiжок %.1f мкс (межа %.1f)", ax, W->minStep[ax] / (double)US, need); }
  CHECK(W->minDirSetup > US, "DIR перед STEP %.2f мкс", W->minDirSetup / (double)US); CHECK(W->mcu.resets[2] == 0, "без перезапусків");
}

// Обидві осі від справжнього моста, з втратами в ефірі: швидкість — рівна, зміни — плавні, осі одна одній не заважають.
struct Tr { std::vector<double> x[2]; int last = -1; } static s_tr;
static void trace() {                                          // відлік — у такт із блоком: щойно він дорахував свою мілісекунду
  static int seen = -1; static u64 at = 0; static const int gm = sym("g_ms"); const u16 m = (u16)ram(gm, 2);
  if (m != seen) { seen = m; at = W->T; return; }
  const int n = s_tr.last < 0 ? 1 : (u16)(m - s_tr.last); if (!n || W->T - at < 500 * US) return; s_tr.last = m;
  for (int i = 0; i < 2; i++) { const double y = still(i) ? cnt(i) : axv(i, A_REF, 4) / 256.0, o = s_tr.x[i].empty() ? y : s_tr.x[i].back(); for (int k = 1; k <= n; k++) s_tr.x[i].push_back(o + (y - o) * k / n); }
}
static double vel(int ax, size_t i, int n = 20) { auto& x = s_tr.x[ax]; return i < (size_t)n || i >= x.size() ? 0 : (x[i] - x[i - n]) * 1000.0 / n; }
static size_t mark() { return s_tr.x[0].size(); }
static void steady(const char* w, int ax, size_t from, size_t to, double need) { double lo = 1e9, hi = -1e9; for (size_t i = from; i < to; i++) { const double v = vel(ax, i); lo = std::min(lo, v); hi = std::max(hi, v); } const double tol = 12.5 / 4 + fabs(need) * 0.008; CHECK(lo > need - tol && hi < need + tol, "%s: вісь %d — %.1f…%.1f мкк/с, треба %.1f", w, ax, lo, hi, need); }
static void t_both(int seed) {
  Set s; const double LOSS[] = {0, 0.1, 0.3, 0.5}; const double loss = LOSS[seed % 4]; const int sm[2] = {rand() % 11, rand() % 11}, vm[2] = {300 + rand() % 13 * 100, 300 + rand() % 13 * 100};
  for (int i = 0; i < 2; i++) { s.ax[i].lo = -900000; s.ax[i].hi = 900000; s.ax[i].sm = sm[i] + 1; s.ax[i].vmax = vm[i]; } s.accel = 800 + rand() % 40 * 100;
  if (seed & 4) { s.ch = 10; s.rate = 2; }          // і на каналі голови (там блоки з прошивками 1–2)
  put(s); W->air.loss = loss; W->air.seed = seed + 1; bridgeBoot(); const u64 on = W->T; W->on(); bridge(loss > .2 ? 9000 : 3000); CHECK(fz::usable(), "міст бачить блок (втрати %.0f %%)", loss * 100);
  W->steps[0] = W->steps[1] = 20000; double seen = -1; for (auto& n : g_notes) if (has(n.second, "found")) { seen = (n.first - on) / (double)MS; break; } CHECK(seen > 0 && seen < (loss > .2 ? 8500 : 2300), "помітив через %.0f мс після ввімкнення", seen);
  const double M[2] = {vm[0] * 8.0, vm[1] * 8.0}; static const int TS[11] = {2, 6, 8, 10, 12, 16, 20, 27, 34, 47, 62}; double ta[2], full = 0; for (int i = 0; i < 2; i++) { ta[i] = std::max(TS[sm[i]] * 0.032, (double)vm[i] / s.accel); full = std::max(full, ta[i] + TS[sm[i]] * 0.033); }
  W->tick = trace; bridge(20); W->logSteps = true; const size_t z0 = mark(); double v[2] = {0, 0};
  for (int k = 0; k < 20; k++) {                              // пульт: швидкість щоразу інша, раз на 100 мс — обидві осі
    for (int i = 0; i < 2; i++) { v[i] = (rand() % 8 / 7.0) * (rand() % 5 ? 1 : -1) * (i ? -1 : 1); fz::speed(i, (float)v[i]); } bridge(100); }
  v[0] = 0.62; v[1] = -0.0437; fz::speed(0, (float)v[0]); fz::speed(1, (float)v[1]); bridge(full * 1000 + 150);
  size_t a = mark(); bridge(4000); size_t b = mark(); steady("пульт мовчить, ручку тримають", 0, a, b, v[0] * M[0]); steady("пульт мовчить, ручку тримають", 1, a, b, v[1] * M[1]);
  a = mark(); int cutN = 0; W->air.drop = [&](const Pkt&) { cutN++; return true; }; bridge(230); W->air.drop = nullptr; bridge(600); b = mark(); steady("ефір зник на 0,23 с", 0, a, b, v[0] * M[0]); steady("ефір зник на 0,23 с", 1, a, b, v[1] * M[1]); CHECK(cutN > 3, "справді зникав (%d)", cutN);
  a = mark(); for (int k = 0; k < 8; k++) { v[1] = (rand() % 201 - 100) / 100.0; fz::speed(1, (float)v[1]); bridge(110); } b = mark(); steady("крутять фокус, зум іде", 0, a, b, v[0] * M[0]);
  v[1] = 0.3; fz::speed(1, 0.3f); bridge(full * 1000 + 150); a = mark(); fz::speed(0, 0); bridge(full * 1000 + 400); b = mark(); steady("зум відпустили, фокус іде", 1, a, b, v[1] * M[1]); CHECK(still(0), "зум став"); fz::speed(1, 0); bridge(full * 1000 + 400); CHECK(still(0) && still(1), "обидві стоять"); b = mark(); W->tick = nullptr; W->logSteps = false;
  for (int i = 0; i < 2; i++) { double am = 0; for (size_t k = z0 + 40; k < b; k++) am = std::max(am, fabs(vel(i, k) - vel(i, k - 20)) / 0.02); const double lim = M[i] / ta[i] * 1.06 + 60; CHECK(am < lim, "вісь %d: прискорення до %.0f мкк/с² (межа %.0f; плавність %d, %d кр/с)", i, am, lim, sm[i], vm[i]);
    CHECK(W->steps[i] == cnt(i), "вісь %d: кроки %ld, лічильник %d", i, W->steps[i], cnt(i)); }
  if (V) printf("  ефір: пакетів %llu, втрачено %llu\n", (unsigned long long)W->air.packets, (unsigned long long)W->air.lost);
}
// Налаштування, які лишила прошивка 1–2: усе своє — на місці, радіо переходить на свій канал, міст знаходить блок.
static void t_old(int seed) {
  Set s; s.ch = 10; s.rate = 2; s.accel = 2300; s.pos[0] = 4321; s.pos[1] = -77; s.lang = 1; for (int i = 0; i < 2; i++) { s.ax[i].sm = 0; s.ax[i].lo = -9000; s.ax[i].hi = 9000 + i; s.ax[i].vmax = 700 + 50 * i; }
  if (seed == 2) { s.ch = 33; s.rate = 0; }          // канал міняли самі — не чіпати
  put(s); bridgeBoot(); W->on(); bridge(seed == 2 ? 2500 : 4000); const u8* c = saved(); CHECK(c != nullptr, "налаштування збережено"); if (!c) return;
  CHECK(c[38] == (seed == 2 ? 33 : 82) && c[39] == 0, "радіо %d/%d", c[38], c[39]); CHECK(c[4 + 14] == 4 && c[20 + 14] == 4, "плавність %d %d", c[4 + 14], c[20 + 14]);
  u8 b[64]; memcpy(b, c, 64); CHECK(!memcmp(b + 4, "\xD8\xDC\xFF\xFF", 4) && b[36] + 256 * b[37] == 2300 && b[60] == 1, "решта — як була"); CHECK(cnt(0) == 4321 && cnt(1) == -77, "положення %d %d", cnt(0), cnt(1));
  if (seed != 2) { CHECK(fz::usable() && fz::state().info.got, "міст бачить блок"); char j[1200]; fz::json(j, sizeof j); CHECK(strstr(j, "\"link\":{\"ch\":82,\"rate\":\"1M\"}") != nullptr, "%s", j); }
}
// Налаштування з програми: діють одразу, пам'ятаються після вимкнення.
static void t_keep(int seed) {
  Set s; s.ax[0].sm = s.ax[1].sm = 4; if (seed & 4) { s.ch = 10; s.rate = 2; }
  put(s); W->air.loss = seed % 3 * 0.15; W->air.seed = seed + 1; bridgeBoot(); W->on(); bridge(W->air.loss > .2 ? 7000 : 3000); CHECK(fz::state().info.got, "опис блока отримано"); CHECK(imgVer() == fz::state().info.ver, "версія %s, в образі %s", fz::state().info.ver, imgVer().c_str());
  uint16_t want[fz::K_COUNT] = {0, (uint16_t)(rand() % 11), (uint16_t)(rand() % 11), (uint16_t)(100 + rand() % 29 * 50), (uint16_t)(100 + rand() % 29 * 50), (uint16_t)(200 + rand() % 49 * 100), (uint16_t)(seed & 1), (uint16_t)(rand() & 1), (uint16_t)(rand() & 1)};
  u8 was[64]; memcpy(was, saved(), 64); const bool run = seed & 2; if (run) { want[fz::K_INV_Z] = want[fz::K_INV_F] = 0; fz::speed(0, 0.3f); bridge(500); }   // реверс на ходу — сценарій inv
  for (int k = 1; k < fz::K_COUNT; k++) { const char* e = fz::set((uint8_t)k, want[k]); CHECK(!*e, "ключ %d: %s", k, e); bridge(rand() % 60); }
  auto look = [&](const char* w) { const auto& i = fz::state().info; const uint16_t g[] = {i.mode, i.sm[0], i.sm[1], i.vmax[0], i.vmax[1], i.accel, i.lang, i.inv[0], i.inv[1]}; for (int k = 0; k < fz::K_COUNT; k++) CHECK(g[k] == want[k], "%s: ключ %d = %d, треба %d", w, k, g[k], want[k]); };
  bridge(900); look("одразу"); if (run) { const u8* c = saved(); CHECK(c && !memcmp(c + 12, was + 12, 7) && !memcmp(c + 28, was + 28, 7) && !memcmp(c + 36, was + 36, 2) && c[60] == was[60], "поки їде — у пам'ять не пише"); fz::speed(0, 0); bridge(5000); }
  want[0] = (uint16_t)(seed % 3); fz::set(fz::K_MODE, want[0]); bridge(1000); look("режим"); bridge(1500); const int32_t p[2] = {cnt(0), cnt(1)}; W->vin = 0; bridge(25); W->off(); W->vin = 12; bridge(4500); CHECK(!fz::state().present, "вимкнули — міст помітив");
  g_notes.clear(); const u64 t = W->T; W->on(); bridge(W->air.loss > .2 ? 6500 : 3000); CHECK(fz::usable(), "увімкнули — знову на зв'язку"); if (!g_notes.empty()) CHECK((g_notes[0].first - t) / MS < (W->air.loss > .2 ? 6000 : 2300), "через %.0f мс: %s", (g_notes[0].first - t) / (double)MS, g_notes[0].second.c_str()); if (V) for (auto& n : g_notes) printf("  · %s\n", n.second.c_str());
  look("після вимкнення"); CHECK(cnt(0) == p[0] && cnt(1) == p[1], "місця ті самі"); const u8* c = saved(); CHECK(c && c[60] == want[6], "мова в пам'яті");
}

// Режим однієї осі: друга не їде від жодної команди, її мотор без струму, а блок і міст кажуть про це однаково.
static void t_mode(int seed) {
  const int on = seed & 1, off = on ^ 1; Set s; s.mode = on ? 1 : 2; s.lang = seed >> 1 & 1; for (int i = 0; i < 2; i++) { s.ax[i].lo = -90000; s.ax[i].hi = 90000; }
  put(s); if (seed & 4) W->drv.d[off].present = false;                       // драйвера вимкненої осі може й не бути
  bridgeBoot(); W->on(); bridge(3200); CHECK(fz::usable() && fz::state().info.got, "зв'язок"); CHECK(fz::state().info.mode == s.mode, "режим %d", fz::state().info.mode);
  CHECK(!strcmp(fz::go(off, 0.5f, 0.5f, -1), "axis_off"), "точка вимкненої осі — відмова"); char j[1200]; fz::json(j, sizeof j); CHECK(strstr(j, on ? "\"axes\":[false,true]" : "\"axes\":[true,false]") != nullptr, "%s", j);
  const long a[2] = {W->steps[0], W->steps[1]}; fz::speed(on, 0.6f); fz::speed(off, 0.6f); bridge(1000);
  CHECK(labs(W->steps[on] - a[on]) > 1000, "увімкнена їде (%ld)", W->steps[on] - a[on]); CHECK(W->steps[off] == a[off], "вимкнена стоїть (%ld)", W->steps[off] - a[off]);
  cmd(off ? "f 80" : "z 80"); cmd(off ? "gf 9000" : "gz 9000"); bridge(500); CHECK(W->steps[off] == a[off], "і з консолі — теж"); fz::stop(); bridge(700);
  if (!(seed & 4)) CHECK((W->drv.d[off].r[0x6C] & 15) == 0, "мотор вимкненої без струму (CHOPCONF %08X)", W->drv.d[off].r[0x6C]);
  CHECK((W->drv.d[on].r[0x6C] & 15) == 3, "мотор увімкненої під струмом"); CHECK(g_notes.size() >= 1, "міст повідомив");
  // повернули обидві — з програми
  if (!(seed & 4)) { CHECK(!*fz::set(fz::K_MODE, 0), "режим з програми"); bridge(1500); const long b = W->steps[off]; fz::speed(off, -0.5f); bridge(900); CHECK(labs(W->steps[off] - b) > 800, "друга вісь ожила (%ld)", W->steps[off] - b); fz::stop(); bridge(800); }
}
// Команди мостів до 2.2.12 (v2, цілі відсотки) і модуля зуму (v1) — радіопакетами через консоль.
static std::string pk(std::initializer_list<int> b) { std::string r = "r2"; int x = 0; char t[8]; for (int v : b) { x ^= v; snprintf(t, sizeof t, " %02X", v & 255); r += t; } snprintf(t, sizeof t, " %02X", x & 255); return r.append(t); }
static void t_v2(int) {
  Set s; for (int i = 0; i < 2; i++) { s.ax[i].lo = -10000; s.ax[i].hi = 40000; } start(s, 2200); long a[2] = {W->steps[0], W->steps[1]};
  for (int k = 0; k < 20; k++) { cmd(pk({0xB3, k, 1, 50, -50, 3}), 10); W->ms(10); } CHECK(W->steps[0] - a[0] > 250 && a[1] - W->steps[1] > 250, "MOVE: %ld %ld", W->steps[0] - a[0], W->steps[1] - a[1]);
  cmd(pk({0xB3, 30, 2, 1})); const double t = waitStop(0, 1500); CHECK(t < 480, "STOP лише зуму: %.0f мс", t);
  waitStop(1, 3000); for (int ax = 0; ax < 2; ax++) { const int p = ax ? 2500 : 7500; cmd(pk({0xB3, 40 + ax, 3, ax, p & 255, p >> 8, 80})); W->ms(300); waitStop(ax, 20000); CHECK(labs(cnt(ax) - (-10000 + 50000L * p / 10000)) <= 1, "GOTO осі %d: %d", ax, cnt(ax)); }
  a[0] = W->steps[0]; cmd(pk({0xB3, 50, 1, 50, 0, 1, 7})); cmd("r2 B3 33 01 32 00 01 00"); W->ms(300); CHECK(W->steps[0] == a[0], "пакет не тієї довжини чи з хибною сумою не рухає"); same("v2");
}
// Реверс мотора. Кільце (W->steps) від самої зміни не рушає ніколи; лік з реверсом — дзеркальний навколо середини меж, тож
// межі — на тих самих краях кільця; на ходу вісь спершу м'яко стає, друга їде далі.
static int invNow(int ax) { return W->mcu.d[sym("cfg") + 4 + 16 * ax + 11]; }
// tol: STEP міг лишитися високим, коли зникло живлення, — імітатор рахує цей фронт кроком (драйвер крокує за обома фронтами)
static void face(const char* w, const Set& s, int tol = 0) {
  for (int i = 0; i < 2; i++) { const long sum = s.ax[i].cal ? (long)s.ax[i].lo + s.ax[i].hi : 0, need = invNow(i) ? sum - W->steps[i] : W->steps[i]; CHECK(std::labs(cnt(i) - need) <= tol, "%s: вісь %d — лiчильник %d, кiльце %ld, реверс %d", w, i, cnt(i), W->steps[i], invNow(i)); }
}
static std::string inv(int ax, int on, double wait = 30) { return cmd(std::string(ax ? "set 8 " : "set 9 ") + (on ? "1" : "0"), wait); }
static void t_inv(int seed) {
  Set s; s.accel = 5000; for (int i = 0; i < 2; i++) { s.ax[i].lo = -2000; s.ax[i].hi = 10000; s.ax[i].vmax = 1500; s.ax[i].sm = 1; } s.pos[0] = 1000; s.pos[1] = 8000;
  const char* JOG[2] = {"z ", "f "}; const char* G[2] = {"gz ", "gf "}; auto go = [&](int ax, int p) { cmd(G[ax] + std::to_string(p)); waitStop(ax); };
  if (seed == 1) {                                 // стоїть, межі є
    start(s, 2200);
    for (int ax = 0; ax < 2; ax++) { const long q = W->steps[ax], o = W->steps[!ax]; CHECK(has(inv(ax, 1), "ok"), "пункт прийнято"); W->ms(50); CHECK(W->steps[ax] == q && W->steps[!ax] == o, "кiльця не рушили"); CHECK(invNow(ax) == 1 && still(ax), "реверс увiмкнено"); face("увiмкнули", s);
      go(ax, 10000); CHECK(W->steps[ax] == -2000, "100 %% — де був 0 %%: %ld", W->steps[ax]); go(ax, 0); CHECK(W->steps[ax] == 10000, "0 %% — де було 100 %%: %ld", W->steps[ax]);
      cmd(std::string(JOG[ax]) + "50"); W->ms(400); CHECK(W->steps[ax] < 9900, "«+» крутить навпаки: %ld", W->steps[ax]); cmd(std::string(JOG[ax]) + "0"); waitStop(ax); face("поїздили", s);
      cmd(std::string(JOG[ax]) + "100"); W->ms(3500); CHECK(W->steps[ax] == -2000, "межа тримає: %ld", W->steps[ax]); cmd(std::string(JOG[ax]) + "0"); waitStop(ax);
      inv(ax, 0); W->ms(50); CHECK(W->steps[ax] == -2000, "вимкнули — стоїть"); face("вимкнули", s); go(ax, 10000); CHECK(W->steps[ax] == 10000, "100 %% — на своєму мiсцi: %ld", W->steps[ax]); }
    W->ms(1500); const u8* c = saved(); CHECK(c && c[4 + 11] == 0 && c[20 + 11] == 0, "записано"); CHECK(W->minDirSetup > 1 * US, "DIR перед STEP %.1f мкс", W->minDirSetup / (double)US); return;
  }
  if (seed == 2 || seed == 3) {                    // на ходу: ця м'яко стає, друга їде рівно
    const int a = seed & 1, b = !a; s.ax[b].lo = -400000; s.ax[b].hi = 400000; s.ax[a].sm = 6; start(s, 2200); cmd(std::string(JOG[b]) + "40"); cmd(std::string(JOG[a]) + (a ? "-70" : "70")); W->ms(900);
    const long dir = a ? -1 : 1; W->stepLog[a].clear(); W->stepLog[b].clear(); W->logSteps = true; const long q = W->steps[a]; W->mcu.uartSend(a ? "set 8 1\n" : "set 9 1\n", W->mcu.t); W->ms(8); const double t = waitStop(a, 3000);
    CHECK(t < 480, "стала за %.0f мс", t); CHECK((W->steps[a] - q) * dir > 0, "докотилася у той самий бiк: %ld", W->steps[a] - q); bool back = false; for (auto& e : W->stepLog[a]) back |= e.second != dir; CHECK(!back, "жодного кроку назад"); W->ms(50); CHECK(invNow(a) == 1, "реверс дiє"); face("на ходу", s);
    const long r = W->steps[a]; W->ms(700); CHECK(W->steps[a] == r, "далi стоїть"); cmd(std::string(JOG[a]) + (a ? "-70" : "70")); W->ms(500); CHECK((W->steps[a] - r) * dir < 0, "та сама команда — у зворотний бiк: %ld", W->steps[a] - r); W->logSteps = false;
    auto& l = W->stepLog[b]; double mn = 1e9, mx = 0; for (size_t i = 2; i < l.size(); i++) { const double d = (l[i].first - l[i - 1].first) / (double)US; mn = std::min(mn, d); mx = std::max(mx, d); } CHECK(l.size() > 4000 && mx - mn < 60 + mn * 0.05, "друга вiсь iшла рiвно: крокiв %zu, промiжки %.0f…%.0f мкс", l.size(), mn, mx);
    cmd("x"); waitStop(0); waitStop(1); face("кiнець", s); return;
  }
  if (seed == 4) {                                 // меж немає
    for (int i = 0; i < 2; i++) { s.ax[i].cal = 0; s.ax[i].lo = s.ax[i].hi = 0; } start(s, 2200);
    for (int ax = 0; ax < 2; ax++) { inv(ax, 1); W->ms(30); face("без меж", s); const long q = W->steps[ax]; cmd(std::string(JOG[ax]) + "50"); W->ms(400); CHECK(W->steps[ax] < q, "крутить навпаки"); cmd("x"); waitStop(ax); face("без меж, поїхали", s); }
    CHECK(has(cmd("?"), "p10k=-1") || has(cmd("?"), "p10k=65535"), "вiдсоткiв немає"); return;
  }
  if (seed == 5 || seed == 6) {                    // реверс змінили (з мосту), поки на блоці задають межі
    W->encoder = encNow; if (seed == 6) { s.ax[1].cal = 0; s.ax[1].lo = s.ax[1].hi = 0; } start(s, 2200); const long sum = s.ax[1].cal ? 8000 : 0;
    key('o'); key('o'); knob(-6, 60); W->ms(900); const long p1 = W->steps[1]; key('o'); knob(3, 60); inv(1, 1, 5); W->ms(700); knob(-4, 60); W->ms(900); face("посеред меж", s); knob(-20, 60); W->ms(1800); const long p2 = W->steps[1]; CHECK(p2 > p1 + 200, "другий край %ld, перший %ld", p2, p1); key('o'); W->ms(1500);
    const u8* c = saved(); int32_t e[2]; memcpy(e, c + 20, 8); CHECK(c[20 + 10] == 1 && c[20 + 11] == 1 && e[0] == sum - p2 && e[1] == sum - p1, "межi %d…%d, треба %ld…%ld", e[0], e[1], sum - p2, sum - p1);
    key('b'); W->ms(200); go(1, 0); CHECK(W->steps[1] == p2, "0 %% — другий край: %ld", W->steps[1]); go(1, 10000); CHECK(W->steps[1] == p1, "100 %% — перший: %ld", W->steps[1]); return;
  }
  if (seed == 7 || seed == 8) {                    // меню: ручка міняє, НАЗАД повертає; міст бачить зміну
    W->encoder = encNow; put(s); bridgeBoot(); W->on(); bridge(3600); W->steps[0] = 1000; W->steps[1] = 8000; const int ax = seed & 1, it = ax ? 8 : 9; CHECK(fz::state().info.got && fz::state().info.canInv && !fz::state().info.inv[ax], "блок умiє реверс, вимкнено");
    key('o'); bridge(150); for (int i = 0; i < it; i++) { knob(1, 40); bridge(60); } key('o'); bridge(100); knob(1, 60); bridge(200); CHECK(invNow(ax) == 1, "ручка ввiмкнула"); face("у меню", s); key('b'); bridge(150); CHECK(invNow(ax) == 0, "НАЗАД — як було"); face("назад", s);
    key('o'); bridge(100); knob(1, 60); key('o'); bridge(2600); CHECK(invNow(ax) == 1, "ОК — лишилося"); CHECK(fz::state().info.inv[ax] && !fz::state().info.inv[!ax], "мiст бачить: зум %d, фокус %d", fz::state().info.inv[0], fz::state().info.inv[1]); face("ОК", s);
    char j[1200]; const int n = fz::json(j, sizeof j); CHECK(strstr(j, ax ? "\"reverse\":[false,true]" : "\"reverse\":[true,false]") != nullptr, "%s", j); CHECK(n < 1000, "опис блока — %d байтiв", n); key('b'); bridge(200);
    // і скидання: реверсу немає, кільце стоїть
    const long q = W->steps[ax]; key('o'); bridge(100); for (int i = 0; i < 21; i++) { knob(1, 40); bridge(40); } key('o'); bridge(200); key('o'); bridge(3000); CHECK(invNow(ax) == 0 && saved()[4 + 16 * ax + 10] == 0, "скинули — реверсу й меж немає"); CHECK(W->steps[ax] == q, "кiльце стоїть"); fz::speed(ax, 0.5f); bridge(500); CHECK(W->steps[ax] > q, "«+» знову вперед"); fz::stop(); bridge(700); return;
  }
  if (seed == 9 || seed == 10) {                   // міст веде кільце й не відпускає: стало, перевернулося, поїхало назад — швидко
    const int ax = seed & 1; s.ax[ax].lo = -90000; s.ax[ax].hi = 90000; put(s); bridgeBoot(); W->on(); bridge(3200); W->steps[0] = 1000; W->steps[1] = 8000; fz::speed(ax, 0.6f); bridge(700); const long q = W->steps[ax];
    CHECK(!*fz::set(ax ? fz::K_INV_F : fz::K_INV_Z, 1), "мiст прийняв"); const u64 t0 = W->T; long top = q; double turn = -1; while (W->T - t0 < 2500 * MS) { bridge(5); if (W->steps[ax] > top) top = W->steps[ax]; else if (turn < 0 && W->steps[ax] < top - 40) turn = (W->T - t0) / (double)MS; }
    CHECK(turn > 0 && turn < 900, "повернула через %.0f мс (докотилася на %ld мкк)", turn, top - q); CHECK(W->steps[ax] < q, "їде назад: %ld", W->steps[ax] - q); CHECK(fz::state().info.inv[ax], "мiст знає"); fz::stop(); bridge(900); face("мiст", s);
    CHECK(!*fz::set(ax ? fz::K_INV_F : fz::K_INV_Z, 0), "i назад"); bridge(1200); CHECK(!fz::state().info.inv[ax], "мiст знає: вимкнено"); face("мiст, вимкнули", s); return;
  }
  if (seed <= 14) {                                // живлення зникає одразу після зміни на ходу
    const int ax = seed & 1; start(s, 2200); cmd(std::string(JOG[ax]) + (ax ? "-80" : "80")); W->ms(350); inv(ax, 1, 1); W->ms((seed - 11) * 35); W->vin = 0; W->ms(12); const long q = W->steps[ax]; W->ms(80); CHECK(W->steps[ax] == q, "стоїть");
    const u8* c = saved(); int32_t p[2]; memcpy(p, c + 52, 8); CHECK(c[49] == 1 && c[4 + 16 * ax + 11] == 1 && p[ax] == 8000 - q, "записано: реверс %d, мiсце %d (треба %ld)", c[4 + 16 * ax + 11], p[ax], 8000 - q);
    W->off(); W->ms(300); W->vin = 12; W->con.clear(); W->on(); W->ms(2200); face("пiсля ввiмкнення", s, 1); CHECK(has(cmd("?"), "trust=1"), "мiсцям можна вiрити"); go(ax, 0); CHECK(std::labs(W->steps[ax] - 10000) <= 1, "0 %% — де треба: %ld", W->steps[ax]); return;
  }
  if (seed <= 24) {                                // блок вимкнули зовсім (без запису) в довільну мить після зміни: або все старе, або все нове
    start(s, 2200); const int ax = seed & 1; inv(ax, 1, 1); W->ms((seed - 15) * 131 % 1310); W->off(); W->ms(200); W->con.clear(); W->on(); W->ms(1200); face("обрив", s, 1); CHECK(has(cmd("?"), "trust=1"), "мiсцям можна вiрити"); return;
  }
  // довільні команди, ручка й зміни реверсу: кільце — між межами, лік сходиться щоразу, коли вісь стала
  for (int i = 0; i < 2; i++) { s.ax[i].inv = rand() & 1; s.ax[i].sm = 1 + rand() % 7; s.ax[i].vmax = 600 + rand() % 19 * 50; } W->encoder = encNow; start(s, 2200); for (int i = 0; i < 2; i++) if (s.ax[i].inv) W->steps[i] = 8000 - s.pos[i]; face("початок", s); int n = 0;
  long mn[2] = {99999, 99999}, mx[2] = {-99999, -99999}; W->tick = [&] { for (int i = 0; i < 2; i++) { mn[i] = std::min(mn[i], W->steps[i]); mx[i] = std::max(mx[i], W->steps[i]); } };
  for (int k = 0; k < 34; k++) { const int ax = rand() & 1, w = rand() % 10; if (w < 4) { inv(ax, rand() & 1, 1); n++; } else if (w < 6) cmd(JOG[ax] + std::to_string(rand() % 201 - 100), 1); else if (w < 8) cmd(G[ax] + std::to_string(rand() % 10001), 1); else if (w < 9) cmd("x", 1); else knob(rand() % 9 - 4, 30); W->ms(rand() % 420);
    if (k % 6 == 5) { cmd("x", 1); waitStop(0, 5000); waitStop(1, 5000); W->ms(20); face("довiльно", s); } }
  W->tick = nullptr; for (int i = 0; i < 2; i++) CHECK(mn[i] >= -2000 && mx[i] <= 10000, "вiсь %d мiж межами: %ld…%ld", i, mn[i], mx[i]); if (V) printf("  змiн реверсу %d, повторiв команд %d\n", n, s_again);
}
// Оновлення з працюючої програми: осі їдуть — м'яко стають, місця й налаштування лишаються, нова програма запускається сама.
// «доїхати за N секунд»: швидкість рахує програма (clients: FzCtl.partFor) — тут та сама формула, а час міряємо на прошивці
static void t_time(int seed) {
  struct C { int sm, vmax, accel; double span, d, sec; };
  static const C K[] = {{3, 500, 1500, 5000, 0.5, 8}, {0, 500, 1500, 5000, 1.0, 14}, {6, 1200, 3000, 9000, 0.7, 10}, {10, 900, 1500, 9000, 0.4, 12}, {3, 1500, 1500, 9000, 0.25, 4}, {5, 500, 1500, 5000, 0.02, 6}, {8, 300, 600, 3000, 0.9, 20}, {3, 500, 1500, 5000, 1.0, 5}};
  const C& c = K[(seed - 1) & 7]; static const double SM[11] = {0, 0.4, 0.5, 0.65, 0.8, 1, 1.3, 1.7, 2.2, 3, 4};
  Set s; s.ax[0].sm = c.sm + 1; s.ax[0].vmax = c.vmax; s.accel = c.accel; s.ax[0].lo = 0; s.ax[0].hi = (int)(c.span * 8); s.pos[0] = 0; start(s, 800); calm();
  const double win = std::max(0.066, SM[c.sm] / 2), ta = std::max(win, (double)c.vmax / c.accel), full = c.span / c.vmax * c.d, t = c.sec - win, q = t * t - 4 * ta * full;
  const double x = t <= 0 || q <= 0 ? 1.0 : (t - sqrt(q)) / (2 * ta); const int v = std::min(10000, std::max(1, (int)(x * 10000 + 0.5))), p = (int)(c.d * 10000 + 0.5);
  const u64 t0 = W->T; const std::string r = cmd(pk({0xB3, 1, 6, 0, p & 255, p >> 8, v & 255, v >> 8, 255}), 1); (void)r;
  double el = 0; for (int i = 0; i < 100 && still(0); i++) W->ms(1); waitStop(0); el = (W->T - t0) / (double)MS / 1000;
  const bool can = q > 0 && x <= 1; CHECK(W->steps[0] == (long)(c.span * 8 * c.d + 0.5), "місце %ld", W->steps[0]);
  if (can) CHECK(fabs(el - c.sec) < 0.12 + c.sec * 0.02, "плавність %d, %d кр/с, %.0f %% ходу за %.1f с: вийшло %.2f с (швидкість %.2f %%)", c.sm, c.vmax, c.d * 100, c.sec, el, x * 100);
  else CHECK(el > c.sec, "за %.1f с не встигає — їде найшвидше, %.2f с", c.sec, el);
}
static void t_upd(int seed) {
  Set s; s.lang = seed & 1; s.accel = 2100; for (int i = 0; i < 2; i++) { s.ax[i].lo = -90000; s.ax[i].hi = 90000; s.ax[i].sm = 1 + rand() % 11; s.ax[i].vmax = 400 + rand() % 12 * 50; } s.mode = seed % 4 == 3 ? 1 : 0;
  put(s); W->air.loss = seed % 3 * 0.1; W->air.seed = seed + 5; bridgeBoot(); W->on(); bridge(3200); CHECK(fz::usable(), "зв'язок");
  g_img = readFile("build/FZ1.fz1"); memcpy(&g_img[12], "3.9.7\0", 6); { const u16 k = fz::crc16(0xFFFF, g_img.data() + 6, g_img.size() - 6); g_img[4] = (u8)k; g_img[5] = (u8)(k >> 8); }
  fz::speed(0, 0.7f); fz::speed(1, -0.4f); bridge(900); const char* e = fz::updStart(); CHECK(!*e, "оновлення: %s", e); const u64 t = W->T; int32_t p[2] = {0, 0}; long st[2] = {0, 0}; bool in = false;
  while (W->T - t < 60 * SEC && fz::updating()) { bridge(5); if (!in && fz::state().boot.on) { in = true; st[0] = W->steps[0]; st[1] = W->steps[1]; const u8* c = saved(); if (c) memcpy(p, c + 52, 8); } }
  CHECK(fz::updPhase() == fz::U_DONE, "оновлення: фаза %d, %s", fz::updPhase(), fz::updErr()); bridge(1500); CHECK(fz::state().info.got && !strcmp(fz::state().info.ver, "3.9.7"), "версія %s", fz::state().info.ver);
  CHECK(in, "був у резиденті"); CHECK(cnt(0) == p[0] && cnt(1) == p[1], "місця: %d %d, було %d %d", cnt(0), cnt(1), p[0], p[1]); CHECK(labs(W->steps[0] - st[0]) <= 1 && labs(W->steps[1] - st[1]) <= 1, "під час запису мотори стояли: %ld %ld", W->steps[0] - st[0], W->steps[1] - st[1]);
  const u8* c = saved(); CHECK(c && c[60] == s.lang && c[36] + 256 * c[37] == 2100 && c[4 + 14] == s.ax[0].sm && c[61] == s.mode, "налаштування ті самі"); CHECK(has(cmd("?"), "trust=1"), "місцям можна вірити: %s", cmd("?").c_str());
  const long q = W->steps[1]; fz::speed(1, 0.5f); bridge(700); CHECK(W->steps[1] != q, "нова програма слухається"); if (V) printf("оновлення %.1f с\n", (W->T - t) / (double)SEC); fz::stop(); bridge(500);
}
// Чогось немає: решта працює, програма не зависає.
static void t_lack(int k) {
  Set s; for (int i = 0; i < 2; i++) { s.ax[i].lo = -90000; s.ax[i].hi = 90000; } W->encoder = encNow; put(s);
  if (k == 0) W->drv.d[0].present = false; else if (k == 1) W->drv.d[0].present = W->drv.d[1].present = false; else if (k == 2) W->fz.present = false; else if (k == 3) W->oled.present = false;
  bridgeBoot(); W->on(); bridge(3500); const std::string q = cmd("?"); const long a[2] = {W->steps[0], W->steps[1]};
  CHECK(fz::usable() == (k != 2), "зв'язок"); if (k != 2) { char j[1200]; fz::json(j, sizeof j); CHECK(strstr(j, k == 0 ? "\"drv\":[false,true]" : k == 1 ? "\"drv\":[false,false]" : "\"drv\":[true,true]") != nullptr, "%s", j); }
  CHECK(has(q, k == 2 ? "nrf=0" : "nrf=1") && has(q, k == 3 ? "oled=0" : "oled=1"), "%s", q.c_str());
  if (k == 2) { cmd("z 50"); cmd("f 50"); W->ms(600); } else { fz::speed(0, 0.5f); fz::speed(1, 0.5f); bridge(1000); }
  CHECK((labs(W->steps[0] - a[0]) > 200) == (k > 1), "зум: %ld", W->steps[0] - a[0]); CHECK((labs(W->steps[1] - a[1]) > 200) == (k != 1), "фокус: %ld", W->steps[1] - a[1]);
  if (k == 2) cmd("x"); else fz::stop(); bridge(1500); const long b = W->steps[1]; knob(3, 100); bridge(1200); CHECK((W->steps[1] != b) == (k != 1), "ручка веде фокус (%ld)", W->steps[1] - b);
  // з'явилося — підхопив сам
  W->drv.d[0].present = W->drv.d[1].present = W->fz.present = W->oled.present = true; W->drv.d[0].on = W->drv.d[1].on = false; bridge(7000); const std::string p = cmd("?"); CHECK(has(p, "tmc=3") && has(p, "nrf=1") && has(p, "oled=1"), "підключили — знайшов сам: %s", p.c_str()); CHECK(fz::usable(), "і міст бачить блок");
  CHECK(W->mcu.resets[2] == 0, "сторож не спрацьовував (%d)", W->mcu.resets[2]);
}
// Усі екрани обома мовами — картинками: build/ui/<мова>_<№>_<назва>.png (дивитися очима: tools/montage.py).
static void t_ui(int lang) {
  int k = 0; (void)!system("mkdir -p build/ui"); const char* L = lang ? "en" : "uk";
  auto shot = [&](const char* n) { char p[120]; snprintf(p, sizeof p, "build/ui/%s_%02d_%s.png", L, k++, n); W->oled.png(p, 3); };
  Set s; s.lang = lang; s.accel = 5000; s.knob = 1; s.ax[0] = {-9000, 26000, 1500, 1, 1, 31, 1, 11}; s.ax[1] = {-21000, 30000, 1500, 1, 0, 31, 1, 11}; s.ch = 125; s.rate = 2; s.pos[0] = 3000; s.pos[1] = 12345;
  W->encoder = encNow; put(s); W->on(); W->ms(300); shot("splash1"); W->ms(500); shot("splash2"); W->ms(600); shot("splash3"); W->ms(1200); shot("main");
  cmd("z 40"); cmd("f -55"); W->ms(700); shot("moving"); cmd("x"); W->ms(2500);
  key('b', 900); W->ms(100); shot("lock"); W->ms(2500); shot("locked"); key('b', 900); W->ms(2500);
  key('o'); W->ms(200); shot("menu1"); for (int i = 0; i < 22; i++) { knob(1, 60); W->ms(120); if (i % 5 == 4 || i == 21) shot("menu"); }
  key('b'); W->ms(2200);
  // редагування: кожен пункт зі значенням — на найбільшому й найменшому
  for (int it = 2; it < 19; it++) { key('o'); W->ms(60); for (int i = 0; i < it; i++) knob(1, 30); W->ms(80); key('o'); W->ms(60); if (it == 2 || it == 5 || it == 9 || it == 13 || it == 15) shot("edit"); if (it == 2) { knob(1, 60); W->ms(200); shot("mode1"); knob(1, 60); W->ms(200); shot("mode2"); } key('b'); key('b'); W->ms(100); }
  // майстер меж, інфо (дві секунди), скидання
  key('o'); W->ms(100); key('o'); W->ms(200); shot("limits1"); knob(4, 100); W->ms(500); key('o'); W->ms(200); shot("limits2"); key('b'); W->ms(200);
  for (int i = 0; i < 20; i++) knob(1, 30); key('o'); W->ms(400); shot("info"); W->ms(1500); shot("info2"); key('b'); knob(1, 60); key('o'); W->ms(300); shot("reset"); key('b'); key('b'); W->ms(300);
  // несправності
  W->vin = 0; W->ms(2600); shot("novin"); W->vin = 12; W->ms(2600);
  W->off(); W->ms(300); s.mode = 1; s.ch = 82; s.rate = 0; put(s, 0, 60); put(s, 1, 61); W->con.clear(); W->on(); W->ms(3000); shot("focus_only"); cmd("f 60"); W->ms(500); shot("focus_only_moving"); cmd("x"); W->ms(1500);
  W->off(); W->ms(300); s.mode = 2; s.ax[0].cal = 0; put(s, 0, 90); put(s, 1, 91); W->on(); W->ms(3000); shot("zoom_only_nolimits");
  W->off(); W->ms(300); s.mode = 0; s.ax[0].cal = 1; put(s, 0, 100); put(s, 1, 101); bridgeBoot(); W->on(); bridge(3500); shot("bridge"); fz::speed(0, 0.5f); fz::speed(1, -0.5f); bridge(800); shot("bridge_moving"); fz::stop(); bridge(800);
  W->off(); W->ms(300); s.ax[0].cal = s.ax[1].cal = 0; put(s, 0, 110); put(s, 1, 111); W->on(); W->ms(3000); shot("nolimits"); W->off(); W->ms(300); s.mode = 1; put(s, 0, 120); put(s, 1, 121); W->on(); W->ms(3000); cmd("f 50"); W->ms(400); shot("focus_nolimits");
}
// Екрани для документів: звичайні налаштування, міст на зв'язку. build/doc/<мова>_<назва>.png → tools/docscr.py
static void t_doc(int lang) {
  (void)!system("mkdir -p build/doc"); const char* L = lang ? "en" : "uk";
  auto shot = [&](const char* n) { char p[120]; snprintf(p, sizeof p, "build/doc/%s_%s.png", L, n); W->oled.png(p, 3); };
  Set s; s.lang = lang; s.accel = 1500; s.knob = 1; s.ch = 82; s.rate = 0; for (int i = 0; i < 2; i++) { s.ax[i].vmax = 500; s.ax[i].sm = 4; }
  s.ax[0].lo = 0; s.ax[0].hi = 8000; s.ax[1].lo = 0; s.ax[1].hi = 12000; s.pos[0] = 1440; s.pos[1] = 5100;
  W->encoder = encNow; W->vin = 12.1; put(s); bridgeBoot(); W->on(); bridge(1500); shot("splash"); bridge(2300); shot("main");
  key('e'); bridge(300); fz::speed(0, 0.6f); bridge(1500); shot("move"); fz::stop(); bridge(2500); key('e'); bridge(100);
  key('b', 900); bridge(3000); shot("lock"); key('b', 900); bridge(3000);
  key('o'); bridge(300); shot("menu1"); int at = 0; auto go = [&](int i) { while (at < i) { knob(1, 40); bridge(60); at++; } bridge(200); };
  go(13); shot("menu2"); go(20); shot("menu3"); go(22); shot("menu4"); key('b'); bridge(300);
  key('o'); at = 0; go(2); key('o'); bridge(100); knob(1, 60); bridge(200); shot("mode"); key('b'); key('b'); bridge(300);
  key('o'); bridge(100); key('o'); bridge(300); shot("limits1"); knob(60, 30); bridge(6000); key('o'); bridge(300); shot("limits2"); key('b'); key('b'); bridge(400);
  key('o'); at = 0; go(20); key('o'); bridge(500); shot("info"); key('b'); key('b'); bridge(300);
  W->off(); W->ms(300); s.mode = 1; put(s, 0, 60); put(s, 1, 61); W->on(); bridge(5000); shot("focus");
  W->off(); W->ms(300); s.mode = 0; s.ax[0].cal = s.ax[1].cal = 0; s.pos[0] = s.pos[1] = 0; put(s, 0, 90); put(s, 1, 91); W->on(); bridge(5000); shot("nolimits");
  W->off(); W->ms(4000); W->vin = 0; put(s, 0, 120); put(s, 1, 121); W->on(); W->ms(4500); shot("usb");
}
static void t_boot() {
  Set s; start(s, 400);
  printf("%s", W->con.c_str());
  puts(cmd("?").c_str()); puts(cmd("tmc", 80).c_str()); puts(cmd("nrf").c_str());
  W->oled.text(stdout);
  W->ms(2500); W->oled.text(stdout);
  printf("tmc: записів %ld, читань %ld, помилок %ld, зарано %ld, накладань %ld; стек до 0x%X, переривання вимкнені до %.1f мкс\n", W->drv.writes, W->drv.reads, W->drv.errors, W->drv.tooSoon, W->drv.talkOver, W->mcu.spMin, W->mcu.irqMaxOff / (double)US);
}
// Заставка — після кожного ввімкнення, а не лише після скидання: щойно ввімкнений екран перші десятки мілісекунд не відповідає
// (29.12.2026, справжній блок: програма вирішувала «екрана немає» і через 2 с показувала одразу головний екран).
static void t_splash(int seed) {
  auto ring = [] { std::string s; for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) if (y < 8 || y > 55) s += W->oled.px(x, y) ? '1' : '0'; return s; };   // верх і низ зубчастого кільця: нерухомі
  auto all = [] { std::string s; for (int y = 0; y < 64; y++) for (int x = 0; x < 128; x++) s += W->oled.px(x, y) ? '1' : '0'; return s; };
  Set s; put(s); W->oled.wake = 0; W->on(); W->ms(1500); const std::string R = ring(), A = all();                        // як після скидання: екран уже живий
  CHECK(std::count(R.begin(), R.end(), '1') > 150, "зразок заставки порожній: %d", (int)std::count(R.begin(), R.end(), '1')); W->ms(1500); const std::string M = all(); CHECK(M != A && ring() != R, "за 3 с ще не головний екран"); W->off(); W->ms(50);
  for (int w : {1, 5, 20, 60, 100, 130, 250, 400, 700, 1200, 1600, 1750}) {
    W->oled.wake = (u64)((w + rand() % 9) * MS); W->oled.wake = seed > 1 ? (u64)(rand() % 1750) * MS : W->oled.wake; W->on(); const u64 t0 = W->mcu.t; int seen = 0, first = -1, full = 0, mainAt = -1;
    for (int k = 0; k < 500; k++) { W->ms(10); const std::string r = ring(); if (r == R) { seen++; if (first < 0) first = k * 10; if (all() == A) full++; } else if (seen && mainAt < 0) mainAt = k * 10; }
    const int wk = (int)(W->oled.wake / MS); CHECK(seen >= 150, "екран ожив через %d мс: заставку видно %d мс", wk, seen * 10); CHECK(first >= 0 && first < wk + 230, "екран ожив через %d мс, заставка — через %d", wk, first); CHECK(full >= 40, "екран ожив через %d мс: остання картинка заставки — лише %d мс", wk, full * 10);
    CHECK(mainAt > 0 && mainAt < first + 2100, "екран ожив через %d мс: головний екран — через %d", wk, mainAt); if (V) printf("ожив через %4d мс: заставка з %d мс, %d мс; головний — %d мс\n", wk, first, seen * 10, mainAt); (void)t0; W->off(); W->ms(30 + rand() % 400);
  }
  W->oled.wake = 2600 * MS; W->on(); W->ms(5200); CHECK(W->oled.on && ring() != R, "екран ожив аж через 2,6 с — головного немає"); W->off(); W->ms(50);                     // запізно для заставки — просто головний
  W->oled.wake = 0; W->on(); W->ms(400); const std::string q = ring(); CHECK(q == R, "заставки немає"); key('e'); W->ms(260); CHECK(ring() != R, "клавіша не прибрала заставку"); W->off();
}
// Перевірка радіо (команда 10): точки на інших каналах, маячок Bluetooth з обох модулів — і потім усе як було: канал, регістри, пам'ять.
static std::string regs(const Nrf& m, bool bridge) { std::string o((const char*)m.r, 7); o.append((const char*)m.r + 0x0C, 4); o.append((const char*)m.r + 0x11, 6); o.append((const char*)m.r + 0x1C, 2); o.append((const char*)m.a1, 5); if (bridge) { o.append((const char*)m.a0, 5); o.append((const char*)m.ta, 5); } return o; }
static std::string kept() { const char* c = (const char*)saved(); return std::string(c, 49) + c[50] + c[60] + c[61]; }   // усе, крім положення, лічильника й CRC
static bool airRun(double lim) { const u64 t0 = W->T; while (fz::airBusy() && W->T - t0 < lim * MS) bridge(10); return !fz::airBusy(); }
static int bleIs(const Pkt& p) { if (p.esb || p.crc || p.aw != 4 || p.n != BEACON_LEN || p.rate || memcmp(p.addr, BEACON_ADDR, 4)) return -1; for (int i = 0; i < 6; i++) { u8 o[BEACON_LEN]; beaconMake(o, (u8)(i / 3), (u8)(i % 3)); if (p.ch == BEACON_CH[i % 3] && !memcmp(o, p.d, BEACON_LEN)) return i; } return -1; }
static void t_air(int seed) {
  const double loss = seed % 3 == 0 ? 0.25 : seed % 3 == 1 ? 0 : 0.1; const bool deaf = seed & 1; Set s; s.ax[0].sm = s.ax[1].sm = 1; s.ch = seed % 4 == 3 ? 10 : 82; s.rate = seed % 4 == 3 ? 2 : 0;
  put(s); W->air.seed = seed + 5; bridgeBoot(); W->on(); bridge(4000); CHECK(fz::usable() && fz::state().info.canAir, "блок є й уміє перевірку");
  if (seed % 4 == 3) { CHECK(!*fz::airStart((const fz::Point[]){{40, 0, 4, 4, 0, 0, 0, 0, 0, 0}}, 1, 20), "на каналі голови — теж"); CHECK(airRun(9000), "скінчилась"); }
  bridge(300); const std::string u0 = regs(W->fz, false), b0 = regs(W->br, true), e0 = kept(); const u8 home = W->fz.r[5];
  W->air.loss = loss; std::map<int, std::pair<int, int>> ans; int ble[6] = {0}, stray = 0, pw = -1;
  auto spy = [&](const Pkt& p) { const int i = bleIs(p); if (i >= 0) { ble[i]++; pw = p.from->r[6]; } else if (!p.esb) stray++; if (p.ack && p.from == &W->fz) { ans[p.ch].first++; ans[p.ch].second = W->fz.r[6]; } return deaf && p.ch == 100; };
  W->air.drop = spy;
  const std::vector<fz::Point> P = {{5, 0, 4, 4, 0, 0, 0, 0, 0, 0}, {40, 2, 3, 3, 0, 0, 0, 0, 0, 0}, {100, 1, 2, 1, 0, 0, 0, 0, 0, 0}, {60, 0, 0, 0, 0, 0, 0, 0, 0, 0}, {10, 2, 4, 4, 0, 0, 0, 0, 0, 0}, {125, 0, 4, 2, 0, 0, 0, 0, 0, 0}};
  static const int RF[6] = {0x07, 0x26, 0x0A, 0x00, 0x27, 0x04}; const u64 t0 = W->T;
  CHECK(!*fz::airStart(P.data(), (int)P.size(), 100), "почалась"); CHECK(!strcmp(fz::airStart(P.data(), 1, 100), "busy"), "друга — ні"); CHECK(airRun(30000), "перевірка скінчилась"); const double took = (W->T - t0) / (double)MS;
  char js[3000]; fz::airJson(js, sizeof js); if (V) printf("  %.0f мс  %s\n", took, js); CHECK(!*fz::air.err, "без помилки (%s)", fz::air.err); CHECK(took < (deaf ? 12000 : 9000), "за %.0f мс", took);
  for (size_t i = 0; i < P.size(); i++) { const fz::Point& q = fz::air.p[i]; const double k = q.sent ? (double)q.ok / q.sent : 0, w = (1 - loss) * (1 - loss);
    if (deaf && q.ch == 100) { CHECK(q.tuned && q.sent == 40 && !q.ok, "глухий канал: %d з %d", q.ok, q.sent); continue; }
    CHECK(q.tuned && q.sent == 100, "точка %d: перейшов, %d пакетів", (int)i, q.sent); if (loss == 0) CHECK(q.ok == 100, "точка %d: %d зі 100", (int)i, q.ok); else CHECK(fabs(k - w) < 0.2, "точка %d: %.2f, має бути ≈ %.2f", (int)i, k, w);
    if (loss > 0) CHECK(q.half + q.mute > 0 && q.half + q.mute <= q.sent - q.ok, "точка %d: не дійшло підтвердження %d, не чув блок %d", (int)i, q.half, q.mute);
    CHECK(ans[q.ch].first >= q.ok && ans[q.ch].second == RF[i], "точка %d: відповідав там (%d), RF_SETUP %02X", (int)i, ans[q.ch].first, ans[q.ch].second); }
  auto calmAgain = [&](const char* w) { W->air.loss = 0; bridge(600); CHECK(fz::usable() && W->fz.r[5] == home, "%s: блок удома, канал %d", w, W->fz.r[5]); CHECK(regs(W->fz, false) == u0, "%s: регістри блока ті самі", w); CHECK(regs(W->br, true) == b0, "%s: регістри моста ті самі", w);
    CHECK(kept() == e0, "%s: налаштування в пам'яті блока ті самі", w); CHECK(!stray, "%s: чужих пакетів %d", w, stray); W->air.loss = loss; };
  calmAgain("після точок");
  for (int who = 0; who < 2; who++) for (int p = 0; p < 5; p += 1 + (seed + who) % 2) {
    memset(ble, 0, sizeof ble); const u64 t = W->T; CHECK(!*fz::airBeacon(who, (u8)p, 6), "маячок почався"); CHECK(airRun(4000), "маячок скінчився"); const double ms = (W->T - t) / (double)MS;
    if (V) printf("  маячок %s, потужність %d: %d %d %d за %.0f мс\n", who ? "блока" : "моста", p, ble[who * 3], ble[who * 3 + 1], ble[who * 3 + 2], ms);
    for (int i = 0; i < 6; i++) CHECK(i / 3 == who ? ble[i] >= 60 : !ble[i], "маячок %d, канал %d: %d", who, i % 3, ble[i]); CHECK(pw == (p > 3 ? 7 : p << 1), "потужність %d: RF_SETUP %02X", p, pw); CHECK(ms < 1200, "за %.0f мс", ms);
  }
  calmAgain("після маячків");
  // рух посеред перевірки важливіший: перевірка кидає все, блок вертається й їде
  W->air.loss = 0; for (int k = 0; k < 4; k++) { CHECK(!*fz::airStart(P.data(), 2, 200), "почалась"); bridge(60 + rand() % 900); CHECK(fz::airBusy(), "іде"); fz::speed(k & 1, 0.4f); const u64 t = W->T; bridge(30); CHECK(!fz::airBusy(), "рух її спинив"); while (still(k & 1) && W->T - t < 3000 * MS) bridge(5);
    const double ms = (W->T - t) / (double)MS; if (V) printf("  поїхав через %.0f мс\n", ms); CHECK(ms < 250, "мотор поїхав через %.0f мс", ms); CHECK(*fz::airStart(P.data(), 2, 200), "під час руху — не починає"); fz::speed(k & 1, 0); bridge(900); CHECK(still(0) && still(1), "став"); }
  CHECK(!*fz::airBeacon(false, 4, 20), "маячок"); bridge(300); fz::speed(1, 0.4f); { const u64 t = W->T; while (still(1) && W->T - t < 3000 * MS) bridge(5); CHECK(W->T - t < 150 * MS, "маячок моста перебито: %.0f мс", (W->T - t) / (double)MS); } fz::speed(1, 0); bridge(900);
  // міст перезапустили посеред перевірки або голова рушила: блок вертається сам
  CHECK(!*fz::airStart(P.data(), 3, 400), "почалась"); bridge(900); W->air.drop = spy; bridgeBoot(); { const u64 t = W->T; while (!fz::usable() && W->T - t < 8000 * MS) bridge(10); CHECK(W->T - t < 4500 * MS, "після перезапуску моста блок знайдено через %.0f мс", (W->T - t) / (double)MS); }
  bridge(1500); CHECK(!*fz::airStart(P.data(), 3, 400), "почалась"); bridge(900); g_head = true; bridge(40); CHECK(!fz::airBusy(), "голова рушила — перевірка скінчилась"); bridge(2300); g_head = false; bridge(500); stray = 0; calmAgain("наприкінці");
  W->air.drop = nullptr;
}
int main(int n, char** a) {
  if (n < 2) return 2;
  const std::string sc = a[1]; const int seed = n > 2 ? atoi(a[2]) : 1; for (int i = 2; i < n; i++) if (!strcmp(a[i], "v")) V = true;
  srand(seed); static World w; W = &w; loadSym(); w.mcu.loadHex("build/FZ1.hex");
  if (sc == "dbg1") { Set s; start(s, 800); printf("%s", cmd("r1 B2 01 64 05 D2").c_str()); for (int i = 0; i < 12; i++) { W->ms(50); printf("%d: mode %d moving %d p %.1f v %d ref %.1f кроки %ld\n", i, axv(0, A_MODE, 1), axv(0, A_MOVING, 1), axv(0, A_P, 4) / 256.0, axv(0, A_V, 4), axv(0, A_REF, 4) / 256.0, W->steps[0]); if (i == 3) printf("%s", cmd("r1 B2 00 00 06 B4").c_str()); } return 0; }
  if (sc == "edges") { Set s; put(s); W->on(); u64 p0 = 0; W->tick = [&] { for (; p0 < W->drv.e.size() && p0 < 40; p0++) printf("%.2f %d\n", W->drv.e[p0].first / (double)US, (int)W->drv.e[p0].second); }; W->ms(400); return 0; }
  if (sc == "boot") t_boot(); else if (sc == "air") t_air(seed); else if (sc == "splash") t_splash(seed); else if (sc == "goto") t_goto(seed); else if (sc == "time") t_time(seed); else if (sc == "ramp") t_ramp(seed); else if (sc == "fine") t_fine(seed); else if (sc == "limits") t_limits(seed);
  else if (sc == "both") t_both(seed); else if (sc == "keep") t_keep(seed); else if (sc == "old") t_old(seed); else if (sc == "ui") t_ui(seed); else if (sc == "doc") t_doc(seed); else if (sc == "mode") t_mode(seed); else if (sc == "v2") t_v2(seed); else if (sc == "upd") t_upd(seed); else if (sc == "lack") t_lack(seed); else if (sc == "inv") t_inv(seed); else if (sc == "knob") t_knob(); else if (sc == "safe") t_safe(); else if (sc == "fuzz") t_fuzz(seed); else { puts("немає сценарію"); return 2; }
  if (bad) { printf("✗ %s %d: %d\n", sc.c_str(), seed, bad); return 1; }
  if (V || seed <= 1) printf("✓ %s\n", sc.c_str());
  return 0;
}
