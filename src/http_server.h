#pragma once
// HTTP-сервер моста на вбудованому сервері ESP-IDF (esp_http_server) замість Arduino WebServer.
//
// Чому: Arduino WebServer обслуговує одне з’єднання за раз — клієнт, що відкрив з’єднання й мовчить (браузери, Electron,
// Android WebView так «наперед» з’єднуються; телефон, що вийшов із Wi-Fi, лишає «мертве» з’єднання), зупиняв міст для ВСІХ
// на 5 с (перевірено 30.11: запит чекав 4,6 с; тайм-аут клієнта 3 с → «немає зв’язку»).
// esp_http_server слухає всі сокети одразу (мовчазні нікого не тримають), тримає з’єднання між опитуваннями (keep-alive),
// закриває найстаріше непотрібне, коли сокети скінчилися, а TCP keep-alive прибирає «мертвих» клієнтів.
//
// Інтерфейс схожий на WebServer, щоб обробники лишилися простими. Обробники виконуються в одній задачі сервера по черзі,
// тож «поточний запит» — глобальний.
#include <Arduino.h>

#include <functional>

namespace http {

enum Method : uint8_t { GET = 1, POST = 2, OPTIONS = 4, ANY = 7 };

using Handler = std::function<void()>;
// Потокове тіло запиту (оновлення прошивки): спершу виклик first=true без даних (підготовка, тіло ще не читалося),
// далі шматки файла (multipart розбирається тут), наприкінці last=true (total=0 — обрив).
// Повертає false — перервати прийом.
using BodySink = std::function<bool(const uint8_t* chunk, size_t len, size_t done, size_t total, bool first, bool last)>;

void on(const char* path, uint8_t methods, Handler fn);
void onBody(const char* path, BodySink sink, Handler done);       // POST з великим тілом (потоком, не в пам’ять)
void onNotFound(Handler fn);
bool begin(uint16_t port = 80);

// ---- усередині обробника
uint8_t method();
String path();
uint32_t remoteAddr();              // IPv4 клієнта (як у мережевому порядку), 0 — невідомо
String arg(const char* name);       // параметр із рядка запиту або форми; "plain" — сире тіло (POST, до 8 КБ)
bool hasArg(const char* name);
String header(const char* name);
void sendHeader(const char* name, const String& value);
void sendHeader(const char* name, const char* value);   // обидва рядки — літерали: без копії в купі
void send(int code, const char* type = nullptr, const String& body = String());
void send(int code, const char* type, const uint8_t* data, size_t len);
// велика відповідь частинами: довжина відома наперед; частина (до 1,4 КБ) — один пакет; false — відповідь урвано
bool beginParts(int code, const char* type, size_t total);
bool sendPart(const void* data, size_t len);
void endParts();

struct Stats { uint32_t requests, errors, opened; };   // запитів, помилок, з’єднань відкрито всього
Stats stats();

// Пам’ять на межі (net_watch.cpp): закрити всі веб-з’єднання; повертає, скільки їх було.
size_t dropClients();

}  // namespace http
