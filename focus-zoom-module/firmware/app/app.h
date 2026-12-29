#pragma once
// FZ-1 — програма блока (прошивка 3). Плата Nano LGT8F328P, 32 МГц; без ядра Arduino: свої регістри, асемблер там, де важать
// час і пам’ять (step.S — кроки й ручка, резидент — радіо, екран, «EEPROM»). Розділ пам’яті й функції резидента — ../common/fz1.h.
#include "../common/fz1.h"

#define FZ_FW 3                          // номер прошивки у відповіді мосту; 1 — 08.12.2026, 2 — 25.12.2026, 3 — оновлення по радіо
#define USTEP 8                          // мікрокрок TMC2209 (1/8, усередині — інтерполяція до 1/256)
#define ENC_PER_DETENT 4                 // переходів квадратури на клацання EC11

typedef const char* Txt;                 // пара «українська\0English\0» у флеші, CP1251

// ---- step.S: такт 40 кГц
struct Dda { uint8_t rate[3]; uint8_t frac[2]; int32_t pos; } __attribute__((packed));   // rate — ±мікрокроків за такт × 65536
extern "C" {
extern volatile Dda g_dda[2];            // 0 — зум, 1 — фокус; місце = pos + frac / 65536 мікрокроків
extern volatile uint16_t g_ms;           // мілісекунди, по колу
extern volatile int8_t g_enc;            // переходи ручки з останнього encTake()
extern volatile uint8_t g_busy, g_miss;  // рух зайнятий: motionTick пропущено стільки разів
void motionTick();                       // щомілісекунди, з переривання (кроки в цей час ідуть далі)
uint16_t isqrt30(uint32_t x);            // ціла частина кореня, x < 2^30
}
uint16_t now16();                        // g_ms неподільно
static inline bool past(uint16_t t0, uint16_t ms) { return (uint16_t)(now16() - t0) >= ms; }

// ---- налаштування (store.cpp)
extern Cfg cfg;
extern uint8_t g_rev;                    // біт 5 міняється з кожною зміною налаштувань — міст перечитує їх
extern bool g_dirty;                     // змінено, ще не записано
bool storeLoad();                        // false — записів немає: типові
void storeDefaults();
void storeSave();                        // процесор стоїть ≈12 мс: лише коли мотори стоять
void changed();                          // налаштування змінено: записати, коли осі стануть, і сказати мосту
static inline uint8_t smooth(uint8_t ax) { const uint8_t s = cfg.ax[ax].sm; return s ? (uint8_t)(s - 1) : 3; }
static inline bool axOn(uint8_t ax) { return cfg.mode != (ax == AX_F ? 2 : 1); }   // режим: 1 — лише фокус, 2 — лише зум

// ---- рух (motion.cpp)
enum : uint8_t { SRC_NONE, SRC_LOCAL, SRC_RADIO, SRC_CONSOLE };
#define SM_OWN 255                       // плавність — з налаштувань осі
void motionBegin();
void motionReady(uint8_t ax, bool ready);                            // драйвер готовий; ні — вісь стоїть, команди відкидаються
bool motionIsReady(uint8_t ax);
int32_t motionPos(uint8_t ax);                                       // мікрокроки
uint16_t motionPos10k(uint8_t ax);                                   // 0..10000 між межами; 0xFFFF — меж немає
bool motionMoving(uint8_t ax);
void motionSpeed(uint8_t ax, int16_t v, uint8_t src);                // −10000..10000 = 0,01 % найбільшої; 0 — плавно стоп
bool motionGoto(uint8_t ax, uint16_t p10k, uint16_t v, uint8_t sm, uint8_t src);   // у точку (потрібні межі)
void motionJog(uint8_t ax, int32_t d);                               // ручка: зсунути ціль на d мікрокроків
void motionStop(uint8_t ax);                                         // швидко, але без ривка
void motionHalt(uint8_t ax);                                         // негайно (зникло живлення)
void motionFree(uint8_t ax, bool on);                                // без меж, поки їх задають
void motionFlip();                                                   // реверс змінили: осі, що стоять, перевернути (часто)
bool motionLocal(uint8_t ax);                                        // ручку крутили менше секунди тому
int8_t encTake();                                                    // клацання ручки

// ---- драйвери моторів (tmc.cpp)
extern uint8_t g_tmcOk;                  // біт 0 — зум відповів і налаштований, біт 1 — фокус
void tmcSlaves();                        // пауза перед відповіддю — обом, поки їх ще не читали
bool tmcInit(uint8_t ax);
bool tmcCheck(uint8_t ax);               // живий і не перезапускався
void tmcCurrent(uint8_t ax);
bool tmcRead(uint8_t ax, uint8_t reg, uint32_t& v);

// ---- радіо (radio.cpp)
extern bool g_radio;                     // модуль є
extern uint16_t g_rxBad;                 // відкинуто (чужі, зіпсовані)
extern uint32_t g_rxN;
extern uint8_t g_rxProto;                // 0 — ще нічого, 1 або 2
bool radioBegin();
void radioPoll();
void radioCheck();                       // щосекунди
extern bool g_link;                      // міст чути (менше секунди тому)
void radioPacket(uint8_t pipe, const uint8_t* d, uint8_t n);
uint8_t radioStatus(uint8_t* out);       // 11 байтів
uint8_t radioInfo(uint8_t* out);         // 32 байти
void radioDump();

// ---- живлення, драйвери, консоль (main.cpp)
extern uint16_t g_mv;                    // напруга моторів, мВ (показ)
extern bool g_vinOk, g_trust;            // живлення є; місце кілець не втрачено
uint16_t adcRead(uint8_t ch);            // 12 біт, 1 мВ на одиницю
void applyCurrents();                    // записати струми, коли осі стануть
void enterLoader(uint8_t why) __attribute__((noreturn));
void driversReset();                     // налаштувати драйвери заново (змінився режим роботи)
void say(const char* pgm);               // консоль
void sayNum(int32_t v);
void sayHex(uint32_t v, uint8_t digits);

// ---- екран і меню (ui.cpp)
enum : uint8_t {                         // пункти меню; значення мають від I_MODE до I_LANG
  I_LIM_F, I_LIM_Z, I_MODE, I_VMAX_F, I_VMAX_Z, I_SM_F, I_SM_Z, I_ACCEL, I_INV_F, I_INV_Z, I_CS_F, I_CS_Z, I_KNOB, I_ENC, I_CH, I_RATE,
  I_CONTRAST, I_FLIP, I_LANG, I_POS, I_INFO, I_RESET, I_EXIT, NITEMS
};
void uiBegin(bool updated);              // updated — перший запуск цієї прошивки: заставка скаже «оновлено»
void uiTick();
bool uiEditing();                        // значення саме змінюють — не записувати
void uiClamp();                          // налаштування з «EEPROM» — у дозволені межі
void uiFlip(uint8_t ax, int32_t sum);    // лік осі перевернуто: місце p стало sum − p
int16_t getVal(uint8_t it);
void setVal(uint8_t it, int16_t v);
void rangeOf(uint8_t it, int16_t& lo, int16_t& hi, int16_t& st);
char* dec(char* b, int32_t v);           // число десяткове; повертає кінець рядка
extern bool g_oled;
