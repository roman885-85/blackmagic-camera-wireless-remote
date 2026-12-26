#include "camera_control.h"
#include "camera_models.h"

#include "camera_ble.h"

static const int32_t ANGLE_LIST[] = {1125, 1500, 2250, 3000, 4500, 6000, 7200, 9000, 12000, 14400,
                                     17280, 18000, 21600, 27000, 32400, 36000};  // x100
static const int32_t SPEED_LIST[] = {24, 25, 30, 33, 40, 48, 50, 60, 100, 120, 125, 160, 200,
                                     250, 500, 1000, 2000};

template <size_t N>
static int32_t stepList(const int32_t (&list)[N], int32_t cur, int dir) {
  if (dir > 0) {
    for (size_t i = 0; i < N; i++) if (list[i] > cur) return list[i];
    return list[N - 1];
  }
  for (size_t i = N; i-- > 0;) if (list[i] < cur) return list[i];
  return list[0];
}

bool camRecord(bool on) {
  if (!cameraSend(bmd::record(on))) return false;
  camSetRecording(on);
  return true;
}
bool camRecordToggle() { return camRecord(!g_cam.recording); }

bool camSetIso(int32_t iso) {
  if (!cameraSend(bmd::iso(iso))) return false;
  g_cam.iso = iso;
  return true;
}
bool camIsoStep(int dir) {
  if (g_cam.iso <= 0) return false;   // текущее значение ещё не пришло с камеры — шаг «вслепую» не делаем
  // крок — за списком ISO моделі (camera_models.cpp; Pocket 4K — 100…25 600 кроком 1/3)
  int32_t list[25]; const int n = camIsoList(list, 25);
  if (!n) return false;
  const int32_t cur = g_cam.iso;
  int32_t v = dir > 0 ? list[n - 1] : list[0];
  if (dir > 0) { for (int i = 0; i < n; i++) if (list[i] > cur) { v = list[i]; break; } }
  else { for (int i = n - 1; i >= 0; i--) if (list[i] < cur) { v = list[i]; break; } }
  return camSetIso(v);
}

bool camSetShutterAngle(float degrees) {
  int32_t v = lroundf(degrees * 100.0f);
  if (!cameraSend(bmd::shutterAngle(v))) return false;
  g_cam.shutterAngleX100 = v;
  g_cam.shutterSpeed = -1;
  return true;
}
bool camSetShutterSpeed(int32_t den) {
  if (!cameraSend(bmd::shutterSpeed(den))) return false;
  g_cam.shutterSpeed = den;
  g_cam.shutterAngleX100 = -1;
  return true;
}
bool camShutterStep(int dir) {
  // Если камера в режиме выдержки — шагаем по выдержке (короче = "+"), иначе по углу
  if (g_cam.shutterSpeed > 0) return camSetShutterSpeed(stepList(SPEED_LIST, g_cam.shutterSpeed, dir));
  if (g_cam.shutterAngleX100 <= 0) return false;
  const int32_t cur = g_cam.shutterAngleX100;
  return camSetShutterAngle(stepList(ANGLE_LIST, cur, dir) / 100.0f);
}

bool camSetWhiteBalance(int16_t kelvin, int16_t tint) {
  kelvin = constrain(kelvin, 2500, 10000);
  tint = constrain(tint, -50, 50);
  if (!cameraSend(bmd::whiteBalance(kelvin, tint))) return false;
  g_cam.wbKelvin = kelvin;
  g_cam.wbTint = tint;
  return true;
}
bool camWbStep(int dir) {
  if (g_cam.wbKelvin <= 0) return false;
  int16_t k = g_cam.wbKelvin;
  // Шаг 100 K к ближайшей «круглой» отметке в нужную сторону (3150 -> 3200 / 3100, 3200 -> 3300 / 3100)
  k = dir > 0 ? (k / 100 + 1) * 100 : ((k + 99) / 100 - 1) * 100;
  return camSetWhiteBalance(k, g_cam.wbTint);
}
bool camTintStep(int dir) {
  if (g_cam.wbKelvin <= 0) return false;
  const int16_t k = g_cam.wbKelvin;
  return camSetWhiteBalance(k, g_cam.wbTint + dir);
}
bool camAutoWhiteBalance() { return cameraSend(bmd::autoWhiteBalance()); }

bool camSetIrisNorm(float norm) {
  norm = constrain(norm, 0.0f, 1.0f);
  if (!cameraSend(bmd::apertureNorm(norm))) return false;
  g_cam.apertureNorm = norm;
  return true;
}
bool camSetIrisF(float f) {
  if (f < 0.7f) f = 0.7f;
  float av = 2.0f * log2f(f);
  av = constrain(av, 0.0f, 16.0f);
  if (!cameraSend(bmd::apertureAV(av))) return false;
  g_cam.apertureAV = av;
  return true;
}
bool camIrisStep(int dir) {
  // Спершу нормована 0.3: частина об’єктивів f-число (0.2) ігнорує (LUMIX 35-100 на Pocket 4K, 01.12.2026). Об’єктив
  // ходить щаблями й не рушає, якщо ціль ближча за ~0,06 до його положення, — тож крок 0,08 (≈1/3 ступеня).
  if (!isnan(g_cam.apertureNorm)) return camSetIrisNorm(g_cam.apertureNorm + dir * 0.08f);
  float av = g_cam.apertureAV;
  if (isnan(av)) return false;
  av = roundf(av * 3.0f) / 3.0f + dir / 3.0f;            // крок 1/3 ступеня по сітці третин
  av = constrain(av, 0.0f, 16.0f);
  if (!cameraSend(bmd::apertureAV(av))) return false;
  g_cam.apertureAV = av;
  return true;
}
bool camAutoIris() { return cameraSend(bmd::autoAperture()); }

bool camSetFocus(float norm) {
  norm = constrain(norm, 0.0f, 1.0f);
  if (!cameraSend(bmd::focus(norm))) return false;
  g_cam.focusNorm = norm;
  return true;
}
bool camFocusStep(float delta) {
  // Pocket 4K положення фокуса не повідомляє — тоді крок відносний (операція «прибавити»): камера зсуває фокус від
  // поточного сама, нічого не вгадуємо (перевірено 30.11: +0,05 → дистанція 183 → 195 мм, −0,05 → назад).
  if (isnan(g_cam.focusNorm)) return cameraSend(bmd::fixed16(0, 0, delta, bmd::OFFSET));
  return camSetFocus(g_cam.focusNorm + delta);
}
bool camAutoFocus() { return cameraSend(bmd::autoFocus()); }

bool camSetGain(int8_t db) {
  if (!cameraSend(bmd::gainDb(db))) return false;
  g_cam.gainDb = db;
  return true;
}

bool camSetZoomSpeed(float speed) {
  speed = constrain(speed, -1.0f, 1.0f);
  return cameraSend(bmd::fixed16(0, 9, speed));
}
