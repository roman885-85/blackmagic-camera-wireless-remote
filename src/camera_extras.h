#pragma once
// Додаткові можливості камери в мості (01.12.2026): фокус A/B/C з плавним переходом, сцени 1–10 (знімок налаштувань групами й повернення одним
// натисканням), блокування налаштувань під час запису. Усе зберігається в мості (NVS) — спільне для веба й програм.
#include <Arduino.h>

void extrasBegin();
void extrasTick();                                  // з loop(): перехід фокуса
String extrasJson();                                // GET /api/camx
// Дії (GET /api/camx?…): повертає "" або код помилки
String extrasOp(const std::function<String(const char*)>& arg, const std::function<bool(const char*)>& has);
// Для кожного пакета до камери (з веба, програм, плати): extrasLocked — true, пакет не можна під час запису;
// extrasTrack — облік положення фокуса, лише для пакетів, які справді прийнято в чергу.
bool extrasLocked(const uint8_t* pkt);
bool extrasLockActive();                            // іде запис, і налаштування на цей час заблоковано
void extrasTrack(const uint8_t* pkt);
