package ua.bmpcc.control.desktop

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import ua.bmpcc.control.ui.AfCtl
import ua.bmpcc.control.ui.AfShape
import ua.bmpcc.control.ui.Face
import ua.bmpcc.control.ui.FacePick
import ua.bmpcc.control.ui.Roi
import ua.bmpcc.control.ui.RoiAnalyzer
import ua.bmpcc.control.ui.s
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.system.exitProcess

// Фокус на обличчя без камери: справжній пошук облич (помічник, Vision) → аналізатор → автофокус на уявному об’єктиві.
// «Людина» — знімок із обличчям, наклеєний на текстуроване тло: їде, відвертається (обличчя закрите), виходить і вертається.
// Це перевірка ланцюга, а не того, як Vision впорається зі справжнім залом.
//   ./gradlew faceSim -Pphoto=/шлях/до/портрета.jpg
private var passed = 0
private var failed = 0
private fun check(name: String, ok: Boolean, info: String = "") {
    if (ok) passed++ else failed++
    println((if (ok) "  ok   " else "  FAIL ") + name + if (info.isEmpty()) "" else "  — $info")
}

private const val W = 960
private const val H = 540
private const val LEVELS = 15

/** Знімок, зменшений до ширини [pw], і його розмиті копії; [face] — де на ньому обличчя (частки знімка). */
private class Person(file: File, val pw: Int, val face: FloatArray) {
    val ph = pw * 9 / 16
    val levels: Array<ByteArray>
    init {
        val img = Image.makeFromEncoded(file.readBytes())
        val bmp = Bitmap().apply { allocPixels(ImageInfo(pw, ph, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)) }
        Canvas(bmp).drawImageRect(img, Rect.makeWH(img.width.toFloat(), img.height.toFloat()), Rect.makeWH(pw.toFloat(), ph.toFloat()), SamplingMode.MITCHELL, null, true)
        val sharp = bmp.readPixels()!!
        levels = Array(LEVELS) { r -> if (r == 0) sharp else blur(sharp, pw, ph, r) }
    }
    /** Центр і висота обличчя в кадрі, коли лівий верхній кут знімка в ([x], [y]). */
    fun faceAt(x: Int, y: Int) = Face((x + (face[0] + face[2] / 2) * pw) / W, (y + (face[1] + face[3] / 2) * ph) / H, face[2] * pw / H, face[3] * ph / H)
}

private fun blur(src: ByteArray, w: Int, h: Int, r: Int): ByteArray {
    val tmp = ByteArray(src.size); val out = ByteArray(src.size); val n = 2 * r + 1
    for (c in 0 until 4) {
        for (y in 0 until h) {
            var s = 0
            for (k in -r..r) s += src[(y * w + k.coerceIn(0, w - 1)) * 4 + c].toInt() and 255
            for (x in 0 until w) {
                tmp[(y * w + x) * 4 + c] = (s / n).toByte()
                s += (src[(y * w + (x + r + 1).coerceAtMost(w - 1)) * 4 + c].toInt() and 255) - (src[(y * w + (x - r).coerceAtLeast(0)) * 4 + c].toInt() and 255)
            }
        }
        for (x in 0 until w) {
            var s = 0
            for (k in -r..r) s += tmp[(k.coerceIn(0, h - 1) * w + x) * 4 + c].toInt() and 255
            for (y in 0 until h) {
                out[(y * w + x) * 4 + c] = (s / n).toByte()
                s += (tmp[((y + r + 1).coerceAtMost(h - 1) * w + x) * 4 + c].toInt() and 255) - (tmp[((y - r).coerceAtLeast(0) * w + x) * 4 + c].toInt() and 255)
            }
        }
    }
    return out
}

/** Де зараз «людина»: кут знімка, чи вона в кадрі й чи відвернулась (обличчя закрите волоссям). */
private data class Pose(val x: Int, val y: Int, val here: Boolean = true, val turned: Boolean = false)
/** Другий чоловік у кадрі: стоїть на місці; його знімок дзеркальний, щоб обличчя виглядало інакше. */
private data class Other(val x: Int, val y: Int)

private class FaceRig(private val person: Person, scene: Scene, offset: Double, helper: CaptureHelper) {
    val an = RoiAnalyzer()
    val finder = HelperFaces { helper }
    val lens = VirtLens(0.0, offset)
    val env = SimEnv(an, lens)
    @Volatile var pose = Pose(240, 135)
    @Volatile var other: Other? = null
    @Volatile var running = true
    private val back = Array(LEVELS) { r ->
        val a = scene.level(r)
        val out = ByteArray(W * H * 4)
        var o = 0
        for (y in 0 until H) for (x in 0 until W) { val c = a[(90 + y) * BW + 160 + x].toInt().coerceIn(0, 255).toByte(); out[o] = c; out[o + 1] = c; out[o + 2] = c; out[o + 3] = -1; o += 4 }
        out
    }
    private val threads = listOf(
        Thread { while (running) { lens.step(5); Thread.sleep(5) } }.apply { isDaemon = true },
        Thread {
            val buf = ByteArray(W * H * 4)
            val r = java.util.Random(3); val grain = ByteArray(1 shl 16) { (r.nextGaussian() * 2.5).toInt().toByte() }      // шум камери: у кожному кадрі свій
            var next = System.nanoTime()
            while (running) {
                render(buf, (abs(lens.posAt(lens.now() - lens.videoLatencyMs)) * 120).toInt().coerceIn(0, LEVELS - 1), pose)
                var g = r.nextInt(); var o = 0
                while (o < buf.size) { val n = grain[g and 0xFFFF]; g += 7; for (c in o..o + 2) buf[c] = ((buf[c].toInt() and 255) + n).coerceIn(0, 255).toByte(); o += 4 }
                an.onFrame(buf, W, H, W * 4)
                next += 33_333_333L
                val wait = (next - System.nanoTime()) / 1_000_000
                if (wait > 0) Thread.sleep(wait) else next = System.nanoTime()
            }
        }.apply { isDaemon = true })

    init { an.finder = finder }
    private fun render(out: ByteArray, level: Int, p: Pose) {
        System.arraycopy(back[level], 0, out, 0, out.size)
        other?.let { o ->                                     // тільки смуга навколо обличчя — щоб двоє вмістилися поруч
            val src = person.levels[level]
            val f = person.face
            val x0 = ((f[0] - 0.6f * f[2]) * person.pw).toInt(); val x1 = ((f[0] + 1.6f * f[2]) * person.pw).toInt()
            for (y in 0 until person.ph) for (x in x0 until x1) {
                val tx = o.x + (x1 - 1 - x); val ty = o.y + y
                if (tx in 0 until W && ty in 0 until H) System.arraycopy(src, (y * person.pw + x) * 4, out, (ty * W + tx) * 4, 4)
            }
        }
        if (!p.here) return
        val src = person.levels[level]
        for (y in 0 until person.ph) {
            val ty = p.y + y
            if (ty < 0 || ty >= H) continue
            val x0 = maxOf(0, -p.x); val x1 = minOf(person.pw, W - p.x)
            if (x1 > x0) System.arraycopy(src, (y * person.pw + x0) * 4, out, (ty * W + p.x + x0) * 4, (x1 - x0) * 4)
        }
        if (p.turned) {                                       // «потилиця»: поверх обличчя — пасмо волосся з того ж знімка
            val f = person.face
            val fx = ((f[0] - 0.15f * f[2]) * person.pw).toInt(); val fy = ((f[1] - 0.1f * f[3]) * person.ph).toInt()
            val fw = (f[2] * 1.3f * person.pw).toInt(); val fh = (f[3] * 1.2f * person.ph).toInt()
            val hx = (0.36f * person.pw).toInt(); val hy = (0.62f * person.ph).toInt()
            for (y in 0 until fh) System.arraycopy(src, ((hy + y % (person.ph - hy - 1)) * person.pw + hx) * 4, out, ((p.y + fy + y) * W + p.x + fx) * 4, fw * 4)
        }
    }
    fun start() { threads.forEach { it.start() } }
    fun stop() { running = false; env.scope.cancel(); finder.close() }
    private fun kotlinx.coroutines.CoroutineScope.cancel() = this.coroutineContext[kotlinx.coroutines.Job]?.cancel()
}

private fun err(st: ua.bmpcc.control.ui.RoiStat, t: Face): Double = (hypot((st.cx - t.cx) * W, (st.cy - t.cy) * H) / (t.h * H)).toDouble()    // у висотах обличчя

private fun logic() {
    println("— Вибір обличчя —")
    val a = Face(0.3f, 0.4f, 0.1f, 0.14f); val b = Face(0.7f, 0.5f, 0.07f, 0.1f); val aspect = 16f / 9f
    check("натиснули на обличчя — воно", FacePick.at(listOf(a, b), 0.31f, 0.42f, aspect) == a)
    check("натиснули поруч — найближче", FacePick.at(listOf(a, b), 0.74f, 0.5f, aspect) == b)
    check("натиснули деінде — нічого", FacePick.at(listOf(a, b), 0.5f, 0.85f, aspect) == null)
    check("те саме обличчя — за місцем і розміром", FacePick.same(listOf(b, a.copy(cx = 0.33f)), 0.3f, 0.4f, 0.14f, aspect, 0.17f)?.cx == 0.33f)
    check("чуже далеко не беремо", FacePick.same(listOf(b), 0.3f, 0.4f, 0.14f, aspect, 0.17f) == null)
}

private fun live(person: Person, helper: CaptureHelper) {
    println("— Справжній пошук (Vision) → аналізатор —")
    val rig = FaceRig(person, Scene(7), 0.0, helper)
    rig.start()
    val t0 = System.currentTimeMillis()
    val seen = waitFor(15_000) { rig.an.lookForFaces(); rig.finder.latest?.list?.isNotEmpty() == true }
    val truth = person.faceAt(240, 135)
    val found = rig.finder.latest?.list ?: emptyList()
    check("рамки: одне обличчя там, де воно є", seen && found.size == 1 && FacePick.at(found, truth.cx, truth.cy, 16f / 9f) != null,
        "за ${System.currentTimeMillis() - t0} мс; ${found.map { "(%.3f, %.3f, h %.3f)".format(it.cx, it.cy, it.h) }}, насправді (%.3f, %.3f, h %.3f)".format(truth.cx, truth.cy, truth.h))
    rig.an.roi = Roi(truth.cx + 0.02f, truth.cy + 0.02f, 0.18f, shape = AfShape.FACE, find = true)
    waitFor(6000) { rig.an.stat?.seq == rig.an.seq }
    val st = rig.an.stat
    check("натискання біля обличчя бере саме його (місце й розмір)", st != null && st.found && err(st, truth) < 0.35 && abs(st.h - truth.h) < truth.h * 0.35,
        st?.let { "зсув %.2f висоти обличчя, висота %.3f".format(err(it, truth), it.h) } ?: "виміру немає")
    rig.an.roi = Roi(0.1f, 0.9f, 0.18f, shape = AfShape.FACE, find = true)
    waitFor(6000) { rig.an.stat?.seq == rig.an.seq }
    check("натискання там, де обличчя немає, — звичайна зона", rig.an.stat?.found == false)

    println("— Стеження: людина ходить —")
    rig.an.roi = Roi(truth.cx, truth.cy, truth.w, truth.h, track = true, shape = AfShape.FACE, mask = FacePick.MASK)
    waitFor(6000) { rig.an.stat?.seq == rig.an.seq }
    val errors = ArrayList<Double>(); var lost = 0; var n = 0
    val start = System.currentTimeMillis()
    while (System.currentTimeMillis() - start < 12_000) {
        val t = (System.currentTimeMillis() - start) / 1000.0
        val p = Pose(240 + (220 * sin(2 * PI * t / 8)).toInt(), 135 + (70 * sin(2 * PI * t / 5)).toInt())
        rig.pose = p
        Thread.sleep(40)
        rig.an.stat?.let { errors += err(it, person.faceAt(p.x, p.y)); n++; if (it.lost) lost++ }
    }
    errors.sort()
    check("12 с ходьби: рамка на обличчі", errors[errors.size * 9 / 10] < 0.6 && lost == 0,
        "відхилення p50 %.2f, p90 %.2f, найбільше %.2f висоти обличчя; «загублено» $lost з $n".format(errors[errors.size / 2], errors[errors.size * 9 / 10], errors.last()))

    println("— Відвернулась —")
    rig.pose = Pose(240, 135); Thread.sleep(1500)
    var lostTurned = 0; var worst = 0.0
    for (k in 0 until 75) {
        val p = Pose(240 + k, 135, turned = true)
        rig.pose = p
        Thread.sleep(40)
        rig.an.stat?.let { if (it.lost) lostTurned++; worst = maxOf(worst, err(it, person.faceAt(p.x, p.y))) }
    }
    check("3 с без обличчя: іде за головою", lostTurned == 0 && worst < 1.0, "найбільше відхилення %.2f висоти обличчя, «загублено» $lostTurned".format(worst))
    rig.pose = Pose(315, 135); Thread.sleep(1500)
    check("повернулась обличчям — рамка знову точна", rig.an.stat?.let { err(it, person.faceAt(315, 135)) < 0.35 && !it.lost } == true)

    println("— Двоє поруч: свій відвернувся —")
    rig.pose = Pose(80, 135); rig.other = Other(560, 150); Thread.sleep(2000)
    val own = person.faceAt(80, 135)
    rig.an.roi = Roi(own.cx, own.cy, own.w, own.h, track = true, shape = AfShape.FACE, mask = FacePick.MASK)
    waitFor(6000) { rig.an.stat?.seq == rig.an.seq }
    Thread.sleep(1000)
    val two = rig.finder.latest?.list?.size ?: 0
    var jumped = 0.0
    rig.pose = Pose(80, 135, turned = true)
    for (k in 0 until 125) { Thread.sleep(40); rig.an.stat?.let { jumped = maxOf(jumped, err(it, own)) } }
    check("видно двох; 5 с відвернувся — фокус не перейшов на сусіда", two == 2 && jumped < 0.6, "облич у кадрі $two, найбільше відхилення %.2f висоти обличчя".format(jumped))
    // свій зовсім зник, а сусід стоїть: чекаємо довше, ніж «одне обличчя — це він», — на сусіда однаково не переходимо
    rig.pose = Pose(80, 135, here = false)
    var away = 0.0
    for (k in 0 until 150) { Thread.sleep(40); rig.an.stat?.let { away = maxOf(away, err(it, own)) } }
    check("свій вийшов, поряд лишився сусід — на сусіда не переходимо", away < 1.0 && rig.an.stat?.lost == true, "відхилення %.2f, загублено %b".format(away, rig.an.stat?.lost))
    rig.pose = Pose(80, 135)
    val again = waitFor(5000) { rig.an.stat?.let { !it.lost && err(it, own) < 0.35 } == true }
    check("свій повернувся — знову на ньому", again, rig.an.stat?.let { "відхилення %.2f".format(err(it, own)) } ?: "")
    rig.other = null; rig.pose = Pose(315, 135); Thread.sleep(500)
    rig.an.roi = Roi(person.faceAt(315, 135).cx, person.faceAt(315, 135).cy, own.w, own.h, track = true, shape = AfShape.FACE, mask = FacePick.MASK)
    Thread.sleep(1500)

    println("— Вийшла з кадру й зайшла з іншого боку —")
    rig.pose = Pose(315, 135, here = false)
    val gone = waitFor(5000) { rig.an.stat?.lost == true }
    check("немає людини — «обличчя загублено»", gone)
    Thread.sleep(2500)
    rig.pose = Pose(20, 200)
    val back = waitFor(5000) { rig.an.stat?.let { !it.lost && err(it, person.faceAt(20, 200)) < 0.35 } == true }
    check("зайшла деінде (єдине обличчя) — знайшли знову", back, rig.an.stat?.let { "відхилення %.2f".format(err(it, person.faceAt(20, 200))) } ?: "")
    rig.stop()
}

/** Дрібне обличчя в кадрі 1080p (людина здалеку) тим самим шляхом, що й у програмі: HelperFaces → помічник. */
private fun far(photo: File, helper: CaptureHelper, box: FloatArray) {
    println("— Людина здалеку: кадр 1920×1080 —")
    val fw = 1920; val fh = 1080
    for (percent in listOf(4.0, 5.0, 8.0)) {
        val pw = (percent / 100 * fh / box[3] * 16 / 9).toInt()
        val small = Person(photo, pw, box)
        val frame = ByteArray(fw * fh * 4) { if (it % 4 == 3) -1 else 90 }
        val px = 1200; val py = 600
        for (y in 0 until small.ph) System.arraycopy(small.levels[0], y * small.pw * 4, frame, ((py + y) * fw + px) * 4, small.pw * 4)
        val cx = (px + (box[0] + box[2] / 2) * small.pw) / fw; val cy = (py + (box[1] + box[3] / 2) * small.ph) / fh
        val finder = HelperFaces { helper }
        var hit: Face? = null
        val t0 = System.currentTimeMillis()
        waitFor(8000) { finder.offer(frame, fw, fh, fw * 4, 0f, 0f, 0f); hit = finder.latest?.list?.let { FacePick.at(it, cx, cy, 16f / 9f) }; hit != null }
        check("обличчя %.0f %% висоти кадру знаходиться".format(percent), hit != null, hit?.let { "за ${System.currentTimeMillis() - t0} мс, висота %.1f %%".format(it.h * 100) } ?: "ні")
        // стежили за ним в іншому кутку кадру, там його вже немає: вийшло й повернулось деінде
        val n = finder.latest?.n ?: 0; val t1 = System.currentTimeMillis(); var again: Face? = null
        waitFor(8000) { finder.offer(frame, fw, fh, fw * 4, 0.2f, 0.25f, (percent / 100).toFloat()); again = finder.latest?.takeIf { it.n > n && !it.forX.isNaN() }?.list?.let { FacePick.at(it, cx, cy, 16f / 9f) }; again != null }
        check("…і коли стежили, а воно з’явилось деінде", again != null, if (again != null) "за ${System.currentTimeMillis() - t1} мс" else "ні")
        finder.close()
    }
}

private fun focus(person: Person, helper: CaptureHelper) {
    println("— Автофокус на обличчі (уявний об’єктив, реальний час) —")
    for (offset in listOf(-0.07, 0.06)) {
        val rig = FaceRig(person, Scene(7), offset, helper)
        rig.pose = Pose(300, 150)
        rig.start()
        val truth = person.faceAt(300, 150)
        waitFor(15_000) { rig.an.lookForFaces(); rig.finder.answers > 2 }
        val ctl = AfCtl(rig.env)
        ctl.changeShape(AfShape.FACE)
        val t0 = System.currentTimeMillis()
        if (System.getProperty("bmpcc.trace") != null) ua.bmpcc.control.ui.afLog = { println("%6.2f с  кільце %+.4f  · %s".format((System.currentTimeMillis() - t0) / 1000.0, rig.lens.current(), it)) }
        ctl.start(truth.cx, truth.cy)
        val done = waitFor(45_000) { rig.an.lookForFaces(); ctl.phase != "search" }
        val sec = (System.currentTimeMillis() - t0) / 1000.0
        val shape = ctl.roi?.shape
        Thread.sleep(1500)
        val left = abs(rig.lens.current()) * 120
        check("зсув %+.2f: сфокусувало на обличчі".format(offset), done && ctl.fail.isEmpty() && left < 1.6 && shape != AfShape.ZONE,
            "%s за %.1f с, залишок розмиття %.1f пікс., фраза: %s".format(ctl.phase + if (ctl.fail.isEmpty()) "" else "/" + ctl.fail, sec, left, rig.env.said.lastOrNull() ?: "—"))
        ctl.cancel(); rig.stop()
    }
    // без обличчя під пальцем: повідомлення й звичайна зона
    val rig = FaceRig(person, Scene(7), 0.05, helper)
    rig.pose = Pose(480, 0)                                  // людина вгорі праворуч, тиснемо нижче середини — там лише тло
    rig.start()
    waitFor(15_000) { rig.an.lookForFaces(); rig.finder.answers > 2 }
    val ctl = AfCtl(rig.env)
    ctl.changeShape(AfShape.FACE)
    ctl.start(0.5f, 0.65f)
    val said = waitFor(40_000) { rig.env.said.contains(s("af_noface")) }
    check("натиснули без обличчя — сфокусували зону й сказали", said && (ctl.roi == null || ctl.roi?.shape == AfShape.ZONE) && abs(rig.lens.current()) * 120 < 1.6,
        "залишок розмиття %.1f пікс., фраза: %s".format(abs(rig.lens.current()) * 120, rig.env.said.lastOrNull() ?: "—"))
    ctl.cancel(); Thread.sleep(1500); rig.stop()
}

fun main() {
    val photo = File(System.getProperty("bmpcc.photo") ?: "")
    val helper = CaptureHelper.get()
    logic()
    if (!photo.isFile || helper == null) println("Потрібні знімок із обличчям (-Pphoto=…) і помічник: решту пропущено.")
    else {
        // де обличчя на знімку (частки знімка: x, y, ширина, висота) — за замовчуванням для портрета, яким перевіряли 08.12.2026
        val box = (System.getProperty("bmpcc.facebox") ?: "0.418,0.232,0.139,0.247").split(',').map { it.toFloat() }.toFloatArray()
        val person = Person(photo, 480, box)
        // -Dbmpcc.part=live|far|focus — лише ця частина (їх можна пускати одночасно)
        fun part(name: String) = (System.getProperty("bmpcc.part") ?: name) == name
        if (part("live")) live(person, helper)
        if (part("far")) far(photo, helper, box)
        if (part("focus")) focus(person, helper)
    }
    println("\n$passed перевірок пройдено, $failed ні")
    exitProcess(if (failed == 0) 0 else 1)
}
