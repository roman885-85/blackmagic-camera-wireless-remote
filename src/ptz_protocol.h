#pragma once
// Протокол поворотної голови (китайський модуль з радіо nRF24): як рух перетворюється на радіопакет.
//
// Протоколи — у PROTOCOLS (ptz_protocol.cpp): радіопараметри модуля, кодування руху й «стоп», період повтору.
// Є: Zifon YT1500Pro (01.12.2026).
// Усе інше вже працює: драйвер nRF24, повтор команди під час руху, автозупинка без команд, HTTP API, веб, налаштування.
#include <Arduino.h>

#include "nrf24.h"

struct PtzProtocol {
  const char* id;            // коротке ім’я для налаштувань і API
  const char* name;          // назва для людей
  uint16_t repeatMs;         // як часто повторювати команду, поки голова рухається (такі модулі зупиняються без пакетів)
  uint8_t stopRepeats;       // скільки разів надіслати «стоп» (пакет може загубитися)
  bool hasZoom;              // модуль керує й зумом (додасться пізніше)
  // Радіопараметри модуля (канал, швидкість, адреса…). nullptr — беруться з налаштувань (веб → Поворотна голова → Радіо).
  void (*radio)(nrf::Radio& r);
  // Закодувати рух: pan/tilt/zoom — швидкості −1..+1 (0 — стоїть). Повертає довжину пакета або 0.
  uint8_t (*encode)(float pan, float tilt, float zoom, uint8_t* out, uint8_t max);
};

const PtzProtocol* ptzProtocols(int& count);   // перелік відомих протоколів
// Zifon: код осі, що стоїть, поки їде друга: false — 00, як у рідного пульта (типово); true — 01 (без поштовху осі, що стала).
void ptzYtIdle(bool one);
bool ptzYtIdle();
const PtzProtocol* ptzProtocolById(const String& id);
