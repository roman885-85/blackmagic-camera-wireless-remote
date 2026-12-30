#include "link.h"

#include <Arduino.h>
#include <lwip/sockets.h>

#include "camera_ble.h"
#include "camera_state.h"
#include "camera_store.h"
#include "net_watch.h"
#include "ptz.h"
#include "wifi_manager.h"

static const uint16_t PORT = 5006;
static int s_sock = -1;

// Програми, що на зв’язку: для відкидання повторів команд (seq) і лічильника. Пам’ять — статична, без купи.
namespace {
struct LinkPeer {
  uint32_t id = 0, seen = 0;
  uint32_t eye = 0;             // номер останнього 'E' цієї програми: у кожної свій годинник
  uint32_t done[8] = {0};       // останні виконані команди (seq) — повтор не виконується вдруге, лише підтверджується
  int16_t res[8] = {0};
  uint8_t k = 0;
};
}  // namespace
static LinkPeer s_cl[4];
static uint8_t s_tx[1280];      // відповідь 'S' (лише задача link — буфер один)

static inline uint32_t rd32(const uint8_t* p) { return p[0] | p[1] << 8 | p[2] << 16 | (uint32_t)p[3] << 24; }
static inline uint16_t rd16(const uint8_t* p) { return p[0] | p[1] << 8; }
static inline void wr32(uint8_t* p, uint32_t v) { p[0] = v; p[1] = v >> 8; p[2] = v >> 16; p[3] = v >> 24; }
static inline void wr16(uint8_t* p, uint16_t v) { p[0] = v; p[1] = v >> 8; }
static size_t wrStr(uint8_t* p, const char* s) {
  const size_t n = s ? strnlen(s, 48) : 0;
  p[0] = (uint8_t)n;
  if (n) memcpy(p + 1, s, n);
  return n + 1;
}

static LinkPeer* clientOf(uint32_t id, uint32_t now) {
  LinkPeer* freeC = nullptr;
  LinkPeer* oldest = &s_cl[0];
  for (LinkPeer& c : s_cl) {
    if (c.id == id) { c.seen = now; return &c; }
    if (!c.id && !freeC) freeC = &c;
    if (c.seen < oldest->seen) oldest = &c;
  }
  LinkPeer* c = freeC ? freeC : oldest;
  *c = LinkPeer();
  c->id = id;
  c->seen = now;
  return c;
}

static void sendTo(const sockaddr_in& to, const uint8_t* d, size_t n) {
  sendto(s_sock, d, n, 0, (const sockaddr*)&to, sizeof(to));
}

static void ack(const sockaddr_in& to, uint32_t seq, int16_t res) {
  uint8_t a[10] = {'B', 'L', 1, 'A'};
  wr32(a + 4, seq);
  wr16(a + 8, (uint16_t)res);
  sendTo(to, a, sizeof(a));
}

// Стан і змінені значення (seq > since). Зазвичай — один пакет ~0,3–0,7 КБ; якщо не вміщається — кілька частин:
// байт «частина», байт «остання» (1). Програма оновлює since лише коли отримала всі частини.
static void replyState(const sockaddr_in& to, uint32_t epochC, uint32_t since) {
  const uint32_t epoch = storeEpoch();
  if (epochC != epoch) since = 0;
  const uint32_t seq = storeSeq();             // спершу номер, потім записи — програма нічого не пропустить
  char ip[20], name[40];
  strlcpy(ip, wifiIp().c_str(), sizeof(ip));
  strlcpy(name, wifiName().c_str(), sizeof(name));
  const int total = storeCount();
  int pos = 0;
  uint8_t part = 0;
  do {
    uint8_t* p = s_tx;
    p[0] = 'B'; p[1] = 'L'; p[2] = 1; p[3] = 'S';
    size_t u = 4;
    wr32(p + u, epoch); u += 4;
    wr32(p + u, seq); u += 4;
    p[u++] = part;
    const size_t lastAt = u++;
    u += wrStr(p + u, bleStateName(g_cam.ble));
    u += wrStr(p + u, cameraModel());
    u += wrStr(p + u, g_cam.cameraName);
    u += wrStr(p + u, cameraProtocol());
    u += wrStr(p + u, name);
    u += wrStr(p + u, ip);
    u += wrStr(p + u, g_cam.lastError);
    p[u++] = cameraStatusFlags();
    p[u++] = g_cam.recording ? 1 : 0;
    wr32(p + u, g_cam.recording ? millis() - g_cam.recSince : 0); u += 4;
    wr32(p + u, cameraRxCount()); u += 4;
    const size_t cntAt = u;
    u += 2;
    const int n = storeAppendBin(p, sizeof(s_tx), &u, since, &pos);
    wr16(p + cntAt, (uint16_t)n);
    const bool last = pos >= total;
    p[lastAt] = last ? 1 : 0;
    sendTo(to, p, u);
    part++;
    if (last || n == 0) break;
  } while (part < 8);
}

static void linkTask(void*) {
  static uint8_t rx[600];
  for (;;) {
    sockaddr_in from;
    socklen_t fl = sizeof(from);
    const int n = recvfrom(s_sock, rx, sizeof(rx), 0, (sockaddr*)&from, &fl);
    if (n < 8 || rx[0] != 'B' || rx[1] != 'L' || rx[2] != 1) continue;     // у т.ч. тайм-аут (n < 0)
    netWatchSawTraffic();                                                    // програма на зв’язку — мережа жива
    const uint8_t type = rx[3];
    const uint8_t* p = rx + 4;
    const int len = n - 4;
    LinkPeer* c = clientOf(rd32(p), millis());
    switch (type) {
      case 'H':                                                              // «я тут» → стан
        if (len >= 12) replyState(from, rd32(p + 4), rd32(p + 8));
        break;
      case 'M':                                                              // рух голови (потік, без підтвердження)
        if (len >= 14) {                                                     // + фокус FZ-1; з 2.2.13 — ще й точні зум і фокус (0,01 %) і кого стосується
          const bool fine = len >= 20;
          ptzMove((int16_t)rd16(p + 8) / 1000.0f, (int16_t)rd16(p + 10) / 1000.0f, fine ? (int16_t)rd16(p + 16) / 10000.0f : (int16_t)rd16(p + 12) / 1000.0f,
                  rd32(p + 4), 800, from.sin_addr.s_addr, fine ? (int16_t)rd16(p + 18) / 10000.0f : len >= 16 ? (int16_t)rd16(p + 14) / 1000.0f : 0,
                  len >= 21 ? p[20] : (uint8_t)PTZ_ALL);
        }
        break;
      case 'X':                                                              // стоп голови
        if (len >= 8) ptzStop(rd32(p + 4), from.sin_addr.s_addr, len >= 9 ? p[8] : (uint8_t)PTZ_ALL);
        break;
      case 'E':                                                              // «око»: за картинкою голова age мс тому була тут
        if (len >= 18) {
          const uint32_t q = rd32(p + 4);
          if ((int32_t)(q - c->eye) <= 0 && c->eye - q < 600000) break;        // спізнився — уже є свіжіший
          c->eye = q;
          ptzSee((int32_t)rd32(p + 8) / 1000.0f, (int32_t)rd32(p + 12) / 1000.0f, rd16(p + 16));
        }
        break;
      case 'C':                                                              // пакети камери (надійно: підтвердження)
      case 'K': {                                                            // оновити значення / живлення
        if (len < 9) break;
        const uint32_t seq = rd32(p + 4);
        int16_t res = 0;
        bool seen = false;
        for (int i = 0; i < 8; i++) if (c->done[i] == seq) { res = c->res[i]; seen = true; break; }
        if (!seen) {
          if (type == 'C') {
            const uint16_t m = len >= 10 ? rd16(p + 8) : 0;
            if (!m || 10 + m > len) break;
            res = (int16_t)cameraSendRaw(p + 10, m);
          } else {
            const uint8_t act = p[8];
            if (act == 4 && len >= 16) {                                       // пуск програми: банк, крок, 1 — лише до точки | 2 — «око», номер
              // усе, що програма слала голові досі, більше не діє; а якщо «стоп» із більшим номером уже прийшов — цей пуск запізнився
              const bool now = ptzStop(rd32(p + 12), from.sin_addr.s_addr, PTZ_HEAD);
              const char* e = now ? ptzRun(p[9], p[10], p[11] & 1, p[11] & 2) : "stale";
              res = !now ? -15 : !*e ? 1 : !strcmp(e, "no_module") ? -11 : !strcmp(e, "no_protocol") ? -12 : !strcmp(e, "empty") ? -14 : -13;
            } else if (act == 5 && len >= 13) {                                // «стоп», який мусить дійти: номер
              ptzStop(rd32(p + 9), from.sin_addr.s_addr, len >= 14 ? p[13] : (uint8_t)PTZ_ALL); res = 1;
            } else res = act == 1 ? cameraResync() : act == 2 ? cameraPower(false) : act == 3 ? cameraPower(true) : -1;
          }
          c->done[c->k] = seq; c->res[c->k] = res; c->k = (c->k + 1) % 8;
        }
        ack(from, seq, res);
        break;
      }
    }
  }
}

uint32_t linkClients() {
  const uint32_t now = millis();
  uint32_t n = 0;
  for (const LinkPeer& c : s_cl) if (c.id && now - c.seen < 2000) n++;
  return n;
}

void linkBegin() {
  s_sock = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
  if (s_sock < 0) { Serial.println("[LINK] socket failed"); return; }
  sockaddr_in a = {};
  a.sin_family = AF_INET;
  a.sin_port = htons(PORT);
  a.sin_addr.s_addr = htonl(INADDR_ANY);
  if (bind(s_sock, (sockaddr*)&a, sizeof(a)) < 0) { Serial.println("[LINK] bind failed"); close(s_sock); s_sock = -1; return; }
  // Клас «відео» (WMM): своя черга передачі, не за веб-відповідями
  const int tos = 0xA0;
  setsockopt(s_sock, IPPROTO_IP, IP_TOS, &tos, sizeof(tos));
  timeval tv = {1, 0};
  setsockopt(s_sock, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
  // пріоритет 3 — вище за loop() і екран: відповідь не чекає, поки домалюється кадр. Ядро 1, разом із головою (ptz.cpp): на ядрі 0
  // Wi-Fi і Bluetooth перебивали цю задачу посеред ptzMove, а голова чекала на її блокування до 9 мс (30.12.2026)
  // стек: стан — 1,9 КБ із 3 (замір 25.12.2026); пуск програми ще читає банк із NVS — тому 4 КБ
  xTaskCreatePinnedToCore(linkTask, "link", 4096, nullptr, 3, nullptr, 1);
  Serial.printf("[LINK] BMPCC Link on UDP %u\n", PORT);
}
