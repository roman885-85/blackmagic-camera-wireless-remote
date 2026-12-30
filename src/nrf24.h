#pragma once
// Мінімальний драйвер радіомодуля nRF24L01(+) для поворотної голови.
// Програмний SPI (обидва апаратні SPI плати зайняті екраном і сенсором) — пакети nRF24 короткі (до 32 байт), швидкості
// ~1 МГц досить. CE може бути притягнутий до 3,3 В (ce = -1): тоді режими перемикаються через power-down і біт PRIM_RX,
// а передача стартує одразу після запису пакета (Standby-II → TX), як у «двопровідному» режимі бібліотеки NRFLite.
#include <Arduino.h>

namespace nrf {

enum Rate : uint8_t { R1M = 0, R2M = 1, R250K = 2 };

// Налаштування радіоканалу. Адреса — як в ефірі (як її показує сніфер): старший байт першим.
struct Radio {
  uint8_t ch = 2;            // 0..125 (2400 + ch МГц)
  uint8_t rate = R2M;
  uint8_t power = 3;         // 0..3: nRF24L01+ −18 / −12 / −6 / 0 дБм, Si24R1 −12 / −4 / 1 / 4 дБм; 4 — повна: на Si24R1 7 дБм (на nRF24L01+ — ті самі 0)
  uint8_t aw = 5;            // довжина адреси 3..5 (2 — лише для пошуку чужих пакетів)
  uint8_t addr[5] = {0xE7, 0xE7, 0xE7, 0xE7, 0xE7};
  uint8_t payload = 32;      // 1..32 — фіксована довжина; 0 — динамічна (DPL)
  uint8_t crc = 1;           // 0 / 1 / 2 байти
  bool ack = false;          // автопідтвердження (Enhanced ShockBurst)
  uint8_t retries = 3;       // повтори без підтвердження (якщо ack)
};

enum class Tx : uint8_t { Ok, NoAck, Timeout, NotPresent };
const char* txName(Tx r);

bool begin(int sck, int mosi, int miso, int csn, int ce, int irq);   // true — модуль відповідає
bool present();
bool recheck();                                // повторна перевірка (модуль могли під’єднати пізніше)
void configure(const Radio& r);                // записати налаштування, режим передачі
Tx send(const uint8_t* data, uint8_t len);     // фіксована довжина — пакет доповнюється нулями / обрізається
uint32_t again();                              // скільком пакетам send() знадобився повтор
Tx sendTo(const uint8_t addr[5], const uint8_t* data, uint8_t len);   // той самий канал, інша адреса (модуль зуму); потім — назад
// Блок FZ-1 (протокол v2): пакет змінної довжини на іншу адресу, у підтвердженні — відповідь блока (ack, до 32 байт;
// ackLen = 0 — підтвердження без даних). На час пакета — свій канал, швидкість і число повторів (голова їх не бачить),
// адреса 5 байт, CRC 2 байти, DPL і ACK payload; потім налаштування голови — як були.
struct Via { uint8_t ch, rate, retries, power; };
struct Seen { uint8_t tries; bool loud; };     // з котрої спроби прийшло підтвердження (1..16; 0 — ні); чи був сигнал понад −64 дБм
Tx sendDpl(const uint8_t addr[5], const uint8_t* data, uint8_t len, uint8_t* ack, uint8_t& ackLen, const Via& via, Seen& seen);
// Маячок: пакети без CRC і підтверджень на адресу з 4 байтів, 1 Мбіт/с (оголошення Bluetooth LE — ble_beacon.h). Будь-яка інша дія
// з модулем сама його вимикає й вертає налаштування голови.
void beaconOn(const uint8_t addr[4], uint8_t power);
void beacon(uint8_t ch, const uint8_t* data, uint8_t len);
void beaconOff();
void listen(bool on);                          // приймач на адресі з налаштувань
bool listening();
int receive(uint8_t* buf, uint8_t maxLen);     // -1 — нічого; інакше довжина прийнятого пакета
void scan(uint8_t counts[126], int sweeps);    // скільки разів на кожному каналі була несуча (RPD > −64 дБм)
uint8_t reg(uint8_t r);                        // прочитати регістр (діагностика)

}  // namespace nrf
