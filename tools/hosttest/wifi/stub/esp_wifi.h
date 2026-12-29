#pragma once
#include "WiFi.h"
struct wifi_init_config_t { int static_rx_buf_num, dynamic_rx_buf_num, tx_buf_type, static_tx_buf_num, dynamic_tx_buf_num, cache_tx_buf_num, ampdu_rx_enable, rx_ba_win; };
inline int esp_wifi_scan_stop() { WiFi.stop(); return ESP_OK; }
