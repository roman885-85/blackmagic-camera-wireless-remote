package ua.bmpcc.control.ui

/**
 * Межі предмета під точкою — режим захоплення «об’єкт» (08.12.2026). Це НЕ розпізнавання облич чи речей: кадр зменшується
 * до [GH] рядків; кольори біля точки вважаються «предметом», кольори далі й по краях кадру — «тлом»; клітини, схожі на
 * предмет більше, ніж на тло, і зв’язані з точкою, дають прямокутник; потім один уточнювальний прохід. Предмет, що не
 * вирізняється кольором чи яскравістю (рамка вийшла б на пів кадру чи порожня), — null: візьмуть звичайну зону.
 */
internal object ObjectFinder {
    /** Як у Roi: центр — частки кадру, розміри — частки висоти. [mask] — [MASK]×[MASK] клітин рамки: де сам предмет із контуром. */
    class Box(val cx: Float, val cy: Float, val w: Float, val h: Float, val mask: BooleanArray)

    const val MASK = 24

    private const val GH = 90
    private const val SEED = 3                // радіус «зразка предмета» біля точки, клітин
    private const val SAME = 260f             // кольори ближчі за це — той самий колір
    private const val FAR = 2600f             // далі за це від кольорів предмета — не предмет, хай би що тло

    private class Cells(val gw: Int, val y: FloatArray, val u: FloatArray, val v: FloatArray) {
        fun dist(i: Int, c: FloatArray): Float {
            val a = y[i] - c[0]; val b = u[i] - c[1]; val d = v[i] - c[2]
            return 0.4f * a * a + 2f * (b * b + d * d)       // яскравість важить менше: вона міняється від освітлення
        }
        fun nearest(i: Int, cs: List<FloatArray>): Float { var m = Float.MAX_VALUE; for (c in cs) { val d = dist(i, c); if (d < m) m = d }; return m }
    }

    fun find(bgra: ByteArray, w: Int, h: Int, rowBytes: Int, nx: Float, ny: Float): Box? {
        val gh = GH
        val gw = (w * gh / h).coerceIn(50, 220)
        val c = shrink(bgra, w, h, rowBytes, gw, gh)
        val tx = (nx * gw).toInt().coerceIn(0, gw - 1)
        val ty = (ny * gh).toInt().coerceIn(0, gh - 1)
        fun d2(x: Int, y: Int) = (x - tx) * (x - tx) + (y - ty) * (y - ty)

        val seed = ArrayList<Int>()
        val outer = ArrayList<Int>()
        val r1 = (gh * 0.32f).toInt(); val r2 = (gh * 0.55f).toInt(); val near = (gh * 0.16f).toInt()
        for (y in 0 until gh) for (x in 0 until gw) {
            val d = d2(x, y); val i = y * gw + x
            if (d <= SEED * SEED) seed += i
            val edge = x < 2 || y < 2 || x >= gw - 2 || y >= gh - 2
            if ((d in r1 * r1..r2 * r2) || (edge && d > near * near)) outer += i
        }
        attempt(c, w, h, gh, tx, ty, seed, outer)?.let { return it }
        // Натиснули біля кута предмета — у зразку виявилося забагато тла. Удруге беремо лише кольори, схожі на сам центр.
        val mid = centres(c, seed.filter { d2(it % gw, it / gw) <= 2 }, 1).first()
        val strict = seed.filter { c.dist(it, mid) <= SAME * 3 }
        return if (strict.size < seed.size) attempt(c, w, h, gh, tx, ty, strict, outer) else null
    }

    private fun attempt(c: Cells, w: Int, h: Int, gh: Int, tx: Int, ty: Int, seed: List<Int>, outer: List<Int>): Box? {
        val gw = c.gw
        val first = pass(c, gh, seed, outer, tx, ty, 3, 0.15f) ?: return null

        // уточнення: «предмет» — знайдене, «тло» — усе поза його рамкою з запасом
        val mx = maxOf(3, (first.x1 - first.x0) / 5); val my = maxOf(3, (first.y1 - first.y0) / 5)
        val around = ArrayList<Int>()
        for (y in 0 until gh) for (x in 0 until gw) if (x < first.x0 - mx || x > first.x1 + mx || y < first.y0 - my || y > first.y1 + my) around += y * gw + x
        val second = if (around.size >= 40) pass(c, gh, first.cells, around, tx, ty, 4, 0.05f) else null
        val best = if (second != null && second.area in first.area / 2..first.area * 5 / 2) second else first

        val bw = best.x1 - best.x0 + 1; val bh = best.y1 - best.y0 + 1
        if (best.cells.size < 8 || bw * bh > gw * gh * 55 / 100 || best.cells.size < bw * bh / 4) return null
        val wf = (bw.toFloat() * w / gw / h).coerceIn(0.08f, 1.2f)
        val hf = (bh.toFloat() / gh).coerceIn(0.08f, 0.85f)
        val cx = (best.x0 + best.x1 + 1) / 2f / gw; val cy = (best.y0 + best.y1 + 1) / 2f / gh
        return Box(cx, cy, wf, hf, outlineMask(best.cells, gw, gh, cx * gw, cy * gh, wf * h * gw / w, hf * gh))
    }

    /** Предмет із контуром (клітина навколо) у межах рамки: різкість «об’єкта» міряють лише тут — без тла в кутах рамки. */
    private fun outlineMask(cells: List<Int>, gw: Int, gh: Int, cx: Float, cy: Float, bw: Float, bh: Float): BooleanArray {
        val near = BooleanArray(gw * gh)
        for (i in cells) { val x = i % gw; val y = i / gw; for (dy in -1..1) for (dx in -1..1) if (x + dx in 0 until gw && y + dy in 0 until gh) near[(y + dy) * gw + x + dx] = true }
        return BooleanArray(MASK * MASK) { k ->
            val x = (cx - bw / 2 + (k % MASK + 0.5f) * bw / MASK).toInt().coerceIn(0, gw - 1)
            val y = (cy - bh / 2 + (k / MASK + 0.5f) * bh / MASK).toInt().coerceIn(0, gh - 1)
            near[y * gw + x]
        }
    }

    private class Found(val cells: List<Int>, val x0: Int, val y0: Int, val x1: Int, val y1: Int) { val area get() = (x1 - x0 + 1) * (y1 - y0 + 1) }

    private fun pass(c: Cells, gh: Int, fgCells: List<Int>, bgCells: List<Int>, tx: Int, ty: Int, k: Int, share: Float): Found? {
        val gw = c.gw
        if (fgCells.isEmpty()) return null
        // колір, якого серед зразків предмета мало, — випадковий (клітинка тла, коли натиснули біля краю): інакше він
        // тягнув би за собою все тло
        val fg = centres(c, fgCells, k, share)
        // кольори тла, які не відрізнити від кольорів предмета, нічого не кажуть (великий предмет сам потрапляє в «тло»)
        val bg = if (bgCells.isEmpty()) emptyList() else centres(c, bgCells, k + 4).filter { b -> fg.none { f -> 0.4f * (f[0] - b[0]) * (f[0] - b[0]) + 2f * ((f[1] - b[1]) * (f[1] - b[1]) + (f[2] - b[2]) * (f[2] - b[2])) < SAME } }
        val own = fgCells.map { c.nearest(it, fg) }.sorted()
        var spread = 0f
        for (i in 0 until maxOf(1, own.size * 85 / 100)) spread += own[i]          // без 15 % найдальших — вони чужі
        val limit = (spread / maxOf(1, own.size * 85 / 100) * 6f).coerceIn(SAME, FAR)
        val raw = BooleanArray(gw * gh) { i -> val df = c.nearest(i, fg); df <= limit && (bg.isEmpty() || df <= c.nearest(i, bg)) }
        // прибрати одиничні клітини шуму (більшість у віконці 3×3)
        val mask = BooleanArray(gw * gh)
        for (y in 0 until gh) for (x in 0 until gw) {
            var n = 0; var all = 0
            for (dy in -1..1) for (dx in -1..1) { val xx = x + dx; val yy = y + dy; if (xx in 0 until gw && yy in 0 until gh) { all++; if (raw[yy * gw + xx]) n++ } }
            mask[y * gw + x] = n * 2 > all
        }
        var start = -1
        var bestD = Int.MAX_VALUE
        for (dy in -SEED - 1..SEED + 1) for (dx in -SEED - 1..SEED + 1) {
            val x = tx + dx; val y = ty + dy
            if (x in 0 until gw && y in 0 until gh && mask[y * gw + x] && dx * dx + dy * dy < bestD) { bestD = dx * dx + dy * dy; start = y * gw + x }
        }
        if (start < 0) return null
        val cells = ArrayList<Int>()
        val seen = BooleanArray(gw * gh)
        val q = ArrayDeque<Int>()
        q.addLast(start); seen[start] = true
        while (q.isNotEmpty()) {
            val i = q.removeFirst(); cells += i
            val x = i % gw; val y = i / gw
            fun add(xx: Int, yy: Int) { if (xx in 0 until gw && yy in 0 until gh) { val j = yy * gw + xx; if (!seen[j] && mask[j]) { seen[j] = true; q.addLast(j) } } }
            add(x - 1, y); add(x + 1, y); add(x, y - 1); add(x, y + 1)
        }
        // рамка — без 2 % крайніх клітин з кожного боку: тонкий «язик» убік не роздуває її
        val xs = IntArray(cells.size) { cells[it] % gw }.also { it.sort() }
        val ys = IntArray(cells.size) { cells[it] / gw }.also { it.sort() }
        val lo = cells.size * 2 / 100; val hi = (cells.size - 1 - lo).coerceAtLeast(0)
        return Found(cells, xs[lo], ys[lo], xs[hi], ys[hi])
    }

    /**
     * Кілька характерних кольорів набору клітин (k-середні з наперед відомим початком — результат повторюваний); кольори,
     * яких менше за частку [share] клітин, відкидаються (найчисленніший лишається завжди).
     */
    private fun centres(c: Cells, cells: List<Int>, k: Int, share: Float = 0f): List<FloatArray> {
        fun at(i: Int) = floatArrayOf(c.y[i], c.u[i], c.v[i])
        val cs = ArrayList<FloatArray>()
        cs += at(cells[cells.size / 2])
        while (cs.size < k) {
            var far = -1f; var pick = -1
            for (i in cells) { val d = c.nearest(i, cs); if (d > far) { far = d; pick = i } }
            if (pick < 0 || far < SAME / 4) break
            cs += at(pick)
        }
        val n = IntArray(cs.size)
        repeat(5) {
            val sum = Array(cs.size) { FloatArray(3) }
            n.fill(0)
            for (i in cells) {
                var m = 0; var md = Float.MAX_VALUE
                for (j in cs.indices) { val d = c.dist(i, cs[j]); if (d < md) { md = d; m = j } }
                sum[m][0] += c.y[i]; sum[m][1] += c.u[i]; sum[m][2] += c.v[i]; n[m]++
            }
            for (j in cs.indices) if (n[j] > 0) cs[j] = floatArrayOf(sum[j][0] / n[j], sum[j][1] / n[j], sum[j][2] / n[j])
        }
        val most = n.indices.maxByOrNull { n[it] } ?: return cs
        return cs.filterIndexed { j, _ -> j == most || n[j] >= share * cells.size }
    }

    /** Зменшений кадр у яскравості й кольорі (по 9 точок на клітину). */
    private fun shrink(b: ByteArray, w: Int, h: Int, rb: Int, gw: Int, gh: Int): Cells {
        val ya = FloatArray(gw * gh); val ua = FloatArray(gw * gh); val va = FloatArray(gw * gh)
        for (gy in 0 until gh) for (gx in 0 until gw) {
            var r = 0; var g = 0; var bl = 0
            for (j in 0 until 3) for (i in 0 until 3) {
                val x = ((gx + (i + 0.5f) / 3f) * w / gw).toInt().coerceIn(0, w - 1)
                val y = ((gy + (j + 0.5f) / 3f) * h / gh).toInt().coerceIn(0, h - 1)
                val o = y * rb + x * 4
                bl += b[o].toInt() and 255; g += b[o + 1].toInt() and 255; r += b[o + 2].toInt() and 255
            }
            val i = gy * gw + gx
            val rf = r / 9f; val gf = g / 9f; val bf = bl / 9f
            ya[i] = 0.299f * rf + 0.587f * gf + 0.114f * bf
            ua[i] = -0.169f * rf - 0.331f * gf + 0.5f * bf
            va[i] = 0.5f * rf - 0.419f * gf - 0.081f * bf
        }
        return Cells(gw, ya, ua, va)
    }
}
