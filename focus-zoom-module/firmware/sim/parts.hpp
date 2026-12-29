// Екран SH1106 на I2C (рівні ліній), знімки PNG/текстом.
#pragma once
#include "avr.hpp"

struct Oled {
  bool present = true; u8 addr = 0x3C; u8 ram[8][132]; bool on = false, inv = false, segRemap = false, comScan = false; u8 contrast = 0x80; int page = 0, col = 0;
  bool scl = true, sda = true, drive = false;      // drive — екран тягне SDA вниз
  int bit = -1; u8 sh = 0; int state = 0;          // 0 — чекає старту, 1 — адреса, 2 — керівний байт, 3 — команди, 4 — дані
  u8 need = 0; u64 last = 0, minHi = ~0ull, minLo = ~0ull; u64 bytes = 0, starts = 0;
  u64 wake = 0, onAt = 0;                          // стільки після ввімкнення живлення екран ще не відповідає (коло скидання, запуск)
  Oled() { memset(ram, 0x5A, sizeof ram); }
  void por(u64 t = 0) { onAt = t; memset(ram, 0x5A, sizeof ram); on = false; state = 0; drive = false; bit = -1; need = 0; }
  void line(bool nscl, bool nsda, u64 t) {          // nsda — рівень, який задає блок
    if (!present || t < onAt + wake) { scl = nscl; sda = nsda; state = 0; drive = false; bit = -1; return; }
    const bool a = nsda && !drive, was = sda && !drive;
    if (nscl == scl && scl && a != was) {
      if (!a) { state = 1; bit = 0; sh = 0; starts++; need = 0; } else { state = 0; drive = false; bit = -1; }
      sda = nsda; return;
    }
    sda = nsda;
    if (nscl != scl) {
      const u64 w = t - last; last = t; if (state) { if (nscl) { if (w < minLo) minLo = w; } else if (w < minHi) minHi = w; }
      scl = nscl;
      if (!state) return;
      if (nscl) { if (bit >= 0 && bit < 8) { sh = (u8)(sh << 1 | (sda ? 1 : 0)); bit++; } else bit++; }
      else if (bit == 8) { const bool ok = byte(sh); drive = ok; if (!ok) state = 0; }
      else if (bit >= 9) { drive = false; bit = 0; sh = 0; }
    }
  }
  bool byte(u8 v) {
    bytes++;
    if (state == 1) { if (v >> 1 != addr || (v & 1)) return false; state = 2; return true; }
    if (state == 2) { state = v == 0x40 ? 4 : v == 0x00 ? 3 : 0; return state != 0; }
    if (state == 4) { if (page < 8 && col < 132) ram[page][col++] = v; return true; }
    cmd(v); return true;
  }
  void cmd(u8 v) {
    if (need) { if (need == 0x81) contrast = v; need = 0; return; }
    if (v < 0x10) col = (col & 0xF0) | v; else if (v < 0x20) col = (col & 15) | (v & 15) << 4;
    else if ((v & 0xF8) == 0xB0) page = v & 7; else if (v == 0xAE) on = false; else if (v == 0xAF) on = true;
    else if ((v & 0xFE) == 0xA0) segRemap = v & 1; else if ((v & 0xF0) == 0xC0) comScan = v & 8; else if ((v & 0xFE) == 0xA6) inv = v & 1;
    else if (v == 0x81 || v == 0xAD || v == 0xD5 || v == 0xA8 || v == 0xD3 || v == 0xD9 || v == 0xDA || v == 0xDB) need = v;
  }
  bool px(int x, int y) const {                     // так, як бачить людина (звичайне положення: A1/C8)
    if (!on) return false;
    const int c = segRemap ? x + 2 : 131 - (x + 2), yy = comScan ? y : 63 - y;
    return ((ram[yy >> 3][c] >> (yy & 7)) & 1) ^ inv;
  }
  void text(FILE* f = stdout) const { for (int y = 0; y < 64; y += 2) { for (int x = 0; x < 128; x++) { const bool a = px(x, y), b = px(x, y + 1); fputs(a && b ? "█" : a ? "▀" : b ? "▄" : " ", f); } fputc('\n', f); } }
  void png(const char* path, int k = 6) const;      // tools: справжній вигляд екрана
};

// ---- PNG без бібліотек (deflate «без стиснення»)
inline u32 crc32b(const u8* p, size_t n, u32 c) { static u32 T[256]; if (!T[1]) for (u32 i = 0; i < 256; i++) { u32 x = i; for (int k = 0; k < 8; k++) x = x & 1 ? 0xEDB88320u ^ (x >> 1) : x >> 1; T[i] = x; } c = ~c; while (n--) c = T[(c ^ *p++) & 255] ^ (c >> 8); return ~c; }
inline void pngWrite(const char* path, int w, int h, const std::vector<u8>& rgb) {
  FILE* f = fopen(path, "wb"); if (!f) { perror(path); exit(2); }
  auto be = [](std::vector<u8>& v, u32 x) { v.push_back((u8)(x >> 24)); v.push_back((u8)(x >> 16)); v.push_back((u8)(x >> 8)); v.push_back((u8)x); };
  auto chunk = [&](const char* ty, const std::vector<u8>& body) { std::vector<u8> v; be(v, (u32)body.size()); std::vector<u8> x(ty, ty + 4); x.insert(x.end(), body.begin(), body.end()); v.insert(v.end(), x.begin(), x.end()); be(v, crc32b(x.data(), x.size(), 0)); fwrite(v.data(), 1, v.size(), f); };
  const u8 sig[8] = {137, 80, 78, 71, 13, 10, 26, 10}; fwrite(sig, 1, 8, f);
  std::vector<u8> ih; be(ih, (u32)w); be(ih, (u32)h); ih.insert(ih.end(), {8, 2, 0, 0, 0}); chunk("IHDR", ih);
  std::vector<u8> raw; for (int y = 0; y < h; y++) { raw.push_back(0); raw.insert(raw.end(), rgb.begin() + (long)y * w * 3, rgb.begin() + (long)(y + 1) * w * 3); }
  std::vector<u8> z = {0x78, 0x01}; size_t i = 0; while (i < raw.size()) { const size_t n = raw.size() - i < 65535 ? raw.size() - i : 65535; z.push_back(i + n == raw.size()); z.push_back((u8)n); z.push_back((u8)(n >> 8)); z.push_back((u8)~n); z.push_back((u8)(~n >> 8)); z.insert(z.end(), raw.begin() + (long)i, raw.begin() + (long)(i + n)); i += n; }
  u32 a = 1, b = 0; for (u8 x : raw) { a = (a + x) % 65521; b = (b + a) % 65521; } be(z, b << 16 | a); chunk("IDAT", z); chunk("IEND", {}); fclose(f);
}
inline void Oled::png(const char* path, int k) const {
  const int m = 4 * k, w = 128 * k + 2 * m, h = 64 * k + 2 * m; std::vector<u8> v((size_t)w * h * 3, 6);
  for (int y = 0; y < 64; y++) for (int x = 0; x < 128; x++) { const bool p = px(x, y);
    for (int j = 0; j < k; j++) for (int i = 0; i < k; i++) { const bool gap = k > 2 && (i == k - 1 || j == k - 1); u8* o = &v[((size_t)(m + y * k + j) * w + m + x * k + i) * 3]; if (p && !gap) { o[0] = 214; o[1] = 236; o[2] = 255; } else { o[0] = 7; o[1] = 9; o[2] = 14; } } }
  pngWrite(path, w, h, v);
}
