// Все экраны блока текстом — настоящий код ui.cpp и oled.cpp на компьютере, без платы: ./test/ui.sh
// Проверяет, что каждый знак есть в шрифте и надписи не налезают друг на друга и не обрезаются.
#include <stdio.h>
#include <string>
#include <vector>
#include <Arduino.h>
#define PSTR(s) (s)
typedef const char* PGM_P;
#define pgm_read_word(p) (*(p))
#define strcpy_P strcpy
#define strcat_P strcat
#define strlen_P strlen
#define constrain(x, a, b) ((x) < (a) ? (a) : (x) > (b) ? (b) : (x))
template <class A, class B> static A min(A a, B b) { return a < (A)b ? a : (A)b; }
template <class A, class B> static A max(A a, B b) { return a > (A)b ? a : (A)b; }
static char* itoa(long v, char* b, int) { sprintf(b, "%ld", v); return b; }
static char* ltoa(long v, char* b, int) { sprintf(b, "%ld", v); return b; }
static char* ultoa(unsigned long v, char* b, int) { sprintf(b, "%lu", v); return b; }
static int digitalRead(int) { return HIGH; }
static int analogRead(int) { return 4095; }
#include "../FZ1/store.h"
#include "../FZ1/motion.h"
#include "../FZ1/oled.h"
#include "../FZ1/radio.h"
#include "../FZ1/tmc.h"

uint8_t PORTD, PIND, TCCR1A, TCCR1B, TIMSK1; uint16_t OCR1A, TCNT1;
static uint32_t T = 100000; uint32_t millis() { return T; } uint32_t micros() { return T * 1000; }
Cfg cfg; void storeSave() {} void storeDefaults() {}
uint16_t g_vinMv = 12100; bool g_vinOk = true, g_posTrusted = true; uint8_t g_tmcOk = 3; void applyCurrents() {}
bool g_radioPresent = true; uint32_t g_radioLastRx = T, g_radioRx = 1284; uint16_t g_radioBad; uint8_t g_radioProto = 2; bool radioBegin() { return true; }
static int32_t P[2] = {0, 0}; static uint16_t PC[2] = {1800, 4250}; static bool MV[2], RDY = true;
int32_t motionPos(uint8_t a) { return P[a]; } uint16_t motionPos10k(uint8_t a) { return PC[a]; } bool motionMoving(uint8_t a) { return MV[a]; }
bool motionIsReady(uint8_t) { return RDY; } void motionJog(uint8_t, int32_t) {} void motionStop(uint8_t) {} void motionFree(uint8_t, bool) {} void motionApplyDir() {} int16_t encTake() { return 0; }
bool oledBegin(uint8_t, bool) { return true; } bool oledOk() { return true; } void oledContrast(uint8_t) {} void oledText(uint8_t, const uint8_t*) {} void oledBar(uint8_t, uint16_t) {}
#include "glyphs.inc"            // glyphOf() и CYR из oled.cpp — вырезает ui.sh
static int bad = 0;
#include "ui_1251.cpp"           // ui.cpp в кодировке прошивки — делает ui.sh

static const char* CY[] = {"Б","Г","Д","Ж","З","И","Й","Л","П","У","Ф","Ц","Ч","Ш","Щ","Ъ","Ы","Ь","Э","Ю","Я","►","◄","●","Є","Ї"};
static std::string ch(uint8_t g) { g &= 0x7F; if (g < 64) return std::string(1, (char)(g + 0x20)); return CY[g - 64]; }
static void show(const char* name) {
  draw(); printf("--- %s\n", name);
  for (uint8_t r = 0; r < 8; r++) {
    std::string s; bool inv = false;
    if (K[r]) { char b[40]; sprintf(b, "[смужка / bar %u]", V[r]); s = b; }
    else for (uint8_t c = 0; c < 21; c++) { if ((L[r][c] & 0x7F) == 31) bad++; if (L[r][c] & 0x80) inv = true; s += ch(L[r][c]); }
    printf("|%s|%s\n", s.c_str(), inv ? " інв" : "");
  }
}
static void all();
int main() { for (int l = 0; l < 2; l++) { printf("\n======== мова / language %d\n", l); cfg = Cfg(); cfg.lang = (uint8_t)l; all(); } printf(bad ? "ПОГАНО / bad: %d\n" : "Усі знаки є, написи не торкаються / all glyphs exist, no labels touch\n", bad); return bad ? 1 : 0; }
static void all() {
  s_scr = S_MAIN; s_sel = AX_F; s_item = s_top = s_limStep = 0; s_limAx = AX_F; P[0] = P[1] = 0; PC[0] = 1800; PC[1] = 4250; g_radioPresent = true; g_tmcOk = 3; g_vinMv = 12100; g_radioRx = 1284;
  cfg.knob = 1; for (int i = 0; i < 2; i++) { cfg.ax[i].vmax = 500; cfg.ax[i].cs = 3; cfg.ax[i].cal = 1; } cfg.accel = 1500; cfg.ch = 10; cfg.rate = 2; cfg.contrast = 7;
  const uint8_t A[5] = {0x42, 0x5A, 0x4F, 0x4F, 0x4D}; memcpy(cfg.addr, A, 5);
  show("головний / main"); s_sel = AX_Z; MV[0] = true; PC[0] = 6370; cfg.knob = 2; show("зум їде / zoom moving"); MV[0] = false; s_sel = AX_F; cfg.knob = 0; PC[0] = 10000; show("дрібний крок, 100 % / fine step");
  PC[0] = PC[1] = 0xFFFF; cfg.knob = 1; show("межі не задано / limits not set"); P[0] = -123456 * 8; P[1] = 98765 * 8; show("межі не задано, далеко / not set, far");
  g_radioPresent = false; show("немає радіо / no radio"); g_vinOk = false; g_vinMv = 0; show("від USB / from USB"); g_radioPresent = true; g_vinOk = true; g_vinMv = 12100; PC[0] = 1800; PC[1] = 4250;
  for (int t = 0; t < 3; t++) { g_tmcOk = (uint8_t)t; char b[40]; sprintf(b, "драйвери / drivers %d", t); show(b); } g_tmcOk = 3;
  g_posTrusted = false; show("перевірте позицію / check position"); g_posTrusted = true; cfg.lock = 1; show("пульт вимкнено / remote off"); cfg.lock = 0;
  const char* M[] = {t_stop, t_lockOn, t_lockOff, t_saved, t_near, t_reset, t_posok}; for (const char* m : M) { msg(m); draw(); printf("повідомлення / message |"); for (int c = 0; c < 21; c++) { if (L[6][c] == 31) bad++; printf("%s", ch(L[6][c]).c_str()); } printf("|\n"); } s_msg = nullptr;
  s_scr = S_MENU; s_item = 0; show("меню / menu 1"); s_item = 11; s_top = 5; show("меню / menu 2"); s_item = 19; show("меню / menu 3");
  for (int i = 0; i < 2; i++) { cfg.ax[i].inv = 1; cfg.ax[i].vmax = 1500; cfg.ax[i].cs = 15; } cfg.accel = 5000; cfg.encInv = 1; cfg.ch = 125; cfg.contrast = 10; cfg.flip = 1; cfg.knob = 1; s_item = 0; show("меню 1, наибольшие"); s_item = 12; show("меню 2, наибольшие"); s_item = 14; show("меню 3, наибольшие");
  // надпись и значение не должны соприкасаться
  for (uint8_t it = 0; it < NITEMS; it++) { if (getVal(it) < 0) continue; int16_t lo, hi, st; range(it, lo, hi, st); for (int32_t v = lo; v <= hi; v += st) { char b[24]; fmtVal(it, (int16_t)v, b); if (glen(MENU[it], true) + 1 + glen(b, false) > 21) { printf("ТЕСНО: пункт %d, значение %d\n", it, (int)v); bad++; } } }
  P[1] = -312 * 8; s_scr = S_LIMITS; show("межі / limits 1"); s_limStep = 1; s_limAx = AX_Z; P[0] = 2874 * 8; show("межі / limits 2"); RDY = false; g_vinOk = false; show("межі, немає живлення / limits, no power"); g_vinOk = true; RDY = true;
  s_scr = S_INFO; cfg.ch = 10; show("інфо / info"); cfg.ch = 125; g_vinMv = 0; g_tmcOk = 0; g_radioRx = 4294967295u; show("інфо, найбільше / info, longest"); g_radioPresent = false; show("інфо, немає радіо / info, no radio"); s_scr = S_RESET; show("скидання / reset");
  clr(); uiBegin(); printf("--- заставка / splash\n"); for (int r = 0; r < 8; r++) { printf("|"); for (int c = 0; c < 21; c++) { if ((L[r][c] & 0x7F) == 31) bad++; printf("%s", ch(L[r][c]).c_str()); } printf("|\n"); }
}
