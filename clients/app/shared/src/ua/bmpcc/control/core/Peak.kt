package ua.bmpcc.control.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Де вершина різкості — за всіма вимірами разом (23.12.2026).
 *
 * Перший пошук ішов «угору»: порівнював сусідні виміри й вірив кожному. Та живий предмет міняється сам: людина повернула голову,
 * піднесла руку — деталей на 15–20 % більше чи менше без жодного руху кільця, і один такий вимір вів пошук не туди (жива камера:
 * з восьми пошуків обличчя два стали на півдорозі). Тут кожне можливе місце вершини й кожна її півширина — гіпотеза. Усі виміри
 * разом кажуть, наскільки вона ймовірна; наступний вимір робимо там, де гіпотези розходяться найдужче ([ask]), і спиняємось, коли
 * майже вся вага — в одному місці ([best]). Наскільки «живий» предмет, видно з самих вимірів: нерухомому досить п’яти-шести.
 *
 * Крива — з живих вимірів на LUMIX 35-100: дрібні деталі 1/(1+z²), середні — так само, але в 1,65 раза ширше (z — відстань до
 * вершини в півширинах); звідси частка дрібних — від 1 у фокусі до 0,37 далеко від нього. Як гуляють самі деталі — з шести живих
 * пошуків обличчя: середні — на 16 %, здебільшого від виміру до виміру; частка дрібних — на 6 % за секунду й до 12 % за п’ять.
 *
 * «Стале» (24.12.2026). У зоні буває те, що від кільця не залежить: край предмета чи сітка перед ним, тло на іншій відстані,
 * гарячі пікселі. Тоді далеко від фокуса деталі не зникають, а частка дрібних там буває навіть більша, ніж у фокусі, — крива
 * вище такого не знає, і пошук вірив у дуже широкий пік: мацав далекі краї, вичерпував усі виміри й ставав не там (стенд:
 * 13 % сталих деталей — кожен восьмий пошук мимо, і казав «сфокусовано»). Тому пошук, коли просять ([weigh] з `deep`), рахує
 * ще й припущення «найменше з побаченого — здебільшого стале» ([RHO]): сталу частину віднімає від вимірів, а те, що лишилось
 * від вимірів біля самого дна, майже нічого не важить. Кожне припущення зважується окремо, [stay] — наскільки ймовірно, що
 * стале є. Доки воно малоймовірне, пошук питає лише перше припущення («сталого немає») — і тоді все рахується достоту як
 * раніше. Під час перевірки (стеження) предмет уже знайомий, проби короткі — там припущення одне.
 */
internal class Peak(private val w0: Double, private val lo: Double, private val hi: Double, private val known: Known? = null) {
    /** Вершина в [p], півширина [w]; [sure] — яка частка ваги ближче за третину півширини. [e], [r] — яким предмет є у фокусі. */
    class Guess(val p: Double, val w: Double, val sure: Double, val e: Double, val r: Double)

    /**
     * Що вже відомо, коли предмет не шукаємо, а перевіряємо (стеження): яким він буває у фокусі ([e], [r]), наскільки гуляє сам
     * ([live]: 1 — як людина, що говорить), як імовірно, що кільце справді не на місці ([doubt]), і куди його кличе зміна розміру ([hint]).
     * [lean] — у який бік він відходив минулого разу (−1, +1): найчастіше йде туди ж.
     * [free] — яким він є у фокусі, невідомо (щойно змінили зум): судимо лише з порівняння сусідніх положень.
     */
    class Known(e: Double, r: Double, val live: Double, val doubt: Double, val hint: Double?, val free: Boolean = false, val lean: Int = 0) {
        val y4 = ln(max(e, 1e-9) / max(r, 1e-4)); val yr = ln(max(r, 1e-4))
    }

    private class Obs(val x: Double, val t: Double, val y4: Double, val yr: Double, val v4: Double, val vr: Double)
    private val obs = ArrayList<Obs>()
    private val h = w0 * 0.12
    private val np = ((hi - lo) / h).toInt() + 1
    private val ws = DoubleArray(WIDTHS.size) { w0 * WIDTHS[it] }
    private val lives = if (known == null) LIVE else doubleArrayOf(known.live)
    private val rhos = if (known == null) RHO else doubleArrayOf(0.0)        // яку частку найменшого з побаченого вважаємо сталою
    private val nw = ws.size; private val nf = rhos.size; private val per = np * nw
    private val mass = DoubleArray(per * nf)                 // вага гіпотези «вершина тут, півширина така» — окремо за кожного припущення про стале
    private val a4 = DoubleArray(per * nf); private val ar = DoubleArray(per * nf)              // скільки деталей САМОГО ПРЕДМЕТА у фокусі, якщо вона правильна
    private val still4 = DoubleArray(nf); private val still1 = DoubleArray(nf)                  // стала частина: середні й дрібні деталі
    private val part = DoubleArray(nf).also { it[0] = 1.0 }  // наскільки ймовірне кожне припущення
    private val liveOf = DoubleArray(nf) { 1.0 }             // наскільки гуляє сам предмет (квадрат частки від виміряного на людині)
    /** Наскільки ймовірно (0…1), що в зоні є різке за будь-якого положення кільця; рахує [weigh] з `deep`. */
    var stay = 0.0; private set

    /** Вимір [s] у положенні кільця [x] в мить [t] (секунди). */
    fun add(x: Double, t: Double, s: Sharp) {
        val e = max(s.e, 1e-9); val r = max(s.r, 1e-4); val e4 = e / r
        val go = if (s.still) 0.0 else 1.0                                             // змазане рухом — вірити мало
        obs += Obs(x, t, ln(e4), ln(r), sq(NOISE / e4) + go * 0.09, sq(NOISE / e) + go * 0.03)
    }

    /**
     * Зважити гіпотези за всіма вимірами; [now] — мить (секунди): давні виміри важать менше — і предмет, і кільце трохи зсунулися.
     * [deep] — зважити й припущення про стале (лише при пошуку).
     */
    fun weigh(now: Double, deep: Boolean = false) {
        val n = obs.size; val ns = lives.size; val mid = min(1, ns - 1)
        val k = if (known == null || known.free) n else n + 1              // «яким він буває у фокусі» — ще один вимір, просто в самій вершині
        val models = if (deep) nf else 1
        var low4 = 0.0; var low1 = 0.0                                     // найменше з побаченого: більше за нього сталого бути не може
        if (models > 1) { low4 = Double.MAX_VALUE; low1 = Double.MAX_VALUE; for (o in obs) { low4 = min(low4, exp(o.y4)); low1 = min(low1, exp(o.y4 + o.yr)) } }
        val lp = DoubleArray(per * ns); val proof = DoubleArray(nf)
        val u4 = DoubleArray(k); val ur = DoubleArray(k); if (k > n) { u4[n] = known!!.y4; ur[n] = known.yr }
        val y4 = DoubleArray(n); val yr = DoubleArray(n); val v4 = DoubleArray(n); val vr = DoubleArray(n)
        for (jf in 0 until models) {
            // виміри без сталої частини; що ближче вимір до дна, то менше в ньому самого предмета й то менше він важить
            val rho = rhos[jf]; val f4 = rho * low4; val f1 = rho * low1; var squeeze = 0.0
            still4[jf] = f4; still1[jf] = f1
            for (i in 0 until n) { val o = obs[i]
                if (rho == 0.0) { y4[i] = o.y4; yr[i] = o.yr; v4[i] = o.v4; vr[i] = o.vr; continue }
                val e4 = exp(o.y4); val e1 = e4 * exp(o.yr); val s4 = max(e4 - f4, 0.02 * e4); val s1 = max(e1 - f1, 0.02 * e1); val k4 = e4 / s4; val k1 = e1 / s1
                y4[i] = ln(s4); yr[i] = ln(s1 / s4)
                v4[i] = o.v4 * k4 * k4 + sq(STAY * (k4 - 1)); vr[i] = o.vr * k1 * k1 + sq(STAY * (k1 - 1)) + sq(STAY * (k4 - 1))
                squeeze += ln(k4) + ln(k1)                                 // ті самі виміри в іншій мірі (логарифм після віднімання)
            }
            val m4 = Array(ns) { s -> Cov(k) { i, j -> if (i < n && j < n) cov(i, j, lives[s], SLOW4, FAST4, now, v4) else if (i == j) sq(LONG4) else 0.0 } }
            val mr = Array(ns) { s -> Cov(k) { i, j -> if (i < n && j < n) cov(i, j, lives[s], SLOWR, FASTR, now, vr) else if (i == j) sq(LONGR) else 0.0 } }
            var top = Double.NEGATIVE_INFINITY
            for (iw in ws.indices) { val w = ws[iw]; val pw = -0.5 * sq(ln(WIDTHS[iw]) / (if (known == null) 0.5 else 0.25))
                for (ip in 0 until np) { val p = lo + ip * h; val at0 = iw * np + ip; val at = jf * per + at0
                    for (i in 0 until n) { val z = sq((obs[i].x - p) / w); u4[i] = y4[i] - wide(z); ur[i] = yr[i] - share(z) }
                    val prior = pw + place(p)
                    for (s in 0 until ns) { val v = prior + m4[s].fit(u4) + mr[s].fit(ur); lp[at0 * ns + s] = v; if (v > top) top = v }
                    a4[at] = m4[mid].mean(u4); ar[at] = mr[mid].mean(ur)
                } }
            var sum = 0.0; var l = 0.0
            for (at0 in 0 until per) { var m = 0.0; for (s in 0 until ns) { val v = exp(lp[at0 * ns + s] - top); m += v; l += v * sq(lives[s]) }; mass[jf * per + at0] = m; sum += m }
            for (at0 in 0 until per) mass[jf * per + at0] /= sum
            liveOf[jf] = l / sum
            proof[jf] = top + ln(sum) + if (models > 1) ln(if (jf == 0) 1 - (nf - 1) * RARE else RARE) + squeeze else 0.0
        }
        if (models == 1) { part[0] = 1.0; for (j in 1 until nf) part[j] = 0.0; stay = 0.0; return }
        var m = Double.NEGATIVE_INFINITY; for (j in 0 until nf) m = max(m, proof[j])
        var all = 0.0; for (j in 0 until nf) { part[j] = exp(proof[j] - m); all += part[j] }
        for (j in 0 until nf) part[j] /= all
        stay = 1 - part[0]
    }

    /** Де вершина ймовірніше ще до вимірів (логарифм): при пошуку — деінде, при перевірці — тут або там, куди кличе розмір. */
    private fun place(p: Double): Double {
        if (known == null) return -ln(1 + sq(p / (8 * w0)))
        val z = p / w0; val far = 0.21 / (1 + sq(z / 1.5))                                         // «десь збоку»: здебільшого за одну-дві півширини
        val side = if (known.hint == null) far * (1 + if (z * known.lean > 0) 0.6 else if (z * known.lean < 0) -0.6 else 0.0) else { val m = known.hint / w0; val s = 0.3 + 0.35 * abs(m); 0.5 * far + 0.5 * 0.4 / s * exp(-0.5 * sq((z - m) / s)) }
        return ln((1 - known.doubt) * 1.33 * exp(-0.5 * sq(z / 0.3)) + known.doubt * side)
    }

    private fun cov(i: Int, j: Int, s: Double, slow: Double, fast: Double, now: Double, own: DoubleArray): Double {
        val a = obs[i]; val c = sq(s * slow) * exp(-abs(a.t - obs[j].t) / TAU)
        return if (i != j) c else c + sq(s * fast) + own[i] + DRIFT * max(0.0, now - a.t) + MODEL
    }

    /** Найімовірніше місце вершини; [deep] — з усіма припущеннями про стале (після [weigh] з `deep`), інакше — «сталого немає». */
    fun best(deep: Boolean = false): Guess {
        val last = if (deep) nf else 1
        val row = DoubleArray(np); var lw = 0.0
        for (jf in 0 until last) { val pj = if (deep) part[jf] else 1.0
            for (iw in ws.indices) { var m = 0.0; for (ip in 0 until np) { val v = pj * mass[(jf * nw + iw) * np + ip]; row[ip] += v; m += v }; lw += m * ln(ws[iw]) } }
        val w = exp(lw); val half = max(1, (w * NEAR / h).toInt())
        var m = 0.0; for (i in 0 until min(half, np)) m += row[i]
        var bestM = -1.0; var c = 0
        for (i in 0 until np) { if (i + half < np) m += row[i + half]; if (i - half - 1 >= 0) m -= row[i - half - 1]; if (m > bestM) { bestM = m; c = i } }
        // яким предмет ВИДНО у фокусі — разом зі сталим: саме це потім бачить стеження
        var a = 0.0; var b = 0.0; var y4 = 0.0; var yr = 0.0; var lp = 0.0
        for (i in max(0, c - half)..min(np - 1, c + half)) for (jf in 0 until last) { val pj = if (deep) part[jf] else 1.0
            for (iw in ws.indices) { val at = (jf * nw + iw) * np + i; val v = pj * mass[at]; a += v; b += v * i; lp += v * ln(ws[iw])
                if (jf == 0) { y4 += v * a4[at]; yr += v * ar[at] }
                else { val e4 = exp(a4[at]); val all4 = e4 + still4[jf]; y4 += v * ln(all4); yr += v * ln((e4 * exp(ar[at]) + still1[jf]) / all4) } } }
        return Guess(lo + b / a * h, exp(lp / a), bestM, exp((y4 + yr) / a), exp(yr / a))
    }

    /**
     * Де міряти далі, коли кільце в [from]: там, де гіпотези передбачають найрізніше, — але далекий рух коштує часу й помітний на екрані. Положення,
     * в які кільце не піде, — поза [lo]…[hi].
     */
    fun ask(from: Double, deep: Boolean = false): Double {
        val g = best(deep); val last = if (deep) nf else 1
        var most = 0.0; for (jf in 0 until last) { val pj = if (deep) part[jf] else 1.0; for (at in jf * per until (jf + 1) * per) { val v = pj * mass[at]; if (v > most) most = v } }
        val pick = ArrayList<Int>(); for (jf in 0 until last) { val pj = if (deep) part[jf] else 1.0; for (at in jf * per until (jf + 1) * per) if (pj * mass[at] > most * 1e-3) pick += at }
        val every = pick.size / 1500 + 1
        var live = 0.0; for (jf in 0 until last) live += (if (deep) part[jf] else 1.0) * liveOf[jf]
        val n4 = live * (sq(FAST4) + sq(SLOW4) * 0.4) + MODEL; val nr = live * (sq(FASTR) + sq(SLOWR) * 0.4) + MODEL
        var bestX = from; var bestV = -1.0
        fun look(x0: Double) {
            val x = x0.coerceIn(lo, hi); val d = abs(x - from); if (d < 0.3 * w0) return
            var s = 0.0; var m4 = 0.0; var q4 = 0.0; var mr = 0.0; var qr = 0.0; var ugly = 0.0; var i = 0
            while (i < pick.size) { val at = pick[i]; val jf = at / per; val z = sq((x - (lo + at % np * h)) / ws[at / np % nw]); val v = (if (deep) part[jf] else 1.0) * mass[at]; ugly += v * (sqrt(z) - 0.6).coerceIn(0.0, 3.0)
                var y4 = a4[at] + wide(z); var yr = ar[at] + share(z)
                if (jf > 0) { val e4 = exp(y4); val all4 = e4 + still4[jf]; yr = ln((e4 * exp(yr) + still1[jf]) / all4); y4 = ln(all4) }      // що побачимо: предмет разом зі сталим
                s += v; m4 += v * y4; q4 += v * y4 * y4; mr += v * yr; qr += v * yr * yr; i += every }
            val v4 = max(0.0, q4 / s - sq(m4 / s)); val vr = max(0.0, qr / s - sq(mr / s))
            val gain = ln(1 + v4 / n4) + ln(1 + vr / nr)
            val v = gain / (0.75 + (if (d > 0.02) 0.13 else 0.0) + 2.4 * d + if (known == null) SOFT * d / w0 else UGLY * ugly / s)
            if (v > bestV) { bestV = v; bestX = x }
        }
        if (known != null) for (c in SMALL) { look(from + c * w0); look(from - c * w0) }
        for (c in STEPS) { look(from + c * w0); look(from - c * w0) }
        for (c in doubleArrayOf(0.0, 0.5, 0.8, 1.2, 1.7)) { look(g.p + c * g.w); look(g.p - c * g.w) }
        return bestX
    }

    /** Коваріація [k] вимірів, обернена: наскільки добре рівень (невідомий) плюс крива пояснюють виміри. */
    private class Cov(val k: Int, c: (Int, Int) -> Double) {
        private val inv = Array(k) { i -> DoubleArray(k) { j -> c(i, j) } }
        private val row = DoubleArray(k); private val sum: Double; private val base: Double
        init {
            var det = 0.0; val m = inv; val e = Array(k) { i -> DoubleArray(k) { if (it == i) 1.0 else 0.0 } }
            for (i in 0 until k) { val d = m[i][i]; det += ln(d); for (j in 0 until k) { m[i][j] /= d; e[i][j] /= d }
                for (q in 0 until k) if (q != i) { val f = m[q][i]; if (f != 0.0) for (j in 0 until k) { m[q][j] -= f * m[i][j]; e[q][j] -= f * e[i][j] } } }
            for (i in 0 until k) { inv[i] = e[i]; for (j in 0 until k) row[i] += e[i][j] }
            sum = row.sum(); base = -0.5 * det - 0.5 * ln(sum)
        }
        fun mean(u: DoubleArray): Double { var a = 0.0; for (i in 0 until k) a += row[i] * u[i]; return a / sum }
        fun fit(u: DoubleArray): Double {
            var q = 0.0; for (i in 0 until k) { var v = 0.0; val r = inv[i]; for (j in 0 until k) v += r[j] * u[j]; q += u[i] * v }
            val a = mean(u); return base - 0.5 * (q - a * a * sum)
        }
    }

    private companion object {
        val WIDTHS = doubleArrayOf(0.3, 0.42, 0.57, 0.76, 1.0, 1.33, 1.8, 2.4, 3.3)      // об’єктив може бути й не таким, як ми гадали
        val LIVE = doubleArrayOf(0.2, 0.5, 1.2)              // предмет стоїть … дуже рухливий
        val RHO = doubleArrayOf(0.0, 0.5, 0.8, 0.95)         // сталого немає … найменше з побаченого — майже все стале
        // Кожне з припущень про стале до вимірів — малоймовірне. Це ще й плата за те, що рівень сталого воно бере з самих вимірів:
        // жива людина гуляє сама, і два далекі виміри з різних боків від вершини однакові й без усякого сталого. Стенд (24.12.2026,
        // AfSim): з 0,06 дуже рухливій людині «стале» приписували в кожному третьому пошуку; з 0,0002 — в 10 з 960 (і результат тих
        // пошуків не гірший), людині, що просто говорить, — в жодному з 960, на записах живих облич — в 1–3 зі 100. Справжнє стале
        // (13 % і 30 % від предмета) і з такою ціною знаходить: усі 720 пошуків влучили.
        const val RARE = 0.0002
        const val STAY = 0.15                                // «стале» теж трохи гуляє (і буває не зовсім сталим: тло на своїй відстані)
        val STEPS = doubleArrayOf(0.8, 1.2, 1.7, 2.4, 3.4, 4.8, 6.8, 9.5, 13.0, 19.0, 27.0, 38.0)
        const val SLOW4 = 0.22; const val FAST4 = 0.12       // як гуляють середні деталі: повільно й від виміру до виміру
        const val SLOWR = 0.13; const val FASTR = 0.065      // те саме — частка дрібних
        const val LONG4 = 0.30; const val LONGR = 0.13       // і наскільки він буває іншим за хвилину-другу
        const val TAU = 3.0                                  // «повільно» — це секунди
        const val DRIFT = 0.0005                             // за секунду давності: предмет і люфт кільця
        const val MODEL = 0.0004                             // сама крива трохи інша, ніж ми думаємо
        const val NOISE = 0.00002                            // шум камери в енергії деталей
        const val NEAR = 0.35
        const val SOFT = 0.2                                 // розмашисті проби помітні на екрані: рахуємо їх за довші (с на півширину)
        const val UGLY = 1.5                                 // під час стеження — в ефірі — рахуємо саме те, що видно: розмиття понад 0,6 півширини
        val SMALL = doubleArrayOf(0.4, 0.5, 0.65)            // проби, яких око не помітить
        fun sq(v: Double) = v * v
        fun wide(z2: Double) = -ln(1 + z2 / 2.72)
        fun share(z2: Double) = ln(0.37 + 0.63 / (1 + z2))
    }
}
