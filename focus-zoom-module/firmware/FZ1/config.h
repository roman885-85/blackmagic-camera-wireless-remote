#pragma once
// FZ-1 — блок управления приводом фокуса и зума. Плата Nano LGT8F328P (внутренний генератор 32 МГц).
// Выводы — по листу пайки docs/board.png.
#include <Arduino.h>

#define FZ_FW 2                  // версия прошивки (уходит мосту в ответе); 1 — 08.12.2026, меню на русском; 2 — 25.12.2026, украинский и английский

#define P_ENC_A   2              // энкодер EC11 (PD2/PD3 — читаются прямо из PIND в прерывании)
#define P_ENC_B   3
#define P_STEP_F  4              // PD4 — STEP фокуса
#define P_DIR_F   5              // PD5 — DIR фокуса
#define P_STEP_Z  6              // PD6 — STEP зума
#define P_DIR_Z   7              // PD7 — DIR зума
#define P_EN      8              // EN обоих TMC2209: LOW — включены (R3 10 кОм к +5 В: без прошивки выключены)
#define P_CE      9              // nRF24
#define P_CSN     10
#define P_ENC_SW  A0             // кнопка ручки
#define P_TMC_TX  A1             // UART драйверов: через R5 1 кОм на PDN_UART
#define P_TMC_RX  A2             //                напрямую с PDN_UART
#define P_BACK    A3             // НАЗАД
#define P_VIN     A6             // питание моторов через делитель 47k / 10k
#define P_OK      A7             // ОК (+ R4 10 кОм к +5 В)

enum : uint8_t { AX_Z = 0, AX_F = 1 };   // оси: 0 — зум, 1 — фокус

#define TICK_HZ         20000UL  // такт шагов (Timer1)
#define USTEP           8        // микрошаг TMC2209 (MRES 1/8, внутри — интерполяция до 1/256)
#define ENC_PER_DETENT  4        // переходов квадратуры на один щелчок EC11
