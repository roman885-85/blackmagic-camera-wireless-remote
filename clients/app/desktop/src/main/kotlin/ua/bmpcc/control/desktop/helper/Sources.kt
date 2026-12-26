// Джерела кадрів помічника: пристрої Windows (openpnp-capture, DirectShow), звук карти Blackmagic, тестова таблиця й
// заставка для пульта.
package ua.bmpcc.control.desktop.helper

import com.sun.jna.Memory
import org.openpnp.capture.library.CapFormatInfo
import org.openpnp.capture.library.OpenpnpCaptureLibrary
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.abs

internal object Sources {
    fun isBlackmagic(name: String) = name.contains("decklink", true) || name.contains("blackmagic", true)

    // ------------------------------------------------------------------------------------------------------- Windows
    /** openpnp віддає частоту цілим числом: 29,97 → 29 тощо. */
    private fun rate(fps: Int): Pair<Int, Int> = when (fps) { 23 -> 24000 to 1001; 29 -> 30000 to 1001; 59 -> 60000 to 1001; else -> maxOf(1, fps) to 1 }

    fun windows(run: Run, uid: String, mode: String, sink: Sink, out: Output, share: Share, sound: Audio) {
        val lib = OpenpnpCaptureLibrary.INSTANCE
        val ctx = lib.Cap_createContext() ?: run.fail("start")
        try {
            val dev = (0 until lib.Cap_getDeviceCount(ctx)).firstOrNull { lib.Cap_getDeviceUniqueID(ctx, it).getString(0, "UTF-8") == uid } ?: run.fail("gone")
            val card = isBlackmagic(lib.Cap_getDeviceName(ctx, dev).getString(0, "UTF-8"))
            val formats = (0 until lib.Cap_getNumFormats(ctx, dev)).map { i -> CapFormatInfo().also { lib.Cap_getFormatInfo(ctx, dev, i, it) } }
            fun weight(i: Int) = formats[i].width.toLong() * formats[i].height * 1000 + formats[i].fps
            val chosen = mode.toIntOrNull()?.takeIf { it in formats.indices }
            // Карта Blackmagic через DirectShow формат входу сама не визначає: в «Авто» перебираємо поширені, доки не піде сигнал
            val scan: List<Int> = when {
                chosen != null -> listOf(chosen)
                card -> listOf(1080 to 25, 1080 to 30, 1080 to 29, 1080 to 50, 1080 to 60, 1080 to 59, 1080 to 24, 1080 to 23, 720 to 50, 720 to 60, 720 to 59)
                    .mapNotNull { (h, fps) -> formats.indices.firstOrNull { formats[it].height == h && formats[it].fps == fps } }
                else -> emptyList()
            }.ifEmpty {
                listOfNotNull(formats.indices.filter { formats[it].width <= 1920 && formats[it].fps >= 24 }.maxByOrNull(::weight) ?: formats.indices.firstOrNull())
            }
            if (scan.isEmpty()) run.fail("mode")
            var at = 0
            var audio = false
            var silent = false
            var opened = false
            var refused = 0
            while (!run.stopping) {
                val f = formats[scan[at]]
                val stream = lib.Cap_openStream(ctx, dev, scan[at])
                if (stream < 0) {
                    // «зайнятий» — лише коли не відкрився жоден із форматів
                    if (!opened && ++refused >= scan.size) run.fail(if (card) "busy" else "start")
                    at = (at + 1) % scan.size; Thread.sleep(200); continue
                }
                opened = true
                share.start()
                if (card && !audio) { audio = true; cardAudio(run, sound) }
                val w = f.width; val h = f.height; val bytes = w * h * 3
                val mem = Memory(bytes.toLong()); val rgb = ByteArray(bytes); val bgra = ByteArray(w * h * 4)
                val (n, d) = rate(f.fps)
                var last = 0L; var running = false
                val t0 = nowMs()
                while (!run.stopping) {
                    if (lib.Cap_hasNewFrame(ctx, stream) != 1) {
                        val quiet = nowMs() - maxOf(last, t0)
                        if (scan.size > 1 && quiet > (if (running) 2500 else 900)) break           // інший формат на вході — шукаємо далі
                        if (!silent && quiet > 2500) { silent = true; running = false; out.status("nosignal") }
                        Thread.sleep(3); continue
                    }
                    if (lib.Cap_captureFrame(ctx, stream, mem, bytes) != 0) { Thread.sleep(3); continue }
                    last = nowMs()
                    if (!running) { running = true; silent = false; out.status("running", "", "$w×$h") }
                    if (!sink.wants) continue
                    mem.read(0, rgb, 0, bytes)
                    var s = 0; var o = 0
                    while (s < bytes) { bgra[o] = rgb[s + 2]; bgra[o + 1] = rgb[s + 1]; bgra[o + 2] = rgb[s]; bgra[o + 3] = -1; s += 3; o += 4 }
                    sink.video(bgra, w, h, w * 4, n, d)
                }
                lib.Cap_closeStream(ctx, stream)
                mem.close()
                if (scan.size > 1) {
                    at = (at + 1) % scan.size
                    if (at == 0 && !silent) { silent = true; out.status("nosignal") }
                }
            }
        } finally { lib.Cap_releaseContext(ctx) }
    }

    // ------------------------------------------------------------------------------------------------------- звук карти
    /** Назви звукових входів Blackmagic (для самоперевірки). */
    fun cardMixers() = SoundInputs.list().filter { isBlackmagic(it.name) }

    /** Звук карти (канали 1–2): рівні в програму, сам звук — у роздавання NDI. */
    private fun cardAudio(run: Run, sound: Audio) {
        thread(isDaemon = true, name = "card-audio") {
            runCatching {
                val info = cardMixers().firstOrNull() ?: return@thread
                SoundInputs.read(info, { !run.stopping }) { x, n -> if (sound.embedded) sound.feed(x, n, 2, 48000) }
            }.onFailure { it.printStackTrace() }
        }
    }

    // ------------------------------------------------------------------------------------------------------- тестова таблиця
    fun test(run: Run, sink: Sink, out: Output, share: Share, sound: Audio) {
        fun env(k: String, d: Int) = System.getenv(k)?.toIntOrNull()?.takeIf { it > 0 } ?: d
        val w = env("BMPCC_TEST_W", 1280) and 1.inv(); val h = env("BMPCC_TEST_H", 720) and 1.inv(); val fps = env("BMPCC_TEST_FPS", 25)
        val px = IntArray(w * h); val bytes = ByteArray(w * h * 4)
        val bars = intArrayOf(0xC0C0C0, 0xC0C000, 0x00C0C0, 0x00C000, 0xC000C0, 0xC00000, 0x0000C0)
        out.status("running", "", "test $w×$h")
        share.start()
        val tone = env("BMPCC_TEST_TONE", 0) > 0; val k = 48000 / fps; val wave = FloatArray(k * 2); var ph = 0L       // 1 кГц: канал 1 — −20 дБ, канал 2 — −30 дБ
        var next = System.nanoTime(); var n = 0L
        while (!run.stopping) {
            if (tone && sound.embedded) {
                for (i in 0 until k) { val q = kotlin.math.sin(ph++ * 2 * Math.PI * 1000 / 48000).toFloat(); wave[2 * i] = q * 0.1f; wave[2 * i + 1] = q * 0.0316f }
                sound.feed(wave, k, 2, 48000)
            }
            val line = (n * 8 % w).toInt()
            for (y in 0 until h) for (x in 0 until w) {
                var c = if (y < h * 3 / 4) bars[x * 7 / w] else (x * 255 / w) * 0x010101
                if (abs(x - line) < 6) c = 0xFFFFFF
                if ((x == w / 2 || y == h / 2) && abs(x - w / 2) < 120 && abs(y - h / 2) < 120) c = 0
                px[y * w + x] = c or (0xFF shl 24)
            }
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(px)
            sink.video(bytes, w, h, w * 4, fps, 1)
            n++
            next += 1_000_000_000L / fps
            sleepUntil(next)
        }
    }

    private fun sleepUntil(nanos: Long) { val ms = (nanos - System.nanoTime()) / 1_000_000; if (ms > 0) Thread.sleep(ms) }

    // ------------------------------------------------------------------------------------------------------- заставка для пульта
    /** Кадр заставки (ті самі кольори й написи, що на Mac). */
    fun slateFrame(img: BufferedImage, ndi: Boolean, blink: Boolean) {
        val w = img.width; val h = img.height
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(14, 19, 28); g.fillRect(0, 0, w, h)
        g.color = Color(51, 140, 242); g.stroke = BasicStroke(4f); g.drawRect(12, 12, w - 24, h - 24)
        fun text(s: String, size: Int, y: Double, color: Color) {
            g.font = Font(Font.SANS_SERIF, Font.PLAIN, size); g.color = color
            g.drawString(s, (w - g.fontMetrics.stringWidth(s)) / 2, y.toInt())
        }
        text("BMPCC Control", 46, h * 0.44, Color(242, 242, 247))
        text(if (ndi) "NDI PTZ" else "PTZ", 30, h * 0.58, Color(102, 191, 255))
        text("відео вимкнене — оберіть пристрій на «Зйомці»", 20, h * 0.72, Color(166, 179, 199))
        g.color = if (blink) Color(51, 230, 102) else Color(26, 102, 51); g.fillOval(w - 52, 32, 20, 20)
        g.dispose()
    }

    /** Коли сплиттера немає, а пульт треба підключити (NDI чи RTSP): джерело віддає маленьку заставку. */
    fun slate(run: Run, sink: Sink, out: Output, share: Share) {
        val img = BufferedImage(640, 360, BufferedImage.TYPE_INT_RGB)
        val px = (img.raster.dataBuffer as DataBufferInt).data
        val bytes = ByteArray(px.size * 4)
        val ints = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        out.status("running", "", "PTZ")
        share.start()
        var next = System.nanoTime(); var n = 0L
        while (!run.stopping) {
            slateFrame(img, share.live, n % 2 == 1L)
            ints.rewind(); ints.put(px)
            sink.video(bytes, img.width, img.height, img.width * 4, 2, 1)
            n++
            next += (if (sink.rtsp.viewers > 0) 100 else 500) * 1_000_000L          // декодеру пульта потрібен рівний потік
            sleepUntil(next)
        }
    }
}
