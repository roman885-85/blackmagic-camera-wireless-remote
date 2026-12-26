package ua.bmpcc.control.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Фокус на тому, кого веде голова (25.12.2026, побажання: «При слежении за объектом или человечком, фокус не должен теряться»).
 *
 * Звичайне утримання ([FocusKeeper]) чекає на доказ, що фокус справді втрачено: людина здебільшого стоїть, і зайвий рух кільця
 * гірший за секунду м’якості. За тим, хто ходить, воно не встигає (стенд LeadSim, записи живих облич: 100 мм, людина ходить між 4
 * і 8 м — розмита 88 % часу). Тут інакше: програма весь час тримає в умі [N] припущень — на скільки він підійшов чи відійшов, чи йде
 * зараз, чи не збите кільце, яким він сьогодні буває у фокусі, — і кожен вимір відсіває ті, що з ним не сходяться. Що видно:
 *  • розмір: на скільки ближче чи далі. Та рамка обличчя гуляє й від пози (±8 %), тож одному виміру віримо в міру;
 *  • дрібні деталі та їх частка проти середніх: наскільки розмито. Вони гуляють і самі (повернув голову, затулився рукою), і то
 *    надовго — тому кожне припущення має свою думку, наскільки він тепер «не такий»;
 *  • чи йде він (з того, як швидко за ним повертається голова): до того, хто стоїть, фокус без потреби не чіпаємо.
 * Кільце рушає, коли шкода від «лишити як є» (очікувана розмитість за всіма припущеннями) більша за ціну руху. Хто йде — за тим часто
 * й потроху, хто стоїть — рідко. Незрозуміло, у який бік розмито, — коротка проба туди, де ймовірніше: вона сама це й показує.
 *
 * Запобіжники: сильно розмито три секунди — повний пошук, але знайдене має бути схоже на нього (інакше це тло, і кільце вертається);
 * розмитого обличчя пошук облич не бачить, тож само воно не повернеться, — наводимо там, де він був ([unseen]); зум змінили — розмір
 * на картинці стрибнув, а людина стоїть ([lens]).
 *
 * [gain] — на скільки їде кільце, коли предмет стає в e разів більшим (від’ємне: ближче); [sure] — розмір справді говорить про
 * відстань (обличчя); [meters] — до нього зараз (приблизно); [check] — на початку перевірити, чи він узагалі у фокусі (false — так
 * навела людина чи щойно знайшов пошук); [like] — частка дрібних деталей, з якою такі бувають різкими: набагато менша — розмито,
 * хоч би що казали проби довкола; [seen] — чи видно його напевно просто зараз; [tune] — півширина піка після пошуку: свою думку про об’єктив має й програма (Af.kt); [onFix] —
 * 0: кільце стоїть, 1: підправляю, 2: наводжу (перевірка чи пошук).
 */
class FocusPilot(private val port: AfPort, private val af: AutoFocus, private var gain: Double, private val sure: Boolean, meters: Double = 6.0,
                 check: Boolean = false, like: Double = LIKE, private val log: (String) -> Unit = {}, private val seen: () -> Boolean = { true },
                 private val tune: (Double) -> Double = { it }, seed: Long = 7, private val onFix: (Int) -> Unit = {}) {
    private val rnd = java.util.Random(seed)
    // Припущення: вага; збите кільце (півширин); похибка [gain]; на скільки підійшов (логарифм розміру) і як швидко йде; чи йде; чи
    // затулений; його розмір без пози; поза; наскільки він «не такий» — деталей і частки, надовго й на мить
    private var w = DoubleArray(N) { 1.0 / N }
    private var c = DoubleArray(N); private var g = DoubleArray(N); private var d = DoubleArray(N); private var v = DoubleArray(N); private var walk = BooleanArray(N); private var hid = BooleanArray(N)
    private var base = DoubleArray(N); private var pose = DoubleArray(N); private var es = DoubleArray(N); private var em = DoubleArray(N); private var rs1 = DoubleArray(N); private var rm = DoubleArray(N)

    /** Як ознака гуляє сама: поволі, за частки секунди й від виміру до виміру. Дисперсії оцінок спільні для всіх припущень. */
    private class Drift(val slow: Double, val mid: Double, val fast: Double) {
        var ss = 0.0; var sm = 0.0; var mm = 0.0; var ks = 0.0; var km = 0.0; var v = 0.0
        fun reset() { ss = slow * slow; mm = mid * mid; sm = 0.0 }
        fun step(dt: Double) {
            val a = exp(-dt / TS); val b = exp(-dt / TM); ss = ss * a * a + slow * slow * (1 - a * a); mm = mm * b * b + mid * mid * (1 - b * b); sm *= a * b
            v = ss + 2 * sm + mm + fast * fast; ks = (ss + sm) / v; km = (sm + mm) / v
        }
        fun saw() { val a = ss + sm; val b = sm + mm; ss -= ks * a; sm -= ks * b; mm -= km * b }
    }
    private val de = Drift(0.28, 0.22, 0.17); private val dr = Drift(0.11, 0.11, 0.08)
    private var x = 0.0; private val hist = ArrayDeque<Pair<Long, Double>>()      // де кільце відносно миті, коли взяли еталон, і де було останнім часом
    private var refE = 0.0; private var refR = 0.0; private var known = false      // яким він є у фокусі (логарифми)
    private var proven = !check && af.seenE > 0                                   // еталон — із пошуку чи перевірки, а не «як є»
    private var kept: Pair<Double, Double>? = null                                // яким він був до повторного пошуку
    private var m0 = meters; private var near = 0.0; private var far = 0.0        // відстань, від якої рахуємо, і найбільше, на скільки він може підійти й відійти
    private var szWas = 0.0; private val bins = DoubleArray(BINS)
    private var last = 0L; private var gone = false; private var hold = 0L; private var moving = 0.0; private var shaky = false; private var unsteady = 0
    private var dim = 0.0; private var pauseFor = 20_000L; private var next = 0L   // скільки секунд уже сильно розмито; коли можна шукати знову
    private var owed = if (check) TRIES else 0; private var aimAt = 0L; private var calm = 0.0; private val low = LOW * like; private var poor = 0.0
    private var away = 0L; private var saved = false; private var murk = 0.0; private var unseenAt = 0L; private var soft = false
    private var mm = 0.0; private var wide = 0.0; private val zooms = ArrayDeque<Pair<Long, Double>>()
    private val sizes = ArrayDeque<Pair<Long, Double>>(); private var leapt = -10_000L

    var searches = 0; private set
    var corrections = 0; private set
    var checks = 0; private set
    /** Останнє рішення словами (журнал, стенд). */
    var note = ""; private set
    /** Деталей на ньому не видно (темно, гладко): тримаємо лише за розміром. */
    var dark = false; private set
    /** Чому не вдалося навести (AfResult.reason); порожньо — усе гаразд. */
    var fail = ""; private set

    private val sb = if (sure) 0.08 else 0.05                                     // на скільки розмір гуляє від пози
    private val rs = if (sure) 0.012 * 0.012 else 0.02 * 0.02                     // і від самого виміру

    init { limits() }
    private fun limits() { near = ln(max(m0, 2.0) / 1.0); far = ln(min(m0, 20.0) / 40.0) }       // ближче метра й далі сорока не буває

    private fun need(i: Int, dd: Double) = c[i] * af.width + gain * exp(g[i]) * (exp(dd) - 1)

    private fun begin(s: Sharp, sz: Double) {
        var a = 0.0; for (i in 0 until N) a += w[i] * d[i]; if (a.isFinite()) { gain *= exp(a); m0 *= exp(-a); limits() }      // рахуємо від того, де він тепер
        val own = proven && af.seenE > 0 && af.seenR > 0
        known = true; unsteady = 0; refR = ln(max(if (own) af.seenR else s.r, 1e-4)); refE = ln(max(if (own) af.seenE else s.e, 1e-9)) - refR
        kept?.let { (e, r) -> refE = max(refE, 0.5 * (refE + e)); refR = max(refR, 0.5 * (refR + r)) }; kept = null
        de.reset(); dr.reset(); szWas = sz
        for (i in 0 until N) { w[i] = 1.0 / N; c[i] = 0.25 * rnd.nextGaussian(); g[i] = (if (sure) 0.12 else 0.45) * rnd.nextGaussian(); d[i] = 0.0; v[i] = 0.0; walk[i] = false; hid[i] = false; pose[i] = sb * rnd.nextGaussian(); base[i] = sz - pose[i]; es[i] = 0.0; em[i] = 0.0; rs1[i] = 0.0; rm[i] = 0.0 }
    }

    /** Один крок часу; [sz] — новий розмір (логарифм) або null: предмета не видно. */
    private fun step(dt: Double, sz: Double?) {
        val rho = exp(-dt / 3.0); val qb = sb * sb * (1 - rho * rho); val a = exp(-dt / 1.2); val sa = sqrt(1 - a * a)
        val on = 1 - exp(-dt * (0.03 + (1.5 - 0.03) * moving)); val stop = 1 - exp(-dt * (0.4 - 0.3 * moving)); val jump = 0.002 * dt; val more = (jump * 40).coerceAtMost(0.05)
        val step = if (sz == null) 1.0 else if (shaky) 2.0 else 0.85              // хто йде, того кроки змазують на кадрі
        val hide = 1 - exp(-dt * 0.01); val show = 1 - exp(-dt * 0.33)
        for (i in 0 until N) {
            if (hid[i]) { if (rnd.nextDouble() < show) hid[i] = false } else if (rnd.nextDouble() < hide) hid[i] = true       // відвернулась, затулилась рукою: різкість ні про що не каже
            val sp = 0.6 / m0 * exp(d[i])
            if (walk[i]) { if (rnd.nextDouble() < stop) { walk[i] = false; v[i] = 0.0 } else v[i] = v[i] * a + sp * sa * rnd.nextGaussian() }
            else if (rnd.nextDouble() < on) { walk[i] = true; v[i] = sp * rnd.nextGaussian() }
            if (walk[i]) w[i] *= step
            if (rnd.nextDouble() < more) { c[i] = REACH * (2 * rnd.nextDouble() - 1); w[i] *= jump / more }                   // кільце зачепили, предмет підмінили: рідко, та буває
            else c[i] += 0.03 * sqrt(dt) * rnd.nextGaussian()
            val qd = dt * (if (walk[i]) 0.03 * 0.03 else 0.004 * 0.004); val dp = d[i] + v[i] * dt; val bp = pose[i] * rho
            if (sz == null) { d[i] = dp + sqrt(qd) * rnd.nextGaussian(); if (d[i] > near) { d[i] = near; v[i] = 0.0 } else if (d[i] < far) { d[i] = far; v[i] = 0.0 }; pose[i] = bp + sqrt(qb) * rnd.nextGaussian(); continue }
            val s = qd + qb + rs; val nu = sz - base[i] - dp - bp
            w[i] *= 0.98 * exp(-nu * nu / (2 * s)) / sqrt(s) + 0.02 * exp(-nu * nu / (2 * (s + 0.06))) / sqrt(s + 0.06)
            d[i] = dp + qd / s * nu + sqrt(qd * (qb + rs) / s) * rnd.nextGaussian()
            val rest = sz - base[i] - d[i] - bp; pose[i] = bp + qb / (qb + rs) * rest + sqrt(qb * rs / (qb + rs)) * rnd.nextGaussian()
        }
    }

    private fun at(t: Long) = hist.lastOrNull { it.first <= t }?.second ?: hist.firstOrNull()?.second ?: x

    /** Наскільки різкість сходиться з кожним припущенням. */
    private fun look(s: Sharp, now: Long, dt: Double, sz: Double) {
        de.step(dt); dr.step(dt); val a1 = exp(-dt / TS); val a2 = exp(-dt / TM)
        // більший у кадрі — інші й деталі: наскільки, наперед невідомо
        val ds = sz - szWas; szWas = sz; de.ss += 0.5 * 0.5 * ds * ds; dr.ss += 0.4 * 0.4 * ds * ds
        for (i in 0 until N) { es[i] *= a1; em[i] *= a2; rs1[i] = rs1[i] * a1 - 0.4 * ds; rm[i] *= a2 }
        if (s.e <= AutoFocus.FLOOR && exp(refE + refR) < AutoFocus.MIN_DETAIL || s.e <= 0 || s.r <= 0) return
        val xa = at((if (s.from > 0) s.from else now - 130) - LAG); val xb = at((if (s.to > 0) s.to else now) - LAG + 40); if (abs(xa - xb) > 0.6 * af.width) return       // кільце на цих кадрах їхало
        val xs = (xa + xb) / 2
        val ye = ln(s.e / s.r) - refE; val yr = ln(s.r) - refR; val ve = de.v; val vr = dr.v; val oe = 0.9 * 0.9; val or = 0.4 * 0.4
        for (i in 0 until N) {
            if (hid[i]) { val a = ye + 0.6; val b = yr + 0.25; if (s.still) w[i] *= exp(-a * a / (2 * HE * HE) - b * b / (2 * HR * HR)) / (HE * HR) else w[i] /= HE * HR; continue }
            val z = (xs - need(i, d[i] + v[i] * 0.1)) / af.width; val q = z * z
            var a = ye + ln(1 + q / Q4) - es[i] - em[i]; var b = yr - ln((1 + q / Q4) / (1 + q)) - rs1[i] - rm[i]
            if (!s.still) { if (a < 0) a = 0.0; if (b < 0) b = 0.0 }               // змазане рухом: «менше деталей» ні про що не каже
            val e1 = (1 - ODD) * exp(-a * a / (2 * ve)) / sqrt(ve); val e2 = ODD * exp(-a * a / (2 * (ve + oe))) / sqrt(ve + oe); val r1 = (1 - ODD) * exp(-b * b / (2 * vr)) / sqrt(vr); val r2 = ODD * exp(-b * b / (2 * (vr + or))) / sqrt(vr + or)
            w[i] *= (e1 + e2) * (r1 + r2)
            if (s.still) { val h = e2 / (e1 + e2 + 1e-300); val g = r2 / (r1 + r2 + 1e-300)
                es[i] += (de.ks * (1 - h) + h * (de.ss + de.sm) / (ve + oe)) * a; em[i] += (de.km * (1 - h) + h * (de.sm + de.mm + oe) / (ve + oe)) * a
                rs1[i] += (dr.ks * (1 - g) + g * (dr.ss + dr.sm) / (vr + or)) * b; rm[i] += (dr.km * (1 - g) + g * (dr.sm + dr.mm + or) / (vr + or)) * b }
        }
        if (s.still) { de.saw(); dr.saw() }
    }

    /** Ваги — до суми 1; неймовірні припущення поступаються місцем копіям імовірних. */
    private fun tidy() {
        var sum = 0.0; for (i in 0 until N) sum += w[i]
        if (sum.isNaN()) { known = false; return }                                // такого не має бути; краще почати заново, ніж вести навмання
        if (!(sum > 1e-280)) { for (i in 0 until N) w[i] = 1.0 / N; return }
        var q = 0.0; for (i in 0 until N) { w[i] /= sum; q += w[i] * w[i] }
        if (1 / q > N * 0.5) return
        val pick = IntArray(N); var u = rnd.nextDouble() / N; var acc = w[0]; var j = 0
        for (i in 0 until N) { while (acc < u && j < N - 1) { j++; acc += w[j] }; pick[i] = j; u += 1.0 / N }
        fun re(a: DoubleArray) = DoubleArray(N) { a[pick[it]] }
        c = re(c); g = re(g); d = re(d); v = re(v); base = re(base); pose = re(pose); es = re(es); em = re(em); rs1 = re(rs1); rm = re(rm); val k = walk; walk = BooleanArray(N) { k[pick[it]] }; val o = hid; hid = BooleanArray(N) { o[pick[it]] }; w.fill(1.0 / N)
        for (i in 0 until N) c[i] += 0.04 * rnd.nextGaussian()
    }

    /** Чи рушити кільце й куди: ціна «лишити», «стати в найкраще місце», «спробувати цей бік». */
    private suspend fun decide(now: Long) {
        if (now < hold) return
        val ahead = (LAG + 120) / 1000.0 + 0.1; val wd = af.width
        val p = DoubleArray(N) { need(it, d[it] + v[it] * ahead) / wd }; val x0 = x / wd
        var go = 0.0; for (i in 0 until N) if (walk[i]) go += w[i]
        // припущення — у стовпчики по 0,1 півширини: ціну кожного місця рахуємо за ними, а не за кожним припущенням окремо
        bins.fill(0.0); for (i in 0 until N) bins[((p[i] - x0) * 10 + BINS / 2 + 0.5).toInt().coerceIn(0, BINS - 1)] += w[i]
        fun cost(at: Double): Double { val o = ((at - x0) * 10).roundToInt(); var s = 0.0; for (b in 0 until BINS) if (bins[b] > 0) s += bins[b] * LOSS[abs(b - BINS / 2 - o).coerceAtMost(LOSS.size - 1)]; return s }
        val stay = cost(x0); if (stay < 0.03) return
        // найкраще місце для всіх припущень разом
        var best = stay; var to = x0; var k = -28; while (k <= 28) { val q = x0 + k * 0.25; if (k != 0) { val s = cost(q); if (s < best) { best = s; to = q } }; k++ }
        // по боках: де був би фокус, якби він справді був з цього боку
        val m = DoubleArray(3); val mean = DoubleArray(3); val rest = DoubleArray(3)
        for (i in 0 until N) { val o = p[i] - x0; val h = if (o > 0.35) 2 else if (o < -0.35) 0 else 1; m[h] += w[i]; mean[h] += w[i] * o.coerceIn(-9.0, 9.0) }
        for (h in 0..2) if (m[h] > 1e-9) mean[h] = x0 + mean[h] / m[h]
        for (i in 0 until N) { val o = p[i] - x0; val h = if (o > 0.35) 2 else if (o < -0.35) 0 else 1; rest[h] += w[i] * loss(p[i] - (if (h == 1) x0 else mean[h])) }
        val t = 4.0 * (1 - go) + 1.5 * go; val pay = 0.5 * (1 - go) + 0.12 * go     // на скільки секунд наперед рахуємо й скільки коштує рух
        val left = rest[0] + rest[1] + rest[2]
        var j = stay * t; var what = 0; val easy = best * t + pay; if (easy < j) { j = easy; what = 1 }
        for (h in intArrayOf(0, 2)) if (m[h] > 0.12) { val q = PROBE * cost(x0 + (mean[h] - x0).coerceIn(-3.0, 3.0)) + (t - PROBE) * left + pay; if (q < j) { j = q; what = 2; to = x0 + (mean[h] - x0).coerceIn(-3.0, 3.0) } }
        if (what == 0) return
        val by = (to - x0).coerceIn(-4.0, 4.0) * wd
        note = "%s %+.4f (розмито %.2f, іде %.2f; ближче %.2f, тут %.2f, далі %.2f)".format(if (what == 1) "веду" else "проба", by, sqrt(stay), go, m[0], m[1], m[2])
        log(note); onFix(1); port.move(by); x += by; hist.addLast(now to x); while (hist.size > 40) hist.removeFirst(); corrections++; if (what == 2) checks++
        hold = now + if (what == 2) 550 else 140; onFix(0)
    }

    /**
     * Об’єктив зараз: півширина піка [w1] і фокусна [mm1] (мм; 0 — камера не каже). Зум: у кадрі він став більшим, а сам стоїть; і не
     * кожен об’єктив при цьому тримає фокус. Поки картинка (вона запізнюється) й рамка наздоженуть новий розмір — не судимо.
     */
    fun lens(w1: Double, mm1: Double) {
        if (wide > 0 && abs(w1 / wide - 1) > 0.02) { val k = w1 / wide; af.width *= k; for (i in 0 until N) c[i] /= k; wide = w1 } else if (wide <= 0) wide = w1
        if (mm > 0 && mm1 > 0 && abs(mm1 / mm - 1) > 0.012) {
            val dl = ln(mm1 / mm); mm = mm1; zooms.addLast(port.now() to abs(dl)); leapt = -10_000L
            val q = 1.5 * sqrt(abs(dl)); for (i in 0 until N) { base[i] += dl; c[i] += q * rnd.nextGaussian() }
        } else if (mm <= 0) mm = mm1
    }

    /**
     * Новий вимір: різкість [s], розмір [size] (будь-яка міра, аби росла з наближенням) і чи йде він ([stir], 0…1).
     */
    suspend fun tick(s: Sharp, size: Double, stir: Double = 0.0) {
        if (!(size > 0 && size < 1e6) || !(s.e >= 0 && s.e < 1e6) || !(s.r >= 0 && s.r < 1e6)) return
        val now = port.now(); val sz = ln(max(size, 1e-6)); moving = stir; away = 0L; saved = false; murk = 0.0
        while (zooms.isNotEmpty() && now - zooms.first().first > ZOOM) zooms.removeFirst()
        if (zooms.sumOf { it.second } > 0.08 || rush(now, sz)) return
        // Початок: чи він узагалі у фокусі. Іде — тримаємо поки що «як є», а перевіримо, щойно стане
        val lap = min(0.5, (now - last) / 1000.0); calm = if (s.still && stir < 0.6) calm + lap else 0.0
        poor = if (owed > 0 && s.r < low) poor + lap else max(0.0, poor - lap)
        if (dark) { if (s.e > 2 * AutoFocus.MIN_DETAIL) { if (++unsteady > 6) { dark = false; owed = TRIES; aimAt = 0 } } else unsteady = 0 }
        else if (owed > 0 && now >= aimAt && (s.still && (!known && stir < 0.6 || calm > 0.5) || poor > 2.0)) { aim(); last = port.now(); return }
        if (!known) { if (!s.still && ++unsteady < 20) return; begin(s, sz); last = now; if (hist.isEmpty()) hist.addLast(now - 5000 to x); return }
        var dt = ((now - last) / 1000.0).coerceIn(0.0, 20.0); last = now; val all = min(dt, 1.0)
        if (gone) moving = max(moving, 0.5)
        while (dt > 0.3) { step(0.25, null); dt -= 0.25 }
        gone = false; shaky = !s.still; step(dt, sz); look(s, now, all, sz); tidy(); if (!known) return
        val de = ln(max(s.e, 1e-9)) - refE - refR; val dr = ln(max(s.r, 1e-4)) - refR
        if (blurred(de, dr)) dim += all else dim = max(0.0, dim - 2 * all)
        if (dim > 3.0 && now >= next) { seek("сильно розмито вже %.1f с — шукаю заново".format(dim), sz); return }
        decide(now)
        // еталон звикає поволі
        if (s.still) { var a = 0.0; var b = 0.0; for (i in 0 until N) { a += w[i] * es[i]; b += w[i] * rs1[i] }; val k = all / 40.0; refE += a * k; refR += b * k; for (i in 0 until N) { es[i] -= a * k; rs1[i] -= b * k } }
    }

    private fun blurred(de: Double, dr: Double) = de < -1.9 && dr < -0.45 || de < -2.6
    /** Наскільки ймовірно, що фокус зараз помітно не на ньому. */
    private fun astray(): Double { var a = 0.0; for (i in 0 until N) if (abs(need(i, d[i]) - x) > 1.3 * af.width) a += w[i]; return a }

    /** Так швидко не ходять: крутять зум, а камера про це ще не сказала. Чекаємо на неї не довше півтори секунди. */
    private fun rush(now: Long, sz: Double): Boolean {
        if (now - leapt < 1500) return true
        if (gone || sizes.isNotEmpty() && now - sizes.last().first > 500) sizes.clear()
        sizes.addLast(now to sz); while (now - sizes.first().first > 700) sizes.removeFirst()
        val (t, was) = sizes.first(); if (mm <= 0 || !known || now - t < 300 || now - leapt < 6000) return false
        var a = 0.0; for (i in 0 until N) a += w[i] * d[i]
        if (abs(sz - was) / ((now - t) / 1000.0) * m0 * exp(-a) < RUSH) return false
        leapt = now; sizes.clear(); return true
    }

    /**
     * Чи він у фокусі просто зараз — кількома дрібними пробами; не ясно — повним пошуком. [full] — одразу пошук (так просить людина).
     * Іде — перевіримо згодом.
     */
    suspend fun aim(full: Boolean = false): Boolean {
        onFix(2); checks++; val sz = szWas; val was = known; var by = 0.0; poor = 0.0
        try {
            if (!full) {
                val s = port.sharpness(5) ?: return false
                if (s.r >= low) {
                    if (s.still) by = af.verify(s.e, s.r, null, 0.5, free = true) ?: return false
                    if (!s.still || af.shaky) { aimAt = port.now() + 1500; return false }
                    // проби бачать лише на кілька півширин довкола: найкраще з них — ще не фокус
                    if (af.sure && abs(by) < (AutoFocus.REACH - 1) * af.width && (af.best?.r ?: 0.0) >= low) { log("у фокусі: перевірено"); fail = ""; taken(); return true }
                }
            }
            searches++; log(if (full) "наводжу заново" else "схоже, він не у фокусі: шукаю")
            val res = af.search(); log("  $res")
            if (res.ok) { fail = ""; af.width = tune(af.width); taken(); return true }
            back(res, by); if (res.reason != "nosignal") fail = res.reason; dark = res.reason == "nodetail"; unsteady = 0
            if (!full) { owed--; aimAt = port.now() + 20_000 }
            if (!was || full) { known = false; proven = false } else szWas = sz
            return false
        } finally { hold = port.now() + port.settleMs; gone = true; onFix(0) }
    }
    private fun taken() { owed = 0; dark = false; known = false; proven = true; dim = 0.0; x = 0.0; hist.clear(); if (wide > 0) wide = af.width }
    private suspend fun back(res: AfResult, by: Double = 0.0) { if (abs(res.moved + by) > 1e-6) { port.move(-res.moved - by); port.wait(port.settleMs) } }

    /** Повний пошук посеред стеження. [sz] — його розмір; null — його не видно, шукаємо там, де він був: тоді [here] — рамка таки йде за ним. */
    private suspend fun seek(why: String, sz: Double?, here: Boolean = false) {
        log(why); onFix(2); searches++; dim = 0.0; murk = 0.0
        val blind = sz == null && !here; if (blind) af.stop = seen                // з’явився — шукати наосліп уже нема чого
        val res = try { af.search() } finally { af.stop = null }
        // Знайдене має бути схожим на того, кого тримаємо: інакше це тло, а не він. Його не було видно — має ще й показатись
        val dE = ln(max(af.seenE, 1e-9)) - refE - refR; val like = dE > -1.6 || ln(max(af.seenR, 1e-4)) - refR > -0.35
        val ok = res.ok && (here || like && (dE > -0.8 || shown())) && (sz != null || here || shown())
        if (!ok) back(res)
        val now = port.now(); if (ok || !blind) { pauseFor = if (ok) 20_000L else min(pauseFor * 2, 120_000L); next = now + pauseFor }      // невдача наосліп не заважає шукати, коли його видно
        log("  " + res + (if (res.ok && !ok) " — не схоже на нього: вертаюсь" else ""))
        if (ok) { fail = ""; af.width = tune(af.width); if (wide > 0) wide = af.width; corrections++; kept = refE to refR; proven = true; x = 0.0; if (sz != null) begin(Sharp(0.0, af.seenE, af.seenR), sz) else known = false; hist.clear(); hist.addLast(now - 5000 to 0.0) }
        last = now; hold = now + port.settleMs; onFix(0)
    }
    private suspend fun shown(): Boolean { for (k in 0 until 15) { if (seen()) return true; port.wait(100) }; return false }

    /**
     * Напевно його зараз не видно: відвернувся, вийшов, затулили — або картинка така розмита, що його не впізнати. Кільце стоїть. Та
     * якщо фокус, на думку припущень, був не на ньому вже тоді, коли він зник, чи [tracked] (рамка ще йде за ним, у ній — [s]) розмите
     * довго, — саме воно не минеться: наводимо там, де він є чи був.
     */
    suspend fun unseen(s: Sharp?, tracked: Boolean) {
        val now = port.now(); gone = true
        if (away == 0L) { away = now; unseenAt = now; soft = known && astray() > 0.6 }
        val dt = ((now - unseenAt) / 1000.0).coerceIn(0.0, 0.5); unseenAt = now
        if (!known || dark) return
        val mist = tracked && s != null && s.e > 0 && s.r > 0 && blurred(ln(s.e) - refE - refR, ln(max(s.r, 1e-4)) - refR)
        murk = if (mist) murk + dt else max(0.0, murk - 2 * dt)
        if (now < next || saved) return
        if (murk > 4.0) { saved = !tracked; seek("його не впізнати, і розмито вже %.1f с — наводжу на нього".format(murk), null, here = true) }
        else if (soft && now - away > 2500) { saved = true; seek("зник розмитим — наводжу там, де він був", null, here = false) }
    }

    /** Кадрів чи камери поки немає: нічого не судимо, а згодом зважимо, що за цей час він міг і відійти. */
    fun pause() { gone = true; away = 0L; dim = 0.0; murk = 0.0 }

    /** Де, на думку програми, фокус: середнє й розкид (півширин від кільця). */
    fun guess(): Pair<Double, Double> { var a = 0.0; var b = 0.0; for (i in 0 until N) { val q = need(i, d[i]) / af.width - x / af.width; a += w[i] * q; b += w[i] * q * q }; return a to sqrt(max(0.0, b - a * a)) }

    companion object {
        const val N = 800                                    // припущень
        private const val TS = 8.0; private const val TM = 0.6         // с: як довго він лишається «не таким»
        private const val HE = 1.3; private const val HR = 0.5         // затулений чи відвернувся: деталей буває скільки завгодно
        private const val ODD = 0.04                         // частка вимірів, що ні на що не схожі
        private const val Q4 = 2.7225                        // середні деталі: пік у 1,65 раза ширший за дрібні
        private const val REACH = 7.0                        // збити кільце можна не далі, ніж на стільки півширин
        private const val PROBE = 0.55                       // с: скільки триває проба
        private const val LAG = 300L                         // мс: від команди до картинки
        private const val TRIES = 2                          // повних пошуків на початку, якщо фокуса не доведено
        const val LIKE = 0.2                                 // частка дрібних деталей на різких обличчях (жива камера, 24–25.12.2026: 0,18…0,26)
        private const val LOW = 0.55                         // а на півтори півширини збоку її лишається стільки
        const val SOFT = LIKE * LOW                          // менше — обличчя точно розмите
        private const val ZOOM = 900L                        // мс: картинка й рамка наздоганяють новий зум
        private const val RUSH = 2.5                         // м/с: до камери так не йдуть
        private const val BINS = 401
        private fun loss(z: Double): Double { val u = max(0.0, abs(z) - 0.2); return u * u / (1 + u * u / 6) }      // менше п’ятої півширини не видно зовсім, а далеко однаково погано
        private val LOSS = DoubleArray(500) { loss(it * 0.1) }
    }
}
