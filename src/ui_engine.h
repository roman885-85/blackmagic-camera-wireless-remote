#pragma once
// Движок дисплея (по образцу components/pui панели Home Assistant, без LVGL):
//  * отдельная задача рисует сцену ПОЛОСАМИ по 16 строк в буфер в ОЗУ (у этой платы нет PSRAM — целого кадра не держим);
//  * у каждой плитки 32×16 считается отпечаток; на экран уходят только изменившиеся плитки, соседние — одним прямоугольником;
//  * вывод — DMA (TFT_eSPI::pushImageDMA), пока идёт передача, рисуется следующая полоса (два буфера пересылки);
//  * сцена — «немедленный режим»: функция рисует ВЕСЬ экран на каждой полосе, поэтому переходы (сдвиг страниц), анимации
//    и всплывающие окна не требуют ни копий кадра, ни перерисовки «под окном»;
//  * когда ничего не движется, кадры считаются редко (≈8 раз в секунду) и на шину не уходит ни байта.
#include <Arduino.h>
#include <TFT_eSPI.h>

namespace ui {

constexpr int W = 320, H = 240, STRIP_H = 16, TILE_W = 32;
constexpr int STRIPS = H / STRIP_H, TILES = W / TILE_W;

// Холст — одна полоса экрана. Все координаты — экранные (0..319, 0..239) плюс смещение (ox, oy) для сдвигов страниц;
// то, что не пересекает полосу, отбрасывается сразу.
class Canvas {
 public:
  Canvas(TFT_eSprite* base, TFT_eSprite* layer, int y0) : s_(base), base_(base), layer_(layer), y0_(y0) {}
  // Слой для плавных переходов: всё, что нарисовано между layerBegin() и layerBlend(a), смешивается с основой
  // с прозрачностью a (0 — только основа, 32 — только слой). Так страницы «перетекают» без большого сдвига — без
  // перекоса картинки (кадр уходит на экран полосами ~30 мс, быстрый сдвиг при этом скашивается по диагонали).
  bool hasLayer() const { return layer_ != nullptr; }   // другого шару може не бути (пам’ять) — тоді без перетікання
  void layerBegin();
  void layerBlend(uint8_t a32);
  void offset(int ox, int oy) { ox_ = ox; oy_ = oy; }
  int ox() const { return ox_; }
  int oy() const { return oy_; }
  int y0() const { return y0_; }
  bool visible(int y, int h) const { y += oy_; return y < y0_ + STRIP_H && y + h > y0_; }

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
  // Горизонтальное окно для текста (экранные x, без учёта смещения страницы) — для бегущей строки
  void clipX(int x0, int x1) { cx0_ = x0; cx1_ = x1; }
  void noClip() { cx0_ = -32768; cx1_ = 32767; }

 private:
  TFT_eSprite *s_, *base_, *layer_;
  int y0_, ox_ = 0, oy_ = 0, cx0_ = -32768, cx1_ = 32767;
};

typedef void (*RenderFn)(Canvas& cv);     // нарисовать весь экран (будет вызвана для каждой из 15 полос)
typedef uint32_t (*TickFn)(uint32_t nowMs);   // касания и анимации; возвращает нужный период кадров, мс (28 — движение, 66 — фоновая анимация, 120 — покой)

void begin(RenderFn render, TickFn tick, uint8_t brightness, bool invert, bool flip);
void requestFrame();                      // перерисовать как можно скорее
void wantLayer();                     // сцені потрібен другий шар (перехід); без запитів 1 с він звільняється
void setBrightness(uint8_t v);            // 0..255 (ШИМ подсветки)
uint8_t brightness();
void setInvert(bool on);
void setFlip(bool on);                    // поворот экрана на 180°
bool flipped();

// Диагностика
struct Stats { float fps; uint32_t frames, tilesSent, tilesTotal, renderUs, lastFrameUs; };
Stats stats();

// Снимок экрана для /api/screen: программный (сцена, как она должна выглядеть) или с самой матрицы (RAMRD — проверка
// вывода и DMA). Полосы отдаются в sink по очереди; swapped — байты пикселя переставлены (порядок шины экрана).
// На время снимка кадры приостанавливаются.
typedef void (*StripSink)(const uint16_t* px, int y, int h, bool swapped, void* ctx);
bool capture(bool real, StripSink sink, void* ctx);

}  // namespace ui
