package ua.bmpcc.control.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import ua.bmpcc.control.core.AutoFocus
import ua.bmpcc.control.ui.AF_POINT
import ua.bmpcc.control.ui.AF_ZONE
import ua.bmpcc.control.ui.AfCtl
import ua.bmpcc.control.ui.AfShape
import ua.bmpcc.control.ui.Details
import ua.bmpcc.control.ui.ObjectFinder
import ua.bmpcc.control.ui.Patch
import ua.bmpcc.control.ui.Roi
import ua.bmpcc.control.ui.RoiAnalyzer
import ua.bmpcc.control.ui.s
import java.util.Random
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Режими захоплення фокуса без камери: межі предмета, стеження «точки» й «об’єкта», розмір зони, скасування.
// Картинки синтетичні — це перевірка того, що все зібрано правильно, а не того, як воно впорається зі справжньою сценою.
//   ./gradlew roiSim
private var passed = 0
private var failed = 0
private fun check(name: String, ok: Boolean, info: String = "") {
    if (ok) passed++ else failed++
    println((if (ok) "  ok   " else "  FAIL ") + name + if (info.isEmpty()) "" else "  — $info")
}

private const val W = 960
private const val H = 540

/** Кадр BGRA: тло й фігури свого кольору з дрібною текстурою (шум за клітинами, не змінюється між кадрами). */
private class Pic(seed: Long = 1) {
    val px = ByteArray(W * H * 4)
    private val grain = Random(seed).let { r -> FloatArray(256 * 256) { r.nextFloat() * 2f - 1f } }
    fun paint(r: Int, g: Int, b: Int, tex: Int, cell: Int = 6, ox: Int = 0, oy: Int = 0, scale: Float = 1f, inside: (Int, Int) -> Boolean = { _, _ -> true }) {
        for (y in 0 until H) for (x in 0 until W) {
            if (!inside(x, y)) continue
            val gx = (((x - ox) / scale) / cell).toInt(); val gy = (((y - oy) / scale) / cell).toInt()
            val n = grain[((gy and 255) shl 8) or (gx and 255)] * tex
            val o = (y * W + x) * 4
            px[o] = (b + n).toInt().coerceIn(0, 255).toByte(); px[o + 1] = (g + n).toInt().coerceIn(0, 255).toByte()
            px[o + 2] = (r + n).toInt().coerceIn(0, 255).toByte(); px[o + 3] = -1
        }
    }
    fun noisy(sigma: Float, seed: Long): ByteArray {
        val r = Random(seed); val out = px.copyOf()
        for (i in out.indices) if (i % 4 != 3) out[i] = ((out[i].toInt() and 255) + r.nextGaussian() * sigma).toInt().coerceIn(0, 255).toByte()
        return out
    }
}

private fun rect(x0: Int, y0: Int, x1: Int, y1: Int): (Int, Int) -> Boolean = { x, y -> x in x0 until x1 && y in y0 until y1 }
private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): (Int, Int) -> Boolean = { x, y -> val a = (x - cx) / rx; val b = (y - cy) / ry; a * a + b * b <= 1f }

private fun iou(b: ObjectFinder.Box, x0: Int, y0: Int, x1: Int, y1: Int): Double {
    val bw = b.w * H; val bh = b.h * H
    val ax0 = b.cx * W - bw / 2; val ay0 = b.cy * H - bh / 2; val ax1 = ax0 + bw; val ay1 = ay0 + bh
    val ix = max(0f, min(ax1, x1.toFloat()) - max(ax0, x0.toFloat())); val iy = max(0f, min(ay1, y1.toFloat()) - max(ay0, y0.toFloat()))
    val inter = ix * iy
    return (inter / (bw * bh + (x1 - x0).toFloat() * (y1 - y0) - inter)).toDouble()
}

private fun describe(b: ObjectFinder.Box?) = if (b == null) "не знайдено" else "рамка ${(b.cx * W - b.w * H / 2).toInt()},${(b.cy * H - b.h * H / 2).toInt()} … ${(b.cx * W + b.w * H / 2).toInt()},${(b.cy * H + b.h * H / 2).toInt()}"

private fun finder() {
    println("— Межі предмета («об’єкт») —")
    fun case(name: String, pic: ByteArray, tx: Int, ty: Int, x0: Int, y0: Int, x1: Int, y1: Int, min: Double = 0.65) {
        val b = ObjectFinder.find(pic, W, H, W * 4, tx.toFloat() / W, ty.toFloat() / H)
        val q = if (b == null) 0.0 else iou(b, x0, y0, x1, y1)
        check(name, q >= min, "${describe(b)}, збіг ${"%.2f".format(q)} (предмет $x0,$y0 … $x1,$y1)")
    }
    val jacket = Pic().apply { paint(190, 170, 140, 16); paint(40, 60, 150, 20, 5, inside = rect(380, 150, 560, 450)) }
    case("синя куртка на бежевій стіні", jacket.px, 470, 300, 380, 150, 560, 450)
    case("те саме із шумом камери σ=6", jacket.noisy(6f, 3), 470, 300, 380, 150, 560, 450)
    case("натиснули біля краю предмета", jacket.px, 395, 170, 380, 150, 560, 450)
    case("натиснули біля нижнього кута", jacket.noisy(4f, 9), 548, 438, 380, 150, 560, 450)
    val striped = Pic(7).apply { paint(200, 195, 185, 14); for (k in 0 until 9) paint(if (k % 2 == 0) 170 else 40, if (k % 2 == 0) 40 else 70, if (k % 2 == 0) 45 else 60, 14, 5, inside = rect(400, 120 + k * 36, 580, 156 + k * 36)) }
    case("смугастий предмет (два кольори)", striped.px, 490, 300, 400, 120, 580, 444)
    val face = Pic(2).apply { paint(90, 100, 110, 22, 9); paint(200, 150, 120, 12, 4, inside = ellipse(600f, 200f, 55f, 70f)) }
    case("обличчя на сірому тлі", face.px, 600, 200, 545, 130, 655, 270)
    val man = Pic(3).apply { paint(170, 170, 160, 16, 8); paint(40, 38, 46, 9, 5, inside = rect(220, 205, 380, 480)); paint(205, 155, 125, 10, 4, inside = ellipse(300f, 150f, 42f, 52f)) }
    case("людина: натиснули на костюм", man.px, 300, 340, 220, 205, 380, 480)
    case("людина: натиснули на обличчя", man.px, 300, 150, 258, 98, 342, 202)
    val edge = Pic(4).apply { paint(60, 120, 70, 18, 7); paint(210, 200, 60, 16, 5, inside = rect(0, 200, 130, 380)) }
    case("предмет біля краю кадру", edge.px, 60, 290, 0, 200, 130, 380)
    val big = Pic(5).apply { paint(60, 90, 160, 18, 7); paint(180, 70, 50, 18, 6, inside = rect(240, 40, 700, 500)) }
    case("великий предмет (пів кадру заввишки й більше)", big.px, 470, 270, 240, 40, 700, 500)
    val same = Pic(6).apply { paint(120, 120, 120, 18, 6); paint(124, 122, 119, 18, 6, inside = rect(400, 200, 520, 340)) }
    val b = ObjectFinder.find(same.px, W, H, W * 4, 460f / W, 270f / H)
    check("предмет, що зливається з тлом, — відмова, а не пів кадру", b == null || b.w * b.h < 0.12f, describe(b))
}

private class Mover(val w: Int = 70, val h: Int = 70) {
    private val bg = Pic(11).apply { paint(110, 110, 105, 30, 10) }
    private val obj = Pic(12)
    /** Кадр: предмет (квадрат власної текстури) із центром [cx],[cy] і масштабом [k]; k = 0 — предмета немає. */
    fun frame(cx: Int, cy: Int, k: Float, color: Triple<Int, Int, Int> = Triple(150, 120, 100), noise: Float = 0f, seed: Long = 0): ByteArray {
        val p = Pic(13)
        bg.px.copyInto(p.px)
        if (k > 0f) {
            val hw = (w * k / 2).toInt(); val hh = (h * k / 2).toInt()
            p.paint(color.first, color.second, color.third, 55, 9, cx, cy, k, rect(cx - hw, cy - hh, cx + hw, cy + hh))
        }
        return if (noise > 0f) p.noisy(noise, seed) else p.px
    }
}

private fun feed(an: RoiAnalyzer, px: ByteArray) = an.onFrame(px, W, H, W * 4)

/** Чорні поля сигналу (камера 17:9 у 16:9): їхня межа різка за будь-якого фокуса — у вимір біля краю кадру вона не йде. */
private fun bars() {
    println("— Чорні поля —")
    fun pic(cell: Int, bar: Int, side: Int = 0) = Pic(31).apply { paint(150, 140, 120, 40, cell); if (bar > 0) { paint(0, 0, 0, 0, inside = rect(0, 0, W, bar)); paint(0, 0, 0, 0, inside = rect(0, H - bar, W, H)) }; if (side > 0) { paint(0, 0, 0, 0, inside = rect(0, 0, side, H)); paint(0, 0, 0, 0, inside = rect(W - side, 0, W, H)) } }
    // камера чорні поля шумом не вкриває: шум — лише на самій картинці
    fun shot(p: Pic, bar: Int, side: Int, seed: Long) = p.noisy(4f, seed).also { b -> for (y in 0 until H) for (x in 0 until W) if (y < bar || y >= H - bar || x < side || x >= W - side) for (c in 0..2) b[(y * W + x) * 4 + c] = 0 }
    fun sharp(cell: Int, bar: Int, side: Int, x: Float, y: Float): Double { val a = RoiAnalyzer(); a.roi = Roi(x, y, AF_ZONE, AF_ZONE); val p = pic(cell, bar, side); repeat(6) { feed(a, shot(p, bar, side, 500L + it)) }; return a.collect(0, 4)?.e ?: -1.0 }
    // порівнюємо те саме місце тієї самої сцени: без поля й з ним
    for ((name, at, bar) in listOf(Triple("унизу", 0.5f to 0.93f, 17 to 0), Triple("угорі", 0.5f to 0.07f, 17 to 0), Triple("ліворуч", 0.09f to 0.5f, 0 to 60))) {
        fun ratio(b: Int, s: Int) = sharp(2, b, s, at.first, at.second) / sharp(40, b, s, at.first, at.second)
        val k = ratio(bar.first, bar.second); val free = ratio(0, 0)
        check("зона $name біля чорного поля: різке відрізняється від розмитого, як і без поля", k > free * 0.6, "у ${"%.0f".format(k)} разів (без поля — у ${"%.0f".format(free)})") }
    val a = RoiAnalyzer(); a.roi = Roi(0.5f, 0.05f, 0.05f, 0.05f); val p = pic(2, 60); repeat(6) { feed(a, shot(p, 60, 0, 700L + it)) }
    check("натиснули на саме чорне поле — «мало деталей», а не «немає кадрів»", a.collect(0, 4)?.let { it.m < AutoFocus.MIN_DETAIL } == true)
}

/**
 * Предмет повільно їде (0…3 пікселі за кадр): різкість від цього мінятися не має — інакше кожен рух людини скидається на
 * розфокус. 23.12.2026: на малоконтрастному предметі зсув на піксель читався як «стоїть», і деталей ставало вдвічі менше.
 * З -Dbmpcc.frames=кадри.raw (1280×720 BGRA) — те саме на справжніх кадрах камери.
 */
private fun drift() {
    println("— Різкість предмета, що їде —")
    val shifts = listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1, -1 to 0, 2 to -1, -1 to 2, 3 to 1, 7 to -2, -5 to 4)
    var spent = 0L; var times = 0
    fun test(name: String, w: Int, h: Int, zw: Int, zh: Int, spots: List<Pair<Int, Int>>, grey: (Int) -> ByteArray) {
        val a = grey(0); val b = grey(1); val e = ArrayList<Double>(); val r = ArrayList<Double>(); var wrong = 0; var weak = 0
        for ((x, y) in spots) {
            var e0 = 0.0; var r0 = 0.0
            for ((dx, dy) in shifts) {
                // предмет зсунувся на (dx, dy): той самий кусок сцени в попередньому кадрі лежить на (dx, dy) лівіше й вище
                fun cut(f: ByteArray, ox: Int, oy: Int) = Patch(ByteArray((zw + 80) * (zh + 80)) { i -> f[(y - 40 + oy + i / (zw + 80)) * w + x - 40 + ox + i % (zw + 80)] }, 0, zw + 80, zh + 80, 0, 0, 1, w, h, 1)
                val pa = cut(a, dx, dy); val pb = cut(b, 0, 0); val t0 = System.nanoTime()
                val d = Details.between(pa, pb, 40f + zw / 2, 40f + zh / 2, zw.toFloat(), zh.toFloat(), null, 0, 0)!!
                spent += System.nanoTime() - t0; times++
                if (dx == 0 && dy == 0) { e0 = d.e1; r0 = d.e1 / d.e4; if (e0 < AutoFocus.MIN_DETAIL) { weak++; break } } else { e += d.e1 / e0; r += d.e1 / d.e4 / r0; if (abs(d.dx - dx) > 0.3 || abs(d.dy - dy) > 0.3) wrong++ }
            }
        }
        if (e.isEmpty()) { println("  $name: деталей замало в усіх $weak місцях"); return }
        e.sort(); r.sort()
        check(name, e.first() > 0.8 && e.last() < 1.25 && r.first() > 0.85, "дрібне ×${"%.2f".format(e.first())}…${"%.2f".format(e.last())}, частка ×${"%.2f".format(r.first())}…${"%.2f".format(r.last())}; зсув не той у $wrong із ${e.size}, місць без деталей $weak")
    }
    val scene = Scene(7)
    val spots = (0 until 24).map { (120 + it % 6 * 170) to (100 + it / 6 * 130) }
    for (blur in listOf(0, 1, 2, 3)) {
        val f = scene.level(blur); val rnd = Random(9)
        test("намальована сцена, розмиття $blur пікс.", BW, BH, 97, 97, spots) { ByteArray(f.size) { i -> (f[i] + rnd.nextGaussian() * 2).toInt().coerceIn(0, 255).toByte() } }
    }
    println("  один вимір — ${"%.2f".format(spent / 1e6 / times)} мс"); spent = 0; times = 0
    val live = System.getProperty("bmpcc.frames") ?: return
    java.io.RandomAccessFile(live, "r").use { file ->
        val size = 1280 * 720 * 4; val n = (file.length() / size).toInt(); val buf = ByteArray(size)
        for (k in listOf(4, n / 2, n - 4)) test("живі кадри $k і ${k + 1}", 1280, 720, 129, 129, (0 until 24).map { (60 + it % 6 * 190) to (70 + it / 6 * 130) }) { i ->
            file.seek((k + i).toLong() * size); file.readFully(buf)
            ByteArray(1280 * 720) { j -> ((54 * (buf[j * 4 + 2].toInt() and 255) + 183 * (buf[j * 4 + 1].toInt() and 255) + 19 * (buf[j * 4].toInt() and 255)) shr 8).toByte() } }
        println("  один вимір — ${"%.2f".format(spent / 1e6 / times)} мс")
    }
}

/**
 * Справжній рух (-Dbmpcc.sway=файл: int32 кадрів, ширина, висота; далі кадр — байт «їде» й яскравість): голова веде камеру повз
 * нерухомий предмет, фокус не міняється. Кадрам, які вимірювач назвав спокійними, вірити можна — деталей у них має бути
 * стільки ж, скільки в нерухомих; змазані він має відсіяти сам. Зона — висотою 0,18 кадру, посередині за зсувом предмета.
 */
private fun sway() {
    val path = System.getProperty("bmpcc.sway") ?: return
    println("— Камера їде повз предмет —")
    java.io.DataInputStream(java.io.File(path).inputStream().buffered(1 shl 20)).use { f ->
        fun int() = Integer.reverseBytes(f.readInt())
        val n = int(); val w = int(); val h = int(); var cx = w * 0.494f; val cy = h * 0.476f; val z = h / 0.42f * 0.18f
        class Row(val s: Double, val e: Double, val r: Double, val calm: Boolean, val go: Boolean, val raw: Double, val smear: Double)
        val rows = ArrayList<Row>(); var a: Patch? = null; var v = 0.0; var spent = 0L
        for (i in 0 until n) {
            val go = f.readByte().toInt() == 1; val b = ByteArray(w * h); f.readFully(b); val p = Patch(b, 0, w, h, 0, 0, 1, w, h, i.toLong()); val q = a; a = p
            if (q == null) continue
            val t = System.nanoTime(); val d = Details.between(q, p, cx, cy, z, z, null, Math.round(v).toInt(), 0) ?: continue; spent += System.nanoTime() - t
            if (d.same) { a = q; continue }
            cx = (cx + d.dx.toFloat()).coerceIn(z / 2 + 30, w - z / 2 - 30); v = d.dx
            rows += Row(kotlin.math.hypot(d.dx, 0.0), d.fine, d.fine / d.middle, d.calm, go, d.e1, d.smear1)
        }
        val st = rows.take(25); val e0 = st.map { it.e }.sorted()[12]; val r0 = st.map { it.r }.sorted()[12]
        fun q(v: List<Double>, k: Double) = v.sorted()[((v.size - 1) * k).toInt()]
        for ((lo, hi) in listOf(0.0 to .1, .1 to .25, .25 to .5, .5 to .75, .75 to 1.0, 1.0 to 1.5, 1.5 to 2.5, 2.5 to 6.0)) {
            val k = rows.filter { it.s >= lo && it.s < hi }; if (k.size < 4) continue
            println("  зсув $lo…$hi: пар ${k.size}, спокійних ${k.count { it.calm }}; дрібне ×%.2f (%.2f…%.2f), частка ×%.2f (%.2f…%.2f)".format(q(k.map { it.e / e0 }, .5), q(k.map { it.e / e0 }, .1), q(k.map { it.e / e0 }, .9), q(k.map { it.r / r0 }, .5), q(k.map { it.r / r0 }, .1), q(k.map { it.r / r0 }, .9)))
        }
        for ((lo, hi) in listOf(0.0 to .1, .1 to .3, .3 to .6, .6 to 1.0, 1.0 to 1.5, 1.5 to 2.5, 2.5 to 4.0, 4.0 to 7.0, 7.0 to 14.0, 14.0 to 99.0)) {
            val k = rows.filter { it.smear >= lo && it.smear < hi }; if (k.size < 4) continue
            println("  змаз $lo…$hi: пар ${k.size}, без поправки ×%.2f (%.2f…%.2f), з поправкою ×%.2f (%.2f…%.2f)".format(q(k.map { it.raw / e0 }, .5), q(k.map { it.raw / e0 }, .1), q(k.map { it.raw / e0 }, .9), q(k.map { it.e / e0 }, .5), q(k.map { it.e / e0 }, .1), q(k.map { it.e / e0 }, .9)))
        }
        // програма бере медіану п'яти кадрів, з яких не менш як чотири — не зовсім змазані (RoiAnalyzer.collect)
        val m = rows.filter { !it.calm }; val go = rows.count { it.calm && it.go }
        val seen = (4 until rows.size).mapNotNull { i -> rows.subList(i - 4, i + 1).filter { it.calm }.takeIf { it.size >= 4 }?.let { k -> q(k.map { it.e / e0 }, .5) to q(k.map { it.r / r0 }, .5) } }
        val e1 = q(seen.map { it.first }, .05); val e2 = q(seen.map { it.first }, .95); val r1 = q(seen.map { it.second }, .05); val r2 = q(seen.map { it.second }, .95)
        check("виміри, яким програма вірить (${seen.size} з ${rows.size - 4}, спокійних пар на ходу $go)", e1 > 0.8 && e2 < 1.25 && r1 > 0.9 && r2 < 1.25, "дрібне ×%.2f…%.2f, частка ×%.2f…%.2f (5…95 %%)".format(e1, e2, r1, r2))
        println("  змазаних ${m.size}: дрібне ×${if (m.isEmpty()) "—" else "%.2f…%.2f".format(q(m.map { it.e / e0 }, .05), q(m.map { it.e / e0 }, .95))}; вимір ${"%.2f".format(spent / 1e6 / rows.size)} мс")
    }
}

/** Однотонний предмет: деталі є лише в контурі; тло навколо — з дрібною текстурою. */
private fun silhouette() {
    println("— Різкість «об’єкта» —")
    val flat = Pic(21).apply { paint(170, 160, 140, 40, 3); paint(40, 50, 100, 0, 5, inside = ellipse(480f, 270f, 90f, 150f)) }
    val an = RoiAnalyzer()
    an.roi = Roi(0.5f, 0.5f, AF_ZONE, AF_ZONE, shape = AfShape.OBJECT, find = true)
    repeat(3) { feed(an, flat.noisy(3f, 100L + it)) }                  // різкість — за парою сусідніх кадрів, шум у кожному свій
    val f = an.stat!!
    check("однотонний предмет: у різкість іде його контур (не «мало деталей»)", f.found && f.sharp > AutoFocus.MIN_DETAIL * 3, "різкість ${"%.4f".format(f.sharp)}, поріг ${AutoFocus.MIN_DETAIL}")
    // те саме з дуже чітким тлом і тим самим тлом, розмитим: на «об’єкт» тло в кутах рамки впливати майже не має
    val busy = Pic(22).apply { paint(170, 160, 140, 90, 2); paint(40, 50, 100, 25, 4, inside = ellipse(480f, 270f, 90f, 150f)) }
    val calm = Pic(22).apply { paint(170, 160, 140, 8, 2); paint(40, 50, 100, 25, 4, inside = ellipse(480f, 270f, 90f, 150f)) }
    fun measure(p: Pic, whole: Boolean): Double {
        val a = RoiAnalyzer(); a.roi = Roi(0.5f, 0.5f, AF_ZONE, AF_ZONE, shape = AfShape.OBJECT, find = true); feed(a, calm.px)
        val s = a.stat!!
        a.roi = Roi(s.cx, s.cy, s.w, s.h, shape = AfShape.OBJECT, mask = if (whole) null else s.mask); repeat(3) { feed(a, p.noisy(3f, 200L + it)) }
        return a.stat!!.sharp
    }
    val withMask = measure(busy, false) / measure(calm, false)
    val whole = measure(busy, true) / measure(calm, true)
    // шум камери різкістю не є: те саме розмите місце з малим і великим шумом
    val soft = Pic(23).apply { paint(120, 120, 120, 0) }
    fun noise(sigma: Float): Double { val a = RoiAnalyzer(); a.roi = Roi(0.5f, 0.5f, AF_ZONE, AF_ZONE); repeat(6) { feed(a, soft.noisy(sigma, 300L + it)) }; return a.collect(0, 4)?.e ?: -1.0 }
    check("шум камери за різкість не рахується (гладка зона, σ=8)", noise(8f) in 0.0..AutoFocus.MIN_DETAIL, "${"%.6f".format(noise(8f))}, поріг ${AutoFocus.MIN_DETAIL}")
    check("тло в кутах рамки «об’єкта» майже не впливає на різкість", withMask < 1 + (whole - 1) * 0.5, "строкате тло замість спокійного: по фігурі ×${"%.2f".format(withMask)}, по всій рамці ×${"%.2f".format(whole)}")
}

private fun tracking() {
    println("— Стеження —")
    // «точка»: маленька зона на предметі, що їде
    run {
        val m = Mover(90, 90)
        val an = RoiAnalyzer()
        an.roi = Roi(300f / W, 270f / H, AF_POINT, AF_POINT, track = true, shape = AfShape.POINT)
        val err = ArrayList<Double>()
        var lost = 0
        for (i in 0 until 120) {
            val x = 300 + (i * 3); val y = 270 + (60 * sin(2 * PI * i / 90)).toInt()
            feed(an, m.frame(x, y, 1f, noise = 2f, seed = i.toLong()))
            val st = an.stat!!
            err += hypot((st.cx * W - x).toDouble(), (st.cy * H - y).toDouble())
            if (st.lost) lost++
        }
        err.sort()
        check("«точка» їде за предметом (120 кадрів, 360 пікс.)", err[err.size * 9 / 10] < 8 && lost == 0, "відхилення p50 ${"%.1f".format(err[60])}, p90 ${"%.1f".format(err[err.size * 9 / 10])} пікс., «загублено» $lost")
        val z = an.stat!!
        check("розмір «точки» під час стеження не міняється", abs(z.w - AF_POINT) < 1e-4, "${z.w}")
    }
    // «об’єкт»: предмет наближається й віддаляється
    run {
        val m = Mover(120, 120)
        val an = RoiAnalyzer()
        an.roi = Roi(480f / W, 270f / H, AF_ZONE, AF_ZONE, shape = AfShape.OBJECT, find = true)
        feed(an, m.frame(480, 270, 1f, Triple(190, 80, 60)))
        val f = an.stat!!
        val size0 = f.w * H
        check("«об’єкт» обвів квадрат 120 пікс.", f.found && abs(size0 - 120) < 24 && abs(f.h * H - 120) < 24, "${(f.w * H).toInt()}×${(f.h * H).toInt()}")
        an.roi = Roi(f.cx, f.cy, f.w, f.h, track = true, shape = AfShape.OBJECT)
        var lost = 0
        fun go(from: Float, to: Float, n: Int): Float {
            for (i in 1..n) { val k = from + (to - from) * i / n; feed(an, m.frame(480 + i / 2, 270, k, Triple(190, 80, 60), noise = 2f, seed = i.toLong())); if (an.stat!!.lost) lost++ }
            repeat(15) { feed(an, m.frame(480 + n / 2, 270, to, Triple(190, 80, 60), noise = 2f, seed = it.toLong())) }
            return an.stat!!.w * H
        }
        val grown = go(1f, 1.45f, 60)
        check("рамка росте разом із предметом (×1,45)", grown / size0 in 1.25f..1.65f, "×${"%.2f".format(grown / size0)}")
        val small = go(1.45f, 0.8f, 80)
        check("і меншає (×0,8)", small / size0 in 0.68f..0.95f, "×${"%.2f".format(small / size0)}")
        check("без «загублено»", lost == 0, "$lost")
    }
    // нерухомий предмет із шумом і розмиттям, що міняється: рамка не має «дихати»
    run {
        val m = Mover(130, 130)
        val an = RoiAnalyzer()
        val base = m.frame(480, 270, 1f, Triple(190, 80, 60))
        an.roi = Roi(480f / W, 270f / H, 130f / H, 130f / H, track = true, shape = AfShape.OBJECT)
        var lo = 1f; var hi = 1f
        val soft = base.copyOf()
        for (y in 2 until H - 2) for (x in 2 until W - 2) for (c in 0..2) {
            var s = 0
            for (dy in -2..2) for (dx in -2..2) s += base[((y + dy) * W + x + dx) * 4 + c].toInt() and 255
            soft[(y * W + x) * 4 + c] = (s / 25).toByte()
        }
        val r = Random(4)
        for (i in 0 until 150) {
            val src = if ((i / 25) % 2 == 0) base else soft
            val n = src.copyOf()
            for (j in n.indices step 4) { val d = (r.nextGaussian() * 4).toInt(); for (c in 0..2) n[j + c] = ((n[j + c].toInt() and 255) + d).coerceIn(0, 255).toByte() }
            feed(an, n)
            val k = an.stat!!.w * H / 130f; lo = min(lo, k); hi = max(hi, k)
        }
        check("нерухомий предмет: рамка тримає розмір при шумі й зміні різкості", lo > 0.9f && hi < 1.12f, "від ×${"%.2f".format(lo)} до ×${"%.2f".format(hi)}, «загублено»=${an.stat!!.lost}")
    }
    // предмет зник
    run {
        val m = Mover(100, 100)
        val an = RoiAnalyzer()
        an.roi = Roi(480f / W, 270f / H, AF_ZONE, AF_ZONE, track = true)
        repeat(5) { feed(an, m.frame(480, 270, 1f, Triple(200, 90, 50))) }
        var n = 0
        while (n < 40 && !an.stat!!.lost) { feed(an, m.frame(0, 0, 0f)); n++ }
        check("предмет зник → «загублено»", an.stat!!.lost, "через $n кадрів")
    }
    // ціна одного кадру (потік приймання кадрів): найбільші зони й 4K
    run {
        fun cost(w: Int, h: Int, z: Roi): Double {
            val r = Random(2); val px = ByteArray(w * h * 4) { (r.nextInt(60) + 90).toByte() }
            val an = RoiAnalyzer(); an.roi = z
            repeat(5) { an.onFrame(px, w, h, w * 4) }
            val t = System.nanoTime(); repeat(15) { an.onFrame(px, w, h, w * 4) }
            return (System.nanoTime() - t) / 15e6
        }
        val a = cost(1920, 1080, Roi(0.5f, 0.5f, AF_ZONE, AF_ZONE, track = true))
        val b = cost(1920, 1080, Roi(0.5f, 0.5f, 1.6f, 0.9f, track = true, shape = AfShape.OBJECT))
        val c = cost(3840, 2160, Roi(0.5f, 0.5f, 1.6f, 0.9f, track = true, shape = AfShape.OBJECT))
        println("  ціна кадру зі стеженням: 1080p звичайна зона ${"%.1f".format(a)} мс; 1080p на весь кадр ${"%.1f".format(b)} мс; 4K на весь кадр ${"%.1f".format(c)} мс (шумна машина — орієнтовно)")
        check("кадр зі стеженням вкладається в 33 мс на 1080p", a < 33 && b < 33)
    }
}

private fun control() {
    println("— Керування (AfCtl: усе з одного «потоку вікна», уявний об’єктив, реальний час) —")
    val t00 = System.nanoTime()
    if (System.getProperty("bmpcc.trace") != null) ua.bmpcc.control.ui.afLog = { println("      ${"%7.2f".format((System.nanoTime() - t00) / 1e9)} с · $it") }
    val ui = Executors.newSingleThreadExecutor { r -> Thread(r, "ui").apply { isDaemon = true } }.asCoroutineDispatcher()
    val scene = Scene(7)
    fun <T> onUi(block: () -> T): T = runBlocking(ui) { block() }
    fun rig(offset: Double, move: Double = 0.0, prefs: Map<String, String> = emptyMap(), spot: FloatArray? = null): Triple<Rig, SimEnv, AfCtl> {
        val rig = Rig(scene, offset, 1.5, 0.0, move, 20.0); rig.spot = spot; rig.start()
        Thread.sleep(400)
        val env = SimEnv(rig.an, rig.lens, CoroutineScope(ui + SupervisorJob()))
        env.prefs.putAll(prefs)
        return Triple(rig, env, onUi { AfCtl(env) })
    }
    fun blur(r: Rig) = abs(r.lens.current() - r.p0(r.lens.now())) * K
    fun finish(ctl: AfCtl) = waitFor(40_000) { ctl.phase != "search" }

    run {
        val (r, _, ctl) = rig(0.07)
        val p0 = r.lens.current()
        onUi { ctl.start(0.5f, 0.5f) }
        waitFor(10_000) { abs(r.lens.current() - p0) > 0.03 }
        val away = r.lens.current() - p0
        onUi { ctl.cancel() }
        Thread.sleep(2500)
        check("скасування під час пошуку повертає кільце", abs(r.lens.current() - p0) < 0.006, "відходило на ${"%+.3f".format(away)}, лишилось ${"%+.3f".format(r.lens.current() - p0)}")
        r.stop()
    }
    run {
        val (r, _, ctl) = rig(0.07)
        val p0 = r.lens.current()
        onUi { ctl.start(0.5f, 0.5f) }
        waitFor(10_000) { abs(r.lens.current() - p0) > 0.03 }
        onUi { ctl.start(0.4f, 0.55f) }                       // натиснули в іншому місці, поки шукало
        finish(ctl)
        Thread.sleep(1200)
        check("нове натискання під час пошуку: новий пошук доходить до кінця", ctl.fail.isEmpty() && blur(r) < 0.8, "фаза ${ctl.phase} ${ctl.fail}, залишок розмиття ${"%.1f".format(blur(r))} пікс.")
        r.stop()
    }
    run {
        val (r, env, ctl) = rig(-0.06)
        onUi { ctl.start(0.5f, 0.5f) }
        Thread.sleep(700)
        repeat(3) { onUi { ctl.resize(1.2f) }; Thread.sleep(60) }
        val size = onUi { ctl.roi?.h ?: 0f }
        finish(ctl)
        Thread.sleep(1200)
        check("розмір під час пошуку: пошук починається знову й закінчується", ctl.fail.isEmpty() && blur(r) < 0.8 && abs(size - AF_ZONE * 1.728f) < 0.01f, "зона ${"%.3f".format(size)}, фаза ${ctl.phase}, залишок ${"%.1f".format(blur(r))} пікс.")
        check("розмір запам’ятовано", abs((env.prefs["afZoneH"]?.toFloat() ?: 0f) - AF_ZONE * 1.728f) < 0.01f, "afZoneH=${env.prefs["afZoneH"]}")
        r.stop()
    }
    run {
        val (r, _, ctl) = rig(0.04, move = 60.0, prefs = mapOf("afFollow" to "1"))
        onUi { ctl.start(0.5f, 0.5f) }
        val tr = waitFor(40_000) { ctl.phase == "track" }
        r.startMs = r.lens.now()
        Thread.sleep(2000)
        val moves = r.lens.moves
        onUi { ctl.resize(1.2f) }; Thread.sleep(1500); onUi { ctl.resize(1.2f) }; Thread.sleep(1500); onUi { ctl.resize(1f / 1.44f) }
        Thread.sleep(4000)
        check("розмір під час стеження: стежить далі, без нового пошуку", tr && ctl.phase == "track" && r.lens.moves - moves <= 10 && blur(r) < 3.5,
            "фаза ${ctl.phase}, команд кільцю після змін ${r.lens.moves - moves}, розмиття ${"%.1f".format(blur(r))} пікс.")
        onUi { ctl.cancel() }; r.stop()
    }
    for (off in listOf(-0.06, 0.06)) {
        val (r, _, ctl) = rig(off, prefs = mapOf("afShape" to "point"))
        onUi { ctl.start(0.5f, 0.5f) }
        val side = onUi { ctl.roi?.h ?: 0f }
        finish(ctl)
        Thread.sleep(1200)
        check("«точка»: фокусує по маленькій мітці (зсув ${"%+.2f".format(off)})", ctl.fail.isEmpty() && blur(r) < 0.8 && abs(side - AF_POINT) < 1e-4, "зона ${side}, фаза ${ctl.phase} ${ctl.fail}, залишок ${"%.1f".format(blur(r))} пікс.")
        r.stop()
    }
    run {
        val (r, env, ctl) = rig(0.05)
        onUi { ctl.drawn(0.30f, 0.30f, 0.65f, 0.72f, 16f / 9f) }
        val z = onUi { ctl.roi }
        finish(ctl)
        Thread.sleep(1200)
        check("обведений прямокутник: його розмір і фокус", z != null && abs(z.w - 0.35f * 16 / 9) < 0.01f && abs(z.h - 0.42f) < 0.01f && ctl.fail.isEmpty() && blur(r) < 0.8,
            "зона ${z?.w}×${z?.h}, фаза ${ctl.phase} ${ctl.fail}, залишок ${"%.1f".format(blur(r))} пікс.")
        check("прямокутник запам’ятано для наступних натискань", env.prefs["afZoneW"] != null && env.prefs["afZoneH"] != null, "${env.prefs["afZoneW"]} × ${env.prefs["afZoneH"]}")
        onUi { ctl.drawn(0.5f, 0.5f, 0.505f, 0.505f, 16f / 9f) }
        check("тремтіння руки — не прямокутник", onUi { ctl.roi == null || ctl.roi!!.w > 0.1f })
        r.stop()
    }
    run {
        // кольоровий «предмет» 180×240 пікс. у центрі кадру (координати сцени = кадр + 160, 90)
        val (r, env, ctl) = rig(0.05, prefs = mapOf("afShape" to "object", "afFollow" to "1"), spot = floatArrayOf(640f, 360f, 90f, 120f))
        onUi { ctl.start(0.5f, 0.5f) }
        waitFor(3000) { ctl.roi?.find == false }
        val z = onUi { ctl.roi }
        val ok = z != null && abs(z.w * FH - 180) < 40 && abs(z.h * FH - 240) < 45
        check("«об’єкт»: обводить кольоровий предмет у сцені", ok, "рамка ${((z?.w ?: 0f) * FH).toInt()}×${((z?.h ?: 0f) * FH).toInt()} пікс. (предмет 180×240)")
        val tr = waitFor(40_000) { ctl.phase == "track" }
        if (System.getProperty("bmpcc.trace") != null) println("      ${"%7.2f".format((System.nanoTime() - t00) / 1e9)} с · стеження почалося, розмиття ${"%.2f".format(blur(r))} пікс.")
        Thread.sleep(2500)
        check("«об’єкт»: фокус і стеження", tr && ctl.phase == "track" && blur(r) < 1.0, "фаза ${ctl.phase} ${ctl.fail}, розмиття ${"%.1f".format(blur(r))} пікс.; сказано: ${env.said}")
        onUi { ctl.cancel() }; r.stop()
    }
    run {
        val (r, env, ctl) = rig(0.05, prefs = mapOf("afShape" to "object"))
        onUi { ctl.start(0.5f, 0.5f) }
        finish(ctl)
        Thread.sleep(1200)
        check("«об’єкт» на суцільній текстурі: каже про це, бере звичайну зону й фокусує", env.said.contains(s("af_noobject")) && ctl.fail.isEmpty() && blur(r) < 0.8,
            "сказано: ${env.said.firstOrNull()}; залишок ${"%.1f".format(blur(r))} пікс.")
        r.stop()
    }
    run {
        val (r, env, ctl) = rig(0.0, prefs = mapOf("afShape" to "point"))
        val moves = r.lens.moves
        onUi { ctl.resize(1.1f); ctl.resize(1.1f) }
        val shown = onUi { ctl.preview }
        Thread.sleep(1600)
        check("розмір без захоплення: показує, запам’ятовує, кільце не чіпає", shown != null && abs(shown.h - AF_POINT * 1.21f) < 0.002f && onUi { ctl.preview } == null && env.prefs["afPoint"] != null && r.lens.moves == moves,
            "показано ${shown?.h}, afPoint=${env.prefs["afPoint"]}")
        onUi { repeat(30) { ctl.resize(1.2f) } }
        val big = onUi { ctl.pointSize }
        onUi { repeat(30) { ctl.resize(1f / 1.2f) } }
        check("межі розміру «точки»", big <= 0.1601f && onUi { ctl.pointSize } >= 0.0449f, "від ${onUi { ctl.pointSize }} до $big")
        r.stop()
    }
}

/** -Dbmpcc.part=finder|sharp|track|control — лише ця частина (частини незалежні, їх можна пускати поруч). */
fun main() {
    for ((name, part) in listOf("finder" to ::finder, "sharp" to { silhouette(); bars(); drift(); sway() }, "track" to ::tracking, "control" to ::control)) if ((System.getProperty("bmpcc.part") ?: name) == name) part()
    println("Разом: ${passed + failed} перевірок, помилок $failed")
    System.exit(if (failed == 0) 0 else 1)
}
