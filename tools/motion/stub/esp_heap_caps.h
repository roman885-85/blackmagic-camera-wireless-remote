#pragma once
#include <stdint.h>
#define MALLOC_CAP_8BIT 1
#define MALLOC_CAP_INTERNAL 2
inline uint32_t heap_caps_get_free_size(uint32_t) { return 50000; }
inline uint32_t heap_caps_get_largest_free_block(uint32_t) { return 30000; }
inline uint32_t heap_caps_get_minimum_free_size(uint32_t) { return 20000; }
