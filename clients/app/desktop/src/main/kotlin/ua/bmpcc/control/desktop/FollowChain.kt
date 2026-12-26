package ua.bmpcc.control.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import ua.bmpcc.control.core.Discovery
import ua.bmpcc.control.core.EyeShot
import ua.bmpcc.control.core.Json
import ua.bmpcc.control.core.LensFocus
import ua.bmpcc.control.core.num
import ua.bmpcc.control.core.obj
import ua.bmpcc.control.ui.AfShape
import ua.bmpcc.control.ui.AppState
import ua.bmpcc.control.ui.FollowPhase
import ua.bmpcc.control.ui.HeadPics
import ua.bmpcc.control.ui.RoiAnalyzer
import ua.bmpcc.control.ui.VideoBackend
import ua.bmpcc.control.ui.VideoDevice
import ua.bmpcc.control.ui.VideoHost
import ua.bmpcc.control.ui.VideoSession
import ua.bmpcc.control.ui.Roi
import ua.bmpcc.control.ui.followLog
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.net.URL
import java.util.Random
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tan
import kotlin.system.exitProcess

// Стеження головою цілком, без камери й заліза: зала (справжній кадр), у ній ходить людина (знімок, вирізаний із рожевого тла) →
// RoiAnalyzer (обличчя шукає справжній помічник) → HeadFollow → HeadCtl → зв’язок із мостом → ІМІТАТОР моста з рушієм справжньої
// прошивки й моделлю голови → камера дивиться туди, куди голова повернулась насправді, із запізненням 0,1 с.
//   node clients/tools/mock-bridge.mjs 8799 &   ./gradlew followChain -Pphoto=/зала.png -Pface=/портрет.jpg -Ponly=walk [-Pout=/папка]
private const val W = 960
private const val H = 540
private const val LAG = 0.10
private const val SHUT = 0.3

private class FcPic(val w: Int, val h: Int, val px: IntArray)                 // ARGB
private fun scaled(img: BufferedImage, w: Int, h: Int): FcPic {
    var cur = img                                                            // удвічі за раз: без сходинок і мерехтіння
    while (cur.width > w * 2) cur = shrink(cur, cur.width / 2, cur.height / 2)
    val r = shrink(cur, w, h); return FcPic(w, h, r.getRGB(0, 0, w, h, null, 0, w))
}
private fun shrink(a: BufferedImage, w: Int, h: Int) = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { b ->
    val g = b.createGraphics(); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(a, 0, 0, w, h, null); g.dispose()
}

/** Рядки [n] — у кілька потоків: кадр має встигати за 33 мс. */
private inline fun rows(n: Int, step: Int = 12, crossinline f: (Int, Int) -> Unit) = java.util.stream.IntStream.range(0, (n + step - 1) / step).parallel().forEach { f(it * step, min(n, (it + 1) * step)) }

/** Розмити шар RGBA ([w]×[h]): прямокутне вікно з дробовим радіусом [r], а вздовж — ще й змаз руху завдовжки [run] точок. */
private class FcBlur {
    private var tmp = FloatArray(0)
    private fun across(a: FloatArray, o: FloatArray, w: Int, h: Int, r: Double) {
        val n = r.toInt(); val f = (r - n).toFloat(); val k = 1f / (2 * r + 1).toFloat()
        rows(h) { y0, y1 -> for (y in y0 until y1) { val b = y * w * 4
            for (c in 0..3) {
                var s = 0f; for (i in -n..n) s += a[b + i.coerceIn(0, w - 1) * 4 + c]
                for (x in 0 until w) { o[b + x * 4 + c] = (s + f * (a[b + (x - n - 1).coerceAtLeast(0) * 4 + c] + a[b + (x + n + 1).coerceAtMost(w - 1) * 4 + c])) * k; s += a[b + (x + n + 1).coerceAtMost(w - 1) * 4 + c] - a[b + (x - n).coerceAtLeast(0) * 4 + c] }
            } } }
    }
    private fun columns(a: FloatArray, o: FloatArray, w: Int, h: Int, r: Double) {
        val n = r.toInt(); val f = (r - n).toFloat(); val k = 1f / (2 * r + 1).toFloat(); val m = w * 4; val s = FloatArray(m)
        rows(m, 256) { x0, x1 ->
            for (i in -n..n) { val q = i.coerceIn(0, h - 1) * m; for (x in x0 until x1) s[x] += a[q + x] }
            for (y in 0 until h) { val p = (y - n - 1).coerceAtLeast(0) * m; val q = (y + n + 1).coerceAtMost(h - 1) * m; val z = (y - n).coerceAtLeast(0) * m; val b = y * m
                for (x in x0 until x1) { o[b + x] = (s[x] + f * (a[p + x] + a[q + x])) * k; s[x] += a[q + x] - a[z + x] } }
        }
    }
    fun soften(a: FloatArray, w: Int, h: Int, r: Double, run: Double) {
        if (tmp.size < w * h * 4) tmp = FloatArray(w * h * 4)
        if (r > 0.02) { across(a, tmp, w, h, r); columns(tmp, a, w, h, r) }
        if (run > 1.02) { across(a, tmp, w, h, (run - 1) / 2); System.arraycopy(tmp, 0, a, 0, w * h * 4) }
    }
}

/** Людина: портрет без рожевого тла, нижче — «штани» до підлоги; [turned] — обличчя закрите волоссям (відвернулась). */
internal class FcFigure(file: File, val faceDeg: Double) {
    private val front: List<FcPic>; private val rear: List<FcPic>             // той самий знімок, щоразу в √2 разів менший
    /** Обличчя на знімку (частки його ширини й висоти) і висота всієї постаті у висотах знімка. */
    private val fx = 0.418 + 0.139 / 2; private val fy = 0.232 + 0.247 / 2; private val fh = 0.247; private val tall = 2.1
    init {
        val img = ImageIO.read(file); val mw = 1280; val mh = 720; val q0 = scaled(img, mw, mh).px
        fun pink(c: Int): Boolean { val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255; return r > 150 && r - g in 8..75 && b - g in 2..60 && r - b < 45 }
        val bg = BooleanArray(mw * mh); val q = ArrayDeque<Int>()             // тло — рожеве, що сполучене з краями
        fun push(i: Int) { if (!bg[i] && pink(q0[i])) { bg[i] = true; q.addLast(i) } }
        for (x in 0 until mw) push(x); for (y in 0 until mh) { push(y * mw); push(y * mw + mw - 1) }
        while (q.isNotEmpty()) { val i = q.removeFirst(); val x = i % mw; val y = i / mw; if (x > 0) push(i - 1); if (x < mw - 1) push(i + 1); if (y > 0) push(i - mw); if (y < mh - 1) push(i + mw) }
        val w = img.width.coerceIn(1280, 1920); val h = w * 9 / 16; val p = scaled(img, w, h).px; val out = BufferedImage(w, (h * tall).toInt(), BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until h) for (x in 0 until w) if (!bg[(y * mh / h) * mw + x * mw / w]) out.setRGB(x, y, p[y * w + x] or (255 shl 24))
        val r = Random(4)
        for (y in h until out.height) for (x in (0.40 * w).toInt() until (0.64 * w).toInt()) { val v = 38 + r.nextInt(14) + (if (abs(x - 0.52 * w) < 6) -20 else 0); out.setRGB(x, y, 255 shl 24 or (v shl 16) or (v shl 8) or (v + 12)) }
        val back = BufferedImage(out.width, out.height, BufferedImage.TYPE_INT_ARGB).also { b -> b.createGraphics().apply { drawImage(out, 0, 0, null); dispose() }
            for (y in 0 until h) for (x in 0 until w) { val u = (x / w.toDouble() - fx) / 0.085; val v = (y / h.toDouble() - fy) / 0.165; if (u * u + v * v < 1) b.setRGB(x, y, out.getRGB((x - 0.075 * w).toInt().coerceAtLeast(0), (y + 0.30 * h).toInt().coerceAtMost(h - 1)) or (255 shl 24)) } }
        fun steps(a: BufferedImage) = (0..10).map { val k = Math.pow(2.0, -it / 2.0); if (it == 0) FcPic(a.width, a.height, a.getRGB(0, 0, a.width, a.height, null, 0, a.width)) else scaled(a, (a.width * k).roundToInt(), (a.height * k).roundToInt()) }
        front = steps(out); rear = steps(back)
    }
    private var layer = FloatArray(0); private val lens = FcBlur()
    /** Де обличчя буде на кадрі: висота в точках, коли на градус [ppd] точок. */
    fun faceHigh(ppd: Double) = faceDeg * ppd
    /**
     * Намалювати так, щоб центр обличчя був у ([x], [y]) точок кадру; [ppd] — точок кадру на градус; [blur] — радіус розмиття об’єктивом,
     * [run] — змаз від руху вбік, точок; [flip] — дзеркально й в іншому вбранні (друга людина).
     */
    fun draw(out: ByteArray, x: Double, y: Double, ppd: Double, turned: Boolean, cw: Int = W, ch: Int = H, blur: Double = 0.0, run: Double = 0.0, flip: Boolean = false) {
        val ph = faceDeg / fh * ppd; val pw = ph * 16 / 9                     // розмір знімка в точках кадру
        val all = if (turned) rear else front; val s = all[(2 * Math.log(all[0].w / pw) / Math.log(2.0)).toInt().coerceIn(0, all.size - 1)]; val k = s.w / pw
        val x0 = x - (if (flip) 1 - fx else fx) * pw; val y0 = y - fy * ph; val m = (blur * 2 + run / 2 + 2).toInt()
        val l = max(0, x0.toInt() - m); val t = max(0, y0.toInt() - m); val r = min(cw, (x0 + pw).toInt() + m); val b = min(ch, (y0 + ph * tall).toInt() + m); val lw = r - l; val lh = b - t; if (lw < 4 || lh < 4) return
        if (layer.size < lw * lh * 4) layer = FloatArray(lw * lh * 4) else layer.fill(0f, 0, lw * lh * 4)
        val layer = layer; rows(lh) { j0, j1 -> for (j in j0 until j1) { val sy = (j + t - y0) * k; if (sy < 0) continue; val iy = sy.toInt(); if (iy >= s.h - 1) break; val v = (sy - iy).toFloat()
            for (i in 0 until lw) {
                val sx = ((i + l - x0) * k).let { if (flip) s.w - 1 - it else it }; if (sx < 0) continue; val ix = sx.toInt(); if (ix >= s.w - 1) continue; val u = (sx - ix).toFloat(); val o = (j * lw + i) * 4
                for (n in 0..3) { val c = s.px[(iy + n / 2) * s.w + ix + n % 2]; val q = (if (n % 2 == 1) u else 1 - u) * (if (n / 2 == 1) v else 1 - v) * (c ushr 24) / 255f; layer[o] += q * (c and 255); layer[o + 1] += q * (c shr 8 and 255); layer[o + 2] += q * (c shr 16 and 255); layer[o + 3] += q }
                if (flip && j + t > y0 + ph * 0.52) { layer[o] *= 0.45f; layer[o + 1] *= 0.8f }
            } } }
        lens.soften(layer, lw, lh, blur, run)
        rows(lh) { j0, j1 -> for (j in j0 until j1) for (i in 0 until lw) { val p = (j * lw + i) * 4; val al = layer[p + 3]; if (al < 0.01f) continue; val o = ((j + t) * cw + i + l) * 4; for (c in 0..2) out[o + c] = (layer[p + c] + (1 - al) * (out[o + c].toInt() and 255)).toInt().coerceIn(0, 255).toByte() } }
    }
}

/** Де людина: напрямок із камери на обличчя, °; [here] — чи видно її; [turned] — відвернулась; [far] — скільки до неї метрів; [other] — хто ще в кадрі. */
private class FcSpot(val az: Double, val el: Double, val here: Boolean = true, val turned: Boolean = false, val far: Double = FAR, val other: FcSpot? = null)
private const val FAR = 8.4                                                   // метрів до людини, обличчя якої — 1,35°

/**
 * Об’єктив: камера слухається команд «прибавить» (їх суму веде імітатор), кільце рушає із запізненням. Числа — з живої LUMIX G VARIO 35-100
 * (24–25.12.2026): півширина піка k·f/мм², різке місце кільця −(k/25)/метрів, від команди до картинки 245–350 мс.
 */
private class FcLens(val k: Double = 10.92, val f: Double = 5.6) {
    private val steps = ArrayList<Pair<Long, Double>>(); private var sum = 0.0; private var base = 0.0
    @Volatile var moves = 0; private set
    fun width(mm: Double) = LensFocus.width(mm, f, k)
    fun need(m: Double) = -(k / 25) / m
    fun told(ns: Long, total: Double) = synchronized(steps) { val d = total - sum; if (abs(d) > 1e-7) { steps += ns to d; sum = total; moves++ }; Unit }
    fun ring(ns: Long = System.nanoTime()) = synchronized(steps) { var x = base; for ((t, d) in steps) x += d * ((ns - t - 105_000_000L) / 135e6).coerceIn(0.0, 1.0); x }
    /** Кільце зачепили рукою: камера про це не каже. */
    fun turn(d: Double) = synchronized(steps) { base += d }
    /** На скільки півширин від фокуса те, що за [m] метрів. */
    fun off(m: Double, mm: Double, ns: Long = System.nanoTime()) = (ring(ns) - need(m)) / width(mm)
}

private class FcWorld(photo: File, val man: FcFigure, mm0: Double) {
    @Volatile var mm = mm0; val lens = FcLens(); @Volatile var light = 1.0; val sharp = System.getProperty("bmpcc.sharp") != null
    private val hall: FcPic; private val ppd: Double                            // точок знімка зали на градус (знято на 37 мм)
    val half get() = 18.96 / 2 / mm
    /** Точок кадру на градус посередині. */
    val fpd get() = W / 2 / half * PI / 180
    init { val img = ImageIO.read(photo); val w = if (mm > 60) img.width else min(img.width, 1100); hall = scaled(img, w, w * img.height / img.width); ppd = w / 28.74 }
    private fun fold(a: Int, n: Int): Int { val m = Math.floorMod(a, 2 * n); return if (m < n) m else 2 * n - 1 - m }
    /** Де в кадрі (частки) напрямок [az], [el], коли камера дивиться на [pan], [tilt]. */
    fun place(az: Double, el: Double, pan: Double, tilt: Double): Pair<Double, Double> {
        val a = (az - pan) * PI / 180; val e = el * PI / 180; val t = tilt * PI / 180
        val x = sin(a) * cos(e); val z0 = cos(a) * cos(e); val y0 = sin(e); val z = z0 * cos(t) + y0 * sin(t); val y = y0 * cos(t) - z0 * sin(t)
        return 0.5 + x / z / half / 2 to 0.5 - y / z / (half * 9 / 16) / 2
    }
    /** Радіус розмиття, точок кадру, для [z] півширин від фокуса: на одній півширині дрібних деталей лишається половина. */
    fun soft(z: Double) = hypot(OWN, PER * z)
    private val halls = HashMap<Int, IntArray>(); private val blur = FcBlur()
    /** Зала, розмита на [r] точок знімка (кроками по чверті точки). */
    private fun hallAt(r: Double): IntArray { val q = (r * 4).roundToInt().coerceIn(0, 60); if (q == 0) return hall.px
        return halls.getOrPut(q) { val n = hall.px.size; val a = FloatArray(n * 4); for (i in 0 until n) { val c = hall.px[i]; a[4 * i] = (c and 255).toFloat(); a[4 * i + 1] = (c shr 8 and 255).toFloat(); a[4 * i + 2] = (c shr 16 and 255).toFloat() }
            blur.soften(a, hall.w, hall.h, q / 4.0, 0.0); IntArray(n) { (a[4 * it + 2].toInt() shl 16) or (a[4 * it + 1].toInt() shl 8) or a[4 * it].toInt() } } }
    private val grain = Random(9).let { r -> ByteArray(1 shl 16) { (r.nextGaussian() * 2.2).toInt().toByte() } }; private val rnd = Random(3)
    private val hallShot = ByteArray(W * H * 4); private var hallFor: List<Any> = emptyList()      // голова стоїть — тло те саме
    private val gw = W / 16 + 1; private val gh = H / 12 + 1; private val gx = FloatArray(gw * gh); private val gy = FloatArray(gw * gh)
    /** [ns] — коли знято (де тоді було кільце); [run] — на скільки точок людина зсунулась, поки був відкритий затвор. */
    fun shot(out: ByteArray, pan: Double, tilt: Double, s: FcSpot, ns: Long = 0L, run: Double = 0.0) {
        val t = tilt * PI / 180; val aim = ns != 0L && !sharp
        val px = if (aim) hallAt((soft(lens.off(HALL, mm, ns)) - OWN) * ppd / fpd) else hall.px
        for (j in 0 until gh) for (i in 0 until gw) {                         // точні кути — на сітці, між вузлами — пряма
            val x = (i * 16.0 / W * 2 - 1) * half; val up = -(j * 12.0 / H * 2 - 1) * half * 9 / 16
            val u1 = up * cos(t) + sin(t); val f1 = cos(t) - up * sin(t)
            gx[j * gw + i] = ((pan + atan2(x, f1) * 180 / PI) * ppd + hall.w / 2.0).toFloat(); gy[j * gw + i] = (hall.h / 2.0 - atan2(u1, hypot(x, f1)) * 180 / PI * ppd).toFloat()
        }
        val same = listOf(pan, tilt, mm, if (px === hall.px) 0 else System.identityHashCode(px)); if (same == hallFor) System.arraycopy(hallShot, 0, out, 0, out.size) else rows(H) { y0, y1 -> for (y in y0 until y1) { val j = y / 12; val b = (y % 12) / 12f
            for (i in 0 until W / 16) {
                val o = j * gw + i; val x0 = gx[o] * (1 - b) + gx[o + gw] * b; val x1 = gx[o + 1] * (1 - b) + gx[o + gw + 1] * b; val y0 = gy[o] * (1 - b) + gy[o + gw] * b; val y1 = gy[o + 1] * (1 - b) + gy[o + gw + 1] * b
                for (k in 0 until 16) {
                    val fx = x0 + (x1 - x0) * k / 16; val fy = y0 + (y1 - y0) * k / 16; val ix = Math.floor(fx.toDouble()).toInt(); val iy = Math.floor(fy.toDouble()).toInt(); val u = fx - ix; val v = fy - iy
                    val a0 = fold(ix, hall.w); val a1 = fold(ix + 1, hall.w); val r0 = fold(iy, hall.h) * hall.w; val r1 = fold(iy + 1, hall.h) * hall.w
                    val c00 = px[r0 + a0]; val c10 = px[r0 + a1]; val c01 = px[r1 + a0]; val c11 = px[r1 + a1]
                    var q = (y * W + i * 16 + k) * 4
                    for (sh in 0..16 step 8) { val c = (c00 shr sh and 255) * (1 - u) * (1 - v) + (c10 shr sh and 255) * u * (1 - v) + (c01 shr sh and 255) * (1 - u) * v + (c11 shr sh and 255) * u * v; out[q++] = c.toInt().toByte() }
                    out[q] = -1
                }
            }
        } }
        if (same != hallFor) { System.arraycopy(out, 0, hallShot, 0, out.size); hallFor = same }
        for (h in listOfNotNull(s, s.other).sortedByDescending { it.far }) if (h.here) { val (x, y) = place(h.az, h.el, pan, tilt)
            if (abs(x - 0.5) < 1.2 && abs(y - 0.5) < 2.5) man.draw(out, x * W, y * H, fpd * FAR / h.far, h.turned, blur = if (aim) soft(lens.off(h.far, mm, ns)) else 0.0, run = if (h === s) run else 0.0, flip = h !== s) }
        if (aim) crisp(out)
        val g0 = rnd.nextInt(); val lm = (light * 256).toInt()
        rows(H) { y0, y1 -> var o = y0 * W * 4; var g = g0 + y0 * 9176
            while (o < y1 * W * 4) { val n = grain[g and 0xFFFF]; g += 7; out[o] = (((out[o].toInt() and 255) * lm shr 8) + n).coerceIn(0, 255).toByte(); out[o + 1] = (((out[o + 1].toInt() and 255) * lm shr 8) + n).coerceIn(0, 255).toByte(); out[o + 2] = (((out[o + 2].toInt() and 255) * lm shr 8) + n).coerceIn(0, 255).toByte(); o += 4 } }
    }
    /** «Чіткість» самої камери (на живій стоїть 3): підкреслює дрібне в уже розмитому об’єктивом. */
    private val luma = IntArray(W * H)
    private fun crisp(a: ByteArray) {
        val k = CRISP; if (k <= 0) return; val l = luma
        rows(H) { y0, y1 -> var o = y0 * W * 4; for (i in y0 * W until y1 * W) { l[i] = ((a[o].toInt() and 255) * 19 + (a[o + 1].toInt() and 255) * 183 + (a[o + 2].toInt() and 255) * 54) shr 4; o += 4 } }
        rows(H) { y0, y1 -> for (y in max(1, y0) until min(H - 1, y1)) {
            var o = y * W * 4 + 4; var i = y * W + 1
            for (x in 1 until W - 1) {
                val n = (l[i - W - 1] + l[i - W + 1] + l[i + W - 1] + l[i + W + 1] + 2 * (l[i - W] + l[i + W] + l[i - 1] + l[i + 1]) + 4 * l[i]) / 16f; val e = ((l[i] - n) / 16f * k).toInt()
                a[o] = ((a[o].toInt() and 255) + e).coerceIn(0, 255).toByte(); a[o + 1] = ((a[o + 1].toInt() and 255) + e).coerceIn(0, 255).toByte(); a[o + 2] = ((a[o + 2].toInt() and 255) + e).coerceIn(0, 255).toByte(); o += 4; i++
            } } }
    }
    companion object { val OWN = System.getProperty("bmpcc.own")?.toDouble() ?: 0.35; val PER = System.getProperty("bmpcc.per")?.toDouble() ?: 0.9; val CRISP = System.getProperty("bmpcc.crisp")?.toFloat() ?: 6f; const val HALL = 14.0 }
}

private class FcYard(val host: String, val world: FcWorld) {
    val from0 = System.nanoTime(); val strip = ArrayList<Pair<String, BufferedImage>>(); private val part = System.getProperty("bmpcc.film")?.split(',')?.map { it.toDouble() }
    /** «Плівка»: маленькі кадри з рамкою стеження (жовта) і справжнім місцем обличчя (зелений хрестик). */
    fun film(b: ByteArray, t: Double, s: ua.bmpcc.control.ui.RoiStat?, at: Pair<Double, Double>) {
        if (s != null) synchronized(errs) { errs += Triple(t, hypot((s.cx - at.first) * 16 / 9, s.cy - at.second) / max(s.h, 0.01f), s.lost) }
        if (part == null || t !in part[0]..part[1]) return
        val w = W / 4; val h = H / 4; val i = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) { val o = (y * 4 * W + x * 4) * 4; i.setRGB(x, y, (b[o + 2].toInt() and 255 shl 16) or (b[o + 1].toInt() and 255 shl 8) or (b[o].toInt() and 255)) }
        val g = i.createGraphics(); g.color = java.awt.Color.YELLOW; if (s != null) g.drawRect(((s.cx - s.w * 9 / 32) * w).toInt(), ((s.cy - s.h / 2) * h).toInt(), (s.w * 9 / 16 * w).toInt(), (s.h * h).toInt())
        g.color = java.awt.Color.GREEN; val x = (at.first * w).toInt(); val y = (at.second * h).toInt(); g.drawLine(x - 6, y, x + 6, y); g.drawLine(x, y - 6, x, y + 6)
        g.color = java.awt.Color.WHITE; g.drawString("%.2f  m %.2f".format(t, s?.match ?: 0.0), 4, 14); g.dispose(); synchronized(strip) { strip += "%.2f".format(t) to i }
    }
    private val errs = ArrayList<Triple<Double, Double, Boolean>>()
    /** Рамка проти справжнього місця обличчя, у його висотах: звично, найгірше, скільки часу далі за пів обличчя й найдовше поспіль. */
    fun frameNote(a: Double): String { val l = synchronized(errs) { errs.filter { it.first > a && !it.third } }; if (l.isEmpty()) return "рамки не було"; var long = 0.0; var from = -1.0
        for ((t, e, _) in l) if (e > 0.5) { if (from < 0) from = t; long = max(long, t - from) } else from = -1.0
        val z = l.map { it.second }.sorted(); return "рамка від обличчя: звично %.2f його висоти, 95 %% — до %.2f, найгірше %.2f; далі за пів обличчя %.1f %% часу, найдовше %.1f с".format(z[z.size / 2], z[z.size * 95 / 100], z.last(), l.count { it.second > 0.5 } * 100.0 / l.size, long) }
    fun develop(f: File) { val strip = synchronized(strip) { strip.toList() }; if (strip.isEmpty()) return; val n = 6; val w = strip[0].second.width; val h = strip[0].second.height; val m = (strip.size + n - 1) / n
        val o = BufferedImage(w * n, h * m, BufferedImage.TYPE_INT_RGB); val g = o.createGraphics(); strip.forEachIndexed { k, (_, i) -> g.drawImage(i, k % n * w, k / n * h, null) }; g.dispose(); ImageIO.write(o, "png", f) }
    @Volatile var walk: (Double) -> FcSpot = { FcSpot(0.0, 0.0) }
    @Volatile var from = System.nanoTime()                                    // від цієї миті рахує [walk]
    fun spot(ns: Long = System.nanoTime()) = walk((ns - from) / 1e9)
    private val seen = ArrayDeque<Triple<Long, Double, Double>>()
    fun get(path: String): Map<String, Any?> = Json.parse(URL("http://$host$path").readText()).obj()
    /** Голову притримали: міст думає, що вона їде, а вона (й картинка) стоїть. */
    @Volatile var stuck: Pair<Double, Double>? = null
    fun head(ns: Long = System.nanoTime()): Pair<Double, Double> = stuck ?: synchronized(seen) {
        val i = seen.indexOfLast { it.first <= ns }; if (i < 0) return seen.first().let { it.second to it.third }
        val a = seen[i]; val b = seen.getOrNull(i + 1) ?: return a.second to a.third; val k = (ns - a.first).toDouble() / (b.first - a.first)
        a.second + (b.second - a.second) * k to a.third + (b.third - a.third) * k
    }
    init {
        Thread { while (true) { runCatching { val m = get("/api/mocktrue"); world.lens.told(System.nanoTime(), m.num("focus") ?: 0.0); synchronized(seen) { seen.addLast(Triple(System.nanoTime(), m.num("pan")!!, m.num("tilt")!!)); while (seen.size > 300) seen.removeFirst() } }; Thread.sleep(8) } }.apply { isDaemon = true; start() }
        while (synchronized(seen) { seen.size < 3 }) Thread.sleep(20)
    }
    @Volatile var frames = 0; @Volatile var last: ByteArray? = null
    inner class Session : VideoSession {
        override val state = "running"; override val error = ""; override val format = "1920×1080 · 30"; override val aspect = 16f / 9
        @Composable override fun Picture(modifier: Modifier, fill: Boolean) {}
        override val canSee = true
        override val follower = RoiAnalyzer(sharp = false).also { it.finder = HelperFaces { CaptureHelper.get() } }
        override val analyzer = RoiAnalyzer().also { it.finder = HelperFaces { CaptureHelper.get() } }      // різкість — для фокуса
        @Volatile private var hz = 0; @Volatile private var sink: ((EyeShot) -> Unit)? = null; @Volatile private var closed = false
        override fun eye(hz: Int, sink: ((EyeShot) -> Unit)?) { this.hz = hz; this.sink = sink }
        override fun close() { closed = true; follower.finder?.close(); analyzer.finder?.close() }
        init { Thread {
            var next = System.nanoTime(); var eyeAt = 0L
            while (!closed) {
                val b = ByteArray(W * H * 4); val a = System.nanoTime() - (LAG * 1e9).toLong(); val (p, t) = head(a); val m = spot(a)
                val a1 = a - 33_333_333L; val (p1, t1) = head(a1); val m1 = spot(a1); val run = abs(world.place(m.az, m.el, p, t).first - world.place(m1.az, m1.el, p1, t1).first) * W * SHUT      // затвор 1/100
                world.shot(b, p, t, m, a, run.coerceAtMost(30.0))
                val now = System.nanoTime(); follower.onFrame(b, W, H, W * 4); analyzer.onFrame(b, W, H, W * 4); frames++; last = b; film(b, (now - from0) / 1e9, follower.stat, world.place(m.az, m.el, p, t))
                val n = hz; if (n > 0 && now - eyeAt >= 1_000_000_000L / n - 8_000_000) { eyeAt = now; sink?.invoke(small(b)) }
                next += 33_333_333L; val w = (next - System.nanoTime()) / 1_000_000; if (w > 0) Thread.sleep(w) else next = System.nanoTime()
            }
        }.apply { isDaemon = true; name = "camera"; start() } }
    }
}

/** Дрібний кадр для «зору» голови. */
private fun small(b: ByteArray): EyeShot {
    val ow = 256; val oh = 128; val n = ow * oh; val out = ByteArray(n * 3)
    for (j in 0 until oh) for (i in 0 until ow) {
        val x0 = i * W / ow; val x1 = max(x0 + 1, (i + 1) * W / ow); val y0 = j * H / oh; val y1 = max(y0 + 1, (j + 1) * H / oh); var r = 0; var g = 0; var bl = 0
        for (y in y0 until y1) for (x in x0 until x1) { val o = (y * W + x) * 4; bl += b[o].toInt() and 255; g += b[o + 1].toInt() and 255; r += b[o + 2].toInt() and 255 }
        val k = 1f / ((x1 - x0) * (y1 - y0)); val l = (0.2126f * r + 0.7152f * g + 0.0722f * bl) * k; val o = j * ow + i
        out[o] = (16 + l * 219 / 255).toInt().toByte(); out[o + n] = (128 + (bl * k - l) / 1.8556f * 224 / 255).toInt().toByte(); out[o + 2 * n] = (128 + (r * k - l) / 1.5748f * 224 / 255).toInt().toByte()
    }
    return EyeShot(ow, oh, 1920, 1080, out)
}

/**
 * Без реального часу: пари випадкових кадрів — чи впізнає «зір» залу, коли людина тим часом перейшла (scene) або її ведуть і вона стоїть
 * у кадрі на місці (led). Скільки разів правильно, скільки — помилково.
 */
private fun probe(photo: File, man: FcFigure) {
    val r = Random(7); val cor = ua.bmpcc.control.core.Correlator(); val full = ByteArray(W * H * 4)
    for (mm in listOf(37.0, 60.0, 100.0)) {
        val world = FcWorld(photo, man, mm); val sc = ua.bmpcc.control.core.Sight.scale(mm.toFloat(), 18.96f); val k = 37 / mm; val ky = 128 * 1920f / (1080 * 256)
        fun rad(d: Double) = d * PI / 180
        for (kind in listOf("перейшла", "ведуть", "немає")) {
            val n = 120; var main = 0; var near = 0; var nearYes = 0; val sup = IntArray(3); val fals = IntArray(3); val lock = IntArray(3); val rGood = ArrayList<Float>(); val rBad = ArrayList<Float>(); var wrongNear = 0
            val rules = listOf<Pair<String, (ua.bmpcc.control.core.Shift, ua.bmpcc.control.core.Backdrop.Support) -> Boolean>>(
                "r.08 s.7" to { q, u -> q.r >= 0.08f && q.second < 0.7f && u.ordinal != 1 }, "r.08 s.5" to { q, u -> q.r >= 0.08f && q.second < 0.5f && u.ordinal != 1 },
                "r.10 s.7" to { q, u -> q.r >= 0.10f && q.second < 0.7f && u.ordinal != 1 }, "r.10 s.5" to { q, u -> q.r >= 0.10f && q.second < 0.5f && u.ordinal != 1 },
                "r.13 s.6" to { q, u -> q.r >= 0.13f && q.second < 0.6f && u.ordinal != 1 }, "r.07 s.4" to { q, u -> q.r >= 0.07f && q.second < 0.4f && u.ordinal != 1 })
            val yes = IntArray(rules.size); val no = IntArray(rules.size)
            for (i in 0 until n) {
                val p0 = r.nextDouble(-6.0, 6.0) * k; val d = r.nextDouble(2.0, 11.0) * k * (if (r.nextBoolean()) 1 else -1); val p1 = p0 + d; val t0 = r.nextDouble(-2.0, 2.0) * k; val t1 = t0 + r.nextDouble(-3.0, 3.0) * k
                val az = p0 + r.nextDouble(-6.0, 6.0) * k; val az1 = if (kind == "ведуть") az + d else p1 + r.nextDouble(-7.0, 7.0) * k
                world.shot(full, p0, t0, FcSpot(az, t0 + 2 * k, here = kind != "немає")); val a = small(full); world.shot(full, p1, t1, FcSpot(az1, t1 + 2 * k, here = kind != "немає")); val b = small(full)
                val s = cor.shift(cor.spectrum(a), cor.spectrum(b)); val x = (-sc * kotlin.math.tan(rad(d))).toFloat(); val y = (sc * kotlin.math.tan(rad(t1 - t0)) * ky).toFloat()
                fun good(q: ua.bmpcc.control.core.Shift) = abs(q.dx - x) < sc * rad(0.35 * k) && abs(q.dy - y) < sc * rad(0.35 * k)
                if (good(s) && s.r >= 0.13f) main++
                val ex = x + (sc * rad(r.nextDouble(-1.5, 1.5) * k)).toFloat(); val ey = y + (sc * rad(r.nextDouble(-0.8, 0.8) * k)).toFloat(); val win = (sc * rad(3.0 * k)).toFloat()
                val q = cor.near(if (abs(s.dx - x) < 6 && abs(s.dy - y) < 6) ua.bmpcc.control.core.Shift(999f, 999f, 0f, 1f) else s, ex, ey, win, win * 0.6f); val g = good(q); if (g) { near++; rGood += q.r } else rBad += q.r
                val sq = ua.bmpcc.control.core.Backdrop.support(a, b, q.dx, q.dy); if (sq == ua.bmpcc.control.core.Backdrop.Support.YES) { if (g) nearYes++ else wrongNear++ }
                rules.forEachIndexed { j, f -> if (f.second(q, sq)) { if (g) yes[j]++ else no[j]++ } }
                sup[ua.bmpcc.control.core.Backdrop.support(a, b, x, y).ordinal]++
                val off = (sc * rad(r.nextDouble(1.2, 6.0) * k)).toFloat() * (if (r.nextBoolean()) 1 else -1); fals[ua.bmpcc.control.core.Backdrop.support(a, b, x + off, y).ordinal]++
                val (u0, v0) = world.place(az, t0 + 2 * k, p0, t0); val (u1, v1) = world.place(az1, t1 + 2 * k, p1, t1); lock[ua.bmpcc.control.core.Backdrop.support(a, b, ((u1 - u0) * 256).toFloat(), ((v1 - v0) * 128).toFloat()).ordinal]++
            }
            fun q(l: List<Float>, p: Double) = if (l.isEmpty()) "—" else "%.2f".format(l.sorted()[((l.size - 1) * p).toInt()])
            println("%3.0f мм, людина %-9s | зала за найвищим піком %3d %% | за ближнім %3d %% (r %s…%s, хибні r %s…%s) | прикмети: правильне місце так/лише одне/невідомо %d/%d/%d, хибне %d/%d/%d, місце людини %d/%d/%d | ближній із прикметами: вірно %d, хибно %d".format(
                mm, kind, main * 100 / n, near * 100 / n, q(rGood, 0.1), q(rGood, 0.9), q(rBad, 0.1), q(rBad, 0.9), sup[0], sup[1], sup[2], fals[0], fals[1], fals[2], lock[0], lock[1], lock[2], nearYes, wrongNear))
            println("       правила (вірно/хибно зі 120): " + rules.indices.joinToString { "${rules[it].first} ${yes[it]}/${no[it]}" })
        }
    }
}

/** Крива різкості уявної картинки: на скільки півширин збито фокус — скільки дрібних деталей і яка їх частка (на живих обличчях: 0,18–0,26 у фокусі). */
private fun curve(photo: File, man: FcFigure, mm: Double) {
    val world = FcWorld(photo, man, mm); val who = RoiAnalyzer(sharp = false).also { it.finder = HelperFaces { CaptureHelper.get() } }; val an = RoiAnalyzer(); var was = 0.0; var e0 = 0.0
    val (x, y) = world.place(0.0, 0.0, 0.0, 0.0); world.lens.turn(world.lens.need(FAR)); an.guide = who
    who.roi = Roi(x.toFloat(), y.toFloat(), track = true, shape = AfShape.FACE, find = true); an.roi = Roi(x.toFloat(), y.toFloat(), track = true)
    fun shoot(sec: Double) { var next = System.nanoTime(); val end = next + (sec * 1e9).toLong(); while (next < end) { val b = ByteArray(W * H * 4); world.shot(b, 0.0, 0.0, FcSpot(0.0, 0.0), System.nanoTime()); who.onFrame(b, W, H, W * 4); an.onFrame(b, W, H, W * 4); next += 33_333_333L; val w = (next - System.nanoTime()) / 1_000_000; if (w > 0) Thread.sleep(w) } }
    shoot(5.0)
    for (z in listOf(0.0, 0.35, 0.7, 1.0, 1.5, 2.0, 3.0, 4.0, 6.0, 8.0, 0.0)) {
        world.lens.turn((z - was) * world.lens.width(mm)); was = z; shoot(1.5); val s = an.collect(an.frames - 12, 10); if (z == 0.0 && s != null) e0 = s.e; val q = who.stat
        println("%3.0f мм, збито на %.2f півширини: деталей %.5f (%.2f), частка %.3f, обличчя %s заввишки %.3f".format(mm, z, s?.e ?: 0.0, (s?.e ?: 0.0) / e0, s?.r ?: 0.0, if (q != null && !q.lost && System.nanoTime() - q.sure < 700_000_000L) "видно" else "НЕ видно", q?.h ?: 0f))
    }
}

private fun png(b: ByteArray, f: File) { val img = BufferedImage(W, H, BufferedImage.TYPE_INT_RGB); for (i in 0 until W * H) img.setRGB(i % W, i / W, (b[4 * i + 2].toInt() and 255 shl 16) or (b[4 * i + 1].toInt() and 255 shl 8) or (b[4 * i].toInt() and 255)); f.parentFile?.mkdirs(); ImageIO.write(img, "png", f) }

fun main(args: Array<String>) {
    val host = args.firstOrNull() ?: "127.0.0.1:8799"
    require(host.startsWith("127.0.0.1:")) { "лише імітатор на цьому комп’ютері" }
    val overHttp = System.getProperty("bmpcc.only").orEmpty().startsWith("http")
    ua.bmpcc.control.core.Link.port = if (overHttp) 9 else host.substringAfter(':').toInt()            // Link імітатора — той самий номер порту; 9 — нікого (запасний шлях, HTTP)
    Discovery.usual = emptyList(); Discovery.multicastGuard = { emptyList() }      // імітатор замовкне — справжнього моста не шукаємо
    val only = System.getProperty("bmpcc.only") ?: "walk"; val out = System.getProperty("bmpcc.out")?.let(::File)
    val mm = Regex("""\d+""").find(only)?.value?.toDouble() ?: 37.0; val what = only.filter { it.isLetter() }.removePrefix("http")
    val man = FcFigure(File(System.getProperty("bmpcc.face") ?: error("-Pface=портрет")), 1.35)
    if (only == "probe") { probe(File(System.getProperty("bmpcc.photo")), man); exitProcess(0) }
    if (what == "curve") { curve(File(System.getProperty("bmpcc.photo")), man, mm); exitProcess(0) }
    val yard = FcYard(host, FcWorld(File(System.getProperty("bmpcc.photo") ?: error("-Pphoto=кадр зали 16:9")), man, mm))
    HeadPics.dir = File(System.getProperty("java.io.tmpdir"), "follow-chain-$only-${ProcessHandle.current().pid()}")
    VideoHost.backend = object : VideoBackend {
        override val canSee = true; override val canFollow = true
        override suspend fun devices() = listOf(VideoDevice("dl:sim", "decklink", "Уявна камера", "SDI"))
        override fun open(device: VideoDevice, mode: String, maxWidth: Int): VideoSession = yard.Session()
    }
    var ok = 0; var bad = 0
    fun check(good: Boolean, name: String, note: String = "") { if (good) ok++ else bad++; println((if (good) "✓ " else "✗ ") + name + if (note.isEmpty()) "" else " — $note") }
    val ui = Executors.newSingleThreadExecutor { Thread(it, "ui").apply { isDaemon = true } }.asCoroutineDispatcher()
    val t0 = System.nanoTime()
    fun now() = (System.nanoTime() - t0) / 1e9
    fun at() = "%6.2f с".format(now())
    fun raw(hex: String) { val c = URL("http://$host/api/raw").openConnection() as java.net.HttpURLConnection; c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write(hex.toByteArray()) }; c.responseCode }
    runBlocking {
        raw("ff06000000070200%02x000000".format(mm.roundToInt())); yard.get("/api/mockfault?delay=0&busy=0&drop=0&all=0&uloss=0&udmin=8&udmax=40"); yard.get("/api/ptz/zero")
        val prefs = Mem().also { it.set("videoDev", "dl:sim") }; for ((k, v) in mapOf("ptzSpeed" to "73", "ptzBank" to "0", "ptzSmooth" to "1")) prefs.set(k, v)
        val scope = CoroutineScope(SupervisorJob() + ui); val st = AppState(ua.bmpcc.control.core.Bridge(scope, prefs), prefs, scope, true); var said = ""
        st.head.say = { said = it; println("${at()}  $it") }; followLog = { println("${at()}  · $it") }; ua.bmpcc.control.ui.afLog = { println("${at()}  ∘ $it") }
        if (System.getProperty("bmpcc.scene") != null) scope.launch { while (true) { st.video.session?.follower?.let { if (it.sceneLog == null) it.sceneLog = { s -> println("${at()}      $s") } }; delay(200) } }
        if (System.getProperty("bmpcc.trace") != null) { st.sight.trace = { println("${at()}    зір: $it [насправді ${"%.2f".format(yard.head(System.nanoTime() - 120_000_000L).first)}]") }; st.sight.sightLog { println("${at()}      $it [насправді ${"%.2f".format(yard.head(System.nanoTime() - 120_000_000L).first)}]") } }
        val origin = yard.head()
        fun off(): Pair<Double, Double> { val s = yard.spot(); val (p, t) = yard.head(); return yard.world.place(s.az, s.el, p, t) }
        withContext(ui) { st.bridge.connect("http://$host"); st.bridge.start(); st.head; st.follow; st.video.enter()
            scope.launch { var was = false; var fw = false; var told: Any? = null; while (true) { if (st.follow.active != was) { was = st.follow.active; st.video.wantFollow(was) }; if (st.af.active != fw) { fw = st.af.active; st.video.wantFocus(fw) }           // як ефекти в App.kt
                st.toast.let { if (it != null && it !== told) { said = it.first; println("${at()}  «${it.first}»") }; told = it }; delay(20) } }
            scope.launch { st.sight.watch() }; scope.launch { st.video.watch() }
            // Питаємо міст так само рідко, як екран програми (поки голову ведуть — раз на 3 с): інакше стенд дізнавався б про мовчання голови раніше, ніж вона
            scope.launch { while (true) { if (System.currentTimeMillis() - st.head.statusAt >= st.head.pollGap()) runCatching { st.head.poll() }; delay(100) } } }
        suspend fun until(sec: Double, what: String, f: () -> Boolean): Boolean { val t = System.nanoTime(); while ((System.nanoTime() - t) / 1e9 < sec) { if (withContext(ui) { f() }) return true; delay(20) }; println("${at()}  … не дочекались: $what"); return false }
        // запис усього ходу: де людина в кадрі, що робить голова
        class Mark(val t: Double, val x: Double, val y: Double, val ax: Double, val ay: Double, val sx: Int, val sy: Int, val ph: FollowPhase, val pan: Double, val tilt: Double, val az: Double, val s: ua.bmpcc.control.ui.RoiStat? = null)
        val log = java.util.Collections.synchronizedList(ArrayList<Mark>())
        scope.launch { while (true) { val (x, y) = off(); val (p, t) = yard.head(); val f = st.follow.follower; log += Mark(now(), x, y, (f?.ax ?: 0.5f).toDouble(), (f?.ay ?: 0.5f).toDouble(), f?.pan?.step ?: 0, f?.tilt?.step ?: 0, st.follow.phase, p, t, yard.spot().az, st.video.session?.follower?.stat); delay(40) } }
        /** Найбільше й останнє відхилення обличчя від місця [ref] за ці секунди (частки ширини кадру) і скільки разів голова рушала. */
        fun span(a: Double, b: Double, ref: Pair<Double, Double>): Triple<Double, Double, Int> {
            val l = synchronized(log) { log.filter { it.t in a..b } }; if (l.isEmpty()) return Triple(9.0, 9.0, 99)
            var starts = 0; for (i in 1 until l.size) if (l[i].sx != 0 && l[i - 1].sx == 0) starts++
            return Triple(l.maxOf { abs(it.x - ref.first) }, abs(l.last().x - ref.first), starts)
        }
        /** Фокус: на скільки півширин він не на людині, що про це каже програма, що бачить вимірювач. */
        class Soft(val t: Double, val z: Double, val ph: String, val ring: Double, val far: Double, val r: Double, val e: Double, val lens: String, val still: Boolean, val age: Double, val match: Double, val dx: Double, val dy: Double, val h: Double)
        val softs = java.util.Collections.synchronizedList(ArrayList<Soft>()); val glass = yard.world.lens
        scope.launch { while (true) { val n = System.nanoTime(); val m = yard.spot(n); val a = st.video.session?.analyzer; val q = a?.collect(a.frames - 5, 4); softs += Soft(now(), glass.off(m.far, yard.world.mm, n), st.af.phase, glass.ring(n), m.far, q?.r ?: 0.0, q?.e ?: 0.0, ua.bmpcc.control.ui.followFocus(st)?.text ?: "", q?.still ?: false, a?.stat?.let { (n - it.sure) / 1e6 } ?: -1.0, a?.stat?.match ?: 0.0, a?.stat?.let { (it.cx - off().first) * 16 / 9 / max(it.h, 0.01f) } ?: 0.0, a?.stat?.let { (it.cy - off().second) / max(it.h, 0.01f) } ?: 0.0, (a?.stat?.h ?: 0f).toDouble()); delay(40) } }
        /** Частка часу, коли людина помітно (0,7 півширини) і дуже (1,5) розмита, найдовше «дуже розмито» й що наприкінці. */
        class Blur(val some: Double, val much: Double, val long: Double, val end: Double) { override fun toString() = "помітно розмито %.0f %% часу, дуже — %.0f %%, найдовше %.1f с, наприкінці %.2f".format(some, much, long, end) }
        fun blur(a: Double, b: Double = now()): Blur { val l = synchronized(softs) { softs.filter { it.t in a..b } }; if (l.isEmpty()) return Blur(100.0, 100.0, 99.0, 99.0); var long = 0.0; var from = -1.0
            for (m in l) if (abs(m.z) > 1.5) { if (from < 0) from = m.t; long = max(long, m.t - from) } else from = -1.0
            return Blur(l.count { abs(it.z) > 0.7 } * 100.0 / l.size, l.count { abs(it.z) > 1.5 } * 100.0 / l.size, long, l.takeLast(12).map { abs(it.z) }.average()) }
        suspend fun walkAfter(path: (Double) -> FcSpot) { yard.from = System.nanoTime(); yard.walk = path }
        fun line(vararg p: Pair<Double, Double>): (Double) -> Double = { t -> val i = p.indexOfLast { it.first <= t }; if (i < 0) p.first().second else if (i == p.lastIndex) p.last().second else p[i].second + (p[i + 1].second - p[i].second) * (t - p[i].first) / (p[i + 1].first - p[i].first) }
        val el0 = origin.second + if (mm > 60) 0.5 else 2.0; val az0 = origin.first + if (mm > 60) -1.0 else -3.0
        val turned = what.startsWith("object") || what == "focusback"; val boxed = what == "box" || what == "focusbox"; val focus = what.startsWith("focus"); val how = System.getProperty("bmpcc.focus") ?: "1"; val far0 = System.getProperty("bmpcc.far")?.toDouble() ?: FAR
        val knock = System.getProperty("bmpcc.knock")?.toDouble() ?: if (what == "focussoft") 1.5 else 0.0; prefs.set("afLens:LUMIX G VARIO 35-100/F4.0-5.6", System.getProperty("bmpcc.k") ?: "10.92")
        glass.turn(glass.need(far0) + knock * glass.width(mm)); withContext(ui) { st.follow.changeFocus(if (how == "1") 1 else 0) }           // «0» — як було до 25.12.2026: голова веде, фокуса ніхто не чіпає
        walkAfter { FcSpot(az0, el0, turned = turned, far = far0) }
        check(until(20.0, "міст і картинка") { st.bridge.online && st.video.session?.state == "running" && yard.frames > 10 }, "програма бачить міст і картинку")
        until(8.0, "зір знає фокусну") { st.head.statusAt > 0 }
        if (how == "keep") {                                                   // як було до 25.12.2026, коли ввімкнено «Тримати»: фокус окремо, голова окремо
            withContext(ui) { st.af.changeFollow(true); st.af.changeShape(AfShape.FACE) }; until(9.0, "аналізатор") { st.video.session?.analyzer?.finder != null }; val (x, y) = off(); withContext(ui) { st.af.start(x.toFloat(), y.toFloat()) }
            until(25.0, "сфокусовано") { st.af.phase == "track" }
        }
        suspend fun choose(): Boolean {
            withContext(ui) { st.follow.toggle() }
            check(st.follow.phase == FollowPhase.ARM, "кнопка «Стеження» чекає, кого показати", said)
            if (!turned) until(9.0, "обличчя знайдено") { (st.video.session?.follower?.finder?.latest?.list?.size ?: 0) > 0 }
            val (x, y) = off(); val chest = y + (if (turned) 0.10 else 0.16) * 37 / 37 * (mm / 37)          // тиснемо на груди, а не на обличчя
            if (boxed) { val q = mm / 37; println("${at()}  обводжу рамкою тулуб"); withContext(ui) { st.follow.drawn(Rect((x - 0.045 * q).toFloat(), (y + 0.07 * q).toFloat(), (x + 0.045 * q).toFloat(), (y + 0.32 * q).toFloat().coerceAtMost(0.97f))) } }
            else { println("${at()}  натискаю на людину: %.2f · %.2f (обличчя %.2f · %.2f)".format(x, chest, x, y)); withContext(ui) { st.follow.tap(x.toFloat(), chest.coerceAtMost(0.95).toFloat()) } }
            return until(9.0, "ведемо") { st.follow.phase == FollowPhase.LEAD }
        }
        if (what == "early") {                                                // голова замовкла ще до стеження (її вимикали), а тепер знову чує: у спокої цього не видно
            yard.get("/api/mockfault?deaf=1"); withContext(ui) { st.head.x = 0.4f; st.head.begin() }; until(5.0, "не відповідає") { st.head.answers == false }; withContext(ui) { st.head.release() }; delay(1500)
            check(st.head.answers == false, "перед стеженням голова не відповідала"); yard.get("/api/mockfault?deaf=0"); delay(300)
        }
        if (!choose()) { check(false, "захоплення", "стан ${st.follow.phase}"); yard.last?.let { b -> out?.let { png(b, File(it, "$only.png")) } }; exitProcess(1) }
        val z = st.follow.roi!!; check(z.shape == if (boxed) AfShape.ZONE else if (turned) AfShape.OBJECT else AfShape.FACE, if (boxed) "обвели рамкою — ведемо саме обведене" else if (turned) "відвернулась — ведемо як предмет" else "натиснули на груди — ведемо людину за обличчям", "${z.shape}")
        yard.last?.let { b -> out?.let { png(b, File(it, "$only.png")) } }
        val ref = off(); val quiet = now(); if (!focus) delay(4000)
        val still = span(quiet, now(), ref); if (!focus) check(still.third == 0 && still.first < 0.01, "людина стоїть — голова не рушає", "рушань ${still.third}, відхилення ${"%.1f".format(still.first * 100)} %")
        val k = 37 / mm                                                       // на більшому збільшенні людина повільніша в градусах — кадр той самий
        suspend fun tour(name: String, sec: Double, most: Double, path: (Double) -> FcSpot) {
            val a = now(); walkAfter(path); delay((sec * 1000).toLong()); val r = span(a, now(), ref); val (p, _) = yard.head()
            check(r.first < most, "$name: не випускає з кадру", "найбільше відхилення ${"%.1f".format(r.first * 100)} % ширини, голова на ${"%+.1f".format(p)}°")
            val end = span(now() - 1.0, now(), ref); check(end.first < 0.05, "$name: наприкінці людина на своєму місці", "${"%.1f".format(end.first * 100)} %")
        }
        // на скільки міст помиляється, де голова насправді (на початку — нуль)
        fun gap(): Pair<Double, Double> { val m = yard.get("/api/mocktrue"); val p = m["pos"] as List<*>; return (p[0] as Double) - m.num("pan")!! to (p[1] as Double) - m.num("tilt")!! }
        suspend fun put(name: String, x: Double, y: Double) {               // голова ставить обличчя на це місце кадру
            val t = now(); val good = until(12.0, name) { val (a, b) = off(); abs(a - x) < 0.035 && abs(b - y) < 0.07 && st.follow.follower?.idle == true }; val took = now() - t; delay(1500); val (a, b) = off()
            check(good && abs(a - x) < 0.045 && abs(b - y) < 0.08, name, "обличчя на %.2f · %.2f, треба %.2f · %.2f, за %.1f с".format(a, b, x, y, took))
        }
        suspend fun focusCases() {
            val t1 = now(); val n0 = glass.moves; val old = how != "1"; fun turns() = glass.moves - n0
            fun sway(t: Double, az: Double = az0) = az + 0.35 * k * sin(t * 1.3)
            /** Ідуть за точками (секунда → метри), вбік — разом із цим; наприкінці стоять. */
            suspend fun go(name: String, sec: Double, some: Double, much: Double, end: Double, path: (Double) -> FcSpot) {
                val a = now(); val m = glass.moves; walkAfter(path); delay((sec * 1000).toLong()); val b = blur(a); println("${at()}  $name: $b; рухів кільця ${glass.moves - m}")
                check(old || b.some <= some && b.much <= much && b.end <= end, "$name: фокус на ньому", b.toString())
            }
            suspend fun first(sec: Double = 14.0) { val good = until(sec, "фокус на ньому") { st.af.phase == "track" && st.af.led }; val took = now() - t1; delay(700); val b = blur(now() - 0.4); check(old || good && b.end < 0.9, "голова повела — фокус на ньому", "за ${"%.1f".format(took)} с, збито на ${"%.2f".format(b.end)} півширини, рухів ${turns()}") }
            suspend fun onStand() { if (what == "focusknock") { glass.turn(3 * glass.width(mm)); println("${at()}  кільце збито на 3 півширини") }; first(); go("стоїть і похитується", 40.0, 12.0, 4.0, 0.9) { FcSpot(sway(it), el0, far = far0) } }
            suspend fun onCome() { first(); val l = line(0.0 to far0, 1.0 to far0, 6.0 to far0 - 4, 14.0 to far0 - 4, 20.0 to far0 + 1.5, 30.0 to far0 + 1.5); val v = line(0.0 to az0, 1.0 to az0, 6.0 to az0 + 7 * k, 14.0 to az0 + 7 * k, 20.0 to az0 - 2 * k, 30.0 to az0 - 2 * k)
                    go("підійшов на 4 м і відійшов", 30.0, 30.0, 8.0, 0.9) { FcSpot(sway(it, v(it)), el0, far = l(it)) } }
            // на 100 мм різко лише на ±0,3–1 м, а живе обличчя саме гуляє за виміром на стільки ж: легку м’якість там не прибрати
            suspend fun onPace() { first(); go("ходить туди-сюди (±1,5 м, 0,7 м/с)", 40.0, if (mm > 70) 48.0 else 30.0, 8.0, 1.5) { FcSpot(az0 + 5 * k * sin(it * 0.5), el0, far = far0 + 1.5 * sin(it * 0.47)) } }
            /** Не обличчя: обведене рамкою чи людина спиною. Відстані з розміру обличчя тут немає — лише сам розмір рамки й різкість. */
            suspend fun onThing() { first(); val l = line(0.0 to far0, 2.0 to far0, 8.0 to far0 - 3, 14.0 to far0 - 3, 20.0 to far0 + 1, 34.0 to far0 + 1); val v = line(0.0 to az0, 2.0 to az0, 8.0 to az0 + 5 * k, 14.0 to az0 + 5 * k, 20.0 to az0 - 2 * k, 34.0 to az0 - 2 * k)
                    go("предмет: на 3 м ближче й назад (0,5 м/с)", 34.0, if (mm > 70) 48.0 else 30.0, 12.0, 1.3) { FcSpot(sway(it, v(it)), el0, turned = turned, far = l(it)) } }
            suspend fun onSide() { first(); go("ходить уздовж сцени, відстань та сама", 36.0, 15.0, 5.0, 0.9) { FcSpot(az0 + 8 * k * sin(it * 0.45), el0, far = far0) } }
            suspend fun onLost() { first(); val a = now(); val m = glass.moves; walkAfter { FcSpot(sway(it), el0, here = it < 2, far = far0) }; delay(9000); val b = now(); val still = glass.moves - m; println("${at()}  сховався; рухів кільця $still")
                    check(old || still <= 3 && until(1.0, "«чекає»") { st.af.phase == "lost" }, "не видно — кільце стоїть і чекає", "рухів $still, стан ${st.af.phase}: ${ua.bmpcc.control.ui.followFocus(st)?.text}")
                    walkAfter { FcSpot(sway(it), el0, far = far0 - 2.5) }; val back = until(14.0, "знову у фокусі") { abs(softs.last().z) < 0.7 && st.af.phase == "track" }; val took = now() - b; println("${at()}  вийшов на 2,5 м ближче: ${"%.1f".format(took)} с"); delay(8000); val q = blur(now() - 6)
                    check(old || back && q.much < 15 && q.end < 0.9, "вийшов ближче — фокус знову на ньому", "за ${"%.1f".format(took)} с; далі $q") }
            suspend fun onPass() { first(); val o = line(0.0 to -14.0, 12.0 to 14.0, 16.0 to 14.0, 28.0 to -14.0); go("повз нього двічі проходить інший, на 3 м ближче", 30.0, 20.0, 8.0, 0.9) { FcSpot(sway(it), el0, far = far0, other = FcSpot(az0 + o(it) * k, el0 - 0.4, far = far0 - 3)) } }
            suspend fun onHand() { first(); delay(2000); val w = glass.width(mm); val ring0 = glass.ring()
                    withContext(ui) { st.bridge.offset(0, 0, 3 * w) }; println("${at()}  фокус повернули рукою на 3 півширини"); check(old || until(1.5, "«ведете ви»") { st.af.phase == "hand" }, "взяли фокус руками — програма відступила", "${ua.bmpcc.control.ui.followFocus(st)?.text}"); delay(700); val m = glass.moves; delay(8300)
                    check(old || glass.moves == m && st.af.phase == "hand" && st.af.led, "лишили розмитим — не чіпає, доки не попросять", "рухів ${glass.moves - m}, стан ${st.af.phase}"); withContext(ui) { st.af.again() }; println("${at()}  натиснули «навести»")
                    check(old || until(12.0, "навів") { st.af.phase == "track" && abs(softs.last().z) < 0.9 }, "натиснули — навів на нього", "збито на ${"%.2f".format(softs.last().z)}"); delay(3000)
                    withContext(ui) { st.bridge.offset(0, 0, 0.35 * w) }; val a = now(); check(old || until(6.0, "тримає далі") { st.af.phase == "track" && now() - a > 1.5 }, "підправили трохи, лишили різким — тримає далі", "через ${"%.1f".format(now() - a)} с"); delay(5000)
                    val b = blur(now() - 4); check(old || b.much < 5, "і фокус на ньому", "$b; кільце від початку ${"%+.4f".format(glass.ring() - ring0)}"); println("${at()}  край: ${st.af.phase}") }
            suspend fun onLink() { first(); val l = line(0.0 to far0, 2.0 to far0, 6.0 to far0 - 2.5, 60.0 to far0 - 2.5); walkAfter { FcSpot(sway(it), el0, far = l(it)) }; delay(2500); yard.get("/api/mockble?state=scanning"); println("${at()}  камера не на зв’язку"); check(old || until(3.0, "«немає зв’язку»") { st.af.phase == "wait" }, "камери немає — сказано", "${ua.bmpcc.control.ui.followFocus(st)?.text}")
                    delay(5000); yard.get("/api/mockble?state=connected"); println("${at()}  камера знову на зв’язку"); val a = now(); val good = until(14.0, "знову у фокусі") { abs(softs.last().z) < 0.7 && st.af.phase == "track" }; val took = now() - a; delay(6000); val b = blur(now() - 5); check(old || good && b.much < 10, "камера повернулась — фокус знову на ньому", "за ${"%.1f".format(took)} с; далі $b") }
            suspend fun onDark() { first(); val m = glass.moves; val r0 = glass.ring(); walkAfter { yard.world.light = if (it < 3) 1.0 else if (it < 4) 1.0 - 0.97 * (it - 3) else if (it < 16) 0.03 else if (it < 17) 0.03 + 0.97 * (it - 16) else 1.0; FcSpot(sway(it), el0, far = far0) }; delay(15000)
                    val d = abs(glass.ring() - r0) / glass.width(mm); println("${at()}  у темряві: рухів ${glass.moves - m}, кільце зсунулось на ${"%.2f".format(d)} півширини, стан ${st.af.phase}"); check(old || d < 1.2, "темно — кільце не блукає", "рухів ${glass.moves - m}, на ${"%.2f".format(d)} півширини, ${ua.bmpcc.control.ui.followFocus(st)?.text}")
                    delay(12000); val b = blur(now() - 5); check(old || b.much < 5 && b.end < 0.9, "світло повернулось — фокус на ньому", b.toString()) }
            suspend fun onZoom() { first(); val z = line(0.0 to mm, 2.0 to mm, 6.0 to mm * 1.6, 60.0 to mm * 1.6); val a = now(); walkAfter { yard.world.mm = z(it); FcSpot(sway(it), el0, far = far0) }; var told = mm; while (now() - a < 22) { if (abs(yard.world.mm - told) >= 1) { told = yard.world.mm; raw("ff06000000070200%02x000000".format(told.roundToInt())) }; delay(300) }
                    val b = blur(a); println("${at()}  зум ×1,6: $b; рухів ${turns()}"); check(old || b.much < 20 && b.end < 0.9, "покрутили зум — фокус на ньому", b.toString()) }
            suspend fun onOff() { val m = glass.moves; withContext(ui) { st.follow.changeFocus(0) }; delay(500); check(until(2.0, "фокус відпущено") { !st.af.led }, "«не чіпати» — програма фокус відпустила", "${ua.bmpcc.control.ui.followFocus(st)?.text}"); val m1 = glass.moves; val l = line(0.0 to far0, 5.0 to far0 - 3, 60.0 to far0 - 3); walkAfter { FcSpot(sway(it), el0, far = l(it)) }; delay(9000)
                    check(glass.moves == m1, "і кільце стоїть", "рухів ${glass.moves - m1} (до того ${m1 - m})"); withContext(ui) { st.follow.changeFocus(1) }; check(until(16.0, "знову тримає") { st.af.led && st.af.phase == "track" && abs(softs.last().z) < 0.9 }, "увімкнули знову — навів і тримає", "збито на ${"%.2f".format(softs.last().z)}") }
            suspend fun onEnd() { first(); delay(2000); withContext(ui) { st.follow.toggle() }; delay(300); val m = glass.moves; val r0 = glass.ring(); check(!st.af.led && st.af.phase == "idle", "стеження вимкнули — фокус теж відпущено", st.af.phase); walkAfter { FcSpot(sway(it), el0, far = far0 - 3) }; delay(6000); check(glass.moves == m && abs(glass.ring() - r0) < 1e-6, "кільце лишилось, де було", "рухів ${glass.moves - m}") }
            when (what.removePrefix("focus")) {
                "stand", "soft", "knock" -> onStand()
                "come" -> onCome()
                "pace" -> onPace()
                "side" -> onSide()
                "lost" -> onLost()
                "pass" -> onPass()
                "hand" -> onHand()
                "link" -> onLink()
                "dark" -> onDark()
                "zoom" -> onZoom()
                "off" -> onOff()
                "end" -> onEnd()
                "box", "back" -> onThing()
                else -> check(false, "немає такого випадку", what)
            }
            val b = blur(t1); println(yard.frameNote(t1)); println("УСЬОГО $only (${if (how == "1") "нове" else if (how == "keep") "«Тримати», як було" else "фокуса не чіпають, як було"}): $b; рухів кільця ${turns()}"); val e = span(now() - 1, now(), ref); if (st.follow.active) println("голова: людина за ${"%.1f".format(e.first * 100)} % від свого місця")
            out?.let { d -> d.mkdirs(); File(d, "$only-$how.csv").printWriter().use { w -> yard.develop(File(out, "film-$only.png")); w.println("t,z,phase,ring,far,r,e,word,still,age,match,dx,dy,h"); for (m in softs.toList()) w.println("%.3f,%.3f,%s,%.5f,%.2f,%.4f,%.6f,%s,%d,%.0f,%.3f,%.3f,%.3f,%.4f".format(java.util.Locale.ROOT, m.t, m.z, m.ph, m.ring, m.far, m.r, m.e, m.lens.replace(',', ' '), if (m.still) 1 else 0, m.age, m.match, m.dx, m.dy, m.h)) } }
        }
        suspend fun caseBox() {                                                        // обведене рамкою: веде саме його, і коли людина відвернулась
            val l = line(0.0 to az0, 1.0 to az0, 5.0 to az0 + 13 * k, 9.0 to az0 + 13 * k); tour("обведене: пройшла 13° за 4 с", 9.0, 0.30) { FcSpot(l(it), el0) }
            val a1 = az0 + 13 * k; val m = line(0.0 to a1, 6.0 to a1 - 9 * k, 10.0 to a1 - 9 * k); tour("обведене: назад, відвернувшись", 10.0, 0.22) { FcSpot(m(it), el0, turned = it > 2) }
        }
        suspend fun caseWho() {
            withContext(ui) { st.follow.changeWho(2); st.follow.another() }; delay(700); check(st.follow.phase == FollowPhase.ARM, "«інший» — знову вибираємо на картинці"); val (x, y) = off()
            withContext(ui) { st.follow.tap(x.toFloat(), (y + 0.16 * mm / 37).toFloat()) }; check(until(6.0, "ведемо предмет") { st.follow.phase == FollowPhase.LEAD } && st.follow.roi?.shape == AfShape.OBJECT, "«предмет» — обличчя не шукаємо, ведемо те, на що натиснули", "${st.follow.roi?.shape}")
            val l = line(0.0 to az0, 1.0 to az0, 5.0 to az0 + 11 * k, 9.0 to az0 + 11 * k); tour("предмет: пройшла 11° за 4 с", 9.0, 0.30) { FcSpot(l(it), el0) }
            withContext(ui) { st.follow.changeWho(1); st.follow.another() }; delay(700); val (u, v) = off(); withContext(ui) { st.follow.tap((u + 0.25).toFloat().coerceAtMost(0.95f), v.toFloat()) }
            check(until(8.0, "ведемо людину") { st.follow.phase == FollowPhase.LEAD } && st.follow.roi?.shape == AfShape.FACE, "«людину» — натиснули поруч, узято найближче обличчя", "${st.follow.roi?.shape}")
            withContext(ui) { st.follow.another() }; walkAfter { FcSpot(az0, el0, here = false) }; delay(2500); withContext(ui) { st.follow.tap(0.5f, 0.5f) }; delay(4500); check(st.follow.phase == FollowPhase.ARM, "«людину», а людей немає — сказано й вибираємо далі", said)
        }
        suspend fun casePlace() {
            withContext(ui) { st.follow.moveMark(Offset(0.33f, 0.5f)) }; put("мітку перетягли — людина стає туди", 0.33, 0.5); check(st.follow.keep == 0, "налаштування «де зараз» лишилось")
            withContext(ui) { st.follow.changeKeep(1) }; put("«по центру» діє одразу", 0.5, 0.36)
            withContext(ui) { st.follow.changePlace(Offset(0.66f, 0.42f)) }; put("«своє місце» діє одразу", 0.66, 0.42); check(st.follow.keep == 2, "вибрали місце — воно й увімкнулось")
            val l = line(0.0 to az0, 1.0 to az0, 4.0 to az0 - 9 * k, 9.0 to az0 - 9 * k); walkAfter { FcSpot(l(it), el0) }; delay(4500); put("пройшла — знову на своєму місці", 0.66, 0.42)
            withContext(ui) { st.follow.changeFree(2) }; val p0 = yard.head().first; val b = az0 - 9 * k; val w = line(0.0 to b, 3.0 to b + 3.5 * k, 60.0 to b + 3.5 * k); walkAfter { FcSpot(w(it), el0) }; delay(4500); check(abs(yard.head().first - p0) < 0.2, "велика вільна зона: крок убік — голова стоїть", "%+.2f°".format(yard.head().first - p0))
            withContext(ui) { st.follow.changeFree(0) }; put("мала зона — одразу підводить", 0.66, 0.42)
        }
        suspend fun caseLimit() {
            withContext(ui) { st.follow.changeLimit(0) }; val p0 = yard.head().first; val l = line(0.0 to az0, 5.0 to az0 + 24, 10.0 to az0 + 24, 14.0 to az0 + 4, 60.0 to az0 + 4); walkAfter { FcSpot(l(it), el0) }
            check(until(9.0, "межа") { st.follow.phase == FollowPhase.EDGE }, "пішла за межу — сказано на екрані"); delay(3000); val p1 = yard.head().first; check(p1 - p0 in 13.0..16.5, "голова стоїть на межі ±15°", "%+.1f°".format(p1 - p0))
            check(until(9.0, "вернулась") { st.follow.phase == FollowPhase.LEAD }, "вернулась — веде далі"); delay(5500); val r = span(now() - 1, now(), ref); check(r.first < 0.05, "і знову на своєму місці", "${"%.1f".format(r.first * 100)} %")
        }
        suspend fun caseBack() {
            withContext(ui) { st.follow.changeGone(1) }; val p0 = yard.head(); val l = line(0.0 to az0, 4.0 to az0 + 12 * k, 60.0 to az0 + 12 * k); walkAfter { if (it < 4.5) FcSpot(l(it), el0) else FcSpot(az0, el0, here = it > 22) }
            check(until(12.0, "вертається") { st.follow.phase == FollowPhase.BACK }, "зникла — за кілька секунд голова вертається на початок"); check(until(12.0, "на початку") { st.follow.phase == FollowPhase.LOST }, "стала й чекає"); val p1 = yard.head()
            check(abs(p1.first - p0.first) < 1.2 && abs(p1.second - p0.second) < 1.2, "стоїть там, де починали", "%+.2f · %+.2f°".format(p1.first - p0.first, p1.second - p0.second))
            check(until(14.0, "з’явилась") { st.follow.phase == FollowPhase.LEAD }, "з’явилась — веде далі"); delay(3500); val r = span(now() - 1, now(), ref); check(r.first < 0.06, "на своєму місці", "${"%.1f".format(r.first * 100)} %")
        }
        suspend fun caseBlock() {                                                      // голову притримали (або вибрано картинку іншої камери): «їде», а кадр стоїть
            yard.stuck = yard.head(); val p0 = (yard.get("/api/mocktrue")["pos"] as List<*>)[0] as Double; val l = line(0.0 to az0, 3.0 to az0 + 7 * k, 60.0 to az0 + 7 * k); val a = now(); walkAfter { FcSpot(l(it), el0) }
            val quit = until(15.0, "саме вимкнулось") { !st.follow.active }; val gone = now() - a; delay(300); val p1 = (yard.get("/api/mocktrue")["pos"] as List<*>)[0] as Double
            check(quit && gone < 9, "голова їде, а картинка стоїть — стеження саме вимикається", "через ${"%.1f".format(gone)} с від першого кроку людини, послали голову на ${"%.1f".format(p1 - p0)}°: $said")
        }
        suspend fun caseAfter() {                                                      // точки записано, далі водили людину, тоді «Пуск»: програма має пройти свої місця
            withContext(ui) { st.follow.toggle(); yard.get("/api/ptz/point?bank=0&op=clear"); st.head.loadBank(); st.head.panel(true) }; until(8.0, "початок") { st.head.origin?.shot != null }
            val spots = arrayListOf(yard.head()); withContext(ui) { st.head.x = 0.6f; st.head.begin() }; delay(2200); withContext(ui) { st.head.release() }; delay(1700)
            withContext(ui) { st.head.addHere() }; until(5.0, "дві точки") { st.head.program.size == 2 }; spots += yard.head(); delay(500); withContext(ui) { st.head.run(0, only = true) }; delay(1500); until(12.0, "на початку") { !st.head.running }; delay(700)
            val (x, _) = off(); check(choose(), "знову ведемо", "людина в кадрі на ${"%.2f".format(x)}")
            val l = line(0.0 to az0, 4.0 to az0 + 14 * k, 6.0 to az0 + 14 * k, 10.0 to az0 + 2 * k, 15.0 to az0 + 12 * k, 60.0 to az0 + 12 * k); walkAfter { FcSpot(l(it), el0) }; delay(17000); val g = gap()
            withContext(ui) { st.follow.toggle(); st.head.run() }; val came = arrayOfNulls<Pair<Double, Double>>(2); val t = System.nanoTime(); var step = -1
            while ((System.nanoTime() - t) / 1e9 < 25) { val m = yard.get("/api/ptz")["prog"].obj(); val i = m.num("step")!!.toInt(); if (i in 0..1 && m["phase"] == "hold") came[i] = yard.head(); if (step >= 0 && i < 0) break; step = i; delay(40) }
            val e = came.mapIndexed { i, c -> if (c == null) 99.0 else max(abs(c.first - spots[i].first), abs(c.second - spots[i].second)) }
            check(e.max() < 0.4, "після стеження програма проходить записані місця", "похибки ${e.joinToString { "%.2f".format(it) }}°; міст після стеження помилявся на ${"%+.2f".format(g.first)}°, точки ${spots.joinToString { "%.1f".format(it.first) }}°"); check(st.sight.follows != false, "картинку не названо чужою")
        }
        suspend fun caseJoy() {                                                        // без стеження: людину веде оператор ручкою, панель програми відкрита
            withContext(ui) { st.follow.toggle(); st.sight.open = true }; delay(5000); val g0 = gap(); var alien = false; var worst = 0.0; val still = ArrayList<Double>(); val a = System.nanoTime()
            val l = line(0.0 to az0, 1.0 to az0, 5.0 to az0 + 13 * k, 9.0 to az0 + 13 * k, 14.0 to az0 + 26 * k, 18.0 to az0 + 26 * k, 25.0 to az0 + 6 * k, 29.0 to az0 + 6 * k, 33.0 to az0 + 15 * k, 60.0 to az0 + 15 * k); walkAfter { FcSpot(l(it), el0) }
            val lagged = ArrayDeque<Double>(); var on = false; var shown = 0L
            while ((System.nanoTime() - a) / 1e9 < 38) {
                lagged.addLast(off().first - ref.first); if (lagged.size > 4) lagged.removeFirst(); val e = lagged.first(); val v = (abs(e) - 0.03).coerceAtLeast(0.0) * 6 * sign(e)
                withContext(ui) { if (v != 0.0) { st.head.x = v.coerceIn(-1.0, 1.0).toFloat(); st.head.begin(); on = true } else if (on) { st.head.release(); on = false } }
                if (st.sight.follows == false) alien = true; val g = gap(); val d = abs(g.first - g0.first); worst = max(worst, d); if (!on && !st.head.moving && System.nanoTime() - st.head.movedAt > 2_500_000_000L) still += d
                if (System.nanoTime() - shown > 4_000_000_000L) { shown = System.nanoTime(); println("${at()}  людина в кадрі %+.0f %%, голова %+.1f°, похибка моста %+.2f°, зір ${st.sight.state}, картинка ${st.sight.follows}".format(e * 100, yard.head().first, g.first - g0.first)) }
                delay(80)
            }
            withContext(ui) { st.head.stop() }; delay(4000); val g1 = gap(); val d = max(abs(g1.first - g0.first), abs(g1.second - g0.second))
            check(!alien, "картинку зали не названо чужою, поки людина стоїть у кадрі"); check(worst < 3.0 && still.average() < if (mm < 60) 0.3 else 1.0, "міст не збито з місця", "найбільша похибка ${"%.2f".format(worst)}°"); check(d < if (mm < 60) 0.5 else 1.3, "наприкінці міст знає, де голова", "похибка ${"%.2f".format(d)}°")
            println("похибка моста, коли голова стоїть: середня ${"%.2f".format(still.average())}°, найбільша ${"%.2f".format(still.maxOrNull() ?: 0.0)}°")
        }
        suspend fun caseWalk() {
            val l = line(0.0 to az0, 1.0 to az0, 5.0 to az0 + 14 * k, 9.0 to az0 + 14 * k); tour("пройшла 14° за 4 с", 9.0, 0.30) { FcSpot(l(it), el0, turned = turned) }
            val a1 = az0 + 14 * k; val m = line(0.0 to a1, 6.0 to a1 - 9 * k, 10.0 to a1 - 9 * k); val v = line(0.0 to el0, 6.0 to el0 - 2.5 * k, 10.0 to el0 - 2.5 * k); tour("поволі назад і вниз", 11.0, 0.22) { FcSpot(m(it), v(it), turned = turned) }
            val b1 = a1 - 9 * k; val c1 = el0 - 2.5 * k; val a = now(); walkAfter { FcSpot(b1 + 0.5 * k * sin(it * 1.3), c1 + 0.2 * k * sin(it * 0.9), turned = turned) }; delay(9000); val r = span(a + 1, now(), ref)
            check(r.third <= 1, "говорить і похитується ±0,5° — голова не сіпається", "рушань ${r.third}")
        }
        suspend fun caseHand() {                                                       // оператор поправив кадр ручкою посеред стеження
            withContext(ui) { st.head.x = 0.35f; st.head.begin() }; val held = until(1.0, "ведете ви") { st.follow.phase == FollowPhase.HELD }; delay(1300); val b = yard.head().first; withContext(ui) { st.head.release() }
            check(held, "ручку взяли — стеження поступилося"); check(b > origin.first + 1.0, "ручка справді веде голову", "%+.1f°".format(b))
            check(until(4.0, "знову ведемо") { st.follow.phase == FollowPhase.LEAD }, "відпустили — веде далі"); delay(1500); val r1 = off(); delay(3000); val s1 = span(now() - 3, now(), r1)
            check(s1.third == 0, "тримає там, де залишили: назад не тягне", "обличчя на ${"%.2f".format(r1.first)}, було ${"%.2f".format(ref.first)}")
            val l = line(0.0 to az0, 3.0 to az0 + 9 * k, 7.0 to az0 + 9 * k); val a = now(); walkAfter { FcSpot(l(it), el0) }; delay(7000); val r2 = span(now() - 1, now(), r1); val m2 = span(a, now(), r1)
            check(r2.first < 0.05 && m2.first < 0.35, "людина пішла — веде з новим кадром", "найбільше ${"%.1f".format(m2.first * 100)} %, наприкінці ${"%.1f".format(r2.first * 100)} %")
            withContext(ui) { st.head.stop() }; delay(100); check(!st.follow.active, "«Стоп» вимикає стеження", said); val p1 = yard.head().first; delay(1200); check(abs(yard.head().first - p1) < 0.25, "голова стоїть")
        }
        suspend fun caseProg() {                                                       // під час стеження запустили програму голови: вона має пройти до кінця
            yard.get("/api/ptz/point?bank=0&op=clear"); val p0 = yard.get("/api/ptz")["pos"].let { it as List<*> }.map { (it as Double) }
            for ((dp, dt) in listOf(0.0 to 0.0, 8.0 to 0.0)) yard.get("/api/ptz/point?bank=0&op=add&pan=${p0[0] + dp}&tilt=${p0[1] + dt}"); withContext(ui) { st.head.loadBank() }; delay(700)
            val l = line(0.0 to az0, 3.0 to az0 + 6 * k, 30.0 to az0 + 6 * k); walkAfter { FcSpot(l(it), el0) }; delay(1500); println("${at()}  пуск програми посеред стеження, точок ${st.head.program.size}"); withContext(ui) { st.head.run() }; delay(150)
            check(!st.follow.active, "пуск програми вимикає стеження", said); check(until(4.0, "програма пішла") { st.head.running }, "програма пішла")
            val far = until(40.0, "програма дійшла") { !st.head.running }; val m = yard.get("/api/ptz")["prog"].obj(); val last = yard.head().first; val near = abs(last - p0[0] - 8) < 1.2
            check(far && (m["err"] ?: "") == "" && near, "програма пройшла до кінця, її ніхто не перебив", "err=${m["err"]}, голова ${"%+.1f".format(last)}°, ціль ${"%+.1f".format(p0[0] + 8)}")
            if (!near) { println("міст зараз: $m; програма вважає: ${st.head.status["prog"]}, відповідь ${System.currentTimeMillis() - st.head.statusAt} мс тому"); println(java.net.URL("http://${args[0]}/api/mockhead").readText().takeLast(2600)) }
            val p1 = yard.head().first; walkAfter { FcSpot(az0 - 5, el0) }; delay(2500); check(abs(yard.head().first - p1) < 0.3, "після програми стеження саме не вмикається")
        }
        suspend fun caseLost() {                                                       // вийшла з кадру за завісу й повернулась
            val l = line(0.0 to az0, 2.5 to az0 + 8 * k, 60.0 to az0 + 8 * k); walkAfter { FcSpot(l(it), el0, here = it !in 2.6..8.0) }
            check(until(6.0, "зникла") { st.follow.phase == FollowPhase.LOST }, "зникла — сказано на екрані"); delay(1500); val p1 = yard.head().first; delay(1500); check(abs(yard.head().first - p1) < 0.25, "поки не видно — голова стоїть", "%+.1f°".format(p1))
            check(until(9.0, "повернулась") { st.follow.phase == FollowPhase.LEAD }, "повернулась — веде далі"); delay(3500); val r = span(now() - 1, now(), ref); check(r.first < 0.06, "і знову на своєму місці", "${"%.1f".format(r.first * 100)} %")
            walkAfter { FcSpot(az0 + 8 * k, el0, here = false) }; val gone = now(); check(until(40.0, "здалась") { !st.follow.active }, "пів хвилини нікого — вимикається сама", "через ${"%.0f".format(now() - gone)} с: $said")
        }
        suspend fun caseNet() {                                                        // зв’язок із мостом зник посеред руху й повернувся
            val l = line(0.0 to az0, 4.0 to az0 + 13 * k, 60.0 to az0 + 13 * k); walkAfter { FcSpot(l(it), el0) }; delay(1500); yard.get("/api/mockfault?drop=1&all=1&uloss=1"); val cut = now(); println("${at()}  зв’язку немає")
            val told = until(14.0, "сказано") { st.follow.phase == FollowPhase.NOLINK }; check(told, "немає зв’язку — сказано на екрані", "через ${"%.1f".format(now() - cut)} с"); val p1 = yard.head().first; delay(1200); check(abs(yard.head().first - p1) < 0.25, "голова сама стала")
            yard.get("/api/mockfault?drop=0&all=0&uloss=0"); println("${at()}  зв’язок повернувся"); check(until(12.0, "знову веде") { st.follow.phase == FollowPhase.LEAD }, "зв’язок повернувся — веде далі"); delay(5000); val r = span(now() - 1, now(), ref); check(r.first < 0.06, "і наздогнала", "${"%.1f".format(r.first * 100)} %")
        }
        suspend fun caseDeaf() {                                                       // міст живий, а голова на кілька секунд замовкла по радіо (схоже на 25.12.2026, 11:35): почекати й вести далі
            var az = az0
            for ((n, sec) in listOf(2.5, 5.0).withIndex()) {
                val a1 = az; val b1 = a1 + (if (n == 0) 11 else -11) * k; az = b1; val l = line(0.0 to a1, 5.0 to b1, 60.0 to b1); walkAfter { FcSpot(l(it), el0) }; delay(1500)
                yard.get("/api/mockfault?deaf=1"); println("${at()}  голова не відповідає"); val cut = now(); until(sec, "голова мовчить") { !st.follow.active }; val gone = now() - cut
                yard.get("/api/mockfault?deaf=0"); println("${at()}  голова знову відповідає"); check(st.follow.active, "голова мовчала $sec с — стеження не вимкнулось", if (st.follow.active) "" else "вимкнулось через ${"%.1f".format(gone)} с: $said"); if (!st.follow.active) break
                check(until(8.0, "знову веде") { st.follow.phase == FollowPhase.LEAD }, "голова озвалась — веде далі"); delay(5000); val r = span(now() - 1, now(), ref); check(r.first < 0.06, "і наздогнала", "${"%.1f".format(r.first * 100)} %")
            }
        }
        suspend fun caseEarly() { val l = line(0.0 to az0, 0.5 to az0, 4.5 to az0 + 11 * k, 60.0 to az0 + 11 * k); tour("голова знову чує — веде", 7.5, 0.30) { FcSpot(l(it), el0) } }
        suspend fun caseOneway() {                                                     // голова чує, а її підтвердження до моста не доходять: видно це лише з картинки
            yard.get("/api/mockfault?oneway=1"); val l = line(0.0 to az0, 5.0 to az0 + 13 * k, 9.0 to az0 + 13 * k); val a = now()
            tour("підтвердження губляться: пройшла 13° за 5 с", 9.0, 0.30) { FcSpot(l(it), el0) }; val a1 = az0 + 13 * k; val m = line(0.0 to a1, 5.0 to a1 - 10 * k, 9.0 to a1 - 10 * k); tour("…і назад", 9.0, 0.30) { FcSpot(m(it), el0) }
            val off = synchronized(log) { log.count { it.t >= a && it.ph != FollowPhase.LEAD } }; check(st.follow.active && off == 0, "веде за картинкою без перерви", "не вела $off разів по 40 мс"); yard.get("/api/mockfault?oneway=0")
        }
        suspend fun caseNoise() {                                                      // радіо раз у раз глухне на 0,3–0,9 с, людина ходить без спинки
            val rnd = Random(System.getProperty("bmpcc.seed")?.toLong() ?: 7L); val a = now(); walkAfter { FcSpot(az0 + 9 * k * sin(it * 0.55), el0) }; var n = 0; var sum = 0.0
            while (now() - a < 32 && st.follow.active) {
                delay(700L + rnd.nextInt(1500)); val ms = 300L + rnd.nextInt(600); yard.get("/api/mockfault?deaf=1"); delay(ms); yard.get("/api/mockfault?deaf=0"); n++; sum += ms / 1000.0
            }
            check(st.follow.active, "радіо глухло $n разів, разом ${"%.1f".format(sum)} с — стеження не вимкнулось", if (st.follow.active) "" else said)
            val r = span(a, now(), ref); check(r.first < 0.32, "людина лишається в кадрі", "найбільше ${"%.1f".format(r.first * 100)} %"); val c = yard.spot().az; walkAfter { FcSpot(c, el0) }; delay(4500); val e = span(now() - 1, now(), ref); check(e.first < 0.06, "стала — на своєму місці", "${"%.1f".format(e.first * 100)} %")
        }
        suspend fun caseDead() {                                                       // голову вимкнули посеред стеження: чекаємо пів хвилини й кажемо правду
            val l = line(0.0 to az0, 5.0 to az0 + 11 * k, 60.0 to az0 + 11 * k); walkAfter { FcSpot(l(it), el0) }; delay(1500); yard.get("/api/mockfault?deaf=1"); val cut = now(); println("${at()}  голову вимкнули")
            check(until(4.0, "сказано") { st.follow.phase == FollowPhase.NOLINK }, "не відповідає — сказано на екрані", "через ${"%.1f".format(now() - cut)} с"); val quit = until(36.0, "вимкнулось") { !st.follow.active }; delay(200)
            check(quit && now() - cut > 28 && said == ua.bmpcc.control.ui.s("hf_end_link"), "пів хвилини мовчить — вимикається й каже, що немає зв’язку", "через ${"%.0f".format(now() - cut)} с: $said"); yard.get("/api/mockfault?deaf=0")
        }
        suspend fun caseMute() {                                                       // міст чує, а його відповіді по 1,6 с не доходять (так на живому мосту 25.12.2026): що голова слухається, видно з картинки
            yard.get("/api/mockfault?umute=1600&uevery=2800&uback=0")
            val l = line(0.0 to az0, 0.5 to az0, 5.0 to az0 + 13 * k, 9.0 to az0 + 13 * k); tour("відповіді губляться: пройшла 13° за 4,5 с", 9.0, 0.145) { FcSpot(l(it), el0) }
            val a1 = az0 + 13 * k; val m = line(0.0 to a1, 5.0 to a1 - 10 * k, 9.0 to a1 - 10 * k); tour("…і назад", 9.0, 0.145) { FcSpot(m(it), el0) }
            yard.get("/api/mockfault?uback=1"); val a2 = a1 - 10 * k                  // тепер не доходять і команди: голова стоїть, і вести наосліп не можна
            val n = line(0.0 to a2, 6.0 to a2 + 9 * k, 11.0 to a2 + 9 * k); val a = now(); walkAfter { FcSpot(n(it), el0) }; delay(12500); val r = span(a, now(), ref)
            check(r.first < 0.35, "не доходять і команди: лишається в кадрі", "найбільше ${"%.1f".format(r.first * 100)} %"); yard.get("/api/mockfault?umute=0&uback=0"); delay(2500)
            val e = span(now() - 1, now(), ref); check(e.first < 0.05, "зв’язок відновився — на своєму місці", "${"%.1f".format(e.first * 100)} %")
        }
        suspend fun caseBad() {                                                        // зв’язок поганий: затримка й втрати, як 24.12 увечері
            yard.get(if (overHttp) "/api/mockfault?delay=250&drop=0.1&busy=0.05&all=1" else "/api/mockfault?delay=500&drop=0.1&busy=0.05&all=1&uloss=0.18&udmin=20&udmax=240"); delay(1500)
            val l = line(0.0 to az0, 1.0 to az0, 6.0 to az0 + 12 * k, 11.0 to az0 + 12 * k); val a = now(); walkAfter { FcSpot(l(it), el0) }; delay(12000); val r = span(a, now(), ref); val late = now()
            until(8.0, "на місці") { span(now() - 0.6, now(), ref).first < 0.08 }; val e = span(now() - 0.5, now(), ref)      // зв’язок міг пропасти саме наприкінці: голова підводить людину поволі
            check(r.first < 0.45, "поганий зв’язок: людина лишається в кадрі", "найбільше ${"%.1f".format(r.first * 100)} %"); check(e.first < 0.08, "наприкінці — на місці", "${"%.1f".format(e.first * 100)} %, через ${"%.1f".format(now() - late)} с"); yard.get("/api/mockfault?delay=0&drop=0&busy=0&all=0")
        }
        suspend fun caseZoom() {                                                       // тримають зум блоком FZ-1, поки голова веде
            yard.get("/api/mockfz?on=1"); until(6.0, "блок FZ-1") { st.head.fzPresent }
            val l = line(0.0 to az0, 5.0 to az0 + 11 * k, 9.0 to az0 + 11 * k); val a = now(); walkAfter { FcSpot(l(it), el0) }; delay(1200); val z0 = st.head.fzPos("zoom") ?: 0f; withContext(ui) { st.head.zoomStart(1) }; delay(1500); withContext(ui) { st.head.zoomStop() }; delay(2500)
            val r = span(a, now(), ref); check(r.first < 0.30, "зум тримали — голова не зупинилась", "найбільше ${"%.1f".format(r.first * 100)} %"); until(3.0, "стан") { (st.head.fzPos("zoom") ?: 0f) > z0 + 0.05f }; check((st.head.fzPos("zoom") ?: 0f) > z0 + 0.05f, "кільце зуму повернулось", "%.2f → %.2f".format(z0, st.head.fzPos("zoom") ?: 0f))
            val z1 = yard.get("/api/ptz")["fz"].obj().num("zoom")!!; delay(1000); check(abs(yard.get("/api/ptz")["fz"].obj().num("zoom")!! - z1) < 0.01, "відпустили — кільце стоїть"); delay(3000); val e = span(now() - 1, now(), ref); check(e.first < 0.05, "людина на місці", "${"%.1f".format(e.first * 100)} %"); yard.get("/api/mockfz?on=0")
        }
        suspend fun headCases() { when (what.removePrefix("object").ifEmpty { "walk" }) {
            "box" -> caseBox()
            "who" -> caseWho()
            "place" -> casePlace()
            "limit" -> caseLimit()
            "back" -> caseBack()
            "block" -> caseBlock()
            "after" -> caseAfter()
            "joy" -> caseJoy()
            "walk" -> caseWalk()
            "hand" -> caseHand()
            "prog" -> caseProg()
            "lost" -> caseLost()
            "net" -> caseNet()
            "deaf" -> caseDeaf()
            "early" -> caseEarly()
            "oneway" -> caseOneway()
            "noise" -> caseNoise()
            "dead" -> caseDead()
            "mute" -> caseMute()
            "bad" -> caseBad()
            "zoom" -> caseZoom()
        } }
        if (focus) focusCases() else headCases()
        withContext(ui) { if (st.follow.active) st.follow.toggle() }; delay(400)
        out?.let { d -> d.mkdirs(); File(d, "$only.csv").printWriter().use { w -> w.println("t,x,y,ax,ay,sx,sy,phase,pan,tilt,az,mx,my,mw,match,lost"); for (m in log.toList()) w.println("%.3f,%.4f,%.4f,%.4f,%.4f,%d,%d,%s,%.3f,%.3f,%.3f,%.4f,%.4f,%.4f,%.2f,%d".format(java.util.Locale.ROOT, m.t, m.x, m.y, m.ax, m.ay, m.sx, m.sy, m.ph, m.pan, m.tilt, m.az, m.s?.cx ?: 0f, m.s?.cy ?: 0f, m.s?.w ?: 0f, m.s?.match ?: 0.0, if (m.s?.lost == true) 1 else 0)) } }
        println("кадрів ${yard.frames} за ${"%.0f".format(now())} с (${"%.1f".format(yard.frames / now())} к/с)")
    }
    println("\n$only: $ok добре, $bad погано"); exitProcess(if (bad == 0) 0 else 1)
}
