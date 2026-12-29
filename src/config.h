#pragma once

// ===================== Wi-Fi =====================
// Своя точка доступа: нужна для первой настройки и как запасной вариант, если вашей сети нет рядом.
#define AP_SSID          "BMPCC-Bridge"
#ifndef AP_PASSWORD             // clients/tools/fw-pack.sh збирає загальний образ зі стандартним ключем
#define AP_PASSWORD      "bmpcc-bridge"     // минимум 8 символов
#endif

// Ваша сеть задаётся НА САМОЙ ПЛАТЕ: страница http://192.168.4.1/wifi (или /wifi по IP моста),
// настройка хранится в памяти платы, перепрошивать не нужно.
// Значения ниже — необязательный вариант «по умолчанию» (используется, пока в памяти ничего нет).
#define STA_SSID         ""
#define STA_PASSWORD     ""

#define MDNS_NAME        "bmpcc"            // http://bmpcc.local

// ===================== BLE =====================
// Имя, под которым мост отображается в камере (Setup -> Bluetooth)
#define BRIDGE_BLE_NAME  "ESP32 Bridge"

// ===================== Дисплей / тач =====================
// Если цвета инвертированы — поставьте 1
#define TFT_INVERT_COLORS 0

// Калибровка резистивного тача (сырые значения XPT2046).
// Включите TOUCH_DEBUG 1, потыкайте в углы и посмотрите значения в Serial Monitor.
#define TOUCH_DEBUG      0
#define TOUCH_X_MIN      300
#define TOUCH_X_MAX      3800
#define TOUCH_Y_MIN      300
#define TOUCH_Y_MAX      3800
#define TOUCH_SWAP_XY    0
#define TOUCH_INVERT_X   0
#define TOUCH_INVERT_Y   0

// ===================== Пины платы ESP32-32E 2.8" =====================
#define PIN_TOUCH_CS     33
#define PIN_TOUCH_IRQ    36
#define PIN_TOUCH_CLK    25
#define PIN_TOUCH_MOSI   32
#define PIN_TOUCH_MISO   39

#define PIN_LED_R        22   // RGB LED, общий анод: LOW = горит
#define PIN_LED_G        16
#define PIN_LED_B        17

#define PIN_BOOT_BTN     0    // удерживать 3 с — сбросить сопряжение с камерой

// ===================== Поворотна голова: радіомодуль nRF24L01(+) =====================
// Підключення — роз’єми P3 (SPI) і P4 (живлення) на платі, схема: clients/web/wiring-nrf24.svg (і у вебі: «Поворотна голова»).
// Обидва роз’єми — MX1.25 (Molex PicoBlade), 4 контакти, крок 1,25 мм; на кабель — «мама» MX1.25 4P (корпус Molex 51021-0400).
// Не підходять JST GH 1.25, SH 1.0, ZH 1.5, PH 2.0. Роз’єм UART (P2) такий самий, але на ньому 5 В — радіо туди не вмикати.
// Апаратні SPI зайняті (HSPI — екран, VSPI — сенсор), тому модуль працює через програмний SPI на шині картки microSD
// (картку НЕ вставляти — шина спільна). Вільного виходу для CE на роз’ємах немає: CE модуля з’єднується з 3,3 В,
// драйвер перемикає передачу/прийом регістрами. Якщо колись CE під’єднають до GPIO — вкажіть його тут замість -1.
#define PIN_NRF_MOSI     23   // P3-1
#define PIN_NRF_MISO     19   // P3-2
#define PIN_NRF_SCK      18   // P3-3
#define PIN_NRF_CSN      27   // P3-4
#define PIN_NRF_CE       -1   // -1 = CE модуля притягнутий до 3,3 В
#define PIN_NRF_IRQ      35   // P4-2, необов’язково (лише вхід; драйвер і так опитує регістр STATUS)

