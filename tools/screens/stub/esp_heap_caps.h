#pragma once
#include <stdint.h>
#include <stdlib.h>
#define MALLOC_CAP_8BIT 1
#define MALLOC_CAP_INTERNAL 2
#define MALLOC_CAP_DMA 4
inline void* heap_caps_malloc(size_t n, uint32_t) { return malloc(n); }
inline uint32_t heap_caps_get_free_size(uint32_t) { return 61 * 1024; }
inline uint32_t heap_caps_get_largest_free_block(uint32_t) { return 40 * 1024; }
inline uint32_t heap_caps_get_minimum_free_size(uint32_t) { return 30 * 1024; }
