// Пошук облич на Windows: команда `faces` помічника — той самий протокол, що в desktop/native/mac/faces.h, а замість Vision —
// модель YuNet (OpenCV Zoo, ліцензія MIT) в ONNX Runtime. Лише знаходить, де обличчя; хто це — не визначає й нічого не зберігає.
package ua.bmpcc.control.desktop.helper

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Обличчя чи частина кадру: частки кадру, початок — зверху зліва. */
internal class FaceBox(val x: Double, val y: Double, val w: Double, val h: Double, val c: Double = 0.0)

internal object FacesServer {
    fun modelFile(): File? = listOfNotNull(System.getProperty("bmpcc.yunet"), System.getProperty("compose.application.resources.dir")?.let { "$it/yunet.onnx" })
        .map(::File).firstOrNull { it.isFile }

    /** Чи є чим шукати (бібліотека й модель) — програма питає, чи показувати режим «Лицо». */
    fun available(): Boolean = modelFile() != null &&
        runCatching { Class.forName("ai.onnxruntime.OrtEnvironment", false, javaClass.classLoader) }.isSuccess

    fun run(input: InputStream, output: OutputStream): Int {
        Thread.currentThread().priority = Thread.NORM_PRIORITY - 1              // відео й NDI важливіші за пошук облич
        fun say(line: String) { output.write((line + "\n").toByteArray()); output.flush() }
        val search = try {
            Searcher(YuNet(modelFile()!!.readBytes())).also { it.run(ByteArray(320 * 240 * 4) { 128.toByte() }, 320, 240, 320 * 4, 0f, 0f, 0f) }
        } catch (e: Throwable) {
            e.printStackTrace()
            say("{\"ready\":false,\"error\":\"onnx\"}")
            return 1
        }
        say("{\"ready\":true}")
        val data = DataInputStream(BufferedInputStream(input, 1 shl 16))
        val head = ByteArray(32)
        var px = ByteArray(0)
        try {
            while (true) {
                data.readFully(head)
                if (String(head, 0, 4, Charsets.US_ASCII) != "BMF1") return 0
                val b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
                val w = b.getInt(4); val h = b.getInt(8); val row = b.getInt(12); val n = b.getInt(16)
                val tx = b.getFloat(20); val ty = b.getFloat(24); val ts = b.getFloat(28)
                if (w < 32 || h < 32 || w > 4096 || h > 4096 || row < w * 4 || row > w * 4 + 256) return 1
                if (px.size != row * h) px = ByteArray(row * h)
                data.readFully(px)
                val tracked = ts > 0 && tx.isFinite() && ty.isFinite() && ts.isFinite()
                val list = search.run(px, w, h, row, if (tracked) tx else 0f, if (tracked) ty else 0f, if (tracked) ts else 0f)
                say("{\"n\":$n,\"faces\":[" + list.joinToString(",") { String.format(Locale.ROOT, "[%.4f,%.4f,%.4f,%.4f,%.2f]", it.x, it.y, it.w, it.h, it.c) } + "]}")
            }
        } catch (e: IOException) {
            return 0                                                            // ввід закрито — виходимо
        }
    }
}

internal class YuNet(model: ByteArray) {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(model, OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(2)
        setInterOpNumThreads(1)
        addConfigEntry("session.intra_op.allow_spinning", "0")          // інакше потоки «крутяться» між кадрами й гріють процесор
    })
    private val inputName = session.inputNames.first()
    private val data = FloatArray(3 * SIZE * SIZE)

    /** Обличчя в частині [part] кадру. Вхід моделі — рівно SIZE×SIZE: частину кладемо в лівий верхній кут, решта — нулі. */
    fun detect(px: ByteArray, w: Int, h: Int, rowBytes: Int, part: FaceBox): List<FaceBox> {
        val x0 = (part.x * w).roundToInt().coerceIn(0, w - 32); val y0 = (part.y * h).roundToInt().coerceIn(0, h - 32)
        val cw = max(32, min(w - x0, (part.w * w).roundToInt())); val ch = max(32, min(h - y0, (part.h * h).roundToInt()))
        val k = min(2.0, min(SIZE.toDouble() / cw, SIZE.toDouble() / ch))            // дрібну вирізку — не більш як удвічі
        val rw = (cw * k).toInt().coerceIn(1, SIZE); val rh = (ch * k).toInt().coerceIn(1, SIZE)
        val n = SIZE * SIZE
        data.fill(0f)
        // порядок каналів моделі — B, G, R, значення 0…255
        if (k <= 1.0) {                                                              // зменшення — усереднення площі
            val xs = IntArray(rw + 1) { x0 + min(cw, (it / k).toInt()) }
            for (y in 0 until rh) {
                val sy0 = y0 + min(ch - 1, (y / k).toInt()); val sy1 = max(sy0 + 1, y0 + min(ch, ((y + 1) / k).toInt()))
                for (x in 0 until rw) {
                    val sx0 = min(xs[x], x0 + cw - 1); val sx1 = max(sx0 + 1, xs[x + 1])
                    var b = 0; var g = 0; var r = 0
                    for (sy in sy0 until sy1) {
                        var p = sy * rowBytes + sx0 * 4
                        for (sx in sx0 until sx1) { b += px[p].toInt() and 255; g += px[p + 1].toInt() and 255; r += px[p + 2].toInt() and 255; p += 4 }
                    }
                    val count = ((sy1 - sy0) * (sx1 - sx0)).toFloat()
                    val at = y * SIZE + x
                    data[at] = b / count; data[n + at] = g / count; data[2 * n + at] = r / count
                }
            }
        } else {                                                                     // збільшення — білінійне
            val left = IntArray(rw); val part2 = FloatArray(rw)
            for (x in 0 until rw) { val f = ((x + 0.5) / k - 0.5).coerceIn(0.0, cw - 1.0); left[x] = f.toInt(); part2[x] = (f - left[x]).toFloat() }
            for (y in 0 until rh) {
                val f = ((y + 0.5) / k - 0.5).coerceIn(0.0, ch - 1.0)
                val top = f.toInt(); val ty = (f - top).toFloat()
                val row0 = (y0 + top) * rowBytes; val row1 = (y0 + min(top + 1, ch - 1)) * rowBytes
                for (x in 0 until rw) {
                    val a = (x0 + left[x]) * 4; val b = (x0 + min(left[x] + 1, cw - 1)) * 4; val tx = part2[x]
                    val at = y * SIZE + x
                    for (c in 0 until 3) {
                        val up = (px[row0 + a + c].toInt() and 255) * (1 - tx) + (px[row0 + b + c].toInt() and 255) * tx
                        val down = (px[row1 + a + c].toInt() and 255) * (1 - tx) + (px[row1 + b + c].toInt() and 255) * tx
                        data[c * n + at] = up + (down - up) * ty
                    }
                }
            }
        }
        val found = ArrayList<FaceBox>()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { out ->
                fun values(name: String): FloatBuffer = (out.get(name).get() as OnnxTensor).floatBuffer
                for (stride in intArrayOf(8, 16, 32)) {
                    val cls = values("cls_$stride"); val obj = values("obj_$stride"); val box = values("bbox_$stride")
                    val cols = SIZE / stride
                    for (r in 0 until cols) for (c in 0 until cols) {
                        val i = r * cols + c
                        val score = sqrt(cls.get(i).coerceIn(0f, 1f) * obj.get(i).coerceIn(0f, 1f))
                        if (score < THRESHOLD) continue
                        val cx = (c + box.get(i * 4)) * stride; val cy = (r + box.get(i * 4 + 1)) * stride
                        val bw = exp(box.get(i * 4 + 2)) * stride; val bh = exp(box.get(i * 4 + 3)) * stride
                        found.add(FaceBox((x0 + (cx - bw / 2) / k) / w, (y0 + (cy - bh / 2) / k) / h, bw / k / w, bh / k / h, score.toDouble()))
                    }
                }
            }
        }
        // з кількох рамок на одному обличчі лишаємо найвпевненішу
        val kept = ArrayList<FaceBox>()
        for (f in found.sortedByDescending { it.c }) if (kept.none { iou(it, f) > 0.3 }) kept.add(f)
        return kept
    }

    private fun iou(a: FaceBox, b: FaceBox): Double {
        val ix = min(a.x + a.w, b.x + b.w) - max(a.x, b.x); val iy = min(a.y + a.h, b.y + b.h) - max(a.y, b.y)
        if (ix <= 0 || iy <= 0) return 0.0
        return ix * iy / (a.w * a.h + b.w * b.h - ix * iy)
    }

    private companion object { const val THRESHOLD = 0.7f; const val SIZE = 640 }
}

/** Де шукати (як у faces.h): увесь кадр і дві з квадратних частин по колу — або квадрат навколо того, за ким стежать. */
internal class Searcher(private val net: YuNet) {
    private companion object { const val SMALL = 0.14f }       // більше обличчя видно й по всьому кадру
    private var seen: Array<List<FaceBox>> = emptyArray()       // знайдене в частинах кадру під час останнього їх огляду
    private var next = 0
    private var width = 0
    private var height = 0

    private fun tiles(w: Int, h: Int): List<FaceBox> {
        val side = 0.6; val aspect = w.toDouble() / h
        val sw = min(1.0, side / aspect)
        val cols = max(1, ceil((aspect - 0.2 * side) / (0.8 * side)).toInt())
        val rows = max(1, ceil((1.0 - 0.2 * side) / (0.8 * side)).toInt())
        return List(rows * cols) { i ->
            val r = i / cols; val c = i % cols
            FaceBox(if (cols > 1) (1.0 - sw) * c / (cols - 1) else (1.0 - sw) / 2, if (rows > 1) (1.0 - side) * r / (rows - 1) else (1.0 - side) / 2, sw, side)
        }
    }

    private fun around(x: Double, y: Double, s: Double, w: Int, h: Int): FaceBox {
        val side = min(1.0, max(0.35, 4.0 * s))
        val pw = min(1.0, side / (w.toDouble() / h))
        return FaceBox((x - pw / 2).coerceIn(0.0, 1.0 - pw), (y - side / 2).coerceIn(0.0, 1.0 - side), pw, side)
    }

    private fun same(a: FaceBox, b: FaceBox): Boolean {
        val ix = min(a.x + a.w, b.x + b.w) - max(a.x, b.x); val iy = min(a.y + a.h, b.y + b.h) - max(a.y, b.y)
        return ix > 0 && iy > 0 && ix * iy > 0.5 * min(a.w * a.h, b.w * b.h)
    }

    private var rest: List<FaceBox> = emptyList()               // стеження: інші люди — з останнього огляду всього кадру
    private var turn = 0

    fun run(px: ByteArray, w: Int, h: Int, rowBytes: Int, tx: Float, ty: Float, ts: Float): List<FaceBox> {
        val all = tiles(w, h); val whole = FaceBox(0.0, 0.0, 1.0, 1.0)
        val resized = w != width || h != height
        if (resized || ts > 0 || seen.size != all.size) seen = Array(all.size) { emptyList() }
        if (resized || ts <= 0) { rest = emptyList(); turn = 0 }
        width = w; height = h
        val found = ArrayList<FaceBox>()
        fun add(list: List<FaceBox>) { for (f in list) if (found.none { same(it, f) }) found.add(f) }
        if (ts > 0) {
            // Стежимо: своє обличчя — щоразу, увесь кадр заради решти — кожного третього разу або одразу, щойно свого на місці немає
            add(net.detect(px, w, h, rowBytes, around(tx.toDouble(), ty.toDouble(), ts.toDouble(), w, h)))
            val own = found.any { hypot((it.x + it.w / 2 - tx) * w / h, it.y + it.h / 2 - ty) < 0.8 * ts + 0.02 }
            if (!own || turn++ % 3 == 0) {
                val near = found.size
                add(net.detect(px, w, h, rowBytes, whole))
                // свого немає — може, з’явилось деінде, а дрібного по всьому кадру не видно: ще по дві частини по колу (25.12.2026, як у faces.h)
                if (!own && ts < SMALL) repeat(min(2, all.size)) { add(net.detect(px, w, h, rowBytes, all[next % all.size])); next++ }
                rest = found.subList(near, found.size).toList()
                if (!own) turn = 0
            } else add(rest)
        } else {
            add(net.detect(px, w, h, rowBytes, whole))
            repeat(min(2, all.size)) { val i = next % all.size; next++; seen[i] = net.detect(px, w, h, rowBytes, all[i]) }
            seen.forEach { add(it) }
        }
        return found.sortedByDescending { it.h }
    }
}
