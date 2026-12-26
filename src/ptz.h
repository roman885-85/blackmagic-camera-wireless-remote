#pragma once
#include <stdint.h>

extern volatile uint32_t g_heapLow;   // мінімум вільної купи з останнього скидання (заміряє задача ptz раз на 5 мс)
// Поворотна голова через радіомодуль nRF24: стан, рух із повтором команди, автозупинка, сирі пакети, прийом, сканер.
#include <Arduino.h>
#include <functional>

void ptzBegin();                                     // драйвер nRF24 + налаштування з NVS + задача керування
bool ptzPresent();                                   // модуль nRF24 відповідає
bool ptzReady();                                     // модуль є і протокол голови заданий — можна рухати

// Швидкості −1..+1. Клієнт має повторювати команду щонайменше раз на 0,6 с, поки тримає джойстик:
// без команд голова зупиняється сама («мертва рука» — обірвався Wi-Fi чи закрили сторінку).
// Повертає "" або код причини: no_module / no_protocol.
// seq — номер команди клієнта (старі від того самого пристрою src — його IP — відкидаються); deadmanMs 0 — 1 с
// focus — швидкість фокуса −1..1 для блока FZ-1 (зум теж іде йому, якщо блок є); без блока ігнорується
const char* ptzMove(float pan, float tilt, float zoom, uint32_t seq = 0, uint16_t deadmanMs = 0, uint32_t src = 0, float focus = 0);
// Блок FZ-1: axis 0 — зум, 1 — фокус: у положення pos 0..1 між межами зі швидкістю speed %; axis −1 — стоп обох.
// "" або помилка: no_module / no_unit (блока не чути) / no_limits (межі не задані на блоці) / axis
const char* ptzLens(int axis, float pos, int speed);
bool ptzStop(uint32_t seq = 0, uint32_t src = 0);
String ptzDiagJson();                                // лічильники: «мертва рука», непідтверджені «стоп», спізнілі команди

const char* ptzSendRaw(const uint8_t* data, uint8_t len);   // один пакет «як є»; результат: ok / noack / timeout / no_module
void ptzListen(bool on);                                    // прийом на адресі з налаштувань (журнал — ptzRxJson)

// Налаштування з параметрів HTTP (ch, rate, pwr, addr, payload, crc, ack, retries, proto); зберігаються в NVS.
// Повертає "" або опис помилки.
String ptzConfigure(const std::function<String(const char*)>& arg, const std::function<bool(const char*)>& has);

String ptzStatusJson();
String ptzRxJson(uint32_t since);
String ptzScanJson(int sweeps);

// Рух за програмою: 10 банків (0..9) до 16 точок у NVS; положення голови — розрахунок моста (лише за підтвердженими
// пакетами), який програма, що бачить картинку камери, уточнює через ptzSee. Ручний рух чи «стоп» перебивають програму.
String ptzBankJson(int bank);   // {"bank":b,"points":[[pan,tilt,speed,accel,smooth,hold,time],…],"eta":[секунд до точки,…]}
String ptzPointOp(int bank, const String& op, int i, const std::function<String(const char*)>& arg, const std::function<bool(const char*)>& has);
const char* ptzRun(int bank, int step = 0, bool only = false, bool eye = false);   // "" / no_module / no_protocol / bank / empty
void ptzSetLoop(bool on);
void ptzPut(float pan, float tilt);                                   // голова зараз стоїть саме тут (0, 0 — «тут нуль»)
bool ptzSee(float pan, float tilt, uint32_t ageMs);                   // за картинкою голова ageMs тому була тут; false — не прийнято
void ptzSetCal(float panDegPerSec, float tiltDegPerSec, bool factory = false);   // °/с на найбільшій ступені; factory — заводські
// Доведення: idle — код осі, що стоїть, поки їде друга (0 — 00, як пульт; 1 — 01; −1 — не міняти); creep — на скільки градусів
// ще сповзає вісь, що стала, поки друга їде (0..3; від’ємне — заводське; NaN — не міняти). Зберігається в «ptzm».
void ptzSetTune(int idle, float creepPan, float creepTilt);
