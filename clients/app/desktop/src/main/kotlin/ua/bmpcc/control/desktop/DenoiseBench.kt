package ua.bmpcc.control.desktop

import ua.bmpcc.control.ui.TemporalDenoise
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt

// Перевірка шумодава (Denoise.kt) на синтетичних кадрах, без вікна, камери й карт:
//  1) нерухома сцена + шум σ=6 на кожному кадрі: скільки шуму лишилось (середньоквадратична похибка до чистого кадру);
//  2) яскравий квадрат рухається по темному тлу: чи є «шлейф» (тло позаду квадрата, що не повернулось до чистого);
//  3) повільна зміна яскравості (різниця за кадр < порога): наскільки відстає;
//  4) швидкість: мс на кадр 1280×720 і 1920×1080.
// ./gradlew denoiseBench
private const val W = 1280
private const val H = 720

private fun clean(): ByteArray {
    val a = ByteArray(W * H * 4)
    for (y in 0 until H) for (x in 0 until W) {
        val i = (y * W + x) * 4
        a[i] = (40 + x * 120 / W).toByte(); a[i + 1] = (60 + y * 100 / H).toByte(); a[i + 2] = (80 + ((x + y) and 63)).toByte(); a[i + 3] = 255.toByte()
    }
    return a
}

private fun noisy(src: ByteArray, sigma: Double, r: Random): ByteArray {
    val a = src.copyOf()
    for (i in a.indices) if (i % 4 != 3) a[i] = ((a[i].toInt() and 255) + (r.nextGaussian() * sigma).toInt()).coerceIn(0, 255).toByte()
    return a
}

private fun rms(a: ByteArray, b: ByteArray): Double {
    var s = 0.0; var n = 0
    for (i in a.indices) if (i % 4 != 3) { val d = (a[i].toInt() and 255) - (b[i].toInt() and 255); s += d * d; n++ }
    return sqrt(s / n)
}

fun main() {
    val r = Random(7)
    val base = clean()
    println("1) нерухома сцена, шум σ=6: середньоквадратична похибка до чистого кадру (останні 10 з 40)")
    for (lvl in 0..3) {
        val nr = TemporalDenoise(); var acc = 0.0; var cnt = 0
        for (f in 0 until 40) {
            val fr = noisy(base, 6.0, r); nr.apply(fr, W, H, W * 4, lvl)
            if (f >= 30) { acc += rms(fr, base); cnt++ }
        }
        println("   рівень $lvl: ${"%.2f".format(acc / cnt)}")
    }
    println("   (σ=10 — сильний шум, темрява на великому ISO)")
    for (lvl in 0..3) {
        val nr = TemporalDenoise(); var acc = 0.0; var cnt = 0
        for (f in 0 until 40) { val fr = noisy(base, 10.0, r); nr.apply(fr, W, H, W * 4, lvl); if (f >= 30) { acc += rms(fr, base); cnt++ } }
        println("   рівень $lvl: ${"%.2f".format(acc / cnt)}" + (if (lvl > 0) "  (поріг ${nr.lastThreshold}, оцінка шуму ${"%.1f".format(nr.lastSigma)})" else ""))
    }
    println("   (і σ=3 — слабкий шум)")
    for (lvl in 0..3) {
        val nr = TemporalDenoise(); var acc = 0.0; var cnt = 0
        for (f in 0 until 40) { val fr = noisy(base, 3.0, r); nr.apply(fr, W, H, W * 4, lvl); if (f >= 30) { acc += rms(fr, base); cnt++ } }
        println("   рівень $lvl: ${"%.2f".format(acc / cnt)}")
    }

    println("2) яскравий квадрат 160×160 їде 8 пікс/кадр по тлу (без шуму): «шлейф» = пікселів тла позаду квадрата, що відрізняються від чистого > 3")
    for (lvl in 1..3) {
        val nr = TemporalDenoise(); var ghost = 0; val sq = 160
        for (f in 0 until 30) {
            val fr = base.copyOf(); val x0 = 100 + f * 8
            for (y in 300 until 300 + sq) for (x in x0 until x0 + sq) { val i = (y * W + x) * 4; fr[i] = 230.toByte(); fr[i + 1] = 230.toByte(); fr[i + 2] = 230.toByte() }
            val cur = fr.copyOf(); nr.apply(fr, W, H, W * 4, lvl)
            if (f == 29) for (y in 300 until 300 + sq) for (x in (x0 - 80) until x0) { val i = (y * W + x) * 4; if (abs((fr[i].toInt() and 255) - (base[i].toInt() and 255)) > 3) ghost++ }
            if (f == 29) println("   рівень $lvl: піксель квадрата не змінений: ${fr[((300 + 80) * W + x0 + 80) * 4] == cur[((300 + 80) * W + x0 + 80) * 4]}, шлейф: $ghost пікс.")
        }
    }

    println("2б) панорама по текстурі: уся картинка їде на 3 пікс/кадр, шум σ=4; похибка до справжнього кадру (чим ближче до рівня 0, тим менше «розмазування»)")
    fun textured(shift: Int): ByteArray {
        val a = base.copyOf()
        for (y in 0 until H) for (x in 0 until W) { val i = (y * W + x) * 4; val v = (((x + shift) * 7 + y * 13) and 63) - 32; for (c in 0..2) a[i + c] = ((a[i + c].toInt() and 255) + v).coerceIn(0, 255).toByte() }
        return a
    }
    for (lvl in 0..3) {
        val nr = TemporalDenoise(); var acc = 0.0; var cnt = 0
        for (f in 0 until 30) { val truth = textured(f * 3); val fr = noisy(truth, 4.0, r); nr.apply(fr, W, H, W * 4, lvl); if (f >= 20) { acc += rms(fr, truth); cnt++ } }
        println("   рівень $lvl: ${"%.2f".format(acc / cnt)}")
    }

    println("3) повільне затемнення 0,3 рівня/кадр (різниця за кадр менша за шум): відставання вихідного кадру від справжнього після 60 кадрів")
    for (lvl in 1..3) {
        val nr = TemporalDenoise(); var lag = 0.0
        for (f in 0 until 60) {
            val fr = base.copyOf(); val dim = (f * 0.3).toInt()
            for (i in fr.indices) if (i % 4 != 3) fr[i] = ((fr[i].toInt() and 255) - dim).coerceAtLeast(0).toByte()
            val truth = fr.copyOf(); nr.apply(fr, W, H, W * 4, lvl)
            if (f == 59) lag = rms(fr, truth)
        }
        println("   рівень $lvl: ${"%.2f".format(lag)} рівнів")
    }

    println("4) швидкість, мс на кадр (після прогріву)")
    for ((w, h) in listOf(1280 to 720, 1920 to 1080, 3840 to 2160)) {
        val src = ByteArray(w * h * 4); r.nextBytes(src)
        val nr = TemporalDenoise()
        for (lvl in 1..3) {
            repeat(5) { nr.apply(src.copyOf(), w, h, w * 4, lvl) }
            val t0 = System.nanoTime(); val reps = 15
            val fr = ByteArray(src.size)
            repeat(reps) { System.arraycopy(src, 0, fr, 0, src.size); nr.apply(fr, w, h, w * 4, lvl) }
            println("   ${w}×$h рівень $lvl: ${"%.1f".format((System.nanoTime() - t0) / 1e6 / reps)} мс (з копією кадру)")
        }
    }

    println("5) барвистість (Simple.kt): швидкість і дія")
    for ((w, h) in listOf(1280 to 720, 1920 to 1080)) {
        val src = ByteArray(w * h * 4); r.nextBytes(src)
        val v = ua.bmpcc.control.ui.Vibrance()
        repeat(5) { v.apply(src.copyOf(), w, h, w * 4, 60) }
        val t0 = System.nanoTime(); val reps = 20
        val fr = ByteArray(src.size)
        repeat(reps) { System.arraycopy(src, 0, fr, 0, src.size); v.apply(fr, w, h, w * 4, 60) }
        println("   ${w}×$h: ${"%.1f".format((System.nanoTime() - t0) / 1e6 / reps)} мс (з копією кадру)")
    }
    run {   // слабкий колір (теплий сірий) і насичений (червоний): що відбувається при +100 і −100
        fun px(r: Int, g: Int, b: Int) = byteArrayOf(b.toByte(), g.toByte(), r.toByte(), -1)
        val v = ua.bmpcc.control.ui.Vibrance()
        for ((name, c) in listOf("слабкий (140,130,120)" to Triple(140, 130, 120), "середній (160,110,90)" to Triple(160, 110, 90), "насичений (220,40,30)" to Triple(220, 40, 30), "сірий (128,128,128)" to Triple(128, 128, 128))) {
            val line = listOf(100, 50, -50, -100).joinToString("  ") { lvl ->
                val a = px(c.first, c.second, c.third).let { b4 -> val big = ByteArray(64 * 64 * 4) { b4[it % 4] }; v.apply(big, 64, 64, 256, lvl); Triple(big[2].toInt() and 255, big[1].toInt() and 255, big[0].toInt() and 255) }
                "$lvl: ${a.first},${a.second},${a.third}"
            }
            println("   $name → $line")
        }
    }
}
