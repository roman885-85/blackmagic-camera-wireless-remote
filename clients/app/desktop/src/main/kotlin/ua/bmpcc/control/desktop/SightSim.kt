package ua.bmpcc.control.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import ua.bmpcc.control.core.EyeShot
import ua.bmpcc.control.core.Json
import ua.bmpcc.control.core.Prefs
import ua.bmpcc.control.core.arr
import ua.bmpcc.control.core.num
import ua.bmpcc.control.core.obj
import ua.bmpcc.control.ui.AppState
import ua.bmpcc.control.ui.HeadPics
import ua.bmpcc.control.ui.SightState
import ua.bmpcc.control.ui.VideoBackend
import ua.bmpcc.control.ui.VideoDevice
import ua.bmpcc.control.ui.VideoHost
import ua.bmpcc.control.ui.VideoSession
import java.io.File
import java.net.URL
import java.util.Random
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.system.exitProcess

// Програми голови цілком — від кнопок пульта до точок, без заліза: справжні HeadCtl, HeadSight і зв’язок із мостом; міст —
// імітатор із тим самим двигуном, що в прошивці (clients/tools/mock-bridge.mjs); голова — модель із неточними швидкостями;
// камера — уявна: дивиться на справжній кадр зали з того місця, де голова «насправді», із запізненням 0,1 с.
//   ./gradlew sightSim -Pphoto=кадр.png [-Ppart=record|loop|hand|alien|dark|dim|people|again|novideo|live] [-Phost=127.0.0.1:8799]
private const val LAG = 0.10

private class Hall(file: File) {
    private val w: Int; private val h: Int; private val y: FloatArray; private val u: FloatArray; private val v: FloatArray
    private val ppd: Double                                             // пікселів знімка на градус (знято на 37 мм)
    init {
        val img = ImageIO.read(file); w = img.width; h = img.height; ppd = w / 28.74
        y = FloatArray(w * h); u = FloatArray(w * h); v = FloatArray(w * h)
        for (j in 0 until h) for (i in 0 until w) {
            val c = img.getRGB(i, j); val r = (c shr 16 and 255).toFloat(); val g = (c shr 8 and 255).toFloat(); val b = (c and 255).toFloat()
            val l = 0.2126f * r + 0.7152f * g + 0.0722f * b; val o = j * w + i
            y[o] = 16 + l * 219 / 255; u[o] = 128 + (b - l) / 1.8556f * 224 / 255; v[o] = 128 + (r - l) / 1.5748f * 224 / 255
        }
    }
    private fun fold(a: Int, n: Int): Int { val m = Math.floorMod(a, 2 * n); return if (m < n) m else 2 * n - 1 - m }       // далі за кадром — дзеркало
    // Матриця в темряві: свій сталий візерунок (точки, рядки, стовпці), який із головою не їде
    private val grid = Random(77).let { r -> val row = FloatArray(128) { r.nextGaussian().toFloat() * 0.5f }; val col = FloatArray(256) { r.nextGaussian().toFloat() * 0.5f }; FloatArray(256 * 128) { r.nextGaussian().toFloat() * 1.3f + row[it / 256] + col[it % 256] } }
    /** Що видно, коли камера дивиться на [pan], [tilt]°; [mm] — фокусна; [person] — хтось пройшов перед камерою (−1 — нікого, 0…1 — де); [dim] — темний зал. */
    fun shot(pan: Double, tilt: Double, mm: Double, rnd: Random, light: Float, person: Double, dim: Boolean = false): EyeShot {
        val ow = 256; val oh = 128; val n = ow * oh; val out = ByteArray(n * 3); val half = 18.96 / 2 / mm; val p = pan * PI / 180; val t = tilt * PI / 180
        for (j in 0 until oh) for (i in 0 until ow) {
            var sy = 0f; var su = 0f; var sv = 0f
            for (b in 0..1) for (a in 0..1) {
                val x = ((i + 0.25 + 0.5 * a) / ow * 2 - 1) * half; val up = -((j + 0.25 + 0.5 * b) / oh * 2 - 1) * half * 9 / 16
                val u1 = up * cos(t) + sin(t); val f1 = cos(t) - up * sin(t); val x2 = x * cos(p) + f1 * sin(p); val z2 = f1 * cos(p) - x * sin(p)
                val az = atan2(x2, z2) * 180 / PI; val el = atan2(u1, hypot(x2, z2)) * 180 / PI
                val o = fold((-el * ppd + h / 2.0).toInt(), h) * w + fold((az * ppd + w / 2.0).toInt(), w)
                sy += y[o]; su += u[o]; sv += v[o]
            }
            var l = sy / 4
            if (person >= 0) { val d = abs(i / ow.toDouble() - person); if (d < 0.17 && j > oh * 0.12) l = 60f + ((i * 7 + j * 13) % 23) * 3f }
            val o = j * ow + i
            out[o] = (if (dim) (l - 16) * light * 0.13f + 18 + grid[o] + rnd.nextGaussian().toFloat() * 4.9f else (l - 16) * light + 16 + rnd.nextGaussian().toFloat() * 1.2f).toInt().coerceIn(0, 255).toByte()
            out[o + n] = (su / 4).toInt().toByte(); out[o + 2 * n] = (sv / 4).toInt().toByte()
        }
        return EyeShot(ow, oh, 1920, 1080, out)
    }
}

private class Bench(val host: String, val hall: Hall) {
    @Volatile var alien = false; @Volatile var dark = false; @Volatile var people = false; @Volatile var dim = false; @Volatile var mm = 37.0
    private val seen = ArrayDeque<Triple<Long, Double, Double>>()
    fun get(path: String): Map<String, Any?> = Json.parse(URL("http://$host$path").readText()).obj()
    fun cam(): Pair<Double, Double> = synchronized(seen) { seen.last().let { it.second to it.third } }
    fun at(ns: Long): Pair<Double, Double> = synchronized(seen) { (seen.lastOrNull { it.first <= ns } ?: seen.first()).let { it.second to it.third } }
    init {
        Thread { while (true) { runCatching { val m = get("/api/mocktrue"); synchronized(seen) { seen.addLast(Triple(System.nanoTime(), m.num("pan")!!, m.num("tilt")!!)); while (seen.size > 200) seen.removeFirst() } }; Thread.sleep(8) } }.apply { isDaemon = true; start() }
        while (synchronized(seen) { seen.isEmpty() }) Thread.sleep(20)
    }
    inner class Session : VideoSession {
        override val state = "running"; override val error = ""; override val format = "1920×1080 · 30"; override val aspect = 16f / 9
        @Composable override fun Picture(modifier: Modifier, fill: Boolean) {}
        override val canSee = true
        @Volatile private var hz = 0; @Volatile private var sink: ((EyeShot) -> Unit)? = null; @Volatile private var closed = false
        private val rnd = Random(5)
        override fun eye(hz: Int, sink: ((EyeShot) -> Unit)?) { this.hz = hz; this.sink = sink }
        override fun close() { closed = true }
        init { Thread {
            val t0 = System.nanoTime(); var stood: Pair<Double, Double>? = null
            while (!closed) {
                val n = hz; if (n == 0) { Thread.sleep(20); continue }
                val a = System.nanoTime(); var p = at(a - (LAG * 1e9).toLong())
                if (alien) { if (stood == null) stood = p; p = stood!! } else stood = null
                val s = (a - t0) / 1e9
                val shot = hall.shot(p.first, p.second, mm, rnd, if (dark) 0f else 1f + 0.04f * sin(s * 1.7).toFloat(), if (people) (s * 0.13) % 1.6 - 0.3 else -1.0, dim)
                sink?.invoke(EyeShot(shot.w, shot.h, shot.srcW, shot.srcH, shot.yuv, a))
                Thread.sleep(max(1L, 1000L / n - (System.nanoTime() - a) / 1_000_000))
            }
        }.apply { isDaemon = true; start() } }
    }
}

internal class Mem : Prefs { val m = java.util.concurrent.ConcurrentHashMap<String, String>(); override fun get(key: String) = m[key]; override fun set(key: String, value: String) { m[key] = value } }

private fun appWith(prefs: Prefs, ui: kotlinx.coroutines.CoroutineDispatcher): AppState {
    for ((k, v) in mapOf("ptzSpeed" to "73", "ptzBank" to "0", "ptzSmooth" to "1", "ptzRampDown" to "0.4", "ptzRampUp" to "1.0")) prefs.set(k, v)
    val scope = CoroutineScope(SupervisorJob() + ui); return AppState(ua.bmpcc.control.core.Bridge(scope, prefs), prefs, scope, true)
}
private suspend fun begin(st: AppState, host: String, ui: kotlinx.coroutines.CoroutineDispatcher) = withContext(ui) {
    st.bridge.connect("http://$host"); st.bridge.start(); st.head
    st.scope.launch { st.sight.watch() }; st.scope.launch { st.video.watch() }
    st.scope.launch { while (true) { runCatching { st.head.noteStatus(st.bridge.ptz()) }; delay(if (st.head.running) 400 else 1000) } }       // як rememberPtz
}

/**
 * СПРАВЖНІ камера й голова: -Ppart=live -Phost=<імітатор, запущений із MOCK_REAL=адреса моста> -Pout=папка [-Dbmpcc.dev= -Dbmpcc.mode=].
 * Усе робить пульт програми, як людина. Кадри в мить запису й на паузах програми — у файли: похибку міряють по них окремо.
 */
private fun live(host: String) = runBlocking {
    val out = File(System.getProperty("bmpcc.out") ?: error("-Pout=папка")).also { it.mkdirs() }; val real = System.getProperty("bmpcc.real") ?: error("-Dbmpcc.real=адреса моста")
    val dev = System.getProperty("bmpcc.dev") ?: error("-Dbmpcc.dev=пристрій захвату"); val ui = Executors.newSingleThreadExecutor { Thread(it, "ui").apply { isDaemon = true } }.asCoroutineDispatcher()
    HeadPics.dir = File(out, "pics"); VideoHost.backend = DesktopVideo
    val last = java.util.concurrent.atomic.AtomicReference<Triple<ByteArray, Int, Int>?>(null); var want = false
    frameTap = { px, w, h -> if (want) last.set(Triple(px.copyOf(), w, h)) }
    suspend fun shoot(name: String) { last.set(null); want = true; while (last.get() == null) delay(10); want = false; val (px, w, h) = last.get()!!
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB); for (i in 0 until w * h) img.setRGB(i % w, i / w, (px[4 * i + 2].toInt() and 255 shl 16) or (px[4 * i + 1].toInt() and 255 shl 8) or (px[4 * i].toInt() and 255)); ImageIO.write(img, "png", File(out, "$name.png")) }
    val prefs = Mem(); prefs.set("videoDev", dev); prefs.set("videoMode.$dev", System.getProperty("bmpcc.mode") ?: "1215312688"); prefs.set("videoQ", "1280")
    val st = appWith(prefs, ui); val t0 = System.nanoTime(); fun at() = "%6.1f с".format((System.nanoTime() - t0) / 1e9)
    st.head.say = { println("${at()}  ПОМИЛКА: $it") }; st.head.tell = { println("${at()}  $it") }
    suspend fun until(sec: Double, what: String, f: () -> Boolean): Boolean { val t = System.nanoTime(); while ((System.nanoTime() - t) / 1e9 < sec) { if (withContext(ui) { f() }) return true; delay(30) }; println("${at()}  … не дочекались: $what (${st.sight.state}, ${st.video.session?.state} ${st.video.session?.error})"); return false }
    suspend fun drive(x: Float, y: Float, sec: Double) { withContext(ui) { st.head.x = x; st.head.y = y; st.head.begin() }; delay((sec * 1000).toLong()); withContext(ui) { st.head.release() }; delay(1800) }
    fun where() = "%.2f · %.2f".format(st.head.panDeg, st.head.tiltDeg)
    suspend fun play(name: String, loops: Int) {
        val n = st.head.program.size; var got = 0; var step = -1; var shot = false; withContext(ui) { st.head.setLoop(loops > 1); st.head.run() }; val t = System.nanoTime()
        if (!until(4.0, "пуск") { st.head.running }) return
        while ((System.nanoTime() - t) / 1e9 < 45.0 * loops) {
            val s = st.head.runStepAny; if (s != step) { step = s; shot = false }
            if (!st.head.running) break
            if (st.head.phase == "hold" && !shot) { shot = true; delay(350); shoot("$name-${got / n}-${got % n}"); println("${at()}  $name: точка ${got % n + 1}, коло ${got / n + 1}: міст ${where()}, зір ${st.sight.state}, уточнень швидкостей ${st.head.taught}"); if (++got >= n * loops) break }
            delay(60)
        }
        withContext(ui) { st.head.setLoop(false); st.head.stop() }; delay(1200)
    }
    try {
        begin(st, host, ui); withContext(ui) { st.video.enter() }
        if (!until(12.0, "міст і картинка") { st.head.precise && st.video.session?.state == "running" }) return@runBlocking
        withContext(ui) { st.head.clearBank() }; delay(600); withContext(ui) { st.head.panel(true) }
        until(12.0, "початок зі знімком") { st.head.origin?.shot != null }
        println("${at()}  початок: ${st.head.origin?.let { "%.2f · %.2f".format(it.pan, it.tilt) }}, знімок ${st.head.origin?.shot != null}, фокусна ${st.sight.focal}"); shoot("rec-0")
        drive(0.7f, 0f, 2.4); drive(0f, -0.7f, 0.9); withContext(ui) { st.head.addHere() }; until(6.0, "дві точки") { st.head.program.size == 2 && st.head.pics.count { it != null } == 2 }; shoot("rec-1"); println("${at()}  точка 2: ${where()}, зір ${st.sight.state}, їде разом: ${st.sight.follows}")
        drive(-0.9f, 0.5f, 2.0); withContext(ui) { st.head.addHere() }; until(6.0, "три точки") { st.head.program.size == 3 && st.head.pics.count { it != null } == 3 }; shoot("rec-2"); println("${at()}  точка 3: ${where()}, зір ${st.sight.state}; точки: ${st.head.program.joinToString { "${it.pan} · ${it.tilt}" }}")
        val loops = System.getProperty("bmpcc.loops")?.toInt() ?: 2; play("run", loops)
        if (System.getProperty("bmpcc.short") != null) return@runBlocking
        // голову повернули повз програму (рідним пультом): міст-двигун про це не знає
        val q = System.nanoTime(); while ((System.nanoTime() - q) / 1e9 < 1.3) { runCatching { URL("http://$real/api/ptz/move?pan=-0.7&tilt=0.3&seq=${System.currentTimeMillis() % 1_000_000_000}").readText() }; delay(90) }
        for (i in 0 until 3) runCatching { URL("http://$real/api/ptz/stop?seq=${System.currentTimeMillis() % 1_000_000_000}").readText() }
        delay(2500); println("${at()}  голову повернули повз програму: міст думає ${where()}, зір ${st.sight.state}"); shoot("moved")
        play("again", 1)
        withContext(ui) { st.head.run(0, only = true) }; delay(500); until(20.0, "до початку") { !st.head.running }; delay(600); shoot("home"); println("${at()}  на початку: ${where()}")
    } finally {
        withContext(ui) { st.head.stop() }; delay(300); for (i in 0 until 3) runCatching { URL("http://$real/api/ptz/stop?seq=${System.currentTimeMillis() % 1_000_000_000}").readText() }
        withContext(ui) { st.video.stop() }; delay(800)
    }
}

fun main(args: Array<String>) {
    val host = args.firstOrNull() ?: "127.0.0.1:8799"; val part = System.getProperty("bmpcc.part") ?: "record"
    if (part == "live") { live(host); exitProcess(0) }
    val bench = Bench(host, Hall(File(System.getProperty("bmpcc.photo") ?: error("-Pphoto=кадр зали 16:9"))))
    check(bench.get("/api/mocktrue").containsKey("pan")) { "на $host не імітатор моста" }
    val dir = File(System.getProperty("java.io.tmpdir"), "sight-sim-$part-${ProcessHandle.current().pid()}"); HeadPics.dir = dir
    VideoHost.backend = if (part == "novideo") null else object : VideoBackend {
        override val canSee = true
        override suspend fun devices() = listOf(VideoDevice("dl:sim", "decklink", "Уявна камера", "SDI"))
        override fun open(device: VideoDevice, mode: String, maxWidth: Int): VideoSession = bench.Session()
    }
    var ok = 0; var bad = 0
    fun check(good: Boolean, name: String, note: String = "") { if (good) ok++ else bad++; println((if (good) "✓ " else "✗ ") + name + if (note.isEmpty()) "" else " — $note") }
    val ui = Executors.newSingleThreadExecutor { Thread(it, "ui").apply { isDaemon = true } }.asCoroutineDispatcher()
    fun app() = appWith(Mem().also { it.set("videoDev", if (part == "novideo") "" else "dl:sim") }, ui)
    suspend fun begin(st: AppState) = begin(st, host, ui)
    suspend fun until(sec: Double, what: String, f: () -> Boolean): Boolean { val t = System.nanoTime(); while ((System.nanoTime() - t) / 1e9 < sec) { if (withContext(ui) { f() }) return true; delay(30) }; println("  … не дочекались: $what"); return false }
    fun d(a: Pair<Double, Double>, b: Pair<Double, Double>) = max(abs(a.first - b.first), abs(a.second - b.second))
    fun show(p: Pair<Double, Double>) = "%.2f° · %.2f°".format(p.first, p.second)
    var said = ""
    runBlocking {
        fun raw(hex: String) { val c = URL("http://$host/api/raw").openConnection() as java.net.HttpURLConnection; c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write(hex.toByteArray()) }; c.responseCode }
        fun focal(mm: Int) = raw("ff06000000070200%02x000000".format(mm))
        focal(37); bench.get("/api/ptz/point?bank=0&op=clear")
        var st = app(); val origSay = st.head.say; st.head.say = { said = it; origSay(it) }
        val offs = ArrayList<Double>()
        fun hook(a: AppState) { a.sight.onSeen = { s ->
            val p = bench.at(s.at - (LAG * 1e9).toLong()); val e = max(abs(s.pan - p.first), abs(s.tilt - p.second)); offs += e
            if (System.getProperty("bmpcc.trace") != null && e > 0.6) println("    ! картинка каже %.2f · %.2f°, а насправді %.2f · %.2f° (r %.2f, %s, знімок %.2f · %.2f°, відлік %d%s)".format(s.pan, s.tilt, p.first, p.second, s.r, if (s.sure) "певно" else "не певно", s.ref.pan, s.ref.tilt, s.ref.frame, if (s.ref.point) ", точка" else ""))
        } }
        hook(st)
        if (System.getProperty("bmpcc.trace") != null) st.sight.trace = { println("    · $it") }
        begin(st)
        suspend fun drive(x: Float, y: Float, sec: Double) { withContext(ui) { st.head.x = x; st.head.y = y; st.head.begin() }; delay((sec * 1000).toLong()); withContext(ui) { st.head.release() }; delay(1700) }
        /** Пройти програму; де голова справді стояла в кожній точці. */
        suspend fun play(from: Int = 0, loops: Int = 1, during: suspend (Int) -> Unit = {}): List<Pair<Double, Double>> {
            val n = st.head.program.size; val got = ArrayList<Pair<Double, Double>>(); var last = -1; var held: Pair<Double, Double>? = null
            withContext(ui) { st.head.setLoop(loops > 1); st.head.run(from) }
            until(3.0, "пуск") { st.head.running }                              // пульт каже «їде» ще до того, як команда дійшла до моста
            val t = System.nanoTime(); while (System.nanoTime() - t < 3_000_000_000L && bench.get("/api/ptz")["prog"].obj().num("step")!! < 0) delay(20)
            while ((System.nanoTime() - t) / 1e9 < 40.0 * loops) {
                val m = bench.get("/api/ptz")["prog"].obj(); val step = m.num("step")!!.toInt()
                if (step != last) { held?.let { got += it }; held = null; last = step; if (step >= 0) during(step) }
                if (m["phase"] == "hold") held = bench.cam()
                if (step < 0) break
                if (got.size >= n * loops) { withContext(ui) { st.head.stop() }; break }
                delay(40)
            }
            withContext(ui) { st.head.setLoop(false) }; delay(300)
            if (got.isEmpty()) println("  програма не пішла: ${bench.get("/api/ptz")["prog"]}, точок у пульті $n, повідомлення «$said»; журнал моста: ${URL("http://$host/api/mockhead").readText().takeLast(1800)}")
            return got
        }
        // ---- міст зі старою прошивкою (до 23.12.2026; імітатор із MOCK_OLD=1): пульт програм працює, як у 2.2.6, — без «початку»,
        //      без поправок за картинкою, точки — за розрахунком моста
        if (part == "old") {
            check(!st.head.precise, "стару прошивку впізнано: точного руху міст не обіцяє")
            withContext(ui) { st.head.panel(true) }; delay(1500)
            val was = ArrayList<Pair<Double, Double>>()
            drive(0.7f, 0f, 2.6)
            withContext(ui) { st.head.addHere() }; until(5.0, "одна точка") { st.head.program.size == 1 }; delay(600)
            was += bench.cam()
            check(st.head.program.size == 1, "перше «Точка тут» записало одну точку — як раніше", "${st.head.program.size}")
            drive(0.35f, -0.9f, 1.3)
            withContext(ui) { st.head.addHere() }; until(5.0, "дві точки") { st.head.program.size == 2 }; was += bench.cam()
            drive(-0.9f, 0.5f, 2.4)
            withContext(ui) { st.head.addHere() }; until(5.0, "три точки") { st.head.program.size == 3 }; was += bench.cam(); delay(800)
            check(st.head.program.size == 3, "три точки записано", st.head.program.joinToString { "${it.pan} · ${it.tilt}" })
            println("  справжні місця: ${was.joinToString { show(it) }}; зір: ${st.sight.state}")
            check(st.sight.state == SightState.OFF || st.sight.state == SightState.CANT, "поправок за картинкою немає: старий міст їх не приймає", "${st.sight.state}")
            for (i in 0 until 3) {
                withContext(ui) { st.head.run(i, only = true) }; until(3.0, "пуск до точки ${i + 1}") { st.head.running }; until(40.0, "доїхала до точки ${i + 1}") { !st.head.running }; delay(500)
                check(d(bench.cam(), was[i]) < 3.0, "«до точки ${i + 1}» — за розрахунком", "%.2f°".format(d(bench.cam(), was[i])))
            }
            withContext(ui) { st.head.run(0) }; val went = until(3.0, "пуск") { st.head.running }
            val steps = HashSet<Int>(); val t = System.nanoTime()
            while ((System.nanoTime() - t) / 1e9 < 90.0) { val (run, step) = withContext(ui) { st.head.running to st.head.runStep }; if (!run) break; if (step >= 0) steps += step; delay(40) }
            delay(500)
            check(went && steps.containsAll(listOf(0, 1, 2)), "«Пуск»: пройдено всі три кроки", "кроки $steps")
            check(!st.head.running && d(bench.cam(), was[2]) < 3.0, "програма скінчилась в останній точці", "%.2f°".format(d(bench.cam(), was[2])))
            withContext(ui) { st.head.edit(1) { it.copy(hold = 2.5f) } }; delay(1500); withContext(ui) { st.head.loadBank() }; delay(1000)
            check(st.head.program.size == 3 && abs(st.head.program[1].hold - 2.5f) < 0.01f, "паузу точки змінено й збережено мостом", "${st.head.program.getOrNull(1)?.hold}")
            withContext(ui) { st.head.setLoop(true) }; until(3.0, "повтор") { st.head.loop }; check(st.head.loop, "«Повторювати» вмикається")
            withContext(ui) { st.head.setLoop(false) }; until(3.0, "без повтору") { !st.head.loop }
            withContext(ui) { st.head.remove(2) }; until(3.0, "дві точки") { st.head.program.size == 2 }; check(st.head.program.size == 2, "точка видаляється", "${st.head.program.size}")
            withContext(ui) { st.head.clearBank() }; until(3.0, "порожньо") { st.head.program.isEmpty() }; check(st.head.program.isEmpty(), "банк очищається")
            if (said.isNotEmpty()) println("  повідомлення про помилку: $said")
            check(said.isEmpty(), "помилок не було")
            dir.listFiles()?.forEach { it.delete() }; dir.delete()
            println("$part: $ok добре, $bad погано"); exitProcess(if (bad == 0) 0 else 1)
        }
        // ---- запис: як людина — відкрив програму, повернув голову, «Точка тут», ще раз
        val truth = ArrayList<Pair<Double, Double>>()
        if (part == "alien") bench.alien = true
        if (part == "dim") bench.dim = true
        withContext(ui) { st.head.panel(true) }
        val sees = part != "novideo"
        until(8.0, "початок запам’ятовано") { st.head.origin != null && (!sees || st.head.origin?.shot != null) }
        check(st.head.origin != null, "початок запам’ятовано сам, щойно відкрили програму")
        if (sees) check(st.head.origin?.shot != null && st.head.origin?.image != null || st.head.origin?.shot != null, "із знімком того, що видно")
        truth += bench.cam()
        drive(0.7f, 0f, 2.6); drive(0.35f, -0.9f, 1.3)
        withContext(ui) { st.head.addHere() }; until(5.0, "дві точки") { st.head.program.size == 2 }
        truth += bench.cam()
        check(st.head.program.size == 2, "перше «Точка тут» записало початок і поточне місце", st.head.program.joinToString { "${it.pan} · ${it.tilt}" })
        drive(-0.9f, 0.5f, 2.4)
        withContext(ui) { st.head.addHere() }; until(5.0, "три точки") { st.head.program.size == 3 }
        truth += bench.cam(); delay(1500)
        println("  справжні місця: ${truth.joinToString { show(it) }}")
        println("  зір: ${st.sight.state}, їде разом: ${st.sight.follows}, знімків: ${st.head.pics.count { it != null }}")
        val seesNow = sees && part != "alien"
        if (seesNow) { check(st.sight.state == SightState.OK, "програма впізнає кадр"); check(st.sight.follows == true, "картинка їде разом із головою — доведено"); check(st.head.pics.count { it != null } == 3, "у кожної точки є знімок") }
        if (part == "alien") { check(st.sight.state == SightState.ALIEN, "чужу картинку помічено", "${st.sight.state}"); check(st.head.pics.all { it == null }, "знімків із чужої картинки не лишилося") }
        fun judge(got: List<Pair<Double, Double>>, lim: Double, name: String) {
            val e = got.mapIndexed { i, p -> d(p, truth[i % truth.size]) }
            check(got.isNotEmpty() && got.size % truth.size == 0 && e.max() <= lim, name, "похибки: " + e.joinToString { "%.2f".format(it) } + "°")
        }
        when (part) {
            "rec" -> {}                                                                              // лише запис — ловити рідкісне багатьма запусками
            "record" -> { judge(play(), 0.35, "«Пуск»: початок і всі точки — як записано"); judge(play(), 0.35, "ще раз — так само")
                drive(0.8f, 0.4f, 1.5); withContext(ui) { st.head.run(0, only = true) }; delay(500); until(20.0, "до початку") { !st.head.running }; delay(300)
                check(d(bench.cam(), truth[0]) < 0.35, "«До початку» — туди, звідки починали", "%.2f°".format(d(bench.cam(), truth[0]))) }
            "loop" -> judge(play(loops = 5), 0.35, "повтор: 5 кіл")
            "hand" -> { judge(play(), 0.35, "«Пуск»"); bench.get("/api/mockbump?pan=4.2&tilt=-1.6"); delay(2500); println("  голову повернули рукою на 4,2° і −1,6°; зір: ${st.sight.state}")
                judge(play(), 0.35, "після повороту рукою"); judge(play(during = { if (it == 1) { delay(700); bench.get("/api/mockbump?pan=-3&tilt=0.8") } }), 0.45, "штовхнули посеред програми") }
            "alien" -> judge(play(), 3.0, "із чужою картинкою програма йде за розрахунком, не збита")
            "novideo" -> judge(play(), 3.0, "без відео — за розрахунком")
            // темний зал, велике ISO: на справжній голові програма так заїхала в стелю — нерухомий шум матриці «впізнавав» точку, куди ще не доїхали
            "dim" -> { judge(play(), 0.7, "темний зал, шум: «Пуск»"); judge(play(loops = 3), 0.7, "3 кола"); bench.dim = false; delay(1500); judge(play(), 0.7, "увімкнули світло") }
            "people" -> { bench.people = true; judge(play(loops = 3), 0.45, "перед камерою ходять люди: 3 кола") }
            "dark" -> { judge(play(), 0.35, "«Пуск»"); bench.dark = true; delay(1500); check(st.sight.state == SightState.DARK, "темряву помічено", "${st.sight.state}"); judge(play(), 3.0, "у темряві — за розрахунком"); bench.dark = false; delay(2500); judge(play(), 0.35, "світло повернулося — знову точно") }
            "again" -> {                                                                             // програму закрили; голову повернули; відкрили знову
                delay(500); st.scope.launch { }; withContext(ui) { st.head.panel(false); st.video.stop() }
                bench.get("/api/mockbump?pan=-3.5&tilt=1.2"); st = app(); hook(st); begin(st); withContext(ui) { st.head.loadBank() }; delay(2500)
                until(5.0, "точки прочитано") { st.head.program.size == 3 && st.head.pics.count { it != null } == 3 }
                check(st.head.pics.count { it != null } == 3, "знімки точок збереглися", "${st.head.pics.count { it != null }}")
                judge(play(), 0.35, "після перезапуску програми й повороту голови рукою")
                withContext(ui) { st.head.panel(true) }
                for (mm in listOf(60, 25)) { focal(mm); bench.mm = mm.toDouble(); delay(4000); check(st.sight.state == SightState.OK, "зум $mm мм замість 37 — упізнає", "${st.sight.state}"); judge(play(), if (mm > 37) 0.45 else 0.55, "програма на $mm мм") }
                focal(100); bench.mm = 100.0; delay(4500); check(st.sight.state == SightState.ZOOM, "зовсім інший зум: підказка", "${st.sight.state}")
                focal(37); bench.mm = 37.0; delay(4000); check(st.sight.state == SightState.OK, "зум повернули — знову впізнає", "${st.sight.state}") }
        }
        if (offs.size > 20) offs.sorted().let { l -> println("  місце за картинкою проти справжнього: разів ${l.size}, посередині %.2f°, 95 %% — до %.2f°, найбільше %.2f°, хибних (понад 1,5°) ${l.count { it > 1.5 }}".format(l[l.size / 2], l[l.size * 95 / 100], l.last())) }
        if (said.isNotEmpty()) println("  повідомлення про помилку: $said")
        check(part == "alien" || said.isEmpty(), "помилок не було")
        dir.listFiles()?.forEach { it.delete() }; dir.delete()
    }
    println("$part: $ok добре, $bad погано"); exitProcess(if (bad == 0) 0 else 1)
}
