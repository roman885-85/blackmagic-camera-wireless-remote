#pragma once
#include <Arduino.h>

// Высокоуровневые команды. Все возвращают false, если камера не подключена.
bool camRecord(bool on);
bool camRecordToggle();

bool camSetIso(int32_t iso);
bool camIsoStep(int dir);

bool camSetShutterAngle(float degrees);
bool camSetShutterSpeed(int32_t denominator);
bool camShutterStep(int dir);

bool camSetWhiteBalance(int16_t kelvin, int16_t tint);
bool camWbStep(int dir);
bool camTintStep(int dir);
bool camAutoWhiteBalance();

bool camSetIrisNorm(float norm);
bool camSetIrisF(float fNumber);
bool camIrisStep(int dir);   // +1 = закрыть на 1/3 ступени, -1 = открыть
bool camAutoIris();

bool camSetFocus(float norm);
bool camFocusStep(float delta);
bool camAutoFocus();

bool camSetGain(int8_t db);

bool camSetZoomSpeed(float speed);   // непрерывный зум: -1 шире … 0 стоп … +1 ближе (параметр 0.9)
