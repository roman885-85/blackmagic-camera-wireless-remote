#pragma once
// Экран 1,3" SH1106 128×64 (I2C) — только текст: 8 строк по 21 знаку (5×7 + промежуток), полоса положения.
// Буфера кадра нет (1 КБ не влезает в 2 КБ ОЗУ): строка рисуется прямо в экран.
#include <Arduino.h>

#define G_CUR 85                 // ►
#define G_LEFT 86                // ◄
#define G_DOT 87                 // ●

bool oledBegin(uint8_t contrast, bool flip);   // true — экран ответил (0x3C или 0x3D)
bool oledOk();
void oledContrast(uint8_t level);              // 1..10
void oledText(uint8_t page, const uint8_t* g); // 21 номер знака; бит 7 — знак инверсный
void oledBar(uint8_t page, uint16_t v10k);     // полоса 0..10000; 0xFFFF — пустая рамка
uint8_t glyphOf(uint8_t c);                    // CP1251 → номер знака (латиница, цифры, кириллица)
