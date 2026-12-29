#pragma once
// Блок FZ-1 — фокус і зум мотором на об’єктиві (focus-zoom-module/): пошук, рух, налаштування і ОНОВЛЕННЯ його прошивки по
// радіо nRF24. Тут лише протокол і стан — без FreeRTOS, String і NVS: той самий файл перевіряється на комп’ютері разом зі
// справжнім двійковим файлом блока (focus-zoom-module/firmware/sim). Кличе все це задача ptz (ptz.cpp) під своїм блокуванням.
//
// Адреса — як у модуля зуму, але останній байт ^ 0x7F; довжина змінна (DPL); відповідь блока — у підтвердженні (ACK payload).
//   міст → блок:  [0xB3, номер, команда, …, XOR]
//     1 MOVE   [зум int8 %, фокус int8 %, маска осей]                                прошивки блока 1–2
//     2 STOP   [маска]
//     3 GOTO   [вісь, положення u16 0..10000, швидкість %]
//     4 POLL
//     5 MOVE16 [зум i16, фокус i16 — по 0,01 %, маска]                               далі — прошивка блока 3 і новіші
//     6 GOTO16 [вісь, положення u16, швидкість u16 по 0,01 %, плавність 0..10 або 255 — своя]
//     7 SET    [що, значення u16]            що: див. Key
//     8 INFO                                 наступна відповідь — 0xB8
//     9 UPDATE ['F', 'Z', 'U']               зупинити мотори, зберегти положення й перейти в завантажувач
//   блок → міст:  [0xB4, номер, прапорці, зум u16, фокус u16, живлення ×0,1 В, прошивка, прапорці2, XOR]
//     прапорці:  0/1 — межі зуму/фокуса задані, 2/3 — їде, 4/5 — драйвер відповідає, 6 — живлення моторів є, 7 — крутять ручку
//     прапорці2: 0 — положенню не вірити, 1 — команди моста вимкнені на блоці, 2/3 — вісь зуму/фокуса вимкнена (режим роботи),
//                4 — уміє оновлюватися по радіо, 5 — змінюється з кожним збереженням налаштувань (питати INFO знову)
//   блок → міст:  [0xB8, номер, прошивка, резидент, залізо, режим, плавність ×2, vmax ×2 u16, розгін u16, струм ×2, хід ×2 u16,
//                  мова, версія ×9, драйвери, XOR] — 32 байти
//   завантажувач блока (focus-zoom-module/firmware/boot): [0xB5, …], [0xB6, …] → [0xB7, …]; опис — у boot.S
#include <stdint.h>

namespace fz {

enum : uint8_t { ZOOM = 0, FOCUS = 1 };
enum Key : uint8_t { K_MODE = 0, K_SM_Z = 1, K_SM_F = 2, K_VMAX_Z = 3, K_VMAX_F = 4, K_ACCEL = 5, K_LANG = 6, K_COUNT = 7 };

struct Info {                                  // відповідь INFO; got = false — прошивка 1–2 або ще не відповів
  bool got; uint8_t fw, res, hw, mode, sm[2], cs[2], lang, drv; uint16_t vmax[2], accel, span[2]; char ver[10]; uint32_t at;
};
struct Status { uint8_t b[11]; uint32_t at; }; // остання відповідь 0xB4; at = 0 — ще не було
struct Boot { bool on; uint8_t seq, state, last, err, res, hw, why; uint32_t at; };   // блок у завантажувачі
struct State {
  bool present; uint32_t seenAt, foundAt, ok, noack; float v[2];
  Status st; Info info; Boot boot;
};
const State& state();

// Радіо: свій канал блока (типово 82 — 2482 МГц, вище за Wi-Fi і Bluetooth; 1 Мбіт/с) і канал голови — там шукаємо блоки з
// прошивками 1–2. Голова та блок одного пакета не поділять (у голови формат виробника), тож пакети чергуються: пакет блока
// іде одразу за пакетом голови й уміщується в її паузу.
void setAddr(const uint8_t zoomAddr[5]);
void setRadio(uint8_t ch, uint8_t rate, uint8_t headCh, uint8_t headRate);
bool usable();                                 // блок працює: приймає рух (не завантажувач і не оновлення)
// Передає лише task(): поки голова їде — кликати одразу після її пакета, не частіше (так її ритм не збивається).
void task(uint32_t now, bool headMoving, bool listening);
void speed(int ax, float v);                   // −1..1; 0 — м’яка зупинка (за плавністю блока)
bool idle();                                   // жодна вісь не їде від команд моста
void stop();                                   // «Стоп»: обидві осі, швидко, разом із ходом у точку
void rest(int ax);                             // одна вісь: зі швидкістю чи «у положення» — плавно зупинитися
const char* go(int ax, float pos, float speed, int smooth);    // "" / no_unit / no_limits / axis_off / axis
const char* set(uint8_t key, uint16_t val);    // "" / no_unit / old_fw / key
int json(char* out, int cap);                  // «fz» у /api/ptz

// ---- оновлення прошивки блока. Образ (.fz1) лежить у розділі флешу моста (fz_store); тут — лише передача.
enum Phase : uint8_t { U_IDLE, U_WAIT, U_BEGIN, U_DATA, U_PAGE, U_END, U_START, U_DONE, U_FAIL };
struct Image { bool ok; uint16_t size, crc; uint8_t hw, api, fw; char ver[13], date[9]; const char* err; };
Image imageCheck();                            // прочитати й перевірити збережений образ
const char* updStart();                        // "" / no_unit / old_fw / image / busy
void updCancel();                              // поки блок ще не почав приймати
bool updating();
Phase updPhase(); int updPct();                // помилки: no_answer, hw, radio, flash, no_start, version
const char* updErr();

// Дає платформа (fz_store.cpp; на стенді — файл):
bool imgRead(uint32_t off, void* dst, uint32_t n);
void note(const char* what);                   // рядок у журнал

}  // namespace fz
