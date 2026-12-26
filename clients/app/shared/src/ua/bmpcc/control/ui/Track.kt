package ua.bmpcc.control.ui

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Стеження за предметом у зоні: де він на новому кадрі й у скільки разів виріс (23.12.2026).
 *
 * Попереднє стеження порівнювало поодинокі пікселі (сума різниць яскравості) і щоразу брало «найкраще» місце. На справжніх
 * кадрах — рейки на стіні, шум ISO — таких «майже найкращих» місць багато: рамка на нерухомій сцені стрибала на 46 пікселів
 * із 720, шаблон усереднював обидва місця й закріплював помилку, а різкість фокуса мірялася то там, то там. Тепер:
 *  • порівнюємо середню яскравість клітин (шум зникає) і форму, а не саму яскравість (кореляція: світло й контраст не заважають);
 *  • предмет, що стоїть, СТОЇТЬ: рамка рушає, лише коли нове місце помітно краще за те, де вона є; з кількох однакових — ближче
 *    до того, куди предмет рухався;
 *  • шаблонів два: перший — із миті захоплення (рамка не «спливає» потроху) і свіжий, що звикає до змін вигляду;
 *  • поки предмет затулено, шаблон не вчиться, рамка чекає на місці й шукає дедалі ширше;
 *  • повертається голова — картинка їде вся, і рамка їде з нею ([follow]: mx, my; на скільки — [SceneShift]). До 24.12.2026 рамка
 *    чекала предмет на старому місці, а він за чверть секунди був уже за межами пошуку.
 * Працює на картинці вікна; координати — пікселі.
 */
internal class Tracker {
    /** Де предмет: центр, масштаб відносно захоплення, схожість 0…1 (менше [LOST] — це не він). */
    class Hit(val x: Int, val y: Int, val scale: Float, val score: Float)

    private class Look(val fine: FloatArray, val rough: FloatArray)      // середня яскравість клітин: дрібна сітка й утричі грубіша

    private var nx = 24; private var ny = 24
    private var cell = 3f                              // розмір клітини, пікселі (без масштабу)
    private var drop = 0f                              // шаблон зсунуто вниз відносно рамки (обличчя: голова з плечима)
    private var first: Look? = null
    private var fresh: Look? = null
    private var weight = FloatArray(0); private var weight3 = FloatArray(0)
    private var body: FloatArray? = null               // обличчя: ваги самих плечей — за ними ведемо, поки людина відвернулась
    var x = 0; private set
    var y = 0; private set
    private var rx = 0f; private var ry = 0f           // частки пікселя, на які картинка поїхала з головою, а рамка ще ні
    private var adrift = 0f                            // голова їхала, поки предмета не видно: на скільки пікселів місце вже непевне
    private var scale = 1f
    private var vx = 0f; private var vy = 0f
    private var stray = 0                              // кадрів поспіль, де перший шаблон уже не схожий, а свіжий — так
    private var usual = 0.95f                          // звична схожість: раптом набагато менша — предмет затулили, а не «став інакшим»
    private var candX = 0; private var candY = 0; private var steady = 0     // непевне місце й скільки кадрів поспіль воно те саме
    var blind = 0; private set                         // кадрів поспіль без предмета
    var plain = false; private set                     // у зоні майже немає візерунка: стежити нема за чим — рамка стоїть
    val ready: Boolean get() = fresh != null

    // Картинка: межі без чорних полів і суми яскравості (будь-який прямокутник — чотири звертання)
    var l = 0; private set
    var t = 0; private set
    var r = 0; private set
    var b = 0; private set
    private var ix0 = 0; private var iy0 = 0; private var iw = 0; private var ih = 0
    private var sums = IntArray(0)

    fun drop() { fresh = null; first = null }

    /** Де саме шукати картинку в кадрі (без чорних полів): [x0, x1), [y0, y1). */
    fun bounds(x0: Int, y0: Int, x1: Int, y1: Int) { l = x0; t = y0; r = x1; b = y1 }

    /**
     * Запам’ятати вигляд предмета: шаблон [w]×[h] із центром [cx],[cy], зсунутий униз на [down]. [mask] — які клітини РАМКИ є
     * предметом (сітка [ObjectFinder.MASK]); [frame] — ширина й висота рамки в частках шаблону. [person] — шаблон обличчя: голова з
     * плечима; саме обличчя міняється (відвернувся, говорить), а обриси голови й плечей лишаються, тож важать усі вони.
     */
    fun grab(px: ByteArray, rb: Int, cx: Int, cy: Int, w: Float, h: Float, down: Float = 0f, mask: BooleanArray? = null, frame: FloatArray = floatArrayOf(1f, 1f), person: Boolean = false) {
        cell = max(2f, max(w, h) / 36f)
        nx = ((w / cell / 3).roundToInt() * 3).coerceIn(12, 39); ny = ((h / cell / 3).roundToInt() * 3).coerceIn(12, 39); drop = down
        // середина важить більше за краї: по краях зони здебільшого тло. Предмет обведено — важить лише він
        weight = FloatArray(nx * ny) { i -> val u = (i % nx + 0.5f) / nx * 2 - 1; val v = (i / nx + 0.5f) / ny * 2 - 1
            if (mask != null) { val m = ObjectFinder.MASK; val mu = ((u / frame[0] + 1) / 2 * m).toInt(); val mv = ((v / frame[1] + 1) / 2 * m).toInt()
                if (mu in 0 until m && mv in 0 until m && mask[mv * m + mu]) 1f else 0.12f }
            else if (person) { if (abs(u) > 0.62f && v < 0.15f) 0.25f else 1f }                  // стіна обабіч голови — майже не важить
            else max(0.15f, 1 - 0.85f * (u * u + v * v).coerceAtMost(1f)) }
        weight3 = coarse(weight)
        // нижче підборіддя: рамка обличчя з запасом на п’яту частину
        body = if (person) (frame[1] * 0.6f - down / (h / 2)).let { chin -> FloatArray(nx * ny) { i -> if ((i / nx + 0.5f) / ny * 2 - 1 > chin) 1f else 0f } }.takeIf { w0 -> w0.count { it > 0f } >= nx * 4 } else null
        x = cx; y = cy; rx = 0f; ry = 0f; adrift = 0f; row = 0; scale = 1f; vx = 0f; vy = 0f; blind = 0; stray = 0; usual = 0.95f; steady = 0
        window(px, rb, x, y, 1f, 0)
        val look = look(x, y, 1f); first = look; fresh = Look(look.fine.copyOf(), look.rough.copyOf())
        var s = 0f; var ss = 0f; var n = 0f; for (i in look.fine.indices) { val v = look.fine[i]; if (v.isNaN()) continue; val k = weight[i]; s += v * k; ss += v * v * k; n += k }
        plain = n <= 0 || sqrt(max(0f, ss / n - s / n * (s / n))) < PLAIN
    }

    /** Рамку поправили (пошук облич): далі ведемо звідси. */
    fun put(cx: Int, cy: Int) { x = cx; y = cy; rx = 0f; ry = 0f }

    /**
     * Знайти предмет на новому кадрі. [mx], [my] — на скільки пікселів картинка на цьому місці поїхала, бо повернулась голова; [doubt] —
     * на скільки цьому можна помилятися (0 — голова стоїть); [seen] — зсув виміряно по самій картинці, а не лише за командами.
     */
    fun follow(px: ByteArray, rb: Int, h: Int, sizes: Boolean, mx: Float = 0f, my: Float = 0f, doubt: Float = 0f, seen: Boolean = false): Hit {
        val a = first; val f = fresh
        if (a == null || f == null) return Hit(x, y, scale, 0f)
        // Місце переносимо разом із картинкою, а далі все так, як із нерухомою камерою: vx, vy — власний хід предмета
        rx += mx; ry += my
        run { val i = rx.roundToInt(); val j = ry.roundToInt(); x += i; y += j; rx -= i; ry -= j }
        if (plain) return Hit(x, y, scale, 1f)
        // Швидкий поворот змазує картинку: предмет там, де й має бути, але схожий менше. Вчитися чи міряти розмір на таких кадрах не варто
        val haste = hypot(mx, my) / h; val smear = haste > 0.008f
        val low = if (seen) LOST - 0.12f * min(1f, haste / 0.02f) else LOST
        adrift = if (blind == 0) 0f else min(h * 0.25f, adrift + (if (seen) 0.03f else 0.2f) * hypot(mx, my))
        // Де чекати: за швидкістю; затулили — шукаємо дедалі ширше
        val base = max(16f, h * 0.065f)
        val reach = if (blind == 0) max(base, 1.6f * hypot(vx, vy)) + doubt else min(h * 0.45f, min(h * 0.33f, base * (1 + blind * 0.12f)) + 3 * doubt + adrift)
        val gx = (x + if (blind == 0) vx else 0f).roundToInt(); val gy = (y + if (blind == 0) vy else 0f).roundToInt()
        window(px, rb, gx, gy, scale, reach.roundToInt() + 6)

        // 1. Грубо: сітка втричі рідша, крок — пів клітини; тримаємо три кращі місця, рознесені одне від одного
        val step = maxOf(2, (cell * scale * 0.75f).roundToInt(), min((cell * scale * 2.2f).toInt(), (reach / 40).roundToInt())); val n = (reach / step).toInt()      // шукати далеко — рідшою сіткою: кадр не має чекати
        val top = Array(3) { floatArrayOf(-2f, 0f, 0f) }
        prepare(scale, true)
        for (j in -n..n) for (i in -n..n) {
            val sx = gx + i * step; val sy = gy + j * step
            note(top, match(f.rough, weight3, sx, sy, nx / 3, ny / 3) - leash(sx - gx, sy - gy, reach), sx, sy, 2 * step, 2 * step)
        }
        // 2. Точно: дрібна сітка навколо кожного з них — і там, де предмет був і де його чекаємо (на однакових рейках чи тканині
        // грубих «кращих» багато, і справжнє місце могло до трійки не потрапити)
        prepare(scale, false)
        var bx = x; var by = y; var best = match(f.fine, weight, x, y, nx, ny); val stay = best
        var lead = best - leash(x - gx, y - gy, reach)
        for (q in top + floatArrayOf(0f, x.toFloat(), y.toFloat()) + (if (gx != x || gy != y) arrayOf(floatArrayOf(0f, gx.toFloat(), gy.toFloat())) else emptyArray())) {
            if (q[0] < -1) continue
            val s = climb(f.fine, weight, q[1].toInt(), q[2].toInt(), step / 2); val z = s - leash(atX - gx, atY - gy, reach)
            if (z > lead) { lead = z; best = s; bx = atX; by = atY }
        }
        // 3. За першим шаблоном — щоб рамка не «спливала» разом зі свіжим
        val old = match(a.fine, weight, bx, by, nx, ny); var anchor = old
        if (old > SURE) { var ax = bx; var ay = by; for (k in 0 until 3) { var moved = false; val ox = ax; val oy = ay
                for (v in -1..1) for (u in -1..1) { val s = match(a.fine, weight, ox + u, oy + v, nx, ny); if (s > anchor) { anchor = s; ax = ox + u; ay = oy + v; moved = true } }
                if (!moved) break }
            if (abs(ax - bx) + abs(ay - by) > 0) { val s = match(f.fine, weight, ax, ay, nx, ny); if (s > best - 0.03f) { bx = ax; by = ay; best = s } } }
        // Обличчя раптом стало іншим (відвернувся, закрив рукою), а плечі ті самі — це він: ведемо за плечима, а новий вигляд
        // запам’ятовуємо швидко
        var turned = false
        val bw = body
        if (bw != null && best < usual - DROP / 2) {
            var tx = 0; var ty = 0; var top1 = -1f
            for (q in arrayOf(intArrayOf(x, y), intArrayOf(gx, gy), intArrayOf(bx, by))) {
                if (hypot((q[0] - gx).toFloat(), (q[1] - gy).toFloat()) > base + doubt) continue
                val s = climb(f.fine, bw, q[0], q[1], step / 2)
                if (s > top1) { top1 = s; tx = atX; ty = atY }
            }
            if (top1 >= BODY && hypot((tx - gx).toFloat(), (ty - gy).toFloat()) <= base + doubt) { turned = true; bx = tx; by = ty; best = max(best, top1) }
        }
        // 4. Стоїть чи їде: з місця рушаємо, лише коли нове помітно краще
        val jump = hypot((bx - x).toFloat(), (by - y).toFloat())
        if (jump > 0 && stay > LOST && !turned) {
            val need = if (jump < 1.5f) 0.012f else min(0.02f, 0.3f * (1 - stay) + 0.004f)
            if (best - stay < need) { bx = x; by = y; best = stay }
        }
        // Голова їде, а вздовж балки, складки чи перил усе однакове, і рамка помалу сповзала б: по кожній осі рушаємо, лише коли це щось дає
        if (doubt > 0f && bx != x && by != y && !turned) {
            val sx = match(f.fine, weight, bx, y, nx, ny); val sy = match(f.fine, weight, x, by, nx, ny); val s = max(sx, sy)
            if (s > LOST && best - s < min(0.02f, 0.3f * (1 - s) + 0.004f)) { if (sx >= sy) by = y else bx = x; best = s }
        }
        // Схожість раптом упала — предмет затулили: чекаємо на місці. Стрибнути (він повернувся чи смикнувся) можна лише до майже
        // такого самого збігу, як завжди, а не до схожого візерунка. Непевне місце поруч кілька кадрів те саме — це він, лише
        // став інакшим
        val v = hypot(vx, vy)
        val leap = jump > h * 0.011f + 1.5f * v + doubt || blind > 0 && jump > 4 + doubt
        // саме там, де його чекали: він, хоч і став інакшим (відвернувся, змазався) — рамка нікуди не стрибає
        val here = blind == 0 && hypot((bx - x - vx), (by - y - vy)) <= h * 0.004f + 0.3f * v + 0.7f * doubt
        var sure = turned || here && best >= low || best >= LOST && (best >= usual - (if (leap) DROP / 2 else DROP))
        if (!sure) {
            steady = if (best >= LOST && jump <= base + doubt && abs(bx - candX) + abs(by - candY) <= 3) steady + 1 else 0
            candX = bx; candY = by
            if (steady >= STEADY) { sure = true; usual = best }
        }
        if (!sure) {
            blind++; vx *= 0.5f; vy *= 0.5f; if (blind > 3) { vx = 0f; vy = 0f }
            if (blind > HUNT && doubt == 0f && body == null) hunt(px, rb, a, f)?.let { return it } else row = 0
            return Hit(x, y, scale, min(best, LOST - 0.01f))
        }
        steady = 0; row = 0; if (!smear) usual += (best - usual) * 0.05f

        // 5. Розмір: трохи більший чи менший — лише коли збіг помітно кращий, інакше рамка «дихала» б від шуму
        if (sizes && !smear) {
            var gain = best + SIZE_GAIN; var ns = scale; var mx = bx; var my = by
            for (k in floatArrayOf(1 / SIZE_STEP, SIZE_STEP)) {
                val s2 = (scale * k).coerceIn(MIN_SCALE, MAX_SCALE); if (s2 == scale) continue
                prepare(s2, false)
                for (v in -1..1) for (u in -1..1) { val s = max(match(f.fine, weight, bx + u * 2, by + v * 2, nx, ny), if (anchor > SURE) match(a.fine, weight, bx + u * 2, by + v * 2, nx, ny) - (anchor - best).coerceAtLeast(0f) else -1f); if (s > gain) { gain = s; ns = s2; mx = bx + u * 2; my = by + v * 2 } }
            }
            if (ns != scale) { scale = ns; bx = mx; by = my; best = gain }
        }
        val back = blind > 0; blind = 0
        if (back) { vx = 0f; vy = 0f } else { vx += (bx - x - vx) * 0.6f; vy += (by - y - vy) * 0.6f; if (abs(vx) < 0.3f) vx = 0f; if (abs(vy) < 0.3f) vy = 0f }
        if (bx != x || by != y) { rx = 0f; ry = 0f }
        x = bx; y = by
        if (turned) teach(f, 0.25f) else if (!smear) learn(best, anchor)
        return Hit(x, y, scale, max(best, LOST))
    }

    /** Три кращі місця, рознесені щонайменше на [far]×[fay]. */
    private fun note(top: Array<FloatArray>, s: Float, sx: Int, sy: Int, far: Int, fay: Int) {
        if (s <= top[2][0]) return
        val near = top.firstOrNull { it[0] > -2 && abs(it[1] - sx) <= far && abs(it[2] - sy) <= fay }
        if (near != null) { if (s > near[0]) { near[0] = s; near[1] = sx.toFloat(); near[2] = sy.toFloat() } } else { top[2][0] = s; top[2][1] = sx.toFloat(); top[2][2] = sy.toFloat() }
        top.sortByDescending { it[0] }
    }

    private var atX = 0; private var atY = 0
    /** Піднятися від [x0],[y0] до найкращого збігу: вісім сусідів, крок меншає. Місце — [atX],[atY]. */
    private fun climb(look: FloatArray, w: FloatArray, x0: Int, y0: Int, d0: Int): Float {
        var cx = x0; var cy = y0; var s = match(look, w, cx, cy, nx, ny); var d = max(1, d0)
        while (true) {
            var moved = false; val ox = cx; val oy = cy
            for (v in -1..1) for (u in -1..1) { if (u == 0 && v == 0) continue; val k = match(look, w, ox + u * d, oy + v * d, nx, ny); if (k > s) { s = k; cx = ox + u * d; cy = oy + v * d; moved = true } }
            if (!moved) { if (d == 1) break; d = max(1, d / 2) }
        }
        atX = cx; atY = cy; return s
    }

    // Загубили надовго, а голова стоїть: предмет міг з’явитися деінде. Кадр проходимо частинами, щоб не затримати картинку, і беремо місце,
    // лише коли воно точно схоже на предмет, а другого такого в кадрі немає. Людей тут не шукаємо: їх знаходить пошук облич
    private var row = 0; private val seen = Array(3) { FloatArray(3) }
    private fun hunt(px: ByteArray, rb: Int, a: Look, f: Look): Hit? {
        val hw = (nx * cell * scale / 2).roundToInt(); val hh = (ny * cell * scale / 2).roundToInt(); val mx = nx / 3; val my = ny / 3
        val step = max(3, (cell * scale * 1.2f).roundToInt()); val cols = (r - l) / step + 1; val rows = (b - t) / step + 1
        if (row == 0) seen.forEach { it[0] = -2f }
        val end = min(rows, row + max(1, HUNT_CELLS / (cols * mx * my)))
        sum(px, rb, l, t + row * step - hh * 6 / 5 - 4, r, t + (end - 1) * step + hh * 6 / 5 + 4)
        prepare(scale, true)
        for (j in row until end) for (i in 0 until cols) note(seen, match(f.rough, weight3, l + i * step, t + j * step, mx, my), l + i * step, t + j * step, hw * 2 / 3, hh * 2 / 3)
        row = end; if (row < rows) return null
        row = 0
        var best = -1f; var next = -1f; var bx = 0; var by = 0; var old = -1f
        for (q in seen) {
            if (q[0] < 0.3f) continue
            window(px, rb, q[1].toInt(), q[2].toInt(), scale, step * 2 + 6); prepare(scale, false)
            val s = climb(f.fine, weight, q[1].toInt(), q[2].toInt(), step / 2)
            if (best > 0 && abs(atX - bx) < hw / 2 && abs(atY - by) < hh / 2) continue          // те саме місце
            if (s > best) { next = best; best = s; bx = atX; by = atY; old = match(a.fine, weight, bx, by, nx, ny) } else next = max(next, s)
        }
        if (best < max(HUNT_SURE, usual - DROP / 2) || best - next < HUNT_ALONE || old < LOST) return null
        x = bx; y = by; rx = 0f; ry = 0f; vx = 0f; vy = 0f; blind = 0; steady = 0
        return Hit(x, y, scale, best)
    }

    /** Свіжий шаблон звикає до змін вигляду, лише коли предмет упізнано впевнено; перший замінюємо, коли він давно вже не схожий. */
    private fun learn(score: Float, anchor: Float) {
        val f = fresh ?: return
        val k = if (score < usual - 0.06f) return else if (score > 0.93f) 0.08f else if (score > 0.8f) 0.03f else return
        teach(f, k)
        if (anchor < SURE && score > 0.9f) { if (++stray > 60) { first = Look(f.fine.copyOf(), f.rough.copyOf()); stray = 0 } } else stray = 0
    }

    /** Додати до свіжого шаблону частку [k] того, що видно зараз. */
    private fun teach(f: Look, k: Float) {
        val c = look(x, y, scale)
        for (i in f.fine.indices) if (!c.fine[i].isNaN()) f.fine[i] = if (f.fine[i].isNaN()) c.fine[i] else f.fine[i] + (c.fine[i] - f.fine[i]) * k
        for (i in f.rough.indices) if (!c.rough[i].isNaN()) f.rough[i] = if (f.rough[i].isNaN()) c.rough[i] else f.rough[i] + (c.rough[i] - f.rough[i]) * k
    }

    private fun leash(dx: Int, dy: Int, reach: Float) = 0.1f * min(1f, (dx * dx + dy * dy) / (reach * reach))

    // ---- картинка
    /** Суми яскравості навколо [cx],[cy]: шаблон масштабу [s] із запасом [pad]. */
    private fun window(px: ByteArray, rb: Int, cx: Int, cy: Int, s: Float, pad: Int) {
        val hw = (nx * cell * s * 0.56f).roundToInt() + pad + 4; val hh = (ny * cell * s * 0.56f).roundToInt() + pad + 4; val oy = (drop * s).roundToInt()
        sum(px, rb, cx - hw, cy + oy - hh, cx + hw, cy + oy + hh)
    }
    private fun sum(px: ByteArray, rb: Int, x0: Int, y0: Int, x1: Int, y1: Int) {
        ix0 = x0.coerceIn(l, r - 1); iy0 = y0.coerceIn(t, b - 1)
        iw = x1.coerceIn(ix0 + 1, r) - ix0; ih = y1.coerceIn(iy0 + 1, b) - iy0
        val row = iw + 1; if (sums.size < row * (ih + 1)) sums = IntArray(row * (ih + 1) * 5 / 4)
        java.util.Arrays.fill(sums, 0, row, 0)
        for (j in 0 until ih) {
            var o = (iy0 + j) * rb + ix0 * 4; var acc = 0; var i = (j + 1) * row; sums[i++] = 0
            for (k in 0 until iw) { acc += ((px[o + 2].toInt() and 255) * 77 + (px[o + 1].toInt() and 255) * 150 + (px[o].toInt() and 255) * 29) shr 8; o += 4; sums[i] = sums[i - row] + acc; i++ }
        }
    }

    // межі клітин відносно центра для поточного масштабу
    private var ex = IntArray(41); private var ey = IntArray(41)
    private fun prepare(s: Float, rough: Boolean) {
        val k = if (rough) 3 else 1; val mx = nx / k; val my = ny / k; val c = cell * s * k
        for (i in 0..mx) ex[i] = ((i - mx / 2f) * c).roundToInt()
        for (j in 0..my) ey[j] = ((j - my / 2f) * c + drop * s).roundToInt()
    }

    private fun look(cx: Int, cy: Int, s: Float): Look { prepare(s, false); val g = cells(cx, cy, nx, ny); prepare(s, true); val c = cells(cx, cy, nx / 3, ny / 3); prepare(s, false); return Look(g, c) }
    private fun cells(cx: Int, cy: Int, mx: Int, my: Int) = FloatArray(mx * my) { i ->
        val u = i % mx; val v = i / mx; val x0 = max(cx + ex[u] - ix0, 0); val x1 = min(cx + ex[u + 1] - ix0, iw); val y0 = max(cy + ey[v] - iy0, 0); val y1 = min(cy + ey[v + 1] - iy0, ih)
        if (x1 <= x0 || y1 <= y0) Float.NaN else { val row = iw + 1; (sums[y1 * row + x1] - sums[y0 * row + x1] - sums[y1 * row + x0] + sums[y0 * row + x0]).toFloat() / ((x1 - x0) * (y1 - y0)) } }
    private fun coarse(w: FloatArray) = FloatArray(nx / 3 * (ny / 3)) { i -> val u = i % (nx / 3); val v = i / (nx / 3); var s = 0f; for (q in 0..2) for (p in 0..2) s += w[(v * 3 + q) * nx + u * 3 + p]; s / 9 }

    /** Схожість шаблону [look] і картинки з центром [cx],[cy] (−1…1): кореляція з вагами по клітинах, які є в кадрі. */
    private fun match(look: FloatArray, w: FloatArray, cx: Int, cy: Int, mx: Int, my: Int): Float {
        val row = iw + 1; var n = 0f; var all = 0f; var st = 0f; var stt = 0f; var sv = 0f; var svv = 0f; var stv = 0f
        for (j in 0 until my) {
            val y0 = max(cy + ey[j] - iy0, 0); val y1 = min(cy + ey[j + 1] - iy0, ih); val out = y1 <= y0; var i = j * mx
            for (q in 0 until mx) {
                val k = w[i]; val tv = look[i]; i++; all += k
                if (out || tv.isNaN()) continue
                val x0 = max(cx + ex[q] - ix0, 0); val x1 = min(cx + ex[q + 1] - ix0, iw); if (x1 <= x0) continue
                val v = (sums[y1 * row + x1] - sums[y0 * row + x1] - sums[y1 * row + x0] + sums[y0 * row + x0]).toFloat() / ((x1 - x0) * (y1 - y0))
                n += k; st += k * tv; stt += k * tv * tv; sv += k * v; svv += k * v * v; stv += k * tv * v
            }
        }
        if (n < all * 0.35f) return -1f                 // предмет майже весь поза кадром
        val vt = max(0f, stt / n - st / n * (st / n)); val vv = max(0f, svv / n - sv / n * (sv / n))
        return ((stv / n - st / n * (sv / n)) / sqrt((vt + FLOOR) * (vv + FLOOR))) * (0.9f + 0.1f * n / all)
    }

    companion object {
        const val LOST = 0.55f                         // менша схожість — предмета тут немає
        const val SURE = 0.78f
        private const val BODY = 0.8f                  // плечі такі самі — це він, хоч обличчя й не видно
        private const val DROP = 0.2f                  // на стільки схожість має впасти проти звичної, щоб вважати предмет затуленим
        private const val STEADY = 10
        private const val FLOOR = 1.5f                 // залишок шуму в середній яскравості клітини (дисперсія)
        private const val PLAIN = 2.2f                 // розмах яскравості в зоні менший — стежити нема за чим
        private const val HUNT = 15                    // стільки кадрів не видно — шукаємо по всьому кадру
        private const val HUNT_CELLS = 900_000         // стільки клітин перевіряємо за кадр (~6 мс)
        private const val HUNT_SURE = 0.72f
        private const val HUNT_ALONE = 0.05f           // на стільки друге схоже місце має бути гіршим
        private const val SIZE_STEP = 1.025f
        private const val SIZE_GAIN = 0.004f
        private const val MIN_SCALE = 0.5f
        private const val MAX_SCALE = 2.4f
    }
}
