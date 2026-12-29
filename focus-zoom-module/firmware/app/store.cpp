// Налаштування: дві копії в «EEPROM» (0 і 64), пишеться по черзі; зникло живлення посеред запису — лишається попередня.
#include "app.h"

Cfg cfg;
uint8_t g_rev = 0;
bool g_dirty = false;
static uint8_t s_slot = 1;                                // де лежить чинна копія; наступний запис — в іншу

void storeDefaults() {
  const uint8_t seq = cfg.seq, lang = cfg.lang, r3 = cfg.r3;   // номер — щоб нова копія «перемогла»; мова — людини, а не кілець
  memset(&cfg, 0, sizeof cfg);
  cfg.seq = seq; cfg.lang = lang; cfg.r3 = r3;
  cfg.knob = 1;
  for (uint8_t i = 0; i < 2; i++) { cfg.ax[i].vmax = 500; cfg.ax[i].cs = 3; cfg.ax[i].csh = 1; cfg.ax[i].sm = 4; }   // ≈120 / 60 мА: 28BYJ-48 ~100 Ом
  cfg.accel = 1500;
  cfg.ch = 82; cfg.pwr = 3;                               // 2482 МГц, 1 Мбіт/с (rate 0): осторонь голови, Wi-Fi й Bluetooth
  cfg.contrast = 7;
  static const uint8_t A[5] PROGMEM = {0x42, 0x5A, 0x4F, 0x4F, 0x4D};   // «BZOOM» — адреса модуля зуму в мосту
  memcpy_P(cfg.addr, A, 5);
}

bool storeLoad() {
  const uint8_t s = r_cfg_load(&cfg);                     // резидент перевіряє мітку й CRC, версію — ми
  if (s > 1 || cfg.ver != 1) { memset(&cfg, 0, sizeof cfg); storeDefaults(); return false; }
  s_slot = s;
  if (!cfg.ax[0].sm) {                                    // записала прошивка 1–2 (плавності там не було): на свій канал
    cfg.ax[0].sm = cfg.ax[1].sm = 4;
    if (cfg.ch == 10 && cfg.rate == 2) { cfg.ch = 82; cfg.rate = 0; }
    changed();
  }
  uiClamp();
  return true;
}

void storeSave() {
  motionFlip();                                           // реверс і місце кільця — лише разом
  s_slot ^= 1;
  cfg.magic = 0xF21A; cfg.ver = 1;
  cfg.seq++;
  cfg.crc = r_crc8(&cfg, 63);
  r_ee_write(s_slot ? 64 : 0, &cfg, 16);
  g_dirty = false;
}

void changed() { g_dirty = true; g_rev ^= 0x20; }
