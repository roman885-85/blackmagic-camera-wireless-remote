#pragma once
// Рух поворотної голови: справжні швидкості її ступенів, оцінка положення й двигун програм.
//
// Голова (Zifon YT1500Pro) не повідомляє, де вона, і знає лише 8 ступенів швидкості на вісь. До 23.12.2026 міст рахував
// «ступінь × 1/8 найбільшої» — а насправді ступені зовсім не рівномірні (панорама: 1-ша 0,7 °/с, 5-та 2,7, 8-ма 19),
// тож кожна точка «від’їжджала» і програма не збігалася із записаною. Тут — таблиця, заміряна по живій картинці, а коли
// програма на Mac бачить картинку, вона на ходу повідомляє, де голова насправді (Head::see), і рух кінчається в точці.
//
// Файл навмисно без Arduino: той самий код перевіряється на Mac (tools/motion) — на моделі голови й на справжній голові.
#include <stdint.h>

namespace motion {

constexpr int STEPS = 8;

// Властивості осі. Перший індекс: 0 — праворуч / вгору (плюс), 1 — ліворуч / вниз (мінус).
struct Axis {
  float v[2][STEPS];     // швидкість ступені, °/с
  float dead[2][STEPS];  // рушаючи зі спокою на цій ступені, голова стільки секунд ще стоїть
  float run[2][STEPS];   // скільки ще докочується, гальмуючи з цієї ступені до нуля, °
  float slack;           // половина люфту, °: повільна зупинка лишає його вибраним у бік руху, швидка — вибирає інерцією
  uint8_t slow;          // ступені 1..slow зупиняються «повільно»
  float creep;           // на скільки ще сповзе після «стоп», якщо друга вісь у цей час їде (нахил: дрижання зменшує тертя), °
};
const Axis& factory(int axis);      // заводська таблиця: 0 — панорама, 1 — нахил

struct Point { float pan = 0, tilt = 0; uint8_t speed = 60, accel10 = 10, smooth = 70; uint16_t hold10 = 10, time10 = 0; };
//  speed — % найбільшої (та сама ступінь, що й у джойстика з таким обмеженням); accel10 — розгін і гальмування, 0,1 с;
//  smooth — м’якість, %; hold10 — пауза в точці, 0,1 с; time10 — переїхати за стільки (0,1 с; 0 — за швидкістю)

// Оцінка положення голови за ступенями, які вона справді виконує.
class Head {
 public:
  Head();
  Axis ax[2];
  // −8..8; dt — скільки секунд минуло. Голова не підтверджує команд — подавати 0, 0 (вона стоїть). Викликати й у спокої.
  void feed(int stepPan, int stepTilt, float dt);
  void put(float pan, float tilt);                 // голова насправді тут і стоїть (нуль, точка)
  // Клієнт бачить на картинці, де голова була age секунд тому (також на ходу). Виправляє оцінку й потроху — швидкості.
  // false — замір відкинуто (застарий або стрибок, якого ще не підтвердив другий замір).
  bool see(float pan, float tilt, float age);
  float pos(int a) const { return x_[a] + c_[a]; } // де вісь (разом із тим, що ще докотиться)
  float real(int a) const { return x_[a]; }        // де вісь просто зараз
  float rest(int a) const;                         // де зупиниться, якщо зараз подати «стоп»
  int step(int a) const { return k_[a]; }
  float slackLeft(int a, int sign) const { return sign * (sign * ax[a].slack - s_[a]); }   // скільки люфту ще вибирати
  float deadLeft(int a, int sign, int step) const { return k_[a] ? wait_[a] : ax[a].dead[sign < 0][step - 1]; }
  // найнижча ступінь, якою вісь справді рушає. Униз першою ступенню голова часом не їде зовсім: поки картинка це бачить —
  // нехай пробує (не поїхала — see підніме межу), а наосліп — лише з другої, інакше до точки не доїхала б, і ніхто б не знав
  int low(int a, int sign) const { const int k = low_[a][sign < 0]; return a && sign < 0 && k < 2 && ago_ > 3 ? 2 : k; }
  void fresh() { low_[0][0] = low_[0][1] = low_[1][0] = low_[1][1] = 1; }
  void scale(int a, float maxSpeed);               // уся таблиця осі — під найбільшу швидкість maxSpeed °/с
  void reset() { ax[0] = factory(0); ax[1] = factory(1); fresh(); taught = 0; }     // заводські швидкості
  float maxSpeed(int a) const { return (ax[a].v[0][STEPS - 1] + ax[a].v[1][STEPS - 1]) / 2; }
  float odo(int a) const { return odo_[a]; }       // скільки вісь проїхала за командами, ° (без виправлень) — щоб клієнт бачив, чи їде картинка разом із головою
  float seenAgo() const { return ago_; }           // скільки секунд тому був знімок, за яким виправляли востаннє
  uint32_t taught = 0;                             // скільки разів картинка уточнила швидкості (щоб знати, коли зберегти)

 private:
  static constexpr int HIST = 48;                  // ~1,2 с минулого, щоб замір «із минулого» ліг на своє місце
  static constexpr uint32_t TICK = 250;
  float odo_[2] = {0, 0}, x_[2] = {0, 0}, c_[2] = {0, 0}, s_[2] = {0, 0}, wait_[2] = {0, 0}, e_[2] = {0, 0};   // c — накат, s — люфт, e — сповзання
  int8_t k_[2] = {0, 0};
  uint8_t low_[2][2] = {{1, 1}, {1, 1}};
  // годинник — цілі десяті мілісекунди: float за добу роботи моста втратив би точність; порівнюємо лише різниці
  uint32_t clk_ = 0, steady_[2] = {0, 0}, fromAt_[2] = {0, 0};
  float ago_ = 1000, from_[2] = {0, 0}, odd_[2] = {0, 0};          // from — звідки міряємо швидкість рівного ходу
  bool gauge_[2] = {false, false}, isOdd_ = false;
  struct Past { uint32_t t; float x[2]; } h_[HIST];
  int hn_ = 0, hi_ = 0;
  bool past(uint32_t t, float out[2]) const;
  friend float estimate(Head& h, float fromPan, float fromTilt, const Point& to);
};

// Один переїзд: обидві осі рушають разом і приходять разом, гальмування — рівно до точки.
class Move {
 public:
  void start(const Head& h, const Point& p, bool eye);   // eye — є картинка: останні пів секунди їхати найповільніше
  bool tick(const Head& h, float now, int out[2]);       // now — секунди від старту; out — ступені осей; false — приїхали
  float eta() const { return total_; }                   // розрахований час, с
 private:
  struct Leg { int sign = 0, top = 0, cur = 0; bool braked = false, done = true; float goal = 0, delay = 0, idle = 0, up[STEPS + 1] = {}, dwell[STEPS + 1] = {}, land[STEPS + 1] = {}; };
  Leg leg_[2];
  float total_ = 0;
  bool eye_ = false;
  void shape(const Head& h, int a, int top, float ramp, float smooth, Leg& g) const;
  int next(const Leg& g, int k) const;                             // на яку ступінь гальмувати зі ступені k
  float limit(const Head& h, int a, const Leg& g, int k, float creep = 0) const;   // за скільки ° до точки сходити зі ступені k
  float time(const Head& h, int a, const Leg& g, int k, float dist, bool fresh) const;
};

// Скільки триватиме переїзд між двома місцями (для показу).
float estimate(Head& h, float fromPan, float fromTilt, const Point& to);

// Програма: точки по черзі, паузи, повтор, звірка з картинкою.
class Program {
 public:
  enum Phase : uint8_t { Idle, Moving, Settling, Aligning, Holding };
  static constexpr int MAX = 16;
  // eye — клієнт обіцяє слати заміри за картинкою (see); без них програма йде за розрахунком
  void start(const Point* pts, int n, int from, bool only, bool eye, Head& h, uint32_t ms);
  void stop() { ph_ = Idle; }
  // Виклик щоразу, як прокинулась задача; out — ступені осей. false — програма не йде (або щойно скінчилась).
  bool tick(Head& h, uint32_t ms, bool loop, int out[2]);
  Phase phase() const { return ph_; }
  int at() const { return i_; }
  int count() const { return n_; }
  int tries() const { return tries_; }
  bool stuck() const { return stuck_; }            // до точки не доїхали: обмежувач або голову тримають
  float left(uint32_t ms) const;                   // скільки секунд лишилося в цій фазі
  uint32_t sinceStart(uint32_t ms) const { return ms - t0_; }      // мс від початку цього переїзду
 private:
  void go(const Head& h, uint32_t ms);
  void hold(uint32_t ms);
  void nudge(const Head& h, uint32_t ms);
  Point pts_[MAX];
  int n_ = 0, i_ = 0, tries_ = 0;
  bool only_ = false, eye_ = false, stuck_ = false, lead_ = false;     // lead — їдемо до першої точки цього пуску
  Phase ph_ = Idle;
  uint32_t t0_ = 0, until_ = 0, still_ = 0;
  Move mv_;
};

}  // namespace motion
