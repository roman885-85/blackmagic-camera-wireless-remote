// «Зір» голови: де вона стоїть — за картинкою камери. Голова (Zifon) не повідомляє свого положення, а розрахунок моста за
// командами з кожним рухом потроху «пливе» (замір 23.12.2026: 0,3–1° за переїзд, за кілька хвилин повтору — десятки градусів),
// тому програма руху не поверталась туди, де її записали. Тут кадр звіряється зі знімками, про які відомо, де голова стояла
// (точки програми, опорні кадри), і виходить положення з точністю ~0,05–0,1°. Його програма повідомляє мосту (Bridge.ptzSee),
// а той виправляє рух на ходу (src/motion.h).
//
// Як: зсув між двома кадрами шукаємо фазовою кореляцією (БПФ 256×128): вона не залежить від яскравості, терпить людей, що
// ходять у кадрі, і перекриття лише на третину. Зсув у пікселях → градуси через фокусну відстань об’єктива.
//
// Темний зал на великому ISO: у матриці є свій сталий візерунок, він із головою не їде — і звірка «впізнавала» будь-яку точку там, де
// голова стоїть, хоч вона ще не доїхала (25.12.2026, справжня голова: за хвилину повтору камера дивилась у стелю). Тому частоти, де
// самé зерно, не рахуємо, а знайдений зсув ще перевіряємо: чи справді знімки без зерна там збігаються — і чи не так само поруч.
package ua.bmpcc.control.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Дрібний знімок усього кадру з помічника захоплення: площини Y, U, V по w×h байтів; [at] — коли прийшов (System.nanoTime). */
class EyeShot(val w: Int, val h: Int, val srcW: Int, val srcH: Int, val yuv: ByteArray, val at: Long = System.nanoTime()) {
    /** Зерно яскравості (σ, рівнів): чим точка відрізняється від восьми сусідів — на гладкому лише ним, а гладкого в кадрі більшість. */
    val grain: Float by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val hist = IntArray(2048); var n = 0; val p = yuv
        for (y in 1 until h - 1) { var o = y * w + 1; val e = o + w - 2
            while (o < e) {
                fun v(i: Int) = p[i].toInt() and 255
                val d = v(o - w - 1) + v(o - w + 1) + v(o + w - 1) + v(o + w + 1) - 2 * (v(o - w) + v(o + w) + v(o - 1) + v(o + 1)) + 4 * v(o)
                hist[minOf(abs(d), 2047)]++; n++; o++
            } }
        var s = 0; var m = 0; while (m < 2047 && s + hist[m] < n / 2) s += hist[m++]
        (m + if (hist[m] > 0) (n / 2f - s) / hist[m] - 0.5f else 0f).coerceAtLeast(0f) / 4.05f
    }
    /** Яскравість без зерна й без плавних переходів світла. */
    val plain: FloatArray by lazy(LazyThreadSafetyMode.PUBLICATION) { plain(light(), w, h) }
    /** Картинку ледь видно крізь зерно (темний зал): клаптик за клаптиком її не звірити — див. Backdrop. При світлі контраст більший за зерно в 28 і більше
     *  разів, у темряві — у 2–5 (справжні кадри, 25.12.2026). */
    val faint: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val g = grain
        if (g >= 3f) true else { val a = light(); blur(a, w, h, 2); blur(a, w, h, 1); val m = a.sum() / a.size; var q = 0f; for (v in a) q += (v - m) * (v - m); sqrt(q / a.size) < 8 * max(g, 0.4f) }
    }
    private fun light() = FloatArray(w * h) { (yuv[it].toInt() and 255).toFloat() }
    companion object {
        /** Рухоме середнє (2[r] + 1)×(2[r] + 1) на місці; за краєм — крайня точка. */
        fun blur(a: FloatArray, w: Int, h: Int, r: Int) {
            val k = 1f / (2 * r + 1)
            fun line(at: Int, step: Int, n: Int, t: FloatArray) {
                for (i in 0 until n) t[i] = a[at + i * step]
                var s = 0f; for (i in -r..r) s += t[i.coerceIn(0, n - 1)]
                for (i in 0 until n) { a[at + i * step] = s * k; s += t[minOf(i + r + 1, n - 1)] - t[maxOf(i - r, 0)] }
            }
            val t = FloatArray(max(w, h)); for (y in 0 until h) line(y * w, 1, w, t); for (x in 0 until w) line(x, w, h, t)
        }
        /** [a] без зерна (вікно 5×5, тоді 3×3) і без плавних переходів (мінус середнє 41×41). */
        fun plain(a: FloatArray, w: Int, h: Int): FloatArray {
            val o = a.copyOf(); blur(o, w, h, 2); blur(o, w, h, 1); val slow = a.copyOf(); blur(slow, w, h, 20)
            for (i in o.indices) o[i] -= slow[i]; return o
        }
    }
}

/** Двовимірне БПФ для розмірів-степенів двійки; місце під рядок і таблиці — одні на екземпляр (один потік). */
class Fft2(val w: Int, val h: Int) {
    private val n = max(w, h)
    private val co = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
    private val si = FloatArray(n / 2) { sin(2 * PI * it / n).toFloat() }
    private val tr = FloatArray(n); private val ti = FloatArray(n)

    private fun line(re: FloatArray, im: FloatArray, o: Int, len: Int, inverse: Boolean) {
        var j = 0
        for (i in 1 until len) {
            var bit = len shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val a = re[o + i]; re[o + i] = re[o + j]; re[o + j] = a; val b = im[o + i]; im[o + i] = im[o + j]; im[o + j] = b }
        }
        var size = 2
        while (size <= len) {
            val half = size shr 1; val step = n / size
            var i = 0
            while (i < len) {
                var k = 0
                for (q in 0 until half) {
                    val c = co[k]; val s = if (inverse) si[k] else -si[k]
                    val a = o + i + q; val b = a + half
                    val xr = re[b] * c - im[b] * s; val xi = re[b] * s + im[b] * c
                    re[b] = re[a] - xr; im[b] = im[a] - xi; re[a] += xr; im[a] += xi
                    k += step
                }
                i += size
            }
            size = size shl 1
        }
    }
    fun run(re: FloatArray, im: FloatArray, inverse: Boolean) {
        for (y in 0 until h) line(re, im, y * w, w, inverse)
        for (x in 0 until w) {
            for (y in 0 until h) { tr[y] = re[y * w + x]; ti[y] = im[y * w + x] }
            line(tr, ti, 0, h, inverse)
            for (y in 0 until h) { re[y * w + x] = tr[y]; im[y * w + x] = ti[y] }
        }
    }
}

/**
 * Кадр, готовий до звірки: спектр яскравості з вікном Ганна. [detail] — скільки в ньому контрасту без зерна (темрява й біла стіна — майже 0);
 * [floor] — потужність зерна на кожній частоті; [plain] — сам кадр без зерна й без плавних переходів світла.
 */
class Spectrum(val re: FloatArray, val im: FloatArray, val detail: Float, val floor: Float, val plain: FloatArray)

/** Зсув картинки [dx], [dy] (у пікселях дрібного кадру; плюс — праворуч і вниз) і [r] — надійність 0…1. */
class Shift(val dx: Float, val dy: Float, val r: Float, val second: Float)

class Correlator(val w: Int = 256, val h: Int = 128) {
    private val fft = Fft2(w, h)
    private val wx = FloatArray(w) { (0.5 - 0.5 * cos(2 * PI * it / (w - 1))).toFloat() }
    private val wy = FloatArray(h) { (0.5 - 0.5 * cos(2 * PI * it / (h - 1))).toFloat() }
    private val re = FloatArray(w * h); private val im = FloatArray(w * h); private val sure = FloatArray(w * h)
    private val power = wx.fold(0f) { s, v -> s + v * v } * wy.fold(0f) { s, v -> s + v * v }        // біле зерно σ дає на кожній частоті σ² × це
    private var pair: Pair<Spectrum, Spectrum>? = null            // остання звірка йшла крізь зерно: знайдене перевіряємо за самими кадрами

    /** Середня яскравість кількох знімків одного місця (менше шуму) → спектр. */
    fun spectrum(shots: List<EyeShot>): Spectrum = spectrum(shots, -1f)
    private fun spectrum(shots: List<EyeShot>, grain: Float): Spectrum {
        val a = FloatArray(w * h); var mean = 0f
        for (s in shots) for (i in a.indices) a[i] += (s.yuv[i].toInt() and 255).toFloat()
        val k = 1f / shots.size
        for (i in a.indices) { a[i] *= k; mean += a[i] }
        mean /= a.size
        val plain = EyeShot.plain(a, w, h)
        var dev = 0f
        for (i in a.indices) { val v = a[i] - mean; dev += v * v; a[i] = v * wx[i % w] * wy[i / w] }
        val b = FloatArray(w * h)
        fft.run(a, b, false)
        var floor = grain * grain * power
        if (grain < 0f) {                                        // найдрібніші частоти обох осей: сцени там уже немає, саме зерно
            var s = 0f; var n = 0; val fx = (w / 2 * 0.7f).toInt(); val fy = (h / 2 * 0.7f).toInt()
            for (y in fy + 1 until h - fy) for (x in fx + 1 until w - fx) { val i = y * w + x; s += a[i] * a[i] + b[i] * b[i]; n++ }
            floor = s / n
        }
        return Spectrum(a, b, sqrt((dev / a.size - floor / power).coerceAtLeast(0f)), floor, plain)
    }
    fun spectrum(shot: EyeShot) = spectrum(listOf(shot))
    /** Те саме, але середина кадру, збільшена в [k] разів, — ніби знято довшою фокусною. */
    fun spectrum(shot: EyeShot, k: Float): Spectrum {
        val out = ByteArray(w * h)
        for (y in 0 until h) {
            val v = h / 2f + (y + 0.5f - h / 2f) / k - 0.5f; val j = v.toInt().coerceIn(0, h - 2); val b = (v - j).coerceIn(0f, 1f)
            for (x in 0 until w) {
                val u = w / 2f + (x + 0.5f - w / 2f) / k - 0.5f; val i = u.toInt().coerceIn(0, w - 2); val a = (u - i).coerceIn(0f, 1f); val o = j * w + i
                fun p(q: Int) = (shot.yuv[q].toInt() and 255).toFloat()
                out[y * w + x] = ((p(o) * (1 - a) + p(o + 1) * a) * (1 - b) + (p(o + w) * (1 - a) + p(o + w + 1) * a) * b + 0.5f).toInt().toByte()
            }
        }
        return spectrum(listOf(EyeShot(w, h, shot.srcW, shot.srcH, out, shot.at)), shot.grain * 0.67f * k)         // збільшене зерно — крупніше й м’якше: уся його потужність — на нижчих частотах
    }

    /** Куди зсунулась картинка [b] відносно [a]. [band] < 1 — одну з них збільшено: дрібніших за це деталей у ній немає, шум не рахуємо. */
    fun shift(a: Spectrum, b: Spectrum, band: Float = 1f): Shift {
        val fx = (w / 2 * band).toInt(); val fy = (h / 2 * band).toInt(); val all = band >= 0.999f
        val na = 2 * a.floor; val nb = 2 * b.floor; var sum = 0f; var many = 0
        for (i in re.indices) {
            sure[i] = 0f
            if (!all) { val x = i % w; val y = i / w; if (minOf(x, w - x) > fx || minOf(y, h - y) > fy) { re[i] = 0f; im[i] = 0f; continue } }
            val r = b.re[i] * a.re[i] + b.im[i] * a.im[i]; val m = b.im[i] * a.re[i] - b.re[i] * a.im[i]
            val n = hypot(r, m)
            if (n > 1e-6f) { re[i] = r / n; im[i] = m / n } else { re[i] = 0f; im[i] = 0f }
            val pa = a.re[i] * a.re[i] + a.im[i] * a.im[i]; val pb = b.re[i] * b.re[i] + b.im[i] * b.im[i]; many++
            if (pa > na && pb > nb) { val q = (1 - na / pa) * (1 - nb / pb); sure[i] = q; sum += q }
        }
        // Скільки частот справді щось кажуть про залу: при світлі 14–35 %, у темряві — 2–11 % (справжні кадри, 25.12.2026)
        val dim = sum < CLEAR * many; pair = if (dim) Pair(a, b) else null
        if (dim) { val k = w * h / max(sum, 1f); for (i in re.indices) { re[i] *= sure[i] * k; im[i] *= sure[i] * k } }
        fft.run(re, im, true)
        var best = 0
        for (i in re.indices) if (re[i] > re[best]) best = i
        val px = best % w; val py = best / w
        // другий пік подалі від першого: повторюваний візерунок (рейки, ряди крісел) дає кілька майже однакових — такому не віримо
        var second = 0f; val by = if (dim) 6 else 4                // без дрібних частот і сам пік ширший
        for (y in 0 until h) { val ay = abs(y - py).let { minOf(it, h - it) }
            for (x in 0 until w) { val ax = abs(x - px).let { minOf(it, w - it) }; if (ax > by || ay > by) { val v = re[y * w + x]; if (v > second) second = v } } }
        return peak(px, py, second)
    }
    // Чи схожі самі кадри (без зерна й плавних переходів), якщо [b] — це [a], зсунутий на [dx], [dy]: −1…1; спільного замало — −1
    private fun alike(a: FloatArray, b: FloatArray, dx: Int, dy: Int): Float {
        val x0 = max(4, dx + 4); val x1 = minOf(w - 4, w - 4 + dx); val y0 = max(6, dy + 6); val y1 = minOf(h - 6, h - 6 + dy)
        if (x1 - x0 < 8 || y1 - y0 < 8 || (x1 - x0) * (y1 - y0) < w * h * 0.12f) return -1f
        var n = 0; var sa = 0f; var sb = 0f; var aa = 0f; var bb = 0f; var ab = 0f; var y = y0
        while (y < y1) { var o = y * w + x0; var q = (y - dy) * w + x0 - dx; val e = y * w + x1
            while (o < e) { val u = a[q]; val v = b[o]; sa += u; sb += v; aa += u * u; bb += v * v; ab += u * v; n++; o += 2; q += 2 }
            y += 2 }
        val va = aa - sa * sa / n; val vb = bb - sb * sb / n
        return if (va <= 0f || vb <= 0f) 0f else (ab - sa * sb / n) / sqrt(va * vb)
    }
    // Крізь зерно: пік є завжди — і від сталого візерунка матриці, й випадковий. Віримо, коли кадри там справді збігаються, а поруч — ні.
    private fun proven(p: Pair<Spectrum, Spectrum>, px: Int, py: Int, second: Float): Shift {
        fun c(x: Int, y: Int) = re[Math.floorMod(y, h) * w + Math.floorMod(x, w)]
        val top = c(px, py); val none = Shift(0f, 0f, 0f, 1f); if (top <= 0f || second > 0.92f * top) return none
        val ix = if (px > w / 2) px - w else px; val iy = if (py > h / 2) py - h else py
        val u = alike(p.first.plain, p.second.plain, ix, iy); if (u < 0.5f) return none
        for ((x, y) in AROUND) if (alike(p.first.plain, p.second.plain, ix + x, iy + y) > u - 0.15f) return none
        fun part(l: Float, r: Float): Float { val d = l - 2 * top + r; return if (d >= -1e-6f) 0f else (0.5f * (l - r) / d).coerceIn(-0.5f, 0.5f) }
        return Shift(ix + part(c(px - 1, py), c(px + 1, py)), iy + part(c(px, py - 1), c(px, py + 1)), u / 2, 0.5f)
    }
    /**
     * Найкращий збіг тієї самої звірки (останній виклик [shift]) неподалік місця, де картинка мала б бути: [dx] ± [rx], [dy] ± [ry]. Найвищий пік
     * дає найпомітніше в кадрі — людину, яка тим часом перейшла, а зала поруч — пік нижчий, але там, де голова за командами.
     */
    fun near(main: Shift, dx: Float, dy: Float, rx: Float, ry: Float): Shift {
        val x0 = kotlin.math.ceil(dx - rx).toInt(); val x1 = kotlin.math.floor(dx + rx).toInt(); val y0 = kotlin.math.ceil(dy - ry).toInt(); val y1 = kotlin.math.floor(dy + ry).toInt()
        fun at(x: Int, y: Int) = if (abs(x - main.dx) <= 6 && abs(y - main.dy) <= 6) 0f else re[Math.floorMod(y, h) * w + Math.floorMod(x, w)]      // сам найвищий пік і його схили — не рахуємо
        var px = x0; var py = y0; var top = 0f; var second = 0f
        for (y in y0..y1) for (x in x0..x1) { val v = at(x, y); if (v > top) { top = v; px = x; py = y } }
        if (top <= 0f) return Shift(0f, 0f, 0f, 1f)
        val by = if (pair != null) 6 else 4
        for (y in y0..y1) for (x in x0..x1) if (abs(x - px) > by || abs(y - py) > by) second = max(second, at(x, y))
        return peak(Math.floorMod(px, w), Math.floorMod(py, h), second)
    }
    private fun peak(px: Int, py: Int, second: Float): Shift {
        pair?.let { return proven(it, px, py, second) }
        var s = 0f; var sx = 0f; var sy = 0f
        for (j in -2..2) for (i in -2..2) {                    // центр мас навколо піку — дробова частина зсуву
            val v = max(0f, re[((py + j + h) % h) * w + (px + i + w) % w]); s += v; sx += v * i; sy += v * j
        }
        if (s <= 0f) return Shift(0f, 0f, 0f, 1f)
        val dx = px + sx / s; val dy = py + sy / s
        return Shift(if (dx > w / 2f) dx - w else dx, if (dy > h / 2f) dy - h else dy, s / (w * h), second / re[py * w + px].coerceAtLeast(1e-9f))
    }
    private companion object {
        const val CLEAR = 0.12f
        val AROUND = listOf(12 to 0, -12 to 0, 0 to 10, 0 to -10, 9 to 8, -9 to 8, 9 to -8, -9 to -8)
    }
}

/**
 * Знімок, про який відомо, де голова стояла. [focal] — фокусна об’єктива, мм (0 — невідома). [point] — точка програми (інакше —
 * опорний кадр: їх програма знімає сама, поки голову водять, і за ними знає, де голова, і між точками).
 * [frame] — у чиїй системі відліку його градуси: 0…99 — точки банку з цим номером (банки записують у різні дні, а розрахунок
 * моста між ними пливе — у кожного банку вона своя); від [Sight.FREE] — місце, з точками ще не зв’язане.
 * [trust] — доведено, що ця картинка їде разом із головою (а не з іншої камери й не стоп-кадр).
 */
class SightRef(var pan: Float, var tilt: Float, val focal: Float, val spec: Spectrum, val point: Boolean, var frame: Int, @Volatile var trust: Boolean, val still: Boolean = true, val shot: EyeShot? = null,
               /** Сам знімок — для звірки прикмет (Backdrop); у точок це [shot]. */ val pic: EyeShot? = shot) {
    internal var other: Pair<Float, Spectrum>? = null            // цей самий знімок, збільшений під іншу фокусну (зум повернули)
}

/** Де голова за картинкою в мить [at]; [r] — надійність; [sure] — збіглися прикмети по всьому кадру або те саме місце підтвердили кілька кадрів поспіль. */
class Seen(val pan: Float, val tilt: Float, val r: Float, val at: Long, val ref: SightRef, val sure: Boolean = false)
/** Де голова має бути за командами від останньої певної звірки, ± [room]°; [frame] — у чиїх градусах (як у [SightRef]); [gap] — на скільки градуси
 *  іншого відліку можуть від них відрізнятися (99 — невідомо: голову могли повернути без нас). */
class Guess(val pan: Float, val tilt: Float, val room: Float, val frame: Int, val gap: (Int) -> Float = { if (it == frame) 0f else 99f })

/**
 * Впізнавання місця. Один потік. Кожному кадру: спершу — знімок точки, куди їдемо, далі — найближчі точки й опорні кадри.
 * Місце, далеке від очікуваного, приймається лише коли його підтвердили три кадри поспіль.
 */
class Sight(private val cor: Correlator = Correlator()) {
    val refs = ArrayList<SightRef>()
    /** Пікселів дрібного кадру на одиницю тангенса: w × фокусна / ширина сенсора. 0 — невідомо. */
    var scale = 0f
    var focal = 0f
    var last: Seen? = null; private set
    /** Спектр останнього розглянутого кадру (null — темрява чи порожня стіна: порівнювати нема що). */
    var current: Spectrum? = null; private set
    /** Банк, за точками якого їдемо (чи який відкрито). Чужі точки не беремо: у них свої градуси. */
    var frame = 0; private set
    private var free = FREE
    private var far: Seen? = null; private var farN = 0
    private var key: Seen? = null                                // останній упізнаний опорний кадр
    private var hint: SightRef? = null; private var hintN = 0; private var hintDx = 0f; private var hintDy = 0f
    private val zoomed = HashMap<Float, Spectrum>()              // цей кадр, збільшений до фокусної старого знімка
    private var probe = 0
    private var joined = 0L
    private class Side(val dp: Float, val dt: Float, val n: Int, val at: Long, val frame: Int)
    private var side: Side? = null                               // залу знайдено осторонь найвищого збігу: на скільки це не там, де чекали, й скільки разів поспіль
    /** Опорні кадри системи відліку [from] перейшли в [frame], пересунувшись на стільки градусів: те, що запам’ятали про них, — теж. */
    var onJoin: ((from: Int, dPan: Float, dTilt: Float) -> Unit)? = null
    /** Стенди: чого не вистачило, щоб упізнати залу осторонь найвищого збігу. */
    var log: ((String) -> Unit)? = null
    /** Скільки разів система відліку зсунулась (join): порівнювати місця «до» й «після» такого зсуву не можна. */
    var turns = 0; private set
    fun reset() { side = null; last = null; far = null; farN = 0; key = null; hint = null; hintN = 0 }
    fun spectrum(shots: List<EyeShot>) = cor.spectrum(shots)
    /** Інший банк: опорні кадри лишаються, але з його точками ще не зв’язані. */
    fun turn(bank: Int) {
        if (bank == frame) return
        val id = free++
        for (r in refs) if (!r.point && r.frame == frame) r.frame = id
        frame = bank; hint = null; hintN = 0; far = null; farN = 0
    }
    /** Картинка їде разом із головою: усе, що бачили в цих системах відліку, — з нашої камери. */
    fun trust(frames: Set<Int>) { for (r in refs) if (r.frame in frames) r.trust = true }
    /** Чи пов’язане те, що бачимо, з точками банку. */
    fun tied(s: Seen) = s.ref.frame == frame

    // у скільки разів теперішня фокусна довша за ту, з якою знято (1 — та сама або невідома)
    private fun zoom(r: SightRef): Float = if (r.focal == 0f || focal == 0f) 1f else (focal / r.focal).let { if (abs(it - 1) < 0.03f) 1f else it }
    /** Знімок придатний на цьому зумі: точки — і на помітно іншому (менший кадр збільшуємо), опорні кадри — лише на своєму. */
    fun usable(r: SightRef): Boolean { val k = zoom(r); return k == 1f || r.shot != null && k in 1 / ZOOM..ZOOM }
    private fun ours(r: SightRef) = r.frame == frame || !r.point && r.frame >= FREE

    private fun compare(r: SightRef, cur: Spectrum, shot: EyeShot): Shift {
        val k = zoom(r)
        if (k == 1f) return cor.shift(r.spec, cur)
        if (k < 1f) return cor.shift(r.spec, zoomed.getOrPut(r.focal) { cor.spectrum(shot, 1 / k) }, k)
        val o = r.other?.takeIf { it.first == focal } ?: Pair(focal, cor.spectrum(r.shot!!, k)).also { r.other = it }
        return cor.shift(o.second, cur, 1 / k)
    }
    /** Градуси за зсувом: праворуч їде голова — картинка їде ліворуч; вгору — картинка вниз. */
    private fun place(ref: SightRef, s: Shift, shot: EyeShot): Pair<Float, Float> {
        val ky = (shot.srcH / shot.h.toFloat()) / (shot.srcW / shot.w.toFloat())          // дрібний кадр стиснутий по осях неоднаково
        val sc = scale / minOf(1f, zoom(ref))                                             // у якому збільшенні порівнювали
        return Pair(ref.pan - deg(atan(s.dx / sc)), ref.tilt + deg(atan(s.dy * ky / sc)))
    }
    /** Поле зору, ° (ширина, висота). */
    fun field(shot: EyeShot, sc: Float = scale): Pair<Float, Float> {
        val ky = (shot.srcH / shot.h.toFloat()) / (shot.srcW / shot.w.toFloat())
        return Pair(2 * deg(atan(shot.w / 2f / sc)), 2 * deg(atan(shot.h * ky / 2f / sc)))
    }

    /**
     * [pan], [tilt] — де голова приблизно зараз (розрахунок моста); [moving] — чи їде; [target] — точка, куди їдемо; [guess] — де вона має
     * бути за командами; [judge] — чи вірити, що кадр — це знімок, зсунутий у те місце (NO, MAYBE, SURE): питаємо до того, як щось
     * запам’ятати (людина в кадрі обманює кореляцію, див. Backdrop).
     */
    /** Найвищий збіг останнього погляду, хоч би й відкинутий — для журналу. */
    @Volatile var top = 0f; private set
    fun look(shot: EyeShot, pan: Float, tilt: Float, moving: Boolean, target: SightRef?, guess: Guess? = null, judge: (SightRef, Float, Float) -> Int = { _, _, _ -> MAYBE }): Seen? {
        current = null; zoomed.clear(); top = 0f
        if (scale <= 0f) return null
        val cur = cor.spectrum(shot)
        if (cur.detail < MIN_DETAIL) return null
        current = cur
        val here = field(shot)
        fun reach(r: SightRef): Pair<Float, Float> { val k = zoom(r); val f = if (k < 1f) field(shot, scale / k) else here; return Pair(f.first * REACH_X, f.second * REACH_Y) }
        // де ми, скоріш за все: щойно побачене або розрахунок моста
        val l = last?.takeIf { shot.at - it.at < FRESH }
        val x = l?.pan ?: pan; val y = l?.tilt ?: tilt
        fun away(r: SightRef): Float { val q = reach(r); return max(abs(r.pan - x) / q.first, abs(r.tilt - y) / q.second) }
        fun near(r: SightRef, p: Pair<Float, Float>): Boolean { val q = reach(r); return abs(p.first - r.pan) <= q.first && abs(p.second - r.tilt) <= q.second }
        val wait = far?.takeIf { shot.at - it.at < FRESH * 2 }?.ref
        val list = refs.filter { ours(it) && usable(it) }
        val order = list.sortedBy { r -> val a = away(r); if (r === wait) -2f else if (r === target && a < 1f) -1f else if (r.point && a < 0.8f) a * 0.5f else a }
        // Найвищий збіг — не зала: в кадрі людина, яка тим часом перейшла чи яку ведуть. Зала — нижчий збіг неподалік місця, де голова має
        // бути за командами (замір 24.12.2026, 37 мм: так її видно в 40–75 % кадрів, хибно — у 2 %; тому ще й чекаємо повторення)
        fun beside(r: SightRef, main: Shift): Seen? {
            val g = guess ?: return null; val pic = r.pic ?: return null
            val gap = g.gap(r.frame); if (gap > 4f || zoom(r) != 1f || !near(r, Pair(g.pan, g.tilt))) return null
            val ky = (shot.srcH / shot.h.toFloat()) / (shot.srcW / shot.w.toFloat()); val room = minOf(scale * tan(rad(minOf(g.room + gap, 10f))), shot.w * 0.105f)
            val q = cor.near(main, -scale * tan(rad(g.pan - r.pan)), scale * tan(rad(g.tilt - r.tilt)) / ky, room, room * 0.6f)
            val u = if (q.r < 0.08f || q.second > 0.7f) null else Backdrop.support(pic, shot, q.dx, q.dy)
            log?.invoke("осторонь %.2f°: r %.2f, другий %.2f, %s".format(place(r, q, shot).first, q.r, q.second, u))
            if (u == null || u == Backdrop.Support.LOCKED) return null
            val p = place(r, q, shot); val dp = p.first - g.pan; val dt = p.second - g.tilt; val o = side; val close = if (moving) 0.5f else 0.25f
            val n = (if (o != null && o.frame == r.frame && shot.at - o.at < 1_000_000_000L && abs(dp - o.dp) < close && abs(dt - o.dt) < close) o.n else 0) + if (u == Backdrop.Support.YES) 2 else 1
            side = Side(dp, dt, n, shot.at, r.frame)
            if (n < 4) return null
            far = null; farN = 0
            return Seen(p.first, p.second, q.r, shot.at, r, true).also { last = it }
        }
        fun attempt(r: SightRef, enough: Float): Seen? {
            val s = compare(r, cur, shot); val p = place(r, s, shot); top = max(top, s.r)
            val v = if (s.r < enough || s.second > 0.75f || !near(r, p)) NO else judge(r, p.first, p.second)
            if (v == NO) return beside(r, s)
            return if (accept(p, s, r, shot, x, y, if (l != null) (shot.at - l.at) / 1e9f else 9f, moving, v == CERTAIN)) last else null
        }
        // Місце знайоме, але з точками банку ще не зв’язане (голову повертали без програми, запис з іншого дня): щокадру
        // приміряємо ще один знімок точки. Збіглося тричі з тим самим зсувом — тепер градуси знову ті, в яких точки записано.
        fun tie(k: Seen): Seen? {
            val pts = list.filter { it.point }
            if (pts.isEmpty()) return null
            val q = hint?.takeIf { it in pts } ?: pts[(probe++ and 0xffff) % pts.size]
            val s = compare(q, cur, shot); val p = place(q, s, shot)
            if (s.r < SURE || s.second > 0.75f || !near(q, p) || judge(q, p.first, p.second) == NO) { if (q === hint) { hint = null; hintN = 0 }; return null }
            val dx = p.first - k.pan; val dy = p.second - k.tilt
            hintN = if (q === hint && abs(dx - hintDx) < 0.5f && abs(dy - hintDy) < 0.5f) hintN + 1 else 1
            hint = q; hintDx = dx; hintDy = dy
            if (hintN < 3) return null
            hint = null; hintN = 0
            return Seen(p.first, p.second, s.r, shot.at, q).also { last = it }
        }
        var tried = 0
        for (r in order) {
            if (tried >= 2 || away(r) >= 1f && r !== wait) break
            tried++
            val s = attempt(r, ENOUGH) ?: continue
            if (!s.ref.point) { key = s; if (s.ref.frame != frame) tie(s)?.let { join(it, cur, shot, judge); return it } } else join(s, cur, shot, judge)
            grow(s, cur, moving, shot, ::away)
            return s
        }
        // поряд нічого не впізнали: голову могли повернути рукою чи рідним пультом — по два знімки за кадр перевіряємо решту
        if (list.size > tried) for (k in 0 until 2) attempt(list[(probe++ and 0xffff) % list.size], SURE)?.let { if (it.ref.point) join(it, cur, shot, judge) else key = it; return it }
        return null
    }

    private fun accept(p: Pair<Float, Float>, s: Shift, r: SightRef, shot: EyeShot, x: Float, y: Float, dt: Float, moving: Boolean, sure: Boolean): Boolean {
        val seen = Seen(p.first, p.second, s.r, shot.at, r, sure)
        val room = if (moving) 1f + 22f * minOf(dt, 0.35f) else 0.7f             // найшвидше голова їде 19 °/с
        if (max(abs(p.first - x), abs(p.second - y)) > room) {                    // далеко від очікуваного — нехай підтвердять ще два кадри
            val f = far; val gap = if (f != null) (shot.at - f.at) / 1e9f else 9f
            farN = if (f != null && gap < 1f && abs(f.pan - seen.pan) < 1f + 22f * gap && abs(f.tilt - seen.tilt) < 1f + 12f * gap) farN + 1 else 1
            far = seen
            if (farN < 3) return false
        }
        far = null; farN = 0; last = seen
        return true
    }

    // Точка головніша за опорні кадри: упізнали її — опорні кадри, за якими йшли досі, пересуваємо до неї, щоб знову сходилося
    private fun join(seen: Seen, cur: Spectrum, shot: EyeShot, judge: (SightRef, Float, Float) -> Int) {
        val k = key?.takeIf { shot.at - it.at < 2_000_000_000L && it.ref.frame != frame }?.ref
            ?: refs.filter { !it.point && it.frame == frame && usable(it) }.minByOrNull { abs(it.pan - seen.pan) + 1.8f * abs(it.tilt - seen.tilt) } ?: return
        val from = k.frame
        if (from == frame && shot.at - joined < 500_000_000L) return
        val s = cor.shift(k.spec, cur)
        if (s.r < SURE || s.second > 0.75f) return
        val p = place(k, s, shot); if (judge(k, p.first, p.second) == NO) return              // опорний кадр упізнав людину, а не залу
        joined = shot.at
        val dx = seen.pan - p.first; val dy = seen.tilt - p.second
        val off = abs(dx) > 0.12f || abs(dy) > 0.12f
        if (from == frame && !off) return
        for (r in refs) if (!r.point && r.frame == from) { if (off) { r.pan += dx; r.tilt += dy }; r.frame = frame; if (seen.ref.trust) r.trust = true }
        if (off) turns++
        onJoin?.invoke(from, if (off) dx else 0f, if (off) dy else 0f)
    }
    // Від’їхали далеко від найближчого знімка — лишаємо новий опорний, поки старий ще впізнається
    private fun grow(seen: Seen, cur: Spectrum, moving: Boolean, shot: EyeShot, away: (SightRef) -> Float) {
        val near = refs.filter { ours(it) && it.frame == seen.ref.frame && zoom(it) == 1f }.minOfOrNull(away) ?: 9f
        if (near > 0.45f || !moving && near > 0.2f && !seen.ref.still) add(seen.pan, seen.tilt, cur, !moving, seen.ref.frame, seen.ref.trust, shot)
    }
    private fun add(pan: Float, tilt: Float, spec: Spectrum, still: Boolean, frame: Int, trust: Boolean, shot: EyeShot?) {
        if (refs.count { !it.point } >= MAX_KEYS) refs.remove(refs.first { !it.point })
        refs.add(SightRef(pan, tilt, focal, spec, false, frame, trust, still, pic = shot))
    }
    /** Голова стоїть у [pan], [tilt] — сказала людина: те, що бачимо, рахуємо звідси й у градусах цього банку. */
    fun here(pan: Float, tilt: Float) {
        val l = last ?: return; val from = l.ref.frame; val dx = pan - l.pan; val dy = tilt - l.tilt
        for (r in refs) if (!r.point && r.frame == from) { r.pan += dx; r.tilt += dy; r.frame = frame }
        reset(); turns++
    }
    /** Незнайоме місце: лишити цей кадр опорним там, де голова стоїть за розрахунком. З точками він ще не зв’язаний. */
    fun keep(pan: Float, tilt: Float, spec: Spectrum, shot: EyeShot? = null) = add(pan, tilt, spec, true, free++, false, shot)

    companion object {
        const val NO = 0; const val MAYBE = 1; const val CERTAIN = 2
        const val ENOUGH = 0.13f; const val SURE = 0.2f; const val MIN_DETAIL = 1.5f
        const val REACH_X = 0.58f; const val REACH_Y = 0.52f                             // на яку частку поля зору знімки ще впізнаються
        const val FRESH = 700_000_000L; const val MAX_KEYS = 48; const val FREE = 100
        const val ZOOM = 2.6f                                                            // у скільки разів може відрізнятися зум
        fun deg(rad: Float) = (rad * 180 / PI).toFloat()
        fun rad(deg: Float) = (deg * PI / 180).toFloat()
        /** scale за фокусною й шириною сенсора (мм). */
        fun scale(focal: Float, sensor: Float, w: Int = 256) = w * focal / sensor
        /** scale за двома місцями, відстань між якими відома: зсув [px] пікселів — [degrees]° (для об’єктивів без електроніки). */
        fun scaleBy(px: Float, degrees: Float) = abs(px) / tan(rad(abs(degrees)))

        /** Дрібний знімок із кадру BGRA — де помічника захоплення немає (див. eyeOut у bmpcc-capture.mm). */
        fun shrink(bgra: ByteArray, w: Int, h: Int, row: Int, ow: Int = 256, oh: Int = 128): EyeShot? {
            if (w < ow || h < oh) return null
            val out = ByteArray(ow * oh * 3); val step = max(1, h / 540); val n0 = ow * oh
            for (j in 0 until oh) {
                val y0 = j * h / oh; val y1 = max(y0 + 1, (j + 1) * h / oh)
                for (i in 0 until ow) {
                    val x0 = i * w / ow; val x1 = max(x0 + 1, (i + 1) * w / ow)
                    var b = 0; var g = 0; var r = 0; var n = 0; var y = y0
                    while (y < y1) {
                        var q = y * row + x0 * 4
                        for (x in x0 until x1) { b += bgra[q].toInt() and 255; g += bgra[q + 1].toInt() and 255; r += bgra[q + 2].toInt() and 255; q += 4; n++ }
                        y += step
                    }
                    val bl = b / n.toFloat(); val gr = g / n.toFloat(); val rd = r / n.toFloat(); val l = 0.2126f * rd + 0.7152f * gr + 0.0722f * bl; val o = j * ow + i
                    out[o] = (16.5f + l * 219 / 255).toInt().toByte(); out[o + n0] = (128.5f + (bl - l) / 1.8556f * 224 / 255).toInt().toByte(); out[o + 2 * n0] = (128.5f + (rd - l) / 1.5748f * 224 / 255).toInt().toByte()
                }
            }
            return EyeShot(ow, oh, w, h, out)
        }

        /** Знімок картинкою BMP (її читають і Skia, і Android) — мініатюра точки програми. */
        fun bmp(s: EyeShot, w: Int = 160, h: Int = 90): ByteArray {
            val row = (w * 3 + 3) / 4 * 4; val o = ByteArray(54 + row * h); val n = s.w * s.h
            fun put(at: Int, v: Int, bytes: Int = 4) { for (k in 0 until bytes) o[at + k] = (v shr (8 * k)).toByte() }
            o[0] = 'B'.code.toByte(); o[1] = 'M'.code.toByte(); put(2, o.size); put(10, 54); put(14, 40); put(18, w); put(22, h); put(26, 1, 2); put(28, 24, 2); put(34, row * h)
            for (y in 0 until h) for (x in 0 until w) {
                val i = (y * s.h / h) * s.w + x * s.w / w; val at = 54 + (h - 1 - y) * row + x * 3
                val l = ((s.yuv[i].toInt() and 255) - 16) * 1.1644f; val u = (s.yuv[i + n].toInt() and 255) - 128; val v = (s.yuv[i + 2 * n].toInt() and 255) - 128
                o[at] = (l + 2.1124f * u).toInt().coerceIn(0, 255).toByte(); o[at + 1] = (l - 0.2132f * u - 0.5329f * v).toInt().coerceIn(0, 255).toByte(); o[at + 2] = (l + 1.7927f * v).toInt().coerceIn(0, 255).toByte()
            }
            return o
        }
    }
}
