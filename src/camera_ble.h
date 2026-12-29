#pragma once
#include "bmd_protocol.h"
#include "camera_state.h"

void cameraBleBegin();
void cameraBleStop();                      // перед перезапуском моста: роз’єднатися з камерою як годиться
bool cameraSend(const bmd::Packet& p);     // поставить команду в очередь на отправку
bool cameraSubmitPin(uint32_t pin);        // ввести 6-значный PIN, показанный камерой
void cameraForgetPairing();                // удалить все сохранённые сопряжения
const char* bleStateName(BleState s);      // "scanning", "connected", ...
const char* bleStateLabel(BleState s);     // ASCII-подпись для дисплея

// ---- Прозрачный мост: любые пакеты протокола Blackmagic Camera Control ----
// data — один или несколько пакетов подряд ([dest][len][cmd][res] + len байт данных + добивка до 4).
// Возвращает число принятых пакетов, -1 — разметка неверна, -2 — камера не подключена, -3 — заблокировано во время
// записи, -4 — очередь на камеру полна (клиенту стоит повторить через ~0,15 с).
int cameraSendRaw(const uint8_t* data, size_t len);

// Радіо в Wi-Fi і Bluetooth одне. cameraLinking — з’єднання саме встановлюється або йде перший набір значень (не довше 30 с):
// мережу тим часом не чіпати. cameraHoldScan — стільки мілісекунд не шукати камеру (пошук, що триває, — спинити).
bool cameraLinking();
void cameraHoldScan(uint32_t ms);
// Перевірка радіо: ms мілісекунд слухати оголошення, які шлють модулі nRF24 моста й блока FZ-1 (ble_beacon.h), — з'єднання з камерою
// при цьому триває. false — зараз не можна: камеру шукають або вона саме з'єднується.
bool cameraEar(uint32_t ms);
int cameraEarJson(char* out, int cap);     // {"on":…,"own":[[скільки, середнє дБм, найменше, найбільше] ×3 канали],"unit":[…]}

// Питание камеры (характеристика Camera Status): включить/выключить подключённую камеру
bool cameraPower(bool on);

// Сведения с камеры (пусто / 0xFF, пока не прочитаны)
const char* cameraModel();                 // «Pocket Cinema Camera 4K»
const char* cameraProtocol();              // версия протокола камеры (CCU)
uint8_t cameraStatusFlags();               // биты: 1 питание, 2 подключена, 4 сопряжена, 8 версии, 0x10 данные, 0x20 готова; 0xFF — неизвестно
bool cameraTimecodeRaw(uint8_t out[4]);    // последние 4 байта таймкода (BCD) как пришли; false, если ещё не приходил

// Переподписаться на данные камеры: камера пришлёт «начальный пакет» со всеми значениями заново
bool cameraResync();
uint32_t cameraRxCount();   // сколько уведомлений получено от камеры (для диагностики)
String cameraDiagJson();    // очередь на камеру и обрывы Bluetooth — для /api/diag
