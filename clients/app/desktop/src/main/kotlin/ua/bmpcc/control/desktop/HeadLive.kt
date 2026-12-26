// СПРАВЖНЯ голова й СПРАВЖНЯ камера, без вікна: той самий AppState, що у програмі, — захоплення, розбір кадру, стеження, програми.
// Рухає справжню голову: лише в порожній залі, коли програму закрито (карта захоплення — в одних руках), і з обмеженням часу ззовні.
//   java -cp … ua.bmpcc.control.desktop.HeadLiveKt 192.168.1.50 dl:p01234567:1 "keep:1;tap:0.17,0.4;wait:20;off" /папка
//   -Dbmpcc.gain=6 — підсилити картинку для розбору (темний зал) · -Dbmpcc.every=3 — у rec лише кожен третій кадр
//   -Dbmpcc.prefs=файл.json — налаштування програми (рядки); -Dbmpcc.most=16 — далі від початку (°) не пускаємо
// -Dbmpcc.face=портрет.jpg — вписати в живу картинку людину (голова, міст, камера й затримки — справжні, несправжня лише вона):
//   man:пан,нахил[,обличчя °] — стала тут (° від середини теперішнього кадру) · walk:пан,с[,нахил] — пішла на стільки ° · turned:0|1 · manaway · tapman — натиснути на неї
// Кроки: tap:x,y (натиснути на об’єкт) · box:x0,y0,x1,y1 · keep:0|1|2 · place:x,y · pull:x,y (перетягти мітку) · who:0|1|2 · free:0|1|2 · limit:0…3 · gone:0|1 · style:0|1|2 · axes:0|1|2 · wait:с · aim:x,y (тримати в іншому місці кадру)
//   · drift:dx,dy,с (це місце поволі зсувається — голова має їхати, як за людиною) · joy:пан,нахил,с (ручка) · off · mark:назва
//   · drive:ступінь_пан,ступінь_нахил,с (рівно ця ступінь, як веде стеження) · rec:назва … rec: (кадри вікна — яскравість — у файл, для розбору)
//   · bank:n · here (точка тут — як кнопкою) · points:bank,dpan/dtilt/speed,… (записати точки від поточного місця) · run:bank[,с] (повтор увімкнено — стільки секунд) · clear:bank
package ua.bmpcc.control.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.Discovery
import ua.bmpcc.control.core.Json
import ua.bmpcc.control.core.num
import ua.bmpcc.control.core.obj
import ua.bmpcc.control.core.str
import ua.bmpcc.control.ui.AppState
import ua.bmpcc.control.ui.FollowPhase
import ua.bmpcc.control.ui.HeadPics
import ua.bmpcc.control.ui.VideoHost
import ua.bmpcc.control.ui.followLog
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.system.exitProcess

/** Кадри вікна в один файл: яскравість w×h підряд; поруч .csv — коли прийшов кожен (System.nanoTime). */
private class FrameTape(f: File) {
    private val raw = java.io.BufferedOutputStream(java.io.FileOutputStream(File(f.path + ".y8")), 1 shl 22); private val idx = File(f.path + ".csv").printWriter(); private var n = 0; private var y = ByteArray(0)
    private val every = (System.getProperty("bmpcc.every") ?: "1").toInt(); private var k = 0          // записувати кожен такий кадр
    @Synchronized fun add(b: ByteArray, w: Int, h: Int) {
        if (k++ % every != 0) return
        val t = System.nanoTime(); if (y.size != w * h) y = ByteArray(w * h)
        var o = 0; for (i in 0 until w * h) { y[i] = (((b[o + 2].toInt() and 255) * 77 + (b[o + 1].toInt() and 255) * 150 + (b[o].toInt() and 255) * 29) shr 8).toByte(); o += 4 }
        raw.write(y, 0, w * h); idx.println("$n,$w,$h,$t"); n++
    }
    @Synchronized fun close() { raw.close(); idx.close(); println("    записано кадрів: $n") }
}

/**
 * Людина, вписана в живу картинку. Куди дивиться камера, міряємо самі — за зсувом зали на зменшеному кадрі, не питаючи ні моста, ні стеження:
 * тож людина стоїть у залі, хоч би що думала програма. Напрямки — у градусах від того, куди камера дивилась на початку.
 */
private class LiveMan(private val file: File, mm: Double) {
    private val half = 18.96 / 2 / mm; private val deg = Math.PI / 180; private var fig: FcFigure? = null
    @Volatile private var way = DoubleArray(5); @Volatile private var from = 0L          // пан0, нахил0, пан1, нахил1, с
    @Volatile var here = false; @Volatile var turned = false
    @Volatile var pan = 0.0; private set
    @Volatile var tilt = 0.0; private set
    @Volatile var x = -1.0; private set
    @Volatile var y = -1.0; private set
    private fun at(t: Long): Pair<Double, Double> { val w = way; val k = if (w[4] <= 0) 1.0 else ((t - from) / 1e9 / w[4]).coerceIn(0.0, 1.0); val s = k * k * (3 - 2 * k); return w[0] + (w[2] - w[0]) * s to w[1] + (w[3] - w[1]) * s }
    fun stand(dp: Double, dt: Double, face: Double?) { if (face != null || fig == null) fig = FcFigure(file, face ?: 1.6); way = doubleArrayOf(0.0, 0.0, pan + dp, tilt + dt, 0.0); here = true }
    fun walk(dp: Double, sec: Double, dt: Double) { val (p, t) = at(System.nanoTime()); from = System.nanoTime(); way = doubleArrayOf(p, t, p + dp, t + dt, sec) }
    private val sw = 160; private val sh = 90; private var key: FloatArray? = null; private var kx = 0.0; private var ky = 0.0; private var lx = 0; private var ly = 0
    private val noise = java.util.Random(5).let { r -> ByteArray(1 shl 16) { (r.nextGaussian() * 9).toInt().coerceIn(-60, 60).toByte() } }; private val rnd = java.util.Random(6)
    private fun small(b: ByteArray, w: Int, h: Int): FloatArray { val o = FloatArray(sw * sh); val q = w / sw; val n = 1f / (q * q)
        for (j in 0 until sh) for (i in 0 until sw) { var s = 0; for (v in 0 until q) { var p = ((j * q + v) * w + i * q) * 4; repeat(q) { s += (b[p].toInt() and 255) + 2 * (b[p + 1].toInt() and 255) + (b[p + 2].toInt() and 255); p += 4 } }; o[j * sw + i] = s * 0.25f * n }
        // уночі рядки й стовпці матриці мають свій сталий узор: без цього міра «бачить», що по вертикалі нічого не рушило (25.12.2026, запис set1)
        val r = FloatArray(sh); val c = FloatArray(sw); var m = 0f; for (j in 0 until sh) for (i in 0 until sw) { val v = o[j * sw + i]; r[j] += v / sw; c[i] += v / sh; m += v / (sw * sh) }
        for (j in 0 until sh) for (i in 0 until sw) o[j * sw + i] += m - r[j] - c[i]
        return o }
    /** Наскільки кадр [a] відрізняється від опорного, якщо зсунути на ([dx], [dy]). */
    private fun diff(k: FloatArray, a: FloatArray, dx: Int, dy: Int): Double { var s = 0.0; var n = 0
        for (j in maxOf(0, -dy) until minOf(sh, sh - dy)) { var p = j * sw + maxOf(0, -dx); var q = (j + dy) * sw + maxOf(0, -dx) + dx; for (i in maxOf(0, -dx) until minOf(sw, sw - dx)) { val d = k[p++] - a[q++]; s += d * d; n++ } }
        return s / n }
    fun paint(b: ByteArray, bytes: Int) {
        val w = Math.round(Math.sqrt(bytes / 4.0 * 16 / 9)).toInt(); val h = bytes / 4 / w; val a = small(b, w, h); val k = key
        if (k == null) key = a else {
            var best = Double.MAX_VALUE; var bx = lx; var by = ly
            for (dy in ly - 5..ly + 5) for (dx in lx - 8..lx + 8) { if (Math.abs(dx) > 110 || Math.abs(dy) > 60) continue; val d = diff(k, a, dx, dy); if (d < best) { best = d; bx = dx; by = dy } }
            fun top(l: Double, c: Double, r: Double) = (l - 2 * c + r).let { if (it <= 1e-9) 0.0 else ((l - r) / 2 / it).coerceIn(-0.5, 0.5) }
            val fx = bx + top(diff(k, a, bx - 1, by), best, diff(k, a, bx + 1, by)); val fy = by + top(diff(k, a, bx, by - 1), best, diff(k, a, bx, by + 1))
            lx = bx; ly = by; val ppd = sw / 2 / half * deg; pan = (kx - fx) / ppd; tilt = (ky + fy) / ppd          // камера вправо — зала вліво; вгору — зала вниз
            if (Math.abs(fx) > 45 || Math.abs(fy) > 22) { key = a; kx -= fx; ky += fy; lx = 0; ly = 0 }
        }
        val f = fig; if (!here || f == null) { x = -1.0; y = -1.0; return }
        val (p, t) = at(System.nanoTime() - 100_000_000L); val u = 0.5 + Math.tan((p - pan) * deg) / half / 2; val v = 0.5 - Math.tan((t - tilt) * deg) / half / 2 * w / h
        x = u; y = v; if (Math.abs(u - 0.5) > 1.2 || Math.abs(v - 0.5) > 2.5) return
        val ppd = w / 2 / half * deg; f.draw(b, u * w, v * h, ppd, turned, w, h)
        val x0 = ((u * w - 2.6 * f.faceDeg * ppd).toInt()).coerceIn(0, w); val x1 = ((u * w + 2.6 * f.faceDeg * ppd).toInt()).coerceIn(0, w); val y0 = ((v * h - 1.6 * f.faceDeg * ppd).toInt()).coerceIn(0, h)
        for (j in y0 until h) { var g = rnd.nextInt(); var o = (j * w + x0) * 4; for (i in x0 until x1) { val n = noise[g and 0xFFFF]; g += 7; for (c in 0..2) b[o + c] = ((b[o + c].toInt() and 255) + n).coerceIn(0, 255).toByte(); o += 4 } }
    }
}

/** Середній колір кадрів вікна з часом: коли зміну параметра стало видно на картинці. */
private class Look {
    class S(val t: Long, val c: FloatArray)
    private val all = ArrayDeque<S>()
    fun add(p: ByteArray, w: Int, h: Int) {
        val t = System.nanoTime(); val c = FloatArray(3); var n = 0; var y = 2
        while (y < h) { var o = (y * w + 2) * 4; val e = (y + 1) * w * 4; while (o < e) { for (k in 0..2) c[k] += (p[o + k].toInt() and 255).toFloat(); n++; o += 28 }; y += 5 }
        for (k in 0..2) c[k] = c[k] / n
        synchronized(all) { all.addLast(S(t, c)); while (all.size > 2000) all.removeFirst() }
    }
    fun from(t: Long) = synchronized(all) { all.filter { it.t >= t } }
    /** Повзунок рушив у мить [t], останнє значення — у мить [last]: за скільки секунд після останнього картинка стала остаточною (до 5 %). */
    fun settled(t: Long, last: Long): Pair<Float, Float>? {
        val was = from(t - 1_000_000_000L).filter { it.t < t }; val now = from(t); if (was.size < 5 || now.size < 20) return null
        fun mean(l: List<S>) = FloatArray(3) { k -> l.map { it.c[k] }.average().toFloat() }
        val a = mean(was); val b = mean(now.takeLast(20)); val d = FloatArray(3) { b[it] - a[it] }; val len = d.map { it * it }.sum(); if (len < 0.36f) return null
        val i = now.indexOfLast { s -> kotlin.math.abs((0..2).map { (s.c[it] - a[it]) * d[it] }.sum() / len - 1f) > 0.05f } + 1
        return ((now.getOrNull(i) ?: return null).t - last) / 1e9f to kotlin.math.sqrt(len)
    }
    /** Коли картинка пройшла [part] усієї зміни після миті [t], с; null — зміни на картинці не видно. */
    fun change(t: Long, part: Float): Pair<Float, Float>? {
        val was = from(t - 1_000_000_000L).filter { it.t < t }; val now = from(t); if (was.size < 5 || now.size < 20) return null
        fun mean(l: List<S>) = FloatArray(3) { k -> l.map { it.c[k] }.average().toFloat() }
        val a = mean(was); val b = mean(now.takeLast(12)); val d = FloatArray(3) { b[it] - a[it] }; val len = d.map { it * it }.sum(); if (len < 0.36f) return null
        fun k(s: S) = (0..2).map { (s.c[it] - a[it]) * d[it] }.sum() / len
        val i = now.indices.firstOrNull { i -> (i until minOf(i + 4, now.size)).all { k(now[it]) >= part } } ?: return null
        return ((now[i].t - t) / 1e9f) to kotlin.math.sqrt(len)
    }
}

fun main(args: Array<String>) {
    if (args.size < 4) { println("міст пристрій \"кроки\" тека"); exitProcess(2) }
    val host = args[0]; val dev = args[1]; val steps = args[2].split(';').filter { it.isNotBlank() }; val out = File(args[3]).also { it.mkdirs() }
    val most = (System.getProperty("bmpcc.most") ?: "16").toDouble()
    Discovery.usual = emptyList(); Discovery.multicastGuard = { emptyList() }          // лише цей міст
    HeadPics.dir = File(out, "pics"); VideoHost.backend = DesktopVideo
    val prefs = Mem(); System.getProperty("bmpcc.prefs")?.let { f -> for ((k, v) in Json.parse(File(f).readText()).obj()) if (v is String) prefs.set(k, v) }
    System.getProperty("bmpcc.set")?.split(',')?.forEach { val (k, v) = it.split('='); prefs.set(k, v) }          // напр. videoNr=0 — без шумодава
    prefs.set("videoDev", dev); prefs.set("host", "http://$host"); prefs.set("mode", "shoot"); prefs.set("afFollow", "0")
    val ui = Executors.newSingleThreadExecutor { Thread(it, "ui").apply { isDaemon = true } }.asCoroutineDispatcher()
    val t0 = System.nanoTime()
    fun now() = (System.nanoTime() - t0) / 1e9
    fun at() = "%6.2f с".format(now())
    val scope = CoroutineScope(SupervisorJob() + ui); val st = AppState(Bridge(scope, prefs), prefs, scope, true)
    st.head.say = { println("${at()}  $it") }; followLog = { println("${at()}  · $it") }
    if (System.getProperty("bmpcc.trace") != null) st.sight.trace = { println("${at()}    зір: $it") }
    var code = 0; var tape: FrameTape? = null; val look = Look(); frameTap = look::add
    val man = System.getProperty("bmpcc.face")?.let { LiveMan(File(it), (System.getProperty("bmpcc.mm") ?: "37").toDouble()) }
    man?.let { m -> frameFix = { b, n -> m.paint(b, n) } }
    System.getProperty("bmpcc.gain")?.toFloat()?.let { g -> val lut = ByteArray(256) { ((it - 1) * g).toInt().coerceIn(0, 255).toByte() }        // зал уночі майже чорний: підсилюємо картинку тут, камеру не чіпаємо
        frameFix = { b, n -> var i = 0; while (i < n) { b[i] = lut[b[i].toInt() and 255]; b[i + 1] = lut[b[i + 1].toInt() and 255]; b[i + 2] = lut[b[i + 2].toInt() and 255]; i += 4 }; man?.paint(b, n) }
        eyeFix = { b, n -> for (i in 0 until n) b[i] = (((b[i].toInt() and 255) - 17) * g + 16).toInt().coerceIn(0, 255).toByte() } }
    runBlocking {
        withContext(ui) { st.bridge.connect("http://$host"); st.bridge.start(); st.head; st.follow; st.video.enter()
            scope.launch { var was = false; var told: Any? = null; while (true) { if (st.follow.active != was) { was = st.follow.active; st.video.wantFollow(was) }     // як ефекти в App.kt
                st.toast.let { if (it != null && it !== told) println("${at()}  «${it.first}»"); told = it }; delay(20) } }
            scope.launch { st.sight.watch() }; scope.launch { st.video.watch() }
            scope.launch { while (true) { runCatching { st.head.noteStatus(st.bridge.ptz()) }; delay(100); st.bridge.pause { st.head.pollGap() } } } }
        suspend fun until(sec: Double, what: String, f: () -> Boolean): Boolean { val t = System.nanoTime(); while ((System.nanoTime() - t) / 1e9 < sec) { if (withContext(ui) { f() }) return true; delay(20) }; println("${at()}  … не дочекались: $what"); return false }
        if (!until(25.0, "міст і картинка") { st.bridge.online && st.video.session?.state == "running" && st.head.statusAt > 0 }) { println("міст ${st.bridge.online}, картинка ${st.video.session?.state} ${st.video.session?.error}"); exitProcess(3) }
        println("${at()}  міст і картинка є: ${st.video.session?.format}, голова ${"%.2f · %.2f".format(st.head.panDeg, st.head.tiltDeg)}")
        val p0 = st.head.panDeg; val q0 = st.head.tiltDeg
        val csv = File(out, "live.csv").printWriter(); csv.println("t,phase,x,y,w,h,match,lost,ax,ay,sp,st,pan,tilt,op,ot,silent,delay,age,mx,my,mp,mt")
        val log = scope.launch { while (true) {
            val s = st.video.session?.follower?.stat; val f = st.follow.follower; val od = st.head.odo
            csv.println("%.3f,%s,%.4f,%.4f,%.3f,%.3f,%.2f,%b,%.3f,%.3f,%d,%d,%.2f,%.2f,%.2f,%.2f,%d,%.3f,%.3f,%.4f,%.4f,%.3f,%.3f".format(java.util.Locale.ROOT, now(), st.follow.phase, s?.cx ?: -1f, s?.cy ?: -1f, s?.w ?: 0f, s?.h ?: 0f, s?.match ?: -1.0, s?.lost ?: true,
                f?.ax ?: -1f, f?.ay ?: -1f, f?.pan?.step ?: 0, f?.tilt?.step ?: 0, st.head.panDeg, st.head.tiltDeg, od?.first ?: 0f, od?.second ?: 0f, st.bridge.silentMs, st.bridge.moveDelay, s?.let { (System.nanoTime() - it.at) / 1e9 } ?: -1.0, man?.x ?: -1.0, man?.y ?: -1.0, man?.pan ?: 0.0, man?.tilt ?: 0.0))
            if (abs(st.head.panDeg - p0) > most || abs(st.head.tiltDeg - q0) > most) { println("${at()}  ДАЛЕКО від початку (${st.head.panDeg} · ${st.head.tiltDeg}) — стоп"); st.head.stop(); code = 4; csv.flush(); delay(600); exitProcess(4) }
            delay(50) } }
        Runtime.getRuntime().addShutdownHook(Thread { runCatching { csv.flush() } })
        for (step in steps) {
            val (op, rest) = step.split(':', limit = 2).let { it[0].trim() to it.getOrElse(1) { "" } }; val a = rest.split(',').mapNotNull { it.trim().toFloatOrNull() }
            println("${at()}  > $step")
            when (op) {
                "keep" -> withContext(ui) { st.follow.changeKeep(a[0].toInt()) }
                "style" -> withContext(ui) { st.follow.changeStyle(a[0].toInt()) }
                "axes" -> withContext(ui) { st.follow.changeAxes(a[0].toInt()) }
                "who" -> withContext(ui) { st.follow.changeWho(a[0].toInt()) }
                "place" -> withContext(ui) { st.follow.changePlace(androidx.compose.ui.geometry.Offset(a[0], a[1])) }
                "pull" -> withContext(ui) { st.follow.moveMark(androidx.compose.ui.geometry.Offset(a[0], a[1])) }      // мітку на картинці перетягли сюди
                "free" -> withContext(ui) { st.follow.changeFree(a[0].toInt()) }
                "limit" -> withContext(ui) { st.follow.changeLimit(a[0].toInt()) }
                "gone" -> withContext(ui) { st.follow.changeGone(a[0].toInt()) }
                "wait" -> { var left = a[0].toDouble(); while (left > 0) { val d = minOf(left, 2.5); delay((d * 1000).toLong()); left -= d
                    val s = st.video.session?.follower?.stat; val f = st.follow.follower; println("${at()}    ${st.follow.phase}  об’єкт %.3f · %.3f (тримаю %.3f · %.3f), схожість %.2f, голова %.2f · %.2f, кроки ${f?.pan?.step} · ${f?.tilt?.step}, міст мовчить ${st.bridge.silentMs} мс${if (man == null) "" else "; людина ${"%.3f · %.3f, камера %.2f · %.2f".format(man.x, man.y, man.pan, man.tilt)}"}".format(s?.cx ?: -1f, s?.cy ?: -1f, f?.ax ?: -1f, f?.ay ?: -1f, s?.match ?: -1.0, st.head.panDeg, st.head.tiltDeg)) } }
                "tap", "box", "tapman" -> {
                    if (!st.follow.active) withContext(ui) { st.follow.toggle() }
                    until(3.0, "кнопка") { st.follow.phase == FollowPhase.ARM }; delay(500)
                    withContext(ui) { if (op == "tapman") st.follow.tap(man!!.x.toFloat(), man.y.toFloat()) else if (op == "tap") st.follow.tap(a[0], a[1]) else st.follow.drawn(androidx.compose.ui.geometry.Rect(a[0], a[1], a[2], a[3])) }
                    if (!until(10.0, "ведемо") { st.follow.phase == FollowPhase.LEAD }) { println("${at()}  стан ${st.follow.phase}"); code = 5 }
                    println("${at()}    взято: ${st.follow.roi?.shape}, стан ${st.follow.phase}")
                }
                "aim" -> withContext(ui) { st.follow.follower?.aim(a[0], a[1]) }
                "man" -> man!!.stand(a[0].toDouble(), a[1].toDouble(), a.getOrNull(2)?.toDouble()); "manaway" -> man!!.here = false; "turned" -> man!!.turned = a[0] > 0
                "walk" -> man!!.walk(a[0].toDouble(), a[1].toDouble(), a.getOrNull(2)?.toDouble() ?: 0.0)
                "drift" -> { val f = st.follow.follower; if (f != null) { val x = f.ax; val y = f.ay; val t = System.nanoTime(); while (true) { val k = ((System.nanoTime() - t) / 1e9 / a[2]).coerceAtMost(1.0).toFloat(); withContext(ui) { f.aim(x + a[0] * k, y + a[1] * k) }; if (k >= 1f) break; delay(40) } } }
                "joy" -> { withContext(ui) { st.head.x = a[0]; st.head.y = -a[1]; st.head.begin() }; delay((a[2] * 1000).toLong()); withContext(ui) { st.head.release() } }
                "drive" -> { val t = System.nanoTime(); File(out, "cmd.csv").appendText("$t,${a[0].toInt()},${a[1].toInt()},${st.bridge.moveDelay}\n"); while ((System.nanoTime() - t) / 1e9 < a[2]) { withContext(ui) { st.head.guide(a[0] / 8f, a[1] / 8f) }; delay(40) }; File(out, "cmd.csv").appendText("${System.nanoTime()},0,0,${st.bridge.moveDelay}\n"); withContext(ui) { st.head.guideEnd() } }
                "rec" -> { frameTap = look::add; delay(60); tape?.close(); tape = null; if (rest.isNotBlank()) { val t = FrameTape(File(out, rest)); tape = t; frameTap = t::add } }
                // par:кат.парам,індекс,значення,с — як повзунком: коли міст прийняв, коли камера повідомила, коли видно на картинці
                "par" -> { val f = rest.split(','); val key = f[0]; val (c, p) = key.split('.').map { it.toInt() }; val i = f[1].toInt(); val v = f[2].toDouble()
                    var ack = 0L; var good = true; var echo = 0L; fun cam() = (st.bridge.decoded[key]?.vals as? ua.bmpcc.control.core.Nums)?.get(i)
                    st.bridge.onSettled = { k, ok -> if (k == key && ack == 0L) { ack = System.nanoTime(); good = ok } }
                    val e0 = withContext(ui) { cam() }; val t = System.nanoTime(); withContext(ui) { st.bridge.setField(c, p, i, v) }
                    while ((System.nanoTime() - t) / 1e9 < f[3].toDouble()) { if (echo == 0L) { val e = withContext(ui) { cam() }; if (e != null && e != e0) echo = System.nanoTime() }; delay(10) }
                    fun s(x: Long) = if (x == 0L) "  —  " else "%5.2f".format((x - t) / 1e9)
                    val from = look.change(t, 0.3f); val all = look.change(t, 0.9f)
                    println("    ПАР %-6s → %-8s міст %s%s, камера %s, картинка %s…%s, зміна %.1f".format(key, f[2], s(ack), if (good) "" else " НЕ ДІЙШЛО", s(echo), from?.let { "%5.2f".format(it.first) } ?: "  —  ", all?.let { "%5.2f".format(it.first) } ?: "  —  ", from?.second ?: 0f))
                    File(out, "par.csv").appendText("$key,${f[2]},${s(ack).trim()},$good,${s(echo).trim()},${from?.first},${all?.first},${from?.second}\n") }
                // drag:кат.парам,індекс,від,до,с,чекати — повзунок тягнуть: значення щокадру; скільки після ОСТАННЬОГО — до моста, до звіту камери, до остаточної картинки
                "drag" -> { val f = rest.split(','); val key = f[0]; val (c, p) = key.split('.').map { it.toInt() }; val i = f[1].toInt(); val u = f[2].toDouble(); val v = f[3].toDouble(); val whole = u % 1 == 0.0 && v % 1 == 0.0 && abs(v - u) > 40
                    var ack = 0L; var n = 0; var lost = 0; var echo = 0L; fun cam() = (st.bridge.decoded[key]?.vals as? ua.bmpcc.control.core.Nums)?.get(i)
                    st.bridge.onSettled = { k, ok -> if (k == key) { if (ok) n++ else lost++; ack = System.nanoTime() } }
                    val t = System.nanoTime(); while (true) { val k = ((System.nanoTime() - t) / 1e9 / f[4].toDouble()).coerceAtMost(1.0); var x = u + (v - u) * k; if (whole) x = Math.rint(x / 50) * 50; withContext(ui) { st.bridge.setField(c, p, i, x) }; if (k >= 1.0) break; delay(16) }
                    val last = System.nanoTime(); while ((System.nanoTime() - last) / 1e9 < f[5].toDouble()) { if (echo == 0L && withContext(ui) { cam() }?.let { abs(it - v) < 0.002 } == true) echo = System.nanoTime(); delay(5) }
                    val pic = look.settled(t, last); fun s(x: Long) = if (x == 0L) "  —  " else "%5.2f".format((x - last) / 1e9)
                    println("    ПОВЗУНОК %-5s %s → %s за %s с: після останнього — міст %s, камера %s, картинка %s; прийнято %d, не дійшло %d, зміна %s".format(key, f[2], f[3], f[4], s(ack), s(echo), pic?.let { "%5.2f".format(it.first) } ?: "  —  ", n, lost, pic?.let { "%.1f".format(it.second) } ?: "—"))
                    File(out, "drag.csv").appendText("$key,${f[2]},${f[3]},${s(ack).trim()},${s(echo).trim()},${pic?.first},$n,$lost\n") }
                // iris:±1,с — кнопка діафрагми; irisf:5.6,с — шкала «Зйомки»
                "iris", "irisf" -> { val av0 = withContext(ui) { st.bridge.num(0, 2) }; val t = System.nanoTime(); withContext(ui) { if (op == "iris") st.bridge.irisStep(a[0].toInt()) else st.bridge.irisSetF(a[0].toDouble()) }; var echo = 0L
                    while ((System.nanoTime() - t) / 1e9 < a[1]) { if (echo == 0L && withContext(ui) { (st.bridge.decoded["0.2"]?.vals as? ua.bmpcc.control.core.Nums)?.get(0) } != av0) echo = System.nanoTime(); delay(10) }
                    val from = look.change(t, 0.3f); val all = look.change(t, 0.9f)
                    println("    ДІАФРАГМА %s: звіт камери %s, картинка %s…%s, зміна %.1f; тепер f/%.1f, положення %s".format(rest, if (echo == 0L) "—" else "%.2f".format((echo - t) / 1e9), from?.let { "%.2f".format(it.first) } ?: "—", all?.let { "%.2f".format(it.first) } ?: "—", all?.second ?: 0f, withContext(ui) { st.bridge.irisF() } ?: 0.0, withContext(ui) { (st.bridge.decoded["0.3"]?.vals as? ua.bmpcc.control.core.Nums)?.get(0) })) }
                // cap:share,0|1 · cap:mode,auto|<режим> — налаштування, що перезапускають захоплення: за скільки знову є картинка
                "cap" -> { val f = rest.split(','); val t = System.nanoTime(); withContext(ui) { if (f[0] == "share") st.video.changeShare(f[1] == "1") else st.video.setMode(st.video.deviceId, f[1]) }
                    while (look.from(t + 80_000_000L).isEmpty() && (System.nanoTime() - t) / 1e9 < 20) delay(5)
                    println("${at()}    ЗАХОПЛЕННЯ $rest: картинка знову є за %.2f с".format(((look.from(t + 80_000_000L).firstOrNull()?.t ?: 0L) - t) / 1e9)); delay(1500) }
                // acts:разів,пауза — дії, що йдуть запитами HTTP (повтор програм, блокування запису — ставимо те, що вже є): за скільки відповідь
                "acts" -> { val ms = ArrayList<Double>(); var bad = 0; for (k in 0 until a[0].toInt()) { val t = System.nanoTime()
                    val good = runCatching { if (k % 2 == 0) st.bridge.ptz("/loop", mapOf("on" to "1")) else st.bridge.camxOp(mapOf("lock" to "0")) }.isSuccess
                    val d = (System.nanoTime() - t) / 1e6; if (good) ms += d else bad++; File(out, "acts.csv").appendText("$k,$good,${d.toInt()}\n"); delay((a[1] * 1000).toLong()) }
                    val l = ms.sorted(); println("${at()}    ДІЇ ×${a[0].toInt()}: " + (if (l.isEmpty()) "жодної відповіді" else "%.0f / %.0f / %.0f мс (медіана / 90 %% / найдовша)".format(l[l.size / 2], l[(l.size * 0.9).toInt().coerceAtMost(l.size - 1)], l.last())) + ", невдач $bad") }
                // burst:кат.парам,індекс,а,б,разів,пауза — по черзі а і б: затримки до моста й до звіту камери
                "burst" -> { val f = rest.split(','); val key = f[0]; val (c, p) = key.split('.').map { it.toInt() }; val i = f[1].toInt(); val acks = ArrayList<Double>(); val echoes = ArrayList<Double>(); var bad = 0
                    fun cam() = (st.bridge.decoded[key]?.vals as? ua.bmpcc.control.core.Nums)?.get(i)
                    for (k in 0 until f[4].toInt()) { val v = f[2 + k % 2].toDouble(); var ack = 0L; var good = true; st.bridge.onSettled = { q, ok -> if (q == key && ack == 0L) { good = ok; ack = System.nanoTime() } }
                        val t = System.nanoTime(); withContext(ui) { st.bridge.setField(c, p, i, v) }; var echo = 0L
                        while ((System.nanoTime() - t) / 1e9 < 15 && (ack == 0L || good && echo == 0L && (System.nanoTime() - t) / 1e9 < 8)) { if (echo == 0L && withContext(ui) { cam() } == v && ack != 0L) echo = System.nanoTime(); delay(5) }
                        if (!good || ack == 0L) bad++ else acks += (ack - t) / 1e6; if (echo != 0L) echoes += (echo - t) / 1e6
                        File(out, "burst.csv").appendText("%s,%s,%.0f,%b,%.0f\n".format(java.util.Locale.ROOT, key, f[2 + k % 2], if (ack == 0L) -1.0 else (ack - t) / 1e6, good, if (echo == 0L) -1.0 else (echo - t) / 1e6)); delay((f[5].toDouble() * 1000).toLong()) }
                    fun q(l: List<Double>) = l.sorted().let { s -> if (s.isEmpty()) "немає" else "%.0f / %.0f / %.0f".format(s[s.size / 2], s[(s.size * 0.9).toInt().coerceAtMost(s.size - 1)], s.last()) }
                    println("${at()}    ЧЕРГА $key ×${f[4]}: до моста ${q(acks)} мс, до звіту камери ${q(echoes)} мс (медіана / 90 % / найдовша), не дійшло $bad, без звіту ${f[4].toInt() - echoes.size}") }
                "off" -> withContext(ui) { if (st.follow.active) st.follow.toggle() }
                "stop" -> withContext(ui) { st.head.stop() }
                "mark" -> { val s = st.sight.still(); if (s != null) File(out, "$rest.bmp").writeBytes(ua.bmpcc.control.core.Sight.bmp(s)); println("${at()}    знімок $rest: ${s != null}") }
                "points" -> { val b = a[0].toInt(); val r0 = st.bridge.ptz(); st.head.noteStatus(r0); val p = st.head.panDeg; val q = st.head.tiltDeg
                    st.bridge.ptz("/point", mapOf("bank" to "$b", "op" to "clear"))
                    for (w in rest.split(',').drop(1)) { val v = w.split('/').map { it.toFloat() }
                        val r = st.bridge.ptz("/point", mapOf("bank" to "$b", "op" to "add", "pan" to "%.3f".format(java.util.Locale.ROOT, p + v[0]), "tilt" to "%.3f".format(java.util.Locale.ROOT, q + v[1]))); val i = (r["points"] as? List<*>)?.size?.minus(1) ?: 0
                        st.bridge.ptz("/point", mapOf("bank" to "$b", "op" to "set", "i" to "$i", "speed" to "${v[2].toInt()}", "accel" to "1.0", "smooth" to "70", "hold" to "2.0")) }
                    println("${at()}    ${st.bridge.ptz("/bank", mapOf("bank" to "$b"))}") }
                "run" -> { withContext(ui) { st.head.runBank(a[0].toInt()) }; until(5.0, "пішла") { st.head.running }; var off = 0L; until((a.getOrNull(1) ?: 60f).toDouble(), "кінець програми") { if (st.head.running) off = 0L else if (off == 0L) off = System.nanoTime(); off != 0L && System.nanoTime() - off > 2_500_000_000L }
                    val m = st.bridge.ptz()["prog"].obj(); println("${at()}    програма: err=«${m.str("err")}», голова ${m.num("left")} ${st.head.panDeg} · ${st.head.tiltDeg}") }
                "bank" -> { withContext(ui) { st.head.selectBank(a[0].toInt()) }; until(6.0, "банк прочитано") { st.head.loaded && st.head.bank == a[0].toInt() } }
                "here" -> { val n = st.head.program.size; withContext(ui) { st.head.addHere() }; until(8.0, "точку записано") { st.head.program.size == n + 1 }; delay(1500)     // як людина: навела голову й натиснула «Точка тут»
                    println("${at()}    точок ${st.head.program.size}, остання ${st.head.program.lastOrNull()}, знімок ${st.head.pics.lastOrNull() != null}, картинка: ${st.sight.state}") }
                "clear" -> st.bridge.ptz("/point", mapOf("bank" to "${a[0].toInt()}", "op" to "clear"))
                else -> println("не знаю кроку «$op»")
            }
        }
        withContext(ui) { if (st.follow.active) st.follow.toggle(); st.head.stop() }; delay(900)
        println("${at()}  кінець: голова ${"%.2f · %.2f".format(st.head.panDeg, st.head.tiltDeg)} (було ${"%.2f · %.2f".format(p0, q0)})"); log.cancel(); csv.close()
        withContext(ui) { st.video.session?.close() }; delay(300)
    }
    exitProcess(code)
}
