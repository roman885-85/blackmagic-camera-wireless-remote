#include "camera_store.h"

#include <Preferences.h>
#include <esp_random.h>

static const int MAX_ENTRIES = 96;   // 88 параметрів протоколу + запас (камера шле 21–36); було 192 — 13 КБ ОЗП
static StoreEntry s_entries[MAX_ENTRIES];
static int s_count = 0;
static uint32_t s_seq = 0;
static uint32_t s_epoch = 1;
static SemaphoreHandle_t s_mutex = nullptr;

struct Lock {
  Lock() { if (s_mutex) xSemaphoreTake(s_mutex, portMAX_DELAY); }
  ~Lock() { if (s_mutex) xSemaphoreGive(s_mutex); }
};

// Номер сесії й лічильник змін НЕ повторюються після перезапуску моста (29.12.2026, «камера не на зв’язку, допомагає лише
// перезапуск»). Раніше кожен старт починав з 1 і 0, перша сесія камери завжди мала номер 2 — і програма, що пам’ятала з минулого
// старту «сесія 2, зміна 4640», вважала свіжі відповіді запізнілими, поки лічильник не дожене старого: хоч і годину на екрані
// стояло «підключається…». Старти рахує NVS (один запис за старт). Лічильник змін теж іде вгору: програмам, випущеним раніше,
// самого нового номера сесії замало. 2^22 змін на старт — понад місяць роботи; через 1000 стартів лічильник починає коло
// спочатку, але сесія й тоді інша.
void storeBegin() {
  s_mutex = xSemaphoreCreateMutex();
  uint32_t boot = 0;
  Preferences p;
  if (p.begin("store", false)) {
    boot = p.getUInt("boot", 0) + 1;
    if (!p.putUInt("boot", boot)) boot = 0;
    p.end();
  }
  if (!boot) boot = esp_random() >> 12 | 1;          // пам’ять не пишеться — тоді навмання: аби не те саме, що минулого разу
  s_epoch = (boot << 12) + 1;
  s_seq = (boot % 1000 + 1) << 22;
}

void storeNewSession() {
  // Камера при новом подключении присылает не всегда полный набор значений, поэтому уже известные
  // значения не стираем; epoch меняем, чтобы клиенты перечитали всё заново.
  Lock l;
  s_epoch++;
}

void storePut(uint8_t cat, uint8_t param, uint8_t type, const uint8_t* data, uint8_t len) {
  if (len > sizeof(s_entries[0].data)) len = sizeof(s_entries[0].data);
  Lock l;
  StoreEntry* e = nullptr;
  for (int i = 0; i < s_count; i++) {
    if (s_entries[i].cat == cat && s_entries[i].param == param) { e = &s_entries[i]; break; }
  }
  if (e) {
    // Камера иногда повторяет то же значение — клиентам это знать незачем (кроме «подтверждения» старого значения)
    // Затвор камера повідомляє або градусами (1.11), або часткою секунди (1.12) — лише тим, що в неї вибрано. Перемкнули туди й
    // назад — значення те саме, але діє знову воно: клієнти мають про це дізнатися.
    const StoreEntry* other = nullptr;
    if (cat == 1 && (param == 11 || param == 12)) for (int i = 0; i < s_count; i++) if (s_entries[i].cat == 1 && s_entries[i].param == 23 - param) other = &s_entries[i];
    const bool back = other && other->seq > e->seq;
    if (!back && e->type == type && e->len == len && memcmp(e->data, data, len) == 0 && e->epoch == s_epoch) return;
  } else {
    if (s_count >= MAX_ENTRIES) return;
    e = &s_entries[s_count++];
  }
  e->cat = cat;
  e->param = param;
  e->type = type;
  e->len = len;
  memcpy(e->data, data, len);
  e->epoch = s_epoch;
  e->seq = ++s_seq;
}

uint32_t storeSeq() { Lock l; return s_seq; }
uint32_t storeSeqOf(uint8_t cat, uint8_t param) {
  Lock l;
  for (int i = 0; i < s_count; i++) if (s_entries[i].cat == cat && s_entries[i].param == param) return s_entries[i].seq;
  return 0;
}
uint32_t storeEpoch() { Lock l; return s_epoch; }
int storeCount() { Lock l; return s_count; }

void storeAppendJson(String& out, uint32_t since) {
  static const char* HEXCH = "0123456789abcdef";
  Lock l;
  out += '[';
  bool first = true;
  for (int i = 0; i < s_count; i++) {
    const StoreEntry& e = s_entries[i];
    if (e.seq <= since) continue;
    if (!first) out += ',';
    first = false;
    out += '[';
    out += e.cat; out += ',';
    out += e.param; out += ',';
    out += e.type; out += ",\"";
    for (uint8_t k = 0; k < e.len; k++) {
      out += HEXCH[e.data[k] >> 4];
      out += HEXCH[e.data[k] & 15];
    }
    out += "\",";
    out += (e.epoch == s_epoch) ? '1' : '0';
    out += ']';
  }
  out += ']';
}

bool storeRaw(uint8_t cat, uint8_t param, uint8_t* type, uint8_t* out, size_t size, uint8_t* len) {
  Lock l;
  for (int i = 0; i < s_count; i++) {
    const StoreEntry& e = s_entries[i];
    if (e.cat != cat || e.param != param) continue;
    *type = e.type; *len = (uint8_t)min((size_t)e.len, size);
    memcpy(out, e.data, *len);
    return true;
  }
  return false;
}

bool storeText(uint8_t cat, uint8_t param, char* out, size_t size) {
  Lock l;
  for (int i = 0; i < s_count; i++) {
    const StoreEntry& e = s_entries[i];
    if (e.cat != cat || e.param != param || e.type != 5) continue;
    const size_t n = min((size_t)e.len, size - 1);
    memcpy(out, e.data, n);
    out[n] = 0;
    return n > 0;
  }
  return false;
}


int storeAppendBin(uint8_t* out, size_t cap, size_t* used, uint32_t since, int* pos) {
  Lock l;
  int n = 0;
  int i = *pos;
  for (; i < s_count; i++) {
    const StoreEntry& e = s_entries[i];
    if (e.seq <= since) continue;
    if (*used + 5 + e.len > cap) break;
    uint8_t* p = out + *used;
    p[0] = e.cat; p[1] = e.param; p[2] = e.type; p[3] = e.epoch == s_epoch ? 1 : 0; p[4] = e.len;
    memcpy(p + 5, e.data, e.len);
    *used += 5 + e.len;
    n++;
  }
  *pos = i;
  return n;
}
