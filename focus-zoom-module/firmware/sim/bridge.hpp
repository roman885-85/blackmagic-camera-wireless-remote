// Міст на стенді: його справжні nrf24.cpp і fz.cpp (включений сюди цілком — щоб «перезавантажити» міст, скинувши його стан).
#pragma once
#include "world.hpp"
#include "nrf24.cpp"
#include "fz.cpp"
World* W = nullptr;
static std::vector<u8> g_img; static bool g_log = false; static bool g_head = false; static std::vector<std::pair<u64, std::string>> g_notes;
namespace fz {
bool imgRead(uint32_t off, void* d, uint32_t n) { if (off + n > g_img.size()) return false; memcpy(d, g_img.data() + off, n); W->go(40 * US); return true; }
void note(const char* s) { g_notes.push_back({W->T, s}); if (g_log) printf("  %8.3f с  [міст] %s   (%s; стан %d помилка %d сторінка %d причина %d, фаза %d, %d %%)\n", W->T / (double)SEC, s, updErr(), fz::s.boot.state, fz::s.boot.err, fz::s.boot.last, fz::s.boot.why, (int)updPhase(), updPct()); }
void hostReset() { s = {}; u = {}; air = {}; s_seq = (uint8_t)rand(); s_tail[0] = s_tail[1] = s_stopLeft[0] = s_stopLeft[1] = s_goLeft[0] = s_goLeft[1] = s_setMask = s_heals = 0; s_turn = s_fresh = s_head = s_missed = false; s_p = s_good = 0; s_wantInfo = false; s_lastSend = 0; }
}
static std::vector<u8> readFile(const std::string& p) { FILE* f = fopen(p.c_str(), "rb"); if (!f) { perror(p.c_str()); exit(2); } std::vector<u8> v; int c; while ((c = fgetc(f)) != EOF) v.push_back((u8)c); fclose(f); return v; }
static void bridgeBoot() {
  W->br.por(); W->br.setCe(true, W->T); fz::hostReset();
  if (!nrf::begin(18, 23, 19, 27, -1, -1)) { puts("bridge: no radio"); exit(3); }
  nrf::Radio r; r.ch = 10; r.rate = nrf::R250K; r.power = 3; r.aw = 5; const uint8_t a[5] = {0x00, 0x15, 0xA1, 0x70, 0x90}; memcpy(r.addr, a, 5); r.payload = 5; r.crc = 2; r.ack = true; r.retries = 1;
  nrf::configure(r);
}
static void bridge(double msec) { const u64 e = W->T + (u64)(msec * MS); while (W->T < e) { fz::task(millis(), g_head, false); vTaskDelay(fz::updating() || fz::airBusy() ? 1 : 5); } }
static void idle(double msec) { W->ms(msec); }
