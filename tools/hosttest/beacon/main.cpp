// маячок Bluetooth з src/ble_beacon.h: шість пакетів (хто, канал) — рядками для test.py
#include <cstdio>
#include "ble_beacon.h"
int main() { for (int w = 0; w < 2; w++) for (int k = 0; k < 3; k++) { uint8_t o[17]; beaconMake(o, w, k); printf("%d %d %d ", w, k, BEACON_CH[k]); for (int i = 0; i < 17; i++) printf("%02X", o[i]); puts(""); } }
