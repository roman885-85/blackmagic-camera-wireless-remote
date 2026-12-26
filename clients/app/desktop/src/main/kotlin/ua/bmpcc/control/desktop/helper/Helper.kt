// Помічник захоплення для Windows: те саме, що desktop/native/mac/bmpcc-capture.mm на Mac, тим самим протоколом, тож
// програма (VideoDesktop.kt, FacesDesktop.kt) працює з обома однаково. Окремий процес тієї ж Java: збій драйвера чи бібліотеки
// не зачіпає пульт. Перевіряти можна й на Mac (NDI, заставка, RTSP, обличчя): -Dbmpcc.helper=kotlin.
//
//   [-u] list-ndi | faces | selftest | run --device <win:uid|ndi:назва|test:bars|ptz:slate> [--mode <№>|auto] [--maxw N]
//        [--share <назва>] [--ptz] [--rtsp <порт>] [--frames <порт>]
//   -u        значення ключів закодовані URL-кодуванням (назви джерел кирилицею Windows інакше зіпсував би в рядку запуску)
//   --frames  повідомлення йдуть не в stdout, а на 127.0.0.1:порт (канал процесу в Windows надто вузький для відеокадрів)
// Повідомлення "BMV1" і команди stdin — як у bmpcc-capture.mm (там і опис).
package ua.bmpcc.control.desktop.helper

import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.PrintStream
import java.net.InetAddress
import java.net.Socket
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import ua.bmpcc.control.ui.TemporalDenoise
import ua.bmpcc.control.ui.Vibrance
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.system.exitProcess

internal fun esc(s: String): String {
    val b = StringBuilder(s.length)
    for (c in s) when {
        c == '"' || c == '\\' -> b.append('\\').append(c)
        c < ' ' -> b.append(String.format("\\u%04x", c.code))
        else -> b.append(c)
    }
    return b.toString()
}

internal fun nowMs() = System.nanoTime() / 1_000_000

/** Вихід повідомлень: черга станів і одна комірка під свіжий кадр (приймач повільний — кадр пропускаємо, а не відстаємо). */
internal class Output(private val stream: OutputStream) {
    private val lock = Object()
    private val statuses = ArrayDeque<ByteArray>()
    private var ready: ByteArray? = null
    private var spare: ByteArray? = null
    private var writing = false
    private var luma: ByteArray? = null
    private var sight: ByteArray? = null

    private fun header(m: ByteArray, type: Char, len: Int) {
        ByteBuffer.wrap(m, 0, 12).order(ByteOrder.LITTLE_ENDIAN).put("BMV1".toByteArray()).put(type.code.toByte()).put(0).putShort(0).putInt(len)
    }
    fun message(type: Char, body: String) {
        val b = body.toByteArray(Charsets.UTF_8)
        val m = ByteArray(12 + b.size)
        header(m, type, b.size); b.copyInto(m, 12)
        synchronized(lock) { statuses.addLast(m); lock.notifyAll() }
    }
    fun status(state: String, error: String = "", mode: String = "") = message('S', "{\"state\":\"${esc(state)}\",\"error\":\"${esc(error)}\",\"mode\":\"${esc(mode)}\"}")
    val pending: Boolean get() = synchronized(lock) { ready != null }
    /** Часті повідомлення (рівні звуку): приймач не встигає — нове пропускаємо, черга не росте. */
    fun often(type: Char, body: String) { if (synchronized(lock) { statuses.size } <= 40) message(type, body) }
    /** Яскравість зони автофокуса (повідомлення 'L', опис — у bmpcc-capture.mm); лише найсвіжіша. */
    fun luma(w: Int, h: Int, x0: Int, y0: Int, step: Int, srcW: Int, srcH: Int, no: Long, fill: (ByteArray, Int) -> Unit) {
        val m = ByteArray(12 + 40 + w * h)
        header(m, 'L', 40 + w * h)
        ByteBuffer.wrap(m, 12, 40).order(ByteOrder.LITTLE_ENDIAN).putInt(w).putInt(h).putInt(x0).putInt(y0).putInt(step).putInt(srcW).putInt(srcH).putInt(0).putLong(no)
        fill(m, 52)
        synchronized(lock) { luma = m; lock.notifyAll() }
    }

    /** «Зір» голови (повідомлення 'E', опис — у bmpcc-capture.mm); лише найсвіжіший. */
    fun sight(w: Int, h: Int, srcW: Int, srcH: Int, no: Long, fill: (ByteArray, Int) -> Unit) {
        val m = ByteArray(12 + 24 + w * h * 3)
        header(m, 'E', 24 + w * h * 3)
        ByteBuffer.wrap(m, 12, 24).order(ByteOrder.LITTLE_ENDIAN).putInt(w).putInt(h).putInt(srcW).putInt(srcH).putLong(no)
        fill(m, 36)
        synchronized(lock) { sight = m; lock.notifyAll() }
    }

    /** Кадр w×h; [fill] пише w·h·4 байтів BGRA з позиції, яку йому передано. */
    fun frame(w: Int, h: Int, srcW: Int, srcH: Int, fps: Double, no: Long, fill: (ByteArray, Int) -> Unit) {
        val body = 32 + w * h * 4
        var m = synchronized(lock) { spare.also { spare = null } }
        if (m == null || m.size != 12 + body) m = ByteArray(12 + body)
        header(m, 'F', body)
        ByteBuffer.wrap(m, 12, 32).order(ByteOrder.LITTLE_ENDIAN).putInt(w).putInt(h).putInt(w * 4).putInt(srcW).putInt(srcH).putFloat(fps.toFloat()).putLong(no)
        fill(m, 44)
        synchronized(lock) { ready?.let { spare = it }; ready = m; lock.notifyAll() }
    }

    fun run() {
        while (true) {
            var st: List<ByteArray> = emptyList(); var f: ByteArray? = null; var l: ByteArray? = null; var e: ByteArray? = null
            synchronized(lock) {
                while (statuses.isEmpty() && ready == null && luma == null && sight == null) lock.wait()
                st = statuses.toList(); statuses.clear(); f = ready; ready = null; l = luma; luma = null; e = sight; sight = null; writing = true
            }
            try {
                st.forEach { stream.write(it) }
                l?.let { stream.write(it) }
                e?.let { stream.write(it) }
                f?.let { stream.write(it) }
                stream.flush()
            } catch (x: IOException) { Runtime.getRuntime().halt(0) }          // програма пішла — писати нікому
            synchronized(lock) { if (spare == null) spare = f; writing = false; lock.notifyAll() }
        }
    }

    /** Перед виходом з помилкою: дочекатися, поки стан піде. */
    fun drain() {
        val end = nowMs() + 1000
        synchronized(lock) { while ((statuses.isNotEmpty() || writing) && nowMs() < end) lock.wait(20) }
    }
}

/**
 * Кадри джерела. Кожен копіюється сюди (захоплення не чекає), а свій потік робить із нього все одразу: шумодав і барвистість —
 * і з ТОГО САМОГО результату картинку вікна, сигнал NDI й потік для пульта (як Pipeline у bmpcc-capture.mm): що видно в програмі,
 * те й в ефірі. Черга на два кадри: не встигаємо — пропускаємо найстаріший. Зона автофокуса — із сирого кадру.
 */
internal class Sink(val out: Output, val share: Share, val rtsp: RtspOutput) {
    private class Pic(val px: ByteArray, val w: Int, val h: Int, val fpsN: Int, val fpsD: Int, val view: Boolean, val eye: Boolean, val no: Long)
    @Volatile var preview = true
    @Volatile var maxW = 1280
    @Volatile var denoise = 0
    @Volatile var vib = 0
    @Volatile var raw = false                        // у вікно — кадр без обробки (порівняти); ефіру не стосується
    @Volatile var zone: FloatArray? = null           // x0, y0, x1, y1 у частках кадру
    @Volatile var eye = 0                            // «зір» голови: скільки дрібних кадрів за секунду (0 — не треба)
    private var eyeMs = 0L
    private val lock = Object()
    private val queue = ArrayDeque<Pic>()
    private val spare = ArrayList<ByteArray>()
    private var started = false
    private var half = 0
    private var frames = 0L
    @Volatile private var idle = false

    /** Чи комусь зараз потрібні пікселі (щоб не перетворювати кадр даремно). */
    val wants: Boolean get() = share.live || preview || rtsp.wantsFrame() || eye > 0

    fun video(px: ByteArray, w: Int, h: Int, stride: Int, fpsN: Int, fpsD: Int) {
        if (w < 16 || h < 16 || stride < w * 4) return
        val view = preview && !(fpsN > 45 * maxOf(1, fpsD) && (++half and 1) == 1)         // 50/60p: у вікно — кожен другий кадр
        val now = nowMs(); val hz = eye
        val see = hz > 0 && now - eyeMs >= 1000 / hz - 8
        val rest = !share.live && !rtsp.wantsFrame() && !view
        if (rest) idle = true
        if (rest && !see) return
        if (see) eyeMs = now
        val size = w * 4 * h
        val old = synchronized(lock) { if (queue.size >= 2) { if (share.live) share.dropped++; queue.removeFirst().px } else spare.removeLastOrNull() }
        val dst = if (old != null && old.size == size) old else ByteArray(size)
        if (stride == w * 4) System.arraycopy(px, 0, dst, 0, size) else for (y in 0 until h) System.arraycopy(px, y * stride, dst, y * w * 4, w * 4)
        synchronized(lock) {
            if (!started) { started = true; thread(isDaemon = true, name = "pipeline") { loop() } }
            queue.addLast(Pic(dst, w, h, fpsN, maxOf(1, fpsD), view, see, ++frames)); lock.notifyAll()
        }
    }

    private fun loop() {
        val nr = TemporalDenoise(); val color = Vibrance()
        var told = 0L; var ms = 0.0; var n = 0
        while (true) {
            val p = synchronized(lock) { while (queue.isEmpty()) lock.wait(); queue.removeFirst() }
            if (p.eye) sight(p)
            val air = share.due()
            if (!p.view && !air && !rtsp.wantsFrame()) { synchronized(lock) { if (spare.size < 3) spare.add(p.px) }; continue }      // кадр був лише для «зору»
            if (idle) { idle = false; nr.reset() }                                            // після перерви попередній кадр уже нічого не вартий
            val t0 = System.nanoTime()
            if (p.view) luma(p)
            val level = denoise; val v = vib; val asIs = raw && (level > 0 || v != 0)
            val show = p.view && preview && !out.pending
            if (show && asIs) emit(p)
            nr.apply(p.px, p.w, p.h, p.w * 4, level)
            color.apply(p.px, p.w, p.h, p.w * 4, v)
            if (show && !asIs) emit(p)
            if (rtsp.wantsFrame()) rtsp.feed(p.px, p.w, p.h, p.w * 4)
            if (air) share.video(p.px, p.w, p.h, p.fpsN, p.fpsD)
            ms += (System.nanoTime() - t0) / 1e6; n++
            if (nowMs() - told > 1000) {
                told = nowMs()
                out.often('G', String.format(java.util.Locale.ROOT, "{\"gpu\":\"\",\"ms\":%.1f,\"noise\":%.1f,\"nr\":%d,\"vib\":%d}", ms / n, nr.lastSigma, level, v)); ms = 0.0; n = 0
            }
            synchronized(lock) { if (spare.size < 3) spare.add(p.px) }
        }
    }

    private fun emit(p: Pic) {
        val k = if (p.w > maxW) maxW.toDouble() / p.w else 1.0
        val w = (p.w * k + 0.5).toInt() and 1.inv()
        val h = (p.h * k + 0.5).toInt() and 1.inv()
        if (w < 2 || h < 2) return
        out.frame(w, h, p.w, p.h, p.fpsN.toDouble() / p.fpsD, p.no) { dst, off -> Scale.bgra(p.px, p.w, p.h, p.w * 4, dst, off, w, h) }
    }

    /** Увесь кадр, стиснутий до 256×128: де стоїть голова, програма впізнає за картинкою (див. eyeOut у bmpcc-capture.mm). */
    private fun sight(p: Pic) {
        val w = 256; val h = 128; if (p.w < w || p.h < h) return
        val step = maxOf(1, p.h / 540)
        out.sight(w, h, p.w, p.h, p.no) { dst, off ->
            for (j in 0 until h) {
                val y0 = j * p.h / h; val y1 = maxOf(y0 + 1, (j + 1) * p.h / h)
                for (i in 0 until w) {
                    val x0 = i * p.w / w; val x1 = maxOf(x0 + 1, (i + 1) * p.w / w)
                    var b = 0; var g = 0; var r = 0; var rows = 0; var y = y0
                    while (y < y1) {
                        var q = (y * p.w + x0) * 4
                        for (x in x0 until x1) { b += p.px[q].toInt() and 255; g += p.px[q + 1].toInt() and 255; r += p.px[q + 2].toInt() and 255; q += 4 }
                        rows++; y += step
                    }
                    val n = (rows * (x1 - x0)).toFloat(); val bl = b / n; val gr = g / n; val rd = r / n
                    val l = 0.2126f * rd + 0.7152f * gr + 0.0722f * bl; val o = off + j * w + i
                    dst[o] = (16.5f + l * 219 / 255).toInt().toByte()
                    dst[o + w * h] = (128.5f + (bl - l) / 1.8556f * 224 / 255).toInt().toByte()
                    dst[o + 2 * w * h] = (128.5f + (rd - l) / 1.5748f * 224 / 255).toInt().toByte()
                }
            }
        }
    }

    private fun luma(p: Pic) {
        val z = zone ?: return
        val st = if (p.w > 2400) 2 else 1
        val x0 = maxOf(0, (z[0] * p.w).toInt()) and 1.inv(); val y0 = maxOf(0, (z[1] * p.h).toInt()) and 1.inv()
        val w = (minOf(p.w, kotlin.math.ceil(z[2] * p.w).toInt()) - x0) / st; val h = (minOf(p.h, kotlin.math.ceil(z[3] * p.h).toInt()) - y0) / st
        if (w < 16 || h < 16) return
        out.luma(w, h, x0, y0, st, p.w, p.h, p.no) { dst, off ->
            var o = off
            for (y in 0 until h) {
                var i = ((y0 + y * st) * p.w + x0) * 4
                for (x in 0 until w) { dst[o++] = ((54 * (p.px[i + 2].toInt() and 255) + 183 * (p.px[i + 1].toInt() and 255) + 19 * (p.px[i].toInt() and 255)) shr 8).toByte(); i += 4 * st }
            }
        }
    }
}

internal object Scale {
    /** BGRA (stride байтів у рядку) → щільний BGRA dw×dh: до двократного зменшення білінійно, сильніше — усереднення площі. */
    fun bgra(src: ByteArray, sw: Int, sh: Int, stride: Int, dst: ByteArray, off: Int, dw: Int, dh: Int) {
        if (dw >= sw - 1 && dh >= sh - 1 && dw <= sw && dh <= sh) {
            for (y in 0 until dh) System.arraycopy(src, y * stride, dst, off + y * dw * 4, dw * 4)
            return
        }
        var o = off
        if (sw >= dw * 2) {
            val xs = IntArray(dw + 1) { (it.toLong() * sw / dw).toInt() }
            for (y in 0 until dh) {
                val y0 = (y.toLong() * sh / dh).toInt(); val y1 = maxOf(y0 + 1, ((y + 1L) * sh / dh).toInt())
                for (x in 0 until dw) {
                    val x0 = xs[x]; val x1 = maxOf(x0 + 1, xs[x + 1])
                    var b = 0; var g = 0; var r = 0
                    for (yy in y0 until y1) {
                        var p = yy * stride + x0 * 4
                        for (xx in x0 until x1) { b += src[p].toInt() and 255; g += src[p + 1].toInt() and 255; r += src[p + 2].toInt() and 255; p += 4 }
                    }
                    val n = (y1 - y0) * (x1 - x0)
                    dst[o] = (b / n).toByte(); dst[o + 1] = (g / n).toByte(); dst[o + 2] = (r / n).toByte(); dst[o + 3] = -1
                    o += 4
                }
            }
            return
        }
        val xi = IntArray(dw); val xf = IntArray(dw)
        for (x in 0 until dw) {
            val v = (((x + 0.5) * sw / dw - 0.5) * 256).toInt().coerceIn(0, (sw - 1) * 256)
            xi[x] = minOf(v shr 8, sw - 2); xf[x] = v - (xi[x] shl 8)
        }
        for (y in 0 until dh) {
            val v = (((y + 0.5) * sh / dh - 0.5) * 256).toInt().coerceIn(0, (sh - 1) * 256)
            val yi = minOf(v shr 8, sh - 2); val fy = v - (yi shl 8)
            val row = yi * stride
            for (x in 0 until dw) {
                val p = row + xi[x] * 4; val q = p + stride; val fx = xf[x]
                for (c in 0..2) {
                    val top = (src[p + c].toInt() and 255) * (256 - fx) + (src[p + 4 + c].toInt() and 255) * fx
                    val bot = (src[q + c].toInt() and 255) * (256 - fx) + (src[q + 4 + c].toInt() and 255) * fx
                    dst[o + c] = ((top * (256 - fy) + bot * fy) ushr 16).toByte()
                }
                dst[o + 3] = -1
                o += 4
            }
        }
    }
}

/** RTSP для монітора пульта: вмикається ключем --rtsp чи командою «rtsp <порт>»; стан — повідомленням 'R'. */
internal class RtspOutput(private val out: Output) {
    @Volatile private var server: RtspServer? = null
    private val queue = Executors.newSingleThreadExecutor { r -> Thread(r, "rtsp-set").apply { isDaemon = true } }   // прогрів кодера триває секунди

    fun set(port: Int) { queue.execute { setNow(port) } }

    private var noEncoderAt = 0L

    private fun setNow(port: Int) {
        server?.let { if (it.running && it.port == port) { report(); return } }
        server?.stop(); server = null
        if (port <= 0 || port > 65535) { report(); return }
        // програма нагадує про порт щокілька секунд — кодер, якого щойно не знайшли, не пробуємо щоразу
        if (noEncoderAt != 0L && nowMs() - noEncoderAt < 60_000) { report("encoder"); return }
        val enc = H264Encoder.create() ?: run { noEncoderAt = nowMs(); report("encoder"); return }
        val s = RtspServer(enc) { report(it) }
        val err = s.start(port)
        if (err.isNotEmpty()) { if (err == "encoder") noEncoderAt = nowMs(); report(err); return }
        noEncoderAt = 0
        server = s
        report()
    }

    fun report(error: String = "") {
        val s = server
        out.message('R', "{\"port\":${if (s?.running == true) s.port else 0},\"viewers\":${s?.viewers ?: 0},\"encoder\":\"${s?.encoderName ?: "—"}\",\"error\":\"${esc(error)}\"}")
    }
    val viewers: Int get() = server?.viewers ?: 0
    fun wantsFrame(): Boolean = server?.wantsFrame() == true
    fun feed(px: ByteArray, w: Int, h: Int, stride: Int) { server?.feed(px, w, h, stride) }
    fun stop() { server?.stop(); server = null }
}

/** Команда `run`: джерело працює в головному потоці, команди зі stdin — в окремому; кінець вводу — відпускаємо все й виходимо. */
internal class Run(private val args: List<String>, stdout: OutputStream) {
    private fun opt(k: String) = args.indexOf(k).let { if (it >= 0 && it + 1 < args.size) args[it + 1] else "" }

    private val out: Output = opt("--frames").toIntOrNull().let { port ->
        Output(if (port == null) stdout else Socket(InetAddress.getLoopbackAddress(), port).apply { tcpNoDelay = true; sendBufferSize = 4 shl 20 }.getOutputStream())
    }
    private val rtsp = RtspOutput(out)
    private val share = Share(out)
    private val sink = Sink(out, share, rtsp)
    private val audio = Audio(out, share)
    @Volatile var stopping = false; private set
    private val main = Thread.currentThread()

    fun fail(code: String): Nothing {
        share.stop()
        out.status("error", code); out.drain()
        exitProcess(2)
    }

    fun start() {
        opt("--maxw").toIntOrNull()?.let { sink.maxW = maxOf(160, it) }
        share.wanted = opt("--share").ifEmpty { null }
        share.ptz = "--ptz" in args
        thread(isDaemon = true, name = "output") { out.run() }
        thread(isDaemon = true, name = "commands") { commands() }
        out.status("starting")
        opt("--rtsp").toIntOrNull()?.let { rtsp.set(it) }
        val id = opt("--device"); val mode = opt("--mode")
        try {
            when {
                id.startsWith("win:") -> Sources.windows(this, id.removePrefix("win:"), mode, sink, out, share, audio)
                id.startsWith("ndi:") -> Ndi.receive(this, id.removePrefix("ndi:"), mode == "low", sink, out, audio)
                id == "test:bars" -> Sources.test(this, sink, out, share, audio)
                id == "ptz:slate" -> Sources.slate(this, sink, out, share)
                else -> fail("gone")
            }
        } catch (e: Throwable) {
            e.printStackTrace()
            fail("start")
        }
        while (true) Thread.sleep(1000)          // джерело зупинилося на команду — чекаємо, поки потік команд завершить процес
    }

    private fun commands() {
        runCatching {
            val input = System.`in`.bufferedReader(Charsets.UTF_8)
            while (true) {
                val line = input.readLine() ?: break
                val key = line.substringBefore(' '); val rest = line.substringAfter(' ', "").trim()
                val value = rest.toIntOrNull()
                if (audio.command(key, rest)) continue
                when (key) {
                    "preview" -> sink.preview = value != 0
                    "width" -> value?.let { sink.maxW = maxOf(160, it) }
                    "denoise" -> value?.let { sink.denoise = it.coerceIn(0, 3) }
                    "vib" -> value?.let { sink.vib = it.coerceIn(-100, 100) }
                    "raw" -> sink.raw = value == 1
                    "eye" -> value?.let { sink.eye = it.coerceIn(0, 15) }
                    "luma" -> sink.zone = rest.split(' ').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 4 && it[2] > it[0] && it[3] > it[1] }?.toFloatArray()
                    "ptz" -> share.enablePtz(value == 1)
                    "rtsp" -> value?.let { rtsp.set(it) }
                }
            }
        }
        stopping = true
        runCatching { main.join(700) }          // дати джерелу закрити пристрій
        share.stop(); rtsp.stop()
        exitProcess(0)
    }
}

fun main(argv: Array<String>) {
    val args = if (argv.firstOrNull() == "-u") argv.drop(1).map { URLDecoder.decode(it, "UTF-8") } else argv.toList()
    val stdout = FileOutputStream(FileDescriptor.out)
    System.setOut(PrintStream(FileOutputStream(FileDescriptor.err), true, "UTF-8"))          // чужі друки — не в протокол
    when (args.firstOrNull()) {
        "list-ndi" -> { stdout.write(Ndi.listJson(3000).toByteArray(Charsets.UTF_8)); stdout.flush(); exitProcess(0) }
        "faces" -> exitProcess(FacesServer.run(System.`in`, stdout))
        "selftest" -> { SelfTest.run(PrintStream(stdout, true, "UTF-8")); exitProcess(0) }
        "run" -> Run(args, stdout).start()
        else -> { System.err.println("list-ndi | faces | selftest | run --device <id> [--mode <id>] [--maxw N] [--share name] [--ptz] [--rtsp port] [--frames port]"); exitProcess(1) }
    }
}
