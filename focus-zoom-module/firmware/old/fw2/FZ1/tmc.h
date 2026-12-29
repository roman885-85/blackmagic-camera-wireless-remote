#pragma once
// Два TMC2209 на одном однопроводном UART (PDN_UART): зум — адрес 1 (MS1 к +5 В), фокус — адрес 0.
// Без питания моторов (VM) драйверы не отвечают. Обмен — программным UART, он на время байта запрещает
// прерывания: настраивать только когда оси стоят.
#include "config.h"

extern uint8_t g_tmcOk;                      // бит 0 — зум ответил и настроен, бит 1 — фокус
void tmcBegin();
bool tmcInit(uint8_t ax);                    // настроить драйвер оси; true — все записи приняты
bool tmcCheck(uint8_t ax);                   // жив и не перезапускался (иначе — настроить заново)
void tmcCurrent(uint8_t ax);                 // ток из cfg
bool tmcRead(uint8_t ax, uint8_t reg, uint32_t& v);
