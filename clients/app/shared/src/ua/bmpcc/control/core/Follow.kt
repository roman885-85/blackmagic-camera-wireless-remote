// Стеження головою за об’єктом (24.12.2026) — самий розрахунок, без екрана, мережі й відео: де об’єкт насправді, куди він іде
// і якою ступенню вести голову, щоб він лишався на своєму місці в кадрі. Перевірка — desktop/FollowSim.kt.
//
// Складність — у запізненні: картинка показує минуле (камера, HDMI, карта — ~0,1 с), команда йде до голови ще ~0,05 с, а повільні
// ступені рушають лише за 0,2–0,36 с. Якби голова просто їхала «туди, де зараз рамка», вона щоразу проскакувала б і гойдалася.
// Тому програма веде голову «на папері» (HeadModel — за командами, які сама й послала): з положення голови на мить КАДРУ й місця
// об’єкта в кадрі виходить, де об’єкт у залі; а куди їхати — рахуємо від того, де голова буде, коли команда до неї дійде.
package ua.bmpcc.control.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/** Вісь голови: швидкості ступенів 1…8, °/с ([0] — у «плюс», [1] — у «мінус»); «мертвий» час на старті, с; вибіг після «стоп», °. */
class AxisSpec(val v: Array<FloatArray>, val dead: Array<FloatArray>, val run: Array<FloatArray>) {
    fun speed(k: Int): Float = if (k == 0) 0f else if (k > 0) v[0][k - 1] else -v[1][-k - 1]
    fun dead(k: Int): Float = if (k == 0) 0f else dead[if (k > 0) 0 else 1][abs(k) - 1]
    fun run(k: Int): Float = if (k == 0) 0f else run[if (k > 0) 0 else 1][abs(k) - 1]

    /** Ті самі «мертвий» час і вибіг, а швидкості — уточнені мостом ([table] — середні по двох напрямках). */
    fun taught(table: List<Float>?): AxisSpec {
        if (table == null || table.size < STEPS || table.any { !it.isFinite() || it <= 0f }) return this
        return AxisSpec(Array(2) { d -> FloatArray(STEPS) { i -> v[d][i] * (table[i] / ((v[0][i] + v[1][i]) / 2)).coerceIn(0.5f, 2f) } }, dead, run)
    }

    companion object {
        const val STEPS = 8
        // Заміряно 23.12.2026 на справжній голові (ті самі числа, що в прошивці: src/motion.cpp)
        val PAN = floatArrayOf(0.67f, 0.95f, 1.60f, 2.06f, 2.68f, 6.55f, 12.4f, 18.8f).let { v ->
            val d = floatArrayOf(0.32f, 0.36f, 0.32f, 0.32f, 0.22f, 0.05f, 0.03f, 0.03f); val r = floatArrayOf(0.06f, 0.13f, 0.22f, 0.30f, 0.35f, 0.36f, 0.40f, 0.70f)
            AxisSpec(arrayOf(v, v), arrayOf(d, d), arrayOf(r, r)) }
        val TILT = AxisSpec(
            arrayOf(floatArrayOf(1.45f, 3.00f, 3.85f, 4.20f, 4.45f, 4.58f, 4.65f, 4.72f), floatArrayOf(1.30f, 2.75f, 3.50f, 3.80f, 4.05f, 4.18f, 4.28f, 4.36f)),
            arrayOf(floatArrayOf(0.22f, 0.10f, 0.09f, 0.07f, 0.06f, 0.05f, 0.04f, 0.03f), floatArrayOf(0.32f, 0.10f, 0.09f, 0.07f, 0.06f, 0.05f, 0.04f, 0.03f)),
            arrayOf(floatArrayOf(0.12f, 0.40f, 0.60f, 0.65f, 0.72f, 0.85f, 0.90f, 0.95f), floatArrayOf(0.05f, 0.20f, 0.35f, 0.55f, 0.65f, 0.72f, 0.75f, 0.80f)))
    }
}

/** Кадр показує те, що було стільки секунд тому (камера, HDMI, карта). На справжній камері 24.12.2026 — 0,07–0,15 с. */
const val SHOT_LAG = 0.1

/** Вісь голови «на папері»: де вона (° від довільного нуля), якщо послані команди дійшли. */
class HeadModel(private val a: AxisSpec) {
    var x = 0f; private set
    var k = 0; private set
    private var wait = 0f
    private var coast = 0f

    fun go(cmd: Int, dt: Float) {
        if (cmd != k) {
            if (k != 0) {                                  // гальмує: до нижчої ступені або до нуля
                val now = if (cmd.sign == k.sign) cmd else 0
                if (abs(now) < abs(k)) coast += k.sign * (a.run(k) - a.run(now))
            }
            if (cmd != 0) { val w = a.dead(cmd); wait = if (k == 0 || cmd.sign != k.sign) w else min(w, wait) }
            k = cmd
        }
        if (coast != 0f) { val d = coast * min(1f, dt / COAST); x += d; coast -= d }
        if (k != 0) { val u = min(dt, wait); wait -= u; x += a.speed(k) * (dt - u) }
    }
    /** Скільки ще проїде, якщо зупинити зараз. */
    val rest: Float get() = coast + k.sign * a.run(k)
    val still: Boolean get() = k == 0 && abs(coast) < 1e-3f
    fun copy(spec: AxisSpec = a) = HeadModel(spec).also { it.x = x; it.k = k; it.wait = wait; it.coast = coast }
    /** Стоїть на [x], і давно. */
    fun stand(x: Float) { this.x = x; k = 0; wait = 0f; coast = 0f }

    private companion object { const val COAST = 0.12f }
}

/**
 * Шлях осі за посланими командами: де голова була останні півтори секунди й де буде, коли подіють ті, що ще в дорозі. Пише його той,
 * хто шле команди, а читає ще й потік картинки (HeadPath.turn): на скільки за час між двома кадрами повернулась камера.
 */
class AxisPath(spec: AxisSpec) {
    private var model = HeadModel(spec)
    private var clock = Double.NaN
    private val queue = ArrayDeque<Pair<Double, Int>>()          // послані команди, що ще не діяли: коли почнуть і яка ступінь
    private var acting = 0                                       // ступінь, що діє на голову зараз (за розрахунком)
    private val trail = ArrayDeque<Pair<Double, Float>>()        // де голова була останні 1,5 с
    /** Скільки проїхала від початку, °. */
    val x: Float @Synchronized get() = model.x

    /** Швидкості голови уточнено: далі рахуємо за новими. */
    @Synchronized fun teach(spec: AxisSpec) { model = model.copy(spec) }

    @Synchronized fun advance(t: Double) {
        if (clock.isNaN()) { clock = t; trail.addLast(t to model.x); return }
        if (t - clock > KEEP && queue.isEmpty() && acting == 0 && model.still) { clock = t; trail.clear(); trail.addLast(t to model.x); return }      // довго стояла
        while (clock < t - 1e-6) {
            val dt = min(TICK, t - clock)
            while (queue.isNotEmpty() && queue.first().first <= clock) acting = queue.removeFirst().second
            model.go(acting, dt.toFloat()); clock += dt
            trail.addLast(clock to model.x)
        }
        while (trail.size > 2 && trail.first().first < t - KEEP) trail.removeFirst()
    }
    @Synchronized fun at(t: Double): Float {
        if (trail.isEmpty()) return model.x
        if (t >= trail.last().first) return trail.last().second
        for (i in trail.size - 1 downTo 1) { val (a, x) = trail[i - 1]; if (a <= t) { val (b, y) = trail[i]; return x + (y - x) * ((t - a) / max(1e-6, b - a)).toFloat() } }
        return trail.first().second
    }
    /** Де голова буде на мить [t] і скільки ще докотиться, якщо тоді ж зупинити. */
    @Synchronized fun ahead(t: Double): Pair<Float, Float> {
        val m = model.copy(); var c = clock; var k = acting; val q = ArrayDeque(queue)
        while (c < t - 1e-6) { val dt = min(TICK, t - c); while (q.isNotEmpty() && q.first().first <= c) k = q.removeFirst().second; m.go(k, dt.toFloat()); c += dt }
        while (q.isNotEmpty()) k = q.removeFirst().second
        if (k != m.k) m.go(k, 0f)
        return m.x to m.rest
    }
    /** Послано ступінь [k]; почне діяти на мить [t]. */
    @Synchronized fun send(t: Double, k: Int) { if ((queue.lastOrNull()?.second ?: acting) != k) queue.addLast(t to k) }
    /** Команди не доходять: голова стала сама. [since] — відколи стоїть: шлях, який ми їй відтоді приписали, скасовуємо. */
    @Synchronized fun halt(now: Double, since: Double = now) {
        advance(now); queue.clear()
        if (since >= now) { queue.addLast(now to 0); return }
        val x = at(since); model.stand(x); acting = 0
        for (i in trail.indices) if (trail[i].first > since) trail[i] = trail[i].first to x
    }

    private companion object { const val TICK = 0.01; const val KEEP = 1.5 }
}

/**
 * Поворот голови між двома кадрами, ° (вправо й угору — плюс): скільки вона проїхала за командами ([pan], [tilt]) і скільки щонайбільше могла
 * ([farPan], [farTilt]). [focal] — фокусна в ширинах кадру, 0 — об’єктив невідомий.
 */
class Turn(val pan: Float, val tilt: Float, val farPan: Float, val farTilt: Float, val focal: Float)

/**
 * Шлях обох осей за командами, що послала ця програма. Рамці на об’єкті (фокус, стеження) треба знати, що між двома кадрами голова
 * повернулась, — інакше вона чекає предмет на старому місці, а він за чверть секунди вже далеко.
 */
class HeadPath {
    private val pan = AxisPath(AxisSpec.PAN); private val tilt = AxisPath(AxisSpec.TILT)
    /** Виміряні швидкості голови, °/с на ступінь (/api/ptz). */
    fun teach(speed: List<List<Float>>) { pan.teach(AxisSpec.PAN.taught(speed.getOrNull(0))); tilt.teach(AxisSpec.TILT.taught(speed.getOrNull(1))) }
    /** На мить [now] (с) послано ступені [p], [t]; до голови команда йде [delay] с. */
    fun send(now: Double, delay: Double, p: Int, t: Int) { pan.advance(now); tilt.advance(now); pan.send(now + delay, p); tilt.send(now + delay, t) }
    /** Скільки голова проїхала за нашими командами на мить [t] (с): пан, нахил, °. */
    fun where(t: Double): Pair<Float, Float> { pan.advance(t); tilt.advance(t); return pan.at(t) to tilt.at(t) }
    /** Поворот між кадрами, що прийшли у [from] і [to] (с). null — голова стояла. */
    fun turn(from: Double, to: Double, focal: Float): Turn? {
        if (to <= from || to - from > 0.5) return null
        val a = from - SHOT_LAG; val b = to - SHOT_LAG
        pan.advance(to); tilt.advance(to)
        fun by(q: AxisPath, d: Double) = q.at(b + d) - q.at(a + d)
        // коли саме команда подіяла, відомо з точністю до десятої секунди: дивимось і трохи раніше, і трохи пізніше
        fun far(q: AxisPath) = maxOf(abs(by(q, 0.0)), abs(by(q, -SLIP)), abs(by(q, SLIP)))
        val fp = far(pan); val ft = far(tilt)
        return if (fp < 0.002f && ft < 0.002f) null else Turn(by(pan, 0.0), by(tilt, 0.0), fp, ft, focal)
    }
    private companion object { const val SLIP = 0.1 }
}

/**
 * Як вести: [zone] — на скільки градусів об’єкт може відійти, поки голова стоїть; [tau] — за скільки секунд наздоганяємо;
 * [acc] — найбільше прискорення, °/с²; [catch] — найбільша швидкість понад швидкість самого об’єкта, °/с; [back] — як швидко
 * вертаємо об’єкт на місце, коли він уже став, °/с; [most] — швидше не їдемо взагалі: поки «стоп» дійде, об’єкт був би вже за кадром;
 * [bring] — так швидко підводимо до місця об’єкт, що сам стоїть (поставити по центру): поспішати нікуди, а ривок видно в ефірі;
 * [free] — вільна зона: на стільки об’єкт може відійти від свого місця, поки голова стоїть (рушили — ставимо точно, за [zone]).
 */
class Pace(val zone: Float, val tau: Float, val acc: Float, val catch: Float, val back: Float, val most: Float = 99f, val bring: Float = catch, val free: Float = zone)

/**
 * Одна вісь. [see] — на кожен кадр: коли знято й на скільки градусів об’єкт відійшов від свого місця (плюс — голові треба в
 * «плюс»); [tick] — кожні ~40 мс: яку ступінь слати зараз. Час — секунди за одним годинником.
 */
class AxisFollow(val spec: AxisSpec) {
    private val path = AxisPath(spec)

    // Об’єкт у залі: кут (у відліку моделі голови) і швидкість — фільтр із забуванням
    private var pos = 0f; private var vel = 0f; private var at = Double.NaN
    private var miss = 0f                                        // стала похибка передбачення: об’єкт змінив хід
    private var drift = 0f                                       // повільніша оцінка швидкості: хитання на місці гасне, хода — ні
    private val past = ArrayDeque<Pair<Double, Float>>()         // де об’єкт був останню секунду: іде він чи лише хитається на місці
    private val seat = ArrayDeque<Pair<Double, Float>>()         // те саме за довший час і рідше: чи вміщається все в велику вільну зону
    private var over = 0f                                        // скільки секунд об’єкт поза зоною спокою
    private var late = 0f; private var boost = 0                 // відстаємо й не наздоганяємо: на яку ступінь перейшли на мить
    private var u = 0f                                           // швидкість, до якої плавно йдемо
    private var last = Double.NaN
    /** Голова зараз веде (не в спокої). */
    var moving = false; private set
    /** Яку ступінь слали востаннє. */
    var step = 0; private set
    /** Швидкість об’єкта, °/с, і на скільки він не на місці, ° (для екрана й стендів). */
    val speed: Float get() = vel
    var error = 0f; private set
    /** Скільки голова проїхала за розрахунком від початку. */
    val way: Float get() = path.x
    // Далі цих меж (° шляху від початку) голову не ведемо, хоч би куди пішов об’єкт
    private var lo = -1e6f; private var hi = 1e6f
    /** Об’єкт за межею: голова стоїть на ній і чекає. */
    var capped = false; private set
    /** Місце в кадрі щойно вибрали: поставити точно, хоч об’єкт і всередині вільної зони. */
    private var eager = false
    fun range(from: Float, to: Float) { lo = from; hi = to }
    /** Місце, де тримати, пересунули на стільки градусів: об’єкт у залі не рухався, тож і швидкість йому не приписуємо. */
    fun shift(d: Float) { eager = true; if (at.isNaN() || d == 0f) return; pos += d; for (q in listOf(past, seat)) for (i in q.indices) q[i] = q[i].first to q[i].second + d }
    /** Проїхати ще [d]° і стати — ніби об’єкт стоїть там. */
    fun goal(now: Double, d: Float) { path.advance(now); see(now, d); eager = true }

    /** [shot] — коли знято кадр; [off] — ° від місця, де об’єкт має бути. */
    fun see(shot: Double, off: Float) {
        path.advance(shot)
        val z = path.at(shot) + off
        val dt = shot - at
        if (at.isNaN() || dt > GAP) { pos = z; vel = 0f; drift = 0f; at = shot; miss = 0f; past.clear(); past.addLast(shot to z); seat.clear(); seat.addLast(shot to z); return }        // вперше чи після перерви — з чистого аркуша
        if (dt <= 1e-4) return
        val p = pos + vel * dt.toFloat(); val r = z - p
        // Об’єкт рушив чи став: похибка кілька кадрів одного знака — віримо новим кадрам більше; рівно йде — згладжуємо сильніше
        miss += (r - miss) * (1 - exp(-dt / 0.12)).toFloat()
        val tau = SMOOTH / (1f + min(2f, abs(miss) / SHARP))
        val th = exp(-dt / tau).toFloat(); val g = 1 - th * th; val h = (1 - th) * (1 - th)
        pos = p + g * r; vel = (vel + h * r / dt.toFloat()).coerceIn(-MAX, MAX); at = shot
        drift += (vel - drift) * (1 - exp(-dt / 0.7)).toFloat()
        past.addLast(shot to pos); while (past.size > 2 && past[1].first < shot - WALK) past.removeFirst()
        if (shot - seat.last().first >= 0.1) seat.addLast(shot to pos); while (seat.first().first < shot - SEAT) seat.removeFirst()
    }

    /** Зв’язок урвався: команди не доходять, голова стала сама («мертва рука» моста) — на мить [since]. */
    fun halt(now: Double, since: Double = now) { path.halt(now, since); step = 0; u = 0f; moving = false; forget() }

    /** Об’єкта не видно: де він і куди йшов — уже не знаємо. */
    fun forget() { at = Double.NaN; vel = 0f; drift = 0f; miss = 0f; over = 0f; boost = 0; late = 0f; past.clear(); seat.clear() }

    /**
     * Де стати, щоб усе, де об’єкт був останні секунди, лишалось у зоні ±[m]: якнайближче до нього самого. Ставили б голову точно на того,
     * хто ходить туди-сюди, — наступний його крок назад знову виводив би за зону, і голова їздила б без кінця. null — такого місця немає: він іде.
     */
    private fun hold(m: Float, quick: Float): Float? {
        var a = pos; var b = pos
        for ((_, x) in seat) { if (x < a) a = x; if (x > b) b = x }
        val goes = vel > quick && pos > b - m * 0.1f || vel < -quick && pos < a + m * 0.1f         // швидко йде туди, де ще не був
        return if (goes || b - a > 2 * m) null else pos.coerceIn(b - m, a + m)
    }

    /**
     * Яку ступінь слати. [delay] — за скільки секунд команда дійде до голови; [ok] — об’єкт видно (ні — гальмуємо до зупинки);
     * [urgent] — об’єкт от-от вийде з кадру: ведемо жвавіше.
     */
    fun tick(now: Double, delay: Double, p: Pace, ok: Boolean, urgent: Boolean = false): Int {
        path.advance(now)
        val dt = if (last.isNaN()) 0.04f else (now - last).toFloat().coerceIn(0.005f, 0.3f); last = now
        val acc = if (urgent) p.acc * 2 else p.acc
        if (!ok || at.isNaN()) {
            capped = false; over = 0f; late = 0f; boost = 0; u -= u.coerceIn(-acc * 1.5f * dt, acc * 1.5f * dt)
            if (abs(u) < abs(spec.speed(1)) * 0.7f) { u = 0f; moving = false }
            return send(now + delay, if (u == 0f) 0 else pick(u))
        }
        val t = now + delay
        val (x, rest) = path.ahead(t)
        val near = pos + vel * (t - at).toFloat().coerceIn(0f, LOOK); capped = near < lo || near > hi
        val roomy = !eager && p.free > p.zone * 1.01f            // вільну зону вибрали більшу за звичайну
        val stay = if (roomy) hold(p.free * 0.78f, max(abs(spec.speed(1)) * 1.5f, p.back * 0.7f)) else null
        val e = (stay ?: near).coerceIn(lo, hi) - x; error = e
        val slow = abs(spec.speed(if (e < 0) -1 else 1))
        if (!moving) {
            // Спокій: дрібні рухи людини голову не чіпають. Рушаємо, коли вийшов за зону чи впевнено туди йде
            val free = if (eager) p.zone * 0.5f else p.free
            over = if (abs(if (roomy) pos.coerceIn(lo, hi) - x else e) > free) over + dt else 0f      // у великій — без передбачення: на краю хитання воно ще «летить» далі
            if (over == 0f) eager = false
            val leaves = !roomy && !capped && abs(drift) > slow && drift * e > 0f && abs(e) > free * 0.4f && abs(e + vel * 0.25f) > free * 1.2f
            if (over <= 0.12f && !leaves) { u = 0f; return send(t, 0) }
            moving = true; late = 0f; boost = 0
            u = (vel * 0.4f).coerceIn(-abs(spec.speed(5)), abs(spec.speed(5)))       // об’єкт уже йде — рушаємо не з найтихішої: у неї найдовший «мертвий» час
        }
        // Хитається на місці — не ганяємось: щойно він близько до свого місця, стаємо
        val goes = !capped && stay == null && abs(pos - past.first().second) > p.zone * 0.6f
        if (!goes && abs(e - rest) <= p.zone * (if (eager) 0.2f else if (roomy) 0.3f else 0.5f)) { u = 0f; moving = false; over = 0f; eager = false; return send(t, 0) }
        val v = if (goes) vel else 0f
        // Сам не йде (чи вже став, а ми проїхали далі) — вертаємо м’яко, щоб у кадрі це не впадало в око
        val soft = abs(v) < slow && abs(e) < p.zone * 2.5f
        val cap = if (goes) p.catch else p.bring
        val want = (if (soft) (e / (p.tau * 1.3f)).coerceIn(-p.back, p.back) else v + (e / (if (urgent) p.tau * 0.6f else p.tau)).coerceIn(-cap, cap)).coerceIn(-p.most, p.most)
        val rate = if (u * want <= 0f || abs(want) < abs(u)) acc * (if (u * e < 0f) 2.5f else 1.5f) else acc       // гальмуємо жвавіше, ніж розганяємось
        u += (want - u).coerceIn(-rate * dt, rate * dt)
        var k = pick(u)
        if (soft) {
            // Останні частки градуса: найтихіша ступінь, доки не доїдемо, а не доки «швидкість ближча до нуля»
            if (step != 0 && (e - rest) * step.sign <= p.zone * 0.12f) { k = 0; u = 0f }
            else if (k == 0 && abs(e - rest) > p.zone * 0.4f) k = e.sign.toInt()
        }
        // Сусідні ступені бувають далеко одна від одної (2,7 і 6,6 °/с): якщо на цій відстаємо й не наздоганяємо — на мить на вищу
        val dir = v.sign.toInt(); val lag = e * dir
        if (dir == 0 || step.sign != dir || !goes || lag < p.zone * 0.3f) { boost = 0; late = 0f }
        else if (boost == 0 && lag > p.zone * 1.1f && abs(want - u) < 0.5f) {
            val gain = abs(spec.speed(step)) - abs(v)
            late = if (gain <= 0f || (lag - p.zone * 0.5f) / gain > 1.2f) late + dt else 0f
            if (late > 0.25f) boost = min(AxisSpec.STEPS, abs(step) + 1)
        }
        if (boost != 0 && abs(k) < boost) k = dir * boost
        if (k != 0 && step != 0 && k.sign != step.sign) { k = 0; u = 0f }          // розворот — лише через зупинку
        return send(t, k)
    }

    private fun send(t: Double, k: Int): Int { step = k; path.send(t, k); return k }

    /** Найближча ступінь до швидкості [v]; теперішню тримаємо, доки швидкість не відійшла від неї помітно, — менше ривків у кадрі. */
    private fun pick(v: Float): Int {
        var best = 0; var d = abs(v)
        for (i in 1..AxisSpec.STEPS) { val k = if (v < 0) -i else i; val q = abs(v - spec.speed(k)); if (q < d) { d = q; best = k } }
        if (best == step || step != 0 && best != 0 && best.sign != step.sign) return best
        val up = abs(best) > abs(step)
        val next = if (step == 0) best.sign else if (up) step + step.sign else step - step.sign
        val gap = abs(spec.speed(next) - spec.speed(step))
        return if (abs(v - spec.speed(step)) < gap * HOLD) step else best
    }

    private companion object {
        const val GAP = 0.6                                      // довша перерва в кадрах — починаємо спочатку
        const val WALK = 1.0                                     // за скільки секунд судимо, чи об’єкт іде
        const val SEAT = 6.0                                     // а за скільки — чи він ходить по тому самому місцю (людина переступає за 4–6 с)
        const val LOOK = 0.6f                                    // далі не передбачаємо
        const val SMOOTH = 0.30f
        const val SHARP = 0.25f
        const val MAX = 40f
        const val HOLD = 0.66f
    }
}

/**
 * Обидві осі разом: рамка об’єкта в кадрі → ступені голови. Кути рахуємо з масштабу картинки (фокусна в точках кадру завширшки 256),
 * тому зона спокою й швидкість однакові на око з будь-яким об’єктивом.
 */
class Follower(pan: AxisSpec, tilt: AxisSpec) {
    val pan = AxisFollow(pan); val tilt = AxisFollow(tilt)
    /** Характер: 0 — спокійно, 1 — звичайно, 2 — швидко. */
    var style = 1
    /** Чи вести нахил (ні — лише ліворуч-праворуч) і поворот (ні — лише вгору-вниз). */
    var vertical = true; var across = true
    /** Вільна зона: 0 — мала (своя для кожного характеру), 1 — середня, 2 — велика. */
    var free = 0
    private var scale = LONG; private var aspect = 16f / 9
    /** Місце об’єкта в кадрі, де голова має його тримати (частки кадру). */
    var ax = 0.5f; private set
    var ay = 0.5f; private set
    private var edge = false; private var seen = false
    // голова їде, а картинка ні: вперлася в край чи відео з іншої камери
    private var from = 0f; private var gap = 0f; private var since = 0.0; private var watch = false
    /** Чому стеження спинилось саме («stuck» — голова їде, а картинка — ні); null — усе гаразд. */
    var stuck: String? = null; private set

    /** [scale] — фокусна в точках кадру завширшки 256 (Sight.scale); 0 — невідома: вважаємо об’єктив довгим, тоді ведемо обережніше. */
    fun lens(scale: Float, aspect: Float) { this.scale = if (scale > 0f) scale else LONG; if (aspect > 0.2f) this.aspect = aspect }
    fun aim(x: Float, y: Float) {
        pan.shift(deg((ax - 0.5f) * 256) - deg((x - 0.5f) * 256)); tilt.shift(deg((0.5f - ay) * 256 / aspect) - deg((0.5f - y) * 256 / aspect))
        ax = x; ay = y; watch = false
    }
    /** Голова не відходить від місця ([p], [t] — ° шляху) далі ніж на [far] убік і [up] вгору-вниз. */
    fun range(p: Float, t: Float, far: Float, up: Float) { pan.range(p - far, p + far); tilt.range(t - up, t + up) }
    /** Голова стоїть на межі: об’єкт пішов далі. */
    val capped: Boolean get() = across && pan.capped || vertical && tilt.capped
    /** Нікого не видно: повертаємо ще на [p] і [t] градусів і чекаємо там. */
    fun home(now: Double, p: Float, t: Float) { pan.goal(now, p); tilt.goal(now, t); seen = true; watch = false; edge = false }
    private fun deg(px: Float) = Math.toDegrees(kotlin.math.atan(px / scale.toDouble())).toFloat()
    /** Ширина й висота кадру, °. */
    val wide: Float get() = 2 * deg(128f)
    val high: Float get() = 2 * deg(128f / aspect)

    fun see(shot: Double, cx: Float, cy: Float) {
        val dx = deg((cx - 0.5f) * 256) - deg((ax - 0.5f) * 256); val dy = deg((0.5f - cy) * 256 / aspect) - deg((0.5f - ay) * 256 / aspect)
        pan.see(shot, dx); tilt.see(shot, dy); seen = true
        edge = cx < 0.2f && dx < 0 || cx > 0.8f && dx > 0
        // Крайній запобіжник (точніше це бачить «зір» голови — за тлом): довго їдемо, а рамка не наблизилася
        if (!watch || !pan.moving || abs(dx) < abs(gap) * 0.6f || dx * gap <= 0f) { watch = pan.moving; from = pan.way; gap = dx; since = shot }
        else {
            if (abs(dx) > abs(gap)) gap = dx
            if (shot - since > 4 && abs(pan.way - from) > 45f && abs(gap) > wide * ZONE[style] * 1.4f) stuck = "stuck"
        }
    }
    fun halt(now: Double, since: Double = now) { pan.halt(now, since); tilt.halt(now, since); seen = false; watch = false; edge = false; stuck = null }
    fun lost() { if (seen) { pan.forget(); tilt.forget() }; seen = false; watch = false; edge = false }
    /**
     * [now] — секунди; [delay] — скільки команда йде до голови; [ok] — можна вести (зв’язок є, ручку не чіпають); [dead] — скільки секунд голова ще
     * їхатиме, якщо команди раптом перестануть доходити.
     */
    fun tick(now: Double, delay: Double, ok: Boolean, dead: Float = 0.25f) {
        val go = ok && seen && stuck == null; val w = wide; val h = high
        val z = ZONE[style]; val t = TAU[style]; val a = ACC[style]; val far = 0.3f / (delay.toFloat() + dead)      // поганий зв’язок: до «стоп» — не далі третини кадру
        pan.tick(now, delay, Pace(max(0.3f, z * w), t, a, max(4f, w * CATCH[style]), w * BACK, max(3f, w * far), max(1f, w * BRING[style]), max(max(0.3f, z * w), FREE[free] * w)), go && across, edge)
        tilt.tick(now, delay, Pace(max(0.5f, z * 1.5f * h), t * 1.2f, a * 0.6f, max(2f, h * CATCH[style]), h * BACK, max(2f, h * far), max(1.5f, h * BRING[style]), max(max(0.5f, z * 1.5f * h), FREE[free] * 1.5f * h)), go && vertical)
    }
    val idle: Boolean get() = pan.step == 0 && tilt.step == 0

    companion object {
        /** Вільна зона навколо місця, де тримаємо: пів ширини й пів висоти, частки кадру (0 — мала, своя для кожного характеру). */
        fun room(free: Int): Pair<Float, Float> = FREE[free] to FREE[free] * 1.5f
        private const val LONG = 256f * 60 / 18.96f
        private val ZONE = floatArrayOf(0.09f, 0.06f, 0.035f)
        private val TAU = floatArrayOf(1.2f, 0.8f, 0.5f)
        private val ACC = floatArrayOf(7f, 15f, 30f)
        private val CATCH = floatArrayOf(0.2f, 0.35f, 0.6f)
        private val BRING = floatArrayOf(0.08f, 0.15f, 0.28f)            // ширин кадру за секунду
        private const val BACK = 0.07f
        private val FREE = floatArrayOf(0f, 0.12f, 0.2f)                 // вільна зона, частка ширини кадру
    }
}
