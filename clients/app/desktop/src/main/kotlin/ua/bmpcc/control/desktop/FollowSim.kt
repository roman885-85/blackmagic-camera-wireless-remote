package ua.bmpcc.control.desktop

import ua.bmpcc.control.core.AxisSpec
import ua.bmpcc.control.core.Follower
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.system.exitProcess

// Стеження головою за об’єктом (core/Follow.kt) — сам розрахунок, в уявному часі, без екрана й мережі: людина ходить залою, голова —
// модель із неточними швидкостями, «мертвим» часом, люфтом і вибігом (ті самі числа й той самий розкид, що в tools/motion/head.h), картинка
// запізнюється й шумить, команди губляться. Увесь ланцюг із картинкою й мостом — FollowChain.kt.
//   ./gradlew followSim [-Ponly=частина назви] [-Ptrace=папка для CSV]

/** Вісь голови «насправді». */
internal class TrueAxis(spec: AxisSpec, private val tilt: Boolean, private val rnd: Random, private val rough: Boolean = true) {
    private fun uni(a: Double, b: Double) = (a + (b - a) * rnd.nextDouble()).toFloat()
    private val v = Array(2) { d -> FloatArray(8) { i -> spec.v[d][i] * (1 + if (rough) (if (i < 2) uni(-0.10, 0.10) else uni(-0.06, 0.06)) else 0f) } }
    private val dead = spec.dead; private val run = spec.run
    private val slack = if (tilt) 0.03f else 0.125f; private val slow = if (tilt) 1 else 3
    var cam = 0f; private set
    var k = 0; private set
    private var gear = 0f; private var roll = 0f; private var wait = 0f; private var f = 1f; private var sl = slack; private var stuck = false
    private var sag = 0f
    fun cmd(n: Int) {
        if (n == k) return
        val now = if (n * k > 0) abs(n) else 0; val s = if (k > 0) 1 else -1; val d = if (k < 0) 1 else 0
        if (k != 0 && now < abs(k)) roll += s * (run[d][abs(k) - 1] - if (now > 0) run[d][now - 1] else 0f)
        if (k != 0 && now == 0 && abs(k) > slow) { cam += gear; gear = 0f }
        sag = if (tilt && k != 0 && n == 0) s * 0.45f * (if (rough) uni(0.7, 1.3) else 1f) else 0f
        if (n != 0) {
            stuck = rough && tilt && n == -1 && rnd.nextFloat() < 0.3f                          // найповільніша вниз іноді не рушає
            val w = dead[if (n < 0) 1 else 0][abs(n) - 1] * (if (rough) uni(0.6, 1.5) else 1f)
            if (k == 0 || n * k < 0) { wait = w; f = if (rough) 1 + (if (abs(n) <= 2) uni(-0.10, 0.10) else uni(-0.06, 0.06)) else 1f; sl = slack * (if (rough) uni(0.6, 1.2) else 1f) } else wait = min(wait, w)
        }
        k = n
    }
    fun step(dt: Float, other: Boolean) {
        var left = dt; if (k != 0 && wait > 0) { val u = min(left, wait); wait -= u; left -= u }
        val d = if (k != 0 && !stuck) (if (k > 0) 1 else -1) * f * v[if (k < 0) 1 else 0][abs(k) - 1] * left else 0f
        val r = roll * dt / 0.25f; roll -= r
        if (k == 0 && sag != 0f) { val u = sag * dt / 0.4f; if (other) cam += u; sag -= u }
        if (d != 0f) { gear += d; if (gear > sl) { cam += gear - sl; gear = sl } else if (gear < -sl) { cam += gear + sl; gear = -sl } }
        cam += r
    }
}

private class Net(val loss: Double, val lo: Double, val hi: Double)
private val GOOD = Net(0.0, 0.005, 0.05); private val BAD = Net(0.33, 0.01, 0.26)

/** Що відбувається: де об’єкт (°, пан і нахил) на мить t; чи видно його; скільки триває. */
private class FollowCase(val name: String, val secs: Double, val mm: Double = 37.0, val net: Net = GOOD, val lag: Double = 0.10, val pace: Int = 1, val noise: Double = 0.0015, val fps: Double = 30.0,
                    val known: Boolean = true, val end: Double = 1e9, val alien: Boolean = false, val place: Float? = null, val back: Boolean = false, val set: (Follower) -> Unit = {}, val act: (Double, Follower) -> Unit = { _, _ -> }, val pass: (Result) -> List<String> = { emptyList() }, val seen: (Double) -> Boolean = { true }, val at: (Double) -> Pair<Double, Double>)

private class Result {
    var maxX = 0.0; var rmsX = 0.0; var maxY = 0.0; var out = 0.0; var changes = 0; var starts = 0; var turns = 0; var lastOff = 0.0; var over = 0.0; var way = 0.0; var err: String? = null
    /** Коли голова востаннє рухалася, с. */
    var quiet = 0.0
    var jerk = 0.0
    /** Де врешті об’єкт у кадрі, де голова; найдалі від початку по кожній осі. */
    var cx = 0.0; var cy = 0.0; var pan = 0.0; var tilt = 0.0; var farP = 0.0; var farT = 0.0
}

/** Людина йде: з місця [a] в [b] (°) починаючи з [t0], швидкість [v] °/с, розгін і гальмо — пів секунди. */
private fun walk(t: Double, t0: Double, a: Double, b: Double, v: Double): Double {
    if (t <= t0) return a
    val way = abs(b - a); val s = if (b > a) 1 else -1; val r = 0.5; val x = t - t0; val dr = v * r / 2
    val even = max(0.0, (way - 2 * dr) / v)
    val d = when { x < r -> v * x * x / (2 * r); x < r + even -> dr + v * (x - r); x < 2 * r + even -> { val u = 2 * r + even - x; way - v * u * u / (2 * r) }; else -> way }
    return a + s * min(way, d)
}
/** Доповідач на місці: хитається й нахиляється — кілька повільних коливань. */
private fun sway(t: Double, a: Double) = a * (0.6 * sin(2 * PI * t / 5.3) + 0.4 * sin(2 * PI * t / 2.1 + 1))

private fun play(s: FollowCase, seed: Long, csv: java.io.PrintWriter?): Result {
    val rnd = Random(seed); val pan = TrueAxis(AxisSpec.PAN, false, rnd); val tilt = TrueAxis(AxisSpec.TILT, true, rnd)
    val scale = 256 * s.mm / 18.96; val width = 2 * atan(128 / scale) * 180 / PI; val aspect = 16.0 / 9
    val c = Follower(AxisSpec.PAN, AxisSpec.TILT); c.style = s.pace; s.set(c); c.lens(if (s.known) scale.toFloat() else 0f, aspect.toFloat())
    val r = Result(); val dt = 0.005; var t = 0.0; var nextShot = 0.0; var nextTick = 0.02
    val frames = ArrayDeque<Triple<Double, Double, Pair<Float, Float>?>>()          // коли прийде, коли знято, де видно
    val pkts = ArrayList<Triple<Double, Int, Pair<Int, Int>>>(); var seq = 0; var got = -1; var heardAt = -9.0; var cmd = 0 to 0
    val radio = ArrayDeque<Pair<Double, Pair<Int, Int>>>(); var lastSeen = -9.0
    var n = 0; var sum = 0.0; var was = 0 to 0; var lastV = 0.0; var peak = 0.0
    val first = s.at(0.0); fun place(o: Double, cam: Double) = 0.5 + tan((o - cam) * PI / 180) * scale / 256
    var aimed = false; var home = false
    while (t < s.secs) {
        val o = s.at(t); val e = o.first - first.first - pan.cam; val ey = o.second - first.second - tilt.cam
        if (t >= nextShot) {
            nextShot += 1 / s.fps
            val cx = place(o.first - first.first, if (s.alien) 0.0 else min(pan.cam.toDouble(), s.end)) + rnd.nextGaussian() * s.noise; val cy = 0.4 - tan((o.second - first.second - tilt.cam) * PI / 180) * scale / 256 * aspect + rnd.nextGaussian() * s.noise * aspect
            frames.addLast(Triple(t + s.lag + rnd.nextDouble() * 0.012, t, if (s.seen(t) && cx in 0.02..0.98 && cy in 0.02..0.98) cx.toFloat() to cy.toFloat() else null))
        }
        while (frames.isNotEmpty() && frames.first().first <= t) {
            val f = frames.removeFirst(); val p = f.third
            if (p != null) { if (!aimed) { c.aim(s.place ?: p.first, p.second); aimed = true }; if (home) { home = false; c.lost() }; c.see(t - 0.10, p.first, p.second); lastSeen = t } else if (!home) c.lost()
        }
        if (t >= nextTick) {
            nextTick += 0.04 + rnd.nextDouble() * 0.004
            s.act(t, c); if (s.back && aimed && t - lastSeen > 3) { if (!home) { home = true; c.lost() }; c.home(t, -c.pan.way, -c.tilt.way) }          // як HeadFollow.lead(), коли картинка не допомагає
            c.tick(t, (s.net.lo + s.net.hi) / 2 + 0.05, true); r.err = r.err ?: c.stuck
            seq++; if (rnd.nextDouble() >= s.net.loss) pkts.add(Triple(t + s.net.lo + (s.net.hi - s.net.lo) * rnd.nextDouble(), seq, c.pan.step to c.tilt.step))
        }
        val i = pkts.iterator(); while (i.hasNext()) { val p = i.next(); if (p.first <= t) { i.remove(); if (p.second > got) { got = p.second; heardAt = t; cmd = p.third } } }
        val now = if (t - heardAt > 0.4) 0 to 0 else cmd                          // «мертва рука» моста
        if (radio.isEmpty() || radio.last().second != now) radio.addLast(t + 0.05 to now)
        while (radio.size > 1 && radio[1].first <= t) radio.removeFirst()
        if (radio.first().first <= t) { val (p, q) = radio.first().second; pan.cmd(p); tilt.cmd(q) }
        val before = pan.cam; pan.step(dt.toFloat(), tilt.k != 0); tilt.step(dt.toFloat(), pan.k != 0)
        val k = pan.k to tilt.k
        if (k != was) { r.changes++; if (was.first == 0 && k.first != 0 || was.second == 0 && k.second != 0) r.starts++; if (was.first * k.first < 0 || was.second * k.second < 0) r.turns++; was = k }
        if (k != 0 to 0) r.quiet = t
        val vel = (pan.cam - before) / dt; r.jerk = max(r.jerk, abs(vel - lastV)); lastV = vel; r.way += abs(pan.cam - before)
        val q = e / width; r.maxX = max(r.maxX, abs(q)); sum += q * q; r.maxY = max(r.maxY, abs(ey) / (width / aspect)); if (abs(q) > 0.15) r.out += dt; n++; peak = max(peak, abs(q)); r.lastOff = q
        r.cx = place(o.first - first.first, pan.cam.toDouble()); r.cy = 0.4 - tan(ey * PI / 180) * scale / 256 * aspect; r.pan = pan.cam.toDouble(); r.tilt = tilt.cam.toDouble(); r.farP = max(r.farP, abs(r.pan)); r.farT = max(r.farT, abs(r.tilt))
        if (csv != null && n % 8 == 0) csv.println("%.3f,%.3f,%.3f,%.3f,%d,%.3f,%.3f,%.3f,%d,%.3f".format(java.util.Locale.ROOT, t, o.first - first.first, pan.cam, e, pan.k, c.pan.speed, o.second - first.second, tilt.cam, tilt.k, c.pan.error))
        t += dt
    }
    r.rmsX = sqrt(sum / n); return r
}

fun main() {
    val only = System.getProperty("bmpcc.only"); val out = System.getProperty("bmpcc.trace")?.let { java.io.File(it).also { d -> d.mkdirs() } }; var bad = 0
    fun need(vararg c: Pair<Boolean, String>) = c.filter { !it.first }.map { it.second }
    val calm = { r: Result -> need((r.starts == 0) to "рушала, хоч людина на місці") }
    val steady = { m: Double, last: Double -> { r: Result -> need((r.maxX <= m) to "відійшов далі %.0f %%".format(m * 100), (abs(r.lastOff) <= last) to "зрештою не на місці", (r.err == null) to "зупинилась: ${r.err}") } }
    // Межі: голова рушає через ~0,6 с після людини (побачити, дочекатися мотора) — за цей час людина встигає відійти; потім — зона спокою
    val scenes = listOf(
        FollowCase("стоїть", 60.0, pass = calm) { sway(it, 0.0) to 0.0 },
        FollowCase("стоїть, 100 мм", 60.0, mm = 100.0, pass = calm) { sway(it, 0.0) to 0.0 },
        FollowCase("говорить: хитається ±1°", 60.0, pass = calm) { sway(it, 1.0) to sway(it + 3, 0.4) },
        FollowCase("переступив на 4°", 12.0, pass = steady(0.13, 0.065)) { walk(it, 2.0, 0.0, 4.0, 3.0) to 0.0 },
        FollowCase("іде 5,7°/с, став", 14.0, pass = steady(0.20, 0.065)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("іде 1,5°/с", 20.0, pass = steady(0.10, 0.065)) { walk(it, 2.0, 0.0, 22.0, 1.5) to 0.0 },
        FollowCase("іде 4,5°/с (між ступенями)", 16.0, pass = steady(0.16, 0.065)) { walk(it, 2.0, 0.0, 45.0, 4.5) to 0.0 },
        FollowCase("біжить 12°/с", 12.0, pass = steady(0.36, 0.065)) { walk(it, 2.0, 0.0, 60.0, 12.0) to 0.0 },
        FollowCase("ходить туди-сюди ±8°", 60.0, pass = steady(0.18, 0.18)) { 8 * sin(2 * PI * it / 12) to 0.0 },
        FollowCase("ходить туди-сюди ±15°", 60.0, pass = steady(0.18, 0.18)) { 15 * sin(2 * PI * it / 16) to 0.0 },
        FollowCase("іде й спускається", 14.0, pass = steady(0.18, 0.065)) { walk(it, 2.0, 0.0, 30.0, 5.0) to walk(it, 3.0, 0.0, -8.0, 1.6) },
        FollowCase("100 мм: іде 2,5°/с", 14.0, mm = 100.0, pass = steady(0.25, 0.065)) { walk(it, 2.0, 0.0, 18.0, 2.5) to 0.0 },
        FollowCase("100 мм: іде 5,7°/с", 14.0, mm = 100.0, pass = steady(0.42, 0.065)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("20 мм: іде 5,7°/с", 14.0, mm = 20.0, pass = steady(0.12, 0.065)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("сховався на 1,5 с", 16.0, pass = steady(0.32, 0.065), seen = { it !in 4.0..5.5 }) { walk(it, 2.0, 0.0, 30.0, 4.0) to 0.0 },
        FollowCase("зв’язок губить третину: іде", 14.0, net = BAD, pass = steady(0.22, 0.065)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("зв’язок губить третину: стоїть", 40.0, net = BAD, pass = calm) { sway(it, 0.8) to 0.0 },
        FollowCase("картинка пізніше на 80 мс", 14.0, lag = 0.18, pass = steady(0.21, 0.065)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("картинка раніше на 60 мс", 14.0, lag = 0.04, pass = steady(0.18, 0.065)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("кадрів 8 на с", 14.0, fps = 8.0, pass = steady(0.20, 0.065)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("шумна рамка", 40.0, noise = 0.006, pass = calm) { 0.0 to 0.0 },
        FollowCase("шумна рамка: іде", 14.0, noise = 0.006, pass = steady(0.20, 0.065)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("об’єктив невідомий, 37: іде", 16.0, known = false, pass = steady(0.22, 0.07)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("об’єктив невідомий, 100: іде", 16.0, mm = 100.0, known = false, pass = steady(0.42, 0.07)) { walk(it, 2.0, 0.0, 26.0, 3.0) to 0.0 },
        FollowCase("об’єктив невідомий, 20: іде", 16.0, mm = 20.0, known = false, pass = steady(0.20, 0.07)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("об’єктив невідомий: стоїть", 40.0, known = false, pass = calm) { sway(it, 0.8) to 0.0 },
        FollowCase("спокійно: іде", 16.0, pace = 0, pass = steady(0.23, 0.095)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("спокійно: переступає ±1,5°", 40.0, pace = 0, pass = calm) { sway(it, 1.5) to 0.0 },
        FollowCase("швидко: іде", 14.0, pace = 2, pass = steady(0.16, 0.04)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("швидко: туди-сюди ±8°", 40.0, pace = 2, pass = steady(0.16, 0.16)) { 8 * sin(2 * PI * it / 9) to 0.0 },
        FollowCase("поставити в центр (був збоку)", 12.0, place = 0.22f, pass = { r -> need((abs(r.lastOff + 0.28) < 0.065) to "не на місці", (r.turns == 0) to "проскочила", (r.err == null) to "зупинилась") }) { 0.0 to 0.0 },
        // налаштування стеження (25.12): вільна зона, місце в кадрі, межі, напрямки, повернення на початок
        FollowCase("вільна зона 12 %: ходить ±2,3°", 60.0, set = { it.free = 1 }, pass = calm) { sway(it, 2.3) to sway(it + 3, 1.0) },
        FollowCase("вільна зона 20 %: ходить ±4°", 60.0, set = { it.free = 2 }, pass = calm) { sway(it, 4.0) to sway(it + 3, 1.5) },
        FollowCase("вільна зона 12 %: ходить ширше, ±2,5°", 60.0, set = { it.free = 1 }, pass = { r -> need((r.starts <= 2) to "їздить за ним туди-сюди") }) { sway(it, 2.5) to 0.0 },
        FollowCase("вільна зона 20 %: ходить ширше, ±4,2°", 60.0, set = { it.free = 2 }, pass = { r -> need((r.starts <= 2) to "їздить за ним туди-сюди") }) { sway(it, 4.2) to 0.0 },
        FollowCase("вільна зона 20 %: перейшов і ходить там", 60.0, set = { it.free = 2 }, pass = { r -> need((r.quiet < 16) to "їздить за ним туди-сюди", (abs(r.lastOff) < 0.24) to "не на місці") }) { walk(it, 2.0, 0.0, 15.0, 3.0) + (if (it > 6) sway(it - 6, 3.5) else 0.0) to 0.0 },
        FollowCase("вільна зона 12 %: повільно спускається", 20.0, set = { it.free = 1 }, pass = { r -> need((r.maxY < 0.3) to "випустила вниз", (abs(r.cy - 0.4) < 0.19) to "зрештою не в зоні") }) { 0.0 to walk(it, 2.0, 0.0, -8.0, 0.8) },
        FollowCase("вільна зона 12 %: іде", 16.0, set = { it.free = 1 }, pass = steady(0.28, 0.065)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("вільна зона 20 %: іде", 16.0, set = { it.free = 2 }, pass = steady(0.36, 0.065)) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("вільна зона 20 %: став у зоні", 16.0, set = { it.free = 2 }, pass = calm) { walk(it, 2.0, 0.0, 4.5, 1.5) to 0.0 },
        FollowCase("вільна зона 20 %: поставити на місце", 14.0, place = 0.36f, set = { it.free = 2 }, pass = { r -> need((abs(r.cx - 0.36) < 0.05) to "не на місці", (r.turns == 0) to "проскочила") }) { 0.0 to 0.0 },
        FollowCase("мітку перетягли: стоїть", 14.0, act = { t, c -> if (t in 5.0..5.05) c.aim(0.33f, 0.55f) }, pass = { r -> need((abs(r.cx - 0.33) < 0.045) to "не на місці вбік", (abs(r.cy - 0.55) < 0.08) to "не на місці вниз", (r.turns == 0) to "проскочила") }) { 0.0 to 0.0 },
        FollowCase("мітку перетягли: іде", 16.0, act = { t, c -> if (t in 4.0..4.05) c.aim(0.33f, 0.4f) }, pass = { r -> need((abs(r.cx - 0.33) < 0.065) to "не на місці", (r.maxX < 0.34) to "випустила") }) { walk(it, 2.0, 0.0, 40.0, 5.7) to 0.0 },
        FollowCase("мітку перетягли, зона 20 %", 14.0, set = { it.free = 2 }, act = { t, c -> if (t in 5.0..5.05) c.aim(0.40f, 0.4f) }, pass = { r -> need((abs(r.cx - 0.40) < 0.05) to "не на місці", (r.turns == 0) to "проскочила") }) { 0.0 to 0.0 },
        FollowCase("межа ±15°: пішла на 40° й вернулась", 34.0, set = { it.range(0f, 0f, 15f, 15f) }, pass = { r -> need((r.farP < 18.5) to "за межею", (r.farP > 13) to "не дійшла до межі", (abs(r.lastOff) < 0.065) to "далі не повела", (r.err == null) to "зупинилась") }) { (if (it < 15) walk(it, 2.0, 0.0, 40.0, 5.7) else walk(it, 15.0, 40.0, 8.0, 5.7)) to 0.0 },
        FollowCase("межа ±15°: ходить за нею", 30.0, set = { it.range(0f, 0f, 15f, 15f) }, pass = { r -> need((r.farP < 18.5) to "за межею", (r.starts <= 3) to "сіпається на межі") }) { walk(it, 2.0, 0.0, 21.0, 5.7) + (if (it > 8) 2.0 * sin(2 * PI * (it - 8) / 6) else 0.0) to 0.0 },
        FollowCase("лише вгору-вниз", 14.0, set = { it.across = false }, pass = { r -> need((r.farP < 0.2) to "повертала вбік", (abs(r.cy - 0.4) < 0.11) to "не на місці вниз") }) { walk(it, 2.0, 0.0, 8.0, 3.0) to walk(it, 3.0, 0.0, -6.0, 1.6) },
        FollowCase("лише вбік", 14.0, set = { it.vertical = false }, pass = { r -> need((r.farT < 0.2) to "нахиляла", (abs(r.lastOff) < 0.065) to "не на місці") }) { walk(it, 2.0, 0.0, 20.0, 4.0) to walk(it, 3.0, 0.0, -4.0, 1.6) },
        FollowCase("зникла: назад на початок", 30.0, back = true, pass = { r -> need((abs(r.pan) < 6.5) to "не вернулась вбік", (abs(r.tilt) < 2.2) to "не вернулась нахилом", (r.quiet < 26) to "не стала", (r.err == null) to "зупинилась") }, seen = { it < 8.0 }) { walk(it, 2.0, 0.0, 25.0, 5.0) to walk(it, 2.0, 0.0, -6.0, 1.6) },
        FollowCase("зникла й вийшла з початку", 34.0, back = true, pass = { r -> need((abs(r.lastOff) < 0.065) to "не на місці", (r.err == null) to "зупинилась") }, seen = { it !in 8.0..20.0 }) { (if (it < 12) walk(it, 2.0, 0.0, 25.0, 5.0) else walk(it, 21.0, 3.0, 12.0, 3.0)) to 0.0 },
        FollowCase("голова вперлася в край", 30.0, end = 12.0, pass = { r -> need((r.err != null) to "не зупинилась", (r.quiet < 14) to "їхала занадто довго") }) { walk(it, 2.0, 0.0, 25.0, 5.7) to 0.0 },
        FollowCase("відео з іншої камери", 30.0, alien = true, pass = { r -> need((r.err != null) to "не зупинилась", (r.quiet < 14) to "їхала занадто довго") }) { walk(it, 2.0, 0.0, 7.0, 5.7) to 0.0 },
    )
    println("%-34s %8s %8s %8s %7s %6s %6s %6s %7s  %s".format("сцена (найгірше з 12)", "відхил", "сер.", "верт.", "зміни/хв", "пуски", "розв.", ">15 %", "спокій", ""))
    for (s in scenes) {
        if (only != null && only !in s.name) continue
        val all = (1L..12L).map { seed -> val w = if (out != null && seed == 1L) java.io.File(out, s.name.replace(Regex("[^\\p{L}\\d]+"), "_") + ".csv").printWriter().also { it.println("t,obj,cam,err,k,vel,objy,camy,ky,e") } else null; play(s, seed, w).also { w?.close() } }
        val fails = all.flatMap(s.pass).groupingBy { it }.eachCount()
        if (fails.isNotEmpty()) bad++
        println("%-34s %7.1f%% %7.1f%% %7.1f%% %8.0f %6d %6d %5.1f с %5.1f с  %s".format(s.name, all.maxOf { it.maxX } * 100, all.map { it.rmsX }.average() * 100, all.maxOf { it.maxY } * 100, all.map { it.changes }.average() * 60 / s.secs,
            all.maxOf { it.starts }, all.maxOf { it.turns }, all.maxOf { it.out }, all.maxOf { it.quiet }, if (fails.isEmpty()) "ok" else "НЕ ТАК: " + fails.entries.joinToString { "${it.key} (${it.value})" }))
    }
    println(if (bad == 0) "Усе гаразд." else "Не так: $bad")
    exitProcess(if (bad == 0) 0 else 1)
}
