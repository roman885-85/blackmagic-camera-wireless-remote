#pragma once
#include "../WiFi.h"
typedef void* esp_ping_handle_t;
struct esp_ping_callbacks_t { void* cb_args; void (*on_ping_success)(esp_ping_handle_t, void*); void* on_ping_timeout; void* on_ping_end; };
struct esp_ping_config_t { uint32_t count, interval_ms, timeout_ms, task_stack_size; uint8_t tos; struct { int type; struct { struct { uint32_t addr; } ip4; } u_addr; } target_addr; };
#define ESP_PING_DEFAULT_CONFIG() esp_ping_config_t()
#define ESP_PING_COUNT_INFINITE 0
#define IPADDR_TYPE_V4 0
extern void (*g_pingOk)(esp_ping_handle_t, void*); extern uint32_t g_pingEvery, g_pingNext;
inline int esp_ping_new_session(const esp_ping_config_t* c, const esp_ping_callbacks_t* cb, esp_ping_handle_t* h) { g_pingOk = cb->on_ping_success; g_pingEvery = c->interval_ms; g_pingNext = g_ms + c->interval_ms; *h = (void*)1; return ESP_OK; }
inline int esp_ping_start(esp_ping_handle_t) { return 0; } inline int esp_ping_stop(esp_ping_handle_t) { return 0; } inline int esp_ping_delete_session(esp_ping_handle_t) { return 0; }
