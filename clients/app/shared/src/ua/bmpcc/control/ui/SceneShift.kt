package ua.bmpcc.control.ui

import ua.bmpcc.control.core.Turn
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * На скільки поїхала вся картинка за один кадр, поки повертається голова (24.12.2026).
 *
 * Послані команди кажуть це лише приблизно: коли саме голова рушила, відомо з точністю до десятої секунди, а на швидкому ході кадри
 * приходять нерівно (на записі зі справжньої камери — то 15, то 60 пікселів за кадр). Тому команди тільки підказують, де шукати, а сам
 * зсув беремо з картинки: зменшений кадр прикладаємо до того, який був перед рухом (опорного), і лише коли від нього в кадрі лишилась
 * половина — беремо новий. Порівнювати з попереднім кадром не можна: шумозаглушення лишає в темному залі слід минулих кадрів, щоразу
 * зсув виходить трохи менший за справжній, і похибка росте — на тому ж записі до 90 пікселів за пів секунди.
 *
 * Камера не зсувається, а повертається: край кадру їде швидше за середину (на 37 мм — на 7 %, на 16 мм — на третину). Тому міряємо кут, а
 * зсув у кожному місці кадру — вже з нього ([moveX], [moveY]). Одиниця — піксель у середині кадру.
 *
 * Самого об’єкта, за яким стежимо, не враховуємо: він іде сам, а в темному залі освітлена людина — найпомітніше в кадрі, і за «сцену»
 * правила саме вона (25.12.2026: голова рушала вслід, картинка ще стояла, а «зсув» уже йшов із людиною; за мить він вертався до
 * справжнього — і рамку кидало на 80 пікселів убік). Довкола зовсім темно чи гладко — тоді вже за об’єктом, як і раніше.
 *
 * За людиною самі рейки (зала на 100 мм, 25.12.2026): уздовж них картинка всюди однакова, а впоперек повторюється. Рейки трохи нахилені, тож
 * зсув угору на десяток клітин «лікував» зсув убік на частку клітини — і рамка за секунду від’їжджала від обличчя на цілу його висоту, а
 * різкість потім міряли по стіні. Тому збіг рахуємо на гребені між клітинами ([crest]), далі від розрахунку — лише коли там помітно краще,
 * а остаточне місце — зважене: де картинка показує чітко, вирішує вона, де всюди однаково — команди ([vx], [vy], [loose]).
 */
internal class SceneShift {
    private var cell = 0; private var cols = 0; private var rows = 0
    private var now = FloatArray(0); private var key = FloatArray(0); private var tmp = FloatArray(0); private var line = FloatArray(0)
    private var has = false
    private var free = FloatArray(0); private var was = FloatArray(0); private var seen = FloatArray(0)      // 0 — тут сам об’єкт (на цьому кадрі, на опорному)
    private var apart = false; private var dull = 0         // об’єкт не враховуємо; скільки кадрів поспіль сцени без нього не впізнати
    private var ax = 0f; private var ay = 0f               // де сцена зараз, від початку руху
    private var kx = 0f; private var ky = 0f               // де вона була на опорному кадрі
    private var vx = 0f; private var vy = 0f               // наскільки неточно це місце відоме (дисперсія, клітини²): росте, поки картинка мовчить
    private var gox = 0f; private var goy = 0f             // куди вона мала доїхати від опорного кадру за самими командами
    private var x0 = 0; private var y0 = 0
    private var f = 0f                                     // фокусна, пікселі; 0 — невідома, тоді картинка просто зсувається
    private var midX = 0f; private var midY = 0f           // середина кадру, пікселі
    /** Наскільки кадр збігся з опорним минулого разу (−1…1). */
    var match = 0f; private set
    /** На скільки сцена повернулась на цьому кадрі. */
    var dx = 0f; private set
    var dy = 0f; private set
    /** На скільки пікселів можна помилятися там, де картинка зсуву не показує (самі рейки чи гладка стіна) і його взято за командами; 0 — видно по обох осях. */
    var loose = 0f; private set

    /** Для стендів: як саме знайдено зсув. */
    var log: ((String) -> Unit)? = null

    /** Голова стала: опорний кадр більше не потрібен. */
    fun forget() { has = false }

    /** Куди з місця [x] ([y]) поїхала сцена на цьому кадрі. */
    fun moveX(x: Float) = bend(x, midX, dx)
    fun moveY(y: Float) = bend(y, midY, dy)
    private fun bend(v: Float, mid: Float, d: Float) = if (f <= 0f) v + d else mid + f * tan(atan((v - mid) / f) + d / f)

    /**
     * Знайти зсув сцени відносно попереднього кадру ([dx], [dy]). [t] — що про поворот кажуть команди. Кадр — [w]×[h], без чорних полів —
     * [l], [u], [r], [b]; [own] — де на ньому сам об’єкт (x0, y0, x1, y1, пікселі). true — виміряно по картинці; false — опорного кадру ще немає чи нічого схожого не видно: зсув лише за командами.
     */
    fun find(px: ByteArray, rb: Int, w: Int, h: Int, l: Int, u: Int, r: Int, b: Int, t: Turn, own: FloatArray? = null): Boolean {
        val c = max(3, ((r - l) / 160f).roundToInt()); val m = (r - l) / c; val n = (b - u) / c
        f = t.focal * w; midX = w / 2f; midY = h / 2f
        // скільки пікселів у середині кадру дає градус; об’єктив невідомий — шукаємо широко навколо місця, де сцена була
        val per = f * 0.017453f; val far = if (f > 0f) 0f else w * 0.05f
        dx = -t.pan * per; dy = t.tilt * per; loose = 0f
        if (m < 24 || n < 12) { has = false; return false }
        if (m != cols || n != rows || c != cell || l != x0 || u != y0) { cell = c; cols = m; rows = n; x0 = l; y0 = u; now = FloatArray(m * n); key = FloatArray(m * n); tmp = FloatArray(m * n); line = FloatArray(max(m, n)); free = FloatArray(m * n); was = FloatArray(m * n); seen = FloatArray(m * n); has = false }
        maps.clear()
        if (!has) { apart = own != null; dull = 0 }
        shrink(px, rb, if (apart) own else null)
        if (!has) {
            if (apart && !vivid()) { apart = false; shrink(px, rb, null) }
            has = true; rest(0f, 0f); return false
        }

        // Навколо розрахованого місця — усі клітини сітки, але не всі рядки
        val wx = max(1f, (max(max(t.farPan * per, 1.8f * abs(dx)), far) + h * 0.012f) / c); val wy = max(1f, (max(max(t.farTilt * per, 1.8f * abs(dy)), far) + h * 0.012f) / c)
        val cx = (ax + dx - kx) / c; val cy = (ay + dy - ky) / c
        gox += dx; goy += dy
        fine.clear(); rough.clear()
        var bi = cx.roundToInt(); var bj = cy.roundToInt(); var top = -2f; var ox = cx; var oy = cy
        // Наскільки може помилятися розрахунок (клітини²): те, що набігло раніше, і команди цього кадру. Далеко від нього — теж можна, але лише коли картинка там збігається помітно краще
        fun spread(most: Float): Float { val e = SLOP + 0.5f * max(most * per, far) / c; return e * e }
        val px2 = vx + spread(t.farPan); val py2 = vy + spread(t.farTilt)
        fun cost(i: Int, j: Int): Float { val p = i - ox; val q = j - oy; val e = DEAR * (p * p / px2 + q * q / py2); return e / (1 + e / MOST) }
        val hop = if ((2 * wx + 1) * (2 * wy + 1) > 250) 4 else 2
        fun around(x: Float, y: Float) {
            val px = ox; val py = oy; ox = x; oy = y; var found = false
            for (j in (y - ceil(wy)).roundToInt()..(y + ceil(wy)).roundToInt()) for (i in (x - ceil(wx)).roundToInt()..(x + ceil(wx)).roundToInt()) {
                val s = crest(i, j, hop) - cost(i, j)
                if (s > top) { top = s; bi = i; bj = j; found = true }
            }
            if (!found) { ox = px; oy = py }
        }
        around(cx, cy)
        // Слід минулих кадрів міг утримати нас на старому місці, а голова вже далеко: дивимось і там, куди вона мала доїхати за командами
        if (top < 0.9f && (abs(gox / c - cx) > 0.6f * wx || abs(goy / c - cy) > 0.6f * wy)) around(gox / c, goy / c)
        // Найкраще — скраю: зсув більший, ніж чекали; ідемо далі, доки краще — і доки це варте того, що голова так далеко не мала бути
        var up = crest(bi, bj, 1) - cost(bi, bj); var steps = 0
        while (steps++ < 16) {
            var i = bi; var j = bj
            for ((p, q) in SIDES) { val s = crest(bi + p, bj + q, 1) - cost(bi + p, bj + q); if (s > up) { up = s; i = bi + p; j = bj + q } }
            if (i == bi && j == bj) break
            bi = i; bj = j
        }
        val best = same(bi, bj, 1)
        match = best
        log?.invoke("сцена: за командами %+.1f (до %.1f), чекали %+.1f, за всіма командами %+.1f, знайшли %+d (%.3f), на чеканому %.3f, клітина %d; по вертикалі чекали %+.1f, знайшли %+d, на чеканому %.3f".format(dx / c, wx, cx, gox / c, bi, best, alike(cx.roundToInt(), cy.roundToInt(), 1), c, cy, bj, alike(bi, cy.roundToInt(), 1)))
        if (best < ENOUGH) {
            // Довкола об’єкта давно нічого не впізнати (темно) — починаємо заново, вже разом із ним
            if (apart && ++dull >= DULL) { apart = false; dull = 0; shrink(px, rb, null); rest(ax + dx, ay + dy); return false }
            if (abs(cx) > m * 0.4f || abs(cy) > n * 0.4f || common(cx.roundToInt(), cy.roundToInt()) < LITTLE) rest(ax + dx, ay + dy) else { ax += dx; ay += dy; vx = px2; vy = py2 }; return false
        }
        dull = 0
        // Частки клітини — за гребенем крізь сусідів, і зважено з розрахунком: гострий гребінь — віримо картинці, рівний (уздовж рейок) — командам.
        // Спершу вісь, по якій видно гірше: рейки трохи нахилені, і друга вісь залежить від місця на першій
        var x = 0f; var y = 0f
        fun acrossX() { val a = high(bi - 1, bj); val b = high(bi, bj); val z = high(bi + 1, bj); val e = (NOISE / max(1e-4f, 2 * b - a - z)).let { it * it + 0.001f }; val k = px2 / (px2 + e); x = cx + k * (bi + part(a, b, z) - cx); vx = k * e }
        fun acrossY() { val a = wide(bi, bj - 1); val b = wide(bi, bj); val z = wide(bi, bj + 1); val e = (NOISE / max(1e-4f, 2 * b - a - z)).let { it * it + 0.001f }; val k = py2 / (py2 + e); y = cy + k * (bj + part(a, b, z) - cy); vy = k * e }
        if (2 * wide(bi, bj) - wide(bi, bj - 1) - wide(bi, bj + 1) < 2 * high(bi, bj) - high(bi - 1, bj) - high(bi + 1, bj)) {
            acrossY(); bj = y.roundToInt(); for (n in 0..1) { val l = high(bi - 1, bj); val e = high(bi, bj); val g = high(bi + 1, bj); if (max(l, g) > e) bi += if (g > l) 1 else -1 }; acrossX()
        } else { acrossX(); bi = x.roundToInt(); for (n in 0..1) { val l = wide(bi, bj - 1); val e = wide(bi, bj); val g = wide(bi, bj + 1); if (max(l, g) > e) bj += if (g > l) 1 else -1 }; acrossY() }
        loose = 1.5f * c * sqrt(max(vx, vy))
        x = kx + x * c; y = ky + y * c
        dx = x - ax; dy = y - ay
        gox += (x - kx - gox) * 0.15f; goy += (y - ky - goy) * 0.15f          // розрахунок помалу підтягуємо до виміряного
        // Опорний кадр майже виїхав: новий беремо раніше, якщо картинка якраз стоїть, — рухом вона змазана
        val out = max(abs(x - kx) / (m * c), abs(y - ky) / (n * c)); val calm = abs(dx) + abs(dy) < c * 0.3f
        val left = common(bi, bj)
        if (out > 0.5f || left < LITTLE || calm && (out > 0.25f || left < FEW)) rest(x, y) else { ax = x; ay = y }
        return true
    }
    /** Цей кадр стає опорним: сцена на ньому — в [x], [y]. */
    private fun rest(x: Float, y: Float) { ax = x; ay = y; kx = x; ky = y; gox = 0f; goy = 0f; vx = 0f; vy = 0f; val k = key; key = now; now = k; val o = was; was = free; free = o }
    /** Чи є довкола об’єкта на що дивитись: не темно й не гладко. */
    private fun vivid(): Boolean { var s = 0f; var n = 0f; for (i in now.indices) { s += now[i] * now[i]; n += free[i] }; return n > now.size * 0.2f && s > n * VIVID }

    /** Зменшений кадр без повільних переходів світла: середнє по клітині мінус середнє навколо неї (без клітин об’єкта [own]: вони — 0). */
    private fun shrink(px: ByteArray, rb: Int, own: FloatArray?) {
        val c = cell; val a = tmp; val hop = if (c >= 6) 2 else 1; val n = ((c + hop - 1) / hop).let { it * it }
        for (j in 0 until rows) for (i in 0 until cols) {
            var s = 0; var y = y0 + j * c; val ye = y + c
            while (y < ye) { var o = y * rb + (x0 + i * c) * 4; val e = o + c * 4; while (o < e) { s += (px[o + 2].toInt() and 255) * 77 + (px[o + 1].toInt() and 255) * 150 + (px[o].toInt() and 255) * 29; o += 4 * hop }; y += hop }
            a[j * cols + i] = s / 256f / n
        }
        soften(a)
        val m = free
        for (j in 0 until rows) for (i in 0 until cols) { val x = x0 + (i + 0.5f) * c; val y = y0 + (j + 0.5f) * c; m[j * cols + i] = if (own != null && x > own[0] && x < own[2] && y > own[1] && y < own[3]) 0f else 1f }
        val q = now; val o = seen; val g = AROUND
        // середнє навколо — двома проходами ковзної суми
        for (j in 0 until rows) { val z = j * cols; var s = 0f; var k = 0f; for (i in 0 until min(g, cols)) { val e = m[z + i]; s += a[z + i] * e; k += e }
            for (i in 0 until cols) { if (i + g < cols) { val e = m[z + i + g]; s += a[z + i + g] * e; k += e }; if (i - g - 1 >= 0) { val e = m[z + i - g - 1]; s -= a[z + i - g - 1] * e; k -= e }; q[z + i] = s; o[z + i] = k } }
        for (i in 0 until cols) { var s = 0f; var k = 0f; for (j in 0 until min(g, rows)) { s += q[j * cols + i]; k += o[j * cols + i] }
            for (j in 0 until rows) { if (j + g < rows) { s += q[(j + g) * cols + i]; k += o[(j + g) * cols + i] }; if (j - g - 1 >= 0) { s -= q[(j - g - 1) * cols + i]; k -= o[(j - g - 1) * cols + i] }; line[j] = if (k > 0.5f) s / k else 0f }
            for (j in 0 until rows) q[j * cols + i] = (a[j * cols + i] - line[j]) * m[j * cols + i] }
    }

    /** Кожна клітина — потроху й із сусідніх: щілини між рейками вужчі за клітину, і без цього збіг стрибав би від частки клітини, на яку поїхала картинка. */
    private fun soften(a: FloatArray) {
        for (j in 0 until rows) { val z = j * cols; var p = a[z]; for (i in 0 until cols) { val b = a[z + i]; val n = if (i + 1 < cols) a[z + i + 1] else b; a[z + i] = (p + 2 * b + n) / 4; p = b } }
        for (i in 0 until cols) line[i] = a[i]
        for (j in 0 until rows) { val z = j * cols; for (i in 0 until cols) { val b = a[z + i]; val n = if (j + 1 < rows) a[z + cols + i] else b; a[z + i] = (line[i] + 2 * b + n) / 4; line[i] = b } }
    }

    // Звідки в опорному кадрі взялася кожна колонка (рядок), якщо сцена повернулась на стільки клітин. −1 — її там не було
    private val maps = HashMap<Int, IntArray>()
    private fun from(shift: Int, tall: Boolean): IntArray = maps.getOrPut(shift * 2 + (if (tall) 1 else 0)) {
        val n = if (tall) rows else cols; val mid = (if (tall) midY - y0 else midX - x0) / cell - 0.5f; val q = f / cell
        IntArray(n) { i -> val v = if (f <= 0f) i - shift else (mid + q * tan(atan((i - mid) / q) - shift / q)).roundToInt(); if (v in 0 until n) v else -1 }
    }

    /** Скільки тла цього кадру є й на опорному (0…1): людина зблизька закриває половину кадру, і спільного лишається мало вже після малого повороту. */
    private fun common(i: Int, j: Int): Float {
        val cx = from(i, false); val cy = from(j, true); var n = 0f; var all = 0f
        for (y in 0 until rows) { val p = y * cols; val k = cy[y]; for (x in 0 until cols) { val e = free[p + x]; all += e; if (k >= 0 && cx[x] >= 0) n += e * was[k * cols + cx[x]] } }
        return if (all < 1f) 0f else n / all
    }

    // Уже пораховані збіги цього кадру: по всіх рядках і вибірково
    private val fine = HashMap<Int, Float>(); private val rough = HashMap<Int, Float>()
    private fun same(i: Int, j: Int, hop: Int): Float = (if (hop == 1) fine else rough).getOrPut((j + 512) * 1024 + i + 512) { alike(i, j, hop) }
    /**
     * Який збіг був би між клітинами біля [i], [j]. Рейки завширшки в дві-три клітини на сітці збігаються то на 0,95, то на 0,7 — залежно
     * від того, на яку частку клітини зсунулась картинка; а рейки ще й трохи нахилені, і зсув угору на десяток клітин «лікував» цю частку.
     */
    private fun crest(i: Int, j: Int, hop: Int): Float {
        val b = same(i, j, hop); if (b < 0.25f) return b
        return min(1f, b * rise(same(i - 1, j, hop), b, same(i + 1, j, hop)) * rise(same(i, j - 1, hop), b, same(i, j + 1, hop)))
    }
    /** Те саме лише між колонками ([wide]) чи лише між рядками ([high]). */
    private fun wide(i: Int, j: Int): Float { val b = same(i, j, 1); return if (b < 0.25f) b else min(1f, b * rise(same(i - 1, j, 1), b, same(i + 1, j, 1))) }
    private fun high(i: Int, j: Int): Float { val b = same(i, j, 1); return if (b < 0.25f) b else min(1f, b * rise(same(i, j - 1, 1), b, same(i, j + 1, 1))) }
    /** У скільки разів вершина між клітинами вища за середнє з трьох сусідніх значень; [part] — на яку частку клітини вона зсунута. Крізь три точки — косинус: і для рейок, і для пологого горба. */
    private fun rise(a: Float, b: Float, z: Float): Float { if (a > b || z > b) return 1f; val k = (a + z) / (2 * b); if (k > 0.9999f || k < -0.9f) return 1f; val g = (z - a) / (2 * b * sqrt(1 - k * k)); return min(2f, sqrt(1 + g * g)) }
    private fun part(a: Float, b: Float, z: Float): Float { val k = ((a + z) / (2 * b)).coerceIn(-0.9f, 0.9999f); val s = sqrt(1 - k * k); return (atan((z - a) / (2 * b * s)) / atan2(s, k)).coerceIn(-1f, 1f) }

    /** Схожість (−1…1), якщо сцена повернулась на [i], [j] клітин; [hop] — брати кожен такий рядок. */
    private fun alike(i: Int, j: Int, hop: Int): Float {
        val cx = from(i, false); val cy = from(j, true)
        var xa = 0; while (xa < cols && cx[xa] < 0) xa++; var xb = cols; while (xb > xa && cx[xb - 1] < 0) xb--
        var ya = 0; while (ya < rows && cy[ya] < 0) ya++; var yb = rows; while (yb > ya && cy[yb - 1] < 0) yb--
        if (xb - xa < cols / 3 || yb - ya < rows / 3) return -1f
        var ab = 0f; var aa = 0f; var bb = 0f; var n = 0f; var y = ya
        while (y < yb) {
            val p = y * cols; val q = cy[y] * cols
            for (x in xa until xb) { val k = q + cx[x]; val u = now[p + x]; val v = key[k]; val g = was[k]; val e = free[p + x]; ab += u * v; aa += u * u * g; bb += v * v * e; n += g * e }
            y += hop
        }
        if (n * hop < cols * rows * 0.08f) return -1f          // спільного, крім самого об’єкта, майже немає
        return ab / sqrt((aa + 1f) * (bb + 1f))
    }

    private companion object {
        const val AROUND = 9                              // клітин навколо: перехід світла, ширший за це, не важить
        const val VIVID = 2f                              // менший розмах яскравості клітин (дисперсія) — довкола темно чи гладко: міряти нема за чим
        const val DULL = 8
        const val LITTLE = 0.35f                          // спільного з опорним кадром тла менше за це — він уже не годиться
        const val FEW = 0.6f                              // менше за це — новий, щойно картинка стане
        const val NOISE = 0.004f                          // на стільки збіг міняється й сам собою (шум, змазування)
        const val SLOP = 0.25f                            // клітин: на стільки команди можуть помилятися, навіть коли голова стоїть
        const val DEAR = 0.02f                            // скільки збігу коштує місце, відмінне від розрахунку на його звичну похибку
        const val MOST = 0.1f                             // …і скільки щонайбільше, як завгодно далеко від нього
        const val ENOUGH = 0.45f                          // менша схожість — зсуву не видно, лишаємось за командами
        val SIDES = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
    }
}
