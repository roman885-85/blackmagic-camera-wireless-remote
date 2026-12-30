#include "http_server.h"

#include "net_watch.h"
#include "camera_state.h"
#include "mem.h"
#include <NimBLEDevice.h>

#include <esp_http_server.h>
#include <lwip/sockets.h>

#include <vector>

namespace http {
static void bigBegin();   // велика передача: без Bluetooth-скану (визначено нижче)
static void bigEnd();
namespace {

struct Route {
  const char* path = "";          // літерал (http::on завжди з рядковою константою)
  uint8_t methods = 0;
  Handler fn;
  BodySink sink;
  Handler done;
  bool streamed = false;
};

std::vector<Route> g_routes;
Handler g_notFound;
httpd_handle_t g_srv = nullptr;

// Поточний запит (обробники виконуються по черзі в одній задачі сервера)
struct Ctx {
  httpd_req_t* req = nullptr;
  std::vector<std::pair<String, String>> args;
  // httpd_resp_set_hdr тримає вказівники: рядки живуть до кінця запиту. Фіксований масив, а не deque: deque на КОЖЕН
  // запит одразу брав ~0,5 КБ купи, і під потоком запитів (керування головою, 01.12.2026) malloc не вдався →
  // bad_alloc → abort → перезавантаження моста.
  String keep[8];
  uint8_t nkeep = 0;
  struct Hdr { const char* name; const char* value; } hdr[10];         // заголовки відповіді: складаємо її самі (putHead)
  uint8_t nhdr = 0;
  String path;
  uint8_t method = 0;
  bool sent = false, parts = false;
  bool broken = false;                       // відповідь не дійшла до кінця: з’єднання закрити, щоб клієнт не чекав решти
};
Ctx* C = nullptr;

volatile uint32_t s_requests = 0, s_errors = 0, s_open = 0;
bool s_begun = false;                        // відповідь на поточний запит уже почали слати (Ctx після виключення вже немає)

const char BUSY[] = "HTTP/1.1 503 Service Unavailable\r\nContent-Type: text/plain\r\nContent-Length: 4\r\nRetry-After: 1\r\n"
                    "Access-Control-Allow-Origin: *\r\n\r\nbusy";

const char* statusLine(int code) {
  switch (code) {
    case 200: return "200 OK";
    case 204: return "204 No Content";
    case 304: return "304 Not Modified";
    case 503: return "503 Service Unavailable";
    case 400: return "400 Bad Request";
    case 403: return "403 Forbidden";
    case 404: return "404 Not Found";
    case 409: return "409 Conflict";
    case 413: return "413 Payload Too Large";
    case 423: return "423 Locked";              // «налаштування заблоковано під час запису» (до 24.12.2026 ішло як 500)
    default: return "500 Internal Server Error";
  }
}

// Уся відповідь — ОДНИМ записом у сокет. httpd_resp_send шле рядок стану, тіло й кожен заголовок окремо (сам заголовок —
// чотирма шматками), а з TCP_NODELAY такі шматки йдуть своїми пакетами. Виміряно 25.12.2026: 5–7 пакетів на відповідь у
// 450 байтів, і наступні 0,2–0,4 с губилося 10–45 % усього іншого — рух голови й відповіді програмам теж. На порожню
// сторінку (один пакет) — нічого.
const size_t SEG = 1436;                       // найбільший сегмент TCP (CONFIG_LWIP_TCP_MSS)
struct Out {
  char* p; size_t cap; size_t n = 0;
  Out(char* b, size_t c) : p(b), cap(c) {}
  void put(const char* s, size_t k) { if (k && n + k <= cap) memcpy(p + n, s, k); n += k; }
  void put(const char* s) { if (s) put(s, strlen(s)); }
};
void putHead(Out& o, int code, const char* type, size_t len) {
  char num[12];
  ultoa((unsigned long)len, num, 10);
  o.put("HTTP/1.1 "); o.put(statusLine(code));
  if (type) { o.put("\r\nContent-Type: "); o.put(type); }
  o.put("\r\nContent-Length: "); o.put(num);
  for (uint8_t i = 0; i < C->nhdr; i++) { o.put("\r\n"); o.put(C->hdr[i].name); o.put(": "); o.put(C->hdr[i].value); }
  o.put("\r\n\r\n");
}
bool sendAll(const char* d, size_t n) {
  while (n) {
    const int r = httpd_send(C->req, d, n);
    if (r <= 0) { s_errors++; C->broken = true; return false; }
    d += r; n -= r;
  }
  return true;
}

int hexv(char c) { return c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1; }

String urlDecode(const char* s, size_t n) {
  String out;
  out.reserve(n);
  for (size_t i = 0; i < n; i++) {
    const char c = s[i];
    if (c == '+') out += ' ';
    else if (c == '%' && i + 2 < n + 0 && hexv(s[i + 1]) >= 0 && hexv(s[i + 2]) >= 0) { out += (char)(hexv(s[i + 1]) << 4 | hexv(s[i + 2])); i += 2; }
    else out += c;
  }
  return out;
}

void parseArgs(const char* q, size_t n) {
  size_t i = 0;
  while (i < n) {
    size_t j = i;
    while (j < n && q[j] != '&') j++;
    size_t eq = i;
    while (eq < j && q[eq] != '=') eq++;
    if (j > i) C->args.emplace_back(urlDecode(q + i, eq - i), eq < j ? urlDecode(q + eq + 1, j - eq - 1) : String());
    i = j + 1;
  }
}

// recv з повторами на тайм-аут (повільний Wi-Fi): <0 — помилка/обрив
int recvSome(httpd_req_t* req, char* buf, size_t len, int maxTries = 4) {
  for (int tries = 0; tries < maxTries; tries++) {
    const int r = httpd_req_recv(req, buf, len);
    if (r == HTTPD_SOCK_ERR_TIMEOUT) continue;
    return r;
  }
  return -1;
}

bool readBody(httpd_req_t* req, String& body) {
  size_t left = req->content_len;
  if (left > 8192) return false;
  body.reserve(left);
  char buf[512];
  while (left) {
    const int r = recvSome(req, buf, min(left, sizeof(buf)));
    if (r <= 0) return false;
    body.concat(buf, r);
    left -= r;
  }
  return true;
}

const uint8_t* findBytes(const uint8_t* hay, size_t n, const uint8_t* needle, size_t m) {
  if (m == 0 || n < m) return nullptr;
  for (size_t i = 0; i + m <= n; i++) if (hay[i] == needle[0] && memcmp(hay + i, needle, m) == 0) return hay + i;
  return nullptr;
}

// Тіло потоком. multipart/form-data (curl -F) — віддаємо лише вміст першого файла; інакше — тіло як є.
bool streamBody(httpd_req_t* req, const BodySink& sink, size_t& fileDone) {
  const size_t total = req->content_len;
  const String ct = header("Content-Type");
  String delim;
  if (ct.startsWith("multipart/form-data")) {
    const int b = ct.indexOf("boundary=");
    if (b < 0) return false;
    String bnd = ct.substring(b + 9);
    bnd.trim();
    if (bnd.startsWith("\"")) bnd = bnd.substring(1, bnd.length() - 1);
    delim = "\r\n--" + bnd;
    if (delim.length() > 80) return false;
  }
  const bool multipart = delim.length() > 0;
  // Буфери прийому (4,2 КБ) — з купи лише на час тіла (оновлення прошивки), а не статикою назавжди (02.12.2026)
  static const size_t BUF = 2048, WORK = 2048 + 96;
  struct Mem { uint8_t* p = (uint8_t*)malloc(BUF + WORK); ~Mem() { free(p); } } mem;
  if (!mem.p) { Serial.println("[HTTP] body: no memory for buffers"); return false; }
  char* const buf = (char*)mem.p;
  uint8_t* const work = mem.p + BUF;
  uint8_t carry[96];
  size_t carryLen = 0, got = 0;
  fileDone = 0;
  int state = multipart ? 0 : 1;          // 0 — заголовки частини, 1 — дані, 2 — кінець файла
  String head;
  bool first = false, ok = true;            // first уже був (підготовка в dispatch)
  auto emit = [&](const uint8_t* d, size_t n) {
    if (!n || !ok) return;
    fileDone += n;
    if (!sink(d, n, fileDone, total, first, false)) ok = false;
    first = false;
  };
  // Тіло (прошивка ~1,5 МБ) іде повільно й поривами: паузи по 8+ с, коли мовчить і пінг роутера (01.12.2026). Тож:
  // чекаємо даних до 6 × 3 с = 18 с; поки дані йдуть — сторож мережі не рве Wi-Fi (hold 20 с від останнього шматка), а
  // Bluetooth-скан камери не вмикається. Найдовша пауза — у журнал (видно, наскільки близько до межі).
  const uint32_t t0 = millis();
  uint32_t lastAt = t0, maxGap = 0, logAt = t0;
  auto alive = [&]() {
    const uint32_t now = millis();
    if (now - logAt >= 1000) {          // ДІАГНОСТИКА OTA 01.12: звичайна пам’ять (з неї Wi-Fi бере буфери прийому)
      logAt = now;
      Serial.printf("[HTTP] body %u KB, dram %u, big %u\n", (unsigned)(got / 1024), (unsigned)dramFree(), (unsigned)dramBig());
    }
    maxGap = max(maxGap, now - lastAt);
    lastAt = now;
    netWatchSawTraffic();
    netWatchHold(20000);                // чи зв’язок справді помер, вирішує тайм-аут прийому (18 с), а не сторож
    if ((int32_t)(g_httpBusyUntil - (now + 20000)) < 0) g_httpBusyUntil = now + 20000;
  };
  alive();
  while (got < total) {
    // Чекаємо даних до 6 × 3 с. Перепідключати Wi-Fi посеред тіла НЕ можна: розрив рве й це TCP-з’єднання (перевірено
    // 02.12.2026). Причиною пауз були замалі буфери прийому Wi-Fi (wifi_manager.cpp, __wrap_esp_wifi_init).
    const int r = recvSome(req, buf, min(total - got, BUF), 6);
    if (r <= 0) {
      Serial.printf("[HTTP] body broken at %u of %u bytes (recv %d), %u ms, longest pause %u ms\n", (unsigned)got, (unsigned)total, r,
                    (unsigned)(millis() - t0), (unsigned)max(maxGap, (uint32_t)(millis() - lastAt)));
      return false;
    }
    got += r;
    alive();
    const uint8_t* p = (const uint8_t*)buf;
    size_t n = r;
    if (state == 0) {
      const size_t before = head.length();
      head.concat((const char*)p, n);
      const int hdrEnd = head.indexOf("\r\n\r\n");
      if (hdrEnd < 0) { if (head.length() > 2048) return false; continue; }
      const size_t used = hdrEnd + 4 - before;      // скільки байтів цього шматка пішло на заголовки
      p += used; n -= used;
      state = 1;
      head = String();
    }
    if (state == 1 && !multipart) { emit(p, n); continue; }
    if (state == 1) {
      memcpy(work, carry, carryLen);
      memcpy(work + carryLen, p, n);
      const size_t wl = carryLen + n;
      const uint8_t* hit = findBytes(work, wl, (const uint8_t*)delim.c_str(), delim.length());
      if (hit) { emit(work, hit - work); state = 2; carryLen = 0; continue; }
      const size_t keep = min(wl, (size_t)delim.length() - 1);
      emit(work, wl - keep);
      memcpy(carry, work + wl - keep, keep);
      carryLen = keep;
    }
  }
  Serial.printf("[HTTP] body %u bytes in %u ms, longest pause %u ms\n", (unsigned)got, (unsigned)(millis() - t0), (unsigned)maxGap);
  if (multipart && state != 2) return false;
  if (ok) ok = sink(nullptr, 0, fileDone, total, first, true);
  return ok;
}

const Route* findRoute(const String& path, uint8_t m) {
  for (const Route& r : g_routes) if ((r.methods & m) && path.equals(r.path)) return &r;
  return nullptr;
}

esp_err_t dispatchImpl(httpd_req_t* req);
// Будь-яке C++-виключення в обробнику (найчастіше bad_alloc, коли під потоком запитів закінчилась купа) — не abort і
// перезавантаження моста, а відповідь 503: клієнт повторить запит.
esp_err_t dispatch(httpd_req_t* req) {
  try {
    return dispatchImpl(req);
  } catch (...) {
    s_errors++;
    // Відповідь уже почали слати — другої в те саме з’єднання не можна: закрити
    C = nullptr;
    return !s_begun && httpd_send(req, BUSY, sizeof(BUSY) - 1) > 0 ? ESP_OK : ESP_FAIL;
  }
}

esp_err_t dispatchImpl(httpd_req_t* req) {
  s_requests++;
  s_begun = false;
  // Скидання навантаження: пам’яті обмаль — одразу «зайнято», нічого не виділяючи. Інакше під потоком запитів купа на
  // мить закінчувалась і падали інші задачі (Bluetooth, екран) — міст перезавантажувався (01.12.2026).
  // Пороги — по ЗВИЧАЙНІЙ пам’яті (mem.h). До 02.12.2026 тут були getMaxAllocHeap()/getFreeHeap() з IRAM: «найбільший
  // шматок» завжди ~30 КБ (IRAM) — скидання не спрацьовувало ніколи. 8 КБ: пачка кадрів Wi-Fi на мить бере до ~30 КБ,
  // запит — 1–4 КБ; у спокої вільно ~55 КБ.
  const bool ptzCtl = !strncmp(req->uri, "/api/ptz/move", 13) || !strncmp(req->uri, "/api/ptz/stop", 13);   // «стоп» мусить дійти
  if (!ptzCtl && (dramBig() < 4096 || dramFree() < 8192)) {
    s_errors++;
    return httpd_send(req, BUSY, sizeof(BUSY) - 1) > 0 ? ESP_OK : ESP_FAIL;
  }
  netWatchSawTraffic();
  Ctx ctx;
  C = &ctx;
  ctx.req = req;
  const char* uri = req->uri;
  const char* qm = strchr(uri, '?');
  ctx.path = qm ? String(uri).substring(0, qm - uri) : String(uri);
  if (qm) parseArgs(qm + 1, strlen(qm + 1));
  ctx.method = req->method == HTTP_GET ? GET : req->method == HTTP_POST ? POST : req->method == HTTP_OPTIONS ? OPTIONS : 0;
  const Route* r = findRoute(ctx.path, ctx.method);
  if (r && r->streamed && ctx.method == POST) {
    // Спершу «підготуватися» (first, без даних) — поки тіло ще не прочитане й пам’ять не зайнята буферами прийому:
    // оновлення прошивки бере тут 4 КБ (Update.begin); посеред потоку malloc не вдавався (перевірено 30.11).
    bigBegin();                                   // оновлення прошивки: ~1,4 МБ — без скану Bluetooth
    if (!r->sink(nullptr, 0, 0, req->content_len, true, false)) s_errors++;
    size_t fileDone = 0;
    if (!streamBody(req, r->sink, fileDone)) { s_errors++; r->sink(nullptr, 0, fileDone, 0, false, true); }   // обрив — sink має прибрати за собою (total 0)
    bigEnd();
    r->done();
  } else {
    if (ctx.method == POST && req->content_len > 0) {
      String body;
      if (!readBody(req, body)) { s_errors++; send(413, "text/plain", "body too large or broken"); C = nullptr; return ESP_OK; }
      if (header("Content-Type").startsWith("application/x-www-form-urlencoded")) parseArgs(body.c_str(), body.length());
      ctx.args.emplace_back("plain", body);
    }
    if (r) r->fn();
    else if (g_notFound) g_notFound();
  }
  if (ctx.parts) endParts();
  if (!ctx.sent) send(404, "text/plain", "Not found");
  C = nullptr;
  return ctx.broken ? ESP_FAIL : ESP_OK;
}

esp_err_t onOpen(httpd_handle_t, int fd) {
  s_open++;                                                       // скільки з’єднань відкривалося (для діагностики)
  const int on = 1, idle = 10, intvl = 5, cnt = 3;
  setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &on, sizeof(on));      // маленькі відповіді — одразу, без затримки Нейгла
  setsockopt(fd, SOL_SOCKET, SO_KEEPALIVE, &on, sizeof(on));      // «мертвий» клієнт (вийшов із Wi-Fi) закривається за ~25 с
  setsockopt(fd, IPPROTO_TCP, TCP_KEEPIDLE, &idle, sizeof(idle));
  setsockopt(fd, IPPROTO_TCP, TCP_KEEPINTVL, &intvl, sizeof(intvl));
  setsockopt(fd, IPPROTO_TCP, TCP_KEEPCNT, &cnt, sizeof(cnt));
  return ESP_OK;
}


}  // namespace

// Маршрути: шлях — літерал у флеші (не копія String у купі), місце — одразу на всі (без подвоєнь вектора й «дірок»
// у купі від старих копій). Маршрутів 35 (02.12.2026); стане більше — вектор просто виросте.
static void addRoute(Route&& r) {
  if (!g_routes.capacity()) g_routes.reserve(40);
  g_routes.push_back(std::move(r));
}
void on(const char* path, uint8_t methods, Handler fn) {
  Route r;
  r.path = path; r.methods = methods; r.fn = std::move(fn);
  addRoute(std::move(r));
}
void onBody(const char* path, BodySink sink, Handler done) {
  Route r;
  r.path = path; r.methods = POST; r.sink = std::move(sink); r.done = std::move(done); r.streamed = true;
  addRoute(std::move(r));
}
void onNotFound(Handler fn) { g_notFound = fn; }

bool begin(uint16_t port) {
  httpd_config_t cfg = HTTPD_DEFAULT_CONFIG();
  cfg.server_port = port;
  cfg.max_open_sockets = 6;         // браузер відкриває до 6 з’єднань; з 4 міст рвав їх (LRU). Програми — по BMPCC Link (UDP)
  cfg.max_uri_handlers = 4;
  cfg.max_resp_headers = 16;
  cfg.lru_purge_enable = true;      // скінчилися сокети — закрити той, що найдовше мовчить
  cfg.recv_wait_timeout = 3;
  cfg.send_wait_timeout = 5;
  cfg.stack_size = 6144;            // обробники короткі; кожен КБ купи на рахунку (вільно ~30 КБ)
  cfg.core_id = 1;                  // ядро 1 (Wi-Fi/BLE — на ядрі 0)
  // 3: вище за екран (1–2) — відповідь не чекає кадру, але нижче за голову (4, ptz.cpp). Типове 5 було вище: доки сервер складав
  // відповідь (/api/ptz — до 25 мс), команди голові стояли, і вона смикалась (30.12.2026: 4 % пауз довші за 8 мс)
  cfg.task_priority = 3;
  cfg.uri_match_fn = httpd_uri_match_wildcard;
  cfg.open_fn = onOpen;             // лише опції сокета; close_fn НЕ задаємо: з ним (наш close()) 2 КБ сміття вішали весь
                                    // Wi-Fi і BLE (перевірено 30.11) — сервер закриває сокети сам
  if (httpd_start(&g_srv, &cfg) != ESP_OK) { Serial.println("[HTTP] start FAILED"); return false; }
  const httpd_method_t methods[] = {HTTP_GET, HTTP_POST, HTTP_OPTIONS};
  for (httpd_method_t m : methods) {
    httpd_uri_t u = {};
    u.uri = "/*";
    u.method = m;
    u.handler = dispatch;
    httpd_register_uri_handler(g_srv, &u);
  }
  Serial.printf("[HTTP] esp_http_server on :%u, %u sockets\n", port, cfg.max_open_sockets);
  return true;
}

uint32_t remoteAddr() {
  if (!C || !C->req) return 0;
  const int fd = httpd_req_to_sockfd(C->req);
  sockaddr_in6 a = {};
  socklen_t l = sizeof(a);
  if (fd < 0 || getpeername(fd, (sockaddr*)&a, &l) != 0) return 0;
  uint32_t v = 0;
  if (a.sin6_family == AF_INET) v = ((sockaddr_in*)&a)->sin_addr.s_addr;
  else memcpy(&v, ((const uint8_t*)&a.sin6_addr) + 12, 4);             // IPv4 у IPv6-обгортці (::ffff:a.b.c.d)
  return v;
}

uint8_t method() { return C ? C->method : 0; }
String path() { return C ? C->path : String(); }

String arg(const char* name) {
  if (!C) return String();
  for (const auto& kv : C->args) if (kv.first == name) return kv.second;
  return String();
}
bool hasArg(const char* name) {
  if (!C) return false;
  for (const auto& kv : C->args) if (kv.first == name) return true;
  return false;
}
String header(const char* name) {
  if (!C) return String();
  const size_t n = httpd_req_get_hdr_value_len(C->req, name);
  if (!n) return String();
  char* b = (char*)malloc(n + 1);
  if (!b) return String();
  String out;
  if (httpd_req_get_hdr_value_str(C->req, name, b, n + 1) == ESP_OK) out = b;
  free(b);
  return out;
}

// Заголовок із двох літералів: сервер тримає лише вказівники, копія не потрібна. До 24.12.2026 кожна відповідь копіювала
// в купу 4 пари рядків, а п’ятий заголовок («Cache-Control: no-store») у масив keep уже не вміщався й мовчки губився.
void sendHeader(const char* name, const char* value) {
  if (C && C->nhdr < sizeof(C->hdr) / sizeof(C->hdr[0])) C->hdr[C->nhdr++] = {name, value};
}
void sendHeader(const char* name, const String& value) {
  if (!C || C->nkeep + 2 > 8) return;
  String& k = C->keep[C->nkeep++];
  String& v = C->keep[C->nkeep++];
  k = name; v = value;
  if (!k.c_str() || !v.c_str()) return;           // String без пам’яті — заголовок пропускаємо, але не падаємо
  sendHeader(k.c_str(), v.c_str());
}

void send(int code, const char* type, const String& body) { send(code, type, (const uint8_t*)body.c_str(), body.length()); }
// Великі відповіді (файли сторінки) — шматками по ~1,4 КБ із «протитиском»: перед кожним шматком чекаємо, поки вільної
// пам’яті не менше HEAP_FLOOR. Кожне з’єднання тримає до 5,7 КБ неподтверджених даних, а Wi-Fi моста (з Bluetooth)
// дрімає між маяками й підтвердження йдуть повільно: кілька з’єднань разом з’їдали всю пам’ять, і Wi-Fi зависав.
// Поріг 12 КБ: з 22 КБ під звичайним опитуванням пам’ять трималась якраз біля порога, і сторінка вантажилась 25 с
// (чекання перед кожним шматком), а всі інші запити стояли в черзі.
// 02.12.2026: поріг — по звичайній пам’яті (mem.h); старі 12 КБ рахувались разом з IRAM і не спрацьовували.
static const uint32_t HEAP_FLOOR = 10240;
static bool waitHeap(uint32_t least = HEAP_FLOOR) {
  const uint32_t t0 = millis();
  while (dramFree() < least) {
    if (millis() - t0 > 1000) return false;
    vTaskDelay(pdMS_TO_TICKS(15));
  }
  return true;
}
// Велика передача: Bluetooth-скан камери на цей час вимикаємо (див. camera_state.h) і чекаємо, поки скінчиться поточний
static void bigBegin() {
  g_httpBusyUntil = millis() + 120000;
  if (g_bleScanning) NimBLEDevice::getScan()->stop();   // поточний скан — зупинити одразу, не чекати
}
static void bigEnd() { g_httpBusyUntil = millis() + 1500; }

void send(int code, const char* type, const uint8_t* data, size_t len) {
  if (!C || C->sent) return;
  C->sent = s_begun = true;
  Out size(nullptr, 0);
  putHead(size, code, type, len);                                      // спершу лише порахувати
  const size_t first = size.n < SEG ? min(len, SEG - size.n) : 0;      // разом із заголовками — стільки тіла, щоб вийшов один пакет
  char* const b = (char*)malloc(size.n + first);
  if (!b) { s_errors++; sendAll(BUSY, sizeof(BUSY) - 1); return; }
  Out o(b, size.n + first);
  putHead(o, code, type, len);
  o.put((const char*)data, first);
  const bool ok = sendAll(b, o.n);
  free(b);
  if (!ok || first == len) return;
  if (len - first <= SEG) { sendAll((const char*)data + first, len - first); return; }      // JSON трохи більший за пакет
  bigBegin();
  struct End { ~End() { bigEnd(); } } endGuard;
  for (size_t off = first; off < len; off += SEG) {
    if (!waitHeap()) s_errors++;                 // не дочекались — все одно шлемо (lwIP сам притримає), але рахуємо
    vTaskDelay(pdMS_TO_TICKS(4));                // невелика пауза між шматками: черга передачі Wi-Fi не переповнюється
    if (!sendAll((const char*)data + off, min(SEG, len - off))) return;
    netWatchSawTraffic();                        // передача йде — мережа жива (сторож не перепідключає посеред неї)
  }
}

// Велика відповідь частинами (знімок екрана, 230 КБ): довжина відома наперед, частина — один пакет, перед кожною — той самий
// «протитиск», що й у send(). До 29.12.2026 знімок ішов через httpd_resp_send_chunk: три пакети на рядок і без огляду на
// пам’ять — він сам вибирав її з 51 КБ до 1–3. Це діагностика, тож поріг удвічі вищий, а коли пам’яті бракує довше секунди
// або передача тягнеться понад 20 с — відповідь уривається: з’єднання закрите, клієнт бачить, що файл неповний.
static const uint32_t PART_FLOOR = 2 * HEAP_FLOOR, PART_MS = 20000;
static uint32_t s_partsAt = 0;
bool beginParts(int code, const char* type, size_t total) {
  if (!C || C->sent) return false;
  C->sent = s_begun = true;
  Out size(nullptr, 0);
  putHead(size, code, type, total);
  char* const b = (char*)malloc(size.n);
  if (!b) { s_errors++; sendAll(BUSY, sizeof(BUSY) - 1); return false; }
  Out o(b, size.n);
  putHead(o, code, type, total);
  C->parts = true;
  s_partsAt = millis();
  bigBegin();
  const bool ok = sendAll(b, o.n);
  free(b);
  return ok;
}
bool sendPart(const void* data, size_t len) {
  if (!C || !C->parts || C->broken) return false;
  if (!waitHeap(PART_FLOOR) || millis() - s_partsAt > PART_MS) { s_errors++; C->broken = true; return false; }
  vTaskDelay(pdMS_TO_TICKS(4));
  netWatchSawTraffic();
  return sendAll((const char*)data, len);
}
void endParts() {
  if (!C || !C->parts) return;
  C->parts = false;
  bigEnd();
}

Stats stats() { return {s_requests, s_errors, s_open}; }

// Відкрита веб-сторінка опитує міст кількома з’єднаннями й тримає близько половини вільної пам’яті (08.12.2026: з однією
// сторінкою ~27 КБ замість ~54, у піках — нуль, і міст перезавантажувався двічі). Без з’єднань пам’ять повертається
// одразу, а сторінка й програми підключаються знову самі. Голова й камера з програм ідуть по BMPCC Link (UDP) — їх це
// не зачіпає.
size_t dropClients() {
  if (!g_srv) return 0;
  int fds[8];                                       // не менше за max_open_sockets (6) — вимога httpd_get_client_list
  size_t n = sizeof(fds) / sizeof(fds[0]);
  if (httpd_get_client_list(g_srv, &n, fds) != ESP_OK) return 0;
  for (size_t i = 0; i < n; i++) httpd_sess_trigger_close(g_srv, fds[i]);
  return n;
}

}  // namespace http
