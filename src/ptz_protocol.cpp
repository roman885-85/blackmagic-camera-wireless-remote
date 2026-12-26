#include "ptz_protocol.h"

// ---------------------------------------------------------------------------------------------------------------------
// Сюди додаються протоколи модулів. Приклад запису (коли будуть відомі команди):
//
//   static void cnRadio(nrf::Radio& r) { r.ch = 40; r.rate = nrf::R1M; r.aw = 5; /* адреса */ r.payload = 8; r.crc = 2; r.ack = false; }
//   static uint8_t cnEncode(float pan, float tilt, float zoom, uint8_t* out, uint8_t max) {
//     // напр.: [0xA5][швидкість пан −127..127][швидкість тілт][зум][контрольна сума]…
//     return 0;
//   }
//   static const PtzProtocol PROTOCOLS[] = {
//     {"cn-head", "Китайська голова (nRF24)", 40, 3, false, cnRadio, cnEncode},
//   };
// ---------------------------------------------------------------------------------------------------------------------

// ---- Zifon YT1500Pro (пульт і голова на Si24R1; знайдено 01.12.2026 приймачем моста й SDR)
// Радіо (пульт на каналі 00): nRF-канал 10 (2410 МГц), 250 кбіт/с, адреса 00 15 A1 70 90 (5 байт), Enhanced ShockBurst
// з підтвердженням: 9 біт службового поля (у пульта перші 6 завжди 110011 — статична довжина), 5 байт даних, CRC 2 байти.
// Дані: [канал][команда][H][V][A1]
//   покій / стоп          00 00 08 08 A1   (08 08 — задані швидкості осей)
//   джойстик              00 3F H  V  A1   H: 3n — вліво, 5n — вправо, 00 — стоїть; V: Bn — вгору, 9n — вниз, 00 — стоїть
//                                          (00 — так шле пульт; про 01 замість нього — нижче, біля ytEncode);
//                                          n — швидкість 1..8; осі одночасно (напр. 51 B1 — вправо 1 + вгору 1)
//   кнопка A              00 43 08 08 A1   (точка A — з /api/ptz/raw)
//   кнопка B              00 45 08 08 A1   (точка B)
//   S, Auto, Menu — даних не передають (перевірено SDR).
// Інші канали пульта (01–99) не досліджені: перший байт — номер каналу, частота й адреса, можливо, теж інші.
static void ytRadio(nrf::Radio& r) {
  static const uint8_t A[5] = {0x00, 0x15, 0xA1, 0x70, 0x90};
  r.ch = 10; r.rate = nrf::R250K; r.aw = 5; memcpy(r.addr, A, 5);
  r.payload = 5; r.crc = 2; r.ack = true; r.retries = 1;   // пакети йдуть безперервно — загублений наздожене наступний
}
static uint8_t ytStep(float v) {                    // −1..+1 → ступінь 1..8
  const int s = (int)ceilf(fabsf(v) * 8.0f - 0.01f);
  return (uint8_t)constrain(s, 1, 8);
}
// Код «стоячої» осі, поки друга їде. Рідний пульт шле для неї 00 — і голова розуміє молодшу половину «0» як найбільшу
// швидкість: вісь, що саме стала, ще проскакує 0,6–1,1° (панорама) або 0,3–0,5° (нахил), а пакет 00, вставлений у рівний хід,
// додає осі 0,4–1,5 °/с (заміряно 23.12.2026 по живій картинці: 27 зупинок і вставки поодиноких пакетів; 08 — так само,
// 01 — «без напрямку, швидкість 1» — нічого не додає, а зі спокою вісь не зрушує: 4 с пакетів — < 0,01°).
// Як вісь ЗУПИНЯЄТЬСЯ під щільним потоком 01, без прошивання заміряти не було чим (сирі пакети через HTTP ідуть ~10 на с,
// а не кожні 3 мс) — тому код перемикається на ходу (/api/ptz/cal?idle=1), а типово лишається перевірений 00.
static bool s_ytIdleOne = false;
void ptzYtIdle(bool one) { s_ytIdleOne = one; }
bool ptzYtIdle() { return s_ytIdleOne; }

static uint8_t ytEncode(float pan, float tilt, float zoom, uint8_t* out, uint8_t max) {
  (void)zoom;
  if (max < 5) return 0;
  const bool p = fabsf(pan) > 0.02f, t = fabsf(tilt) > 0.02f;
  out[0] = 0x00;                                    // канал пульта 00
  if (!p && !t) { out[1] = 0x00; out[2] = 0x08; out[3] = 0x08; out[4] = 0xA1; return 5; }   // стоп
  out[1] = 0x3F;
  const uint8_t idle = s_ytIdleOne ? 0x01 : 0x00;
  out[2] = p ? (uint8_t)((pan > 0 ? 0x50 : 0x30) | ytStep(pan)) : idle;
  out[3] = t ? (uint8_t)((tilt > 0 ? 0xB0 : 0x90) | ytStep(tilt)) : idle;
  out[4] = 0xA1;
  return 5;
}

static const PtzProtocol PROTOCOLS[] = {
  // повтор 3 мс: пульт шле пакети безперервно, поки джойстик відхилено (пауза > 3 мс — голова смикається); стоп — 8 разів
  {"zifon-yt1500", "Zifon YT1500Pro (канал 00)", 3, 8, false, ytRadio, ytEncode},
};
static const int PROTOCOL_COUNT = sizeof(PROTOCOLS) / sizeof(PROTOCOLS[0]);

const PtzProtocol* ptzProtocols(int& count) { count = PROTOCOL_COUNT; return PROTOCOLS; }

const PtzProtocol* ptzProtocolById(const String& id) {
  for (int i = 0; i < PROTOCOL_COUNT; i++) if (id == PROTOCOLS[i].id) return &PROTOCOLS[i];
  return nullptr;
}
