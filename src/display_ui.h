#pragma once
#include <Arduino.h>

void uiBegin();
void uiLoop();
void uiShowMessage(const char* msg);   // всплывающее сообщение на 2 секунды
String bridgeIp();                     // реализовано в main.cpp
bool uiDebugGo(const String& name);   // служебно: перейти на экран (для снимков / показа)
bool uiEnglish();                     // язык экрана: true — English, false — українська
void uiOtaProgress(int pct);            // показать ход обновления прошивки (−1 — скрыть)
