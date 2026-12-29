#pragma once
typedef int gpio_num_t;
void gpio_set_level(gpio_num_t p, int v); int gpio_get_level(gpio_num_t p);
