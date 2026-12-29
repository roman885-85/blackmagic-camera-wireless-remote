#pragma once
// FZ-1 — спільне для резидента (boot/) і програми (app/). Плата Nano LGT8F328P, внутрішні 32 МГц; без ядра Arduino.
//
// Флеш, 32 КБ:
//   0x0000–0x0BFF  резидент, 3 КБ: старт, перевірка програми, прийом прошивки по радіо, радіо, екран, шрифт. Пишеться ЛИШЕ
//                  через USB (заводський послідовний завантажувач); по радіо не змінюється ніколи.
//   0x0C00–0x73FF  програма, до 26 КБ: заголовок (HDR), гнізда переривань, код. Оновлюється по nRF24 через міст.
//   0x7400–0x77FF  послідовний завантажувач плати (USB).
//   0x7800–0x7FFF  «EEPROM» 1 КБ: налаштування (Cfg, дві копії).
// Живлення зникло посеред оновлення: сторінка із заголовком пишеться останньою, тож резидент бачить «програми немає» і
// чекає на оновлення далі — блок не можна «вбити» обривом.
#ifndef __ASSEMBLER__
#include <avr/interrupt.h>
#include <avr/io.h>
#include <avr/pgmspace.h>
#include <stdint.h>
#include <string.h>
#endif

#define APP_BASE  0x0C00
#define APP_END   0x7400
#define APP_SLOTS (APP_BASE + 32)      // jmp-и програми: 0 — старт, 1 — TIMER1_COMPA, 2 — USART_RX, далі — запас (див. boot.S)
#define RES_API   1                    // номер набору функцій резидента (таблиця з 0x0080)
#define RES_VER   1                    // версія самого резидента
#define HW_ID     1                    // «залізо»: 1 — FZ-1 на LGT8F328P
// Лічильник невдалих запусків: 2 байти вгорі ОЗП, переживає перезапуск. Байти над ним (0x08FA–0x08FF) займає стек завантажувача
// плати: він виконується перед програмою після кожного скидання. Програма, проживши 5 с, пише сюди 0.
#define RAM_NOTE  0x08F8

#ifndef __ASSEMBLER__
// ---- регістри LGT8F328P, яких немає в iom328p.h
#define ECCR_   _SFR_IO8(0x36)
#define E2PD0_  _SFR_IO8(0x20)
#define E2PD1_  _SFR_IO8(0x3A)
#define E2PD2_  _SFR_IO8(0x37)
#define E2PD3_  _SFR_IO8(0x3C)
#define PMCR_   _SFR_MEM8(0xF2)
#define ADCSRC_ _SFR_MEM8(0x7D)
#define ADCSRD_ _SFR_MEM8(0xAD)
#define DACON_  _SFR_MEM8(0xA0)
#define VCAL_   _SFR_MEM8(0xC8)
#define VCAL3_  _SFR_MEM8(0xCC)
// «Замкнені» регістри: 0x80, а за ним (не пізніше ніж за 6 тактів) значення; переривання вимкнені.
#define TIMED(reg, v) __asm__ __volatile__("sts %0,%1\n\tsts %0,%2" :: "n"(_SFR_MEM_ADDR(reg)), "r"((uint8_t)0x80), "r"((uint8_t)(v)))

// ---- виводи (лист пайки docs/board.png)
#define P_ENC_A  PD2                   // PIND: енкодер
#define P_ENC_B  PD3
#define P_STEP_F PD4
#define P_DIR_F  PD5
#define P_STEP_Z PD6
#define P_DIR_Z  PD7
#define P_EN     PB0                   // EN обох TMC2209: 0 — увімкнені (R3 до +5 В: без прошивки вимкнені)
#define P_CE     PB1                   // nRF24
#define P_CSN    PB2
#define P_MOSI   PB3
#define P_MISO   PB4
#define P_SCK    PB5
#define P_ENC_SW PC0                   // кнопка ручки
#define P_TMC_TX PC1                   // UART драйверів: через R5 1 кОм на PDN_UART
#define P_TMC_RX PC2
#define P_BACK   PC3                   // НАЗАД
#define P_SDA    PC4
#define P_SCL    PC5
#define CH_VIN   6                     // A6: живлення моторів через 47k / 10k
#define CH_OK    7                     // A7: ОК

enum : uint8_t { AX_Z = 0, AX_F = 1 }; // осі: 0 — зум, 1 — фокус

// ---- налаштування: 64 байти, дві копії в «EEPROM» (0 і 64). Поля, які читає резидент, місця не змінюють.
struct AxisCfg {                       // 16 байт
  int32_t lo, hi;                      // межі, мікрокроки (lo < hi)
  uint16_t vmax;                       // найбільша швидкість, повних кроків/с
  uint8_t cal, inv;                    // межі задані; напрямок зворотний
  uint8_t cs, csh;                     // струм TMC2209: робота й утримання (0..31)
  uint8_t sm;                          // плавність + 1 (1..11); 0 — ще не задана (записи прошивок 1–2) → 3
  uint8_t r1;
};
struct Cfg {
  uint16_t magic;                      // 0xF21A
  uint8_t ver, knob;
  AxisCfg ax[2];
  uint16_t accel;                      // повних кроків/с²
  uint8_t ch, rate, pwr;               // радіо: канал, 0 — 1М / 1 — 2М / 2 — 250К, потужність 0..3
  uint8_t contrast, flip, encInv;
  uint8_t addr[5];                     // адреса в ефірі (старший байт перший)
  uint8_t clean, lock, seq;
  int32_t pos[2];
  uint8_t lang;                        // 0 — українська, 1 — англійська
  uint8_t mode;                        // робота: 0 — фокус і зум, 1 — лише фокус, 2 — лише зум
  uint8_t r3, crc;
};
static_assert(sizeof(Cfg) == 64, "Cfg must be 64 bytes");

// ---- заголовок програми (перші 32 байти образу; app/head.S і tools/mkimg.py)
struct Hdr {
  char magic[4];                       // «FZ1A»
  uint16_t crc;                        // CRC-16 (0x8408, початок 0xFFFF) байтів [6 .. size)
  uint16_t size;                       // увесь образ із заголовком
  uint8_t hver, hw, api, fw;           // версія заголовка, залізо, найменший RES_API, номер прошивки
  char ver[12], date[8];
};
static_assert(sizeof(Hdr) == 32, "Hdr must be 32 bytes");

// ---- функції резидента (адреси сталі: 0x0080 + 4·номер)
extern "C" {
void     r_loader(uint8_t why) __attribute__((noreturn));               // прийом прошивки; не повертається
uint8_t  r_nrf(uint8_t cmd, uint8_t* buf, uint8_t n);                    // команда nRF24 і n байтів; повертає STATUS
uint8_t  r_nrf_begin(const Cfg* c);                                      // налаштувати приймач; 1 — модуль є
uint8_t  r_oled_begin(const Cfg* c);                                     // знайти й увімкнути екран; 1 — є
void     r_oled_cmd(uint8_t a, uint8_t b);                               // дві команди
uint8_t  r_oled_row(uint8_t page, const uint8_t* g);                     // 21 знак (біт 7 — інверсія); 0 — екран зник
uint8_t  r_oled_bar(uint8_t page, uint8_t n);                            // смужка: 0..122 стовпці; 255 — порожня рамка
uint8_t  r_oled_big(uint8_t page, uint8_t col, const uint8_t* g, uint8_t n);  // подвійні знаки: 2 сторінки, 12 точок
uint8_t  r_oled_img(uint8_t page, uint8_t col, const uint8_t* d, uint8_t w);   // w стовпців з ОЗП
uint8_t  r_glyph(uint8_t c);                                             // CP1251 → номер знака
void     r_ee_read(uint8_t a, void* d, uint8_t n);
void     r_ee_write(uint8_t a, const void* d, uint8_t words);            // словами по 4 байти, однією операцією
uint8_t  r_crc8(const void* d, uint8_t n);
uint8_t  r_cfg_load(Cfg* c);                                             // 0 / 1 — взято копію; 0xFF — немає (радіо й екран — типові)
}
#define OLED_ADDR GPIOR0                // адреса екрана на I2C; 0 — немає (між резидентом і програмою)

// ---- команди nRF24
enum : uint8_t {
  N_RREG = 0x00, N_WREG = 0x20, N_RXPL = 0x61, N_ACKPL = 0xA8, N_FLUSHTX = 0xE1, N_FLUSHRX = 0xE2, N_RXWID = 0x60,
  N_ACTIVATE = 0x50, N_NOP = 0xFF,
  NR_CONFIG = 0x00, NR_EN_AA = 0x01, NR_EN_RXADDR = 0x02, NR_SETUP_AW = 0x03, NR_RF_CH = 0x05, NR_RF_SETUP = 0x06,
  NR_STATUS = 0x07, NR_ADDR_P1 = 0x0B, NR_ADDR_P2 = 0x0C, NR_PW_P1 = 0x12, NR_PW_P2 = 0x13, NR_FIFO = 0x17,
  NR_DYNPD = 0x1C, NR_FEATURE = 0x1D, NR_CONFIG_RX = 0x0F, NR_RX_DR = 0x40,
};
#endif
