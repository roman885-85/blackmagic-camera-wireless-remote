#include "store.h"
#include <EEPROM.h>              // библиотека E2PROM ядра lgt8fx: lgt_eeprom_readSWM / writeSWM

static_assert(sizeof(Cfg) == 64, "Cfg must be 64 bytes");

Cfg cfg;
static const uint16_t MAGIC = 0xF21A;

static uint8_t crc8(const uint8_t* d, uint8_t n) {
  uint8_t c = 0xFF;
  while (n--) {
    c ^= *d++;
    for (uint8_t i = 0; i < 8; i++) c = (c & 0x80) ? (uint8_t)((c << 1) ^ 0x31) : (uint8_t)(c << 1);
  }
  return c;
}

static uint8_t s_slot = 0;       // ячейка, где лежит нынешняя копия (следующая запись — в другую)

void storeDefaults() {
  const uint8_t seq = cfg.seq;   // номер не сбрасывать: иначе при загрузке «победит» старая копия
  const uint8_t lang = cfg.lang; // язык тоже остаётся: его выбирают для человека, а не для колец
  memset(&cfg, 0, sizeof cfg);
  cfg.seq = seq; cfg.lang = lang;
  cfg.magic = MAGIC;
  cfg.ver = 1;
  cfg.knob = 1;
  for (uint8_t i = 0; i < 2; i++) {
    cfg.ax[i].vmax = 500;
    cfg.ax[i].cs = 3;            // ≈ 120 мА — 28BYJ-48, переделанный в биполярный (обмотка ~100 Ом)
    cfg.ax[i].csh = 1;           // ≈ 60 мА в покое
  }
  cfg.accel = 1500;
  cfg.ch = 10; cfg.rate = 2; cfg.pwr = 3;   // как у головы Zifon в мосту: канал 10, 250 кбит/с
  cfg.contrast = 7;
  static const uint8_t A[5] = {0x42, 0x5A, 0x4F, 0x4F, 0x4D};   // «BZOOM» — адрес модуля зума в мосту
  memcpy(cfg.addr, A, 5);
}

static bool valid(const Cfg& t) {
  return t.magic == MAGIC && t.ver == 1 && crc8((const uint8_t*)&t, sizeof t - 1) == t.crc;
}

bool storeLoad() {
  Cfg a, b;
  lgt_eeprom_readSWM(0, (uint32_t*)&a, sizeof a / 4);
  lgt_eeprom_readSWM(sizeof a, (uint32_t*)&b, sizeof b / 4);
  const bool va = valid(a), vb = valid(b);
  if (!va && !vb) return false;
  const bool useB = vb && (!va || (int8_t)(b.seq - a.seq) > 0);
  cfg = useB ? b : a;
  s_slot = useB ? 1 : 0;
  return true;
}

void storeSave() {
  s_slot ^= 1;
  cfg.seq++;
  cfg.crc = crc8((const uint8_t*)&cfg, sizeof cfg - 1);
  lgt_eeprom_writeSWM(s_slot ? sizeof cfg : 0, (uint32_t*)&cfg, sizeof cfg / 4);
}
