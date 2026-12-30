#pragma once
// Маленький сервер на справжніх сокетах із тим самим інтерфейсом, що й у ESP-IDF 4.4 (одна задача, keep-alive).
#include <sys/socket.h>
#include <netinet/in.h>
#include <unistd.h>
#include <poll.h>
#include <map>
#include <vector>
#include <string>
#include <strings.h>
typedef int esp_err_t; const int ESP_OK = 0, ESP_FAIL = -1; const int HTTPD_SOCK_ERR_TIMEOUT = -3;
typedef void* httpd_handle_t; enum httpd_method_t { HTTP_GET = 1, HTTP_POST = 3, HTTP_OPTIONS = 6 };
struct Sess { int fd; std::string in; };
struct httpd_req_t { const char* uri; int method; size_t content_len; Sess* s; size_t left; std::map<std::string, std::string>* h; std::string status = "200 OK", type = "text/html"; std::vector<std::pair<std::string, std::string>> extra; bool chunkHead = false; };
struct httpd_uri_t { const char* uri; httpd_method_t method; esp_err_t (*handler)(httpd_req_t*); void* user_ctx; };
struct httpd_config_t { int server_port, max_open_sockets, max_uri_handlers, max_resp_headers; bool lru_purge_enable; int recv_wait_timeout, send_wait_timeout, stack_size, core_id, task_priority; bool (*uri_match_fn)(const char*, const char*, size_t); esp_err_t (*open_fn)(httpd_handle_t, int); };
#define HTTPD_DEFAULT_CONFIG() httpd_config_t{}
inline bool httpd_uri_match_wildcard(const char*, const char*, size_t) { return true; }
inline httpd_config_t g_cfg; inline std::map<int, esp_err_t (*)(httpd_req_t*)> g_h; inline std::vector<int> g_writes; inline long g_breakAfter = -1;     // g_breakAfter — «обірвати» після стількох байтів
inline esp_err_t httpd_start(httpd_handle_t* h, const httpd_config_t* c) { g_cfg = *c; *h = (void*)1; return ESP_OK; }
inline esp_err_t httpd_register_uri_handler(httpd_handle_t, const httpd_uri_t* u) { g_h[u->method] = u->handler; return ESP_OK; }
inline int httpd_send(httpd_req_t* r, const char* b, size_t n) { if (g_breakAfter == 0) return -1; if (g_breakAfter > 0 && (long)n > g_breakAfter) n = g_breakAfter; int w = (int)::send(r->s->fd, b, n, 0); if (w > 0) { g_writes.push_back(w); if (g_breakAfter > 0) g_breakAfter -= w; } return w; }
inline int httpd_req_to_sockfd(httpd_req_t* r) { return r->s->fd; }
inline int httpd_req_recv(httpd_req_t* r, char* b, size_t n) { n = std::min(n, r->left); if (!n) return 0; if (r->s->in.empty()) { char t[4096]; int k = (int)::recv(r->s->fd, t, sizeof t, 0); if (k <= 0) return k; r->s->in.append(t, k); } size_t k = std::min(n, r->s->in.size()); memcpy(b, r->s->in.data(), k); r->s->in.erase(0, k); r->left -= k; return (int)k; }
inline std::string lower(std::string s) { for (char& c : s) c = tolower(c); return s; }
inline size_t httpd_req_get_hdr_value_len(httpd_req_t* r, const char* n) { auto i = r->h->find(lower(n)); return i == r->h->end() ? 0 : i->second.size(); }
inline esp_err_t httpd_req_get_hdr_value_str(httpd_req_t* r, const char* n, char* b, size_t c) { auto i = r->h->find(lower(n)); if (i == r->h->end()) return ESP_FAIL; snprintf(b, c, "%s", i->second.c_str()); return ESP_OK; }
inline esp_err_t httpd_resp_set_status(httpd_req_t* r, const char* s) { r->status = s; return ESP_OK; }
inline esp_err_t httpd_resp_set_type(httpd_req_t* r, const char* s) { r->type = s; return ESP_OK; }
inline esp_err_t httpd_resp_set_hdr(httpd_req_t* r, const char* a, const char* b) { r->extra.push_back({a, b}); return ESP_OK; }
inline esp_err_t httpd_resp_send_chunk(httpd_req_t* r, const char* b, ssize_t n) { std::string o; if (!r->chunkHead) { r->chunkHead = true; o = "HTTP/1.1 " + r->status + "\r\nContent-Type: " + r->type + "\r\nTransfer-Encoding: chunked\r\n"; for (auto& e : r->extra) o += e.first + ": " + e.second + "\r\n"; o += "\r\n"; } char x[16]; sprintf(x, "%zx\r\n", b ? (size_t)n : 0); o += x; if (b) o.append(b, n); o += "\r\n"; return httpd_send(r, o.data(), o.size()) > 0 ? ESP_OK : ESP_FAIL; }
inline esp_err_t httpd_get_client_list(httpd_handle_t, size_t* n, int*) { *n = 0; return ESP_OK; }
inline esp_err_t httpd_sess_trigger_close(httpd_handle_t, int) { return ESP_OK; }
