package ua.bmpcc.control.desktop

import kotlinx.coroutines.runBlocking
import ua.bmpcc.control.core.AfPort
import ua.bmpcc.control.core.AutoFocus
import ua.bmpcc.control.core.FocusKeeper
import ua.bmpcc.control.core.Sharp
import java.util.Random
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Стенд автофокуса (core/AutoFocus.kt) в уявному часі. Крива різкості, затримки й гістерезис — з вимірів на живій камері 23.12.2026
// (LUMIX 35-100, 37 мм f/4.4): дрібні деталі — 1/(1+(z/w)²), w = 0,036–0,048, середні — так само, але в 1,65 раза ширше (тож
// частка дрібних падає лише до 0,37); команда → картинка 245–350 мс; кільце після
// повернення стоїть на 0,0015–0,003 далі; різкість на нерухомому предметі гуляє на 1,4–2,8 %. Сама камера участі не бере.
//   ./gradlew afSim
/**
 * Запис живого обличчя (AfLive, -Dbmpcc.part=watch): різкість і розмір кожного кадру, коли кільце стоїть. Так у стенді предмет міняється сам
 * точнісінько так, як жива людина, а розфокус додаємо за кривою об’єктива. Після кінця — з початку.
 */
private class Tape(file: java.io.File) {
    class Frame(val e: Double, val e4: Double, val m: Double, val still: Boolean, val size: Double, val seen: Boolean)
    val name: String = file.nameWithoutExtension
    private val step = 33
    private val f: List<Frame>
    init {
        val rows = file.readLines().drop(1).map { it.split(';').map { v -> v.toDoubleOrNull() ?: Double.NaN } }.filter { it.size >= 9 }
        val mid = rows.map { it[5] }.sorted()[rows.size / 2]; val t0 = rows.first()[0]; val n = ((rows.last()[0] - t0) * 1000 / step).toInt(); var i = 0
        f = List(n) { k -> while (i + 1 < rows.size && rows[i + 1][0] - t0 <= k * step / 1000.0) i++
            val r = rows[i]; val ok = r[1] > 0 && r[2] > 0 && !r[3].isNaN()
            if (ok) Frame(r[1], r[2], r[3], r[4] > 0, r[5] / mid, r[8] > 0) else Frame(1e-5, 1e-4, 2e-5, false, 1.0, false) }
    }
    val seconds get() = f.size * step / 1000.0
    fun at(ms: Long) = f[((ms / step) % f.size).toInt()]
}

private class SimLens(val w: Double, start: Double, val rnd: Random, val noise: Double = 0.025, val dead: Boolean = false, val detail: Double = 0.02, val floor: Double = 0.0, val stay: Double = 0.0) : AfPort {
    var t = 0L                                  // уявний час, мс
    var pos = start; private set
    var p0 = 0.0                                // де зараз фокус предмета
    var world: (Long) -> Unit = {}              // що робить предмет (змінює p0, textE, textR, size)
    var textE = 1.0; var textR = 1.0            // інший бік предмета, міміка, світло: деталей більше чи менше, а фокус той самий
    var size = 1.0
    var zoomed = false                          // змінили зум (стенд каже про це стеженню, як програма)
    var still = true                            // зараз не рухається вбік (рух змазує деталі)
    private val hist = ArrayDeque<Pair<Long, Double>>()
    var moves = 0; var travel = 0.0
    override val settleMs = 400L
    var tape: Tape? = null; var from = 0L       // живий запис замість вигаданого предмета, і з якої миті
    val now: Tape.Frame? get() = tape?.at(t + from)
    var patient = true                          // такт стеження не чекає, поки предмет стане; перевірка — чекає
    override fun now() = t
    fun at(ms: Long) = hist.lastOrNull { it.first <= ms }?.second ?: hist.firstOrNull()?.second ?: pos
    fun advance(to: Long) { while (t < to) { t += 10; world(t) } }
    override suspend fun wait(ms: Long) { advance(t + ms) }
    override suspend fun move(delta: Double) {
        moves++; travel += abs(delta)
        hist.addLast(t to pos); while (hist.size > 60) hist.removeFirst()
        pos += delta + if (delta > 0) 0.0008 * rnd.nextDouble() else -0.0004 * rnd.nextDouble()
        hist.addLast(t + 300 to pos)
    }
    private fun one(): Sharp {
        val z = (at(t) - p0)
        fun e(k: Double) = 1 / (1 + (z / (w * k)) * (z / (w * k)))
        now?.let { f -> val e1 = f.e * e(1.0); val e4 = f.e4 * e(1.65)
            return Sharp((if (still) 1.0 else 0.45) * (e1 + 0.1 * e4 + max(0.0, f.m - f.e - 0.1 * f.e4) * e(1.7)), (if (still) 1.0 else 0.45) * e1, e1 / max(e4, 1e-12), f.still && still) }
        val n = 1 + rnd.nextGaussian() * noise
        val smear = if (still) 1.0 else 0.45
        // [stay] — у зоні є щось різке за будь-якого фокуса (край предмета, сітка перед ним, тло на іншій відстані): частка від дрібних
        // деталей самого предмета; дрібного в ньому більше, ніж у предметі (частка 0,4 проти 0,31)
        val e1 = detail * ((e(1.0) + floor * e(1.65)) * textE + stay) * n * smear; val e4 = detail * (3.2 * e(1.65) * textE / textR + stay / 0.4) * (1 + rnd.nextGaussian() * noise * 0.4); val e16 = detail * 2.4 * e(1.7) * textE / textR
        return Sharp(e1 + 0.1 * e4 + 0.02 * e16, e1, e1 / max(e4, 1e-12), still)
    }
    override suspend fun sharpness(frames: Int): Sharp? {
        if (dead) { advance(t + 1500); return null }
        // як у програмі (RoiAnalyzer.collect, FrameAfPort): міряємо за нерухомими кадрами, а якщо їх мало — чекаємо ще 0,8 с
        val v = ArrayList<Sharp>(); val end = t + frames * 33 + if (patient) 800 else 0
        while (v.count { it.still } < frames && (t < end || v.size < frames)) { advance(t + 33); v += one() }
        val calm = v.filter { it.still }; val u = if (calm.size >= frames) calm else v
        fun mid(f: (Sharp) -> Double) = u.map(f).sorted()[u.size / 2]
        return Sharp(mid { it.m }, mid { it.e }, mid { it.r }, calm.size >= frames)
    }
    val off: Double get() = (pos - p0) / w
    fun start(x: Double) { pos = x; hist.clear() }
}

/**
 * Жива людина в кадрі: деталей то більше, то менше без жодного руху кільця. Числа — з шести живих пошуків обличчя 23.12.2026 (людина за
 * кафедрою говорить і п’є з кухля): середні деталі гуляють на 16 % (здебільшого від виміру до виміру), частка дрібних — на 6 % за секунду
 * й до 12 % за п’ять. Зрідка відвертається чи затуляється рукою: деталей удвічі менше на кілька секунд.
 */
private class Alive(private val rnd: Random, private val k: Double = 1.0, private val kr: Double = k) {
    private var at = 0L; private var slow4 = rnd.nextGaussian(); private var slowR = rnd.nextGaussian(); private var fast4 = rnd.nextGaussian(); private var fastR = rnd.nextGaussian(); private var away = 0L
    fun live(l: SimLens, t: Long) {
        while (at < t) {
            at += 10
            fun step(v: Double, tau: Double): Double { val a = exp(-0.01 / tau); return v * a + rnd.nextGaussian() * kotlin.math.sqrt(1 - a * a) }
            slow4 = step(slow4, 3.0); slowR = step(slowR, 3.0); fast4 = step(fast4, 0.4); fastR = step(fastR, 0.4)
            if (at > away && rnd.nextDouble() < 0.01 / 15) away = at + 1500 + rnd.nextInt(2500)
        }
        val turn = at < away; val r = kr * (0.11 * slowR + 0.05 * fastR + if (turn) -0.12 else 0.0); val m = k * (0.10 * slow4 + 0.12 * fast4 + if (turn) -0.55 else 0.0)
        l.textR = exp(r); l.textE = exp(m + r)
    }
}

private val PLAIN = System.getProperty("bmpcc.plain") != null       // -Dbmpcc.plain=1: пошук як до 24.12.2026 (без «сталого» і страховки)
private val EACH = System.getProperty("bmpcc.each") != null         // -Dbmpcc.each=1: рядок на кожну пробу на записах — порівнювати два прогони
private const val RING = 0.56                    // ходу кільця на діоптрію (LensFocus: 14 / (1000 · 0,025)) — однаково на будь-якій фокусній

fun main() {
    val rnd = Random(11)
    if (System.getProperty("bmpcc.only") == null) println("— Пошук —")
    fun report(name: String, w: ClosedFloatingPointRange<Double>, offs: List<Double>, noise: Double, guess: Double = 1.0, alive: Double = 0.0, stay: Double = 0.0) {
        val rnd = Random(name.hashCode().toLong()); var good = 0; var wrong = 0; val why = HashMap<String, Int>(); val sec = ArrayList<Double>(); val err = ArrayList<Double>(); val left = ArrayList<Double>()
        var floors = 0; var most = 0; val cnt = ArrayList<Int>(); var net1 = 0; var net2 = 0; var bad1 = 0
        for (o in offs) repeat(20) {
            val ww = w.start + rnd.nextDouble() * (w.endInclusive - w.start)
            val lens = SimLens(ww, o, rnd, noise, stay = stay)
            if (alive > 0) { val a = Alive(rnd, alive); lens.world = { t -> a.live(lens, t) }; lens.world(0) }
            val af = AutoFocus(lens, ww * guess).also { it.plain = PLAIN }; val r = runBlocking { af.search() }
            if (af.floorAt > 0) floors++; if (r.measures >= AutoFocus.MOST) most++; cnt += r.measures
            if (af.saved == 1) { net1++; if (abs(lens.off) >= 0.4) bad1++ }; if (af.saved == 2) net2++
            sec += lens.t / 1000.0; err += abs(lens.off)
            if (r.ok && abs(lens.off) < 0.4) good++ else if (r.ok) wrong++ else { why.merge(r.reason, 1, Int::plus); left += abs(r.moved) }
        }
        sec.sort(); err.sort(); cnt.sort(); val n = offs.size * 20
        // -Dbmpcc.note=1: скільки вимірів пішло, скільки пошуків вичерпали всі, скільки повірили в «стале» і що робила страховка
        if (System.getProperty("bmpcc.note") != null) println("      [вимірів p50 ${cnt[n / 2]} p90 ${cnt[n * 9 / 10]}, усі $most; зі сталим $floors; страховка: стали $net1 (з них мимо $bad1), повернулись $net2]")
        println("$name: $n проб — вдало $good (${100 * good / n} %), «ок», але мимо $wrong, відмови $why; час p50 ${"%.1f".format(sec[n / 2])} p90 ${"%.1f".format(sec[n * 9 / 10])} с; похибка в півширинах p50 ${"%.2f".format(err[n / 2])} p90 ${"%.2f".format(err[n * 9 / 10])}")
    }
    val offs = listOf(-0.20, -0.12, -0.06, -0.03, 0.0, 0.03, 0.06, 0.12, 0.20)
    report("37 мм (півширина 0,03–0,04)", 0.03..0.04, offs, 0.025)
    report("37 мм, шум удвічі більший", 0.03..0.04, offs, 0.05)
    report("100 мм (0,004–0,007)", 0.004..0.007, offs.map { it / 3 }, 0.025)
    report("100 мм, півширину вгадано вдвічі більшою", 0.004..0.007, offs.map { it / 3 }, 0.025, 2.0)
    report("37 мм, півширину вгадано вдвічі меншою", 0.03..0.04, offs, 0.025, 0.5)
    report("дуже світлий об’єктив, півширину вгадано втричі більшою", 0.008..0.012, offs.map { it / 2 }, 0.025, 3.0)
    report("півширину вгадано втричі меншою", 0.06..0.08, offs, 0.025, 0.33)
    report("людина говорить, 37 мм (півширина 0,045–0,06, гадали 0,03)", 0.045..0.06, offs, 0.025, 0.58, 1.0)
    report("людина говорить, 100 мм", 0.006..0.009, offs.map { it / 3 }, 0.025, 0.8, 1.0)
    report("людина дуже рухлива, 37 мм", 0.045..0.06, offs, 0.025, 0.58, 1.6)
    report("у зоні є різке за будь-якого фокуса (13 % від предмета)", 0.03..0.04, offs, 0.025, stay = 0.13)
    report("те саме, півширину вгадано в 1,5 раза ширшою (як у стенді RoiSim)", 0.018..0.022, offs.map { it / 1.5 }, 0.025, 1.5, stay = 0.13)
    report("те саме, 30 % від предмета", 0.03..0.04, offs, 0.025, stay = 0.30)
    report("те саме, людина говорить", 0.045..0.06, offs, 0.025, 0.58, 1.0, stay = 0.13)
    println("мало деталей: " + runBlocking { AutoFocus(SimLens(0.03, 0.05, rnd, detail = 0.00005)).search() })
    println("сигнал зник: " + runBlocking { AutoFocus(SimLens(0.03, 0.05, rnd, dead = true)).search() })

    println("— Стеження (10 хвилин уявного часу кожне) —")
    val only = System.getProperty("bmpcc.only"); val runs0 = System.getProperty("bmpcc.runs")?.toInt() ?: 8
    val shown = System.getProperty("bmpcc.run")?.toIntOrNull() ?: 0      // чий журнал друкувати (разом із -Dbmpcc.only=)
    fun track(name: String, w: Double, face: Boolean = true, dist: Double = 5.0, minutes: Int = 10, floor: Double = 0.0, tapes: List<Tape>? = null, runs: Int = if (tapes != null) 12 else runs0, life: (SimLens, Double) -> Unit) {
        if (only != null && !name.contains(only)) return
        val soft = ArrayList<Double>(); val worst = ArrayList<Double>(); val moves = ArrayList<Int>(); var checks = 0; var fixes = 0
        for (run in 0 until runs) {
            val rnd = Random(100L + run)
            val lens = SimLens(w, 0.0, rnd, floor = floor)
            val af = AutoFocus(lens, w).also { it.plain = PLAIN }
            if (tapes != null) { lens.tape = tapes[run % tapes.size]; lens.from = (run / tapes.size) * 37_000L + 5_000L * (run % tapes.size) }
            val k = RING                                             // ходу кільця на діоптрію
            val keep = FocusKeeper(lens, af, -k / dist, face, { if (only != null && run == shown) println("    %6.1f с  похибка %+.2f  %s".format(lens.t / 1000.0, lens.off, it)) })
            if (run == shown && only != null) af.log = { println("    %6.1f с  похибка %+.2f  %s".format(lens.t / 1000.0, lens.off, it)) }
            val shift = run * 7.0                                    // кожен прогін — з іншої миті
            lens.world = { t -> life(lens, t / 1000.0 + shift) }; lens.world(0); lens.start(lens.p0 + if (tapes != null) (run % 5 - 2) * w else 0.0)
            if (tapes != null) runBlocking { af.search() }           // запис: увесь шлях, як у програмі, — спершу пошук
            val mine = ArrayList<Double>()
            runBlocking {
                while (lens.t < minutes * 60_000L) {
                    val f = lens.now; if (f != null && !f.seen) { keep.pause(); lens.wait(150); continue }
                    if (lens.zoomed) { lens.zoomed = false; keep.rebase(true) }
                    lens.patient = false; val s = lens.sharpness(3)!!; lens.patient = true
                    keep.tick(s, lens.size * (f?.size ?: (1 + rnd.nextGaussian() * if (face) 0.006 else 0.012)))
                    mine += abs(lens.off)
                    lens.wait(50)
                }
            }
            if (only != null) println("  прогін $run: найгірша ${"%.2f".format(mine.max())}")
            soft += mine; worst += mine.max(); moves += lens.moves; checks += keep.checks; fixes += keep.corrections
        }
        soft.sort(); worst.sort(); moves.sort()
        println("$name: команд за 10 хв ${moves[runs / 2]} (${moves.first()}…${moves.last()}), перевірок ${"%.1f".format(checks.toDouble() / runs)}, підправлень ${"%.1f".format(fixes.toDouble() / runs)}; похибка в півширинах p50 ${"%.2f".format(soft[soft.size / 2])} p90 ${"%.2f".format(soft[soft.size * 9 / 10])}, найгірша ${"%.2f".format(worst[runs / 2])} (до ${"%.2f".format(worst.last())}); видно розмитим (понад 0,7) ${"%.1f".format(100.0 * soft.count { it > 0.7 } / soft.size)} % часу")
    }
    fun talk(l: SimLens, s: Double) {                            // промовець: міміка, повороти голови, світло
        l.textE = exp(0.35 * sin(s / 3.1) + 0.25 * sin(s / 0.9 + 1) + 0.3 * sin(s / 17.0)); l.textR = exp(0.05 * sin(s / 2.3) + 0.04 * sin(s / 11.0))
    }
    track("нерухомий предмет", 0.036) { _, _ -> }
    // розкид живого утримання (60 с, обличчя у фокусі): дрібні деталі — 10 %, частка — 4 %; у пошуках — утричі більший (зона має й глибину)
    for ((k, name) in listOf((0.7 to 0.4) to "жива людина (розкид із живого утримання)", (1.0 to 1.0) to "жива людина (розкид із живих пошуків)", (1.6 to 1.6) to "дуже рухлива людина")) { var one: Alive? = null; var who: SimLens? = null; var no = 0L
        track(name, 0.05) { l, _ -> if (who !== l) { who = l; one = Alive(Random(7 + no++), k.first, k.second) }; one!!.live(l, l.t) } }
    // пошук на живій людині й одразу стеження: якщо пошук трохи схибив, стеження має це помітити
    for (k in listOf(1.0, 1.6)) if (only == null || "пошук і стеження".contains(only)) {
        // у кожної проби — свій випадок: зміна в одному пошуку не тасує решту, і два прогони можна порівнювати проба до проби
        val at = listOf(0.0, 5.0, 15.0, 30.0, 60.0); val err = at.map { ArrayList<Double>() }; val n = 240 * (System.getProperty("bmpcc.more")?.toInt() ?: 1); var moves = 0; var floors = 0
        for (i in 0 until n) { val rnd = Random(5_000_003L * (i + 1)); val w = 0.045 + rnd.nextDouble() * 0.015; val lens = SimLens(w, offs[i % offs.size], rnd); val one = Alive(rnd, k); lens.world = { t -> one.live(lens, t) }; lens.world(0)
            runBlocking { val af = AutoFocus(lens, 0.03).also { it.plain = PLAIN }; af.search(); if (af.floorAt > 0) floors++; val t0 = lens.t; val m0 = lens.moves; err[0] += abs(lens.off); var q = 1
                val keep = FocusKeeper(lens, af, -RING / 5.0, true)
                while (q < at.size) { lens.patient = false; val s = lens.sharpness(3)!!; lens.patient = true; keep.tick(s, 1 + rnd.nextGaussian() * 0.006); lens.wait(50); if (lens.t - t0 > at[q] * 1000) { err[q] += abs(lens.off); q++ } }
                moves += lens.moves - m0 } }
        if (System.getProperty("bmpcc.note") != null) println("      [проб $n; зі сталим $floors]")
        println("пошук і стеження, рухливість $k: повз фокус понад 0,4 півширини — " + at.indices.joinToString(", ") { i -> "${at[i].toInt()} с ${"%.1f".format(100.0 * err[i].count { it > 0.4 } / n)} %" } + "; похибка p90 " + at.indices.joinToString(" → ") { "%.2f".format(err[it].sorted()[n * 9 / 10]) } + "; команд за хвилину ${"%.1f".format(moves.toDouble() / n)}")
    }
    track("говорить, крутить головою", 0.036) { l, s -> talk(l, s) }
    track("те саме на 100 мм", 0.006) { l, s -> talk(l, s) }
    // ходить уперед-назад: справжня дистанція → фокус і розмір
    fun walk(l: SimLens, s: Double, d0: Double, amp: Double, period: Double) {
        val m = d0 + amp * sin(2 * Math.PI * s / period)
        l.p0 = -RING * (1 / m - 1 / d0); l.size = d0 / m
    }
    track("ходить ±1 м біля 5 м, говорить", 0.036) { l, s -> talk(l, s); walk(l, s, 5.0, 1.0, 40.0) }
    track("ходить ±1 м біля 5 м, 100 мм", 0.006) { l, s -> talk(l, s); walk(l, s, 5.0, 1.0, 40.0) }
    track("ходить без зупинки (змазано рухом 70 % часу)", 0.036) { l, s -> talk(l, s); walk(l, s, 5.0, 1.0, 40.0); l.still = (s * 10).toInt() % 100 >= 70 }
    track("те саме на 100 мм", 0.006) { l, s -> talk(l, s); walk(l, s, 5.0, 1.0, 40.0); l.still = (s * 10).toInt() % 100 >= 70 }
    track("рамка обличчя «дихає» на ±12 % (нахиляє голову), 100 мм", 0.006) { l, s -> talk(l, s); l.size = 1 + 0.12 * sin(s / 2.0) }
    track("те саме, справжня дистанція вдвічі менша, ніж думаємо", 0.036, dist = 10.0) { l, s -> talk(l, s); walk(l, s, 5.0, 1.0, 40.0) }
    track("предмет без розміру (зона), раз на хвилину відходить", 0.036, face = false) { l, s -> talk(l, s); l.p0 = if ((s / 60).toInt() % 2 == 1) 0.05 else 0.0 }
    // повзе потроху (предмет відходить, а розміру не видно); floor — частка дрібних деталей далеко від фокуса вже не падає (шум, груба фактура)
    fun creep(l: SimLens, s: Double, per: Double) { val u = (s / 60) % 2; l.p0 = per * 60 * (if (u < 1) u else 2 - u) }
    for ((fl, mark) in listOf(0.0 to "", 0.25 to ", частка деталей насичується")) {
        track("зона: фокус повзе на 1/9 півширини за секунду$mark", 0.036, face = false, floor = fl) { l, s -> creep(l, s, 0.004) }
        track("те саме, говорить$mark", 0.036, face = false, floor = fl) { l, s -> talk(l, s); creep(l, s, 0.004) }
        track("те саме, третину часу в русі$mark", 0.036, face = false, floor = fl) { l, s -> talk(l, s); creep(l, s, 0.004); l.still = (s * 10).toInt() % 6 >= 2 }
    }
    // --- живі обличчя (записи): усе, що людина робить сама, тут справжнє
    System.getProperty("bmpcc.tapes")?.let { dir ->
        val tapes = java.io.File(dir).listFiles { f -> f.name.endsWith(".csv") }!!.sorted().map { Tape(it) }
        println("— Записи живих облич: " + tapes.joinToString(", ") { "${it.name} ${it.seconds.toInt()} с" } + " —")
        // пошук на записах: з різних миттєвостей кожного запису й різних відстаней до фокуса
        // той самий пошук, а далі — хвилина стеження: чи помітить воно, що пошук трохи схибив
        for ((name, w) in listOf("далі на записах, 37 мм" to 0.045, "далі на записах, 100 мм" to 0.0075)) if (only == null || name.contains(only)) {
            val at = listOf(0, 10, 20, 40, 60); val err = at.map { ArrayList<Double>() }; var moves = 0; var n = 0; var soft = 0; var all = 0; val bad = ArrayList<String>()
            for ((ti, tp) in tapes.withIndex()) for (k in 0 until 40) {
                val rnd = Random(4_000_037L * (ti * 40 + k + 1))     // у кожної проби — свій випадок (див. «пошук і стеження»)
                val o = listOf(0.0, 0.6, -0.6, 1.2, -1.2, 2.0, -2.0, 3.0, -3.0, 4.5, -4.5)[k % 11]
                val lens = SimLens(w, 0.0, rnd); lens.tape = tp; lens.from = (k * tp.seconds * 1000 / 40).toLong(); lens.start(o * w); val af = AutoFocus(lens, w).also { it.plain = PLAIN }
                val show = System.getProperty("bmpcc.run") == "${tp.name}:$k"; val out: (String) -> Unit = { if (show) println("    %6.1f с  похибка %+.2f  %s".format(lens.t / 1000.0, lens.off, it)) }; af.log = out
                runBlocking {
                    if (!af.search().ok) return@runBlocking
                    val keep = FocusKeeper(lens, af, -RING / 5.0, true, out); val t0 = lens.t; val m0 = lens.moves; var q = 0; n++
                    while (q < at.size) {
                        if (lens.t - t0 >= at[q] * 1000L) { err[q] += abs(lens.off); q++; if (q == at.size) break }
                        val f = lens.now!!; if (!f.seen) { keep.pause(); lens.wait(150); continue }
                        lens.patient = false; val s = lens.sharpness(3)!!; lens.patient = true; keep.tick(s, f.size); all++; if (abs(lens.off) > 0.7) soft++; lens.wait(50)
                    }
                    moves += lens.moves - m0; if (abs(lens.off) > 0.6) bad += "${tp.name}:$k(${"%+.1f".format(lens.off)})"
                    if (EACH) println("      · $name|${tp.name}:$k|%.2f|%.2f|${af.floorAt}|${af.saved}".format(err[0].last(), abs(lens.off)))
                }
            }
            println("$name: $n проб — далі за 0,4 півширини: " + at.indices.joinToString(", ") { i -> "${at[i]} с ${"%.1f".format(100.0 * err[i].count { it > 0.4 } / n)} %" } + "; понад 0,7: " + at.indices.joinToString(", ") { i -> "%.1f".format(100.0 * err[i].count { it > 0.7 } / n) } + "; розмито ${"%.1f".format(100.0 * soft / all)} % часу; команд ${"%.1f".format(moves.toDouble() / n)} за хвилину ${bad.take(12)}")
        }
        for ((name, w, guess) in listOf(Triple("пошук на записах, 37 мм", 0.045, 1.0), Triple("пошук на записах, півширину вгадано на третину меншою", 0.045, 0.67), Triple("пошук на записах, 100 мм", 0.0075, 1.0)))
            if (only == null || name.contains(only)) {
                var good = 0; var near = 0; var wrong = 0; var no = 0; val sec = ArrayList<Double>(); val err = ArrayList<Double>(); val bad = ArrayList<String>()
                var floors = 0; var most = 0; var net1 = 0; var net2 = 0
                for ((ti, tp) in tapes.withIndex()) for (k in 0 until 60) {
                    val rnd = Random(3_000_017L * (ti * 60 + k + 1))
                    val o = listOf(0.0, 0.6, -0.6, 1.2, -1.2, 2.0, -2.0, 3.0, -3.0, 4.5, -4.5)[k % 11]
                    val lens = SimLens(w, 0.0, rnd); lens.tape = tp; lens.from = (k * tp.seconds * 1000 / 60).toLong(); lens.start(o * w)
                    val af = AutoFocus(lens, w * guess).also { it.plain = PLAIN }; val show = System.getProperty("bmpcc.run") == "${tp.name}:$k"; if (show) af.log = { println("    %6.1f с  похибка %+.2f  %s".format(lens.t / 1000.0, lens.off, it)) }
                    val r = runBlocking { af.search() }; sec += lens.t / 1000.0
                    if (af.floorAt > 0) floors++; if (r.measures >= AutoFocus.MOST) most++; if (af.saved == 1) net1++; if (af.saved == 2) net2++
                    if (EACH) println("      · $name|${tp.name}:$k|%.2f|%.1f|${af.floorAt}|${af.saved}|${r.ok}|${r.measures}".format(abs(lens.off), lens.t / 1000.0))
                    if (!r.ok) { no++; continue }
                    err += abs(lens.off); if (abs(lens.off) < 0.4) good++ else if (abs(lens.off) < 0.7) near++ else { wrong++; bad += "${tp.name}:$k(${"%+.1f".format(lens.off)})" }
                }
                val n = tapes.size * 60; sec.sort(); err.sort()
                if (System.getProperty("bmpcc.note") != null) println("      [усі виміри вичерпано $most; зі сталим $floors; страховка: стали $net1, повернулись $net2]")
                println("$name: $n проб — точно ${"%.1f".format(100.0 * good / n)} %, трохи збоку ${"%.1f".format(100.0 * near / n)} %, мимо ${"%.1f".format(100.0 * wrong / n)} %, відмов $no; час p50 ${"%.1f".format(sec[n / 2])} p90 ${"%.1f".format(sec[n * 9 / 10])} с; похибка p50 ${"%.2f".format(err[err.size / 2])} p90 ${"%.2f".format(err[err.size * 9 / 10])} ${bad.take(12)}")
            }
        fun live(name: String, w: Double, life: (SimLens, Double) -> Unit) = track("запис, $name", w, dist = 6.4, tapes = tapes, life = life)
        fun hop(l: SimLens, s: Double, by: Double) {                 // раз на пів хвилини за дві секунди переходить на [by] м ближче, потім назад
            val u = (s / 30) % 2; val go = if (u < 1) min(1.0, u * 15) else max(0.0, 1 - (u - 1) * 15); val m = 6.4 - by * go
            l.p0 = -RING * (1 / m - 1 / 6.4); l.size = 6.4 / m; l.still = go == 0.0 || go == 1.0
        }
        live("кільця ніхто не чіпає, 37 мм", 0.045) { _, _ -> }
        live("кільця ніхто не чіпає, 100 мм", 0.0078) { _, _ -> }
        live("кільце збито рукою на 1,5 півширини раз на 2 хв", 0.045) { l, s -> l.p0 = 1.5 * 0.045 * ((s / 120).toInt() % 2) }
        live("кільце збито рукою на 3 півширини раз на 2 хв", 0.045) { l, s -> l.p0 = 3 * 0.045 * ((s / 120).toInt() % 2) }
        live("ходить ±1 м, 37 мм", 0.045) { l, s -> walk(l, s, 6.4, 1.0, 40.0) }
        live("ходить ±1 м, 100 мм", 0.0078) { l, s -> walk(l, s, 6.4, 1.0, 40.0) }
        live("переходить на 2 м, 37 мм", 0.045) { l, s -> hop(l, s, 2.0) }
        live("переходить на 2 м, 100 мм", 0.0078) { l, s -> hop(l, s, 2.0) }
        // раз на хвилину зум: предмет у кадрі в півтора раза більший чи менший, деталей більше чи менше, а фокус з’їхав на півтори півширини
        fun zoom(l: SimLens, s: Double, by: Double) { val far = (s / 60).toInt() % 2; val k = if (far == 1) 1.5 else 1.0; if (l.size != k) { l.size = k; l.textE = if (far == 1) 1.5 else 1.0; l.p0 = by * far; l.zoomed = true } }
        live("зум раз на хвилину, об’єктив не тримає фокус, 37 мм", 0.045) { l, s -> zoom(l, s, 1.5 * 0.045) }
        live("зум раз на хвилину, об’єктив тримає фокус, 37 мм", 0.045) { l, s -> zoom(l, s, 0.0) }
        live("переходить на 3,5 м, 37 мм", 0.045) { l, s -> hop(l, s, 3.5) }
    }
    track("фокус збито на 2 півширини раз на 2 хв", 0.036) { l, s -> talk(l, s); l.p0 = 0.072 * ((s / 120).toInt() % 2) }
}
