#pragma once
#include <Arduino.h>
#include <math.h>

enum class BleState : uint8_t {
  Idle,
  Scanning,
  Connecting,
  WaitingPin,
  Pairing,
  Connected,
};

// Текущее состояние камеры (обновляется по уведомлениям от камеры
// и оптимистично при отправке команд).
struct CameraState {
  volatile BleState ble = BleState::Idle;
  volatile bool recording = false;          // «пише» — за останньою командою REC/STOP (звідки завгодно) або повідомленням камери
  volatile uint32_t recSince = 0;           // millis() початку запису — спільний таймер для екрана й клієнтів
  volatile int32_t iso = -1;
  volatile int32_t shutterAngleX100 = -1;   // 18000 = 180.0°
  volatile int32_t shutterSpeed = -1;       // 50 = 1/50
  volatile int16_t wbKelvin = -1;
  volatile int16_t wbTint = 0;
  volatile float apertureAV = NAN;          // f-число = 2^(AV/2)
  volatile float apertureNorm = NAN;        // 0..1
  volatile float focusNorm = NAN;           // 0..1
  volatile int8_t gainDb = INT8_MIN;
  char cameraName[32] = "";
  char lastError[48] = "";
};

// Bluetooth-скан камери ламає великі передачі по Wi-Fi (спільне радіо ESP32; перевірено 30.11: зі сканом сторінка 51 КБ
// вантажилась 2–4 с і застрягала, без скану — 0,8–1,1 с). Тому: поки міст шле щось велике — не скануємо (g_httpBusyUntil),
// а велика передача чекає, поки скінчиться поточний скан (g_bleScanning).
extern volatile uint32_t g_httpBusyUntil;
extern volatile bool g_bleScanning;

// Pocket 4K по Bluetooth повідомляє старт запису не завжди, а зупинку — ніколи. Тому «пише / не пише» міст веде сам:
// за командами REC/STOP з екрана, веба й програм (і за повідомленням камери, коли воно є).
extern CameraState g_cam;
inline void camSetRecording(bool on) {
  if (on && !g_cam.recording) g_cam.recSince = millis();
  g_cam.recording = on;
}

inline float apertureFNumber() {
  float av = g_cam.apertureAV;
  return isnan(av) ? NAN : powf(2.0f, av / 2.0f);
}
