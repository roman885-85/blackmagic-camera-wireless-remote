#pragma once
#include <Arduino.h>

// Хранилище «последнее известное значение каждого параметра камеры» (ключ — категория.параметр).
// Камера присылает значения по Bluetooth, мост кладёт их сюда «как есть» (сырые байты);
// клиенты (Mac/Windows/Android/браузер) забирают по сети только то, что изменилось
// (GET /api/state?since=<seq>) и сами разбирают значения по таблице параметров протокола.
//
// seq растёт на 1 при каждом изменении; epoch — при каждом новом подключении к камере
// (клиент, увидев новый epoch, сбрасывает своё состояние и читает всё заново).

struct StoreEntry {
  uint8_t cat, param, type, len;
  uint8_t data[56];
  uint32_t seq;
  uint32_t epoch;   // в какой сессии (подключении к камере) значение получено в последний раз
};

void storeBegin();                       // найпершим у setup(): веб і Link відповідають клієнтам іще до старту Bluetooth
void storeNewSession();                  // новое подключение к камере: epoch++ (значения остаются)
void storePut(uint8_t cat, uint8_t param, uint8_t type, const uint8_t* data, uint8_t len);
uint32_t storeSeq();
uint32_t storeSeqOf(uint8_t cat, uint8_t param);   // номер останньої зміни параметра (0 — камера його не повідомляла)
bool storeText(uint8_t cat, uint8_t param, char* out, size_t size);
bool storeRaw(uint8_t cat, uint8_t param, uint8_t* type, uint8_t* out, size_t size, uint8_t* len);   // сирі байти значення   // рядкове значення (тип 5), напр. 12.12 — дистанція фокуса
uint32_t storeEpoch();
int storeCount();
// Дописывает в out JSON-массив записей с seq > since: [[cat,param,type,"hex",fresh],...]
// fresh = 1, если камера сообщила значение в текущем подключении; 0 — значение с прошлого подключения (могло устареть)
void storeAppendJson(String& out, uint32_t since);
// Для BMPCC Link (UDP): записи з seq > since двійково [cat,param,type,fresh,len,data…], починаючи з індексу *pos.
// Пише в out до cap байт; повертає кількість записаних; *pos = індекс, з якого продовжити (== storeCount() — усе).
int storeAppendBin(uint8_t* out, size_t cap, size_t* used, uint32_t since, int* pos);
