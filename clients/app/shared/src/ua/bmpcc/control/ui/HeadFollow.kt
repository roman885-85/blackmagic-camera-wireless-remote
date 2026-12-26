// Стеження головою за об’єктом (24.12.2026, побажання: «добавь функция слежения за объектом»): на картинці показують
// людину чи предмет — і голова сама тримає їх у кадрі. 25.12 — «не только по распознаванию лица, но и по выделению объекта, также
// настройка режима слежения и положения головы при слежении»: кого вести, де в кадрі тримати, вільна зона, межі повороту, що робити,
// коли об’єкт зник. Усі налаштування діють одразу, і посеред стеження.
//
// Де об’єкт — каже RoiAnalyzer (обличчя чи обрис; той самий, що у слідкуючого фокуса, але свій екземпляр: фокус може тримати
// щось інше). Куди їхати — core/Follow.kt. Команди йдуть через HeadCtl.guide, тож ручка, стрілки й пульт завжди головніші:
// поки людина веде голову сама, стеження чекає, а тоді тримає об’єкт там, де його залишили.
package ua.bmpcc.control.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.bmpcc.control.core.AxisSpec
import ua.bmpcc.control.core.Backdrop
import ua.bmpcc.control.core.EyeShot
import ua.bmpcc.control.core.Follower
import ua.bmpcc.control.core.SHOT_LAG
import ua.bmpcc.control.core.bool
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** OFF — вимкнено; ARM — чекаємо, на кого покажуть; TAKE — захоплюємо; LEAD — ведемо; EDGE — об’єкт пішов за межу повороту: голова стоїть на ній;
 *  LOST — не видно; BACK — не видно, голова вертається на початок; HELD — голову веде людина; NOLINK — немає зв’язку з головою; NOPIC — немає кадрів. */
enum class FollowPhase { OFF, ARM, TAKE, LEAD, EDGE, LOST, BACK, HELD, NOLINK, NOPIC }

/** Свій колір стеження головою: рамку фокуса (бірюзову) з ним не сплутати. */
val FOLLOW_INK = Color(0xFF6EA8FF)

/** Журнал стеження головою (програма для комп’ютера пише його у файл разом із журналом фокуса). */
var followLog: (String) -> Unit = {}

object FollowPick {
    /** Людина під точкою ([x], [y] — частки кадру): її обличчя чи тіло під ним; кілька — ближча. null — людини тут не знайдено. */
    fun person(list: List<Face>, x: Float, y: Float, aspect: Float): Face? {
        fun dx(f: Face) = abs(x - f.cx) * aspect / f.h
        fun dy(f: Face) = (y - f.cy) / f.h
        return list.filter { it.h > 0f && (dy(it) in -0.9f..0.9f && dx(it) <= 1.1f || dy(it) in 0.9f..8f && dx(it) <= 1.9f) }.minByOrNull { dx(it) + 0.3f * max(0f, dy(it) - 0.9f) }
    }
    /** Найближче до точки обличчя, хоч би як далеко (режим «лише людей»). */
    fun near(list: List<Face>, x: Float, y: Float, aspect: Float): Face? = list.filter { it.h > 0f }.minByOrNull { hypot((x - it.cx) * aspect, y - it.cy) }
}

class FollowCtl(private val st: AppState) {
    var phase by mutableStateOf(FollowPhase.OFF); private set
    val active: Boolean get() = phase != FollowPhase.OFF
    /** Чи вміє це тут узагалі (кадри має лише програма для комп’ютера). */
    val can: Boolean get() = VideoHost.backend?.canFollow == true
    /** Кого ведемо (завдання для RoiAnalyzer); null — ще не показали. */
    var roi by mutableStateOf<Roi?>(null); private set
    /** Кого вести: 0 — що натиснули (людину — за обличчям, решту — за виглядом); 1 — лише людей; 2 — предмет, облич не шукаємо. Обведене рамкою ведемо завжди. */
    var who by mutableIntStateOf(pref("hfWho", 0, 2)); private set
    /** Де тримати: 0 — там, де об’єкт зараз; 1 — по центру (обличчя — трохи вище); 2 — у вибраному місці ([place]). */
    var keep by mutableIntStateOf(pref("hfKeep", 0, 2)); private set
    var place by mutableStateOf(st.prefs.get("hfPlace")?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 2 }?.let { inside(Offset(it[0], it[1])) } ?: Offset(1 / 3f, 0.4f)); private set
    /** Характер: 0 — спокійно, 1 — звичайно, 2 — швидко. */
    var style by mutableIntStateOf(pref("hfStyle", 1, 2)); private set
    /** Вільна зона: поки об’єкт у ній, голова стоїть. 0 — мала, 1 — середня, 2 — велика. */
    var free by mutableIntStateOf(pref("hfFree", 0, 2)); private set
    /** 0 — обидві осі, 1 — лише ліворуч-праворуч, 2 — лише вгору-вниз. */
    var axes by mutableIntStateOf(pref("hfAxes", 0, 2)); private set
    /** Як далеко від початку можна повертати: номер у [LIMITS]. */
    var limit by mutableIntStateOf(pref("hfLimit", LIMITS.lastIndex, LIMITS.lastIndex)); private set
    /** Об’єкт зник: 0 — чекати на місці, 1 — повернутись туди, звідки почали. */
    var gone by mutableIntStateOf(pref("hfGone", 0, 1)); private set
    /** Фокус: 1 — тримати на тому, кого веде голова; 0 — не чіпати. */
    var focus by mutableIntStateOf(pref("hfFocus", 1, 1)); private set
    fun changeWho(v: Int) { who = v; save("hfWho", v) }
    fun changeKeep(v: Int) { keep = v; save("hfKeep", v); spot()?.let(::put) }
    fun changePlace(o: Offset) { place = inside(o); st.prefs.set("hfPlace", "%.3f,%.3f".format(java.util.Locale.ROOT, place.x, place.y)); changeKeep(2) }
    fun changeStyle(v: Int) { style = v; save("hfStyle", v) }
    fun changeFree(v: Int) { free = v; save("hfFree", v) }
    fun changeAxes(v: Int) { axes = v; save("hfAxes", v) }
    fun changeLimit(v: Int) { limit = v; save("hfLimit", v) }
    fun changeGone(v: Int) { gone = v; save("hfGone", v) }
    fun changeFocus(v: Int) { focus = v; save("hfFocus", v); if (v == 0) st.af.leave() else if (!st.af.led) focusOn() }
    private fun save(k: String, v: Int) = st.prefs.set(k, v.toString())
    private fun pref(k: String, def: Int, max: Int) = st.prefs.get(k)?.toIntOrNull()?.takeIf { it in 0..max } ?: def

    /** Де зараз тримаємо (частки кадру) — мітка на картинці; null — не ведемо. */
    var mark by mutableStateOf<Offset?>(null); private set
    /** Мітку тягнуть пальцем чи мишею: де вона просто зараз. */
    var pull by mutableStateOf<Offset?>(null)
    /** Мітку перетягли: голова ставить об’єкт сюди. Вибране місце запам’ятовується; «де зараз» — лише до кінця цього стеження. */
    fun moveMark(o: Offset) { pull = null; if (!active) return; if (keep == 0) put(o) else changePlace(o) }
    private fun put(o: Offset) { val p = inside(o); follower?.aim(p.x, p.y) ?: return; mark = p; followLog("тримаю на %.2f · %.2f".format(p.x, p.y)) }
    private fun spot(): Offset? = when (keep) {
        1 -> Offset(0.5f, if (roi?.shape == AfShape.FACE) FACE_Y else 0.5f)
        2 -> place
        else -> analyzer()?.let { an -> an.stat?.takeIf { it.seq == an.seq && !it.lost } }?.let { Offset(it.cx, it.cy) }
    }

    private var gen = 0
    private var job: Job? = null
    private var sent = 0L to 0L                          // скільки пакетів голова підтвердила й не підтвердила до початку стеження
    /** Стенди: де розрахунок зараз (пан, нахил: ступінь, відхилення °, швидкість об’єкта °/с). */
    var follower: Follower? = null; private set

    init { st.head.onTaken = { program -> if (active) end(s(if (program) "hf_end_prog" else "hf_end_stop"), err = program, stop = !program) } }

    private fun analyzer(): RoiAnalyzer? = st.video.session?.takeIf { it.state == "running" }?.follower
    private fun headReady(): Boolean = st.bridge.online && st.head.status.let { it.isEmpty() || it.bool("ready") }

    /** Голова вже веде, а не чекає, кого виберуть. */
    val leading: Boolean get() = active && phase != FollowPhase.ARM && phase != FollowPhase.TAKE
    /** Чому фокуса на ньому не тримаємо, словами; порожньо — тримаємо, не просили або навели деінде. */
    var noFocus by mutableStateOf(""); private set
    /**
     * Фокус — на того, кого веде голова (25.12.2026, побажання: «При слежении за объектом или человечком, фокус не должен теряться»). Окремо
     * вмикати нічого не треба: повели — тримаємо. Так само — коли натиснули на слова про фокус у плашці.
     */
    fun focusOn() {
        val an = analyzer(); if (an == null || !leading) return
        noFocus = st.af.lead(an, roi?.shape == AfShape.FACE) { follower?.let { hypot(it.pan.speed, it.tilt.speed) } ?: 0f } ?: ""
        if (noFocus.isNotEmpty()) followLog("фокуса не тримаю: $noFocus")
    }

    /** Кнопка «Стеження головою». */
    fun toggle() { if (active) end(s("hf_end_stop"), err = false) else arm() }
    /** Вести іншого: голова стає, на картинці знову вибирають. */
    fun another() { end(null, err = false); arm() }

    private fun arm() {
        val why = when {
            !can || st.video.deviceId.isEmpty() -> "hf_no_video"
            !headReady() -> "hf_no_head"
            st.head.running -> "hf_running"
            else -> null
        }
        if (why != null) { if (why == "hf_no_video" && st.mode != "shoot") st.go("shoot"); st.say(s(why), true); return }
        if (st.mode != "shoot") st.go("shoot")
        val my = ++gen
        roi = null; phase = FollowPhase.ARM
        // Обличчя шукаємо вже зараз — щоб на мить натискання знати, де люди. Забули вибрати — вимикаємось самі
        job?.cancel(); job = st.scope.launch {
            var t0 = System.nanoTime()
            while (gen == my && phase == FollowPhase.ARM) {
                val an = analyzer()                      // картинка могла ще не відкритись: щойно перейшли на «Зйомку»
                if (who != 2) an?.lookForFaces()
                if (st.dialog != null) t0 = System.nanoTime()        // саме вибирають, як вести, — не поспішаємо
                if (System.nanoTime() - t0 > (if (an == null) OPEN_NS else ARM_NS)) { end(if (an == null) s("hf_no_video") else null); return@launch }
                delay(80)
            }
        }
    }

    /** На картинці показали, кого вести: точка — частки кадру. */
    fun tap(x: Float, y: Float) { if (phase == FollowPhase.ARM) take(Roi(x, y, track = true, shape = AfShape.OBJECT, find = true), who != 2) }
    /** Обвели рамкою: ведемо саме цю частину картинки. */
    fun drawn(r: Rect) {
        val asp = st.video.session?.aspect?.takeIf { it > 0f } ?: return
        if (r.height < AF_MIN && r.width * asp < AF_MIN) { tap(r.center.x, r.center.y); return }
        if (phase == FollowPhase.ARM) take(Roi(r.center.x, r.center.y, (r.width * asp).coerceIn(AF_MIN, AF_MAX_W), r.height.coerceIn(AF_MIN, AF_MAX), track = true, shape = AfShape.ZONE), false)
    }

    private fun take(want: Roi, look: Boolean) {
        val an = analyzer() ?: run { end(s("hf_end_video")); return }
        val my = ++gen
        phase = FollowPhase.TAKE; roi = want
        job?.cancel(); job = st.scope.launch {
            val first = grab(an, want, look, my) ?: run { if (gen == my) { st.say(s(if (look && who == 1) "hf_noface" else "hf_fail"), true); phase = FollowPhase.OFF; arm() }; return@launch }
            if (gen == my) lead(an, first, my)
        }
    }

    /** Захопити: людину — за обличчям, решту — за обрисом. Повертає перший вимір; null — не вдалося. */
    private suspend fun grab(an: RoiAnalyzer, want: Roi, look: Boolean, my: Int): RoiStat? {
        val asp = st.video.session?.aspect?.takeIf { it > 0f } ?: return null
        suspend fun first(r: Roi, ms: Long): RoiStat? {
            roi = r; an.roi = r
            val t0 = System.nanoTime()
            while (gen == my && System.nanoTime() - t0 < ms * 1_000_000L) { an.stat?.takeIf { it.seq == an.seq }?.let { return it }; delay(20) }
            return null
        }
        val finder = an.finder
        if (look && finder != null) {
            val t0 = System.nanoTime()
            var face: Face? = null
            while (gen == my) {
                an.lookForFaces()
                val res = finder.latest?.takeIf { it.fresh(900) }
                if (res != null) { face = FollowPick.person(res.list, want.cx, want.cy, asp) ?: if (who == 1) FollowPick.near(res.list, want.cx, want.cy, asp) else null; if (face != null || who != 1) break }
                if (System.nanoTime() - t0 > (if (who == 1) 2_500_000_000L else 1_500_000_000L)) break       // пошук облич ще не прокинувся — беремо обрис
                delay(40)
            }
            if (gen != my) return null
            if (face != null) first(Roi(face.cx, face.cy, track = true, shape = AfShape.FACE, find = true), 5000)?.takeIf { it.found }?.let { return it }
        }
        if (look && who == 1) return null
        // Темно чи гладка стіна: рамка стояла б на місці, хоч би куди пішла людина, а напис казав би «голова веде»
        return first(want, 2500)?.takeIf { !it.plain || BLIND }
    }

    private suspend fun lead(an: RoiAnalyzer, first: RoiStat, my: Int) {
        val ctl = st.head
        val f = Follower(AxisSpec.PAN.taught(ctl.speedTable.getOrNull(0)), AxisSpec.TILT.taught(ctl.speedTable.getOrNull(1))); follower = f
        val face = roi?.shape == AfShape.FACE
        f.lens(st.sight.scale, st.video.session?.aspect ?: 0f)
        put(if (keep == 0) Offset(first.cx, first.cy) else spot()!!)
        followLog("веду ${if (face) "людину" else if (roi?.shape == AfShape.ZONE) "обведене" else if (first.found) "предмет" else "ділянку"} з місця %.2f · %.2f, тримаю на %.2f · %.2f, кадр %.1f°".format(first.cx, first.cy, f.ax, f.ay, f.wide))
        var last = 0L                                    // який кадр уже враховано
        var held = false; var quiet = 0L                 // ручку тримають; коли відпустили
        var bad = 0L                                     // відколи не ведемо (не видно, немає зв’язку чи кадрів)
        var polling = false
        var cut = false; var sure = System.nanoTime()    // команди до голови не доходять; коли ми востаннє були певні, що доходять
        var deaf = false; var deafFrom = 0L              // міст шле, а голова по радіо не відповідає; відколи вона стоїть
        var hears = false                                // не відповідає, але їде, куди кажемо: губляться самі підтвердження
        var moveFrom = 0L; var odd = 0L                  // відколи голова їде без спинки; відколи їде, а картинка стоїть
        sent = ctl.radio
        // Початок: місце, де голову лишила людина, — від нього межі, туди й вертаємось. Рахуємо за мостом (його поправляє картинка), а як він
        // раптом каже зовсім інше (перезапустився) — за самими командами
        var fromP = 0f; var fromT = 0f; var (atP, atT) = ctl.whereNow()
        fun left(): Pair<Float, Float> {
            val p = fromP - f.pan.way; val q = fromT - f.tilt.way; val (x, y) = ctl.whereNow()
            return if (abs(atP - x - p) < 12f && abs(atT - y - q) < 8f) atP - x to atT - y else p to q
        }
        var missAt = 0L; var home = false; var went = 0L     // відколи не видно; вертаємось на початок; коли голова востаннє їхала
        var edgeAt = 0L                                  // коли голова востаннє впиралась у межу повороту
        var blind = 0; var hits = 0                      // скільки кадрів об’єкта не було видно; скільки поспіль його знову впізнають
        val guard = Guard(); st.sight.also = guard::shot
        phase = FollowPhase.LEAD
        if (focus == 1) focusOn()
        while (gen == my) {
            val t = System.nanoTime()
            val ses = st.video.session
            if (ses?.follower !== an) { end(s("hf_end_video")); return }
            if (ctl.running) { end(s("hf_end_prog"), stop = false); return }
            // стан голови: екрани опитують міст самі, а коли їх не видно — ми (потрібно знати, чи голова відповідає й чи не пішла програма). Голові
            // кажуть їхати, а картинка цього не показує — питаємо частіше: лише за підтвердженнями видно, вперлася вона чи не чує нас
            if (f.idle) moveFrom = 0L else if (moveFrom == 0L) moveFrom = t
            val gap = when { ctl.answers == false -> if (hears) 1000L else 500L; odd != 0L || !f.idle && guard.since != 0L -> 400L; !f.idle && t - max(an.obeyed, moveFrom) > TRY_NS -> 1000L; else -> Long.MAX_VALUE }
            if (!polling && System.currentTimeMillis() - ctl.statusAt > min(if (gap == Long.MAX_VALUE) gap else st.bridge.rest(gap), ctl.pollGap() + 300)) {
                polling = true; val hail = deaf; st.scope.launch { runCatching { if (hail) ctl.hail() else ctl.poll() }; polling = false }
            }
            val stat = an.stat?.takeIf { it.seq == an.seq }
            val pic = stat != null && t - stat.at < 700_000_000L
            // Міст замовк. Чи голова нас чує, видно з картинки: їде, куди кажемо, — загубились лише його відповіді, ведемо далі (25.12.2026 на
            // справжньому мосту такої тиші було по 1–1,5 с, і людина за цей час виходила мало не за кадр). Не їде — команди теж не доходять, за
            // мить вона стане сама («мертва рука»): рахуємо, що стоїть, і не женемо її наосліп, коли міст озветься
            st.bridge.keen()
            val hush = st.bridge.silentMs; val mute = hush > (if (st.bridge.linkActive) 700 else 1500)
            if (!mute) { cut = false; sure = t }
            else if (!cut) {
                sure = max(sure, if (f.idle) t else an.obeyed)       // стоїть — перевіряти ще нічого
                if (t - sure > TRY_NS || hush > 2000 && t - an.obeyed > TRY_NS) { cut = true; f.halt(t / 1e9, min(t, sure + DEAD_NS) / 1e9) }
            }
            // Міст чути, а голова на його пакети не відповідає: радіо заглушено або її вимкнено. Картинка тоді теж стоїть, але це не край і не чужа
            // камера: стоїмо й гукаємо голову, а щойно відгукнеться — ведемо далі. Їде, куди кажемо, — загубились самі відповіді ([hears]). До 2.2.11
            // (25.12.2026) про тишу дізнавались раз на 3 с, і за цей час стеження вимикалось: «голова їде, а картинка — ні»
            if (ctl.answers != false) hears = false else if (!hears && an.obeyed - ctl.deafAt > TRY_NS) { hears = true; followLog("голова не підтверджує команд, але їде, куди кажемо: веду за картинкою") }
            val alone = ctl.answers == false && if (hears) !f.idle && t - max(an.obeyed, moveFrom) > TRY_NS else t - an.obeyed > REST_NS
            if (alone && !deaf) {
                deafFrom = min(t, if (guard.since != 0L) guard.since else max(an.obeyed, ctl.deafAt)); f.halt(t / 1e9, deafFrom / 1e9)
                followLog("голова не відповідає по радіо (%.1f с): стою й гукаю її".format((t - deafFrom) / 1e9))
            } else if (deaf && !alone) followLog((if (ctl.answers == true) "голова знову відповідає: мовчала %.1f с" else "міст перезапустився, чи чує голова — невідомо (мовчала %.1f с): пробую вести").format((t - deafFrom) / 1e9))
            if (alone) hears = false; deaf = alone
            val link = headReady() && !deaf && !cut
            // Після втрати один «впізнаний» кадр ще нічого не вартий: шаблон на мить збігається і з порожнім тлом, а голова через це кидала б
            // повертатись на початок. Віримо, коли впізнають стільки кадрів поспіль, скільки не бачили (не більше ніж [SURE])
            if (stat != null && stat.at != last) {
                if (stat.lost) { blind++; hits = 0 } else if (blind > 0) { hits = if (stat.match >= Tracker.LOST) hits + 1 else 0; if (hits >= min(blind, SURE)) { blind = 0; hits = 0 } }
            }
            val seen = pic && !stat!!.lost && blind == 0
            if (ctl.held) { if (!held) { held = true; f.lost() }; quiet = t }
            else if (held && t - quiet > REST_NS && (seen || t - quiet > 3_000_000_000L)) { held = false; fromP = f.pan.way; fromT = f.tilt.way; ctl.whereNow().let { (p, q) -> atP = p; atT = q }; if (seen) put(Offset(stat!!.cx, stat.cy)) }       // залишили там, де він тепер, — там і тримаємо
            // Зник надовше — вертаємось на початок, якщо так просили: він, мабуть, вийде там, де й був
            if (seen || held || !link || !pic) missAt = 0L else if (missAt == 0L) missAt = t
            val back = gone == 1 && missAt != 0L && t - missAt > BACK_NS && (home || !st.af.seeking)       // саме наводимо фокус — може, не видно лише тому, що розмито
            if (back != home) { home = back; f.lost(); went = t }
            if (stat != null && stat.at != last) {
                last = stat.at
                if (!seen || held || !link) { if (!home) f.lost() } else f.see(stat.at / 1e9 - SHOT_LAG, stat.cx, stat.cy)
            }
            val (toP, toT) = left()
            if (home) f.home(t / 1e9, toP, toT)
            f.style = style; f.free = free; f.across = axes != 2; f.vertical = axes != 1; f.lens(st.sight.scale, ses.aspect)
            f.range(f.pan.way + toP, f.tilt.way + toT, LIMITS[limit], min(LIMITS[limit], FAR_TILT))
            if (cut) ctl.guide(0f, 0f)
            else if (!ctl.busy) { f.tick(t / 1e9, st.bridge.moveDelay, (seen || home) && link && !held, if (!st.bridge.linkActive) 0.8f else if (mute) 0.6f else 0.25f); ctl.guide(f.pan.step / 8f, f.tilt.step / 8f) }
            guard.note(t, f.pan.way, f.tilt.way, link && !held, stat?.takeIf { seen }, ses.aspect, st.sight.scale)

            if (f.capped && seen) edgeAt = t; if (!f.idle) went = t
            val was = phase
            phase = when { !link && (!cut || hush > 2000) -> FollowPhase.NOLINK; !pic -> FollowPhase.NOPIC; held -> FollowPhase.HELD; home && t - went < REST_NS -> FollowPhase.BACK; !seen -> FollowPhase.LOST
                edgeAt != 0L && t - edgeAt < REST_NS -> FollowPhase.EDGE; else -> FollowPhase.LEAD }
            if (phase != was) followLog(when (phase) { FollowPhase.LEAD -> "веду далі"; FollowPhase.LOST -> "не видно: голова стоїть, чекаю"; FollowPhase.HELD -> "голову веде людина"; FollowPhase.EDGE -> "об’єкт пішов за межу повороту: стою на ній"
                FollowPhase.BACK -> "не видно: вертаюсь на початок"; FollowPhase.NOLINK -> "немає зв’язку з головою"; else -> "немає кадрів" })
            if (phase == FollowPhase.LEAD || phase == FollowPhase.HELD || phase == FollowPhase.EDGE || phase == FollowPhase.BACK) bad = 0L else if (bad == 0L) bad = t
            else if (t - bad > WAIT_NS) { end(s(when (phase) { FollowPhase.LOST -> "hf_end_lost"; FollowPhase.NOLINK -> "hf_end_link"; else -> "hf_end_video" })); return }
            // Картинка стоїть, хоч голові кажуть їхати: край, її притримали чи це чужа камера — але лише якщо голова нас тим часом чула. Ще не знаємо
            // напевно — за мить скаже міст ([gap]); мовчить і він довше за [PROOF_NS] — далі наосліп не ведемо
            if (f.stuck == null && !guard.stuck) odd = 0L
            else {
                if (odd == 0L) odd = t
                if (!ctl.acks || ctl.heardAt >= (if (guard.stuck) guard.from else odd - 2_000_000_000L) || t - odd > PROOF_NS) { end(s("hf_end_alien")); return }
            }
            if (abs(f.pan.way - fromP) > FAR_PAN + 10 || abs(f.tilt.way - fromT) > FAR_TILT + 10) { end(s("hf_end_far")); return }       // межі мали спинити раніше; це — запобіжник
            delay(40)
        }
    }

    // Голова їде, а все довкола об’єкта в кадрі стоїть: вперлася в край, її притримали або це картинка з іншої камери. Вести далі
    // наосліп не можна. Самого об’єкта не питаємо — він у кадрі й має стояти на місці.
    private class Guard {
        private class Way(val at: Long, val p: Float, val t: Float)
        private val ways = ArrayDeque<Way>(); private var was: Pair<EyeShot, Way>? = null; private var n = 0; private var total = 0f
        private var ok = false; private var x = 0.5f; private var y = 0.5f; private var half = 0f; private var top = 0f; private var scale = 0f
        private var last = 0L                            // початок останнього проміжку, коли картинка стояла
        /** Відколи картинка стоїть, хоч голові кажуть їхати (System.nanoTime); 0 — їде. */
        @Volatile var since = 0L; private set
        /** [stuck]: якщо голова чула нас після цієї миті, вона справді вперлася. */
        @Volatile var from = 0L; private set
        @Volatile var stuck = false; private set
        private fun clear() { n = 0; total = 0f; since = 0L; last = 0L; stuck = false }
        @Synchronized fun note(at: Long, p: Float, t: Float, good: Boolean, s: RoiStat?, aspect: Float, scale: Float) {
            ways.addLast(Way(at, p, t)); while (ways.size > 60) ways.removeFirst()
            if (!good) { was = null; clear() }; ok = good && s != null; this.scale = scale
            if (s != null) { x = s.cx; y = s.cy; half = max(s.w * 1.8f, 0.12f) / aspect.coerceAtLeast(0.2f); top = s.cy - s.h * 1.3f }
        }
        @Synchronized fun shot(s: EyeShot) {
            if (!ok || ways.isEmpty()) { was = null; return }
            val at = s.at - (SHOT_LAG * 1e9).toLong(); val i = ways.indexOfLast { it.at <= at }; if (i < 0) return
            val w = ways[i]; val q = was; if (q == null || s.at - q.first.at > 3_000_000_000L) { was = s to w; return }
            val d = abs(w.p - q.second.p) + abs(w.t - q.second.t)
            if (s.at - q.first.at < 250_000_000L || d < 0.8f && (scale <= 0f || scale * d * 0.01745f < 8f)) return
            val (still, all) = Backdrop.still(q.first, s) { u, v -> abs(u - x) < half && v > top }
            was = s to w
            if (all < 8) return                                  // темно чи гладка стіна — судити нема з чого
            if (still < all * 0.8f) { clear(); return }
            val start = q.first.at - (SHOT_LAG * 1e9).toLong()
            if (n++ == 0) since = start; total += d
            if (!stuck && n >= 4 && total >= 3f && at - since > 1_600_000_000L) { from = last; stuck = true }
            last = start
        }
    }

    /** Кінець стеження: [msg] — чому (null — мовчки); [stop] = false — голову вже забрала програма. */
    fun end(msg: String?, err: Boolean = true, stop: Boolean = true) {
        gen++; job?.cancel(); job = null
        val led = phase != FollowPhase.ARM && phase != FollowPhase.OFF
        if (led) st.head.let { c -> val (p, q) = c.whereNow(); val (ok, lost) = c.radio
            followLog("кінець: ${msg ?: "—"} · голова на %.1f · %.1f°, радіо: підтверджено %d, без відповіді %d".format(p, q, ok - sent.first, lost - sent.second)) }
        st.af.leave(); noFocus = ""                     // кільце лишається, де було
        st.video.session?.follower?.roi = null; st.sight.also = null
        st.head.guideEnd(stop)
        phase = FollowPhase.OFF; roi = null; follower = null; mark = null; pull = null
        if (msg != null && (led || err)) st.say(msg, err)
    }

    /** Для знімків екрана: показати стан без камери й голови. */
    fun demo(z: Roi?, p: FollowPhase, at: Offset? = null) { roi = z; phase = p; mark = at }

    companion object {
        private const val SURE = 6                       // кадрів поспіль: об’єкт справді повернувся
        private const val EDGE = 0.14f                   // ближче до краю кадру об’єкт не тримаємо: найменший крок — і він за кадром
        /** Місце, де об’єкт ще можна тримати. */
        fun inside(o: Offset) = Offset(o.x.coerceIn(EDGE, 1 - EDGE), o.y.coerceIn(EDGE, 1 - EDGE))
        /** Поруч із третинами й серединою кадру — рівно на них. */
        fun snap(o: Offset, near: Float): Offset {
            fun f(v: Float) = LINES.firstOrNull { abs(it - v) < near } ?: v
            return inside(Offset(f(o.x), f(o.y)))
        }
        val LINES = listOf(1 / 3f, 0.5f, 2 / 3f)
        private const val FACE_Y = 0.36f
        /** Межі повороту від початку, ° (останнє — «без меж»: далі ніж на стільки голова однаково не заїде). */
        val LIMITS = floatArrayOf(15f, 30f, 60f, 100f)
        const val BACK_NS = 3_000_000_000L               // стільки чекаємо на місці, перш ніж вертатись на початок
        const val REST_NS = 700_000_000L                 // після ручки: голова докотилась, картинка наздогнала
        const val TRY_NS = 1_000_000_000L                // міст мовчить: за стільки по картинці видно, чи голова рушила (найтихіша ступінь думає 0,35 с)
        const val DEAD_NS = 400_000_000L                 // а якщо не чує — за стільки стає сама
        const val WAIT_NS = 30_000_000_000L              // стільки чекаємо на зниклого; далі голова не має рушати несподівано для всіх
        const val PROOF_NS = 3_000_000_000L              // картинка стоїть, а чи чує нас голова — невідомо: довше наосліп не ведемо
        const val ARM_NS = 90_000_000_000L; const val OPEN_NS = 10_000_000_000L
        const val FAR_PAN = 100f; const val FAR_TILT = 35f
        val BLIND = System.getProperty("bmpcc.blind") != null       // лише для перевірок у темному залі: вести й те, чого не видно
    }
}

/** Стан словом і кольором. */
fun followText(p: FollowPhase): Pair<Color, String> = when (p) {
    FollowPhase.ARM -> FOLLOW_INK to s("hf_arm_short")
    FollowPhase.TAKE -> Pal.amber to s("hf_take")
    FollowPhase.LEAD -> FOLLOW_INK to s("hf_lead")
    FollowPhase.EDGE -> Pal.amber to s("hf_edge")
    FollowPhase.LOST -> Pal.amber to s("hf_lost")
    FollowPhase.BACK -> Pal.amber to s("hf_back")
    FollowPhase.HELD -> Pal.dim to s("hf_held")
    FollowPhase.NOLINK -> Pal.rec to s("hf_nolink")
    FollowPhase.NOPIC -> Pal.rec to s("hf_nopic")
    FollowPhase.OFF -> Pal.dim to ""
}

private fun Rect.common(o: Rect) = maxOf(0f, minOf(right, o.right) - maxOf(left, o.left)) * maxOf(0f, minOf(bottom, o.bottom) - maxOf(top, o.top))

/**
 * Вільне місце для плашки [w]×[h] на полі [area]: не під блоками керування ([busy]), не на обличчях ([shy]), якнайближче до [home].
 * Теперішнє місце ([now]) лишається, поки воно не гірше: плашка не стрибає за кожним рухом.
 */
internal fun freeSpot(area: Rect, w: Float, h: Float, busy: Collection<Rect>, shy: List<Rect>, home: Offset, now: Offset?, step: Float): Offset {
    val x1 = (area.right - w).coerceAtLeast(area.left); val y1 = (area.bottom - h).coerceAtLeast(area.top)
    fun cost(o: Offset): Float {
        val r = Rect(o, Size(w, h)); var c = 0f
        for (b in busy) c += 4f * r.common(b) / (w * h)
        for (f in shy) c += r.common(f) / (f.width * f.height).coerceAtLeast(1f)
        return c
    }
    fun far(o: Offset) = (o - home).getDistance() / (area.width + area.height) * 0.3f
    var best = Offset(home.x.coerceIn(area.left, x1), home.y.coerceIn(area.top, y1)); var least = cost(best) + far(best)
    var y = area.top
    while (y <= y1) { var x = area.left; while (x <= x1) { val o = Offset(x, y); val f = far(o); if (f < least) { val c = cost(o) + f; if (c < least) { least = c; best = o } }; x += step }; y += step }
    val stay = now?.let { Offset(it.x.coerceIn(area.left, x1), it.y.coerceIn(area.top, y1)) } ?: return best
    return if (cost(stay) <= cost(best) + 0.12f) stay else best
}

/** Плашка, що сама тримається вільного місця (див. [freeSpot]) і переїжджає м’яко. */
@Composable
private fun Floating(area: Rect, busy: Collection<Rect>, shy: List<Rect>, home: (IntSize) -> Offset, content: @Composable () -> Unit) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val at = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var goal by remember { mutableStateOf<Offset?>(null) }
    val step = with(LocalDensity.current) { 10.dp.toPx() }
    if (size != IntSize.Zero) {
        val next = freeSpot(area, size.width.toFloat(), size.height.toFloat(), busy, shy, home(size), goal, step)
        LaunchedEffect(next) { val first = goal == null; goal = next; if (first) at.snapTo(next) else at.animateTo(next, tween(260)) }
    }
    Box(Modifier.offset { IntOffset(at.value.x.roundToInt(), at.value.y.roundToInt()) }.onSizeChanged { size = it }.graphicsLayer { alpha = if (goal == null) 0f else 1f }) { content() }
}

/** Рамка об’єкта, якого веде голова, і підказка, поки його не вибрано. [badge] — картинка сама по собі; [over] — блоки, що лежать поверх неї. */
@Composable
fun FollowOverlay(st: AppState, modifier: Modifier, badge: Boolean, over: Board? = null) {
    val hf = st.follow
    if (!hf.active) return
    val ses = st.video.session ?: return
    val an = ses.follower ?: return
    val z = hf.roi
    val arm = hf.phase == FollowPhase.ARM
    var faces by remember(an) { mutableStateOf<List<Face>>(emptyList()) }
    if (arm) LaunchedEffect(an) { while (true) { faces = if (hf.who == 2) emptyList() else an.finder?.latest?.takeIf { it.fresh(1500) }?.list ?: emptyList(); delay(80) } }
    var live by remember(z) { mutableStateOf<RoiStat?>(null) }
    if (z != null) LaunchedEffect(z, an) { while (true) { withFrameNanos { }; an.stat?.let { if (it.seq == an.seq) live = it } } }
    val side = remember(z) { intArrayOf(0) }                          // з якого боку рамки стоїть плашка
    val beat by rememberInfiniteTransition(label = "hf").animateFloat(0.45f, 1f, infiniteRepeatable(tween(620), RepeatMode.Reverse), label = "hfb")
    val (ink, _) = followText(hf.phase)
    var origin by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(modifier.onGloballyPositioned { origin = it.positionInWindow() }) {
        val wpx = constraints.maxWidth.toFloat(); val hpx = constraints.maxHeight.toFloat()
        val fr = frameRect(wpx, hpx, ses.aspect, st.video.fill)
        val near = with(LocalDensity.current) { 6.dp.toPx() }
        val field = (over?.field?.translate(-origin) ?: Rect(0f, 0f, wpx, hpx)).let { if (it.width > 40f && it.height > 40f) it.deflate(near) else Rect(0f, 0f, wpx, hpx) }
        val busy = over?.seen?.values?.map { it.translate(-origin) }.orEmpty()
        val cur = live
        val cx = fr.left + (cur?.cx ?: z?.cx ?: 0.5f) * fr.width; val cy = fr.top + (cur?.cy ?: z?.cy ?: 0.5f) * fr.height
        val face = z?.shape == AfShape.FACE
        val grow = if (face) 1.5f else 1.06f                       // рамка — трохи ширша за рамку фокуса: обидві видно й на одному обличчі
        val zw = (cur?.w ?: z?.w ?: 0f) * fr.height * grow; val zh = (cur?.h ?: z?.h ?: 0f) * fr.height * grow
        Canvas(Modifier.fillMaxSize()) {
            if (arm) for (f in faces) {
                val fw = f.w * fr.height * 1.25f; val fh = f.h * fr.height * 1.25f
                val at = Offset(fr.left + f.cx * fr.width - fw / 2, fr.top + f.cy * fr.height - fh / 2); val round = CornerRadius(6.dp.toPx())
                drawRoundRect(Color.Black.copy(alpha = 0.4f), at, Size(fw, fh), round, style = Stroke(3.5.dp.toPx()))
                drawRoundRect(FOLLOW_INK, at, Size(fw, fh), round, style = Stroke(1.5.dp.toPx()))
            }
            if (z == null) return@Canvas
            hf.mark?.let { drawPlace(hf, fr, hf.pull ?: it, hf.pull != null) }
            val a = if (hf.phase == FollowPhase.TAKE || hf.phase == FollowPhase.LOST || hf.phase == FollowPhase.BACK) beat else 1f
            val c = ink.copy(alpha = a); val hw = zw / 2; val hh = zh / 2; val l = minOf(minOf(zw, zh) * 0.28f, 30.dp.toPx()); val sw = 2.5.dp.toPx()
            fun corner(x: Float, y: Float, dx: Float, dy: Float) {
                for ((col, w) in listOf(Color.Black.copy(alpha = 0.45f * a) to sw + 2.dp.toPx(), c to sw)) {
                    drawLine(col, Offset(x, y), Offset(x + dx * l, y), w, StrokeCap.Round); drawLine(col, Offset(x, y), Offset(x, y + dy * l), w, StrokeCap.Round)
                }
            }
            corner(cx - hw, cy - hh, 1f, 1f); corner(cx + hw, cy - hh, -1f, 1f); corner(cx - hw, cy + hh, 1f, -1f); corner(cx + hw, cy + hh, -1f, -1f)
        }
        val wide = with(LocalDensity.current) { field.width.toDp() }
        val slim = wide < 440.dp                                    // вузьке вікно: підказка — одним рядком, «кого вести» — у ⚙: інакше вона закриває саму картинку
        if (arm) Floating(field, busy, faces.map { f ->
            val fw = f.w * fr.height * 1.4f; val fh = f.h * fr.height * 1.4f; Rect(Offset(fr.left + f.cx * fr.width - fw / 2, fr.top + f.cy * fr.height - fh / 2), Size(fw, fh))
        }, home = { z -> Offset(field.center.x - z.width / 2f, if (badge) field.bottom - z.height - near * 6 else field.center.y - z.height / 2f) }) { Column(Modifier.widthIn(max = minOf(460.dp, wide))
            .clip(RoundedCornerShape(12.dp)).background(Color(0xD90E1420)).border(1.dp, FOLLOW_INK.copy(alpha = 0.7f), RoundedCornerShape(12.dp)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pulse(FOLLOW_INK, 9.dp)
                Text(s(if (slim) "hf_arm_short" else "hf_arm${hf.who}"), color = Pal.text, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f, fill = !slim))
                if (slim) ChipBtn("settings", s("hf_set_h"), 32.dp) { openFollowSettings(st) }
                ChipBtn("x", s("hf_off_h"), 32.dp) { hf.end(null) }
            }
            if (!slim) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { WhoSeg(hf) }
                ChipBtn("settings", s("hf_set_h"), 32.dp) { openFollowSettings(st) }
            }
        } }
        else if (z != null) Layout(content = { FollowChip(st) }, modifier = Modifier.fillMaxSize()) { ms, c ->
            val p = ms.first().measure(c.copy(minWidth = 0, minHeight = 0))
            val gap = 8.dp.toPx(); val w = p.width.toFloat(); val h = p.height.toFloat()
            // біля рамки: над нею (під нею — плашка фокуса), під нею, праворуч, ліворуч — перше місце, не закрите блоками; немає такого — найвільніше на картинці
            fun fit(o: Offset) = Offset(o.x.coerceIn(field.left, (field.right - w).coerceAtLeast(field.left)), o.y.coerceIn(field.top, (field.bottom - h).coerceAtLeast(field.top)))
            val own = Rect(cx - zw / 2, cy - zh / 2, cx + zw / 2, cy + zh / 2)
            val sides = listOf(Offset(cx - w / 2, own.top - gap - h), Offset(cx - w / 2, own.bottom + gap), Offset(own.right + gap, cy - h / 2), Offset(own.left - gap - w, cy - h / 2))
            fun open(i: Int) = fit(sides[i]).let { o -> Rect(o, Size(w, h)).let { r -> r.common(own) < 1f && busy.all { b -> r.common(b) < 1f } } }
            val i = side[0].takeIf { it in sides.indices && open(it) } ?: sides.indices.firstOrNull { open(it) } ?: -1
            side[0] = i
            val at = if (i >= 0) fit(sides[i]) else freeSpot(field, w, h, busy, emptyList(), fit(sides[0]), null, 10.dp.toPx())
            layout(c.maxWidth, c.maxHeight) { p.place(at.x.roundToInt(), at.y.roundToInt()) }
        }
    }
}

/** Що з фокусом, поки голова веде: колір, слово й пояснення; null — ще не ведемо або фокуса не чіпаємо. */
internal class FocusWord(val ink: Color, val text: String, val why: String)
internal fun followFocus(st: AppState): FocusWord? {
    val hf = st.follow; val af = st.af
    if (hf.focus == 0 || !hf.leading) return null
    val again = s("hf_f_again_h")
    return when {
        !af.led -> FocusWord(Pal.dim, s("hf_f_off"), hf.noFocus.ifEmpty { s("hf_f_off_h") })
        !st.bridge.online || st.bridge.info.ble != "connected" -> FocusWord(Pal.rec, s("hf_f_nocam"), s("hf_f_nocam_h"))
        else -> when (af.phase) {
            "search" -> FocusWord(Pal.amber, s("hf_f_search"), s("hf_f_search_h"))
            "hand" -> FocusWord(Pal.dim, s("hf_f_hand"), s("hf_f_hand_h"))
            "lost" -> FocusWord(Pal.amber, s("hf_f_lost"), s("hf_f_lost_h"))
            "dim" -> FocusWord(Pal.amber, s("hf_f_dim"), s("hf_f_dim_h"))
            "away" -> FocusWord(Pal.dim, s("hf_f_away"), s("hf_f_away_h"))
            "fail" -> FocusWord(Pal.rec, s("hf_f_fail"), s("af_r_" + af.fail) + ". " + again)
            else -> FocusWord(Pal.accent, s("hf_f_ok"), again)
        }
    }
}

/** Плашка біля рамки: що голова робить (вибрати іншого, налаштувати, вимкнути), під цим — що з фокусом (натиснути — навести заново). */
@Composable
private fun FollowChip(st: AppState) {
    val hf = st.follow
    val (ink, text) = followText(hf.phase)
    if (text.isEmpty()) return
    Column(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xB3000000))) {
        Row(Modifier.padding(start = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Pulse(ink, 8.dp); Text(text, fontSize = 11.5.sp, color = Pal.text, maxLines = 1, modifier = Modifier.padding(start = 6.dp, end = 4.dp))
            Box(Modifier.hint(s("hf_other_h")).clip(RoundedCornerShape(6.dp)).clickable { hf.another() }.padding(horizontal = 6.dp, vertical = 6.dp)) { Text(s("hf_other"), fontSize = 11.5.sp, color = FOLLOW_INK, maxLines = 1) }
            ChipBtn("settings", s("hf_set_h")) { openFollowSettings(st) }
            ChipBtn("x", s("hf_off_h")) { hf.toggle() }
        }
        followFocus(st)?.let { f ->
            Row(Modifier.hint(f.why).clip(RoundedCornerShape(6.dp)).clickable { if (st.af.led) st.af.again() else hf.focusOn() }.padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Pulse(f.ink, 8.dp); Text(f.text, fontSize = 11.5.sp, color = Pal.text, maxLines = 1, modifier = Modifier.padding(start = 6.dp, end = 6.dp))
                if (!st.af.seeking) Ico("refresh", Pal.dim, 12.dp)
            }
        }
    }
}

@Composable
private fun ChipBtn(icon: String, why: String, size: Dp = 28.dp, onClick: () -> Unit) =
    Box(Modifier.hint(why).size(size).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Ico(icon, Pal.dim, 14.dp) }

/** Мітка місця, де голова тримає об’єкт, і вільна зона довкола неї. Мітку тягнуть ([pulled]) — видно й лінії третин. */
private fun DrawScope.drawPlace(hf: FollowCtl, fr: Rect, o: Offset, pulled: Boolean) {
    val x = fr.left + o.x * fr.width; val y = fr.top + o.y * fr.height
    val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
    if (pulled) for (l in FollowCtl.LINES) {
        val gx = fr.left + l * fr.width; val gy = fr.top + l * fr.height
        drawLine(FOLLOW_INK.copy(alpha = if (abs(o.x - l) < 0.001f) 0.9f else 0.25f), Offset(gx, fr.top), Offset(gx, fr.bottom), 1.dp.toPx())
        drawLine(FOLLOW_INK.copy(alpha = if (abs(o.y - l) < 0.001f) 0.9f else 0.25f), Offset(fr.left, gy), Offset(fr.right, gy), 1.dp.toPx())
    }
    val (rx, ry) = Follower.room(hf.free).let { it.first * fr.width to it.second * fr.height }
    if (hf.free > 0) for ((c, w) in listOf(Color.Black.copy(alpha = 0.35f) to 2.5.dp.toPx(), FOLLOW_INK.copy(alpha = 0.6f) to 1.dp.toPx())) when (hf.axes) {
        0 -> drawRoundRect(c, Offset(x - rx, y - ry), Size(rx * 2, ry * 2), CornerRadius(8.dp.toPx()), style = Stroke(w, pathEffect = dash))
        1 -> for (d in listOf(-rx, rx)) drawLine(c, Offset(x + d, y - ry), Offset(x + d, y + ry), w, pathEffect = dash)
        else -> for (d in listOf(-ry, ry)) drawLine(c, Offset(x - rx, y + d), Offset(x + rx, y + d), w, pathEffect = dash)
    }
    val r = (if (pulled) 14 else 9).dp.toPx(); val arm = 5.dp.toPx()
    for ((c, w) in listOf(Color.Black.copy(alpha = 0.5f) to 3.5.dp.toPx(), FOLLOW_INK.copy(alpha = if (pulled) 1f else 0.85f) to 1.5.dp.toPx())) {
        drawCircle(c, r, Offset(x, y), style = Stroke(w))
        for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) drawLine(c, Offset(x + dx * r, y + dy * r), Offset(x + dx * (r + arm), y + dy * (r + arm)), w, StrokeCap.Round)
    }
}

/** Кого вести — трьома словами. */
@Composable
private fun WhoSeg(hf: FollowCtl) = Seg(listOf(0 to s("hf_who0"), 1 to s("hf_who1"), 2 to s("hf_who2")), hf.who) { hf.changeWho(it) }

fun openFollowSettings(st: AppState) { st.dialog = { AppDialog(st, s("hf_name")) { FollowSettings(st) } } }

/** Усі налаштування стеження: у вікні з плашки на картинці й у «⚙» «Зйомки» — ті самі. Діють одразу, і поки голова веде. */
@Composable
fun FollowSettings(st: AppState) {
    val hf = st.follow
    @Composable fun note(text: String) = Text(text, color = Pal.dim, fontSize = 12.sp, lineHeight = 16.sp)
    LabeledRow(s("hf_s_who")) { WhoSeg(hf) }
    note(s("hf_who${hf.who}_h"))
    LabeledRow(s("hf_s_keep")) { Seg(listOf(0 to s("hf_keep0"), 1 to s("hf_keep1"), 2 to s("hf_keep2")), hf.keep) { hf.changeKeep(it) } }
    AnimatedVisibility(hf.keep == 2) { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { PlacePicker(hf); note(s("hf_place_h")) } }
    LabeledRow(s("hf_s_focus")) { Seg(listOf(1 to s("hf_focus1"), 0 to s("hf_focus0")), hf.focus) { hf.changeFocus(it) } }
    note(s(if (hf.focus == 1) "hf_focus_h" else "hf_focus0_h"))
    LabeledRow(s("hf_s_free")) { Seg(listOf(0 to s("hf_free0"), 1 to s("hf_free1"), 2 to s("hf_free2")), hf.free) { hf.changeFree(it) } }
    note(s("hf_free_h"))
    LabeledRow(s("hf_s_style")) { Seg(listOf(0 to s("hf_style0"), 1 to s("hf_style1"), 2 to s("hf_style2")), hf.style) { hf.changeStyle(it) } }
    LabeledRow(s("hf_s_axes")) { Seg(listOf(0 to s("hf_axes0"), 1 to s("hf_axes1"), 2 to s("hf_axes2")), hf.axes) { hf.changeAxes(it) } }
    LabeledRow(s("hf_s_limit")) { Seg(FollowCtl.LIMITS.indices.map { it to if (it == FollowCtl.LIMITS.lastIndex) s("hf_limit_no") else "±${FollowCtl.LIMITS[it].toInt()}°" }, hf.limit) { hf.changeLimit(it) } }
    note(s("hf_limit_h"))
    LabeledRow(s("hf_s_gone")) { Seg(listOf(0 to s("hf_gone0"), 1 to s("hf_gone1")), hf.gone) { hf.changeGone(it) } }
    note(s("hf_note"))
}

/** Маленький кадр: натиснути чи перетягнути — тут голова триматиме об’єкт. */
@Composable
private fun PlacePicker(hf: FollowCtl) {
    var hold by remember { mutableStateOf<Offset?>(null) }
    Box(Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0C0E12)).border(1.dp, Pal.line, RoundedCornerShape(8.dp))
        .pointerInput(hf) {
            awaitEachGesture {
                val down = awaitFirstDown(); fun to(p: Offset) = FollowCtl.snap(Offset(p.x / size.width, p.y / size.height), 0.035f)
                down.consume(); hold = to(down.position)
                try {
                    while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; hold = to(c.position); c.consume(); if (!c.pressed) { hf.changePlace(hold!!); break } }
                } finally { hold = null }
            }
        }) {
        Canvas(Modifier.fillMaxSize()) { drawPlace(hf, Rect(Offset.Zero, size), hold ?: hf.place, true) }
    }
}

/** Кнопка в куті картинки: ввімкнути й вимкнути стеження головою; поруч — його налаштування. */
@Composable
fun FollowCorner(st: AppState, modifier: Modifier, short: Boolean) = Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    FollowSwitch(st.follow, short)
    Box(Modifier.hint(s("hf_set_h")).clip(RoundedCornerShape(8.dp)).background(Color(0x99000000)).clickable { openFollowSettings(st) }.padding(horizontal = 7.dp, vertical = 6.dp)) { Ico("settings", Pal.text, 14.dp) }
}

@Composable
private fun FollowSwitch(hf: FollowCtl, short: Boolean) {
    val on = hf.active
    Row(Modifier.hint(s(if (on) "hf_off_h" else "hf_h")).clip(RoundedCornerShape(8.dp)).background(if (on) FOLLOW_INK else Color(0x99000000)).clickable { hf.toggle() }.padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Ico("follow", if (on) Color(0xFF08142B) else Pal.text, 15.dp)
        if (!short) Text(s("hf_name"), fontSize = 11.5.sp, color = if (on) Color(0xFF08142B) else Pal.text, maxLines = 1)
    }
}

/** Та сама кнопка серед кнопок пульта голови ([short] — значок, під ним дрібно назва; [bare] — на неї вже немає місця). */
@Composable
fun FollowPill(hf: FollowCtl, short: Boolean, modifier: Modifier = Modifier, bare: Boolean = false) {
    val on = hf.active
    val (ink, _) = followText(hf.phase)
    val bg = if (!on) Pal.panel3 else if (hf.phase == FollowPhase.HELD) FOLLOW_INK else ink
    val fg = if (on) Color(0xFF08142B) else Pal.text
    val box = modifier.hint(s(if (on) "hf_off_h" else "hf_h")).heightIn(min = 38.dp).clip(RoundedCornerShape(10.dp)).background(bg).border(1.dp, if (on) bg else Pal.line, RoundedCornerShape(10.dp)).clickable { hf.toggle() }
    if (short && !bare) Column(box.padding(horizontal = 6.dp, vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically)) {
        Ico("follow", fg, 17.dp); Text(s("hf_btn"), color = fg, fontSize = 9.5.sp, lineHeight = 12.sp, maxLines = 1)
    }
    else Row(box.padding(horizontal = if (short) 10.dp else 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Ico("follow", fg, 18.dp)
        if (!short) Text(s("hf_btn"), color = fg, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
