// Проверка движения FZ-1 (FZ1/motion.cpp) на компьютере: такт 20 кГц и цикл 1 кГц моделируются, шаги считаются
// по переключениям вывода STEP, направление — по выводу DIR. Запуск: test/run.sh
#include <cstdio>
#include "Arduino.h"
#include "../FZ1/motion.h"
#include "../FZ1/store.h"

uint8_t PORTD = 0, PIND = 0x0C, TCCR1A, TCCR1B, TIMSK1;
uint16_t OCR1A, TCNT1;
Cfg cfg;
static uint64_t t_us = 0;
uint32_t millis() { return (uint32_t)(t_us / 1000); }
uint32_t micros() { return (uint32_t)t_us; }
void TIMER1_COMPA_vect(void);

static int fails = 0;
#define CHECK(c, ...) do { if (!(c)) { fails++; printf("  FAIL %s:%d ", __FILE__, __LINE__); printf(__VA_ARGS__); printf("\n"); } } while (0)

// «Мотор»: считает шаги по фронтам STEP (dedge: каждый фронт — шаг) с учётом DIR и инверсии направления.
static int32_t motor[2];
static uint8_t lastPort = 0;
static int32_t worst[2][2];               // наименьшее и наибольшее положение за прогон

static void tick() {
  t_us += 50;
  TIMER1_COMPA_vect();
  const uint8_t ch = PORTD ^ lastPort;
  for (uint8_t ax = 0; ax < 2; ax++) {
    const uint8_t stepBit = ax == AX_Z ? 6 : 4, dirBit = ax == AX_Z ? 7 : 5;
    if (ch & (1 << stepBit)) {
      const bool hi = PORTD & (1 << dirBit);
      const bool neg = hi ^ (cfg.ax[ax].inv != 0);   // DIR = neg ^ inv  →  neg = DIR ^ inv
      motor[ax] += neg ? -1 : 1;
    }
  }
  lastPort = PORTD;
}
static void runMs(uint32_t ms, void (*each)(uint32_t) = nullptr) {
  for (uint32_t i = 0; i < ms; i++) {
    for (int k = 0; k < 20; k++) tick();
    motionUpdate();
    if (each) each(i);
    for (uint8_t ax = 0; ax < 2; ax++) {
      const int32_t p = motionPos(ax);
      if (p < worst[ax][0]) worst[ax][0] = p;
      if (p > worst[ax][1]) worst[ax][1] = p;
    }
  }
}
static void resetWorst() { for (uint8_t a = 0; a < 2; a++) worst[a][0] = worst[a][1] = motionPos(a); }
static bool settle(uint32_t maxMs) {
  for (uint32_t i = 0; i < maxMs; i++) { runMs(1); if (!motionMoving(AX_Z) && !motionMoving(AX_F)) return true; }
  return false;
}

static void setup(int32_t posZ, int32_t posF) {
  memset(&cfg, 0, sizeof cfg);
  for (uint8_t i = 0; i < 2; i++) { cfg.ax[i].vmax = 500; cfg.ax[i].lo = 0; cfg.ax[i].hi = 40000; cfg.ax[i].cal = 1; }
  cfg.accel = 1500;
  cfg.pos[AX_Z] = posZ; cfg.pos[AX_F] = posF;
  motionBegin();
  motionReady(AX_Z, true); motionReady(AX_F, true);
  motor[0] = posZ; motor[1] = posF;
  lastPort = PORTD;
  t_us += 2000000;                        // «давно» не крутили ручку
  runMs(5);
}

static void radioZ(uint32_t i) { if (i % 30 == 0) motionSpeed(AX_Z, 100, SRC_RADIO); }

int main() {
  printf("1. у точку й назад, межі / to a point and back, limits\n");
  setup(20000, 20000);
  resetWorst();
  CHECK(motionGoto(AX_Z, 10000, 100, SRC_RADIO), "goto refused");
  CHECK(settle(20000), "did not settle");
  CHECK(motionPos(AX_Z) == 40000, "pos %d", (int)motionPos(AX_Z));
  CHECK(motor[AX_Z] == motionPos(AX_Z), "motor %d vs pos %d (steps lost/extra)", (int)motor[AX_Z], (int)motionPos(AX_Z));
  CHECK(worst[AX_Z][1] <= 40000, "overshoot to %d", (int)worst[AX_Z][1]);
  CHECK(motionPos10k(AX_Z) == 10000, "p10k %u", motionPos10k(AX_Z));
  motionGoto(AX_Z, 2500, 50, SRC_RADIO);
  CHECK(settle(20000), "did not settle");
  CHECK(motionPos(AX_Z) == 10000 && motor[AX_Z] == 10000, "pos %d motor %d", (int)motionPos(AX_Z), (int)motor[AX_Z]);
  CHECK(motionPos(AX_F) == 20000 && motor[AX_F] == 20000, "focus moved: %d", (int)motionPos(AX_F));

  printf("2. швидкість від моста: стоп на межі / bridge speed: stops at the limit\n");
  resetWorst();
  runMs(8000, radioZ);
  CHECK(motionPos(AX_Z) <= 40000 && motionPos(AX_Z) >= 39990, "pos %d", (int)motionPos(AX_Z));
  CHECK(worst[AX_Z][1] <= 40000, "beyond limit: %d", (int)worst[AX_Z][1]);
  CHECK(motor[AX_Z] == motionPos(AX_Z), "motor %d pos %d", (int)motor[AX_Z], (int)motionPos(AX_Z));

  printf("3. міст замовк — стоп через 0,3 с / bridge silent: stop after 0.3 s\n");
  motionGoto(AX_Z, 0, 100, SRC_RADIO); settle(20000);
  motionSpeed(AX_Z, 40, SRC_RADIO);
  runMs(250);
  CHECK(motionMoving(AX_Z), "stopped too early");
  const int32_t p300 = motionPos(AX_Z);
  CHECK(settle(1500), "deadman did not stop");
  CHECK(motionPos(AX_Z) - p300 < 2000, "ran %d after deadman", (int)(motionPos(AX_Z) - p300));
  CHECK(millis() > 0, "");

  printf("4. ручка: точний зсув, міст не перебиває / knob: exact move, bridge does not interfere\n");
  const int32_t before = motionPos(AX_F);
  motionJog(AX_F, 800);
  motionSpeed(AX_F, -100, SRC_RADIO);     // должно быть отброшено (ручку только что крутили)
  CHECK(settle(5000), "jog did not settle");
  CHECK(motionPos(AX_F) == before + 800 && motor[AX_F] == before + 800, "jog %d", (int)(motionPos(AX_F) - before));
  motionSpeed(AX_F, -100, SRC_RADIO);
  runMs(10);
  CHECK(!motionMoving(AX_F) || motionPos(AX_F) == before + 800, "radio overrode knob");
  t_us += 1100000;
  motionSpeed(AX_F, -100, SRC_RADIO);
  runMs(100);
  CHECK(motionPos(AX_F) < before + 800, "radio ignored after knob idle 1 s");
  motionStop(AX_F); settle(5000);

  printf("5. стоп від моста й вимкнені команди / stop from the bridge, commands off\n");
  cfg.lock = 1;
  const int32_t pl = motionPos(AX_Z);
  motionSpeed(AX_Z, 100, SRC_RADIO);
  runMs(200);
  CHECK(motionPos(AX_Z) == pl, "lock ignored");
  CHECK(!motionGoto(AX_Z, 5000, 50, SRC_RADIO), "goto while locked");
  cfg.lock = 0;

  printf("6. ручка без меж і з межами / knob without and with limits\n");
  motionGoto(AX_Z, 0, 100, SRC_CONSOLE); settle(20000);
  motionFree(AX_Z, true);
  motionJog(AX_Z, -1500);
  settle(5000);
  CHECK(motionPos(AX_Z) == -1500, "free jog %d", (int)motionPos(AX_Z));
  motionFree(AX_Z, false);
  t_us += 1100000;
  motionJog(AX_Z, -100);                   // за пределом: дальше не едет
  settle(5000);
  CHECK(motionPos(AX_Z) == -1500, "moved beyond limit: %d", (int)motionPos(AX_Z));
  motionJog(AX_Z, 3000);                   // внутрь — можно, цель ограничена пределом 0..40000
  settle(5000);
  CHECK(motionPos(AX_Z) == 1400 || motionPos(AX_Z) == 1500, "back inside: %d", (int)motionPos(AX_Z));

  printf("7. зворотний напрямок: кроки й лік збігаються / reversed: steps and count match\n");
  setup(1000, 1000);
  cfg.ax[AX_Z].inv = 1; motionApplyDir();
  motionGoto(AX_Z, 5000, 100, SRC_RADIO); settle(20000);
  CHECK(motionPos(AX_Z) == 20000 && motor[AX_Z] == 20000, "inv pos %d motor %d", (int)motionPos(AX_Z), (int)motor[AX_Z]);
  motionGoto(AX_Z, 0, 100, SRC_RADIO); settle(20000);
  CHECK(motionPos(AX_Z) == 0 && motor[AX_Z] == 0, "inv back pos %d motor %d", (int)motionPos(AX_Z), (int)motor[AX_Z]);

  printf("8. живлення зникло — одразу стоп / power lost: immediate stop, no commands\n");
  motionSpeed(AX_F, 100, SRC_CONSOLE);
  runMs(300);
  motionReady(AX_F, false);
  const int32_t ph = motionPos(AX_F);
  runMs(100);
  CHECK(motionPos(AX_F) == ph && !motionMoving(AX_F), "moved after halt");
  motionSpeed(AX_F, 100, SRC_CONSOLE);
  runMs(100);
  CHECK(motionPos(AX_F) == ph, "moved while not ready");

  printf("9. EC11: 3 клацання вперед, 1 назад / 3 clicks forward, 1 back\n");
  encTake();
  const uint8_t fwd[4] = {0x08, 0x0C, 0x04, 0x00};   // B,A на PD3,PD2: 00 → 10 → 11 → 01 → 00
  PIND = 0x00; runMs(3); encTake();
  for (int d = 0; d < 3; d++) for (int s = 0; s < 4; s++) { PIND = fwd[s]; runMs(2); }
  int16_t e = encTake();
  CHECK(e == 3, "enc %d", e);
  for (int s = 2; s >= 0; s--) { PIND = fwd[s]; runMs(2); }
  PIND = 0x00; runMs(2);
  e = encTake();
  CHECK(e == -1, "enc back %d", e);

  printf(fails ? "ПОМИЛОК / errors: %d\n" : "Усі перевірки пройдено / all tests passed\n", fails);
  return fails ? 1 : 0;
}
