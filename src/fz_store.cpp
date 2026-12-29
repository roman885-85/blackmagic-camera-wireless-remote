#include "fz_store.h"

#include <Arduino.h>
#include <esp_partition.h>

#include "fz.h"

static const esp_partition_t* part() {
  static const esp_partition_t* p = esp_partition_find_first(ESP_PARTITION_TYPE_DATA, ESP_PARTITION_SUBTYPE_DATA_SPIFFS, nullptr);
  return p;
}
static size_t s_at = 0;

bool fzStoreBegin() {
  s_at = 0;
  const size_t sectors = (FZ_IMAGE_MAX + 4095) / 4096;
  return part() && part()->size >= sectors * 4096 && esp_partition_erase_range(part(), 0, sectors * 4096) == ESP_OK;
}
bool fzStoreWrite(const uint8_t* d, size_t n) {
  if (!part() || s_at + n > FZ_IMAGE_MAX || esp_partition_write(part(), s_at, d, n) != ESP_OK) return false;
  s_at += n;
  return true;
}

bool fz::imgRead(uint32_t off, void* dst, uint32_t n) { return part() && off + n <= part()->size && esp_partition_read(part(), off, dst, n) == ESP_OK; }
void fz::note(const char* what) { Serial.printf("[FZ] %s\n", what); }
