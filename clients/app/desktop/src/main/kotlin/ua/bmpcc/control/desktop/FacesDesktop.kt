package ua.bmpcc.control.desktop

import ua.bmpcc.control.core.Json
import ua.bmpcc.control.core.arr
import ua.bmpcc.control.core.obj
import ua.bmpcc.control.ui.Face
import ua.bmpcc.control.ui.FaceFinder
import ua.bmpcc.control.ui.Faces
import java.io.BufferedReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Пошук облич (08.12.2026): команда `faces` помічника (Mac — Vision, Windows — YuNet) — окремий процес, тож його збій не
 * зачіпає захоплення й NDI. Запускається з першим кадром, без кадрів [IDLE_NS] — завершується. Відео його ніколи не чекає: кадр беремо, лише
 * коли попередній уже оброблено й минув проміжок; тут же копіюємо (4K — зменшуємо до [MAX_W]), а пише й читає окремий
 * потік. 1080p віддаємо цілим: у зменшеному вдвічі кадрі дрібне обличчя (людина здалеку) уже не знаходиться.
 */
internal class HelperFaces(private val helper: () -> CaptureHelper?) : FaceFinder {
    @Volatile override var latest: Faces? = null; private set
    /** Скільки пошуків відповіли (для перевірок). */
    @Volatile var answers = 0L; private set

    private val lock = Object()
    private var frame = ByteArray(0)                      // зменшений кадр; пише offer, коли !busy, читає потік, коли busy
    private var fw = 0
    private var fh = 0
    private var tx = 0f
    private var ty = 0f
    private var ts = 0f
    private var busy = false
    private var sentAt = System.nanoTime() - 1_000_000_000L
    private var closed = false
    private var worker: Thread? = null
    @Volatile private var proc: Process? = null
    private var failures = 0
    private var calm = 0                                  // пошуків поспіль, що бачили те саме на тих самих місцях

    override fun offer(bgra: ByteArray, w: Int, h: Int, rowBytes: Int, x: Float, y: Float, size: Float) {
        synchronized(lock) {
            val now = System.nanoTime()
            if (closed || failures >= MAX_FAILURES) return
            if (busy) { if (now - sentAt > HANG_NS) proc?.destroyForcibly(); return }     // помічник завис — запуститься знову
            val gap = if (size > 0f) GAP_OWN_NS else if (calm >= CALM) GAP_CALM_NS else GAP_NS
            if (now - sentAt < gap) return
            val k = (w + MAX_W - 1) / MAX_W
            val ow = w / k; val oh = h / k
            if (ow < 64 || oh < 64) return
            if (frame.size != ow * oh * 4) frame = ByteArray(ow * oh * 4)
            shrink(bgra, rowBytes, k, ow, oh)
            fw = ow; fh = oh; tx = x; ty = y; ts = size
            busy = true; sentAt = now
            if (worker == null) worker = thread(isDaemon = true, name = "bmpcc-faces") { work() }
            lock.notifyAll()
        }
    }

    override fun close() {
        synchronized(lock) { closed = true; lock.notifyAll() }
        proc?.destroy()
    }

    /** Зменшення в [k] разів із усередненням (k = 1 — копія). */
    private fun shrink(src: ByteArray, rb: Int, k: Int, w: Int, h: Int) {
        val dst = frame
        if (k == 1) { for (y in 0 until h) System.arraycopy(src, y * rb, dst, y * w * 4, w * 4); return }
        val n = k * k
        var o = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                var p = y * k * rb + x * k * 4
                var b = 0; var g = 0; var r = 0
                for (dy in 0 until k) {
                    var q = p
                    for (dx in 0 until k) { b += src[q].toInt() and 255; g += src[q + 1].toInt() and 255; r += src[q + 2].toInt() and 255; q += 4 }
                    p += rb
                }
                dst[o] = (b / n).toByte(); dst[o + 1] = (g / n).toByte(); dst[o + 2] = (r / n).toByte(); dst[o + 3] = -1
                o += 4
            }
        }
    }

    private fun work() {
        var p: Process? = null
        var answer: BufferedReader? = null
        var n = 0
        try {
            while (true) {
                synchronized(lock) {
                    val until = System.nanoTime() + IDLE_NS
                    while (!busy && !closed && System.nanoTime() < until) lock.wait(500)
                    if (closed || !busy) { worker = null; return }
                }
                try {
                    if (p == null || !p.isAlive) {
                        val h = helper() ?: error("no helper")
                        p = h.builder(listOf("faces")).start()
                        proc = p
                        answer = p.inputStream.bufferedReader()
                        check(answer.readLine()?.contains("\"ready\":true") == true) { "not ready" }
                    }
                    val head = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
                    head.put("BMF1".toByteArray()).putInt(fw).putInt(fh).putInt(fw * 4).putInt(++n).putFloat(tx).putFloat(ty).putFloat(ts)
                    p.outputStream.write(head.array()); p.outputStream.write(frame, 0, fw * fh * 4); p.outputStream.flush()
                    val line = answer!!.readLine() ?: error("gone")
                    publish(line)
                    synchronized(lock) { failures = 0; busy = false }
                } catch (e: Exception) {
                    p?.destroyForcibly(); p = null
                    synchronized(lock) { failures++; busy = false }
                }
            }
        } finally {
            p?.let { quit(it) }
        }
    }

    private fun publish(line: String) {
        val j = Json.parse(line).obj()
        if (j["error"] != null) error("vision")
        val aspect = fw.toFloat() / fh
        val list = j["faces"].arr().map { it.arr() }.filter { it.size >= 4 }.map { f ->
            val v = f.map { (it as? Double ?: 0.0).toFloat() }                    // x, y, w, h — у частках кадру
            Face(v[0] + v[2] / 2, v[1] + v[3] / 2, v[2] * aspect, v[3])
        }
        calm = if (ts <= 0f && alike(latest?.list, list)) calm + 1 else 0
        answers++
        latest = Faces(list, answers, System.nanoTime(), if (ts > 0f) tx else Float.NaN, if (ts > 0f) ty else Float.NaN, sentAt)
    }

    /** Те саме, що й минулого разу: стільки ж облич і кожне майже на тому ж місці (до сьомої частини своєї висоти). */
    private fun alike(a: List<Face>?, b: List<Face>): Boolean = a != null && a.size == b.size &&
        b.all { f -> a.any { abs(it.cy - f.cy) < f.h / 7 && abs(it.cx - f.cx) < f.h / 7 && abs(it.h - f.h) < f.h / 6 } }

    /** Кінець вводу — помічник виходить сам; не вийшов — примусово. */
    private fun quit(p: Process) {
        runCatching { p.outputStream.close() }
        if (!p.waitFor(1500, TimeUnit.MILLISECONDS)) p.destroyForcibly()
    }

    private companion object {
        const val MAX_W = 2048
        const val MAX_FAILURES = 3
        const val GAP_NS = 200_000_000L                   // рамки на екрані, коли люди рухаються: 5 разів на секунду
        const val GAP_CALM_NS = 450_000_000L              // нічого не міняється (стоять, порожній зал) — удвічі рідше
        const val CALM = 6
        const val GAP_OWN_NS = 110_000_000L               // стеження за обличчям: ~9 разів
        const val HANG_NS = 15_000_000_000L
        const val IDLE_NS = 20_000_000_000L
    }
}
