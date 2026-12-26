// Автофокус і стежний фокус на СПРАВЖНІХ камері й об’єктиві: ./gradlew afLive -Phost=<адреса моста> -Pout=папка [-Ppart=zones|hold|curve].
// Працює той самий AfCtl, що й у програмі, — із живою картинкою карти захоплення й командами справжньому мосту; вікна немає.
//   zones — сфокусувати кілька місць кадру (-Dbmpcc.zones="x,y;x,y", частки кадру), щоразу перед тим збивши фокус;
//   watch — сфокусувати перше з zones і до кінця (-Dbmpcc.sec=) лише записувати різкість усіх zones (обличчя), кільця не чіпаючи;
//   curve — крива різкості: кільце від −span до +span кроком step (-Dbmpcc.span=, -Dbmpcc.step=), деталі всіх zones одразу;
//   hold  — «Слід» на одному предметі (-Dbmpcc.zone=x,y) стільки секунд (-Dbmpcc.sec=): скільки команд пішло кільцю; посередині
//           фокус збиваємо самі (повз програму, ніби його зрушили) — має повернути. -Dbmpcc.shape=face|object|point|zone.
// Наприкінці кільце повертається туди, де було (-Dbmpcc.keep=1 — лишається у фокусі). ⚠ Камера не має бути в ефірі.
package ua.bmpcc.control.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.ui.AfCtl
import ua.bmpcc.control.ui.AfEnv
import ua.bmpcc.control.ui.AfLens
import ua.bmpcc.control.ui.AfShape
import ua.bmpcc.control.ui.AppAfEnv
import ua.bmpcc.control.ui.AppState
import ua.bmpcc.control.ui.VideoHost
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.system.exitProcess

fun main(args: Array<String>): Unit = runBlocking {
    val host = args.firstOrNull() ?: error("-Phost=адреса моста"); val part = System.getProperty("bmpcc.part") ?: "zones"
    val out = File(System.getProperty("bmpcc.out") ?: error("-Pout=папка")).also { it.mkdirs() }
    val ui = Executors.newSingleThreadExecutor { Thread(it, "ui").apply { isDaemon = true } }.asCoroutineDispatcher()
    val dev = System.getProperty("bmpcc.dev") ?: error("-Dbmpcc.dev=пристрій захвату"); VideoHost.backend = DesktopVideo
    val last = java.util.concurrent.atomic.AtomicReference<Triple<ByteArray, Int, Int>?>(null); var want = false
    frameTap = { px, w, h -> if (want) last.set(Triple(px.copyOf(), w, h)) }
    suspend fun shoot(name: String) { last.set(null); want = true; for (i in 0 until 200) { if (last.get() != null) break; delay(10) }; want = false; val (px, w, h) = last.get() ?: return
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB); for (i in 0 until w * h) img.setRGB(i % w, i / w, (px[4 * i + 2].toInt() and 255 shl 16) or (px[4 * i + 1].toInt() and 255 shl 8) or (px[4 * i].toInt() and 255)); ImageIO.write(img, "png", File(out, "$name.png")) }
    val prefs = Mem()
    prefs.set("videoDev", dev); prefs.set("videoMode.$dev", System.getProperty("bmpcc.mode") ?: "1215312688"); prefs.set("videoQ", if (part == "curve") "1920" else "1280"); prefs.set("videoNr", System.getProperty("bmpcc.nr") ?: "0")
    prefs.set("afShape", System.getProperty("bmpcc.shape") ?: "zone"); prefs.set("afFollow", if (part == "hold") "1" else "0")
    val scope = CoroutineScope(SupervisorJob() + ui); val st = AppState(Bridge(scope, prefs), prefs, scope, true)
    val t0 = System.nanoTime(); fun at() = "%6.1f с".format((System.nanoTime() - t0) / 1e9)
    // ті самі зв’язки, що в програмі, лише кожну команду кільцю записуємо
    var ring = 0.0; var n = 0; var way = 0.0; var loud = true; val base = AppAfEnv(st)
    val env = object : AfEnv by base {
        override val lens = object : AfLens { override val userFocusAt get() = base.lens.userFocusAt
            override fun move(delta: Double) { ring += delta; n++; way += abs(delta); if (loud) println("${at()}    кільце ${"%+.4f".format(delta)} (разом ${"%+.4f".format(ring)})"); base.lens.move(delta) } }
        override fun say(msg: String, err: Boolean) { println("${at()}  «$msg»") }
    }
    val af = withContext(ui) { AfCtl(env) }
    if (System.getProperty("bmpcc.trace") != null) ua.bmpcc.control.ui.afLog = { println("${at()}      · $it") }      // що міряв і чому рушив
    fun raw(x: Double) { val v = (x * 2048).roundToInt() and 0xffff; val hex = "ff06000000008001%02x%02x0000".format(v and 255, v shr 8)
        val c = URL("http://$host/api/raw").openConnection() as HttpURLConnection; c.connectTimeout = 3000; c.readTimeout = 3000; c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "text/plain"); c.outputStream.use { it.write(hex.toByteArray()) }; c.responseCode }
    /** Зрушити фокус повз програму (ніби хтось крутнув кільце), щоб перевірити, чи вона це помітить. */
    suspend fun knock(x: Double) { var left = x; while (abs(left) > 1e-4) { val d = left.coerceIn(-0.05, 0.05); withContext(kotlinx.coroutines.Dispatchers.IO) { raw(d) }; left -= d; delay(130) } }
    fun dist() = st.bridge.text(12, 12) ?: "?"
    /** Крива різкості: кільце йде від −[span] до +[span], у кожній точці — деталі всіх зон одразу (за парами сусідніх кадрів). */
    suspend fun curve(spots: List<Pair<Float, Float>>, span: Double, step: Double, size: Float) {
        val shots = java.util.concurrent.LinkedBlockingQueue<ByteArray>(); var w0 = 0; var h0 = 0; var take = false
        frameTap = { px, w, h -> w0 = w; h0 = h; if (take && shots.size < 13) shots.add(px.copyOf()) }
        val half = (span / step).roundToInt(); var at = 0.0
        println("хід;відстань;" + spots.joinToString(";") { "(${it.first} ${it.second}) дрібне;частка;разом;розкид" })
        try {
            for (k in -half..half) {
                val to = k * step; knock(to - at); at = to; delay(if (k == -half) 1500 else 700)
                shots.clear(); take = true; val t = System.nanoTime(); while (shots.size < 13 && System.nanoTime() - t < 3_000_000_000L) delay(20); take = false
                val f = shots.toList(); if (f.size < 6) { println("$to: кадрів немає"); continue }
                val row = spots.map { (cx, cy) ->
                    val zx = cx * w0; val zy = cy * h0; val z = size * h0; val m = (z / 2 + 40).toInt()
                    val x0 = (zx.toInt() - m).coerceAtLeast(0); val y0 = (zy.toInt() - m).coerceAtLeast(0); val x1 = (zx.toInt() + m).coerceAtMost(w0); val y1 = (zy.toInt() + m).coerceAtMost(h0)
                    val p = f.mapIndexed { i, b -> val o = ByteArray((x1 - x0) * (y1 - y0)); var q = 0
                        for (y in y0 until y1) { var j = (y * w0 + x0) * 4; for (x in x0 until x1) { o[q++] = ((54 * (b[j + 2].toInt() and 255) + 183 * (b[j + 1].toInt() and 255) + 19 * (b[j].toInt() and 255)) shr 8).toByte(); j += 4 } }
                        ua.bmpcc.control.ui.Patch(o, 0, x1 - x0, y1 - y0, x0, y0, 1, w0, h0, i.toLong()) }
                    val d = (1 until p.size).mapNotNull { ua.bmpcc.control.ui.Details.between(p[it - 1], p[it], zx, zy, z, z, null, 0, 0) }.filter { !it.same }
                    fun mid(g: (ua.bmpcc.control.ui.Detail) -> Double) = d.map(g).sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
                    val e = mid { it.e1 }; val sd = kotlin.math.sqrt(d.map { (it.e1 - e) * (it.e1 - e) }.average())
                    "%.6f;%.4f;%.6f;%.3f".format(java.util.Locale.ROOT, e, mid { if (it.e4 > 1e-9) it.e1 / it.e4 else 0.0 }, mid { it.e1 + 0.1 * it.e4 + 0.02 * it.e16 }, if (e > 0) sd / e else 0.0) }
                println("%.3f;%s;".format(java.util.Locale.ROOT, to, dist()) + row.joinToString(";"))
            }
        } finally { withContext(kotlinx.coroutines.NonCancellable) { knock(-at) } }
    }
    suspend fun until(sec: Double, what: String, f: () -> Boolean): Boolean { val t = System.nanoTime(); while ((System.nanoTime() - t) / 1e9 < sec) { if (withContext(ui) { f() }) return true; delay(25) }; println("${at()}  … не дочекались: $what"); return false }
    var knocked = 0.0
    try {
        withContext(ui) { st.bridge.connect("http://$host"); st.bridge.start(); st.scope.launch { st.video.watch() }; st.video.enter() }
        check(until(20.0, "картинка й камера") { st.video.session?.state == "running" && st.video.session?.analyzer != null && st.bridge.info.ble == "connected" && dist() != "?" })
        delay(1500); val d0 = dist(); val o = env.optics(); println("${at()}  об’єктив ${o?.name} ${o?.mm} мм f/${"%.1f".format(o?.f ?: 0.0)}, фокус на $d0, камера ${st.bridge.info.model}")
        val zones = (System.getProperty("bmpcc.zones") ?: "0.518,0.62;0.68,0.08;0.55,0.92").split(";").map { z -> z.split(",").map { it.toFloat() } }
        if (part == "curve") curve(zones.map { it[0] to it[1] }, System.getProperty("bmpcc.span")?.toDouble() ?: 0.12, System.getProperty("bmpcc.step")?.toDouble() ?: 0.01, 0.18f)
        else if (part == "watch") {
            // Кільце стоїть, а ми пишемо, як гуляє різкість живих облич (усі zones одразу, кожен кадр): watch-0.csv, watch-1.csv… — їх програє AfSim
            withContext(ui) { af.start(zones[0][0], zones[0][1]) }; until(25.0, "кінець пошуку") { af.phase != "search" }; delay(1200); shoot("watch-0"); println("${at()}  сфокусовано: ${af.phase}, кільце ${"%+.4f".format(ring)}, фокус на ${dist()}")
            val sec = System.getProperty("bmpcc.sec")?.toInt() ?: 120; val helper = CaptureHelper.get(); val face = ua.bmpcc.control.ui.FacePick.MASK
            val eyes = zones.mapIndexed { i, z -> val a = ua.bmpcc.control.ui.RoiAnalyzer(); a.finder = HelperFaces { helper }; a.roi = ua.bmpcc.control.ui.Roi(z[0], z[1], 0.10f, 0.13f, track = true, shape = AfShape.FACE, mask = face)
                Triple(a, java.util.concurrent.ArrayBlockingQueue<Triple<ByteArray, Int, Int>>(12), File(out, "watch-$i.csv").printWriter().also { it.println("с;дрібне;середнє;разом;нерухомо;розмір;x;y;видно;змаз1;змаз4") }) }
            var skipped = 0; val threads = eyes.map { (a, q, csv) -> Thread { var was = 0L; while (true) { val (px, w, h) = q.take(); if (w == 0) break; a.lookForFaces(); a.onFrame(px, w, h, w * 4); val no = a.frames; if (no == was) continue; was = no; val v = a.collect(no - 1, 1) ?: continue; val t = a.stat
                csv.println("%.3f;%.6f;%.6f;%.6f;%d;%.4f;%.4f;%.4f;%d;%.3f;%.3f".format(java.util.Locale.ROOT, (System.nanoTime() - t0) / 1e9, v.e, v.e / v.r, v.m, if (v.still) 1 else 0, t?.size ?: 0f, t?.cx ?: 0f, t?.cy ?: 0f, if (t?.found == true) 1 else 0, v.smear1, v.smear4)) }; csv.close() }.apply { isDaemon = true; start() } }
            frameTap = { px, w, h -> if (want) last.set(Triple(px.copyOf(), w, h)); val c = px.copyOf(); for (e in eyes) if (!e.second.offer(Triple(c, w, h))) skipped++ }
            for (k in 0 until sec / 10) { delay(10_000); println("${at()}  " + eyes.joinToString("  |  ") { (a, _, _) -> val v = a.collect(a.frames - 5, 4); "%.3f · %.3f · %.3f%s %.5f / %.3f".format(a.stat?.cx ?: 0f, a.stat?.cy ?: 0f, a.stat?.h ?: 0f, if (a.stat?.found == true) "" else " немає", v?.e ?: 0.0, v?.r ?: 0.0) }) }
            frameTap = { px, w, h -> if (want) last.set(Triple(px.copyOf(), w, h)) }; for (e in eyes) e.second.put(Triple(ByteArray(0), 0, 0)); threads.forEach { it.join(3000) }; shoot("watch-1"); println("${at()}  кадрів не встигли: $skipped")
        }
        else if (part == "zones") for ((i, z) in zones.withIndex()) for (k in listOf(0.0, 0.06, -0.06)) {
            if (k != 0.0) { knock(k); knocked += k; delay(900) }
            n = 0; way = 0.0; loud = false; shoot("z$i-${if (k == 0.0) "0" else if (k > 0) "p" else "m"}-before"); val r0 = ring; val t = System.nanoTime(); withContext(ui) { af.start(z[0], z[1]) }
            until(25.0, "кінець пошуку") { af.phase != "search" }; val sec = (System.nanoTime() - t) / 1e9; val ph = af.phase; val f = af.fail
            delay(700); println("${at()}  зона ${z[0]} · ${z[1]}, збито на ${"%+.2f".format(k)}: $ph $f за ${"%.1f".format(sec)} с, команд $n, кільце ${"%+.4f".format(ring - r0)}, від початку ${"%+.4f".format(ring + knocked)}, фокус на ${dist()}"); shoot("z$i-${if (k == 0.0) "0" else if (k > 0) "p" else "m"}-after")
            until(6.0, "спокій") { af.phase == "idle" }
        } else {
            val z = (System.getProperty("bmpcc.zone") ?: "0.518,0.62").split(",").map { it.toFloat() }; val sec = System.getProperty("bmpcc.sec")?.toInt() ?: 90
            withContext(ui) { af.start(z[0], z[1]) }; until(25.0, "стеження") { af.phase == "track" }; delay(1000); shoot("hold-0")
            println("${at()}  тримає: фокус на ${dist()}, розмір рамки ${af.roi?.h}"); n = 0; way = 0.0; val mid = sec / 2; val kn = System.getProperty("bmpcc.knock")?.toDouble() ?: 0.03; val an = st.video.session!!.analyzer!!
            var fix = false; var lost = 0; var ph = af.phase
            // усі виміри — у файл: як гуляє різкість живого предмета, коли кільце стоїть (стенд AfSim програє такі записи)
            val csv = File(out, "hold.csv").printWriter(); csv.println("с;дрібне;частка;нерухомо;розмір;x;y;кільце;стан"); var was = 0L
            for (s in 0 until sec * 5) {
                delay(200); an.collect(an.frames - 5, 4)?.takeIf { an.frames != was }?.let { was = an.frames; csv.println("%.2f;%.6f;%.4f;%d;%.4f;%.4f;%.4f;%.4f;%s".format(java.util.Locale.ROOT, (System.nanoTime() - t0) / 1e9, it.e, it.r, if (it.still) 1 else 0, an.stat?.size ?: 0f, an.stat?.cx ?: 0f, an.stat?.cy ?: 0f, ring + knocked, af.phase)) }
                if (af.fixing != fix) { fix = af.fixing; println("${at()}  ${if (fix) "підправляє" else "знову тримає"} (фокус на ${dist()})") }
                if (af.phase != ph) { ph = af.phase; println("${at()}  стан: $ph") }; if (ph == "lost") lost++
                if (s % 25 == 24) an.collect(an.frames - 5, 4)?.let { println("${at()}  $ph · різкість ${"%.5f".format(it.e)} / ${"%.3f".format(it.r)} · рамка ${"%.3f".format(an.stat?.cx ?: 0f)} · ${"%.3f".format(an.stat?.cy ?: 0f)} · ${"%.3f".format(an.stat?.h ?: 0f)} · команд $n, пройдено ${"%.4f".format(way)}, фокус на ${dist()}") }
                if (s == mid * 5 && kn != 0.0) { println("${at()}  === збиваю фокус на ${"%+.3f".format(kn)} повз програму (до цього команд $n)"); knock(kn); knocked += kn }
            }
            csv.close(); println("${at()}  кінець: команд $n, пройдено ${"%.4f".format(way)}, загублено ${lost / 5.0} с, фокус на ${dist()}, від початку ${"%+.4f".format(ring + knocked)}"); shoot("hold-1"); withContext(ui) { af.cancel() }
        }
        if (System.getProperty("bmpcc.keep") != null) println("${at()}  кільце лишаю тут: ${"%+.4f".format(ring + knocked)} від початку, фокус на ${dist()}")
        else { delay(1500); println("${at()}  повертаю кільце на початок (${"%+.4f".format(-(ring + knocked))})"); knock(-(ring + knocked)); delay(1500); println("${at()}  фокус на ${dist()} (був $d0)") }
    } finally { withContext(ui) { st.video.leave() }; delay(300) }
    exitProcess(0)
}
