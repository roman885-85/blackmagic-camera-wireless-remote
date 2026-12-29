#include "bridge.hpp"
int main(int c, char** v) {
  World w; W = &w; w.mcu.lgt = true; bridgeBoot();
  w.mcu.loadHex("build/boot.hex"); w.on();
  for (int i = 0; i < 12; i++) { idle(i < 4 ? 5 : 100); printf("%.3f c pc=%04x sp=%04x on=%d resets=%d/%d/%d WHY=%d ST=%d RAD=%d MCUSR=%02x PMCR=%02x CLKPR=%02x\n", w.T/(double)SEC, w.mcu.pc*2, w.mcu.d[0x5D]|w.mcu.d[0x5E]<<8, w.mcu.on, w.mcu.resets[0], w.mcu.resets[1], w.mcu.resets[2], w.mcu.d[9], w.mcu.d[4], w.mcu.d[12], w.mcu.d[0x54], w.mcu.d[0xF2], w.mcu.d[0x61]); }
  w.oled.text(stdout);
  for (int r = 0; r < 0x1E; r++) printf("%02x ", w.fz.r[r]); puts("");
}
