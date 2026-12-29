; FZ-1 — такт кроків 40 кГц (Timer1), ручка (2 кГц) і мілісекунди. Програма розрахована на 800 тактів між перериваннями;
; звичайний такт — ≈60. Кожна вісь — 48-бітове місце (pos:frac), до якого щотакту додається швидкість зі знаком; змінилося ціле
; число мікрокроків — перемикається STEP (TMC2209 крокує за обома фронтами: dedge). DIR ставить motionTick разом зі швидкістю.
#include <avr/io.h>
#define IO(r) _SFR_IO_ADDR(r)
#define DIV 40

  .section .bss
  .global g_dda
g_dda: .space 18                ; 2 × { швидкість мол., ст., знак 0/0xFF; частка мол., ст.; місце 4 байти }
  .global g_ms
g_ms:  .space 2
  .global g_enc
g_enc: .space 1
  .global g_busy
g_busy: .space 1
  .global g_miss
g_miss: .space 1
s_div: .space 1
s_ph:  .space 1

  .text
.macro AXIS o, bit
  lds   r24, g_dda + \o + 3
  lds   r25, g_dda + \o
  add   r24, r25
  sts   g_dda + \o + 3, r24
  lds   r24, g_dda + \o + 4
  lds   r25, g_dda + \o + 1
  adc   r24, r25
  sts   g_dda + \o + 4, r24
  lds   r25, g_dda + \o + 2     ; знак; C — перенос частки
  brcs  1f
  sbrs  r25, 0
  rjmp  9f                      ; уперед без переносу — кроку немає
  lds   r24, g_dda + \o + 5     ; назад: −1
  subi  r24, 1
  sts   g_dda + \o + 5, r24
  brcc  8f
  lds   r24, g_dda + \o + 6
  subi  r24, 1
  sts   g_dda + \o + 6, r24
  brcc  8f
  lds   r24, g_dda + \o + 7
  subi  r24, 1
  sts   g_dda + \o + 7, r24
  brcc  8f
  lds   r24, g_dda + \o + 8
  dec   r24
  sts   g_dda + \o + 8, r24
  rjmp  8f
1:sbrc  r25, 0
  rjmp  9f                      ; назад із переносом — кроку немає
  lds   r24, g_dda + \o + 5     ; уперед: +1
  inc   r24
  sts   g_dda + \o + 5, r24
  brne  8f
  lds   r24, g_dda + \o + 6
  inc   r24
  sts   g_dda + \o + 6, r24
  brne  8f
  lds   r24, g_dda + \o + 7
  inc   r24
  sts   g_dda + \o + 7, r24
  brne  8f
  lds   r24, g_dda + \o + 8
  inc   r24
  sts   g_dda + \o + 8, r24
8:in    r24, IO(PORTD)          ; крок
  ldi   r25, \bit
  eor   r24, r25
  out   IO(PORTD), r24
9:
.endm

  .global step_isr
step_isr:
  push  r24
  in    r24, IO(SREG)
  push  r24
  push  r25
  AXIS  0, 0x40                 ; зум: STEP — PD6
  AXIS  9, 0x10                 ; фокус: STEP — PD4
  lds   r24, s_div
  subi  r24, 1
  brcs  ms                      ; після скидання s_div = 0
  sts   s_div, r24
  cpi   r24, DIV / 2 - 1
  brne  1f
  rcall knob
1:pop   r25
  pop   r24
  out   IO(SREG), r24
  pop   r24
  reti

ms:                             ; кожен 40-й такт — 1 мс
  ldi   r24, DIV - 1
  sts   s_div, r24
  rcall knob
  lds   r24, g_ms
  lds   r25, g_ms + 1
  adiw  r24, 1
  sts   g_ms, r24
  sts   g_ms + 1, r25
  lds   r24, g_busy
  tst   r24
  breq  2f
  lds   r24, g_miss             ; рух саме змінюють (motion.cpp: Hold) — порахувати пропуск
  inc   r24
  sts   g_miss, r24
  rjmp  1b
2:push  r0
  push  r1
  push  r18
  push  r19
  push  r20
  push  r21
  push  r22
  push  r23
  push  r26
  push  r27
  push  r30
  push  r31
  clr   r1
  ldi   r24, 1
  sts   g_busy, r24
3:sei                           ; розрахунок руху: кроки тим часом ідуть далі (вкладені переривання)
  call  motionTick
  cli
  lds   r24, g_miss
  tst   r24
  breq  4f
  dec   r24
  sts   g_miss, r24
  rjmp  3b
4:sts   g_busy, r1
  pop   r31
  pop   r30
  pop   r27
  pop   r26
  pop   r23
  pop   r22
  pop   r21
  pop   r20
  pop   r19
  pop   r18
  pop   r1
  pop   r0
  rjmp  1b

knob:                           ; PD2, PD3 → фаза 0..3; різниця 1 — уперед, 3 — назад, 2 — проскочило: не рахувати
  in    r25, IO(PIND)
  ldi   r24, 0
  sbrc  r25, 2
  ldi   r24, 3
  sbrc  r25, 3
  subi  r24, 0xFF               ; +1 …
  sbrc  r25, 3
  sbrs  r25, 2
  rjmp  1f
  ldi   r24, 2                  ; … а для «11» — 2
1:lds   r25, s_ph
  sts   s_ph, r24
  sub   r24, r25
  andi  r24, 3
  breq  9f
  lds   r25, g_enc
  cpi   r24, 2
  breq  9f
  brcs  2f
  subi  r25, 2
2:subi  r25, 0xFF
  sts   g_enc, r25
9:ret

; uint16_t isqrt30(uint32_t x): ціла частина кореня, x < 2^30; ≈370 тактів (C — ≈900)
  .global isqrt30
isqrt30:
  ldi   r18, 16
  clr   r20                     ; остача
  clr   r21
  clr   r26                     ; 2 × корінь
  clr   r27
1:lsl   r26
  rol   r27
  ldi   r19, 2                  ; остача = остача·4 + дві старші цифри x
2:lsl   r22
  rol   r23
  rol   r24
  rol   r25
  rol   r20
  rol   r21
  brcs  3f                      ; лише останній зсув: остача ≥ 65536 — точно більша
  dec   r19
  brne  2b
  cp    r26, r20
  cpc   r27, r21
  brcc  4f
3:sec                           ; остача −= 2·корінь·2 + 1
  sbc   r20, r26
  sbc   r21, r27
  adiw  r26, 2
4:dec   r18
  brne  1b
  lsr   r27
  ror   r26
  movw  r24, r26
  ret
