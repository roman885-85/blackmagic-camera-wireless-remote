package ua.bmpcc.control.ui

import ua.bmpcc.control.core.Sharp
import ua.bmpcc.control.core.Turn
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Що захоплювати для фокуса (08.12.2026): точку — маленьку мітку; об’єкт — рамку знаходить програма; обличчя — система шукає
 *  обличчя в кадрі (Faces.kt; лише Mac); зону — прямокутник вибраного розміру. */
enum class AfShape(val id: String) {
    POINT("point"), OBJECT("object"), FACE("face"), ZONE("zone");
    companion object { fun of(id: String?): AfShape = entries.firstOrNull { it.id == id } ?: ZONE }
}

/**
 * Зона кадру, яку обрали для фокусування (06.12.2026; режими й розміри — 08.12.2026): центр — у частках кадру, [w] і [h] —
 * у частках ВИСОТИ кадру (квадрат: w == h). [find] — спершу обвести предмет навколо центра (ObjectFind.kt), а для обличчя —
 * взяти те, що під центром (Faces.kt).
 * [track] — стежити за предметом у зоні (шаблон із кадру, пошук поруч), щоб зона їхала разом із ним.
 * [mask] — для «об’єкта»: які клітини рамки є самим предметом із контуром (ObjectFind.kt); різкість міряють лише по них.
 */
data class Roi(val cx: Float, val cy: Float, val w: Float = AF_ZONE, val h: Float = w, val track: Boolean = false,
               val shape: AfShape = AfShape.ZONE, val find: Boolean = false, val mask: BooleanArray? = null)

/**
 * Що аналізатор побачив на останньому кадрі: різкість зони, де зона зараз і якого розміру (стеження) і наскільки схоже на
 * захоплене ([match], 0…1).
 * [size] — наскільки великим предмет видно (обличчя — висота, решта — у скільки разів виріс від початку): росте — наближається.
 * [seq] — номер завдання ([RoiAnalyzer.seq]); [found] — false: предмет не вирізнявся на тлі, взято звичайну зону.
 * [at] — коли кадр прийшов до програми (System.nanoTime): стеженню головою треба знати, про яку мить ідеться.
 * [plain] — у зоні майже немає візерунка (темно, гладка стіна): рамка тримається місця в залі, але куди подінеться сам предмет, не видно.
 * [sure] — коли востаннє напевно бачили саме його (System.nanoTime), а не лише вважали, що він там: обличчя знайшли, шаблон добре збігся.
 */
data class RoiStat(val frame: Long, val sharp: Double, val cx: Float, val cy: Float, val match: Double, val lost: Boolean,
                   val w: Float = AF_ZONE, val h: Float = AF_ZONE, val seq: Int = 0, val found: Boolean = true, val mask: BooleanArray? = null, val size: Float = 1f,
                   val at: Long = 0L, val plain: Boolean = false, val sure: Long = 0L)

/**
 * Вимірювання різкості вибраної зони живого відео й (за потреби) стеження за предметом у ній. Викликається з потоку, що приймає
 * кадри, лише коли зону задано, тож без автофокуса нічого не коштує.
 *
 * Стеження й пошук предмета працюють на картинці вікна ([onFrame]; вона вже без шуму), а різкість — на сирій яскравості самої
 * зони в повному розмірі ([onLuma]; помічник захоплення присилає її за проханням [zoneWanted]): шумодав і зменшення картинки
 * різкість не змінюють. Немає таких вирізок (стенди, запасний шлях) — беремо яскравість із картинки. Сама оцінка — Sharpness.kt.
 * Стеження — за шаблоном із миті захоплення (Track.kt). Шаблон не менший за [MIN_TPL] висоти кадру: у «точки» навколо неї має
 * бути за що триматися. Він приміряється ще й трохи більшим і меншим: у режимі «об’єкт» рамка росте, коли предмет наближається,
 * і меншає, коли віддаляється.
 * Для обличчя ([AfShape.FACE]) місце й розмір задає пошук облич ([finder]); між його відповідями (і коли людина відвернулась)
 * працює те саме стеження за шаблоном.
 * [sharp] — чи міряти різкість: стеженню головою (HeadFollow.kt) потрібне лише місце предмета.
 * [guide] — предмет уже веде інший аналізатор (того, кого веде голова): місце й розмір беремо в нього, тут лише різкість.
 */
class RoiAnalyzer(private val sharp: Boolean = true) {
    private class Task(val roi: Roi?, val seq: Int)
    @Volatile private var task = Task(null, 0)
    var roi: Roi?
        get() = task.roi
        set(v) { synchronized(this) { task = Task(v, task.seq + 1) } }
    /** Номер завдання: росте з кожною новою зоною; виміри в [stat] з тим самим номером — уже про неї. */
    val seq: Int get() = task.seq
    @Volatile var stat: RoiStat? = null; private set
    /** Чий предмет міряти (задають разом із [roi]); null — стежимо самі. Кадр спершу має побачити він, а тоді цей аналізатор. */
    @Volatile var guide: RoiAnalyzer? = null

    /** Пошук облич цієї системи; null — не вміє. Кадри йому йдуть, лише поки обличчя комусь потрібні. */
    @Volatile var finder: FaceFinder? = null
    @Volatile private var lookUntil = 0L
    /** Екран показує рамки облич (режим «обличчя»): поки це викликають, кадри віддаються на пошук. */
    fun lookForFaces() { lookUntil = System.nanoTime() + LOOK_NS }
    /** Зараз шукаємо обличчя: кадрам потрібно більше пікселів, ніж просить маленьке вікно (далека людина — 3–5 % висоти). */
    val seeksFaces: Boolean get() = finder != null && (guide == null && task.roi?.shape == AfShape.FACE || System.nanoTime() < lookUntil)

    private var face = false                          // це завдання — обличчя (а не звичайна зона)
    private var searching = false                     // чекаємо, яке обличчя під точкою натискання
    private var seen = 0L                             // номер останнього опрацьованого пошуку
    private var faceAt = 0L                           // коли своє обличчя востаннє знайдено
    private var faceSeen = 0L                         // коли прийшов кадр, на якому пошук його побачив (відповідь запізнюється)
    private var sureAt = 0L                           // коли прийшов кадр, на якому шаблон востаннє добре збігся: це точно він
    private var others: List<Pair<Face, Long>> = emptyList()      // кого бачили поряд зі своїм (і коли): це точно інші люди
    private var since = 0L                            // коли почали чекати перше
    private var stubborn = 0                          // пошуків поспіль, що бачили обличчя, а старий шаблон його не впізнавав
    private var regrab = false                        // пошук поправив місце — шаблон варто взяти заново
    // Чи шаблон справді з нього: старий його добре впізнав або пошук, відколи шаблон узято, бачив обличчя саме там. Рамка могла з’їхати
    // на стіну й «упізнавати» вже її: людину поряд видно, а голова з фокусом чекають біля порожнього місця (зала, 100 мм, 25.12.2026)
    private var proven = true; private var grabAt = 0L

    private var applied = 0
    private var cx = 0.5f
    private var cy = 0.5f
    private var bw = AF_ZONE                          // розмір зони (частки висоти кадру) без масштабу
    private var bh = AF_ZONE
    private var scale = 1f                            // наскільки предмет виріс чи зменшився від початку стеження («об’єкт»)
    private var found = true
    private var mask: BooleanArray? = null            // «об’єкт»: де в рамці сам предмет
    /** (Коли прийшов попередній кадр і цей) → поворот голови між ними; null — голова стояла. Повертається вона — їде вся картинка. */
    @Volatile var turn: ((Long, Long) -> Turn?)? = null
    /** Коли прийшов останній кадр, з якого видно, що голова їде, куди їй кажуть (System.nanoTime): міст може й мовчати — загубились лише його відповіді. */
    @Volatile var obeyed = 0L; private set
    private class Went(val at: Long, val pan: Float, val tilt: Float, val x: Float, val y: Float)
    private val went = ArrayDeque<Went>()             // останні пів секунди: на скільки голова мала повернутись і на скільки повернулась сцена, °
    private var wasAt = 0L                            // коли прийшов попередній кадр цього завдання
    private val scene = SceneShift()
    internal var sceneLog: ((String) -> Unit)? get() = scene.log; set(v) { scene.log = v }
    private var hopX = 0f; private var hopY = 0f      // на скільки поїхала сцена на цьому кадрі, частки кадру
    private var swift = false; private var dash = 0   // голова мчить і картинка змазана; скільки таких кадрів поспіль предмета не впізнати
    private var frameNo = 0L                          // скільки разів виміряно різкість
    private var frame = 0L                            // скільки кадрів вікна оброблено
    private val tracker = Tracker()                   // де предмет на новому кадрі (Track.kt)
    private var tplW = 0; private var tplH = 0        // розмір картинки, з якої взято шаблон
    private var base = 1f                             // масштаб предмета в мить, коли взято шаблон
    private var placed = false                        // рамку поправив пошук облич — стеженню вести звідти
    private var bad = 0                               // кадрів поспіль, де предмета не знайдено
    private val ring = arrayOfNulls<Sharp>(RING)
    private val ringNo = LongArray(RING)
    private val ringAt = LongArray(RING)              // коли прийшов цей кадр (System.nanoTime)
    private var ringN = 0
    private var sizable = false                       // рамка росте разом із предметом («об’єкт»); інакше росте лише шаблон

    /** Яку частину кадру (x0, y0, x1, y1 — частки) присилати сирою яскравістю; null — більше не треба. */
    @Volatile var zoneWanted: ((FloatArray?) -> Unit)? = null
    private var asked: FloatArray? = null
    private var lumaAt = 0L                           // коли востаннє прийшла сира яскравість
    private var last: Patch? = null
    /** Яку частину часу між кадрами відкритий затвор камери: 1/30 на 30 к/с — увесь, 1/60 — половину. Від цього рух змазує вдвічі менше. */
    @Volatile var open = 1f
    private var vx = 0f; private var vy = 0f          // хід предмета за кадр (частки кадру)

    /** Номер останнього оціненого кадру. */
    val frames: Long get() = synchronized(this) { frameNo }

    /**
     * Різкість (медіана) кадрів, що прийшли ПІСЛЯ кадру [since]: потрібно щонайменше [n] таких кадрів, інакше null.
     * Так AF міряє тільки те, що відбулося після повороту кільця фокуса.
     */
    fun collect(since: Long, n: Int): Sharp? = gather(n, RING) { ringNo[it] > since }

    /**
     * Те саме за останніми [most] кадрами, що прийшли не пізніше за [until] (System.nanoTime), і лише коли останній з них новіший за
     * кадр [since]: предмет сховався — далі в рамці вже стіна, і судити з неї, чи він різкий, не можна.
     */
    fun upTo(until: Long, since: Long, n: Int, most: Int): Sharp? = gather(n, most) { ringAt[it] <= until }?.takeIf { it.last > since }

    private fun gather(n: Int, most: Int, fits: (Int) -> Boolean): Sharp? = synchronized(this) {
        val v = ArrayList<Sharp>(RING); var t0 = 0L; var t1 = 0L; var no = 0L
        for (k in 0 until minOf(ringN, RING)) {
            val i = ((ringN - 1 - k) % RING + RING) % RING; if (!fits(i) || v.size >= most) continue
            if (v.isEmpty()) { t1 = ringAt[i]; no = ringNo[i] }; t0 = ringAt[i]; v += ring[i]!!
        }
        if (v.size < n) return null
        // Рух змазує деталі не гірше за розфокус: якщо нерухомих кадрів досить — міряємо лише за ними
        val calm = v.filter { it.still }; val u = if (calm.size >= n) calm else v
        fun mid(f: (Sharp) -> Double) = u.map(f).sorted()[u.size / 2]
        Sharp(mid { it.m }, mid { it.e }, mid { it.r }, calm.size >= n, mid { it.smear1 }, mid { it.smear4 }, t0 / 1_000_000L, t1 / 1_000_000L, no)
    }

    /** Сира яскравість зони (повідомлення 'L' помічника); [buf] більше ніхто не міняє. */
    fun onLuma(buf: ByteArray, off: Int, w: Int, h: Int, x0: Int, y0: Int, step: Int, srcW: Int, srcH: Int, no: Long) {
        lumaAt = System.nanoTime()
        measure(Patch(buf, off, w, h, x0, y0, step, srcW, srcH, no), lumaAt)
    }

    /** Різкість зони за цією вирізкою й попередньою. */
    private fun measure(p: Patch, came: Long) {
        val q = task
        if (q.roi == null || applied != q.seq || searching) { last = null; return }
        val a = last
        last = p
        if (a == null || p.no - a.no !in 1..3) return
        val k = if (sizable) scale else 1f
        val d = Details.between(a, p, cx * p.srcW, cy * p.srcH, bw * k * p.srcH, bh * k * p.srcH, mask, (vx * p.srcW / p.step).toInt().coerceIn(-20, 20), (vy * p.srcH / p.step).toInt().coerceIn(-20, 20), open) ?: return
        if (d.same) { last = a; return }              // той самий кадр двічі (30p у сигналі 60p): шум не зникне — чекаємо іншого
        val s = Sharp(d.fine + 0.1 * d.middle + 0.02 * d.e16, d.fine, if (d.middle > 1e-9) d.fine / d.middle else 0.0, d.calm, d.smear1, d.smear4)
        synchronized(this) {
            if (q.seq != task.seq) return
            frameNo++
            ring[ringN % RING] = s; ringNo[ringN % RING] = frameNo; ringAt[ringN % RING] = came; ringN++
        }
    }

    /** Сира яскравість не приходить — беремо її з картинки: зона з запасом навколо. */
    private fun fromFrame(b: ByteArray, rb: Int, w: Int, h: Int, no: Long, came: Long) {
        val k = if (sizable) scale else 1f
        val zw = (bw * k * h).toInt() / 2 + 34; val zh = (bh * k * h).toInt() / 2 + 34
        val x0 = ((cx * w).toInt() - zw).coerceAtLeast(0); val y0 = ((cy * h).toInt() - zh).coerceAtLeast(0)
        val x1 = ((cx * w).toInt() + zw).coerceAtMost(w); val y1 = ((cy * h).toInt() + zh).coerceAtMost(h)
        if (x1 - x0 < 32 || y1 - y0 < 32) return
        val out = ByteArray((x1 - x0) * (y1 - y0)); var o = 0
        for (y in y0 until y1) { var i = y * rb + x0 * 4; for (x in x0 until x1) { out[o++] = ((54 * (b[i + 2].toInt() and 255) + 183 * (b[i + 1].toInt() and 255) + 19 * (b[i].toInt() and 255)) shr 8).toByte(); i += 4 } }
        measure(Patch(out, 0, x1 - x0, y1 - y0, x0, y0, 1, w, h, no), came)
    }

    /** Попросити сиру яскравість навколо зони; з запасом, щоб не просити заново на кожен рух. */
    private fun ask(aspect: Float) {
        val f = zoneWanted ?: return
        val k = if (sizable) scale else 1f
        val hw = max(bw * k, 0.05f) / aspect / 2; val hh = max(bh * k, 0.05f) / 2
        asked?.let { a ->
            val aw = (a[2] - a[0]) / 2; val ah = (a[3] - a[1]) / 2
            // вистачає, доки зона з невеликим запасом (зсув між кадрами) лишається всередині вирізки
            if (abs((a[0] + a[2]) / 2 - cx) + hw + 0.012f < aw && abs((a[1] + a[3]) / 2 - cy) + hh + 0.02f < ah && aw < hw * 3f + 0.06f && ah < hh * 3f + 0.1f) return
        }
        val mx = hw * 1.7f + 0.03f; val my = hh * 1.7f + 0.05f
        val z = floatArrayOf(cx - mx, cy - my, cx + mx, cy + my)
        asked = z                                      // попередня вирізка лишається: з наступною її порівнюють за місцем у кадрі
        f(floatArrayOf(z[0].coerceIn(0f, 1f), z[1].coerceIn(0f, 1f), z[2].coerceIn(0f, 1f), z[3].coerceIn(0f, 1f)))
    }

    /** [came] — коли прийшов кадр (System.nanoTime). */
    fun onFrame(bgra: ByteArray, w: Int, h: Int, rowBytes: Int, no: Long = 0, came: Long = System.nanoTime()) {
        if (w < 64 || h < 64 || bgra.size < rowBytes * h) return
        step(bgra, w, h, rowBytes, no, came)
        // На пошук кадр іде після цього — разом із місцем рамки саме на ньому: з місцем минулого кадру, ще й без щойно внесеної
        // поправки, наступна відповідь внесла б ту саму поправку вдруге
        val f = finder ?: return; val q = task; val r = q.roi
        if (guide == null && r?.shape == AfShape.FACE || System.nanoTime() < lookUntil) {
            val own = r != null && applied == q.seq && face && !searching
            f.offer(bgra, w, h, rowBytes, if (own) cx else 0f, if (own) cy else 0f, if (own) bh else 0f)
        }
    }

    private fun step(bgra: ByteArray, w: Int, h: Int, rowBytes: Int, no: Long, came: Long) {
        val q = task
        val r = q.roi
        val f = finder
        val g = guide
        if (r == null) { if (asked != null) { asked = null; last = null; zoneWanted?.invoke(null) }; return }
        val aspect = w.toFloat() / h
        if (g != null) { led(g, q, r, bgra, w, h, rowBytes, no, came, aspect); return }
        if (applied != q.seq) {
            applied = q.seq; cx = r.cx; cy = r.cy; bw = r.w; bh = r.h; scale = 1f; tracker.drop(); wasAt = 0L; placed = false; bad = 0; dash = 0; found = true; mask = r.mask
            face = r.shape == AfShape.FACE && f != null
            searching = r.find && r.shape == AfShape.FACE
            seen = f?.latest?.n ?: 0L
            since = System.nanoTime(); faceAt = since; faceSeen = since; sureAt = 0L
            others = emptyList()
            stubborn = 0; regrab = false; proven = true; grabAt = since
            // Хто стоїть поряд, видно вже з останнього пошуку (за ним обличчя й обирали). Чекати наступного не можна: слід
            // вмикається новим завданням одразу після фокусування, і якщо обраний відвернеться, перш ніж пошук відповість ще
            // раз (на завантаженій машині — раз на секунду-дві), сусіда не знатимемо й згодом перейдемо на нього (24.12.2026)
            if (face && !searching) f?.latest?.takeIf { it.fresh(KNOWN_MS) }?.let { res ->
                FacePick.same(res.list, cx, cy, bh, aspect, max(0.06f, bh * 0.8f))?.let { m -> remember(res.list, m, aspect, since) }
            }
            sizable = r.shape == AfShape.OBJECT; last = null; vx = 0f; vy = 0f
            if (r.find && r.shape != AfShape.FACE) {
                val box = ObjectFinder.find(bgra, w, h, rowBytes, r.cx, r.cy)
                if (box != null) { cx = box.cx; cy = box.cy; bw = box.w; bh = box.h; mask = box.mask } else found = false
            }
        }
        if (searching) {
            pick(r, f?.latest, aspect)
            if (searching) return                     // ще не відомо, яке обличчя: вимірів цього завдання поки немає
        }
        val reacquired = face && refine(r, f?.latest, aspect)
        var match = 0.0
        var lost = false
        if (r.track) {
            val px = cx; val py = cy
            picture(bgra, rowBytes, w, h)
            match = follow(bgra, rowBytes, w, h, came)
            vx += (cx - px - vx) * 0.5f; vy += (cy - py - vy) * 0.5f
            // Новий шаблон — лише з кадру, на якому людина справді є: старий її впізнає або кілька пошуків поспіль бачать
            // обличчя, хоч він і не впізнає. Інакше одна запізніла відповідь (людина вже вийшла з кадру) дала б шаблон із
            // порожнього тла, і «загублено» не настало б ніколи.
            if (regrab) {
                regrab = false
                stubborn = if (match >= Tracker.LOST) 0 else stubborn + 1
                if (stubborn == 0 || stubborn >= SURE_HITS) { cx = (px + hopX).coerceIn(0.01f, 0.99f); cy = (py + hopY).coerceIn(0.01f, 0.99f); proven = proven && match >= KNOWN; grab(bgra, rowBytes, w, h); stubborn = 0; bad = 0; match = 1.0 }
            }
            // На швидкому повороті картинка змазана й предмета не впізнати, але де він, видно за сценою: це ще не «загублено»
            if (match >= Tracker.LOST) { bad = 0; dash = 0 } else if (swift && dash < DASH_FRAMES) dash++ else if (++bad >= LOST_FRAMES) lost = true
            // обличчя щойно бачили — не «загублено», хоч шаблон і не впізнав (повернув голову, інше світло)
            val now = System.nanoTime()
            if (face && (reacquired || now - faceAt < FACE_HOLD_NS)) lost = false
            if (face) { if (match >= Tracker.SURE && proven && now - faceAt < NEAR_NS) sureAt = came } else if (match >= FIRM && !tracker.plain) sureAt = came
        }
        frame++
        if (sharp) {
            ask(aspect)
            if (System.nanoTime() - lumaAt > LUMA_NS) fromFrame(bgra, rowBytes, w, h, if (no > 0) no else frame, came)
        } else synchronized(this) { frameNo++ }
        val k = if (sizable) scale else 1f
        synchronized(this) {
            if (q.seq != task.seq) return             // зону вже змінили: цей кадр міряв стару
            stat = RoiStat(frameNo, if (ringN > 0) ring[(ringN - 1) % RING]!!.e else 0.0, cx, cy, match, lost, bw * k, bh * k, q.seq, found, mask, if (face) bh else scale, came, !face && tracker.ready && tracker.plain, if (face) max(faceSeen, sureAt) else sureAt)
        }
    }

    /** Предмет веде [g]: лише міряємо різкість там, де він його бачить. */
    private fun led(g: RoiAnalyzer, q: Task, r: Roi, b: ByteArray, w: Int, h: Int, rb: Int, no: Long, came: Long, aspect: Float) {
        if (applied != q.seq) {
            applied = q.seq; cx = r.cx; cy = r.cy; bw = r.w; bh = r.h; mask = r.mask; scale = 1f; sizable = false; face = false; searching = false; found = true
            tracker.drop(); last = null; vx = 0f; vy = 0f
        }
        val s = g.stat?.takeIf { g.roi != null && it.seq == g.seq }
        if (s != null && !s.lost) {
            vx += (s.cx - cx - vx) * 0.5f; vy += (s.cy - cy - vy) * 0.5f
            cx = s.cx; cy = s.cy; bw = s.w; bh = s.h; mask = s.mask
        }
        frame++; ask(aspect)
        if (System.nanoTime() - lumaAt > LUMA_NS) fromFrame(b, rb, w, h, if (no > 0) no else frame, came)
        synchronized(this) {
            if (q.seq != task.seq) return
            stat = RoiStat(frameNo, if (ringN > 0) ring[(ringN - 1) % RING]!!.e else 0.0, cx, cy, s?.match ?: 0.0, s == null || s.lost, bw, bh, q.seq, true, mask, s?.size ?: 1f, came, s?.plain ?: false, s?.sure ?: 0L)
        }
    }

    /**
     * Яке обличчя під точкою натискання. Спершу — з останнього пошуку (це ті рамки, які людина бачила), далі з наступного;
     * обличчя там немає чи пошук мовчить [FIND_NS] — лишається звичайна зона ([found] = false).
     */
    private fun pick(r: Roi, res: Faces?, aspect: Float) {
        val m = res?.takeIf { it.fresh(700) }?.let { FacePick.at(it.list, r.cx, r.cy, aspect) }
        if (m != null) {
            cx = m.cx; cy = m.cy; bw = m.w; bh = m.h; mask = FacePick.MASK
            searching = false; seen = res.n; faceAt = System.nanoTime(); faceSeen = res.asked
            remember(res.list, m, aspect, faceAt)
        } else if (finder == null || res != null && res.n > seen || System.nanoTime() - since > FIND_NS) {
            searching = false; face = false; found = false
        }
    }

    /**
     * Поправити місце й розмір за свіжим пошуком. Повертає true, якщо своє обличчя щойно знайшлося знову після того, як
     * його не було видно.
     */
    private fun refine(r: Roi, res: Faces?, aspect: Float): Boolean {
        if (res == null || res.n == seen) return false
        seen = res.n
        val now = System.nanoTime()
        val gone = now - faceAt                      // скільки часу свого обличчя не бачили
        val fromX = if (res.forX.isNaN()) cx else res.forX
        val fromY = if (res.forY.isNaN()) cy else res.forY
        // Поки шаблон ще веде голову, беремо тільки обличчя на ній — інакше, коли людина відвернулась, фокус перескочив би на
        // сусіда. Загубили й шаблон — шукаємо ширше.
        val lostToo = r.track && (bad >= LOST_FRAMES || !proven && gone > STRAY_NS)
        // На швидкому повороті шаблон уже кілька кадрів не впізнає: місце — лише за розрахунком, тож шукаємо трохи ширше
        val reach = if (lostToo) max(0.30f, bh * 3.5f) else if (r.track && dash >= 3) max(0.16f, bh * 2f) else max(0.06f, bh * 0.8f)
        // хто стояв поряд, поки своє обличчя було видно, той не він — на таких не переходимо
        val mine = res.list.filterNot { stranger(it, fromX, fromY, aspect, now) }
        val m = FacePick.same(mine, fromX, fromY, bh, aspect, reach)
            // давно загубили, а в кадрі рівно одне не чуже обличчя — це та сама людина повернулась (проповідник вийшов і зайшов)
            ?: mine.singleOrNull()?.takeIf { lostToo && gone > ALONE_NS }
        if (gone > FACE_HOLD_NS) scene.log?.let { say -> say("обличчя: пошук %d, у кадрі %s, не чужих %d, чекали на %.2f · %.2f, загублено %s, %.1f с".format(res.n, res.list.joinToString(" ") { "%.2f·%.2f/%.2f".format(it.cx, it.cy, it.h) }, mine.size, fromX, fromY, lostToo, gone / 1e9)) }
        remember(res.list, m, aspect, now)
        if (m == null) { stubborn = 0; regrab = false; return false }
        faceAt = now; faceSeen = res.asked
        val off = hypot((m.cx - fromX) * aspect, m.cy - fromY); if (off < bh * 0.35f && res.asked > grabAt) proven = true
        if (hypot((m.cx - fromX) * aspect, m.cy - fromY) > bh * 0.35f) scene.log?.let { say -> say("обличчя: пошук %d зсуває рамку на %+.2f · %+.2f висоти: знайшов %s, чекали %.3f·%.3f/%.3f, рамка тепер %.3f·%.3f, шаблон %d".format(res.n, (m.cx - fromX) * aspect / bh, (m.cy - fromY) / bh, res.list.joinToString(" ") { "%.3f·%.3f/%.3f".format(it.cx, it.cy, it.h) }, fromX, fromY, bh, cx, cy, bad)) }
        val back = gone > FACE_HOLD_NS
        // результат запізнюється: зсуваємо на те, наскільки обличчя відійшло від місця, де було на тому кадрі
        val tx = if (back) m.cx else cx + (m.cx - fromX)
        val ty = if (back) m.cy else cy + (m.cy - fromY)
        val k = if (back || hypot((tx - cx) * aspect, ty - cy) > bh * 0.08f) 1f else 0.3f      // дрібне тремтіння рамки згладжуємо
        cx = (cx + (tx - cx) * k).coerceIn(0.02f, 0.98f); cy = (cy + (ty - cy) * k).coerceIn(0.02f, 0.98f)
        val s = if (back) 1f else 0.3f
        bw += (m.w - bw) * s; bh += (m.h - bh) * s
        regrab = r.track                              // шаблон — заново, вже з поправленого місця
        placed = true
        if (back || !proven && off > bh * 0.5f) { tracker.drop(); bad = 0; regrab = false; proven = false }      // знайшлась деінде: старий шаблон тут ні до чого
        return back
    }

    private fun apart(a: Face, b: Face, aspect: Float) = hypot((a.cx - b.cx) * aspect, a.cy - b.cy)

    /** Чи це хтось із «поряд»: стоїть там, де стояв сторонній, і той ближчий до нього, ніж місце свого обличчя. */
    private fun stranger(f: Face, x: Float, y: Float, aspect: Float, now: Long): Boolean {
        val own = hypot((f.cx - x) * aspect, f.cy - y)
        return others.any { (o, at) -> now - at < OTHERS_NS && apart(f, o, aspect).let { it <= max(0.06f, o.h * 0.8f) && it < own } }
    }

    /** Запам’ятати сторонніх: нових — лише з пошуку, де є й своє обличчя [m]; відомих ведемо за ними, поки їх видно. */
    private fun remember(list: List<Face>, m: Face?, aspect: Float, now: Long) {
        val keep = others.filter { now - it.second < OTHERS_NS }.toMutableList()
        for (f in list) {
            if (f === m) continue
            val i = keep.indexOfFirst { apart(f, it.first, aspect) <= max(0.06f, f.h * 0.8f) }
            if (i >= 0) keep[i] = f to now else if (m != null) keep.add(f to now)
        }
        others = keep
    }

    /** Запам’ятати вигляд предмета там, де рамка зараз. */
    private fun grab(b: ByteArray, rb: Int, w: Int, h: Int) {
        val lo = maxOf(48f, MIN_TPL * h); val hi = maxOf(lo, MAX_TPL * h)
        // для обличчя — удвічі більший і нижче: коли людина відвернулась, голова й плечі лишаються
        val k = if (face) FACE_TPL else scale
        val tw = (bw * h * k).coerceIn(lo, hi); val th = (bh * h * k).coerceIn(lo, hi)
        base = if (face) 1f else scale; tplW = w; tplH = h; grabAt = System.nanoTime()
        tracker.grab(b, rb, (cx * w).roundToInt(), (cy * h).roundToInt(), tw, th, if (face) bh * h * FACE_DROP else 0f, if (face) null else mask, floatArrayOf(bw * h * k / tw, bh * h * k / th), face)
    }

    /** Де в кадрі сам об’єкт, пікселі (x0, y0, x1, y1). Обличчя чи обведений тулуб — це людина: з плечима, руками й усім, що нижче. */
    private fun own(w: Int, h: Int): FloatArray {
        val k = if (sizable) scale else 1f; val wide = max(bw * k, 0.05f) * h
        val half = min(wide * 2.2f, max(w * 0.32f, wide * 1.3f))
        return floatArrayOf(tracker.x - half, tracker.y - max(bh * k * 1.3f, 0.08f) * h, tracker.x + half, h.toFloat())
    }

    /** Знайти предмет на новому кадрі; повертає схожість із шаблоном (0…1; менше [Tracker.LOST] — не він: рамка чекає там, де він мав би бути). */
    private fun follow(b: ByteArray, rb: Int, w: Int, h: Int, came: Long): Double {
        if (!tracker.ready || w != tplW || h != tplH) { grab(b, rb, w, h); wasAt = 0L }      // перший кадр або картинку вікна зробили іншого розміру
        if (placed) { tracker.put((cx * w).roundToInt(), (cy * h).roundToInt()); placed = false }
        var mx = 0f; var my = 0f; var doubt = 0f; var seen = false
        val t = if (wasAt in 1 until came) turn?.invoke(wasAt, came) else null
        wasAt = came
        if (t == null) scene.forget() else {
            // команди підказують, на скільки могла поїхати сцена, а сам зсув беремо з картинки
            seen = scene.find(b, rb, w, h, tracker.l, tracker.t, tracker.r, tracker.b, t, own(w, h))
            if (seen) check(came, t, t.focal * w * 0.017453f)
            mx = scene.moveX(tracker.x.toFloat()) - tracker.x; my = scene.moveY(tracker.y.toFloat()) - tracker.y
            doubt = if (seen) h * 0.006f + 0.15f * hypot(mx, my) + scene.loose else max(t.farPan, t.farTilt) * 0.017453f * t.focal * w
        }
        hopX = mx / w; hopY = my / h; swift = seen && hypot(mx, my) > h * 0.008f
        val hit = tracker.follow(b, rb, h, !face, mx, my, doubt, seen)
        if (hit.score >= Tracker.LOST && !face) scale = base * hit.scale
        cx = (hit.x.toFloat() / w).coerceIn(0.01f, 0.99f); cy = (hit.y.toFloat() / h).coerceIn(0.01f, 0.99f)
        return hit.score.toDouble()
    }

    /** Чи їде сцена туди, куди голові кажуть; [per] — пікселів на градус у середині кадру (0 — об’єктив невідомий). */
    private fun check(at: Long, t: Turn, per: Float) {
        if (per <= 0f) return
        went.addLast(Went(at, t.pan, t.tilt, -scene.dx / per, scene.dy / per)); while (at - went.first().at > 500_000_000L) went.removeFirst()
        var p = 0f; var q = 0f; var x = 0f; var y = 0f; for (e in went) { p += e.pan; q += e.tilt; x += e.x; y += e.y }
        val n = p * p + q * q
        if (n > 0.04f && p * x + q * y > 0.4f * n) obeyed = at          // мала проїхати хоч 0,2° і проїхала більше двох п’ятих
    }

    // Де в кадрі сама картинка, без чорних полів (камера 17:9 чи 2.4:1 у сигналі 16:9): поле нерухоме й «прив’язувало» б шаблон.
    private var picW = 0; private var picAt = 0L
    private fun picture(b: ByteArray, rb: Int, w: Int, h: Int) {
        val now = System.nanoTime()
        if (picW == w && now - picAt < 1_000_000_000L) return
        picAt = now; picW = w
        fun black(x: Int, y: Int): Boolean { val o = y * rb + x * 4; return maxOf(b[o].toInt() and 255, b[o + 1].toInt() and 255, b[o + 2].toInt() and 255) <= 3 }
        fun row(y: Int): Boolean { var x = 0; while (x < w) { if (!black(x, y)) return false; x += 8 }; return true }
        fun col(x: Int): Boolean { var y = h / 4; while (y < h * 3 / 4) { if (!black(x, y)) return false; y += 8 }; return true }
        var t = 0; while (t < h / 4 && row(t)) t++
        var d = 0; while (d < h / 4 && row(h - 1 - d)) d++
        var l = 0; while (l < w / 4 && col(l)) l++
        var r = 0; while (r < w / 4 && col(w - 1 - r)) r++
        fun inset(n: Int, most: Int) = if (n in 1 until most) n + 2 else 0      // чорна вся чверть — це темний кадр, а не поле
        tracker.bounds(inset(l, w / 4), inset(t, h / 4), w - inset(r, w / 4), h - inset(d, h / 4))
    }

    companion object {
        private const val RING = 16
        private const val LUMA_NS = 500_000_000L       // сирої яскравості стільки немає — міряємо по картинці
        private const val LOST_FRAMES = 8
        private const val DASH_FRAMES = 45             // півтори секунди швидкого повороту
        private const val MIN_TPL = 0.12f             // найменший і найбільший бік шаблону стеження (частки висоти кадру)
        private const val MAX_TPL = 0.5f
        private const val LOOK_NS = 1_000_000_000L    // рамки облич показують — шукаємо ще секунду після останнього нагадування
        private const val FIND_NS = 4_000_000_000L    // перше обличчя: запуск пошуку триває кілька секунд
        private const val FACE_HOLD_NS = 1_200_000_000L
        private const val NEAR_NS = 2_500_000_000L    // стільки після знайденого обличчя досить і схожості шаблону: пошук на завантаженій машині буває рідким
        private const val FIRM = 0.65f                // така схожість — це точно він, а не щось подібне
        private const val ALONE_NS = 3_000_000_000L
        private const val KNOWN = 0.7                 // шаблон упізнав його добре: новий, узятий на цьому ж місці, — теж із нього
        private const val STRAY_NS = 700_000_000L     // шаблон не підтверджено, а обличчя тут немає вже стільки — дивимось і довкола
        private const val KNOWN_MS = 1500L            // останній пошук не старший — на ньому ще ті самі люди на тих самих місцях
        private const val OTHERS_NS = 10_000_000_000L // стільки пам’ятаємо стороннього, якого пошук перестав бачити
        private const val FACE_TPL = 2f               // шаблон обличчя: у стільки разів більший за рамку
        private const val FACE_DROP = 0.4f            // і на стільки (у висотах рамки) нижчий
        private const val SURE_HITS = 3               // стільки таких пошуків поспіль — обличчя точно в кадрі
    }
}
