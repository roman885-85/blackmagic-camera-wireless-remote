// Стеження за зоною на СПРАВЖНІХ кадрах камери (шум, розфокус, рейки на стіні): ./gradlew trackSim -Pframes=файл
// Файл — кадри 1280×720 BGRA підряд (третина різких, по третині з фокусом, збитим на ±0,03 ходу). Рух — віконце, що їздить по
// кадру: де тепер предмет, відомо точно. Перевіряємо: нерухомий предмет — рамка стоїть; їде, наближається, його затуляють —
// рамка на ньому; і різкість при цьому справді міряється (а не «застигла»).
package ua.bmpcc.control.desktop

import ua.bmpcc.control.ui.AF_POINT
import ua.bmpcc.control.ui.AF_ZONE
import ua.bmpcc.control.ui.AfShape
import ua.bmpcc.control.ui.Roi
import ua.bmpcc.control.ui.RoiAnalyzer
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

private const val W = 1280
private const val H = 720
private const val CW = 1120
private const val CH = 630
private var ok = 0
private var bad = 0
private fun check(name: String, good: Boolean, info: String) { if (good) ok++ else bad++; println((if (good) "  ok   " else "  FAIL ") + name + " — " + info) }

/** Віконце CW×CH кадру: кут (ox, oy), збільшення k (білінійно). */
private fun crop(src: ByteArray, ox: Double, oy: Double, k: Double = 1.0): ByteArray {
    val out = ByteArray(CW * CH * 4)
    if (k == 1.0) { val x = ox.toInt(); val y = oy.toInt(); for (r in 0 until CH) System.arraycopy(src, ((y + r) * W + x) * 4, out, r * CW * 4, CW * 4); return out }
    for (r in 0 until CH) { val fy = (oy + r / k).coerceIn(0.0, H - 2.0); val y = fy.toInt(); val b = fy - y
        for (c in 0 until CW) { val fx = (ox + c / k).coerceIn(0.0, W - 2.0); val x = fx.toInt(); val a = fx - x; val i = (y * W + x) * 4; val o = (r * CW + c) * 4
            for (q in 0..2) {
                val p0 = src[i + q].toInt() and 255; val p1 = src[i + 4 + q].toInt() and 255; val p2 = src[i + W * 4 + q].toInt() and 255; val p3 = src[i + W * 4 + 4 + q].toInt() and 255
                out[o + q] = ((p0 * (1 - a) + p1 * a) * (1 - b) + (p2 * (1 - a) + p3 * a) * b).toInt().toByte()
            }
        }
    }
    return out
}

/** [flatY] — рейки: угору-вниз предмет не вирізняється; [flatX] — край кафедри: уздовж нього все однакове (і відстань та сама). */
private class Spot(val name: String, val x: Int, val y: Int, val flatY: Boolean = false, val flatX: Boolean = false)

/** -Dbmpcc.part=still|move|near|gone|hide — лише ця частина; -Dbmpcc.trace=1 — покадрово, що бачить стеження, поки предмет затуляють. */
fun main() {
    fun part(name: String) = (System.getProperty("bmpcc.part") ?: name) == name
    val path = System.getProperty("bmpcc.frames") ?: error("-Pframes=файл із кадрами 1280×720 BGRA")
    val n = (File(path).length() / (W * H * 4)).toInt(); val f = RandomAccessFile(path, "r")
    val all = Array(n) { i -> ByteArray(W * H * 4).also { f.seek(i.toLong() * it.size); f.readFully(it) } }; val sharp = all.copyOf(n / 3).map { it!! }
    println("кадрів $n")
    val spots = listOf(Spot("мікрофон", 663, 446), Spot("напис", 870, 60), Spot("край кафедри", 700, 600, flatX = true), Spot("баранчик", 1185, 640), Spot("самі рейки", 380, 300, true))
    val shapes = listOf(AfShape.ZONE to AF_ZONE, AfShape.POINT to AF_POINT)
    fun roi(x: Double, y: Double, w: Int, h: Int, s: AfShape, z: Float) = Roi((x / w).toFloat(), (y / h).toFloat(), z, z, track = true, shape = s)

    if (part("still")) {
    println("— Нерухома сцена: рамка має стояти, різкість — мірятися на кожному кадрі —")
    for (sp in spots) for ((s, z) in shapes) {
        val an = RoiAnalyzer(); an.roi = roi(sp.x.toDouble(), sp.y.toDouble(), W, H, s, z); var far = 0.0; var way = 0.0; var px = sp.x.toDouble(); var py = sp.y.toDouble(); var lost = 0
        for (b in all) { an.onFrame(b, W, H, W * 4); val st = an.stat!!; val x = st.cx * W.toDouble(); val y = st.cy * H.toDouble(); far = maxOf(far, hypot(x - sp.x, y - sp.y)); way += hypot(x - px, y - py); px = x; py = y; if (st.lost) lost++ }
        check("${sp.name}, ${s.id}", far <= 2.5 && way <= 12 && lost == 0 && an.frames > n * 0.8, "відійшла до ${"%.1f".format(far)} пікс., усього пройшла ${"%.0f".format(way)}, «загублено» $lost, вимірів різкості ${an.frames} з $n")
    }
    }
    if (part("move")) {
    println("— Предмет їде —")
    for (sp in spots) for ((s, z) in shapes) for ((name, vx, vy) in listOf(Triple("повільно", 0.8, 0.3), Triple("крокує", 4.0, 0.8), Triple("швидко", 16.0, 3.0))) {
        val an = RoiAnalyzer(); val err = ArrayList<Double>(); var lost = 0; var ph = 0.0
        // віконце ходить туди-сюди: розгін за чверть секунди, далі рівно (як людина чи панорама)
        // предмет із кадру не виходить (це окрема перевірка нижче)
        val x0 = maxOf(0, sp.x - CW + 60); val x1 = minOf(159, sp.x - 60); val y0 = maxOf(0, sp.y - CH + 40); val y1 = minOf(89, sp.y - 40)
        val ax = (x1 - x0) / 2.0; val ay = (y1 - y0) / 2.0; val period = maxOf(2 * PI * ax / vx, 20.0)
        for (i in 0 until 150) { ph = 2 * PI * i / period; val ox = (x0 + x1) / 2.0 + ax * sin(ph); val oy = (y0 + y1) / 2.0 + ay * sin(ph * vy / vx * ax / ay); val b = crop(sharp[i % sharp.size], ox, oy)
            val tx = sp.x - ox.toInt(); val ty = sp.y - oy.toInt(); if (i == 0) an.roi = roi(tx.toDouble(), ty.toDouble(), CW, CH, s, z)
            an.onFrame(b, CW, CH, CW * 4); val st = an.stat!!; if (st.lost) lost++; if (i > 0) err += if (sp.flatY) abs(st.cx * CW - tx.toDouble()) else hypot(st.cx * CW - tx.toDouble(), st.cy * CH - ty.toDouble())
            if (System.getProperty("bmpcc.trace") == sp.name + "," + s.id + "," + name) println("    $i: предмет $tx,$ty · похибка ${"%.0f".format(st.cx * CW - tx)}, ${"%.0f".format(st.cy * CH - ty)} · схожість ${"%.3f".format(st.match)} · розмір ${"%.3f".format(st.size)}") }
        // самі рейки — однакові: на швидкості рамка може перескочити на інші (відстань до стіни та сама) — лише б не «загубила»
        err.sort(); check("${sp.name}, ${s.id}, $name (до ${"%.0f".format(vx)} пікс./кадр)", (sp.flatY && vx > 10 || err[err.size * 95 / 100] < 6) && lost == 0, "похибка p50 ${"%.1f".format(err[err.size / 2])}, p95 ${"%.1f".format(err[err.size * 95 / 100])}, найбільша ${"%.1f".format(err.last())}, «загублено» $lost")
    }
    }
    if (part("near")) {
    println("— Предмет наближається (×1,35 за 90 кадрів) —")
    for (sp in spots.filter { !it.flatY }) {
        val an = RoiAnalyzer(); val err = ArrayList<Double>(); var lost = 0
        for (i in 0 until 110) { val k = 1.15 * (1 + 0.35 * minOf(i, 90) / 90); val ox = (sp.x - CW / k / 2).coerceIn(0.0, W - CW / k - 1); val oy = (sp.y - CH / k / 2).coerceIn(0.0, H - CH / k - 1); val b = crop(sharp[i % sharp.size], ox, oy, k)
            val tx = (sp.x - ox) * k; val ty = (sp.y - oy) * k; if (i == 0) an.roi = roi(tx, ty, CW, CH, AfShape.OBJECT, AF_ZONE)
            an.onFrame(b, CW, CH, CW * 4); val st = an.stat!!; if (st.lost) lost++; err += hypot(st.cx * CW - tx, st.cy * CH - ty) }
        val g = an.stat!!.size; check(sp.name, err.max() < 14 && lost == 0 && g in 1.2f..1.5f, "рамка ×${"%.2f".format(g)}, похибка до ${"%.1f".format(err.max())} пікс., «загублено» $lost")
    }
    }
    if (part("gone")) {
    println("— Предмет вийшов із кадру на 1,5 с і повернувся —")
    for (sp in spots.filter { it.x > 1000 || it.y < 100 }) {
        val an = RoiAnalyzer(); var gone = 0; var said = 0; var at = 0.0; val out = sp.x > 1000
        for (i in 0 until 170) { val k = when { i < 30 -> 0.0; i < 50 -> (i - 30) / 20.0; i < 95 -> 1.0; i < 115 -> (115 - i) / 20.0; else -> 0.0 }
            val ox = if (out) 155 - 155 * k else 80.0; val oy = if (out) 45.0 else 5 + 84 * k; val b = crop(sharp[i % sharp.size], ox, oy); val tx = sp.x - ox.toInt(); val ty = sp.y - oy.toInt()
            if (i == 0) an.roi = roi(tx.toDouble(), ty.toDouble(), CW, CH, AfShape.ZONE, AF_ZONE)
            an.onFrame(b, CW, CH, CW * 4); val st = an.stat!!; if (tx > CW + 30 || ty < -30) { gone++; if (st.lost) said++ }; at = hypot(st.cx * CW - tx.toDouble(), st.cy * CH - ty.toDouble()) }
        check(sp.name, at < 6 && !an.stat!!.lost, "потім рамка за ${"%.1f".format(at)} пікс. від предмета; поза кадром $gone кадрів, з них «загублено» $said")
    }
    }
    if (part("hide")) {
    println("— Предмет затулили на 1,3 с і відкрили —")
    for (sp in spots.filter { !it.flatY }) {
        val an = RoiAnalyzer(); an.roi = roi(sp.x.toDouble(), sp.y.toDouble(), W, H, AfShape.ZONE, AF_ZONE); var said = 0; var at = 0.0
        for (i in 0 until 130) { val b = sharp[i % sharp.size].let { src -> if (i in 40 until 80) src.copyOf().also { o -> val x0 = sp.x - 400 + (i - 40) * 12; for (y in 100 until H) for (x in maxOf(0, x0) until minOf(W, x0 + 340)) { val t = ((x - x0) / 9 * 31 + y / 7 * 17) and 63; val j = (y * W + x) * 4; o[j] = (60 + t).toByte(); o[j + 1] = (50 + t / 2).toByte(); o[j + 2] = (90 + t).toByte() } } else src }
            an.onFrame(b, W, H, W * 4); val st = an.stat!!; if (i in 40 until 80 && st.lost) said++; at = hypot(if (sp.flatX) 0.0 else st.cx * W - sp.x.toDouble(), st.cy * H - sp.y.toDouble())
            if (System.getProperty("bmpcc.trace") == sp.name && i in 38 until 90) println("    $i: ${"%.0f".format(st.cx * W - sp.x)}, ${"%.0f".format(st.cy * H - sp.y)}, схожість ${"%.3f".format(st.match)}${if (st.lost) ", загублено" else ""}") }
        check(sp.name, at < (if (sp.flatX) 12 else 4) && !an.stat!!.lost, "потім рамка за ${"%.1f".format(at)} пікс. від предмета; поки затуляли, «загублено» $said кадрів")
    }
    }
    val an = RoiAnalyzer(); an.roi = Roi(0.518f, 0.62f, AF_ZONE, AF_ZONE, track = true); val t = System.nanoTime(); for (i in 0 until 300) an.onFrame(all[i % n], W, H, W * 4); println("  ціна кадру (стеження й різкість), 720p: ${"%.1f".format((System.nanoTime() - t) / 300e6)} мс")
    println("Разом: добре $ok, погано $bad"); System.exit(if (bad == 0) 0 else 1)
}
