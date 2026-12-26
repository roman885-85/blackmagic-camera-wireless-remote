#pragma once
// Справжня вільна пам’ять моста.
//
// ESP.getFreeHeap() / getMaxAllocHeap() / getMinFreeHeap() рахують MALLOC_CAP_INTERNAL — разом із ~20–30 КБ купи IRAM,
// куди можна писати лише 32-бітними словами. malloc, String, Wi-Fi (буфери прийому), lwIP і NimBLE її НЕ беруть.
// Через це всі перевірки «мало пам’яті» дивились на завищене число й майже не спрацьовували (02.12.2026: «вільно
// 56 КБ», а звичайної пам’яті в піку лишалось 0,7 КБ). Для рішень — лише ці функції.
#include <esp_heap_caps.h>
#include <stdint.h>

static const uint32_t MEM_DRAM = MALLOC_CAP_8BIT | MALLOC_CAP_INTERNAL;
inline uint32_t dramFree() { return heap_caps_get_free_size(MEM_DRAM); }
inline uint32_t dramBig() { return heap_caps_get_largest_free_block(MEM_DRAM); }
inline uint32_t dramMin() { return heap_caps_get_minimum_free_size(MEM_DRAM); }   // з моменту запуску
