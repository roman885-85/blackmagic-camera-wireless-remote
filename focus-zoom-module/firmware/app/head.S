; FZ-1 — початок програми: заголовок (common/fz1.h: Hdr), гнізда переривань, старт. CRC і розмір вписує tools/mkimg.py.
#include <avr/io.h>
#include "../common/fz1.h"
  .section .vectors, "ax", @progbits
  .global __vectors
__vectors:
  .ascii "FZ1A"
  .word 0, 0
  .byte 1, HW_ID, RES_API, 3
1:.ascii FZ_VERSION
  .space 12 - (. - 1b)
  .ascii FZ_DATE
.macro SLOT f                   ; справжній jmp: лінкер (-mrelax) не вкоротить і не посуне сусідні гнізда
  .word 0x940C, pm(\f)
.endm
  SLOT  __init                  ; 0 — старт
  SLOT  step_isr                ; 1 — TIMER1_COMPA
  SLOT  uart_isr                ; 2 — USART_RX
  .rept 9
  reti
  nop
  .endr

  .section .init0, "ax", @progbits
  .weak __init
__init:
  cli
  clr   r1
  out   _SFR_IO_ADDR(SREG), r1
  ldi   r28, lo8(RAM_NOTE - 1)
  ldi   r29, hi8(RAM_NOTE - 1)
  out   _SFR_IO_ADDR(SPH), r29
  out   _SFR_IO_ADDR(SPL), r28
  .section .init9, "ax", @progbits   ; між ними libgcc: .data і .bss
  call  main
9:rjmp  9b
  .global __do_copy_data
  .global __do_clear_bss
