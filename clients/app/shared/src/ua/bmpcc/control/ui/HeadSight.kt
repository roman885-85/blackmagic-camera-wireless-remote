// «Зір» голови в програмі: поки відкрито програму руху або голова їде, програма дивиться на картинку камери, впізнає місце
// (core/Sight.kt) і каже мосту, де голова насправді. Без цього голова повторює точки лише за розрахунком — сама вона
// свого положення не повідомляє. Тут — коли дивитись, фокусна й сенсор, знімки точок і стан для екрана.
package ua.bmpcc.control.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.bmpcc.control.core.Backdrop
import ua.bmpcc.control.core.EyeShot
import ua.bmpcc.control.core.Guess
import ua.bmpcc.control.core.Prefs
import ua.bmpcc.control.core.Seen
import ua.bmpcc.control.core.Sight
import ua.bmpcc.control.core.SightRef
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.tan

/**
 * Знімок місця: точка програми (чи вихідне положення) і що камера бачила звідти. [made] — коли знято в цьому запуску (0 — з диска);
 * [proven] — доведено, що картинка їде разом із головою (HeadSight.follows): інакше це може бути інша камера, і віримо йому лише там, де й міст.
 */
class HeadPic(val pan: Float, val tilt: Float, val focal: Float, val shot: EyeShot, val made: Long, @Volatile var proven: Boolean) {
    @Volatile var ref: SightRef? = null
    val image: ImageBitmap? by lazy { ImageCodec.decode(Sight.bmp(shot)) }
    fun at(p: Float, t: Float) = abs(p - pan) < 0.011f && abs(t - tilt) < 0.011f
}

/** Знімки точок на диску: файл на банк. Точку міст тримає сам; тут — лише її вигляд, упізнаємо за координатами. */
object HeadPics {
    @Volatile var dir: File? = null                 // задає програма комп’ютера; null — не зберігаємо
    private fun file(bank: Int) = dir?.let { File(it, "bank${bank + 1}.pics") }
    @Synchronized fun load(bank: Int): List<HeadPic> = runCatching {
        val f = file(bank)?.takeIf { it.isFile } ?: return emptyList()
        DataInputStream(f.inputStream().buffered()).use { d ->
            if (d.readInt() != MAGIC) return emptyList()
            List(d.readInt().coerceIn(0, 32)) {
                val p = d.readFloat(); val t = d.readFloat(); val mm = d.readFloat(); val ours = d.readBoolean()
                val w = d.readInt(); val h = d.readInt(); val sw = d.readInt(); val sh = d.readInt()
                require(w == 256 && h == 128)                     // розмір «ока» (Correlator): чужий чи зіпсований файл — без знімків, а не збій під час звірки
                HeadPic(p, t, mm, EyeShot(w, h, sw, sh, ByteArray(w * h * 3).also { d.readFully(it) }), 0L, ours)
            }
        }
    }.getOrDefault(emptyList())
    @Synchronized fun save(bank: Int, pics: List<HeadPic>) { runCatching {
        val f = file(bank) ?: return
        f.parentFile.mkdirs()
        if (pics.isEmpty()) { f.delete(); return }
        val tmp = File(f.path + ".new")
        DataOutputStream(tmp.outputStream().buffered()).use { o ->
            o.writeInt(MAGIC); o.writeInt(pics.size)
            for (p in pics) { o.writeFloat(p.pan); o.writeFloat(p.tilt); o.writeFloat(p.focal); o.writeBoolean(p.proven); o.writeInt(p.shot.w); o.writeInt(p.shot.h); o.writeInt(p.shot.srcW); o.writeInt(p.shot.srcH); o.write(p.shot.yuv) }
        }
        tmp.copyTo(f, true); tmp.delete()
    } }
    private const val MAGIC = 0x42485032
}

enum class SightState { OFF, CANT, WAIT, NOVIDEO, NOLENS, DARK, LOST, ZOOM, ALIEN, NOPICS, OK }

class HeadSight(private val st: AppState, private val prefs: Prefs) {
    /** Що показати поруч із програмою. */
    var state by mutableStateOf(SightState.OFF); private set
    /** Панель програми на екрані: дивимось і в спокої, щоб записані точки знали своє місце. */
    var open by mutableStateOf(false)

    private val sight = Sight()                                 // лише під synchronized(sight)
    private val inbox = Channel<EyeShot>(Channel.CONFLATED)
    private val recent = ArrayDeque<EyeShot>()                  // знімки за останню секунду — з них точка бере чистий вигляд
    private var bound: VideoSession? = null; private var boundAt = 0L
    private val banks = HashMap<Int, List<SightRef?>>()          // знімки точок відкритого й запущеного банку — під synchronized(sight)
    @Volatile private var target: SightRef? = null
    /** Фокусна, з якою знято точки банку (0 — невідома). */
    @Volatile var pointsFocal = 0f; private set
    private var polling = false
    private var seenAt = 0L; private var tiedAt = 0L; private var lostAt = 0L
    @Volatile private var wakeAt = 0L
    // Чи їде картинка разом із головою. Доти, доки це не доведено, положення з картинки голові в дорозі не кажемо: вибране
    // відео може бути з іншої камери (випуск Wirecast, стоп-кадр) — тоді картинка «стоїть», і програма збила б голову.
    // true — доведено; false — голова проїхала, а картинка ні; null — ще не знаємо. Довіра зберігається й по кадрах
    // (SightRef.trust): знайома картинка, що раптом стала, — це голова вперлася, а не чужа камера.
    @Volatile var follows: Boolean? = null; private set
    /** Стенди: подробиці пошуку. */
    fun sightLog(f: (String) -> Unit) { sight.log = f }
    /** Стенди: чому «зір» вирішив саме так. */
    var trace: ((String) -> Unit)? = null
    /** Стенди: кожне впізнане місце — звірити зі справжнім. */
    var onSeen: ((Seen) -> Unit)? = null
    private var source: VideoSession? = null; private var sourceAt = 0L      // той самий сеанс захоплення — та сама картинка
    // [frozen] — відтоді кожен кадр був такий самий, як [shot]: стоїть уся картинка, а не лише той, кого ведуть
    private class Mark(val op: Float, val ot: Float, val sp: Float, val st: Float, val turns: Int, val frame: Int, val shot: EyeShot?) { var frozen = shot != null; /** відтоді голову хоч раз вела людина чи стеження */ var hand = false }
    private var mark: Mark? = null; private var odoWas: Pair<Float, Float>? = null
    private val used = HashSet<Int>()                           // системи відліку, в яких упізнавали місце від цієї мітки
    private val trail = ArrayDeque<Seen>(); private var trailTurns = 0      // що бачила картинка за останні секунди — під synchronized(sight)
    // Оцінка моста: останнє опитування; [op], [ot] — скільки проїхано за командами (NaN — міст цього не каже). Далі від нього рахуємо самі: програма
    // моста чи чужий пульт — з тією ж швидкістю [vp], [vt]; наші власні команди знаємо точно (HeadCtl.pathAt, [bp], [bt] — на мить відповіді).
    // Поки голову ведемо самі, міст питаємо раз на 3 с: з останньою швидкістю розрахунок утікав би на 10° і більше (25.12.2026)
    private class Est(val pan: Float, val tilt: Float, val vp: Float, val vt: Float, val at: Long, val op: Float = Float.NaN, val ot: Float = Float.NaN, val bp: Float = 0f, val bt: Float = 0f)
    @Volatile private var est = Est(0f, 0f, 0f, 0f, 0L)
    // Остання звірка, коли голова стояла: що сказала картинка й скільки було проїхано за командами; [path] — скільки намотано відтоді.
    // [calm] — голова тоді стояла. [byHand] — відтоді голову вела людина (ручка, пульт) чи стеження: в кадрі тоді «стоїть» той, кого ведуть, а зала їде.
    private class Fix(var pan: Float, var tilt: Float, val op: Float, val ot: Float, var frame: Int) { var path = 0f; var calm = false }
    private var fix: Fix? = null; private var fixTurns = 0; private var byHand = false; private var ran = false        // під synchronized(sight)
    private var calmShot: EyeShot? = null                       // кадр тієї звірки, коли голова востаннє стояла
    private var restShot: EyeShot? = null; private var shoved = false      // перший кадр, як голова стала; відтоді картинка поїхала без наших команд
    private var base: Fix? = null; private var baseTurns = 0    // певна звірка, від якої міряємо, чи їде картинка разом із головою (ride)
    // Коли востаннє картинка казала «голова не там» усупереч командам, поки голову вели: у кадрі людина, і вона помітніша за залу.
    // Ще пів хвилини після цього навіть повному збігові віримо лише в межах похибки команд (крупним планом людина — це весь кадр)
    private var guestAt = 0L
    /** Ті самі кадри потрібні й стеженню головою (HeadFollow.kt): воно дивиться, чи їде зала. */
    @Volatile var also: ((EyeShot) -> Unit)? = null
    @Volatile private var lens = Lens(0f, 0f)
    private class Lens(val focal: Float, val scale: Float)
    /** Фокусна в точках кадру завширшки 256 (Sight.scale); 0 — невідома. Потрібна і стеженню головою (HeadFollow.kt). */
    val scale: Float get() = lens.scale
    // об’єктив без електроніки: масштаб картинки програма знаходить сама — за зсувом після повороту на відомий кут
    private var gauge: Gauge? = null
    private class Gauge(val pan: Float, val shot: EyeShot)

    init {
        sight.onJoin = { from, dx, dy ->
            for (f in listOfNotNull(fix, base)) if (f.frame == from) { f.pan += dx; f.tilt += dy; f.frame = sight.frame }
            fixTurns = sight.turns; baseTurns = sight.turns
        }
    }

    /** Стан голови з моста (HeadCtl.noteStatus). */
    fun note(c: HeadCtl) {
        val s = c.speedTable
        fun v(axis: Int, cmd: Float): Float { val k = HeadCtl.stepOf(cmd); return if (k == 0) 0f else (s.getOrNull(axis)?.getOrNull(abs(k) - 1) ?: 0f) * (if (k < 0) -1 else 1) }
        val now = System.nanoTime(); val o = c.odo
        synchronized(sight) {
            val d = if (o == null) Float.NaN else abs(o.first - est.op) + abs(o.second - est.ot)
            if (!d.isFinite() || d > 30f + 26f * (now - est.at) / 1e9f) fix = null                   // міст перезапустили: шлях рахує від нуля
            else { fix?.let { it.path += d }; if (d > 0.02f && !c.running && !ran) byHand = true }
            if (fix == null) base = null
            ran = c.running
            val own = !c.running && now - c.ownAt < 1_000_000_000L; val (bp, bt) = c.pathBase
            est = Est(c.panDeg, c.tiltDeg, if (own) 0f else v(0, c.movePan), if (own) 0f else v(1, c.moveTilt), now, o?.first ?: Float.NaN, o?.second ?: Float.NaN, bp, bt)
        }
        val b = if (c.running) c.runningBank else c.bank
        synchronized(sight) { sight.turn(b); target = if (c.running) banks[b]?.getOrNull(c.runStepAny) else null }
        o?.let { prove(it.first, it.second) }
        if (follows == true) st.head.vouch(sourceAt)
    }
    // Скільки голова проїхала за командами й скільки за цей самий час проїхала картинка
    private fun prove(op: Float, ot: Float) {
        val alien = synchronized(sight) {
            val at = System.nanoTime() - 60_000_000L               // відповідь моста в дорозі ~60 мс
            val stood = odoWas?.let { abs(it.first - op) + abs(it.second - ot) < 0.02f } == true; odoWas = op to ot
            val b = trail.firstOrNull { it.at - LAG_NS >= at } ?: trail.lastOrNull(); val a = trail.lastOrNull { it.at - LAG_NS <= at } ?: b
            // Кожна система відліку — свої градуси, і новій їх дав сам розрахунок моста: стрибок картинки з одної в іншу нічого не доводить
            if (a == null || b == null || a.ref.frame != b.ref.frame || abs(at - (a.at - LAG_NS)) > 300_000_000L) { mark = null; return }
            val u = if (b.at > a.at) ((at - (a.at - LAG_NS)).toFloat() / (b.at - a.at)).coerceIn(0f, 1f) else 0f
            val sp = a.pan + (b.pan - a.pan) * u; val sl = a.tilt + (b.tilt - a.tilt) * u
            fun start() { mark = Mark(op, ot, sp, sl, sight.turns, b.ref.frame, synchronized(recent) { recent.lastOrNull() }); used.clear(); used.add(b.ref.frame) }
            // Голову веде людина чи стеження: у кадрі «стоїть» той, кого ведуть. «Своя» тоді — лише за певними звірками (ride), а «чужа» —
            // коли стоїть уся картинка, кадр за кадром
            val m = mark; if (byHand && !st.head.running) m?.hand = true
            val hand = m?.hand == true; val enough = if (hand) 9f else 0.64f
            val ep = if (m == null) 0f else op - m.op; val et = if (m == null) 0f else ot - m.ot; val far = ep * ep + et * et
            if (m == null || m.turns != sight.turns || m.frame != b.ref.frame || far > 1e4f || stood && far < enough) { start(); return }
            if (far < enough) return                                // менше 0,8° — замало, щоб судити
            val k = ((sp - m.sp) * ep + (sl - m.st) * et) / far
            var no = false
            trace?.invoke("голова %.2f · %.2f°, картинка %.2f · %.2f° — k %.2f, відліки %s, довірених %d, було %s".format(ep, et, sp - m.sp, sl - m.st, k, used, sight.refs.count { it.trust && it.frame in used }, follows))
            if (k > 0.5f && !hand) { follows = true; sight.trust(used + sight.frame) }
            // «Чужа» — лише коли голова вже стоїть або проїхала чимало: картинка приходить пізніше за відповідь моста (по Wi-Fi —
            // буває, на третину секунди), і на перших градусах здавалося б, що вона не рушила. А за цим словом викидають знімки точок.
            else if (!stood && far < 25f) return
            else if (k < 0.3f && sight.refs.none { it.trust && it.frame in used } && (!hand || m.frozen)) { no = follows != false; follows = false }
            start(); no
        }
        if (alien) st.head.disown(sourceAt)
    }
    // Дві певні звірки, між якими голова проїхала кілька градусів: чи стільки ж проїхала й картинка. Коли голову ведуть, певна —
    // лише та, де збіглися прикмети по всьому кадру чи кілька кадрів поспіль ([Seen.sure]).
    private fun ride(s: Seen, op: Float, ot: Float, calm: Boolean, hand: Boolean) {
        if (follows == true || !(s.sure || calm && !hand)) return
        val now = Fix(s.pan, s.tilt, op, ot, s.ref.frame); val b = base
        if (b == null || b.frame != s.ref.frame || baseTurns != sight.turns) { base = now; baseTurns = sight.turns; return }
        val ep = op - b.op; val et = ot - b.ot; val far = ep * ep + et * et
        if (far < (if (calm) 4f else 16f)) return
        val k = ((s.pan - b.pan) * ep + (s.tilt - b.tilt) * et) / far
        trace?.invoke("від місця до місця: голова %.2f · %.2f°, картинка %.2f · %.2f° — k %.2f, було %s".format(ep, et, s.pan - b.pan, s.tilt - b.tilt, k, follows))
        if (k in 0.8f..1.2f) { follows = true; sight.trust(setOf(s.ref.frame, sight.frame)) }
        base = now
    }

    // Уся картинка стоїть на місці, а не лише той, кого ведуть
    private fun stands(a: EyeShot?, b: EyeShot?): Boolean {
        if (a == null || b == null) return false
        val (n, all) = Backdrop.still(a, b); return all >= 12 && n >= all * 0.85f
    }

    /** Точки банку [bank], до яких може їхати голова, — зі знімками ([pics] за номером точки; null — вигляду немає). */
    fun learn(bank: Int, pics: List<HeadPic?>, keep: Set<Int>) {
        st.scope.launch(learner) {
            val refs = pics.map { p -> p?.ref ?: p?.let { h -> SightRef(h.pan, h.tilt, h.focal, synchronized(sight) { sight.spectrum(listOf(h.shot)) }, true, bank, h.proven, shot = h.shot).also { h.ref = it } } }
            synchronized(sight) {
                banks[bank] = refs; banks.keys.retainAll { it == bank || it in keep }
                sight.refs.removeAll { it.point }; for (l in banks.values) sight.refs.addAll(l.filterNotNull())
            }
        }
    }
    private val learner = Dispatchers.Default.limitedParallelism(1)          // по черзі: остання зміна банку — остання
    /** Чи чекати голові від картинки допомоги: бачить уже або от-от побачить. Темно, чужа картинка, інший зум — ні, їдемо за розрахунком. */
    val hopeful: Boolean get() = st.head.precise && st.video.deviceId.isNotEmpty() && st.video.session.let { it == null || it.canSee && it.state in setOf("starting", "running") } &&
        state !in setOf(SightState.DARK, SightState.ALIEN, SightState.ZOOM, SightState.NOLENS)
    /** Зараз знадобиться картинка: увімкнути, не чекаючи, поки голова рушить. */
    fun wake() { wakeAt = System.nanoTime() }

    /** Працює весь час програми: вирішує, чи потрібен «зір», і стежить за об’єктивом. */
    suspend fun watch() {
        st.scope.launch(Dispatchers.Default) { for (shot in inbox) runCatching { process(shot) } }
        while (true) {
            val c = st.head
            val now = System.nanoTime()
            val called = wakeAt != 0L && now - wakeAt < 8_000_000_000L
            val busy = c.streaming || c.running || called || c.movedAt != 0L && now - c.movedAt < 6_000_000_000L
            st.video.wantSight((open || c.running || called) && c.precise)
            val s = st.video.session?.takeIf { it.canSee }
            val on = c.precise && s != null && (open || busy)
            if (on && bound !== s) {
                bound?.eye(0, null); bound = s; boundAt = now
                if (s !== source) { source = s; sourceAt = now; follows = null }
                synchronized(sight) { sight.reset(); trail.clear(); mark = null; used.clear() }
                s!!.eye(HZ) { inbox.trySend(it) }
            } else if (!on && bound != null) { bound?.eye(0, null); bound = null; synchronized(recent) { recent.clear() } }
            lens = lensNow()
            // положення з моста має бути свіжим: екрани з головою опитують його самі, без них — ми
            if (on && !polling && System.currentTimeMillis() - c.statusAt > c.pollGap() + 300) { polling = true; st.scope.launch { runCatching { c.poll() }; polling = false } }
            val pts = synchronized(sight) { banks[sight.frame].orEmpty().filterNotNull().also { l -> pointsFocal = l.firstOrNull { it.focal > 0f }?.focal ?: 0f } }
            val many = if (c.running) c.runN else c.program.size
            val seen = synchronized(sight) { sight.last }
            val fresh = now - seenAt < 1_500_000_000L
            state = when {
                !c.precise || !open && !busy -> SightState.OFF
                VideoHost.backend?.canSee != true -> SightState.CANT
                s == null || s.state != "running" -> SightState.NOVIDEO
                lens.scale <= 0f -> SightState.NOLENS
                follows == false && !(fresh && seen?.ref?.trust == true) -> SightState.ALIEN
                synchronized(recent) { recent.lastOrNull() }?.let { now - it.at < 1_000_000_000L } != true -> if (now - boundAt < 3_000_000_000L) SightState.WAIT else SightState.NOVIDEO
                synchronized(sight) { sight.current } == null -> SightState.DARK
                pts.isNotEmpty() && synchronized(sight) { pts.none { sight.usable(it) } } -> SightState.ZOOM
                pts.isEmpty() && many > 0 -> SightState.NOPICS
                fresh && (pts.isEmpty() || now - tiedAt < 1_500_000_000L) -> SightState.OK
                now - maxOf(boundAt, lostAt) < 3_000_000_000L -> SightState.WAIT
                else -> SightState.LOST
            }
            if (state == SightState.OK) lostAt = now
            delay(200)
        }
    }

    private fun lensNow(): Lens {
        val b = st.bridge
        val mm = b.num(0, 7)?.takeIf { it > 1 }?.toFloat() ?: b.limits.focal.toFloat().takeIf { it > 1 }
        if (mm == null) return Lens(0f, prefs.get("sightK")?.toFloatOrNull() ?: 0f)
        // ширина ділянки сенсора, що йде в кадр: у режимах «вікна» (менші роздільності) — лише частина
        val full = SENSOR.firstOrNull { b.limits.id.startsWith(it.first) }?.second ?: 18.96f
        val w = b.num(1, 9, 2)?.toFloat() ?: 0f; val flags = b.num(1, 9, 4)?.toInt() ?: 0
        val across = when { full != 18.96f || w <= 0f -> full; flags and 16 != 0 || w > 1920f -> full * (w / 4096f).coerceIn(0.2f, 1f); else -> full * 0.9375f }
        return Lens(mm, Sight.scale(mm, across))
    }

    private suspend fun process(shot: EyeShot) {
        val c = st.head
        synchronized(recent) { recent.addLast(shot); while (recent.size > 1 && shot.at - recent.first().at > 1_200_000_000L) recent.removeFirst() }
        also?.invoke(shot)
        val e = est; val at = shot.at - LAG_NS; val dt = ((at - e.at) / 1e9f).coerceIn(-0.5f, 1.2f)
        val (xp, xt) = c.pathAt(at); val (yp, yt) = c.pathAt(at - 100_000_000L)
        val mp = xp - e.bp + e.vp * dt; val mt = xt - e.bt + e.vt * dt                              // проїхано від відповіді моста до цього кадру
        val pan = e.pan + mp; val tilt = e.tilt + mt; val speed = abs(e.vp) + abs(e.vt) + (abs(xp - yp) + abs(xt - yt)) * 10
        val moving = c.streaming || speed > 0.05f || shot.at - c.movedAt < 700_000_000L
        val l = lens
        var seen: Seen? = null
        synchronized(sight) {
            if (l.focal != sight.focal || abs(l.scale / sight.scale.coerceAtLeast(1f) - 1) > 0.002f) { sight.focal = l.focal; sight.scale = l.scale; sight.reset() }
            if (l.scale <= 0f) { measure(shot, pan, moving); return@synchronized }
            mark?.let { if (it.frozen && !stands(it.shot, shot)) it.frozen = false }
            if (moving) restShot = null
            else { val a = restShot; if (a == null) restShot = shot else if (!shoved && swept(a, shot)) { shoved = true; trace?.invoke("голову повернули без нас") } }
            // «спокій» — стоїть і за командами, і за станом моста, отриманим уже після зупинки
            val calm = !moving && e.at > c.movedAt + 600_000_000L; val hand = !c.running && (byHand || moving)
            // скільки проїхано за командами на мить цього кадру й де голова через це має бути
            val op = e.op + mp; val ot = e.ot + mt; val f = fix?.takeIf { e.op.isFinite() && fixTurns == sight.turns }
            val path = f?.let { it.path + abs(mp) + abs(mt) } ?: 0f
            val guess = f?.let { Guess(it.pan + op - it.op, it.tilt + ot - it.ot, 0.5f + 0.06f * path, it.frame) { o -> apart(it.frame, o) } }
            seen = sight.look(shot, pan, tilt, moving, target, guess) { r, p, t -> judge(r, p, t, shot, e.op.isFinite(), pan, tilt, speed, hand, calm, guess, path) }
            if (e.op.isFinite()) seen?.let {
                ride(it, op, ot, calm, hand)
                if (it.sure) trace?.invoke("певно: %.2f · %.2f°, за командами %.2f°, r %.2f, відлік %d%s".format(it.pan, it.tilt, guess?.pan ?: 99f, it.r, it.ref.frame, if (it.ref.trust) "" else ", ще не доведено"))
                // на ходу мить кадру відома лише приблизно (~0,1 с), тож така звірка починає вже з допуском, а береться — лише певна
                val loose = if (calm) 0f else 1.7f * speed
                if (calm || it.sure && (f == null || path > loose + 1f)) {
                    fix = Fix(it.pan, it.tilt, op, ot, it.ref.frame).also { q -> q.path = loose; q.calm = calm }; fixTurns = sight.turns; if (calm) { byHand = false; shoved = false; calmShot = shot; restShot = shot }
                }
            }
            val s = seen
            // нічого знайомого, а голова стоїть: лишаємо цей кадр опорним у місці, яке вважає правильним міст
            if (s == null && !moving && e.at > c.movedAt + 600_000_000L && shot.at - seenAt > 1_000_000_000L) sight.current?.let {
                // Приїхали сюди за командами — отже, градуси цього кадру відомі з похибкою розрахунку. А якщо команд не було, голову повернули без нас
                val far = if (guess != null && !shoved && (path > 1f || f?.calm == false)) guess.room + maxOf(abs(guess.pan - pan), abs(guess.tilt - tilt)) + slackOf(guess.frame) else 99f
                sight.keep(pan, tilt, it, shot); slack[sight.refs.last().frame] = far
            }
            if (sight.turns != trailTurns) { trailTurns = sight.turns; trail.clear() }
            if (s != null) { trail.addLast(s); used.add(s.ref.frame); while (s.at - trail.first().at > 3_000_000_000L) trail.removeFirst(); if (sight.tied(s)) tiedAt = System.nanoTime() }
        }
        if (seen == null) trace?.invoke("не впізнав: міст каже %.2f · %.2f°%s, найкращий збіг %.2f".format(pan, tilt, if (moving) ", їде" else "", sight.top))
        val s = seen ?: return
        onSeen?.invoke(s)
        seenAt = System.nanoTime()
        if (s.ref.trust) { if (follows == false) follows = true }                       // знову наша камера
        // ще не доведено, що це картинка нашої голови: мовчимо, хіба що вона стоїть там, де й думає міст
        else if (moving || abs(s.pan - pan) > 0.7f || abs(s.tilt - tilt) > 0.7f) return
        st.bridge.ptzSee(s.pan, s.tilt, ((System.nanoTime() - shot.at + LAG_NS) / 1_000_000).toInt())
    }

    // Поїхала вся картинка, а не хтось перейшов у кадрі
    private fun swept(a: EyeShot, b: EyeShot): Boolean { val (n, all) = Backdrop.still(a, b); return all >= 8 && n < maxOf(4f, all * 0.2f) }
    // На скільки градуси вільних відліків (опорні кадри, ще не зв’язані з точками банку) можуть розходитися з градусами банку; немає — невідомо
    private val slack = HashMap<Int, Float>()
    private fun slackOf(frame: Int) = if (frame == sight.frame) 0f else slack[frame] ?: 99f
    private fun apart(a: Int, b: Int) = if (a == b) 0f else minOf(99f, slackOf(a) + slackOf(b))

    // Чи вірити, що голова в [p], [t] (упізнали знімок [r]). Мірило — скільки вона проїхала за командами від останньої звірки ([guess], [path];
    // похибка розрахунку — кілька відсотків шляху): людина, яку веде оператор чи стеження, стоїть у кадрі, і кореляція впізнає її, а не залу —
    // голова «не рушала» б, хоч проїхала пів зали.
    private fun judge(r: SightRef, p: Float, t: Float, shot: EyeShot, known: Boolean, pan: Float, tilt: Float, speed: Float, hand: Boolean, calm: Boolean, guess: Guess?, path: Float): Int {
        if (!known) return Sight.MAYBE                    // прошивка до 24.12.2026 шляху не каже
        val a = r.pic; val same = r.focal == 0f || sight.focal == 0f || abs(sight.focal / r.focal - 1) < 0.03f
        val support = if (a == null || !same) Backdrop.Support.UNKNOWN
            else Backdrop.support(a, shot, -sight.scale * tan(Sight.rad(p - r.pan)), sight.scale * tan(Sight.rad(t - r.tilt)) * (shot.h * shot.srcW.toFloat() / (shot.srcH * shot.w)))
        val yes = support == Backdrop.Support.YES; val guest = System.nanoTime() - guestAt < 30_000_000_000L
        val own = guess?.takeIf { it.frame == r.frame }?.let { maxOf(abs(p - it.pan), abs(t - it.tilt)) } ?: 99f
        val err = if (hand && !calm) own else minOf(own, maxOf(abs(p - pan), abs(t - tilt)))
        val fast = 0.5f * speed; val idle = calm && path <= 1f
        val lim = when {
            yes && !hand && !guest && !idle -> 99f                                                     // програму могли штовхнути посеред ходу
            yes -> 0.7f + 0.12f * path + fast
            hand && !calm -> minOf(0.35f + 0.06f * path, 1f)
            hand || guest -> minOf(0.4f + 0.08f * path, 2f) + if (calm) 0f else 0.6f * fast
            calm -> 0.5f + 0.25f * path
            else -> 0.8f + 0.25f * path + fast
        }
        val ok = when {
            support == Backdrop.Support.LOCKED -> !hand && err <= 0.35f + 0.03f * path                  // збіглося лише одне місце кадру
            guess == null -> yes || !hand || calm                                                      // звіряти ще нема з чим
            // Інший відлік. Знаємо, як він зв’язаний з цим, — місце має бути там, куди доїхали: інакше впізнали не залу, а людину, яка стоїть у кадрі так
            // само, як стояла під час запису точки (25.12.2026: після стеження програма проходила точки на 12° убік)
            guess.frame != r.frame && guess.gap(r.frame) < 90f -> yes || maxOf(abs(p - guess.pan), abs(t - guess.tilt)) <= guess.gap(r.frame) + lim
            guess.frame != r.frame -> yes || !hand && r.point || err <= if (hand) 2f else 99f           // з пройденим не звірити
            err <= lim -> true
            // команд не було: або голову повернули рукою — тоді поїхала вся картинка, — або в кадрі хтось перейшов
            idle && !guest -> calmShot?.let { if (Backdrop.still(it, shot).second < 8) yes else swept(it, shot) } ?: true
            else -> false
        }
        if (!ok) {
            if (hand && (yes || support == Backdrop.Support.LOCKED) && own < 90f && err > 1.5f + 0.15f * path) guestAt = System.nanoTime()
            trace?.invoke("не вірю: картинка каже %.2f · %.2f°, за командами — на %.2f° інакше (шлях %.1f°, %s%s%s)".format(p, t, err, path, support, if (hand) ", ручка" else "", if (calm) ", стоїть" else ""))
        }
        else if (err > 1.5f) trace?.invoke("вірю: картинка каже %.2f · %.2f°, за командами — на %.2f° інакше (шлях %.1f°, %s, знімок %d, звірка %s%s%s%s)".format(p, t, err, path, support, r.frame, guess?.frame, if (r.point) ", точка" else "", if (hand) ", ручка" else "", if (calm) ", стоїть" else ""))
        return if (!ok) Sight.NO else if (yes) Sight.CERTAIN else Sight.MAYBE
    }

    // Фокусна невідома: масштаб — за одним поворотом. Кадр до нього, кадр після, кут — за розрахунком моста.
    private fun measure(shot: EyeShot, pan: Float, moving: Boolean) {
        if (moving) return
        val g = gauge
        if (g == null || abs(pan - g.pan) > 25f) { gauge = Gauge(pan, shot); return }
        val turned = pan - g.pan
        if (abs(turned) < 2f) return
        val cor = ua.bmpcc.control.core.Correlator()
        val s = cor.shift(cor.spectrum(g.shot), cor.spectrum(shot))
        gauge = Gauge(pan, shot)
        if (s.r > Sight.SURE && s.second < 0.7f && abs(s.dx) > 8f && s.dx * turned < 0f) prefs.set("sightK", Sight.scaleBy(s.dx, turned).toString())
    }
    /** Кільце зуму об’єктива без електроніки повернули — масштаб визначити наново. */
    fun forgetLens() { prefs.set("sightK", "0"); synchronized(sight) { gauge = null; sight.refs.removeAll { !it.point } } }

    /** Голова стоїть у [pan], [tilt] — так сказала людина. */
    fun here(pan: Float, tilt: Float) = synchronized(sight) { sight.here(pan, tilt); trail.clear(); mark = null }

    /** Вигляд з місця, де голова зараз стоїть (середнє кількох кадрів — менше шуму); null — картинки немає, вона чужа або голова їде. */
    suspend fun still(): EyeShot? {
        val c = st.head
        if (bound == null && hopeful) { wake(); for (i in 0 until 30) { if (bound != null && synchronized(recent) { recent.isNotEmpty() }) break; delay(100) } }     // ще не дивилась — зачекати на картинку
        val was = c.movedAt; val t0 = System.nanoTime()
        if (bound == null || state == SightState.ALIEN || c.streaming && (c.outPan != 0f || c.outTilt != 0f)) return null
        // кадр має бути знятий, коли голова вже стояла: 0,6 с після «стоп» вона ще докочується
        val from = if (was == 0L) t0 - 400_000_000L else maxOf(t0 - 400_000_000L, was + 600_000_000L) + LAG_NS
        var till = Long.MAX_VALUE
        fun got() = synchronized(recent) { recent.filter { it.at in from..till } }
        for (i in 0 until 16) {
            if (got().size >= 4) break
            delay(100)
            if (c.movedAt != was) { till = c.movedAt; break }                  // рушили далі — досить того, що встигли
        }
        val got = got()
        if (got.isEmpty()) return null
        return withContext(Dispatchers.Default) {
            val f = got[0]; val sum = IntArray(f.yuv.size)
            for (g in got) for (i in sum.indices) sum[i] += g.yuv[i].toInt() and 255
            EyeShot(f.w, f.h, f.srcW, f.srcH, ByteArray(sum.size) { (sum[it] / got.size).toByte() })
        }
    }
    val focal: Float get() = lens.focal
    /** Точка перевірена щойно: голова справді там, де думає міст. */
    val sure: Boolean get() = System.nanoTime() - seenAt < 1_000_000_000L

    private companion object {
        const val HZ = 8
        const val LAG_NS = 100_000_000L                      // від світла на сенсорі до кадру в програмі (камера, HDMI, карта)
        // ширина сенсора, мм (офіційні характеристики моделей); решта — як у Pocket 4K
        val SENSOR = listOf("p4k" to 18.96f, "p6k" to 23.10f, "cc6k" to 35.64f, "pyxis" to 35.64f, "ump12k" to 27.03f, "ump46" to 25.34f, "ubg2" to 13.056f, "ucine" to 35.64f)
    }
}
