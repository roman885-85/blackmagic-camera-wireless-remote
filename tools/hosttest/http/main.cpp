#include "http_server.cpp"
#include <thread>
// Ті самі шляхи, що й справжні: коротка JSON, довга, рядок на межі пакета, картинка, 304, 204, 409, екран шматками, виключення
static std::string big(size_t n) { std::string s(n, 'x'); for (size_t i = 0; i < n; i++) s[i] = 'a' + i % 26; return s; }
static void cors() { http::sendHeader("Access-Control-Allow-Origin", "*"); http::sendHeader("Cache-Control", "no-store"); if (http::method() == http::OPTIONS) { http::sendHeader("Access-Control-Allow-Methods", "GET,POST,OPTIONS"); http::sendHeader("Access-Control-Allow-Headers", "Content-Type"); http::sendHeader("Access-Control-Allow-Private-Network", "true"); http::sendHeader("Access-Control-Max-Age", "600"); } }
int main(int argc, char** argv) {
  using namespace http; const int port = atoi(argv[1]);
  static std::string a = big(452), b = big(1291), c = big(1500), d = big(5000), e = big(300000);
  on("/len", ANY, [] { cors(); if (method() == OPTIONS) { send(204); return; } send(200, "application/json", String(big(atoi(arg("n").c_str())))); });
  on("/app.js", GET, [] { sendHeader("ETag", "\"abc\""); sendHeader("Cache-Control", "no-cache"); if (header("If-None-Match") == "\"abc\"") { send(304); return; } send(200, "application/javascript", (const uint8_t*)e.data(), e.size()); });
  on("/own", GET, [] { sendHeader("Location", String("http://x/") + String(7)); send(404, "text/plain", "none"); });
  on("/conflict", POST, [] { cors(); send(409, "application/json", String("{\"got\":") + String((int)arg("plain").length()) + String("}")); });
  on("/boom", GET, [] { throw std::bad_alloc(); });
  on("/late", GET, [] { send(200, "text/plain", "part"); throw std::bad_alloc(); });
  on("/low", GET, [] { g_free = 3000; send(200, "text/plain", "ok"); });
  on("/shot", GET, [] { cors(); beginParts(200, "image/bmp", 5000); for (int i = 0; i < 5; i++) sendPart(e.data() + i * 1000, 1000); endParts(); });
  // пам’ять закінчується посеред знімка (на третій частині) і через back мс повертається
  on("/shotlow", GET, [] { static uint32_t back; back = atoi(arg("back").c_str()); beginParts(200, "image/bmp", 5000); for (int i = 0; i < 5; i++) {
    if (i == 2) { g_free = 15000; std::thread([] { usleep(back * 1000); g_free = 50000; }).detach(); } sendPart(e.data() + i * 1000, 1000); } endParts(); });
  on("/none", GET, [] {});
  on("/break", GET, [] { g_breakAfter = atoi(arg("at").c_str()); send(200, "text/plain", (const uint8_t*)d.data(), d.size()); });
  onBody("/update", [](const uint8_t*, size_t, size_t done, size_t total, bool first, bool last) { if (last) fprintf(stderr, "[тіло] %zu із %zu\n", done, total); return true; }, [] { cors(); send(200, "application/json", "{\"ok\":true}"); });
  begin(port);
  int ls = socket(AF_INET, SOCK_STREAM, 0), one = 1; setsockopt(ls, SOL_SOCKET, SO_REUSEADDR, &one, sizeof one); sockaddr_in sa{}; sa.sin_family = AF_INET; sa.sin_port = htons(port); sa.sin_addr.s_addr = htonl(INADDR_LOOPBACK); if (bind(ls, (sockaddr*)&sa, sizeof sa) || listen(ls, 8)) return 2;
  signal(SIGPIPE, SIG_IGN); std::vector<Sess*> ss;
  while (true) {
    std::vector<pollfd> p{{ls, POLLIN, 0}}; for (Sess* s : ss) p.push_back({s->fd, POLLIN, 0}); poll(p.data(), (nfds_t)p.size(), -1);
    if (p[0].revents & POLLIN) { int fd = accept(ls, nullptr, nullptr); g_cfg.open_fn(nullptr, fd); ss.push_back(new Sess{fd, ""}); continue; }
    for (size_t i = 0; i < ss.size(); i++) if (p[i + 1].revents) {
      Sess* s = ss[i]; bool dead = false; char t[4096]; ssize_t k = recv(s->fd, t, sizeof t, 0); if (k <= 0) dead = true; else s->in.append(t, k);
      while (!dead) { size_t q = s->in.find("\r\n\r\n"); if (q == std::string::npos) break; std::string head = s->in.substr(0, q); s->in.erase(0, q + 4);
        std::map<std::string, std::string> h; size_t x = head.find("\r\n"); std::string l0 = head.substr(0, x); while (x != std::string::npos) { size_t y = head.find("\r\n", x + 2); std::string l = head.substr(x + 2, y == std::string::npos ? y : y - x - 2); size_t z = l.find(':'); h[lower(l.substr(0, z))] = l.substr(z + 2); x = y; }
        size_t s1 = l0.find(' '), s2 = l0.find(' ', s1 + 1); std::string m = l0.substr(0, s1), uri = l0.substr(s1 + 1, s2 - s1 - 1); int mm = m == "GET" ? HTTP_GET : m == "POST" ? HTTP_POST : HTTP_OPTIONS;
        httpd_req_t r{uri.c_str(), mm, h.count("content-length") ? (size_t)atol(h["content-length"].c_str()) : 0, s, 0, &h}; r.left = r.content_len; g_writes.clear(); g_breakAfter = -1; 
        esp_err_t er = g_h[mm](&r); if (uri == "/len?n=1") g_free = 50000; while (r.left) { char z[512]; if (httpd_req_recv(&r, z, sizeof z) <= 0) break; }
        fprintf(stderr, "[%s %s] записів %zu:", m.c_str(), uri.c_str(), g_writes.size()); for (size_t j = 0; j < g_writes.size() && j < 6; j++) fprintf(stderr, " %d", g_writes[j]); fprintf(stderr, "%s\n", er == ESP_OK ? "" : "  → закрити"); if (er != ESP_OK) dead = true; }
      if (dead) { close(s->fd); delete s; ss.erase(ss.begin() + i); break; } }
  }
}
