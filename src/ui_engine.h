#pragma once
// Движок дисплея (по образцу components/pui панели Home Assistant, без LVGL):
//  * отдельная задача рисует сцену ПОЛОСАМИ по 16 строк в буфер в ОЗУ (у этой платы нет PSRAM — целого кадра не держим);
//  * у каждой плитки 32×16 считается отпечаток; на экран уходят только изменившиеся плитки, соседние — одним прямоугольником;
//  * вывод — DMA (TFT_eSPI::pushImageDMA), пока идёт передача, рисуется следующая полоса (два буфера пересылки);
//  * сцена — «немедленный режим»: функция рисует ВЕСЬ экран на каждой полосе, поэтому всплывающие окна не требуют
//    ни копий кадра, ни перерисовки «под окном»;
//  * когда ничего не движется, кадры считаются редко (≈8 раз в секунду) и на шину не уходит ни байта;
//  * зміна сторінки (slide) — апаратна прокрутка самої панелі: картинку зсуває контролер ILI9341, а міст домальовує лише
//    стовпчики, що відкрилися. Раніше кожен кадр переходу передавав увесь екран (≥ 31 мс лише по шині, 28.12.2026).
#include <Arduino.h>
#include <TFT_eSPI.h>

namespace ui {

constexpr int W = 320, H = 240, STRIP_H = 16, TILE_W = 32;
constexpr int STRIPS = H / STRIP_H, TILES = W / TILE_W;

// Холст — прямоугольный кусок экрана: полоса 320×16 обычного кадра или столбик на всю высоту (переход). Все координаты —
// экранные (0..319, 0..239); то, что не пересекает кусок, отбрасывается сразу.
class Canvas {
 public:
  Canvas(TFT_eSprite* s, int x0, int y0, int w, int h) : s_(s), x0_(x0), y0_(y0), w_(w), h_(h) {}
  bool visible(int y, int h) const { return y < y0_ + h_ && y + h > y0_; }
  bool visible(int x, int y, int w, int h) const { return visible(y, h) && x < x0_ + w_ && x + w > x0_; }

  void fill(uint16_t c) { s_->fillSprite(c); }
  void rect(int x, int y, int w, int h, uint16_t c);
  void round(int x, int y, int w, int h, int r, uint16_t c);
  void roundLine(int x, int y, int w, int h, int r, uint16_t c);
  void hline(int x, int y, int w, uint16_t c);
  void vline(int x, int y, int h, uint16_t c);
  void line(int x0, int y0, int x1, int y1, uint16_t c);
  void disc(int x, int y, int r, uint16_t c);
  void discAA(int x, int y, int r, uint16_t c, uint16_t bg);   // со сглаженным краем (на фоне bg)
  // Круг з дробовими центром і радіусом, згладжений, змішується з тим, що вже намальовано (alpha 0..1):
  // анімації ростуть і рухаються плавно, без стрибків по цілому пікселю
  void discF(float x, float y, float r, uint16_t c, float alpha = 1.0f);
  // Згладжена лінія товщиною w із круглими кінцями (дробові координати) — для значків (стрілка «назад» тощо)
  void lineF(float x0, float y0, float x1, float y1, float w, uint16_t c);
  void ring(int x, int y, int r, uint16_t c);
  // Текст UTF-8 (латиница + украинская кириллица), сглаженный, шрифты ui_fonts.h: font 2 — мелкий (15 px), 4 — крупный (24 px).
  // datum — как у TFT_eSPI (TL_DATUM, MC_DATUM…); фон прозрачный
  void text(const char* t, int x, int y, uint8_t font, uint16_t fg, uint8_t datum = TL_DATUM);
  // Те саме з дробовим зсувом вправо на sub/16 пікселя (плавна бегуча строка без ривків по 1–2 px)
  void textSub(const char* t, int x, int sub, int y, uint8_t font, uint16_t fg, uint8_t datum = TL_DATUM, int suby = 0);   // suby — зсув униз на suby/16 px
  void text(const String& t, int x, int y, uint8_t font, uint16_t fg, uint8_t datum = TL_DATUM) { text(t.c_str(), x, y, font, fg, datum); }
  int textW(const char* t, uint8_t font) { return textWidth(t, font); }
  static int textWidth(const char* t, uint8_t font);
  static int fontH(uint8_t font);
  // Горизонтальное окно для текста (экранные x) — для бегущей строки
  void clipX(int x0, int x1) { cx0_ = x0; cx1_ = x1; }
  void noClip() { cx0_ = -32768; cx1_ = 32767; }

 private:
  TFT_eSprite* s_;
  int x0_, y0_, w_, h_, cx0_ = -32768, cx1_ = 32767;
};

typedef void (*RenderFn)(Canvas& cv);     // нарисовать весь экран (вызывается для каждой полосы или столбика); время — frameMs()
typedef uint32_t (*TickFn)(uint32_t nowMs);   // касания и анимации; возвращает нужный период кадров, мс (28 — движение, 66 — фоновая анимация, 120 — покой)

void begin(RenderFn render, TickFn tick, uint8_t brightness, bool invert, bool flip);
void requestFrame();                      // перерисовать как можно скорее
uint32_t frameMs();                       // час кадру: один для всіх його смуг; на час переходу «застигає»
// Перейти на нову сторінку: сцена вже описує нову, на екрані ще стара. dir > 0 — нова заходить справа, < 0 — зліва.
// touched — чи торкаються панелі зараз: новий дотик посеред переходу прискорює його, щоб не загубити натискання.
void slide(int dir, bool (*touched)());
void setBrightness(uint8_t v);            // 0..255 (ШИМ подсветки)
uint8_t brightness();
void setInvert(bool on);
void setFlip(bool on);                    // поворот экрана на 180°
bool flipped();

// Диагностика
struct Stats {
  float fps; uint32_t frames, tilesSent, tilesTotal, renderUs, lastFrameUs;
  bool read; uint32_t checks, wrong, redraws, inits;         // пам’ять панелі: чи читається; перевірок, хибних; екран наново; ініціалізацій понад першу
  uint32_t slides, slideFrames, slideUs, slideLate, slideGapUs;   // переходів; в останньому: кадрів, тривалість, пропущено кадрів, найбільша пауза
};
Stats stats();

// Снимок экрана для /api/screen: программный (сцена, как она должна выглядеть) или с самой матрицы (RAMRD — проверка
// вывода и DMA). Полосы отдаются в sink по очереди; swapped — байты пикселя переставлены (порядок шины экрана).
// На время снимка кадры приостанавливаются.
typedef void (*StripSink)(const uint16_t* px, int y, int h, bool swapped, void* ctx);
bool capture(bool real, StripSink sink, void* ctx);

}  // namespace ui
