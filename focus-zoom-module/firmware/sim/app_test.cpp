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
enum { A_SIZE = 140, A_LOCAL = 124, A_MODE = 135, A_MOVING = 139, A_P = 0, A_READY = 137, A_REF = 24, A_TS = 128, A_V = 4, A_WANT = 8 };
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
  put(s); W->air.loss = seed % 3 * 0.15; W->air.seed = seed + 1; bridgeBoot(); W->on(); bridge(W->air.loss > .2 ? 7000 : 3000); CHECK(fz::state().info.got, "опис блока отримано"); CHECK(!strcmp(fz::state().info.ver, "3.0.0"), "версія %s", fz::state().info.ver);
  uint16_t want[fz::K_COUNT] = {0, (uint16_t)(rand() % 11), (uint16_t)(rand() % 11), (uint16_t)(100 + rand() % 29 * 50), (uint16_t)(100 + rand() % 29 * 50), (uint16_t)(200 + rand() % 49 * 100), (uint16_t)(seed & 1)};
  u8 was[64]; memcpy(was, saved(), 64); const bool run = seed & 2; if (run) { fz::speed(0, 0.3f); bridge(500); }
  for (int k = 1; k < fz::K_COUNT; k++) { const char* e = fz::set((uint8_t)k, want[k]); CHECK(!*e, "ключ %d: %s", k, e); bridge(rand() % 60); }
  auto look = [&](const char* w) { const auto& i = fz::state().info; const uint16_t g[] = {i.mode, i.sm[0], i.sm[1], i.vmax[0], i.vmax[1], i.accel, i.lang}; for (int k = 0; k < fz::K_COUNT; k++) CHECK(g[k] == want[k], "%s: ключ %d = %d, треба %d", w, k, g[k], want[k]); };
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
int main(int n, char** a) {
  if (n < 2) return 2;
  const std::string sc = a[1]; const int seed = n > 2 ? atoi(a[2]) : 1; for (int i = 2; i < n; i++) if (!strcmp(a[i], "v")) V = true;
  srand(seed); static World w; W = &w; loadSym(); w.mcu.loadHex("build/FZ1.hex");
  if (sc == "dbg1") { Set s; start(s, 800); printf("%s", cmd("r1 B2 01 64 05 D2").c_str()); for (int i = 0; i < 12; i++) { W->ms(50); printf("%d: mode %d moving %d p %.1f v %d ref %.1f кроки %ld\n", i, axv(0, A_MODE, 1), axv(0, A_MOVING, 1), axv(0, A_P, 4) / 256.0, axv(0, A_V, 4), axv(0, A_REF, 4) / 256.0, W->steps[0]); if (i == 3) printf("%s", cmd("r1 B2 00 00 06 B4").c_str()); } return 0; }
  if (sc == "edges") { Set s; put(s); W->on(); u64 p0 = 0; W->tick = [&] { for (; p0 < W->drv.e.size() && p0 < 40; p0++) printf("%.2f %d\n", W->drv.e[p0].first / (double)US, (int)W->drv.e[p0].second); }; W->ms(400); return 0; }
  if (sc == "boot") t_boot(); else if (sc == "goto") t_goto(seed); else if (sc == "time") t_time(seed); else if (sc == "ramp") t_ramp(seed); else if (sc == "fine") t_fine(seed); else if (sc == "limits") t_limits(seed);
  else if (sc == "both") t_both(seed); else if (sc == "keep") t_keep(seed); else if (sc == "old") t_old(seed); else if (sc == "ui") t_ui(seed); else if (sc == "doc") t_doc(seed); else if (sc == "mode") t_mode(seed); else if (sc == "v2") t_v2(seed); else if (sc == "upd") t_upd(seed); else if (sc == "lack") t_lack(seed); else if (sc == "knob") t_knob(); else if (sc == "safe") t_safe(); else if (sc == "fuzz") t_fuzz(seed); else { puts("немає сценарію"); return 2; }
  if (bad) { printf("✗ %s %d: %d\n", sc.c_str(), seed, bad); return 1; }
  if (V || seed <= 1) printf("✓ %s\n", sc.c_str());
  return 0;
}
