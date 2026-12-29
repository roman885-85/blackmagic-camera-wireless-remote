; Пробна програма для стенда резидента. MODE: 0 — справна (скидає лічильник через 10 с), 1 — зависає, 2 — через 1 с просить оновлення,
; 3 — стара радіоадреса, лише мітка. MARK — байт, який вона кладе в GPIOR1 (видно, яка саме програма працює).
#include <avr/io.h>
#include "../common/fz1.h"
#ifndef MARK
#define MARK 1
#endif
#ifndef MODE
#define MODE 0
#endif
#define IO _SFR_IO_ADDR
  .section .text
  .org 0
  .ascii "FZ1A"
  .word 0, 0
  .byte 1, HW_ID, RES_API, MARK
  .ascii "9.9.9"
  .space 7
  .ascii "28.12.26"
slots:
  jmp start
  .rept 11
  reti
  nop
  .endr
start:
  ldi r24, MARK
  out IO(GPIOR1), r24
  ldi r24, 5
  sts TCCR1B, r24               ; 31,25 кГц
  clr r20                       ; секунди
1:
#if MODE == 1
  rjmp 1b
#endif
  wdr
  lds r24, TCNT1L
  lds r25, TCNT1H
  cpi r25, hi8(31250)
  brlo 1b
  sts TCNT1H, r1
  sts TCNT1L, r1
  inc r20
#if MODE == 2
  cpi r20, 1
  brne 1b
  ldi r24, 1
  jmp 0x80
#endif
  cpi r20, 5
  brne 1b
  sts RAM_NOTE, r1              ; «я працюю»
  rjmp 1b
  .rept PAD
  .word 0x1234 + (. - slots)
  .endr
