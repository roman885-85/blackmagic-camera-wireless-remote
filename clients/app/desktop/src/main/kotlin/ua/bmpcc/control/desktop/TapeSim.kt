// Стеження за предметом на СПРАВЖНІХ кадрах: запис темної зали, поки голова їхала відомими ступенями (HeadLive, кроки rec: і drive:).
// Де предмет насправді — виміряно окремо (truth.csv: зсув сцени на кожному кадрі). Без мережі, карти й голови.
//   java -cp … ua.bmpcc.control.desktop.TapeSimKt /тека/запису назва x0,y0,x1,y1[;…]     (-Dbmpcc.carry=0 — рамка про голову не знає, як до 24.12.2026)
package ua.bmpcc.control.desktop

import ua.bmpcc.control.core.HeadPath
import ua.bmpcc.control.core.Sight
import ua.bmpcc.control.ui.AfShape
import ua.bmpcc.control.ui.Roi
import ua.bmpcc.control.ui.RoiAnalyzer
import ua.bmpcc.control.ui.SceneShift
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.hypot
import kotlin.math.max

fun main(args: Array<String>) {
    val dir = File(args[0]); val name = args[1]; val know = System.getProperty("bmpcc.carry") != "0"; val trace = System.getProperty("bmpcc.trace") != null
    val idx = File(dir, "$name.csv").readLines().map { it.split(',') }; val w = idx[0][1].toInt(); val h = idx[0][2].toInt(); val at = idx.map { it[3].toLong() }
    val truth = File(dir, "$name.truth.csv").readLines().map { l -> l.split(',').let { it[1].toDouble() to it[2].toDouble() } }
    val cmd = File(dir, "cmd.csv").readLines().map { l -> l.split(',').let { q -> Triple(q[0].toLong(), q[1].toInt() to q[2].toInt(), q[3].toDouble()) } }
    val focal = Sight.scale(37f, 18.96f) / 256; val aspect = w.toFloat() / h
    val raf = RandomAccessFile(File(dir, "$name.y8"), "r"); val y = ByteArray(w * h); val px = ByteArray(w * h * 4) { -1 }
    fun frame(i: Int) { raf.seek(i.toLong() * w * h); raf.readFully(y); var o = 0; for (v in y) { px[o] = v; px[o + 1] = v; px[o + 2] = v; o += 4 } }
    var bad = 0; val cross = System.getProperty("bmpcc.cross")?.toDouble() ?: 0.52
    if (know) {                                                   // сама сцена: зсув, виміряний по картинці, проти справжнього
        val path = HeadPath(); var next = 0; val sc = SceneShift(); var x = 0f; var y1 = 0f; var x0c = 0f; var on = false; var bx = 0.0; var by = 0.0; var worst = 0.0; var ends = ArrayList<Double>(); var blind = 0; var n = 0; var ms = 0.0
        // без чорних полів: їхній край стоїть на місці
        frame(1); fun black(r: Int): Boolean { for (q in 0 until w step 8) if ((y[r * w + q].toInt() and 255) > 3) return false; return true }
        var y0 = 0; while (y0 < h / 4 && black(y0)) y0++; var y9 = h; while (y9 > h * 3 / 4 && black(y9 - 1)) y9--; if (y0 > 0) y0 += 4; if (y9 < h) y9 -= 4
        for (i in 1 until idx.size) {
            frame(i); while (next < cmd.size && cmd[next].first <= at[i]) { val (t, k, d) = cmd[next++]; path.send(t / 1e9, d, k.first, k.second) }
            val c = path.turn(at[i - 1] / 1e9, at[i] / 1e9, focal)
            if (c == null) { if (on) { on = false; ends += hypot(x - (truth[i].first - bx), y1 - (truth[i].second - by)) }; sc.forget(); continue }
            if (!on) { on = true; x = 0f; y1 = 0f; bx = truth[i].first; by = truth[i].second; x0c = (cross * w + bx - truth[2].first).toFloat() }
            val t0 = System.nanoTime(); if (!sc.find(px, w * 4, w, h, 0, y0, w, y9, c)) blind++; ms += (System.nanoTime() - t0) / 1e6; n++
            // справжнє — зсув предмета біля середини кадру: порівнюємо в тому самому місці
            val at0 = x0c + x; x += sc.moveX(at0) - at0; val at1 = h * 0.42f + y1; y1 += sc.moveY(at1) - at1
            val e = hypot(x - (truth[i].first - bx), y1 - (truth[i].second - by)); worst = max(worst, e)
            if (trace) println("%4d  сцена справді %6.0f %5.0f  виміряно %6.0f %5.0f  різниця %5.1f  збіг %.2f".format(i, truth[i].first - bx, truth[i].second - by, x, y1, e, sc.match))
        }
        println("  ${dir.name} сама сцена: найбільша різниця %.1f пікс., наприкінці кожного руху %s; не видно %d із %d; %.1f мс/кадр".format(worst, ends.joinToString(" ") { "%.1f".format(it) }, blind, n, ms / max(1, n)))
    }
    for (box in args[2].split(';')) {
        val z = box.split(',').map { it.toFloat() }; val an = RoiAnalyzer(sharp = false)
        val path = HeadPath(); var next = 0
        fun until(ns: Long) { while (next < cmd.size && cmd[next].first <= ns) { val (t, k, d) = cmd[next++]; path.send(t / 1e9, d, k.first, k.second) } }
        if (know) an.turn = { from, to -> path.turn(from / 1e9, to / 1e9, focal) }
        an.roi = Roi((z[0] + z[2]) / 2, (z[1] + z[3]) / 2, (z[2] - z[0]) * aspect, z[3] - z[1], track = true, shape = AfShape.ZONE)
        // справжній зсув виміряно біля хреста посеред кадру; ближче до краю картинка їде швидше
        fun place(p: Double, side: Int, d: Double, at: Double): Double { val f = (focal * w).toDouble(); val m = side / 2.0; val c = at * side - m; return m + f * kotlin.math.tan(kotlin.math.atan((p - m) / f) + kotlin.math.atan((c + d) / f) - kotlin.math.atan(c / f)) }
        val err = ArrayList<Double>(); var lost = 0; var firstLost = -1; var worst = 0.0; var worstAt = 0; var ms = 0.0; var msTop = 0.0; var msAt = 0; var out = 0; val sim = ArrayList<Double>()
        val x0 = (z[0] + z[2]) / 2 * w - truth[2].first; val y0 = (z[1] + z[3]) / 2 * h - truth[2].second
        for (i in 2 until idx.size) {
            frame(i); until(at[i]); val t = System.nanoTime(); an.onFrame(px, w, h, w * 4, i.toLong(), at[i]); val d = (System.nanoTime() - t) / 1e6; ms += d; if (i > 60 && d > msTop) { msTop = d; msAt = i }
            val s = an.stat ?: continue; val tx = place(x0 + truth[2].first, w, truth[i].first - truth[2].first, cross); val ty = place(y0 + truth[2].second, h, truth[i].second - truth[2].second, 0.42)
            val inside = tx > (z[2] - z[0]) * w * 0.2 && tx < w - (z[2] - z[0]) * w * 0.2
            val e = hypot(s.cx * w - tx, s.cy * h - ty)
            if (!inside) { out++; continue }
            sim += s.match; if (s.lost) { lost++; if (firstLost < 0) firstLost = i }
            err += e; if (e > worst) { worst = e; worstAt = i }
            if (trace) println("%4d  справді %6.0f %5.0f  рамка %6.0f %5.0f  різниця %5.1f  схожість %.2f%s".format(i, tx, ty, s.cx * w, s.cy * h, e, s.match, if (s.lost) "  ЗАГУБЛЕНО" else ""))
        }
        val e = err.sorted(); val ok = lost == 0 && e[(e.size * 0.95).toInt()] < 12 && err.last() < 8; if (!ok) bad++
        println("${if (ok) "✓" else "✗"} ${dir.name} зона $box${if (know) "" else " (без знання про голову)"}: різниця пікс. — середина %.1f, 95 %% %.1f, найбільша %.1f (кадр %d), наприкінці %.1f; загублено %d із %d%s; схожість найменша %.2f; %.1f мс/кадр (до %.1f, кадр %d)%s".format(
            e[e.size / 2], e[(e.size * 0.95).toInt()], worst, worstAt, err.last(), lost, err.size, if (firstLost >= 0) " (уперше — кадр $firstLost)" else "", sim.min(), ms / idx.size, msTop, msAt, if (out > 0) "; за кадром $out" else ""))
    }
    println(if (bad == 0) "РАЗОМ: усе гаразд" else "РАЗОМ: помилок $bad"); kotlin.system.exitProcess(if (bad == 0) 0 else 1)
}
