package ua.bmpcc.control.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import ua.bmpcc.control.ui.AfCtl
import ua.bmpcc.control.ui.AfEnv
import ua.bmpcc.control.ui.AfLens
import ua.bmpcc.control.ui.RoiAnalyzer
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

// Автофокус у зборі, без камери й об’єктива: уявний об’єктив → синтетичні кадри (розмиття від розфокусу, шум, затримка відео,
// рух предмета) → RoiAnalyzer → FrameAfPort → AutoFocus → AfCtl (стани, «Слід»). Усе — у реальному часі, як у програмі.
// Справжні камера й об’єктив тут НЕ беруть участі: цифри покажуть, чи правильно зібрано ланцюг, а не як поведінеться
// конкретний об’єктив.
//   ./gradlew afChain
internal const val BW = 1280; internal const val BH = 720      // «сцена»
internal const val FW = 960; internal const val FH = 540        // кадр, який бачить програма
private const val RMAX = 14
internal const val K = 50.0                                   // пікселів розмиття на одиницю ходу кільця: півширина піка ≈ 0,02 ходу (у живого об’єктива 0,005–0,045)
/**
 * Власне розмиття об’єктива й сенсора, пікселі: розфокус додається до нього квадратично, тому вершина різкості кругла, як на
 * живій камері (23.12.2026: дрібних деталей ≈ 1/(1+z²)). Без нього вершина була гострою: 0,1 пікселя — і деталей на чверть менше.
 */
private const val OPTICS = 1.0

/**
 * Сцена з багатомасштабною текстурою та різкими краями; розмиття — окремі рівні, кожен рахуємо один раз. Дрібного в ній стільки,
 * щоб крива різкості була як у живих зонах (23.12.2026): у фокусі частка дрібних деталей ≈ 0,18 (живі 0,2–0,3), розмито — удвічі менша.
 */
internal class Scene(seed: Long) {
    val base = FloatArray(BW * BH)
    private val levels = HashMap<Int, FloatArray>()
    init {
        val r = Random(seed)
        for ((cell, amp) in listOf(128 to 30f, 64 to 28f, 32 to 26f, 16 to 26f, 8 to 28f, 4 to 32f, 2 to 40f, 1 to 50f)) {
            val gw = BW / cell + 2; val gh = BH / cell + 2
            val g = FloatArray(gw * gh) { (r.nextFloat() - 0.5f) * 2f * amp }
            for (y in 0 until BH) for (x in 0 until BW) {
                val fx = x.toFloat() / cell; val fy = y.toFloat() / cell
                val ix = fx.toInt(); val iy = fy.toInt(); val ax = fx - ix; val ay = fy - iy
                base[y * BW + x] += g[iy * gw + ix] * (1 - ax) * (1 - ay) + g[iy * gw + ix + 1] * ax * (1 - ay) + g[(iy + 1) * gw + ix] * (1 - ax) * ay + g[(iy + 1) * gw + ix + 1] * ax * ay
            }
        }
        for (n in 0 until 60) {
            val x0 = r.nextInt(BW - 40); val y0 = r.nextInt(BH - 40); val w = 10 + r.nextInt(120); val h = 10 + r.nextInt(80); val dv = (r.nextFloat() - 0.5f) * 80f
            for (y in y0 until minOf(BH, y0 + h)) for (x in x0 until minOf(BW, x0 + w)) base[y * BW + x] += dv
        }
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (v in base) { if (v < lo) lo = v; if (v > hi) hi = v }
        for (i in base.indices) base[i] = 40f + (base[i] - lo) / (hi - lo) * 170f
    }
    @Synchronized fun level(r: Int): FloatArray = levels.getOrPut(r) { if (r == 0) base else boxBlur(base, r) }
    private fun boxBlur(src: FloatArray, r: Int): FloatArray {
        val tmp = FloatArray(src.size); val out = FloatArray(src.size); val n = (2 * r + 1).toFloat()
        for (y in 0 until BH) {
            var s = 0f
            for (k in -r..r) s += src[y * BW + k.coerceIn(0, BW - 1)]
            for (x in 0 until BW) { tmp[y * BW + x] = s / n; s += src[y * BW + (x + r + 1).coerceAtMost(BW - 1)] - src[y * BW + (x - r).coerceAtLeast(0)] }
        }
        for (x in 0 until BW) {
            var s = 0f
            for (k in -r..r) s += tmp[k.coerceIn(0, BH - 1) * BW + x]
            for (y in 0 until BH) { out[y * BW + x] = s / n; s += tmp[(y + r + 1).coerceAtMost(BH - 1) * BW + x] - tmp[(y - r).coerceAtLeast(0) * BW + x] }
        }
        return out
    }
}

internal class VirtLens(var p0: Double, start: Double, val speed: Double = 0.8, val cmdLatencyMs: Long = 150, val videoLatencyMs: Long = 120) : AfLens {
    @Volatile var userAt = 0L
    override val userFocusAt: Long get() = userAt
    private val t0 = System.nanoTime()
    fun now() = (System.nanoTime() - t0) / 1_000_000
    private val lock = Any()
    private val pend = ArrayList<Pair<Long, Double>>()
    private var pos = start
    private var target = start
    private val hist = ArrayDeque<Pair<Long, Double>>()
    @Volatile var moves = 0
    override fun move(delta: Double) { synchronized(lock) { pend += (now() + cmdLatencyMs) to delta; moves++ } }
    fun step(dtMs: Long) = synchronized(lock) {
        val t = now()
        val it = pend.iterator()
        while (it.hasNext()) { val (at, d) = it.next(); if (at <= t) { target += d; it.remove() } }
        val d = target - pos; val v = speed * dtMs / 1000.0
        pos += if (abs(d) <= v) d else if (d > 0) v else -v
        hist.addLast(t to pos); while (hist.size > 400) hist.removeFirst()
    }
    fun posAt(tMs: Long): Double = synchronized(lock) { hist.lastOrNull { it.first <= tMs }?.second ?: hist.firstOrNull()?.second ?: pos }
    fun current() = synchronized(lock) { pos }
}

internal class SimEnv(val an: RoiAnalyzer, override val lens: VirtLens,
                      override val scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())) : AfEnv {
    val prefs = HashMap<String, String>()
    val said = ArrayList<String>()
    override fun analyzer() = an
    override fun cameraOk() = true
    override fun say(msg: String, err: Boolean) { said += msg }
    override fun pref(key: String) = prefs[key]
    override fun setPref(key: String, value: String) { prefs[key] = value }
}

/** Стенд: потік кадрів 30 к/с + потік об’єктива; предмет може їхати по кадру й віддалятись (пік фокуса дрейфує). */
internal class Rig(val scene: Scene, offset: Double, val sigma: Double, val drift: Double, val moveAmp: Double, val period: Double) {
    val an = RoiAnalyzer()
    val lens = VirtLens(0.0, offset)
    val env = SimEnv(an, lens)
    @Volatile var running = true
    @Volatile var startMs = 0L                                // від цієї миті рахується дрейф і рух (початок стеження)
    @Volatile var spot: FloatArray? = null                    // кольоровий «предмет» (еліпс у сцені: cx, cy, rx, ry) — для RoiSim
    private val noise = FloatArray(1 shl 16).also { val r = Random(5); for (i in it.indices) it[i] = r.nextGaussian().toFloat() }
    private var rs = 12345
    fun p0(t: Long) = if (startMs == 0L || t < startMs) 0.0 else drift * (t - startMs) / 1000.0
    fun ox(t: Long) = 160 + if (startMs == 0L || t < startMs) 0 else (moveAmp * sin(2 * PI * (t - startMs) / 1000.0 / period)).toInt()
    fun oy(t: Long) = 90 + if (startMs == 0L || t < startMs) 0 else (moveAmp * 0.6 * sin(2 * PI * (t - startMs) / 1000.0 / period * 0.7)).toInt()
    private val threads = listOf(
        Thread { while (running) { lens.step(5); Thread.sleep(5) } }.apply { isDaemon = true },
        Thread {
            val buf = ByteArray(FW * FH * 4)
            var next = System.nanoTime()
            while (running) {
                val t = lens.now()
                val blur = hypot(OPTICS, (lens.posAt(t - lens.videoLatencyMs) - p0(t)) * K).coerceIn(0.0, RMAX - 1.0)
                render(ox(t.toLong()), oy(t.toLong()), blur, buf)
                an.onFrame(buf, FW, FH, FW * 4)
                next += 33_333_333L
                val wait = (next - System.nanoTime()) / 1_000_000
                if (wait > 0) Thread.sleep(wait) else next = System.nanoTime()
            }
        }.apply { isDaemon = true })
    fun start() { threads.forEach { it.start() } }
    fun stop() { running = false; env.scope.cancel() }
    private fun render(ox: Int, oy: Int, blur: Double, out: ByteArray) {
        val r0 = blur.toInt(); val f = (blur - r0).toFloat()
        val a = scene.level(r0); val b = scene.level(r0 + 1)
        val e = spot
        var o = 0
        for (y in 0 until FH) {
            val row = (oy + y) * BW + ox
            for (x in 0 until FW) {
                var v = a[row + x] * (1 - f) + b[row + x] * f
                if (sigma > 0) { rs = rs * 1103515245 + 12345; v += noise[(rs ushr 8) and 0xFFFF] * sigma.toFloat() }
                val c = (if (v < 0f) 0 else if (v > 255f) 255 else v.toInt()).toByte()
                out[o] = c; out[o + 1] = c; out[o + 2] = c; out[o + 3] = -1
                if (e != null) {
                    val dx = (ox + x - e[0]) / e[2]; val dy = (oy + y - e[1]) / e[3]
                    if (dx * dx + dy * dy <= 1f) { out[o] = (v * 0.45f).toInt().coerceIn(0, 255).toByte(); out[o + 1] = (v * 0.7f).toInt().coerceIn(0, 255).toByte(); out[o + 2] = (v * 1.5f).toInt().coerceIn(0, 255).toByte() }
                }
                o += 4
            }
        }
    }
}

internal fun waitFor(maxMs: Long, cond: () -> Boolean): Boolean { val end = System.currentTimeMillis() + maxMs; while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(20) }; return cond() }

/** -Dbmpcc.part=search|track|gone — лише ця частина; -Dbmpcc.trace=1 — щосекунди, що бачить «Слід». */
fun main() {
    fun part(name: String) = (System.getProperty("bmpcc.part") ?: name) == name
    val scene = Scene(7)
    println("сцена готова; кадр ${FW}×$FH, розмиття ${K.toInt()} пікс. на одиницю ходу")
    // A. Тільки пошук: початкове розфокусування й шум кадру
    if (part("search")) println("— А. Пошук по зоні в центрі кадру (реальний час) —")
    if (part("search")) for (sigma in listOf(1.5, 4.0)) for (off in listOf(-0.08, -0.04, 0.04, 0.08)) {
        val rig = Rig(scene, off, sigma, 0.0, 0.0, 20.0); rig.start()
        Thread.sleep(500)
        val ctl = AfCtl(rig.env)
        val t0 = System.currentTimeMillis()
        ctl.start(0.5f, 0.5f)
        val phases = ArrayList<String>()
        val done = waitFor(40_000) { if (phases.lastOrNull() != ctl.phase) phases += ctl.phase; ctl.phase != "search" }
        val sec = (System.currentTimeMillis() - t0) / 1000.0
        Thread.sleep(1500)                                    // дати кільцю доїхати
        val err = abs(rig.lens.current() - rig.p0(rig.lens.now()))
        println("шум ${sigma}, зсув ${"%+.2f".format(off)}: ${ctl.phase}${if (ctl.fail.isEmpty()) "" else "/" + ctl.fail} за ${"%.1f".format(sec)} с, команд ${rig.lens.moves}, залишок розмиття ${"%.1f".format(err * K)} пікс. (${"%.3f".format(err)} ходу)${if (done) "" else " — НЕ ЗАВЕРШИЛОСЬ"}")
        ctl.cancel(); rig.stop(); Thread.sleep(300)
    }
    // Б. Слід: після фокусування предмет їде по кадру й віддаляється (пік фокуса дрейфує)
    if (part("track")) run {
        println("— Б. «Слід»: предмет їде по кадру (амплітуда 120 пікс., період 20 с) і віддаляється (дрейф 0,004 хід/с) —")
        val rig = Rig(scene, 0.04, 2.0, 0.004, 120.0, 20.0); rig.start()
        Thread.sleep(500)
        if (System.getProperty("bmpcc.trace") != null) ua.bmpcc.control.ui.afLog = { println("  ${"%6.2f".format((rig.lens.now() - rig.startMs) / 1000.0)} с   · $it") }
        val ctl = AfCtl(rig.env)
        ctl.changeFollow(true)
        ctl.start(0.5f, 0.5f)
        val okTrack = waitFor(40_000) { ctl.phase == "track" }
        println("слід увімкнувся: $okTrack, фаза ${ctl.phase}")
        if (okTrack) {
            val moves0 = rig.lens.moves
            val t0 = rig.lens.now(); rig.startMs = t0
            val errBlur = ArrayList<Double>(); val errPos = ArrayList<Double>(); var lost = 0
            while (rig.lens.now() - t0 < 45_000) {
                Thread.sleep(250)
                val t = rig.lens.now()
                errBlur += abs(rig.lens.current() - rig.p0(t)) * K
                val st = rig.an.stat
                if (st != null) {
                    val tx = 0.5 - (rig.ox(t) - 160).toDouble() / FW; val ty = 0.5 - (rig.oy(t) - 90).toDouble() / FH
                    errPos += hypot((st.cx - tx) * FW, (st.cy - ty) * FH)
                }
                if (ctl.phase == "lost") lost++
                if (System.getProperty("bmpcc.trace") != null) { val c = rig.an.collect(rig.an.frames - 5, 4)
                    println("  ${"%5.1f".format((t - t0) / 1000.0)} с ${ctl.phase}: похибка ${"%+.1f".format((rig.lens.current() - rig.p0(t)) * K)} пікс., дрібне ${"%.5f".format(c?.e ?: 0.0)}, частка ${"%.3f".format(c?.r ?: 0.0)}, ${if (c?.still == true) "стоїть" else "їде"}, розмір ${"%.3f".format(st?.size ?: 0f)}, команд ${rig.lens.moves - moves0}") }
            }
            errBlur.sort(); errPos.sort()
            println("45 с: розмиття лишку p50 ${"%.1f".format(errBlur[errBlur.size / 2])} p90 ${"%.1f".format(errBlur[errBlur.size * 9 / 10])} макс ${"%.1f".format(errBlur.last())} пікс.; зона від предмета p50 ${"%.1f".format(errPos[errPos.size / 2])} p90 ${"%.1f".format(errPos[errPos.size * 9 / 10])} макс ${"%.1f".format(errPos.last())} пікс.; «загублено» у $lost із ${errPos.size} відліків; команд кільцю ${rig.lens.moves - moves0}; фаза в кінці ${ctl.phase}")
            // ручне керування: зона знімається
            rig.lens.userAt = System.currentTimeMillis() + 1
            val gone = waitFor(3000) { ctl.phase == "idle" }
            println("крутимо фокус руками → зона знята: $gone (фраза: ${rig.env.said.lastOrNull()})")
        }
        ctl.cancel(); rig.stop()
    }
    // В. Порожня стіна: нічого фокусувати — кільце має повернутись
    if (part("gone")) run {
        println("— В. Гладка зона —")
        val rig = Rig(scene, 0.05, 1.5, 0.0, 0.0, 20.0); rig.start()
        Thread.sleep(500)
        val ctl = AfCtl(rig.env)
        // зона в куті сцени без текстури не буде; перевіримо «немає сигналу»: зупиняємо кадри
        rig.running = false; Thread.sleep(200)
        val t0 = System.currentTimeMillis()
        ctl.start(0.5f, 0.5f)
        waitFor(15_000) { ctl.phase == "fail" }
        println("кадри зникли: фаза ${ctl.phase}/${ctl.fail} за ${(System.currentTimeMillis() - t0) / 1000.0} с; повідомлення: ${rig.env.said.lastOrNull()}")
        ctl.cancel(); rig.env.scope.cancel()
    }
    System.exit(0)
}
