package ua.bmpcc.control.ui

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Вирізка яскравості [w]×[h] навколо зони: кут [x0],[y0] — у пікселях джерела [srcW]×[srcH], взято кожен [step]-й піксель. */
internal class Patch(val b: ByteArray, val off: Int, val w: Int, val h: Int, val x0: Int, val y0: Int, val step: Int, val srcW: Int, val srcH: Int, val no: Long) {
    fun at(x: Int, y: Int) = b[off + y * w + x].toInt() and 255

    /** Скільки рядків і стовпчиків вирізки зайняли чорні поля (разом із межею): зверху, знизу, ліворуч, праворуч. */
    val bars: IntArray by lazy(LazyThreadSafetyMode.NONE) {
        fun flat(x: Int, y: Int, v: Int) = at(x, y).let { it <= BLACK && abs(it - v) <= 1 }
        fun row(y: Int): Boolean { val v = at(0, y); for (x in 0 until w) if (!flat(x, y, v)) return false; return true }
        fun col(x: Int, t: Int, d: Int): Boolean { val v = at(x, t); for (y in t until d) if (!flat(x, y, v)) return false; return true }
        var t = 0; while (t < h && row(t)) t++
        var d = 0; while (d < h - t && row(h - 1 - d)) d++
        var l = 0; var r = 0
        if (t + d < h) { while (l < w && col(l, t, h - d)) l++; while (r < w - l && col(w - 1 - r, t, h - d)) r++ }
        IntArray(4) { k -> intArrayOf(t, d, l, r)[k].let { if (it == 0) 0 else it + EDGE } }
    }

    private companion object { const val BLACK = 20; const val EDGE = 3 }      // чорне в сигналі — 16, у картинці — 0; межа поля — ще 2–3 рядки
}

/**
 * Різкість за парою кадрів: деталі трьох розмірів (1, 4 і 16 пікселів), зсув предмета між кадрами (пікселі джерела) і чи це той
 * самий кадр. [smear1], [smear4] — наскільки рух за час витримки змазав дрібні та середні деталі (квадрат набігу фази їхнього
 * малюнка). Скільки їх від цього пропало, відомо ([fine], [middle] — уже з поправкою); [calm] — поправка невелика, кадру можна вірити.
 */
internal class Detail(val e1: Double, val e4: Double, val e16: Double, val dx: Double, val dy: Double, val same: Boolean, val smear1: Double, val smear4: Double) {
    val fine get() = e1 * (1 + min(smear1, Details.SMEAR) / Details.LOSS)
    val middle get() = e4 * (1 + min(smear4, Details.SMEAR) / Details.LOSS)
    val calm get() = smear1 <= Details.SMEAR
}

/**
 * Скільки в зоні дрібних деталей (23.12.2026). Міряти один кадр не можна: на живій камері (ISO 10000) стара оцінка — сума
 * перепадів яскравості — майже вся складалася з шуму: різке й повністю розмите відрізнялися на 17–60 %, тож стеження
 * «бачило» розфокус там, де людина повернула голову, і гуляло кільцем. Тут перепади двох СУСІДНІХ кадрів перемножуються: шум у
 * них різний і в сумі зникає, лишається сам предмет — різке й розмите відрізняються у 8–27 разів.
 * Предмет між кадрами трохи зсувається: зсув знаходимо (сума різниць) і враховуємо, дробову частку пікселя — за сусідніми
 * зсувами ([peak]). Помилитися й на піксель не можна: деталей «стає» вдвічі менше, наче фокус утік. На неконтрастному предметі
 * сума різниць такої похибки не бачить, тож зсув уточнює сама енергія деталей — вона найбільша там, де кадри збіглися.
 *
 * Рух змазує деталі вже в самій камері. Скільки їх пропало, залежить і від швидкості, і від малюнка: рейки змазуються впоперек, а
 * вздовж — ні. Обидва числа тут є ([Detail.smear1]). Записи облич, що співають (23.12.2026, витримка 1/30 на 30 к/с, 21 000 пар кадрів):
 * деталей лишається 1 / (1 + змаз / 7). Половина кадрів людини, що просто стоїть і співає, змазана на 15–40 % — колись ми такі
 * кадри викидали, і стеження майже нічого не бачило: справжній збій фокуса помітило аж за півхвилини. Тепер їх виправляємо, а не
 * віримо лише зовсім змазаним.
 *
 * Чорні поля (камера знімає 17:9 чи 2.4:1, а сигнал 16:9) у вимір не беремо: їхня межа різка завжди, і зона біля краю кадру
 * здавалася різкою за будь-якого фокуса — автофокус там відмовляв («різкість не змінюється»).
 */
internal object Details {
    private const val MAX_PIXELS = 40_000
    private const val SAMPLES = 2500
    private const val REACH = 12
    private const val FAR = 16

    /** Зона — у пікселях джерела: центр [zx],[zy], розміри [zw]×[zh]; [px],[py] — очікуваний зсув предмета від [a] до [b]; [open] — яку частину часу між кадрами відкритий затвор. */
    fun between(a: Patch, b: Patch, zx: Float, zy: Float, zw: Float, zh: Float, mask: BooleanArray?, px: Int, py: Int, open: Float = 1f): Detail? {
        if (a.step != b.step || a.srcW != b.srcW || a.srcH != b.srcH) return null
        val st = b.step
        val ox = (b.x0 - a.x0) / st; val oy = (b.y0 - a.y0) / st            // піксель (x, y) у b — це (x + ox, y + oy) у a, якщо предмет стоїть
        // рамка зони у вирізці b — і так, щоб для кожного зсуву було що читати в обох
        val fw = max(24, (zw / st).toInt()); val fh = max(24, (zh / st).toInt())
        val fx = ((zx - b.x0) / st - fw / 2f).toInt(); val fy = ((zy - b.y0) / st - fh / 2f).toInt()
        var l = max(fx, max(1, 1 + REACH + abs(px) - ox)); var t = max(fy, max(1, 1 + REACH + abs(py) - oy))
        var r = min(fx + fw, min(b.w, a.w - ox - REACH - abs(px)) - 2); var d = min(fy + fh, min(b.h, a.h - oy - REACH - abs(py)) - 2)
        if (r - l < 20 || d - t < 20) return null
        // чорні поля вирізки b; предмет зсунувся на (bx, by) — у вирізці a ті самі рядки не мають зайти на поле
        val bar = b.bars; val t0 = bar[0]; val d0 = b.h - bar[1]; val l0 = bar[2]; val r0 = b.w - bar[3]; val barred = bar.any { it > 0 }
        if (barred) { t = max(t, t0); d = min(d, d0 - 2); l = max(l, l0); r = min(r, r0 - 2); if (r - l < 20 || d - t < 20) return Detail(0.0, 0.0, 0.0, 0.0, 0.0, false, 0.0, 0.0) }

        // 1. На скільки зсунувся предмет: рідка сітка, усі зсуви від очікуваного місця назовні. Через один не можна — на рейках,
        //    ґратах, літерах малюнок повторюється, і сусідня рейка виходить схожішою за свою, що зсунута на піксель
        val g = max(1, sqrt((r - l).toFloat() * (d - t) / SAMPLES).toInt())
        fun cost(dx: Int, dy: Int, cut: Int): Int {
            var s = 0; var y = t
            while (y < d) {
                var i = b.off + y * b.w + l; var j = a.off + (y + oy - dy) * a.w + l + ox - dx
                val e = b.off + y * b.w + r
                while (i < e) { s += abs((b.b[i].toInt() and 255) - (a.b[j].toInt() and 255)); i += g; j += g }
                if (s >= cut) return s
                y += g
            }
            return s
        }
        val n = ((r - l + g - 1) / g) * ((d - t + g - 1) / g)
        val still = cost(0, 0, Int.MAX_VALUE)
        var best = still - n / 6; var bx = 0; var by = 0                        // «стоїть» — з невеликою перевагою: на гладкому зсув випадковий
        fun look(dx: Int, dy: Int) { val s = cost(dx, dy, best); if (s < best) { best = s; bx = dx; by = dy } }
        look(px, py)
        for (k in 1..REACH) {
            for (v in -k..k) { look(px + v, py - k); look(px + v, py + k) }
            for (v in -k + 1 until k) { look(px - k, py + v); look(px + k, py + v) }
        }

        // 2. Енергія деталей: добуток перепадів пари кадрів (по горизонталі й вертикалі)
        l = max(l, 1); t = max(t, 1)
        val l1 = l; val t1 = t; val r1 = r; val d1 = d
        val every = (r - l) * (d - t) / MAX_PIXELS + 1
        val m = ObjectFinder.MASK
        var n1 = 0L; var n4 = 0L; var n16 = 0L; var sum = 0L
        var c0 = 0L; var xm = 0L; var xp = 0L; var ym = 0L; var yp = 0L; var c16 = 0L
        var c4 = 0L; var xm4 = 0L; var xp4 = 0L; var ym4 = 0L; var yp4 = 0L
        val A = a.b; val B = b.b; val aw = a.w; val bw = b.w
        fun u(x: ByteArray, i: Int) = x[i].toInt() and 255
        fun pass() {
            n1 = 0L; n4 = 0L; n16 = 0L; sum = 0L; c0 = 0L; xm = 0L; xp = 0L; ym = 0L; yp = 0L; c16 = 0L; c4 = 0L; xm4 = 0L; xp4 = 0L; ym4 = 0L; yp4 = 0L
            l = l1; t = t1; r = r1; d = d1
            if (barred) { t = max(t, t0 + by); d = min(d, d0 + by - 2); l = max(l, l0 + bx); r = min(r, r0 + bx - 2) }
            var y = t
            while (y < d) {
                val row = ((y - fy) * m / fh).coerceIn(0, m - 1) * m
                val far4 = y + 5 < b.h && y + oy - by + 5 < a.h && max(y, y - by) + 5 < d0; val far16 = y + FAR < b.h && y + oy - by + FAR < a.h && max(y, y - by) + FAR < d0
                for (x in l until r) {
                    if (mask != null && !mask[row + ((x - fx) * m / fw).coerceIn(0, m - 1)]) continue
                    val i = b.off + y * bw + x; val j = a.off + (y + oy - by) * aw + x + ox - bx
                    val v = u(B, i); val p = u(A, j)
                    sum += v; n1++
                    val gx = u(B, i + 1) - v; val gy = u(B, i + bw) - v
                    val right = u(A, j + 1); val down = u(A, j + aw); val left = u(A, j - 1); val up = u(A, j - aw)
                    c0 += gx * (right - p) + gy * (down - p)
                    xm += gx * (p - left) + gy * (u(A, j + aw - 1) - left)
                    xp += gx * (u(A, j + 2) - right) + gy * (u(A, j + aw + 1) - right)
                    ym += gx * (u(A, j - aw + 1) - up) + gy * (p - up)
                    yp += gx * (u(A, j + aw + 1) - down) + gy * (u(A, j + 2 * aw) - down)
                    if (x and 1 == 0 && far4 && x + 5 < bw && x + ox - bx + 5 < aw && max(x, x - bx) + 5 < r0) {
                        val hx = u(B, i + 4) - v; val hy = u(B, i + 4 * bw) - v; val k = j + 4 * aw
                        c4 += hx * (u(A, j + 4) - p) + hy * (u(A, k) - p); n4++
                        xm4 += hx * (u(A, j + 3) - left) + hy * (u(A, k - 1) - left); xp4 += hx * (u(A, j + 5) - right) + hy * (u(A, k + 1) - right)
                        ym4 += hx * (u(A, j + 4 - aw) - up) + hy * (u(A, k - aw) - up); yp4 += hx * (u(A, j + 4 + aw) - down) + hy * (u(A, k + aw) - down)
                    }
                    if (far16 && x + FAR < bw && x + ox - bx + FAR < aw && max(x, x - bx) + FAR < r0) { c16 += (u(B, i + FAR) - v) * (u(A, j + FAR) - p) + (u(B, i + FAR * bw) - v) * (u(A, j + FAR * aw) - p); n16++ }
                }
                y += every
            }
        }
        pass()
        // сусідній зсув дає більше — кадри збігаються там, а не тут
        for (step in 0 until 3) {
            val top = maxOf(xm, xp, ym, yp)
            if (top <= c0 + abs(c0) / 25) break
            val ux = if (top == xm) 1 else if (top == xp) -1 else 0; val uy = if (ux != 0) 0 else if (top == ym) 1 else -1
            if (abs(bx + ux - px) > REACH || abs(by + uy - py) > REACH) break
            bx += ux; by += uy; pass()
        }
        if (n1 < 200) return null
        val mean = sum.toDouble() / n1; val norm = mean * mean + 100
        fun e(c: Double, k: Long) = if (k > 0) max(0.0, c / k / norm) else 0.0
        val hx = peak(xm, c0, xp); val hy = peak(ym, c0, yp)
        val sx = bx - hx.at; val sy = by - hy.at                                  // xp — це зсув на піксель МЕНШИЙ, тож частка віднімається
        val gx = peak(xm4, c4, xp4); val gy = peak(ym4, c4, yp4); val o2 = open.toDouble() * open
        return Detail(e(c0 * min(hx.gain * hy.gain, 1.7), n1), e(c4 * min(gx.gain * gy.gain, 1.5), n4), e(c16.toDouble(), n16), sx * st, sy * st, still * 5 < n,
            (hx.w * hx.w * sx * sx + hy.w * hy.w * sy * sy) * o2, (gx.w * gx.w * sx * sx + gy.w * gy.w * sy * sy) * o2)
    }

    /** Вершина між трьома сусідніми зсувами: у скільки разів вона вища за середній, де вона (частка пікселя) й наскільки гостра. */
    private class Peak(val gain: Double, val at: Double, val w: Double)

    /**
     * Кадри збігаються не на цілому пікселі — середній зсув [mid] дає менше, ніж є насправді. Скільки саме, видно з сусідніх: на
     * дрібному малюнку (рейки, літери) справжнє лежить між гауссіаною та косинусом, на грубому вони дають те саме. На живих
     * кадрах із рухом до 0,6 пікселя це повертає 0,95–1,05 справжнього; парабола давала 0,7–0,8.
     */
    private fun peak(lo: Long, mid: Long, hi: Long): Peak {
        if (mid <= 0) return FLAT
        val a = lo.toDouble() / mid; val b = hi.toDouble() / mid
        if (a + b >= 1.9999) return FLAT                                           // у цей бік малюнок не міняється — рух уздовж нього не шкодить
        val w = min(acos(max(-1.0, (a + b) / 2)), 2.6)
        val f1 = (atan((b - a) / (2 * sin(w))) / w).coerceIn(-0.5, 0.5)
        val la = ln(max(a, 0.02)); val lb = ln(max(b, 0.02)); val k = -la - lb
        val f2 = if (k > 1e-6) ((lb - la) / (2 * k)).coerceIn(-0.5, 0.5) else 0.0
        return Peak(sqrt(exp((lb - la) * f2 / 4) / cos(w * f1)), (f1 + f2) / 2, w)
    }
    private val FLAT = Peak(1.0, 0.0, 0.0)
    const val SMEAR = 2.5                                                          // більше — поправка вже понад третину, такому кадру не віримо
    const val LOSS = 7.0
}
