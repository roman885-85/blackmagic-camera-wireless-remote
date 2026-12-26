// Перевірка помічника Windows (пакет helper) і помічника Mac: обробка кадрів, звук із рівнями, вирізка яскравості для
// автофокуса, NDI (приймання, роздавання, PTZ, звук) у закритій групі «bmpcc-test»,
// заставка, сервер RTSP і шлях кадрів до програми. Кадри H.264 для сервера бере з RTSP помічника Mac (ffmpeg.exe тут не
// запустити). Назви джерел — тестові, щоб не перетнутися з робочим «BMPCC Control».   ./gradlew helperSim
package ua.bmpcc.control.desktop

import ua.bmpcc.control.core.Json
import ua.bmpcc.control.core.RtspListener
import ua.bmpcc.control.core.num
import ua.bmpcc.control.core.obj
import ua.bmpcc.control.core.str
import ua.bmpcc.control.desktop.helper.AudioFrame
import ua.bmpcc.control.desktop.helper.H264Encoder
import ua.bmpcc.control.desktop.helper.Ndi
import ua.bmpcc.control.desktop.helper.Output
import ua.bmpcc.control.desktop.helper.RecvCreate
import ua.bmpcc.control.desktop.helper.RtpDepacketizer
import ua.bmpcc.control.desktop.helper.RtspOutput
import ua.bmpcc.control.desktop.helper.Share
import ua.bmpcc.control.desktop.helper.VideoFrame
import ua.bmpcc.control.desktop.helper.cstr
import ua.bmpcc.control.ui.VideoDevice
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.sin
import kotlin.system.exitProcess

private var passed = 0
private var failed = 0
private fun check(name: String, ok: Boolean, detail: Any? = "") {
    if (ok) passed++ else failed++
    println((if (ok) "  ✓ " else "  ✗ ") + name + (if (detail.toString().isEmpty()) "" else "  [$detail]"))
}
private fun until(ms: Long, ok: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(30) }; return ok() }

private class Luma(val w: Int, val h: Int, val x0: Int, val y0: Int, val step: Int, val srcW: Int, val srcH: Int, val no: Long, val bytes: Int)
private class Eye(val w: Int, val h: Int, val srcW: Int, val srcH: Int, val yuv: ByteArray) {
    /** B, G, R у точці (частки кадру). */
    fun at(x: Double, y: Double): IntArray {
        val i = (y * h).toInt() * w + (x * w).toInt(); val l = ((yuv[i].toInt() and 255) - 16) * 1.1644; val u = (yuv[i + w * h].toInt() and 255) - 128; val v = (yuv[i + 2 * w * h].toInt() and 255) - 128
        return intArrayOf((l + 2.1124 * u).toInt(), (l - 0.2132 * u - 0.5329 * v).toInt(), (l + 1.7927 * v).toInt())
    }
}
private class Frame(val w: Int, val h: Int, val srcW: Int, val srcH: Int, val fps: Float, val px: ByteArray, val no: Long) {
    /** B, G, R у точці (частки кадру). */
    fun at(x: Double, y: Double): IntArray { val o = ((y * h).toInt() * w + (x * w).toInt()) * 4; return intArrayOf(px[o].toInt() and 255, px[o + 1].toInt() and 255, px[o + 2].toInt() and 255) }
}

/** Помічник (Windows чи Mac) і все, що він написав. */
private class Probe(args: List<String>, native: Boolean = false, cpu: Boolean = false) : AutoCloseable {
    val statuses = CopyOnWriteArrayList<String>()
    val shares = CopyOnWriteArrayList<String>()
    val ptz = CopyOnWriteArrayList<String>()
    val rtsp = CopyOnWriteArrayList<String>()
    val engine = CopyOnWriteArrayList<String>()
    @Volatile var levels = ""                                    // останні рівні звуку (JSON)
    @Volatile var luma: Luma? = null
    @Volatile var frame: Frame? = null
    @Volatile var eye: Eye? = null
    @Volatile var eyes = 0
    @Volatile var frames = 0
    private val helper: HelperProcess = if (native) ProcessBuilder(listOf(System.getProperty("bmpcc.native")) + args).redirectError(ProcessBuilder.Redirect.DISCARD).also { if (cpu) it.environment()["BMPCC_NO_GPU"] = "1" }.start()
        .let { HelperProcess(it, it.inputStream, null) } else CaptureHelper.get()!!.run(args) ?: error("помічник не під’єднався")
    val process: Process get() = helper.process

    init { thread(isDaemon = true) { runCatching { read(helper.messages) } } }

    private fun read(stream: InputStream) {
        val inp = DataInputStream(stream)
        val head = ByteArray(12)
        while (true) {
            inp.readFully(head)
            check(String(head, 0, 4) == "BMV1") { "не BMV1" }
            val body = ByteArray(ByteBuffer.wrap(head, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int)
            inp.readFully(body)
            val text = { String(body, Charsets.UTF_8) }
            when (head[4].toInt().toChar()) {
                'F' -> {
                    val b = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
                    frame = Frame(b.getInt(0), b.getInt(4), b.getInt(12), b.getInt(16), b.getFloat(20), body.copyOfRange(32, body.size), b.getLong(24)); frames++
                }
                'L' -> { val b = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN); luma = Luma(b.getInt(0), b.getInt(4), b.getInt(8), b.getInt(12), b.getInt(16), b.getInt(20), b.getInt(24), b.getLong(32), body.size - 40) }
                'E' -> { val b = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN); eye = Eye(b.getInt(0), b.getInt(4), b.getInt(8), b.getInt(12), body.copyOfRange(24, body.size)); eyes++ }
                'A' -> levels = text()
                'G' -> engine.add(text())
                'S' -> statuses.add(text())
                'N' -> shares.add(text())
                'P' -> ptz.add(text())
                'R' -> rtsp.add(text())
            }
        }
    }

    fun say(line: String) { process.outputStream.write("$line\n".toByteArray()); process.outputStream.flush() }
    fun running() = statuses.any { "\"running\"" in it }
    override fun close() {
        runCatching { process.outputStream.close() }
        if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly()
        helper.close()
    }
}

private fun near(got: IntArray, b: Int, g: Int, r: Int, tolerance: Int = 12) = abs(got[0] - b) <= tolerance && abs(got[1] - g) <= tolerance && abs(got[2] - r) <= tolerance
/** Тестова таблиця: сім смуг — сіра, жовта, блакитна, зелена, пурпурова, червона, синя. */
private fun isBars(f: Frame) = near(f.at(1.5 / 7, 0.2), 0, 192, 192) && near(f.at(3.5 / 7, 0.2), 0, 192, 0) && near(f.at(5.5 / 7, 0.2), 0, 0, 192) && near(f.at(6.5 / 7, 0.2), 192, 0, 0)

private fun save(f: Frame, file: File) {
    val img = BufferedImage(f.w, f.h, BufferedImage.TYPE_INT_RGB)
    for (y in 0 until f.h) for (x in 0 until f.w) { val o = (y * f.w + x) * 4; img.setRGB(x, y, (f.px[o + 2].toInt() and 255 shl 16) or (f.px[o + 1].toInt() and 255 shl 8) or (f.px[o].toInt() and 255)) }
    file.parentFile.mkdirs(); ImageIO.write(img, "png", file)
}

private fun slate(dir: File) {
    println("— Заставка для пульта")
    Probe(listOf("run", "--device", "ptz:slate", "--maxw", "640")).use { p ->
        until(15_000) { p.frames >= 2 }
        val f = p.frame
        check("кадр 640×360 і стан «працює»", f?.w == 640 && f.h == 360 && p.running(), "${f?.w}×${f?.h}")
        check("темний фон і синя рамка", f != null && near(f.at(0.1, 0.25), 28, 19, 14, 4) && near(f.at(0.5, 12.5 / 360), 242, 140, 51, 40), f?.let { "${it.at(0.1, 0.25).toList()} ${it.at(0.5, 12.5 / 360).toList()}" })
        f?.let { save(it, File(dir, "slate.png")) }
    }
}

private fun ndiName(p: Probe) = p.shares.lastOrNull()?.let { Json.parse(it).obj().str("name") }.orEmpty()

private fun ndi() {
    println("— NDI: роздавання, приймання, PTZ (група ${System.getenv("BMPCC_NDI_GROUPS")})")
    Probe(listOf("run", "--device", "test:bars", "--share", "BMPCC Kotlin Test", "--ptz", "--maxw", "320")).use { sender ->
        check("джерело створене", until(15_000) { "BMPCC Kotlin Test" in ndiName(sender) }, ndiName(sender))
        val name = ndiName(sender)
        val listed = HelperCapture.ask("list-ndi")
        check("list-ndi бачить джерело", listed.any { it.name == name && it.kind == "ndi" && it.modes.any { m -> m.id == "low" } }, listed.map { it.name })
        Probe(listOf("run", "--device", "ndi:$name", "--mode", "auto")).use { rx ->
            until(15_000) { rx.frames >= 10 }
            val f = rx.frame
            check("приймач: кадри 1280×720 із таблицею", f != null && f.srcW == 1280 && f.srcH == 720 && isBars(f), f?.let { "${it.srcW}×${it.srcH} ${it.at(1.5 / 7, 0.2).toList()}" })
            val n0 = rx.frames; Thread.sleep(3000); val fps = (rx.frames - n0) / 3.0
            check("частота ≈25 к/с", fps in 20.0..27.0, "%.1f".format(fps))
            check("відправник бачить приймача", until(4000) { sender.shares.any { (Json.parse(it).obj().num("receivers") ?: 0.0) >= 1 } }, sender.shares.lastOrNull())
            sender.say("denoise 2"); sender.say("vib 60"); val n1 = rx.frames; Thread.sleep(1500)
            check("шумодав і барвистість в ефірі не зупиняють потік", rx.frames - n1 > 15 && rx.frame?.let { isBars(it) } == true, rx.frames - n1)
            check("звук іде разом із картинкою: приймач показує рівні джерела", until(5000) { tone(rx.levels) }, rx.levels.take(160))
        }
        // PTZ: приймач NDI (як пульт) крутить «камеру»
        val api = Ndi.api!!
        val url = Ndi.sources(api, 4000, name).firstOrNull { it.first == name }?.second
        val rc = RecvCreate(); val m1 = cstr(name); val m2 = url?.let { cstr(it) }; val m3 = cstr("sim controller")
        rc.source.name = m1; rc.source.url = m2; rc.bandwidth = 0; rc.recvName = m3
        val recv = api.NDIlib_recv_create_v3(rc)!!
        val video = VideoFrame()
        val supported = until(6000) { if (api.NDIlib_recv_capture_v3(recv, video, null, null, 200) == 1) api.NDIlib_recv_free_video_v2(recv, video); api.NDIlib_recv_ptz_is_supported(recv) != 0.toByte() }
        check("джерело оголошене PTZ-камерою", supported)
        api.NDIlib_recv_ptz_pan_tilt_speed(recv, 0.5f, -0.25f)
        check("команда пульта дійшла до програми", until(3000) { sender.ptz.any { it.startsWith("<ntk_ptz_pan_tilt_speed") } }, sender.ptz.lastOrNull())
        api.NDIlib_recv_destroy(recv)
        sender.close()
        check("кінець вводу — помічник вийшов", !sender.process.isAlive && sender.process.exitValue() == 0, sender.process.exitValue())
    }
    // приймач Windows ↔ відправник Mac (bmpcc-capture): сумісність із «чужою» реалізацією
    Probe(listOf("run", "--device", "test:bars", "--share", "BMPCC Native Test"), native = true).use { sender ->
        until(10_000) { "BMPCC Native Test" in ndiName(sender) }
        Probe(listOf("run", "--device", "ndi:${ndiName(sender)}", "--mode", "low")).use { rx ->
            until(15_000) { rx.frames >= 5 }
            val f = rx.frame
            check("приймач помічника Windows бере джерело помічника Mac (проксі)", f != null && isBars(f), f?.let { "${it.srcW}×${it.srcH}" })
        }
    }
}

/** Тестовий тон: канал 1 — −20 дБ, канал 2 — −30 дБ (BMPCC_TEST_TONE). */
private fun tone(levels: String): Boolean {
    if (levels.isEmpty()) return false
    val p = Json.parse(levels).obj()["peak"] as? List<*> ?: return false
    fun db(i: Int) = p.getOrNull(i) as? Double ?: -200.0
    return abs(db(0) + 20) < 1.5 && abs(db(1) + 30) < 1.5
}

/** Одна обробка для вікна й ефіру, рівні звуку, вирізка яскравості: однаково в обох помічників. */
private fun chain(native: Boolean, cpu: Boolean = false) {
    println("— ${if (native) "Помічник Mac" else "Помічник Windows"}${if (cpu) " без відеокарти" else ""}: обробка, рівні звуку, вирізка для автофокуса")
    Probe(listOf("run", "--device", "test:bars", "--maxw", "640"), native, cpu).use { p ->
        check("кадри йдуть", until(15_000) { p.frames >= 5 }, p.statuses.lastOrNull())
        check("рівні звуку: тон −20 / −30 дБ", until(4000) { tone(p.levels) }, p.levels.take(160))
        p.say("pair 1")
        check("вибір каналу міняється на ходу", until(3000) { "\"pair\":1" in p.levels.replace(" ", "") }, p.levels.take(160))
        p.say("pair 0"); p.say("audio none"); Thread.sleep(500); p.levels = ""; Thread.sleep(600)
        check("звук вимкнено — рівнів більше немає", p.levels.isEmpty(), p.levels.take(160))
        // 24.12.2026: у 2.2.8 помічник Mac на «dev:…» мовчав зовсім (ні рівнів, ні відмови) — у вікні вічно стояло «чекаю на звук»
        p.say("audio dev:no-such-input-0000")
        check("звуковий вхід комп’ютера, якого немає, — відмова словом, а не мовчання", until(4000) { "\"error\":\"gone\"" in p.levels.replace(" ", "") }, p.levels.take(160))
        p.say("audio embedded")
        check("звук знову з сигналу", until(4000) { tone(p.levels) }, p.levels.take(160))
        p.say("luma 0.25 0.25 0.5 0.5")
        val got = until(4000) { p.luma != null }
        val l = p.luma
        check("вирізка яскравості: місце, розмір і той самий номер кадру", got && l != null && l.bytes == l.w * l.h && abs(l.x0 - l.srcW / 4) <= 16 && abs(l.w * l.step - l.srcW / 4) <= 32 && until(1000) { p.frame?.no == p.luma?.no || abs((p.frame?.no ?: 0) - (p.luma?.no ?: -99)) <= 2 },
            l?.let { "${it.w}×${it.h} з кроком ${it.step} від ${it.x0},${it.y0} у ${it.srcW}×${it.srcH}, кадр ${it.no} (у вікні ${p.frame?.no})" })
        p.say("luma 0"); Thread.sleep(400); val n = p.luma?.no; Thread.sleep(500)
        check("«luma 0» — вирізок більше немає", p.luma?.no == n)
        p.say("denoise 2"); p.say("vib 40")
        check("обробка ввімкнулась: рівень, барвистість і час на кадр відомі", until(4000) { p.engine.lastOrNull()?.replace(" ", "")?.let { "\"nr\":2" in it && "\"vib\":40" in it } == true }, p.engine.lastOrNull())
        val f0 = p.frames; Thread.sleep(1500)
        check("і потік не став рідшим", p.frames - f0 >= 25, "${p.frames - f0} кадрів за 1,5 с")
        p.say("raw 1"); Thread.sleep(500); val f1 = p.frames; Thread.sleep(1000)
        check("«як із камери» (raw) — кадри йдуть", p.frames - f1 >= 15 && p.frame?.let { isBars(it) } == true, p.frames - f1)
        p.say("width 320")
        check("ширина картинки міняється на ходу", until(3000) { p.frame?.w == 320 }, p.frame?.w)
        p.say("preview 0"); Thread.sleep(600); val f2 = p.frames; Thread.sleep(700)
        check("вікно сховане — кадрів у нього немає, рівні йдуть далі", p.frames - f2 <= 1 && tone(p.levels), p.frames - f2)
    }
}

/** «Зір» голови: увесь кадр, стиснутий до 256×128, — без обробки, з потрібною частотою і тоді, коли вікно картинки не показує. */
private fun eye(native: Boolean) {
    println("— ${if (native) "Помічник Mac" else "Помічник Windows"}: дрібні кадри, за якими програма впізнає, де голова")
    fun bars(e: Eye?) = e != null && near(e.at(0.5 / 7, 0.2), 192, 192, 192) && near(e.at(1.5 / 7, 0.2), 0, 192, 192) && near(e.at(3.5 / 7, 0.2), 0, 192, 0) && near(e.at(5.5 / 7, 0.2), 0, 0, 192) && near(e.at(6.5 / 7, 0.2), 192, 0, 0)
    fun note(e: Eye?) = e?.let { x -> "${x.w}×${x.h} із ${x.srcW}×${x.srcH}: " + listOf(0.5, 1.5, 3.5, 5.5, 6.5).joinToString { x.at(it / 7, 0.2).toList().toString() } }
    Probe(listOf("run", "--device", "test:bars", "--maxw", "640"), native).use { p ->
        until(15_000) { p.frames >= 5 }
        check("без прохання їх немає", p.eyes == 0, p.eyes)
        p.say("eye 8"); until(3000) { p.eyes >= 2 }
        val n0 = p.eyes; Thread.sleep(3000); val n = (p.eyes - n0) / 3.0
        check("256×128, кольори таблиці", p.eye?.w == 256 && p.eye?.h == 128 && p.eye?.yuv?.size == 256 * 128 * 3 && bars(p.eye), note(p.eye))
        check("частота — як просили (8/с)", n in 6.5..10.5, "%.1f/с".format(n))
        p.say("denoise 2"); p.say("vib 60"); Thread.sleep(900)
        check("обробка їх не стосується", bars(p.eye), note(p.eye))
        p.say("preview 0"); Thread.sleep(700); val f0 = p.frames; val e0 = p.eyes; Thread.sleep(1500)
        check("вікно сховане: кадрів у вікно немає, ці — йдуть", p.frames - f0 <= 1 && p.eyes - e0 in 9..16, "${p.frames - f0} і ${p.eyes - e0} за 1,5 с")
        p.say("vib 0"); p.say("preview 1"); val back = until(3000) { p.frames - f0 >= 8 }; Thread.sleep(300)
        check("вікно знову видно — картинка ціла", back && p.frame?.let { isBars(it) } == true, p.frame?.let { f -> listOf(1.5, 3.5, 5.5, 6.5).joinToString { f.at(it / 7, 0.2).toList().toString() } })
        p.say("eye 0"); Thread.sleep(400); val e1 = p.eyes; Thread.sleep(600)
        check("«eye 0» — більше не йдуть", p.eyes == e1, p.eyes - e1)
    }
}

private fun audio() {
    println("— NDI: звук (канали 1–2)")
    val out = Output(ByteArrayOutputStream())
    val share = Share(out)
    share.wanted = "BMPCC Audio Test"
    share.start()
    val api = Ndi.api!!
    // пошук повертається, щойно список «завмер», а в ньому ще можуть бути щойно закриті джерела — чекаємо саме своє
    var name: String? = null
    until(10_000) { name = Ndi.sources(api, 1500).map { it.first }.firstOrNull { "BMPCC Audio Test" in it }; name != null }
    check("джерело зі звуком знайдено", name != null)
    val found = name ?: run { share.stop(); return }
    val url = Ndi.sources(api, 4000, found).firstOrNull { it.first == found }?.second
    val rc = RecvCreate(); val m1 = cstr(found); val m2 = url?.let { cstr(it) }; val m3 = cstr("sim audio")
    rc.source.name = m1; rc.source.url = m2; rc.recvName = m3
    val recv = api.NDIlib_recv_create_v3(rc)!!
    val on = java.util.concurrent.atomic.AtomicBoolean(true)
    val feeder = thread {
        val frame = ByteArray(320 * 180 * 4) { 40 }
        val planar = FloatArray(960 * 2); var n = 0L
        while (on.get()) {
            for (i in 0 until 960) { val v = (0.5 * sin((n + i) * 2 * Math.PI * 1000 / 48000)).toFloat(); planar[i] = v; planar[960 + i] = -v / 2 }
            n += 960
            share.audio(planar, 960, 2, 48000)
            if (n % 1920 == 0L) share.video(frame, 320, 180, 25, 1)
            Thread.sleep(20)
        }
    }
    val a = AudioFrame()
    var rate = 0; var channels = 0; var left = 0f; var right = 0f; var got = 0
    until(6000) {
        if (api.NDIlib_recv_capture_v3(recv, null, a, null, 200) == 2) {
            rate = a.sampleRate; channels = a.channels; got++
            val d = a.data!!
            for (i in 0 until a.samples) { left = maxOf(left, abs(d.getFloat(i * 4L))); right = maxOf(right, abs(d.getFloat(a.channelStride + i * 4L))) }
            api.NDIlib_recv_free_audio_v3(recv, a)
        }
        got >= 20
    }
    on.set(false); feeder.join()
    check("48 кГц, 2 канали, рівні 0,5 і 0,25", rate == 48000 && channels == 2 && abs(left - 0.5f) < 0.05f && abs(right - 0.25f) < 0.05f, "$rate Гц, $channels, %.2f/%.2f, пакетів $got".format(left, right))
    api.NDIlib_recv_destroy(recv)
    share.stop()
}

/** Замість ffmpeg: кадри H.264 з RTSP помічника Mac. */
internal class PullEncoder(private val url: String) : H264Encoder {
    override val kind = "sw"
    @Volatile override var onFrame: ((List<ByteArray>) -> Unit)? = null
    @Volatile override var sps: ByteArray? = null; private set
    @Volatile override var pps: ByteArray? = null; private set
    @Volatile private var fed = 0L
    private var client: RtspClient? = null

    override fun prepare(): Boolean {
        val c = RtspClient(url.substringAfter("://").substringAfter(':').substringBefore('/').toInt(), url)
        client = c
        val sets = Regex("sprop-parameter-sets=([^,;\r\n]+),([^;\r\n]+)").find(c.ask("DESCRIBE", url, "Accept: application/sdp\r\n").second) ?: return false
        sps = Base64.getDecoder().decode(sets.groupValues[1]); pps = Base64.getDecoder().decode(sets.groupValues[2])
        c.ask("SETUP", "$url/trackID=0", "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n")
        c.ask("PLAY", url, "Session: ${c.session}\r\n")
        val depack = RtpDepacketizer { nals -> if (System.currentTimeMillis() - fed < 1500) onFrame?.invoke(nals) }
        thread(isDaemon = true) { runCatching { while (true) c.packet()?.let { (ch, p) -> if (ch == 0) depack.packet(p, p.size) } } }
        return true
    }
    override fun encode(px: ByteArray, w: Int, h: Int) { fed = System.currentTimeMillis() }
    override fun idle() { fed = 0 }
    override fun close() { client?.close() }
}

internal class RtspClient(port: Int, private val url: String, timeoutMs: Int = 6000) : AutoCloseable {
    private val socket = Socket("127.0.0.1", port).apply { soTimeout = timeoutMs }
    private val inp = DataInputStream(socket.getInputStream().buffered())
    private var seq = 0
    var session = ""; private set
    private fun line(): String { val b = StringBuilder(); while (true) { val c = inp.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) b.append(c.toChar()) }; return b.toString() }
    /** Заголовок і тіло відповіді (пакети RTP, що трапились перед нею, пропускаємо). */
    fun ask(method: String, target: String = url, extra: String = ""): Pair<String, String> {
        socket.getOutputStream().apply { write("$method $target RTSP/1.0\r\nCSeq: ${++seq}\r\n$extra\r\n".toByteArray()); flush() }
        while (true) { inp.mark(1); val c = inp.read(); if (c == '$'.code) { inp.read(); inp.skipNBytes(inp.readUnsignedShort().toLong()) } else { inp.reset(); break } }
        val head = StringBuilder(); while (true) { val l = line(); if (l.isEmpty()) break; head.appendLine(l) }
        val n = Regex("Content-Length: *(\\d+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)?.toInt() ?: 0
        val body = ByteArray(n); inp.readFully(body)
        Regex("Session: *([^;\r\n]+)").find(head)?.let { session = it.groupValues[1].trim() }
        return head.toString() to String(body)
    }
    fun packet(): Pair<Int, ByteArray>? {
        if (inp.read() != '$'.code) return null
        val ch = inp.read(); val p = ByteArray(inp.readUnsignedShort()); inp.readFully(p)
        return ch to p
    }
    override fun close() { runCatching { socket.close() } }
}

private fun lastRtsp(p: Probe) = p.rtsp.lastOrNull()?.let { Json.parse(it).obj() }

private fun rtsp() {
    println("— RTSP: сервер помічника Windows (кадри H.264 — з помічника Mac)")
    Probe(listOf("run", "--device", "ptz:slate", "--maxw", "160", "--rtsp", "48557"), native = true).use { source ->
        check("джерело H.264 слухає 48557", until(10_000) { lastRtsp(source)?.num("port") == 48557.0 }, source.rtsp.lastOrNull())
        Probe(listOf("run", "--device", "test:bars", "--maxw", "320", "--rtsp", "48558")).use { server ->
            check("сервер слухає 48558", until(20_000) { lastRtsp(server)?.num("port") == 48558.0 }, server.rtsp.lastOrNull())
            val url = "rtsp://127.0.0.1:48558/live"
            RtspClient(48558, url, 12_000).use { c ->        // ключовий кадр тестового джерела — раз на 60 кадрів = 6 с
                val options = c.ask("OPTIONS")
                check("OPTIONS", "Public:" in options.first, options.first.lines().first())
                val d = c.ask("DESCRIBE", url, "Accept: application/sdp\r\n")
                check("DESCRIBE: SDP з H.264", d.first.startsWith("RTSP/1.0 200") && "H264/90000" in d.second && "sprop-parameter-sets=" in d.second && "Content-Base: $url/" in d.first, d.second.lines().filter { "fmtp" in it })
                val st = c.ask("SETUP", "$url/trackID=0", "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n")
                check("SETUP по TCP", st.first.startsWith("RTSP/1.0 200") && c.session.isNotEmpty() && "interleaved=0-1" in st.first, st.first.lines().first())
                check("PLAY", c.ask("PLAY", url, "Session: ${c.session}\r\n").first.startsWith("RTSP/1.0 200"))
                val frames = ArrayList<List<Int>>()
                val depack = RtpDepacketizer { nals -> frames.add(nals.map { it[0].toInt() and 31 }) }
                var packets = 0; var lost = 0; var last = -1; var big = 0; var rtcp = 0
                val times = HashSet<Int>()
                var end = System.currentTimeMillis() + 12_000; var first = 0L
                while (System.currentTimeMillis() < end) {
                    if (first == 0L && frames.isNotEmpty()) { first = System.currentTimeMillis(); end = first + 5000 }      // 5 с від першого кадру
                    val (ch, p) = c.packet() ?: continue
                    if (ch == 1) { rtcp++; continue }
                    packets++; if (p.size > 1400) big++
                    val seq = (p[2].toInt() and 255 shl 8) or (p[3].toInt() and 255)
                    if (last >= 0 && seq != (last + 1 and 0xFFFF)) lost++
                    last = seq; times.add(ByteBuffer.wrap(p, 4, 4).int)
                    depack.packet(p, p.size)
                }
                check("RTP: без пропусків, пакети ≤ 1400", packets > 20 && lost == 0 && big == 0, "пакетів $packets, пропусків $lost, великих $big")
                check("кадри з різними мітками часу (≈10 за секунду)", frames.size in 35..70 && times.size >= frames.size - 1, "кадрів ${frames.size}, міток ${times.size}")
                check("перший кадр — ключовий з SPS і PPS", frames.firstOrNull()?.let { 7 in it && 8 in it && 5 in it } == true, frames.firstOrNull())
                check("звіти RTCP", rtcp >= 2, rtcp)
                check("глядач порахований, кодер названий", until(2000) { lastRtsp(server)?.let { it.num("viewers") == 1.0 && it.str("encoder") == "sw" } == true }, server.rtsp.lastOrNull())
                // другий глядач — по UDP
                RtspClient(48558, url).use { u ->
                    DatagramSocket(0).use { rtp ->
                        rtp.soTimeout = 12_000
                        u.ask("DESCRIBE", url)
                        val s2 = u.ask("SETUP", "$url/trackID=0", "Transport: RTP/AVP;unicast;client_port=${rtp.localPort}-${rtp.localPort + 1}\r\n")
                        check("SETUP по UDP", "server_port=" in s2.first, s2.first.lines().firstOrNull { "Transport" in it })
                        u.ask("PLAY", url, "Session: ${u.session}\r\n")
                        var got = 0; var key = false
                        val buf = ByteArray(2000); val packet = DatagramPacket(buf, buf.size)
                        val dk = RtpDepacketizer { nals -> if (nals.any { it[0].toInt() and 31 == 5 }) key = true }
                        val till = System.currentTimeMillis() + 10_000
                        thread(isDaemon = true) { runCatching { while (System.currentTimeMillis() < till) c.packet() } }          // перший не має відставати
                        runCatching { while (System.currentTimeMillis() < till && !(key && got > 10)) { packet.length = buf.size; rtp.receive(packet); got++; dk.packet(buf, packet.length) } }
                        check("по UDP ідуть пакети й ключовий кадр", got > 5 && key, "пакетів $got, ключовий $key")
                        u.ask("TEARDOWN", url, "Session: ${u.session}\r\n")
                    }
                }
            }
            check("глядачі пішли — лічильник 0", until(4000) { lastRtsp(server)?.num("viewers") == 0.0 }, server.rtsp.lastOrNull())
            server.say("rtsp 0")
            check("«rtsp 0» — порт закрито", until(4000) { lastRtsp(server)?.num("port") == 0.0 } && runCatching { Socket("127.0.0.1", 48558).close() }.isFailure)
        }
    }
}

private fun app() {
    println("— Програма ↔ помічник Windows (кадри через 127.0.0.1)")
    val s = HelperCapture.Session(VideoDevice("test:bars", "test", "Test pattern"), "auto", 1280, null)
    check("сеанс працює", until(20_000) { s.state == "running" }, "${s.state} ${s.error}")
    Thread.sleep(3500)
    check("формат і кадри доходять ≈25 к/с", s.format.startsWith("1280×720") && Regex("^(2[0-7]) ").containsMatchIn(s.stats), "${s.format} | ${s.stats}")
    s.close()
}

private fun carrier() {
    println("— Видео вимкнене: програма сама піднімає помічника з заставкою для пульта")
    Probe(listOf("run", "--device", "ptz:slate", "--maxw", "160", "--rtsp", "48557"), native = true).use { source ->
        until(10_000) { lastRtsp(source)?.num("port") == 48557.0 }
        val seen = CopyOnWriteArrayList<Pair<Int, String>>()
        DesktopRtsp.serve(48559, object : RtspListener {                  // лише RTSP: джерела NDI з назвою програми тут не створюємо
            override fun state(port: Int, viewers: Int, encoder: String, error: String) { seen.add(port to encoder) }
        })
        check("DesktopRtsp: помічник Windows слухає 48559", until(20_000) { seen.any { it.first == 48559 && it.second == "sw" } }, seen.lastOrNull())
        runCatching {
            val url = "rtsp://127.0.0.1:48559/live"
            RtspClient(48559, url, 12_000).use { c ->          // джерело перевірки дає ключовий кадр раз на 60 кадрів = 6 с
                c.ask("DESCRIBE", url, "Accept: application/sdp\r\n")
                c.ask("SETUP", "$url/trackID=0", "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n")
                c.ask("PLAY", url, "Session: ${c.session}\r\n")
                var key = false; var n = 0; var rtp = 0; var rtcp = 0
                val depack = RtpDepacketizer { nals -> n++; if (nals.any { it[0].toInt() and 31 == 5 }) key = true }
                val end = System.currentTimeMillis() + 10_000
                while (System.currentTimeMillis() < end && !(key && n > 5)) c.packet()?.let { (ch, p) -> if (ch == 0) { rtp++; depack.packet(p, p.size) } else rtcp++ }
                check("кадри заставки йдуть, є ключовий", key && n > 5, "кадрів $n, пакетів $rtp, RTCP $rtcp, стан ${seen.lastOrNull()}")
            }
        }.onFailure { check("потік", false, it) }
        DesktopRtsp.serve(0, null)
        check("вимкнено — помічник вийшов, порт закрито", until(6000) { runCatching { Socket("127.0.0.1", 48559).close() }.isFailure })
    }
}

fun main() {
    System.setProperty("bmpcc.helper", "kotlin")
    System.setProperty("bmpcc.rtsp.pull", "rtsp://127.0.0.1:48557/live")
    check("тестова група NDI задана", System.getenv("BMPCC_NDI_GROUPS") == "bmpcc-test")
    if (failed > 0) exitProcess(1)
    val dir = File(System.getProperty("bmpcc.out.dir") ?: "build/helper-sim")
    val parts = linkedMapOf<String, () -> Unit>("slate" to { slate(dir) }, "chain" to { chain(true); chain(false) }, "cpu" to { chain(true, cpu = true) }, "eye" to { eye(true); eye(false) }, "ndi" to ::ndi, "audio" to ::audio, "rtsp" to ::rtsp, "app" to ::app, "carrier" to ::carrier)
    val only = System.getProperty("bmpcc.part")                    // -Ppart=rtsp — лише одна частина
    for ((name, part) in parts) if (only == null || only == name)
        runCatching { part() }.onFailure { check("помилка", false, it.stackTraceToString().take(900)) }
    println("\n$passed перевірок пройдено, $failed ні")
    exitProcess(if (failed == 0) 0 else 1)
}
