#pragma once
// Подмена Arduino для проверки motion.cpp на компьютере (test/run.sh): регистры — обычные переменные, время — своё.
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#define PROGMEM
#define pgm_read_byte(p) (*(const uint8_t*)(p))
#define _BV(b) (1u << (b))
#define ISR(v) void v(void)
#define F_CPU 32000000UL
#define WGM12 3
#define CS10 0
#define OCIE1A 1
#define OUTPUT 1
#define INPUT 0
#define INPUT_PULLUP 2
#define LOW 0
#define HIGH 1
#define A0 14
#define A1 15
#define A2 16
#define A3 17
#define A6 20
#define A7 21
extern uint8_t PORTD, PIND, TCCR1A, TCCR1B, TIMSK1;
extern uint16_t OCR1A, TCNT1;
inline void pinMode(uint8_t, uint8_t) {}
uint32_t millis();
uint32_t micros();
inline void cli() {}
inline void sei() {}
