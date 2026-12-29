; FZ-1 — резидент: вектори, таблиця функцій і все, де важливі байти й такти (асемблер).
; Угода виклику — avr-gcc: аргументи r24, r22, r20…; можна псувати r18–r27, r30, r31; r1 = 0.
#include <avr/io.h>
#include "../common/fz1.h"

#define IO _SFR_IO_ADDR
#define PMCR_M  0xF2
#define CLKPR_M 0x61
#define EECR_  _SFR_IO_ADDR(EECR)
#define EEDR_  _SFR_IO_ADDR(EEDR)
#define EEARL_ _SFR_IO_ADDR(EEARL)
#define EEARH_ _SFR_IO_ADDR(EEARH)
#define ECCR_IO 0x36
#define ECCR_M  0x56
#define PC _SFR_IO_ADDR(PORTC)
#define DC _SFR_IO_ADDR(DDRC)
#define IC _SFR_IO_ADDR(PINC)
#define PB _SFR_IO_ADDR(PORTB)
#define IB _SFR_IO_ADDR(PINB)

  .macro SLOT n
  jmp APP_SLOTS + 4 * \n
  .endm
  .macro NOVEC                  ; цих переривань не вмикає ніхто (і гнізд для них немає) — місце зайняте таблицями
  reti
  nop
  .endm

  .macro START                  ; справжній jmp: завантажувач плати шукає байт 0x94 і переносить ці 4 байти в інше гніздо, а
  .word 0x940C, pm(r_start)     ; компонувальник (relax) зробив би з «jmp» відносний rjmp
  .endm

  .section .vectors,"ax",@progbits
  .global __vectors
__vectors:
  START                         ;  0 — скидання. Завантажувач плати ставить сюди себе, а цей jmp переносить у 26 (або 6)
  SLOT 3                        ;  1 INT0
  SLOT 4                        ;  2 INT1
  SLOT 5                        ;  3 PCINT0
  SLOT 6                        ;  4 PCINT1
  SLOT 7                        ;  5 PCINT2
  START                         ;  6 WDT — старі завантажувачі тримають тут старт програми
  SLOT 8                        ;  7 TIMER2_COMPA
CDEF:.byte 82,0,3,7,0,0,0x42,0x5A,0x4F,0x4F,0x4D,0   ; 8–10: типові ch, rate, pwr, contrast, flip, encInv, addr
  SLOT 1                        ; 11 TIMER1_COMPA
  NOVEC                         ; 12
  NOVEC                         ; 13
  SLOT 9                        ; 14 TIMER0_COMPA
NT1:.byte 0x20,0x0C, 0x21,0x06, 0x22,0x06, 0x24,0x00, 0xFF, 0,0,0    ; 15–17: nRF24 вимкнений, CRC 2; труби 1 (v1), 2 (v2)
  SLOT 2                        ; 18 USART_RX
  SLOT 10                       ; 19 USART_UDRE
  NOVEC                         ; 20
  SLOT 11                       ; 21 ADC
NT2:.byte 0x32,5, 0x33,32, 0x3D,0x06, 0xFF                           ; 22–25: довжини; DPL + дані в підтвердженні
NT3:.byte 0x3C,0x04, 0x27,0x70, 0x20,0x0F, 0xFF, 0,0                 ;   змінна довжина — труба 2; прапорці; прийом
  START                         ; 26 — запас LGT8F328P: нові завантажувачі тримають тут старт програми
  NOVEC                         ; 27
  NOVEC                         ; 28
  NOVEC                         ; 29
  .byte 'F','Z','R',RES_API,HW_ID,RES_VER,0,0    ; 0x0078 — мітка резидента

; 0x0080 — таблиця функцій для програми. Порядок і адреси не змінювати: програма з новішого оновлення кличе їх звідси.
  jmp r_loader                  ; 0
  jmp r_nrf                     ; 1
  jmp r_nrf_begin               ; 2
  jmp r_oled_begin              ; 3
  jmp r_oled_cmd                ; 4
  jmp r_oled_row                ; 5
  jmp r_oled_bar                ; 6
  jmp r_oled_big                ; 7
  jmp r_oled_img                ; 8
  jmp r_glyph                   ; 9
  jmp r_ee_read                 ; 10
  jmp r_ee_write                ; 11
  jmp r_crc8                    ; 12
  jmp r_cfg_load                ; 13
  jmp r_start                   ; 14 запас
  jmp r_start                   ; 15 запас

  .text
; ---- старт: після скидання, після завантажувача плати й після закінчення оновлення
  .global r_start
r_start:
  cli
  clr   r1
  ldi   r24, lo8(RAM_NOTE - 1)
  ldi   r25, hi8(RAM_NOTE - 1)
  out   IO(SPL), r24
  out   IO(SPH), r25
  in    r17, IO(MCUSR)          ; причина скидання; завантажувач плати її стирає й передає в r2
  tst   r17
  brne  1f
  mov   r17, r2
1:out   IO(MCUSR), r1           ; WDRF заважає вимкнути сторожовий таймер
  rcall ports
  ldi   r24, 0x3B               ; підтяжки: кнопка ручки, НАЗАД, SDA, SCL; TMC_TX — «1»
  out   IO(PORTC), r24
  ldi   r24, _BV(1)
  out   IO(DDRC), r24
  ldi   r24, 0x0D               ; підтяжки: RX, ручка A і B
  out   IO(PORTD), r24
  ldi   r24, 0xF0               ; STEP і DIR
  out   IO(DDRD), r24
  ; 32 МГц від внутрішнього генератора — послідовність ядра lgt8fx: sysClock(INT_OSC), F_DIV 1
  clr   r31
  ldi   r25, 0x80
  ldi   r30, PMCR_M
  ld    r24, Z
  ori   r24, 0x10               ; 32 кГц для сторожового таймера
  rcall timed
  ldi   r30, CLKPR_M
  ldi   r24, 1
  rcall timed
  ldi   r30, PMCR_M
  ld    r24, Z
  andi  r24, 0x9F               ; тактувати від внутрішнього
  rcall timed
  ld    r24, Z
  andi  r24, 0xFB               ; кварц вимкнути
  rcall timed
  ldi   r30, CLKPR_M
  ldi   r24, 0
  rcall timed
  ldi   r30, ECCR_M             ; «EEPROM» 1 КБ
  ldi   r24, 0x4C
  rcall timed
  ; Програма, яку чотири рази поспіль перезапустив сторожовий таймер (проживши 5 с, вона скидає лічильник), не працює —
  ; чекати оновлення. Живлення, що зникало, не рахується.
  sbrs  r17, WDRF
  rjmp  1f
  lds   r16, RAM_NOTE
  lds   r24, RAM_NOTE + 1
  com   r24
  cp    r24, r16
  brne  1f
  subi  r16, 0xA7
  cpi   r16, 5
  brlo  2f
1:ldi   r16, 0xFF               ; ОЗП після ввімкнення — сміття
2:inc   r16
  mov   r24, r16
  rcall note
  rcall app_ok
  tst   r24
  breq  2f                      ; 0 — програми немає
  ldi   r24, 2
  sbis  IO(PINC), 3             ; 2 — тримають НАЗАД
  rjmp  2f
  ldi   r24, 3
  cpi   r16, 4
  brsh  2f                      ; 3 — програма не працює
  ldi   r24, _BV(WDCE) | _BV(WDE)       ; сторожовий таймер, 2 с (32 кГц, 64К тактів): програма, що зависла, — перезапуск
  sts   WDTCSR, r24
  ldi   r24, _BV(WDE) | 5
  sts   WDTCSR, r24
  jmp   APP_SLOTS
2:rjmp  loader

timed:                          ; «замкнений» регістр: 0x80, за ним значення
  st    Z, r25
  st    Z, r24
  ret
ports:                          ; сторожовий таймер (програма заходить із увімкненим) — геть; драйвери вимкнені, радіо мовчить
  ldi   r24, _BV(WDCE) | _BV(WDE)
  sts   WDTCSR, r24
  sts   WDTCSR, r1
  ldi   r24, 0x05
  out   IO(PORTB), r24
  ldi   r24, 0x2F
  out   IO(DDRB), r24
  ret
note:                           ; r24 — скільки запусків поспіль без «я працюю» від програми
  subi  r24, -0xA7
  sts   RAM_NOTE, r24
  com   r24
  sts   RAM_NOTE + 1, r24
  ret
wait_ms:                        ; r24 — мілісекунд (не менше)
  ldi   r26, lo8(10800)
  ldi   r27, hi8(10800)
1:sbiw  r26, 1
  brne  1b
  dec   r24
  brne  wait_ms
  ret

; ---- програма у флеші справна? → r24 = 1 / 0
app_ok:
  ldi   r30, lo8(APP_BASE)
  ldi   r31, hi8(APP_BASE)
  lpm   r24, Z+
  cpi   r24, 'F'
  brne  8f
  lpm   r24, Z+
  cpi   r24, 'Z'
  brne  8f
  adiw  r30, 2
  lpm   r20, Z+                 ; CRC-16 байтів [6 .. size)
  lpm   r21, Z+
  lpm   r26, Z+                 ; size
  lpm   r27, Z
  sbiw  r30, 1
  tst   r27
  breq  8f
  cpi   r27, hi8(APP_END - APP_BASE + 256)
  brsh  8f
  sbiw  r26, 6
  ldi   r22, 0xFF
  ldi   r23, 0xFF
1:lpm   r24, Z+
  rcall crc16
  sbiw  r26, 1
  brne  1b
  cp    r22, r20
  cpc   r23, r21
  brne  8f
  ldi   r30, lo8(APP_BASE + 9)
  ldi   r31, hi8(APP_BASE + 9)
  lpm   r24, Z+
  cpi   r24, HW_ID
  brne  8f
  lpm   r25, Z
  cpi   r25, RES_API + 1
  brsh  8f
  ldi   r24, 1
  ret
8:clr   r24
  ret

crc16:                          ; r23:r22 — CRC (0x8408), r24 — байт; псує r0
  eor   r22, r24
  mov   r0, r22
  swap  r22
  andi  r22, 0xF0
  eor   r22, r0
  mov   r0, r23
  mov   r23, r22
  swap  r22
  andi  r22, 0x0F
  eor   r0, r22
  lsr   r22
  eor   r23, r22
  eor   r22, r23
  lsl   r22
  lsl   r22
  lsl   r22
  eor   r22, r0
  ret

; ---- прийом прошивки по радіо (адреса й канал — ті самі, що в протоколу v2; DPL, у підтвердженні — стан)
;   міст → блок:  [0xB6, n, до 30 байтів]                    шматок n (0..34) сторінки 1 КБ
;                 [0xB5, номер, 1, залізо, api, сторінок, XOR]   почати: стерти сторінку 0 програми
;                 [0xB5, номер, 2, сторінка, crc16 (мол., ст.), XOR]      перевірити буфер, записати, звірити
;                 [0xB5, номер, 3, XOR]                      усе передано: перевірити програму й запустити
;                 [0xB5, номер, 4, XOR]                      лише стан          [.., 5, XOR] — вийти (перезапуск)
;                 [0xB3, номер, …, XOR]                      звичайний опит протоколу v2 — теж лише стан
;   блок → міст:  [0xB7, номер, стан, остання сторінка, помилка, RES_VER, HW_ID, причина, XOR]
;     стан: 0 — програми немає, чекаю; 1 — приймаю; 2 — програма є, чекаю (≈30 с, потім запущу); 3 — готово, запускаю
;     помилка: 1 — чуже залізо чи розмір, 2 — CRC сторінки, 3 — не почато, 4 — запис у флеш, 5 — CRC програми
;     причина: 0 — програми немає, 1 — попросив міст, 2 — тримали НАЗАД, 3 — програма не працює
; Сторінку 0 (заголовок) міст шле ОСТАННЬОЮ. Дані в підтвердженні — на пакет пізніше: міст звіряє «номер».
; Програма в цей час не працює: ОЗП і всі регістри — наші. Переривання вимкнені.
#define PAGE 0x0100             /* буфер сторінки, 1 КБ + 32 байти запасу */
#define PKT  0x0520             /* пакет, 32 */
#define CFG  0x0540             /* налаштування, 64 */
#define GL   0x0580             /* рядок екрана, 21 */
#define TYPE r2                 /* r2–r9 — відповідь блока байт за байтом (регістри лежать в ОЗП з адреси 0) */
#define SEQ  r3
#define ST   r4
#define LAST r5
#define ERR  r6
#define RVER r7
#define HWID r8
#define WHY  r9
#define TOT  r10
#define IDLE r11
#define RAD  r12
#define N    r16                /* довжина пакета */

line:                           ; сторінка r24, текст номер r25 (TEXTS); посередині рядка
  push  r24
  lsl   r25
  lds   r24, CFG + 60           ; мова
  cpse  r24, r1
  inc   r25
  ldi   r30, lo8(TEXTS)
  ldi   r31, hi8(TEXTS)
1:subi  r25, 1
  brcs  3f
2:lpm   r24, Z+
  tst   r24
  brne  2b
  rjmp  1b
3:movw  r18, r30
  ldi   r20, 22
4:dec   r20
  lpm   r24, Z+
  tst   r24
  brne  4b
  lsr   r20                     ; (21 − довжина) / 2 пропусків зліва
  movw  r30, r18
  ldi   r26, lo8(GL)
  ldi   r27, hi8(GL)
  ldi   r22, 21
5:ldi   r24, 0
  subi  r20, 1
  brcc  6f
  ldi   r20, 0
  lpm   r24, Z
  tst   r24
  breq  6f
  adiw  r30, 1
  movw  r18, r30
  rcall r_glyph
  movw  r30, r18
6:st    X+, r24
  dec   r22
  brne  5b
  pop   r24
  ldi   r22, lo8(GL)
  ldi   r23, hi8(GL)
  rjmp  r_oled_row

percent:                        ; r24 — 0..100: смужка й великі цифри
  mov   r16, r24
  mov   r22, r24                ; × 1¼: від 98 % — повна
  lsr   r22
  lsr   r22
  add   r22, r24
  ldi   r24, 5
  rcall r_oled_bar
  ldi   r26, lo8(GL + 4)
  ldi   r27, hi8(GL + 4)
  ldi   r24, '%' - 32
  st    -X, r24
  ldi   r18, 3
1:clr   r25                     ; r16 / 10 → r25
2:cpi   r16, 10
  brlo  3f
  subi  r16, 10
  inc   r25
  rjmp  2b
3:subi  r16, -16                ; цифра → номер знака
  st    -X, r16
4:dec   r18
  breq  5f
  mov   r16, r25
  tst   r16
  brne  1b
  st    -X, r1                  ; старші нулі — пусто
  rjmp  4b
5:ldi   r24, 2
  ldi   r22, 34
  movw  r20, r26
  ldi   r18, 4
  rjmp  r_oled_big

  .global r_loader
r_loader:                       ; вхід із програми (вона вже зупинила мотори): r24 — причина; стек — заново
  cli
  clr   r1
  ldi   r25, lo8(RAM_NOTE - 1)
  out   IO(SPL), r25
  ldi   r25, hi8(RAM_NOTE - 1)
  out   IO(SPH), r25
loader:                         ; r24 — причина
  mov   WHY, r24
  ldi   r24, 0xB7
  mov   TYPE, r24
  ldi   r24, RES_VER
  mov   RVER, r24
  ldi   r24, HW_ID
  mov   HWID, r24
  rcall ports
  sts   TCCR1A, r1
  ldi   r24, _BV(CS12) | _BV(CS10)      ; 31,25 кГц; переповнення — раз на 2,1 с
  sts   TCCR1B, r24
  ldi   r24, lo8(CFG)
  ldi   r25, hi8(CFG)
  rcall r_cfg_load
  ldi   r24, 120                ; радіо й екран після ввімкнення живлення
  rcall wait_ms
  clr   SEQ
  clr   ERR
  clr   TOT
  clr   IDLE
  clr   RAD
  clr   LAST
  dec   LAST
  clr   ST
  ldi   r24, 2
  cpse  WHY, r1
  mov   ST, r24
  ldi   r24, lo8(CFG)
  ldi   r25, hi8(CFG)
  rcall r_oled_begin

draw:
  tst   RAD
  brne  1f
  ldi   r24, lo8(CFG)
  ldi   r25, hi8(CFG)
  rcall r_nrf_begin
  mov   RAD, r24
1:ldi   r24, 0
  ldi   r25, 0
  rcall line
  ldi   r25, 1                  ; «немає радіо»
  cpse  RAD, r1
  ldi   r25, 2                  ; далі — за станом
  cpse  RAD, r1
  add   r25, ST
  ldi   r24, 7
  rcall line
  ldi   r24, 100
  sbrc  ST, 1
  sbrs  ST, 0
  ldi   r24, 0
  rcall percent

answer:                         ; покласти відповідь: піде з наступним підтвердженням
  ldi   r24, 1                  ; підтвердження (≤ 0,75 мс при 250К), яке модуль саме передає, не обірвати
  rcall wait_ms
  ldi   r24, 0xE1
  rcall nc
  cbi   PB, 2
  ldi   r24, 0xA8 | 2
  rcall spi_byte
  ldi   r26, 2                  ; r2–r9
  clr   r27
  ldi   r20, 8
  clr   r18
1:ld    r24, X+
  eor   r18, r24
  rcall spi_byte
  dec   r20
  brne  1b
  mov   r24, r18
  rcall spi_byte
  sbi   PB, 2

poll:
  mov   r24, ST
  cpi   r24, 3
  brne  1f
  lds   r24, TCNT1L             ; готово: ¼ с — щоб міст устиг прочитати відповідь, і запуск
  lds   r24, TCNT1H
  cpi   r24, 0x1F
  brsh  leave
1:sbis  IO(TIFR1), TOV1
  rjmp  3f
  sbi   IO(TIFR1), TOV1
  tst   RAD
  brne  2f
  rjmp  draw                    ; модуля немає — шукати знову
2:mov   r24, ST
  cpi   r24, 2
  brne  3f
  inc   IDLE
  sbrs  IDLE, 4                 ; ≈33 с тиші, а програма справна — запустити її
  rjmp  3f
leave:                          ; r2 (TYPE) тут — без ознаки WDRF: лічильник почнеться з нуля
  rjmp  r_start
3:ldi   r24, 0xFF
  rcall nc                      ; повертає STATUS
  lsr   r24
  andi  r24, 7
  cpi   r24, 6
  brsh  poll                    ; приймач порожній
  mov   r17, r24                ; труба
  ldi   r24, 0x60               ; довжина
  rcall nr
  mov   N, r24
  subi  r24, 1
  cpi   r24, 32
  brlo  4f
  ldi   r24, 0xE2               ; довжина зіпсована — викинути все (так велить опис nRF24)
  rcall nc
  rjmp  5f
4:mov   r20, N
  ldi   r22, lo8(PKT)
  ldi   r23, hi8(PKT)
  ldi   r24, 0x61
  rcall r_nrf
  cpi   r17, 2
  breq  6f
5:clr   N                       ; труба 1 (протокол v1) — лише підтверджено, вміст не потрібен
6:ldi   r24, 0x27               ; RX_DR
  ldi   r19, 0x40
  rcall nw
  cpi   N, 4
  brsh  7f
  rjmp  poll
7:ldi   r26, lo8(PKT)
  ldi   r27, hi8(PKT)
  ld    r24, X+
  cpi   r24, 0xB6
  brne  8f
  ld    r24, X+                 ; ---- шматок сторінки
  cpi   r24, 35
  brsh  jpoll
  ldi   r25, 30
  mul   r24, r25
  movw  r30, r0
  clr   r1
  subi  r31, hi8(-(PAGE))
  subi  N, 2
1:ld    r24, X+
  st    Z+, r24
  dec   N
  brne  1b
jpoll:
  rjmp  poll
8:cpi   r24, 0xB5
  breq  9f
  cpi   r24, 0xB3
  brne  jpoll
9:ldi   r26, lo8(PKT)           ; ---- команда: XOR усіх байтів — 0
  mov   r20, N
  clr   r25
1:ld    r24, X+
  eor   r25, r24
  dec   r20
  brne  1b
  tst   r25
  brne  jpoll
  ldi   r26, lo8(PKT)
  ldi   r27, hi8(PKT)
  ld    r25, X+
  ld    SEQ, X+
  ld    r24, X+                 ; команда; X — на її перший байт
  cpi   r25, 0xB5
  brne  janswer
  cpi   r24, 4
  breq  janswer
  clr   IDLE
  clr   ERR
  cpi   r24, 1
  breq  c_begin
  cpi   r24, 2
  breq  c_page
  cpi   r24, 3
  breq  c_end
  cpi   r24, 5
  brne  janswer
finish:
  ldi   r24, 3
  mov   ST, r24
  sts   TCNT1H, r1
  sts   TCNT1L, r1
  rjmp  draw
c_end:
  rcall app_ok
  tst   r24
  brne  finish
  ldi   r24, 5
  rjmp  error
c_begin:
  ldi   r24, 1
  cpi   N, 7
  brne  error
  ld    r25, X+
  cpi   r25, HW_ID
  brne  error
  ld    r25, X+
  cpi   r25, RES_API + 1
  brsh  error
  ld    TOT, X
  mov   r25, TOT
  subi  r25, 1
  cpi   r25, (APP_END - APP_BASE) / 1024
  brsh  error
  ldi   r24, hi8(APP_BASE)
  rcall flash_erase
  clr   LAST
  dec   LAST
  ldi   r24, 1
  cp    ST, r24
  breq  janswer
  mov   ST, r24
  rjmp  draw
error:
  mov   ERR, r24
janswer:
  rjmp  answer
c_page:
  ldi   r24, 3
  sbrc  ST, 0
  sbrc  ST, 1
  rjmp  error
  ld    r17, X+                 ; сторінка
  ld    r18, X+                 ; CRC
  ld    r19, X
  cp    r17, TOT
  brsh  error
  ldi   r26, lo8(PAGE)
  ldi   r27, hi8(PAGE)
  ldi   r22, 0xFF
  ldi   r23, 0xFF
1:ld    r24, X+
  rcall crc16
  cpi   r27, hi8(PAGE + 1024)
  brne  1b
  ldi   r24, 2
  cp    r22, r18
  cpc   r23, r19
  brne  error
  mov   r24, r17
  lsl   r24
  lsl   r24
  subi  r24, hi8(-(APP_BASE))
  mov   r18, r24
  ldi   r22, lo8(PAGE)
  ldi   r23, hi8(PAGE)
  rcall flash_page
  clr   r30                     ; звірити флеш із буфером
  mov   r31, r18
  ldi   r26, lo8(PAGE)
  ldi   r27, hi8(PAGE)
  ldi   r24, 4
2:lpm   r25, Z+
  ld    r0, X+
  cp    r25, r0
  brne  error
  cpi   r27, hi8(PAGE + 1024)
  brne  2b
  mov   LAST, r17               ; готових сторінок: 1..n−1, а сторінка 0 — остання
  cpse  r17, r1
  rjmp  3f
  mov   r17, TOT
3:ldi   r25, 100
  mul   r17, r25
  movw  r26, r0
  clr   r1
  ldi   r24, 0xFF               ; ÷ TOT
4:inc   r24
  sub   r26, TOT
  sbc   r27, r1
  brcc  4b
  rcall percent
  rjmp  answer
; ---- nRF24: SPI режим 0 власними виводами, ≈2 Мбіт/с. uint8_t r_nrf(cmd r24, buf r22, n r20) → STATUS
; Запис чи читання видно з команди: рівно один із бітів 5, 6 — запис (W_REGISTER, W_ACK_PAYLOAD, ACTIVATE), інакше — читання.
spi_byte:                       ; r24 → r24; псує r25
  ldi   r25, 8
1:sbrc  r24, 7
  sbi   PB, 3
  sbrs  r24, 7
  cbi   PB, 3
  lsl   r24
  sbi   PB, 5
  sbic  IB, 4
  inc   r24
  cbi   PB, 5
  dec   r25
  brne  1b
  ret

  .global r_nrf
r_nrf:
  movw  r26, r22                ; X — буфер
  mov   r21, r24
  lsl   r21
  eor   r21, r24                ; біт 6 = 1 — запис
  cbi   PB, 2                   ; CSN
  rcall spi_byte
  mov   r18, r24                ; STATUS
2:subi  r20, 1
  brcs  3f
  ldi   r24, 0xFF
  sbrc  r21, 6
  ld    r24, X
  rcall spi_byte
  sbrs  r21, 6
  st    X, r24
  adiw  r26, 1
  rjmp  2b
3:sbi   PB, 2
  mov   r24, r18
  ret

nc:                             ; команда без даних
  cbi   PB, 2
  rcall spi_byte
  sbi   PB, 2
  ret
nr:                             ; прочитати регістр r24 → r24
  ldi   r19, 0xFF
nw:                             ; команда r24 і байт r19
  cbi   PB, 2
  rcall spi_byte
  mov   r24, r19
  rcall spi_byte
  sbi   PB, 2
  ret
ntab:                           ; пари «команда, байт» із флеша Z до 0xFF
  lpm   r24, Z+
  cpi   r24, 0xFF
  breq  1f
  lpm   r19, Z+
  rcall nw
  rjmp  ntab
1:ret
naw:                            ; ширина адреси: записати r19 і прочитати назад → Z = 1, якщо збіглося
  mov   r18, r19
  ldi   r24, 0x23
  rcall nw
  ldi   r24, 0x03
  rcall nr
  cp    r24, r18
  ret
; uint8_t r_nrf_begin(const Cfg* r24) → 1, якщо модуль є
  .global r_nrf_begin
r_nrf_begin:
  movw  r26, r24
  adiw  r26, 38                 ; Cfg.ch
  cbi   PB, 1                   ; CE
  ldi   r19, 1
  rcall naw
  brne  8f
  ldi   r19, 3
  rcall naw
  brne  8f
  ldi   r30, lo8(NT1)
  ldi   r31, hi8(NT1)
  rcall ntab
  ld    r19, X+                 ; канал
  andi  r19, 0x7F
  ldi   r24, 0x25
  rcall nw
  ld    r18, X+                 ; швидкість: 0 — 1М, 1 — 2М, 2 — 250К
  ld    r19, X+                 ; потужність
  andi  r19, 3
  lsl   r19
  sbrc  r18, 0
  ori   r19, 0x08
  sbrc  r18, 1
  ori   r19, 0x20
  ldi   r24, 0x26
  rcall nw
  adiw  r26, 8                  ; за addr[4]: у регістр — молодший байт першим
  cbi   PB, 2
  ldi   r24, 0x2B
  rcall spi_byte
  ldi   r18, 5
1:ld    r24, -X
  rcall spi_byte
  dec   r18
  brne  1b
  sbi   PB, 2
  adiw  r26, 4
  ld    r19, X                  ; v2 — та сама адреса, останній байт ^ 0x7F
  ldi   r24, 0x7F
  eor   r19, r24
  ldi   r24, 0x2C
  rcall nw
  ldi   r30, lo8(NT2)
  ldi   r31, hi8(NT2)
  rcall ntab
  ldi   r24, 0x1D
  rcall nr
  cpi   r24, 6
  breq  2f
  ldi   r24, 0x50               ; nRF24L01 без «+»: FEATURE відкриває ACTIVATE 0x73
  ldi   r19, 0x73
  rcall nw
  ldi   r24, 0x3D
  ldi   r19, 0x06
  rcall nw
2:ldi   r24, 0xE1
  rcall nc
  ldi   r24, 0xE2
  rcall nc
  rcall ntab                    ; NT3
  ldi   r24, 5                  ; запуск генератора
  rcall wait_ms
  sbi   PB, 1
  ldi   r24, 1
  ret
8:clr   r24
  ret

; ---- I2C: відкритий стік власними виводами, ≈330 кбіт/с (екран живе на 3,3 В — «1» лише відпускаємо, не штовхаємо 5 В)
sda1:
  cbi   DC, 4
  sbi   PC, 4
  ret
sda0:
  cbi   PC, 4
  sbi   DC, 4
  ret
scl1:
  cbi   DC, 5
  sbi   PC, 5
dly:
  ldi   r23, 12                 ; 36 тактів + виклик ≈ 1,3 мкс
1:dec   r23
  brne  1b
  ret
scl0:
  cbi   PC, 5
  sbi   DC, 5
  rjmp  dly

  .global i2c_start
i2c_start:                      ; старт і адреса екрана (GPIOR0) → r24 = 1, якщо відповів
  rcall sda1
  rcall scl1
  rcall sda0
  rcall dly
  rcall scl0
  in    r24, IO(GPIOR0)
  lsl   r24
  rjmp  i2c_put
i2c_0:                          ; байт 0
  ldi   r24, 0
  .global i2c_put
i2c_put:                        ; байт r24 → r24 = 1 — підтверджено; псує r23, r25
  sec
  rol   r24                     ; мітка кінця — «1» унизу
1:brcc  2f
  rcall sda1
  rjmp  3f
2:rcall sda0
3:rcall scl1
  rcall scl0
  lsl   r24
  brne  1b
  rcall sda1                    ; підтвердження
  rcall scl1
  ldi   r24, 1
  sbic  IC, 4
  ldi   r24, 0
  rjmp  scl0
  .global i2c_stop
i2c_stop:
  rcall sda0
  rcall scl1
  rjmp  sda1

; ---- екран SH1106 128×64 (132 стовпці, видно 2..129), без буфера кадру. Функції I2C псують лише r23–r25.
at:                             ; сторінка r24, стовпець r22 — далі дані; r24 = 0 — екран не відповідає; псує r18, r19
  mov   r18, r24
  mov   r19, r22
  subi  r19, -2
  in    r24, IO(GPIOR0)
  tst   r24
  breq  9f
  rcall i2c_start
  tst   r24
  breq  8f
  rcall i2c_0
  mov   r24, r18
  ori   r24, 0xB0
  rcall i2c_put
  mov   r24, r19
  andi  r24, 0x0F
  rcall i2c_put
  mov   r24, r19
  swap  r24
  andi  r24, 0x0F
  ori   r24, 0x10
  rcall i2c_put
  rcall i2c_stop
  rcall i2c_start
  ldi   r24, 0x40
  rjmp  i2c_put
8:out   IO(GPIOR0), r1          ; екран зник
  rcall i2c_stop
  clr   r24
9:ret

  .global r_oled_img
r_oled_img:                     ; (page r24, col r22, дані з ОЗП r20, w r18)
  movw  r30, r20
  mov   r20, r18
  rcall at
  tst   r24
  breq  oret
1:ld    r24, Z+
  rcall i2c_put
  dec   r20
  brne  1b
odone:
  rcall i2c_stop
  in    r24, IO(GPIOR0)
oret:
  ret

  .global r_oled_cmd
r_oled_cmd:                     ; (a r24, b r22)
  mov   r18, r24
  in    r24, IO(GPIOR0)
  tst   r24
  breq  oret
  rcall i2c_start
  rcall i2c_0
  mov   r24, r18
  rcall i2c_put
  mov   r24, r22
  rcall i2c_put
  rjmp  i2c_stop

fontz:                          ; знак r24 (біт 7 — не дивимося) → Z — його стовпці
  andi  r24, 0x7F
  ldi   r25, 5
  mul   r24, r25
  movw  r30, r0
  clr   r1
  subi  r30, lo8(-(FONT))
  sbci  r31, hi8(-(FONT))
  ret

  .global r_oled_row
r_oled_row:                     ; (page r24, g r22)
  movw  r26, r22
  ldi   r22, 0
  rcall at
  tst   r24
  breq  oret
  ldi   r20, 21
1:ld    r24, X+
  mov   r21, r24                ; біт 7 → r21 = 0xFF: інверсія
  lsl   r21
  sbc   r21, r21
  rcall fontz
  ldi   r22, 5
2:lpm   r24, Z+
  eor   r24, r21
  rcall i2c_put
  dec   r22
  brne  2b
  mov   r24, r21
  rcall i2c_put
  dec   r20
  brne  1b
  rcall i2c_0
  rcall i2c_0
  rjmp  odone

  .global r_oled_bar
r_oled_bar:                     ; (page r24, n r22): 0..122 стовпці; 255 — порожня рамка
  mov   r21, r22
  subi  r21, -3
  ldi   r22, 0
  rcall at
  tst   r24
  breq  oret
  ldi   r20, 0
2:ldi   r24, 0
  cpi   r20, 2
  brlo  3f
  cpi   r20, 126
  brsh  3f
  ldi   r24, 0x7E
  cpi   r20, 2
  breq  3f
  cpi   r20, 125
  breq  3f
  cp    r20, r21
  brlo  3f
  ldi   r24, 0x42
3:rcall i2c_put
  inc   r20
  brpl  2b
  rjmp  odone

  .global r_oled_big
r_oled_big:                     ; (page r24, col r22, g r20, n r18): знаки вдвічі більші, дві сторінки
  push  r28
  push  r29
  mov   r28, r24
  mov   r29, r18
  clt                           ; T — нижня половина знака
1:movw  r26, r20
  mov   r24, r28
  rcall at
  tst   r24
  breq  9f
  mov   r18, r29
2:ld    r24, X+
  rcall fontz
  ldi   r19, 6
3:lpm   r24, Z+
  cpi   r19, 1
  brne  4f
  ldi   r24, 0                  ; проміжок
4:brtc  5f
  swap  r24
5:ldi   r23, 4                  ; 4 біти → 8: кожен двічі
6:lsr   r25
  lsr   r25
  sbrc  r24, 0
  ori   r25, 0xC0
  lsr   r24
  dec   r23
  brne  6b
  mov   r0, r25
  mov   r24, r0
  rcall i2c_put
  mov   r24, r0
  rcall i2c_put
  dec   r19
  brne  3b
  dec   r18
  brne  2b
  rcall i2c_stop
  inc   r28
  brts  8f
  set
  rjmp  1b
8:in    r24, IO(GPIOR0)
9:pop   r29
  pop   r28
  ret

oprobe:                         ; адреса r24 → r24 = 1 і Z = 0, якщо екран відповів
  out   IO(GPIOR0), r24
  rcall i2c_start
  mov   r18, r24
  rcall i2c_stop
  tst   r18
  brne  1f
  out   IO(GPIOR0), r1
1:mov   r24, r18
  ret
OINIT:.byte 0xAE,0xD5,0x80,0xA8,0x3F,0xD3,0x00,0x40,0xAD,0x8B,0xDA,0x12,0xD9,0x22,0xDB,0x40,0x32,0xA4,0xA6,0x81
OINITE:
  .balign 2

  .global r_oled_begin
r_oled_begin:                   ; (const Cfg* r24) → 0 — екрана немає
  movw  r26, r24
  adiw  r26, 41                 ; Cfg.contrast, .flip
  ldi   r24, 0x3C
  rcall oprobe
  brne  1f
  ldi   r24, 0x3D
  rcall oprobe
  brne  1f
  ret
1:rcall i2c_start
  rcall i2c_0
  ldi   r30, lo8(OINIT)
  ldi   r31, hi8(OINIT)
  ldi   r20, OINITE - OINIT
2:lpm   r24, Z+
  rcall i2c_put
  dec   r20
  brne  2b
  ld    r21, X+                 ; яскравість 0..10 → 5..255
  ldi   r24, 25
  mul   r24, r21
  mov   r24, r0
  clr   r1
  subi  r24, -5
  rcall i2c_put
  ld    r20, X                  ; поворот на 180°
  ldi   r24, 0xA1
  cpse  r20, r1
  ldi   r24, 0xA0
  rcall i2c_put
  ldi   r24, 0xC8
  cpse  r20, r1
  ldi   r24, 0xC0
  rcall i2c_put
  rcall i2c_stop
  ldi   r21, 0                  ; очистити всю пам’ять екрана
4:mov   r24, r21
  ldi   r22, 254
  rcall at
  ldi   r20, 132
5:rcall i2c_0
  dec   r20
  brne  5b
  rcall i2c_stop
  inc   r21
  sbrs  r21, 3
  rjmp  4b
  ldi   r24, 0xAF
  ldi   r22, 0xAF
  rcall r_oled_cmd
  in    r24, IO(GPIOR0)
  ret

  .global r_glyph
r_glyph:                        ; CP1251 → номер знака; псує r25, Z
  cpi   r24, 0xC0               ; А..я
  brlo  1f
  andi  r24, 31
  ldi   r30, lo8(CYR)
  ldi   r31, hi8(CYR)
  add   r30, r24
  adc   r31, r1
  lpm   r24, Z
  ret
1:cpi   r24, 'a'
  brlo  2f
  cpi   r24, 'z' + 1
  brsh  2f
  subi  r24, 32
2:ldi   r25, 88                 ; Є
  cpi   r24, 0xAA
  breq  4f
  ldi   r25, 89                 ; Ї
  cpi   r24, 0xAF
  breq  4f
  ldi   r25, 'I' - 32           ; І
  cpi   r24, 0xB2
  breq  4f
  subi  r24, 32
  cpi   r24, 64
  brlo  3f
  ldi   r24, '?' - 32
3:ret
4:mov   r24, r25
  ret

; ---- флеш: void flash_page(uint8_t hi r24, const uint8_t* buf r22) — стерти 1 КБ за адресою hi·256 і записати 256 слів
; Послідовності — як у завантажувачі optiboot для LGT8F328P (EECR 0x94/0x92 — сторінка, 0xA4/0xA2 — слово).
  .global flash_erase
flash_erase:                    ; hi r24
  out   EEARL_, r1
  out   EEARH_, r24
  ldi   r25, 0x94
  out   EECR_, r25
  ldi   r25, 0x92
  out   EECR_, r25
  nop
  nop
  ret
  .global flash_page
flash_page:
  rcall flash_erase
  movw  r26, r22
  ldi   r20, 4                  ; 4 × 256 байтів
  clr   r21                     ; молодший байт адреси
1:out   EEARH_, r24
2:clr   r25
3:out   EEARL_, r25             ; байти слова 0..3 — у буфер контролера
  ld    r23, X+
  out   EEDR_, r23
  inc   r25
  sbrs  r25, 2
  rjmp  3b
  out   EEARL_, r21
  ldi   r25, 0xA4
  out   EECR_, r25
  ldi   r25, 0xA2
  out   EECR_, r25
  nop
  nop
  subi  r21, -4
  brne  2b
  inc   r24
  dec   r20
  brne  1b
  ret

; ---- «EEPROM»: void r_ee_read(addr r24, dst r22, n r20); void r_ee_write(addr r24, src r22, words r20)
  .global r_ee_read
r_ee_read:
  movw  r26, r22
1:rcall ee_byte
  st    X+, r25
  dec   r20
  brne  1b
  ret
ee_byte:                        ; «EEPROM»[r24++] → r25
  out   EEARH_, r1
  out   EEARL_, r24
  sbi   EECR_, 0
  nop
  nop
  in    r25, EEDR_
  inc   r24
  ret

  .global r_ee_write
r_ee_write:                     ; режим SWM: усі слова — одним записом сторінки (як lgt_eeprom_writeSWM)
  movw  r26, r22
  ldi   r19, 0x80
  in    r18, IO(SREG)
  cli
  in    r25, ECCR_IO
  ori   r25, 0x20               ; скинути контролер
  out   ECCR_IO, r25
  in    r25, ECCR_IO
  ori   r25, 0x10               ; SWM увімкнути
  andi  r25, 0x7F
  sts   ECCR_M, r19
  sts   ECCR_M, r25
  out   EEARH_, r1
  out   EEARL_, r24
1:ld    r24, X+
  out   0x20, r24
  ld    r24, X+
  out   0x3A, r24
  ld    r24, X+
  out   0x37, r24
  ld    r24, X+
  out   0x3C, r24
  dec   r20
  brne  2f
  in    r25, ECCR_IO            ; останнє слово — SWM вимкнути, запис починається
  andi  r25, 0x6F
  sts   ECCR_M, r19
  sts   ECCR_M, r25
2:ldi   r25, 0x44
  out   EECR_, r25
  ldi   r25, 0x42
  out   EECR_, r25
  tst   r20
  brne  1b
  out   IO(SREG), r18
  ret

; ---- uint8_t r_crc8(d r24, n r22): поліном 0x31, початок 0xFF (налаштування)
  .global r_crc8
r_crc8:
  movw  r30, r24
  ldi   r23, 0xFF
1:ld    r25, Z+
  rcall crc8
  dec   r22
  brne  1b
  mov   r24, r23
  ret
crc8:                           ; r23 — CRC, r25 — байт (стає 0); псує r26
  ldi   r26, 0x31
  eor   r23, r25
  ldi   r25, 8
2:lsl   r23
  brcc  3f
  eor   r23, r26
3:dec   r25
  brne  2b
  ret

cchk:                           ; копія налаштувань за адресою r24: Z = 1 — справна; r19 — її номер запису
  mov   r21, r24
  rcall ee_byte
  cpi   r25, 0x1A
  brne  9f
  rcall ee_byte
  cpi   r25, 0xF2
  brne  9f
  mov   r24, r21
  ldi   r20, 64
  ldi   r23, 0xFF
1:rcall ee_byte
  cpi   r20, 64 - 51            ; Cfg.seq
  brne  2f
  mov   r19, r25
2:rcall crc8
  dec   r20
  brne  1b
  tst   r23
9:ret
; uint8_t r_cfg_load(Cfg* r24) → 0 / 1 — узято копію; 0xFF — справної немає (нулі й типові радіо та екран)
  .global r_cfg_load
r_cfg_load:
  movw  r22, r24                ; куди (r_ee_read бере r22)
  push  r22
  push  r23
  ldi   r18, 0xFF
  ldi   r24, 0
  rcall cchk
  brne  1f
  ldi   r18, 0
  mov   r22, r19                ; номер копії 0
1:ldi   r24, 64
  rcall cchk
  brne  3f
  cpi   r18, 0
  brne  2f
  sub   r19, r22                ; обидві справні — новіша
  breq  3f
  brmi  3f
2:ldi   r18, 1
3:pop   r23
  pop   r22
  cpi   r18, 0xFF
  breq  4f
  bst   r18, 0
  ldi   r24, 0
  bld   r24, 6
  ldi   r20, 64
  rcall r_ee_read
  mov   r24, r18
  ret
4:movw  r26, r22
  ldi   r20, 64
5:st    X+, r1
  dec   r20
  brne  5b
  sbiw  r26, 64 - 38
  ldi   r30, lo8(CDEF)
  ldi   r31, hi8(CDEF)
  ldi   r20, 11
6:lpm   r24, Z+
  st    X+, r24
  dec   r20
  brne  6b
  mov   r24, r18
  ret

