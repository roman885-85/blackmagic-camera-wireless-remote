// Чи їде тло картинки разом із головою. Увесь кадр разом (Correlator у Sight.kt) цього не скаже, коли оператор чи стеження веде
// людину: вона велика, яскрава й стоїть у кадрі на місці, а стіна позаду одноманітна — і здається, що голова не рушала
// (знайдено 24.12.2026 на стенді followChain). Тому дивимось клаптиками 16×16: де який опинився і чи по всьому кадру.
// У темряві дрібний клаптик — саме зерно, щокадру інше: здавалося б, що голову весь час повертають без нас. Там дивимось більшими,
// 32×32, на знімках без зерна, і питаємо, чи збіглися майже всі по всій ширині: гладкий клаптик будь-де з кимось та й збіжиться
// (25.12.2026, справжні темні записи: своє місце — «так» у 58–99 %, чуже — до 1 %, людина, що стоїть у кадрі, — до 6 %).
package ua.bmpcc.control.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object Backdrop {
    enum class Support { YES, LOCKED, UNKNOWN }
    private const val B = 16
    private const val N = (B / 2) * (B / 2)

    private fun mean(p: ByteArray, w: Int, x: Int, y: Int): Float {
        var s = 0; var j = 0
        while (j < B) { var o = (y + j) * w + x; val e = o + B; while (o < e) { s += p[o].toInt() and 255; o += 2 }; j += 2 }
        return s / N.toFloat()
    }
    /** Середня різниця двох клаптиків без різниці яскравості. */
    private fun gap(a: ByteArray, x: Int, y: Int, b: ByteArray, u: Int, v: Int, w: Int): Float {
        val ma = mean(a, w, x, y); val mb = mean(b, w, u, v); var s = 0f; var j = 0
        while (j < B) { var o = (y + j) * w + x; var q = (v + j) * w + u; val e = o + B; while (o < e) { s += abs((a[o].toInt() and 255) - ma - (b[q].toInt() and 255) + mb); o += 2; q += 2 }; j += 2 }
        return s / N
    }
    private fun rough(p: ByteArray, x: Int, y: Int, w: Int): Float {
        val m = mean(p, w, x, y); var s = 0f; var j = 0
        while (j < B) { var o = (y + j) * w + x; val e = o + B; while (o < e) { s += abs((p[o].toInt() and 255) - m); o += 2 }; j += 2 }
        return s / N
    }

    /** Скільки клаптиків із фактурою стоїть на тому самому місці й скільки їх узагалі. [hidden] — місця (частки кадру), на які не зважати. */
    fun still(a: EyeShot, b: EyeShot, hidden: (Float, Float) -> Boolean = { _, _ -> false }): Pair<Int, Int> {
        val w = a.w; val h = a.h; if (b.w != w || b.h != h) return 0 to 0
        var n = 0; var all = 0
        if (a.faint || b.faint) { tiles(a, b, 0, 0) { x, y, k -> if (!hidden(x.toFloat() / w, y.toFloat() / h)) { all++; if (k > 0) n++ } }; return n to all }
        for (y in 0..h - B step B) for (x in 0..w - B step B) {
            if (hidden((x + B / 2f) / w, (y + B / 2f) / h)) continue
            val r = rough(a.yuv, x, y, w); if (r < 2.5f) continue
            all++; if (gap(a.yuv, x, y, b.yuv, x, y, w) < max(0.4f * r, 1.2f)) n++
        }
        return n to all
    }

    /**
     * Чи справді картинка [b] — це [a], зсунута на [dx], [dy] пікселів: YES — збіглися прикмети по всьому кадру; LOCKED — лише в одному
     * місці, а решта прикмет не там (збіглася людина, а не зала); UNKNOWN — прикмет замало. Рейки й гладкі краї прикметами не
     * вважаємо: вони схожі самі на себе за крок далі.
     */
    fun support(a: EyeShot, b: EyeShot, dx: Float, dy: Float): Support {
        val w = b.w; val h = b.h; if (a.w != w || a.h != h) return Support.UNKNOWN
        if (a.faint || b.faint) return dim(a, b, dx, dy)
        val p = b.yuv; val sx = Math.round(dx); val sy = Math.round(dy); val rx = 2 + (abs(dx) * 0.06f).toInt(); val ry = 2 + (abs(dy) * 0.06f).toInt()
        var hit = 0; var from = w; var to = 0; val miss = ArrayList<Int>()
        for (y in 0..h - B step 12) for (x in 0..w - B step 12) {
            val u = x - sx; val v = y - sy
            if (u < rx || v < ry || u > w - B - rx || v > h - B - ry) continue
            val r = rough(p, x, y, w); if (r < 3f) continue
            var alike = false
            for ((i, j) in AROUND) { val q = x + i; val z = y + j; if (q < 0 || z < 0 || q > w - B || z > h - B) continue; if (gap(p, x, y, p, q, z, w) < 0.6f * r) { alike = true; break } }
            if (alike) continue
            var best = Float.MAX_VALUE
            for (j in -ry..ry) for (i in -rx..rx) best = min(best, gap(p, x, y, a.yuv, u + i, v + j, w))
            if (best < 0.5f * r) { hit++; from = min(from, x); to = max(to, x) } else miss += x
        }
        val wide = to - from >= 0.4f * (w - abs(dx) - B)
        val out = miss.count { it < from - 12 || it > to + 12 }
        return when {
            hit >= 5 && wide && hit >= miss.size -> Support.YES
            hit >= 4 && !wide && out >= 4 -> Support.LOCKED
            else -> Support.UNKNOWN
        }
    }
    private const val T = 32
    /** Клаптики 32×32 знімків без зерна, коли [b] — це [a], зсунутий на [sx], [sy]: середина й чи збігся (1 — так, −1 — ні, 0 — ні те, ні се). Лише ті, де крізь зерно щось видно. */
    private inline fun tiles(a: EyeShot, b: EyeShot, sx: Int, sy: Int, each: (x: Int, y: Int, k: Int) -> Unit) {
        val w = b.w; val h = b.h; val pa = a.plain; val pb = b.plain
        val na = 6 * (a.grain * a.grain * 0.027f + 0.02f); val nb = 6 * (b.grain * b.grain * 0.027f + 0.02f)        // 0,027 — скільки зерна лишає згладжування
        for (y in 6..h - 6 - T step 16) for (x in 4..w - 4 - T step 16) {
            val u = x - sx; val v = y - sy
            if (u < 4 || v < 6 || u > w - 4 - T || v > h - 6 - T) continue
            var ma = 0f; var mb = 0f; var aa = 0f; var bb = 0f; var ab = 0f; var j = 0
            while (j < T) { var o = (y + j) * w + x; var q = (v + j) * w + u; val e = o + T; while (o < e) { val c = pa[q]; val d = pb[o]; ma += c; mb += d; aa += c * c; bb += d * d; ab += c * d; o += 2; q += 2 }; j += 2 }
            val k = 1f / ((T / 2) * (T / 2)); ma *= k; mb *= k; val va = aa * k - ma * ma; val vb = bb * k - mb * mb
            if (va < na && vb < nb) continue
            val r = if (va <= 0f || vb <= 0f) 0f else (ab * k - ma * mb) / sqrt(va * vb)
            each(x + T / 2, y + T / 2, if (r >= 0.6f) 1 else if (r < 0.35f) -1 else 0)
        }
    }
    // Спільну частину ділимо на шість смуг: зала — це коли сходяться принаймні три, і не всі поруч
    private fun dim(a: EyeShot, b: EyeShot, dx: Float, dy: Float): Support {
        val from = max(0f, dx); val part = (b.w - abs(dx)) / 6; val hit = IntArray(6); val miss = IntArray(6)
        tiles(a, b, Math.round(dx), Math.round(dy)) { x, _, k -> val i = ((x - from) / part).toInt().coerceIn(0, 5); if (k > 0) hit[i]++ else if (k < 0) miss[i]++ }
        val hits = hit.sum(); val all = hits + miss.sum(); var first = 9; var last = -9; var ok = 0; var no = 0
        for (i in 0 until 6) { val n = hit[i] + miss[i]; if (n < 2) continue; if (hit[i] >= 0.7f * n) { first = min(first, i); last = i; ok++ } else no++ }
        return when {
            hits >= 5 && hits >= 0.7f * all && ok >= 3 && last - first >= 3 -> Support.YES
            hits >= 3 && ok > 0 && last - first <= 2 && no >= 2 -> Support.LOCKED
            else -> Support.UNKNOWN
        }
    }
    private val AROUND = listOf(0 to 5, 0 to -5, 0 to 8, 0 to -8, 5 to 0, -5 to 0, 8 to 0, -8 to 0, 4 to 0, -4 to 0)
}
