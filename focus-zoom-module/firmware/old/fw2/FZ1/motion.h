#pragma once
// Шаги и движение двух осей. Timer1 (20 кГц) — накопители скорости (DDA): переполнение — шаг. TMC2209 шагает
// по обоим фронтам STEP (dedge), поэтому один шаг = одно переключение вывода, без выдержки импульса.
// Раз в 1 мс loop() вызывает motionUpdate(): скорость к цели с разгоном/торможением, пределы, «мёртвая рука».
#include "config.h"

enum : uint8_t { SRC_NONE, SRC_LOCAL, SRC_RADIO, SRC_CONSOLE };

void motionBegin();                          // после загрузки настроек (положения берутся из cfg.pos)
void motionUpdate();                         // каждую 1 мс
void motionReady(uint8_t ax, bool ready);    // драйвер готов (есть питание и связь) — иначе команды не выполняются
bool motionIsReady(uint8_t ax);
int32_t motionPos(uint8_t ax);               // микрошаги
uint16_t motionPos10k(uint8_t ax);           // 0..10000 между пределами; 0xFFFF — пределов нет
bool motionMoving(uint8_t ax);
void motionSpeed(uint8_t ax, int8_t pct, uint8_t src);              // −100..100 % наибольшей; 0 — плавно стоп
void motionJog(uint8_t ax, int32_t delta);                          // ручка: сдвинуть цель на delta микрошагов
bool motionGoto(uint8_t ax, uint16_t p10k, uint8_t speedPct, uint8_t src);   // в точку (нужны пределы)
void motionStop(uint8_t ax);                 // плавно
void motionHalt(uint8_t ax);                 // сразу (пропало питание)
void motionFree(uint8_t ax, bool free);      // без пределов — пока их задают
void motionApplyDir();                       // после смены направления в настройках
bool motionLocal(uint8_t ax);                // ручку крутили меньше 1 с назад (мост в это время не перебивает)
int16_t encTake();                           // щелчки ручки с прошлого вызова
extern volatile uint16_t g_motionStarts;     // растёт при каждом старте из покоя
