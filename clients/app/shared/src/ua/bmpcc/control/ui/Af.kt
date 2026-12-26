// Автофокус по зоні екрана й стежний фокус (06.12.2026; точка / об’єкт / зона та їхній розмір, обличчя — 08.12.2026).
// Рушій — core/AutoFocus.kt (крутить кільце фокуса й дивиться на різкість), вимірювання зони й стеження — Roi.kt,
// пошук меж предмета — ObjectFind.kt, обличчя — Faces.kt. Тут зв’язка з відео та камерою, стан для екрана (рамка, плашка),
// жести й вибір режиму:
//   • довге натискання на картинці захоплює «точку», «об’єкт», «обличчя» чи «зону» (вибір: на картинці, у заголовку блока
//     фокуса, у ⚙); у режимі «обличчя» програма обводить усі обличчя в кадрі (лише Mac);
//   • «зону» можна обвести мишею; коліщатко чи «−/+» — більша / менша;
//   • «Слід» (вкладка «Зйомка», біля AF): після фокусування рамка їде за предметом, а фокус ТРИМАЄТЬСЯ — кільце рушає, лише коли
//     доведено, що предмет вийшов із фокуса чи підійшов / відійшов (FocusKeeper, 23.12.2026); «⟳» — сфокусувати заново;
//   • голова веде людину чи предмет (HeadFollow.kt) — фокус тримається на ньому ж сам ([AfCtl.lead], FocusPilot, 25.12.2026);
//   • короткий дотик по картинці чи «×» у плашці — скасувати; крутити фокус руками — те саме (ручне завжди головніше).
// Камера Pocket 4K по Bluetooth не вміє «сфокусуйся тут»: фокусуємо самі, за кадрами відео, тож потрібен доступ до пікселів
// (Mac, Windows). На Android кадри йдуть повз програму — там цієї можливості немає.
package ua.bmpcc.control.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.bmpcc.control.core.AfPort
import ua.bmpcc.control.core.AutoFocus
import ua.bmpcc.control.core.FocusKeeper
import ua.bmpcc.control.core.FocusPilot
import ua.bmpcc.control.core.LensFocus
import ua.bmpcc.control.core.Sharp
import ua.bmpcc.control.core.bool
import ua.bmpcc.control.core.fnumberFromAV
import ua.bmpcc.control.core.obj
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** Розміри зони — у частках висоти кадру (при 1080p квадрат за замовчуванням ≈ 195 пікселів). */
const val AF_ZONE = 0.18f
const val AF_POINT = 0.07f                 // «точка»
const val AF_MIN = 0.045f
const val AF_POINT_MAX = 0.16f
const val AF_MAX = 0.9f                    // найбільша висота зони
const val AF_MAX_W = 1.6f                  // найбільша ширина (теж у висотах кадру: майже весь кадр 16:9)
const val AF_STEP = 1.2f                   // «−/+»
private const val AF_WHEEL = 1.1f          // одне клацання коліщатка

/** Режими, які тут можна вибрати: «обличчя» — лише там, де система вміє їх шукати. */
fun afShapes(): List<AfShape> = AfShape.entries.filter { it != AfShape.FACE || VideoHost.backend?.canFaces == true }

/** Об’єктив, яким керує автофокус: відносний крок кільця й мітка «фокус крутила людина». */
interface AfLens {
    fun move(delta: Double)
    val userFocusAt: Long
    /** Кільце просто зараз веде міст: плавний перехід до A/B/C. */
    val moving: Boolean get() = false
}

/** Об’єктив зараз: назва, фокусна (мм) і діафрагма — від них залежать кроки кільця. */
class AfOptics(val name: String, val mm: Double, val f: Double)

/** Усе, що автофокусу потрібно ззовні: у програмі — [AppAfEnv], у стенді (AfChain.kt) — уявні камера й відео. */
interface AfEnv {
    val scope: CoroutineScope
    val lens: AfLens
    fun analyzer(): RoiAnalyzer?          // вимірювач різкості працюючого відео; null — відео не йде чи система не вміє
    fun cameraOk(): Boolean
    fun refuse(): String? = null          // чому зараз не можна (фокус крутить не камера)
    fun optics(): AfOptics? = null        // null — камера ще не повідомила
    fun open(): Float = 1f                // яку частину часу між кадрами відкритий затвор: від цього — як рух змазує деталі
    fun say(msg: String, err: Boolean = false)
    fun pref(key: String): String?
    fun setPref(key: String, value: String)
    fun log(msg: String) = afLog(msg)
}

/** Журнал фокуса: чому кільце рушило (програма для комп’ютера пише його у файл). */
var afLog: (String) -> Unit = {}

internal class AppAfEnv(private val st: AppState) : AfEnv {
    override val scope get() = st.scope
    override val lens = object : AfLens {
        override fun move(delta: Double) = st.bridge.offsetAuto(0, 0, delta)
        override val userFocusAt get() = st.bridge.focusUserAt
        override val moving get() = st.bridge.camx["focus"].obj().bool("moving")
    }
    override fun analyzer() = st.video.session?.takeIf { it.state == "running" }?.analyzer
    override fun cameraOk() = st.bridge.online && st.bridge.info.ble == "connected"
    override fun refuse() = if (st.lens.focusByFz) s("af_fz") else null
    override fun optics(): AfOptics? {
        val b = st.bridge
        val mm = b.num(0, 7)?.takeIf { it > 1 } ?: b.limits.focal.toDouble().takeIf { it > 1 } ?: return null
        return AfOptics(st.lens.name ?: "", mm, b.num(0, 2)?.let { fnumberFromAV(it) }?.takeIf { it in 0.7..64.0 } ?: 4.0)
    }
    override fun open(): Float {
        val b = st.bridge; val fps = b.num(1, 9)?.takeIf { it > 0 } ?: return 1f
        val part = if (b.angleMode()) (b.num(1, 11) ?: return 1f) / 36000 else fps / (b.num(1, 12)?.takeIf { it > 0 } ?: return 1f)
        return part.toFloat().coerceIn(0.02f, 1f)
    }
    override fun say(msg: String, err: Boolean) = st.say(msg, err)
    override fun pref(key: String) = st.prefs.get(key)
    override fun setPref(key: String, value: String) = st.prefs.set(key, value)
}

/** Фокус крутила людина (кнопки, повзунок, A/B/C, AF камери) — автофокус тихо зупиняється. */
private class AfUserStop : CancellationException("user focus")

/**
 * Рушій ↔ відео й камера. Кроки кільця шлемо шматками (не більше [CHUNK] за раз, з паузою) — міст склав би їх в одну команду
 * й обрізав (OFFSET_MAX); різкість беремо лише з кадрів, що прийшли ПІСЛЯ кроку. Камера приймає хід цілими 1/2048: залишок
 * переносимо на наступний крок, інакше на довгому фокусі (кроки по 0,002) похибка накопичувалася б. [before] — скільки вже
 * пройшов перерваний перед цим пошук. Затримка «команда → картинка» на живій камері — 245–350 мс (23.12.2026). [ready] — чи камера
 * на зв’язку: ні — хід чекає, бо пропала б команда, а ми рахували б, що кільце там.
 */
internal class FrameAfPort(private val an: RoiAnalyzer, private val lens: AfLens, private val t0: Long, override val settleMs: Long = 400L, before: Double = 0.0, private val ready: () -> Boolean = { true }) : AfPort {
    var total = before; private set                   // скільки всього наказано кільцю від початку (щоб за потреби повернути)
    private var goal = before                         // скільки мало б бути

    fun check() { if (lens.userFocusAt > t0) throw AfUserStop() }

    override fun now() = System.nanoTime() / 1_000_000
    override suspend fun wait(ms: Long) { check(); delay(ms) }

    override suspend fun sharpness(frames: Int): Sharp? {
        check()
        val from = an.frames
        val t0 = System.nanoTime(); fun ms() = (System.nanoTime() - t0) / 1_000_000L
        var moving: Sharp? = null                         // предмет рухається: чекаємо ще трохи, чи стане
        var end = 2000L + frames * 150L
        while (ms() < end) {
            an.collect(from, frames)?.let { if (it.still) return it; if (moving == null) end = ms() + CALM; moving = it }
            delay(12); check()
        }
        return moving
    }

    override suspend fun move(delta: Double) {
        goal += delta
        while (true) { check(); if (!ready()) { delay(GAP); continue }; if (!step()) break; delay(GAP) }
    }

    /** Назад, де кільце було на позначці [to] (0 — до пошуку). Взялися тим часом крутити руками — не заважаємо. */
    suspend fun home(to: Double = 0.0) {
        val from = System.currentTimeMillis()
        goal = to
        while (lens.userFocusAt <= from) { if (!step()) break; delay(GAP) }
    }

    /** Один шматок ходу; true — лишилося ще. */
    private fun step(): Boolean {
        val d = ((goal - total).coerceIn(-CHUNK, CHUNK) * UNIT).roundToInt() / UNIT
        if (d == 0.0) return false
        lens.move(d); total += d
        return abs(goal - total) * UNIT >= 0.5
    }

    companion object { const val CHUNK = 0.05; const val GAP = 120L; const val CALM = 800L; private const val UNIT = 2048.0 }
}

/**
 * Керування автофокусом по зоні. Стани [phase]: idle — нічого; search — шукає фокус; ok — щойно сфокусувало; track — стежить;
 * lost — предмет загублено (чекає, чи повернеться); fail — не вдалося (причина в [fail]). [fixing] — стежить і саме зараз
 * підправляє фокус (решту часу кільце стоїть).
 * Поки фокус тримається на тому, кого веде голова ([led]), буває ще: hand — фокус крутить людина; dim — деталей не видно, тримаємо за
 * розміром; away — напевно його не видно (відвернувся): кільце стоїть, де був; wait — камера не на зв’язку. Своєї рамки ([roi]) тоді немає: її малює стеження головою.
 */
class AfCtl(private val env: AfEnv) {
    var phase by mutableStateOf("idle"); private set
    var roi by mutableStateOf<Roi?>(null); private set
    var fail by mutableStateOf(""); private set
    var fixing by mutableStateOf(false); private set
    var follow by mutableStateOf(env.pref("afFollow") == "1"); private set
    var shape by mutableStateOf(AfShape.of(env.pref("afShape"))); private set
    var pointSize by mutableStateOf(stored("afPoint", AF_POINT, AF_POINT_MAX)); private set
    var zoneW by mutableStateOf(stored("afZoneW", AF_ZONE, AF_MAX_W)); private set
    var zoneH by mutableStateOf(stored("afZoneH", AF_ZONE, AF_MAX)); private set
    var drawing by mutableStateOf<Rect?>(null)                 // прямокутник, який зараз обводять (частки кадру)
    var preview by mutableStateOf<Roi?>(null); private set     // якою буде зона, поки її розмір крутять без захоплення

    /** Один пошук: його порт (скільки пройшло кільце) і чи треба повертати кільце, якщо його перервуть. */
    private class Run(val port: FrameAfPort) { var searching = true; var homeOnCancel = true }
    private var run: Run? = null
    private var job: Job? = null
    private var showJob: Job? = null
    private var gen = 0
    private var rebase = false                                 // зону змінили під час стеження — взяти новий еталон різкості

    val active: Boolean get() = phase != "idle"
    /** Фокус тримається на тому, кого веде голова. */
    var led by mutableStateOf(false); private set
    private var ledAn: RoiAnalyzer? = null
    private var ledFace = false                                // веде людину за обличчям
    private var wanted = false                                 // просили навести заново
    /** Саме наводить на того, кого веде голова: вертатись на початок їй ще рано — може, його не видно лише тому, що розмито. */
    val seeking: Boolean get() = led && phase == "search"

    private fun stored(key: String, def: Float, max: Float) = env.pref(key)?.toFloatOrNull()?.takeIf { it > 0f }?.coerceIn(AF_MIN, max) ?: def

    /** «⟳» у плашці: сфокусувати заново те, що вже захоплено (стеження після цього триває). */
    fun again() {
        if (led) { if (phase != "search") wanted = true; return }
        val an = env.analyzer() ?: return
        val z = current(an) ?: return
        begin(z.copy(track = false))
    }

    /** Довге натискання у точці ([px],[py]) поля [w]×[h], де лежить картинка з [aspect] і режимом [fill]. */
    fun press(px: Float, py: Float, w: Float, h: Float, aspect: Float, fill: Boolean) {
        if (aspect <= 0f) return
        val fr = frameRect(w, h, aspect, fill)
        val nx = (px - fr.left) / fr.width; val ny = (py - fr.top) / fr.height
        if (nx < 0f || nx > 1f || ny < 0f || ny > 1f) return
        // на того, кого веде голова, — навести заново й тримати далі; деінде — звичайний фокус там, а цього відпускаємо
        val s = ledAn?.stat
        if (led && s != null && (if (ledFace) FollowPick.person(listOf(Face(s.cx, s.cy, s.w, s.h)), nx, ny, aspect) != null else abs(nx - s.cx) * aspect <= s.w * 0.75f && abs(ny - s.cy) <= s.h * 0.75f)) { again(); return }
        start(nx, ny)
    }

    /** Захопити в точці кадру (частки ширини й висоти) те, що вибрано в [shape], і сфокусувати. */
    fun start(nx: Float, ny: Float) = begin(when (shape) {
        AfShape.POINT -> Roi(nx, ny, pointSize, pointSize, shape = AfShape.POINT)
        AfShape.OBJECT -> Roi(nx, ny, AF_ZONE, AF_ZONE, shape = AfShape.OBJECT, find = true)
        // «обличчя»: розмір — на випадок, коли обличчя тут не виявиться (тоді це звичайна зона)
        AfShape.FACE -> Roi(nx, ny, zoneW, zoneH, shape = if (env.analyzer()?.finder != null) AfShape.FACE else AfShape.ZONE,
            find = env.analyzer()?.finder != null)
        AfShape.ZONE -> Roi(nx, ny, zoneW, zoneH, shape = AfShape.ZONE)
    })

    /** Обвели прямокутник (режим «зона»): кути в частках кадру; [aspect] — ширина / висота кадру. */
    fun drawn(x0: Float, y0: Float, x1: Float, y1: Float, aspect: Float) {
        drawing = null
        val w = abs(x1 - x0) * aspect; val h = abs(y1 - y0)
        if (w < AF_MIN && h < AF_MIN) return
        val z = Roi((x0 + x1) / 2, (y0 + y1) / 2, w.coerceIn(AF_MIN, AF_MAX_W), h.coerceIn(AF_MIN, AF_MAX), shape = AfShape.ZONE)
        remember(z)
        begin(z)
    }

    fun changeShape(v: AfShape) { shape = v; env.setPref("afShape", v.id); drawing = null; hidePreview() }

    /**
     * Більша чи менша зона (коліщатко, «−/+»). Та, що вже є, міняється на місці (під час пошуку він починається знову);
     * без неї запам’ятовуємо розмір для наступного захоплення й на мить показуємо його в [at] (частки кадру).
     */
    fun resize(f: Float, at: Offset? = null) {
        val an = env.analyzer() ?: return
        val z = if (phase == "idle") null else current(an)
        if (z?.shape == AfShape.FACE) return                   // розмір обличчя — його власний
        if (z != null) {
            val n = scaled(z, f)
            remember(n)
            if (phase == "search" || phase == "fail") begin(n)
            else {
                val m = n.copy(track = phase == "track" || phase == "lost")
                roi = m; an.roi = m; rebase = true
            }
        } else if (shape == AfShape.POINT || shape == AfShape.ZONE) {      // розмір «об’єкта» й «обличчя» програма знаходить сама
            val p = shape == AfShape.POINT
            val n = scaled(Roi(at?.x ?: 0.5f, at?.y ?: 0.5f, if (p) pointSize else zoneW, if (p) pointSize else zoneH, shape = shape), f)
            remember(n)
            preview = n
            showJob?.cancel(); showJob = env.scope.launch { delay(1200); preview = null }
        }
    }

    /** Межі — на обидва боки разом, щоб форма прямокутника не мінялася. */
    private fun scaled(z: Roi, f: Float): Roi {
        val maxW = if (z.shape == AfShape.POINT) AF_POINT_MAX else AF_MAX_W
        val maxH = if (z.shape == AfShape.POINT) AF_POINT_MAX else AF_MAX
        val k = if (f >= 1f) minOf(f, maxW / z.w, maxH / z.h).coerceAtLeast(1f) else maxOf(f, AF_MIN / z.w, AF_MIN / z.h).coerceAtMost(1f)
        return z.copy(w = z.w * k, h = z.h * k, find = false, mask = null)        // розмір задала людина — міряємо всю рамку
    }

    private fun remember(z: Roi) {
        when (z.shape) {
            AfShape.POINT -> { pointSize = z.w.coerceIn(AF_MIN, AF_POINT_MAX); env.setPref("afPoint", pointSize.toString()) }
            AfShape.ZONE -> { zoneW = z.w.coerceIn(AF_MIN, AF_MAX_W); zoneH = z.h.coerceIn(AF_MIN, AF_MAX); env.setPref("afZoneW", zoneW.toString()); env.setPref("afZoneH", zoneH.toString()) }
            AfShape.OBJECT, AfShape.FACE -> {}
        }
    }

    private fun hidePreview() { showJob?.cancel(); preview = null }

    private fun begin(z0: Roi) {
        val an = env.analyzer()
        if (an == null) { env.say(s("af_unsupported"), true); return }
        env.refuse()?.let { env.say(it, true); return }
        if (!env.cameraOk()) { env.say(s("af_nocam"), true); return }
        // Попередній пошук перериваємо без повернення кільця, але пам’ятаємо, скільки він пройшов: невдача нового поверне
        // кільце туди, звідки почали. Роботу, що саме зараз повертає кільце, спершу дочекаємося (join).
        val old = run
        val before = if (old != null && old.searching) { old.homeOnCancel = false; old.port.total } else 0.0
        val prev = job
        prev?.cancel()
        val my = ++gen
        free()
        val z = z0.copy(cx = z0.cx.coerceIn(0.04f, 0.96f), cy = z0.cy.coerceIn(0.05f, 0.95f), track = false)
        drawing = null; hidePreview()
        roi = z; an.roi = z; fail = ""; phase = "search"; rebase = false; fixing = false
        val r = Run(FrameAfPort(an, env.lens, System.currentTimeMillis(), before = before))
        run = r
        job = env.scope.launch { prev?.join(); search(an, my, r) }
    }

    /** Зупинити: пошук, що йшов, повертає кільце на місце; стеження просто припиняється. */
    fun cancel() {
        drawing = null; hidePreview()
        if (phase == "idle") return
        val an = env.analyzer()
        gen++; run = null; job?.cancel()
        phase = "idle"; roi = null; an?.roi = null; fixing = false; free()
    }

    // ---- фокус на тому, кого веде голова (25.12.2026, побажання: «При слежении за объектом или человечком, фокус не должен теряться»)
    /**
     * Голова повела предмет ([by] — аналізатор, що каже їй, де він): фокус тримаємо на ньому ж, доки вона веде. «Тримати» для цього
     * вмикати не треба. [face] — людина: відстань видно з розміру обличчя; [pace] — як швидко він зміщується вбік, °/с. Повертає, чому
     * зараз не можна; null — гаразд.
     */
    fun lead(by: RoiAnalyzer, face: Boolean, pace: () -> Float): String? {
        val an = env.analyzer() ?: return s("af_unsupported")
        env.refuse()?.let { return it }
        // Його ж щойно сфокусували чи вже тримають у фокусі — перевіряти нема чого
        val s = by.stat; val z = current(an)
        val done = s != null && z != null && !fixing && (phase == "track" || phase == "ok") && abs(z.cx - s.cx) * 16 / 9 < (z.w + s.w) / 2 && abs(z.cy - s.cy) < (z.h + s.h) / 2
        run?.homeOnCancel = false; run = null
        val prev = job; prev?.cancel()
        val my = ++gen
        free(); drawing = null; hidePreview(); roi = null; fail = ""; fixing = false; rebase = false
        led = true; ledFace = face; ledAn = an; phase = if (done) "track" else "search"
        an.guide = by; an.roi = Roi(s?.cx ?: 0.5f, s?.cy ?: 0.5f, s?.w ?: AF_ZONE, s?.h ?: AF_ZONE, track = true)
        job = env.scope.launch { prev?.join(); hold(an, by, face, my, !done, pace) }
        return null
    }

    /** Голова більше нікого не веде: кільце лишається, де було. */
    fun leave() { if (led) cancel() }

    private fun free() { ledAn?.guide = null; ledAn = null; led = false; wanted = false }

    /** Тримати, доки ведуть. Кільце взяли руками — відступаємо, а потім тримаємо таким, яким його лишили. */
    private suspend fun hold(an: RoiAnalyzer, by: RoiAnalyzer, face: Boolean, my: Int, first: Boolean, pace: () -> Float) {
        var check = first
        while (true) {
            val port = FrameAfPort(an, env.lens, System.currentTimeMillis(), ready = env::cameraOk)
            var mark: Double? = null                           // саме шукаємо: де кільце було до того
            try { keep(an, by, face, my, port, check, pace) { mark = it }; return }
            catch (e: AfUserStop) { env.log("— фокус узяли руками") }
            catch (e: CancellationException) { mark?.let { m -> withContext(NonCancellable) { port.home(m) } }; throw e }
            phase = "hand"; fixing = false; fail = ""
            var sharp = 0
            while (!wanted && env.analyzer() === an && env.refuse() == null) {
                delay(100)
                if (env.lens.moving || System.currentTimeMillis() - env.lens.userFocusAt < HAND) { sharp = 0; continue }
                if (!face) break
                // Людину лишили різкою — такою й тримаємо. Розмитою — мабуть, навмисне навели на когось іншого: не заважаємо, доки вона знову
                // стане різкою або доки попросять. У темряві різкості не видно — тримаємо, як лишили
                val s = an.stat?.takeIf { it.seq == an.seq && !it.lost }?.let { an.collect(an.frames - 5, 4) }
                if (s != null && s.e < 2 * AutoFocus.MIN_DETAIL) break
                if (s == null || s.r < FocusPilot.SOFT) sharp = 0 else if (++sharp >= 8) break
            }
            if (!wanted) env.log("— фокус відпустили: тримаю його таким, яким лишили")
            check = false
        }
    }

    private suspend fun keep(an: RoiAnalyzer, by: RoiAnalyzer, face: Boolean, my: Int, port: FrameAfPort, check: Boolean, pace: () -> Float, mark: (Double?) -> Unit) {
        var o = env.optics(); an.open = env.open()
        while (an.stat?.seq != an.seq || by.stat?.seq != by.seq) { delay(30); port.check(); if (env.analyzer() !== an) return }
        fun meters(size: Float) = o.let { if (face && it != null) LensFocus.faceMeters(size.toDouble(), it.mm) else 6.0 }
        val engine = AutoFocus(port, width(o)); engine.log = env::log
        val m = meters(an.stat!!.size)
        env.log("— фокус на тому, кого веде голова: ${if (face) "людина, %.1f м".format(m) else "предмет"}; ${o?.let { "${it.name} %.0f мм f/%.1f, півширина %.4f".format(it.mm, it.f, engine.width) } ?: "об’єктив невідомий"}${if (check) "; перевіряю" else ""}")
        fun sure() = by.stat?.takeIf { it.seq == by.seq && !it.lost }?.sure ?: 0L
        fun sees() = sure().let { it > 0 && System.nanoTime() - it < SURE_NS }
        val me = currentCoroutineContext()[Job]                 // перервали посеред пошуку — позначка лишається: туди й повернемо кільце
        val pilot = FocusPilot(port, engine, LensFocus.gain(m, o?.let { k(it) } ?: LensFocus.K), face, m, check, log = env::log, seen = ::sees,
            tune = { w -> learn(o, w); width(o) }) { fixing = it == 1; if (it == 2) phase = "search"; if (me?.isActive != false) mark(if (it == 2) port.total else null) }
        var was = an.frames; var used = was; var at = port.now(); var stir = 0.0; val t0 = at; var met = at
        while (true) {
            delay(150)
            if (gen != my) return
            port.check(); if (env.lens.moving) throw AfUserStop()
            if (env.analyzer() !== an) return                   // джерело відео змінили: стеження головою саме про це дізнається
            if (env.refuse() != null) { env.log("— фокус тепер крутить не камера: відпускаю"); cancel(); return }
            if (!env.cameraOk()) { if (phase != "wait") env.log("— камера не на зв’язку: чекаю"); phase = "wait"; pilot.pause(); continue }
            an.open = env.open(); env.optics()?.let { o = it; pilot.lens(width(it), it.mm) }
            if (wanted) { wanted = false; pilot.aim(full = true); was = an.frames; at = port.now(); show(pilot, true); continue }
            val q = an.stat?.takeIf { it.seq == an.seq } ?: continue
            if (an.frames == was) { if (port.now() - at > 700) pilot.pause(); continue }          // свіжих вимірів немає
            val dt = (port.now() - at) / 1000.0; was = an.frames; at = port.now()
            // Судимо лише з кадрів, на яких він був напевно: сховався — далі в рамці стіна, і вона завжди «розмита»
            val s = an.upTo(sure() + SAME_NS, used, 4, 5)
            // Ходить він чи стоїть, видно з того, як швидко за ним повертається голова (вбік ідуть — ідуть і до камери чи від неї)
            val go = ((Math.toRadians(abs(pace()).toDouble()) * meters(q.size) - 0.15) / 0.35).coerceIn(0.0, 1.0); stir += (go - stir) * (1 - exp(-dt / 0.7))
            val sees = sees()
            if (sees) { if (s != null) { used = s.last; pilot.tick(s, q.size.toDouble(), stir) } } else pilot.unseen(an.collect(was - 5, 4), !q.lost)
            if (sees) met = port.now()
            // Ще не перевірили, чи він у фокусі, — «навожу»: «фокус на ньому» без перевірки було б неправдою. Не стоїть на місці — перевіримо згодом
            if (!check || q.lost || pilot.checks > 0 || port.now() - t0 > SOON) show(pilot, !q.lost, port.now() - met > AWAY)
        }
    }

    /** Стан для плашки після кожного виміру. */
    private fun show(p: FocusPilot, sees: Boolean, away: Boolean = false) {
        // Рамка за ним іде, та напевно його давно не видно (відвернувся): перевірити різкість нема на чому — так і кажемо
        val now = if (!sees) "lost" else if (p.dark) "dim" else if (p.fail.isNotEmpty()) "fail" else if (away) "away" else "track"
        if (now != phase) { if (now == "lost") env.log("— не видно: кільце стоїть") else if (phase == "lost") env.log("— знову видно") }
        fail = p.fail; phase = now
    }

    fun changeFollow(on: Boolean) {
        follow = on; env.setPref("afFollow", if (on) "1" else "0")
        if (!on && !led && (phase == "track" || phase == "lost")) cancel()
    }

    private fun clear(an: RoiAnalyzer, my: Int) { if (gen == my) { phase = "idle"; roi = null; an.roi = null; fixing = false } }

    // ---- кроки за об’єктивом: півширина піка залежить від фокусної й діафрагми, а множник — свій в об’єктива (вчимося з пошуків)
    private fun kKey(o: AfOptics) = "afLens:" + o.name
    private fun k(o: AfOptics) = env.pref(kKey(o))?.toDoubleOrNull() ?: LensFocus.K
    private fun width(o: AfOptics?): Double = if (o == null) AutoFocus.WIDTH else LensFocus.width(o.mm, o.f, k(o))
    /** Один пошук міряє півширину неточно (обличчя має глибину), тож множник об’єктива — середнє з останніх. */
    private fun learn(o: AfOptics?, w: Double) {
        if (o == null) return
        val was = env.pref(kKey(o))?.toDoubleOrNull(); val now = LensFocus.k(w, o.mm, o.f)
        env.setPref(kKey(o), "%.2f".format(java.util.Locale.ROOT, if (was == null || was <= 0) now else was * Math.pow(now / was, 0.3)))
    }

    /** Зона з тим, де й якою вона є за останнім кадром. */
    private fun current(an: RoiAnalyzer): Roi? {
        val z = roi ?: return null
        val st = an.stat?.takeIf { it.seq == an.seq } ?: return z
        return z.copy(cx = st.cx, cy = st.cy, w = st.w, h = st.h, find = false, mask = st.mask)
    }

    /** «Об’єкт», «обличчя»: дочекатися кадру, на якому аналізатор обвів предмет чи вибрав обличчя, і показати його рамку.
     *  false — не знайшов. */
    private suspend fun outline(an: RoiAnalyzer, my: Int, port: FrameAfPort): Boolean {
        val seq = an.seq
        for (k in 0 until 250) {                              // перше обличчя після запуску пошуку — кілька секунд
            port.check()
            val st = an.stat
            if (st != null && st.seq == seq) {
                if (gen != my) return true
                roi = roi?.copy(cx = st.cx, cy = st.cy, w = st.w, h = st.h, find = false, mask = st.mask)
                return st.found
            }
            delay(20)
        }
        return true                                           // кадрів немає — про це скаже сам пошук
    }

    private suspend fun search(an: RoiAnalyzer, my: Int, r: Run) {
        val port = r.port
        val optics = env.optics(); an.open = env.open()
        val engine = AutoFocus(port, width(optics))
        engine.log = env::log
        roi?.let { z -> env.log("— пошук: %s у (%.2f, %.2f), %.2f×%.2f; %s".format(z.shape.id, z.cx, z.cy, z.w, z.h, optics?.let { "${it.name} %.0f мм f/%.1f, півширина %.4f".format(it.mm, it.f, engine.width) } ?: "об’єктив невідомий")) }
        try {
            var face: Roi? = null                 // просили обличчя, а його не видно (сильно розмите): пошукаємо, коли стане різко
            val asked = roi
            if (asked?.find == true && !outline(an, my, port)) {
                if (asked.shape == AfShape.FACE) {
                    face = asked
                    roi?.copy(shape = AfShape.ZONE)?.let { roi = it; an.roi = it }       // поки що — звичайна зона
                } else env.say(s("af_noobject"))
            }
            val res = engine.search()
            if (gen != my) return
            r.searching = false
            env.log("— ${if (res.ok) "сфокусовано" else "не вдалося: ${res.reason}"}, кільце %+.4f".format(res.moved))
            if (!res.ok) {
                fail = res.reason; phase = "fail"
                env.say(s("af_r_" + res.reason), true)
                if (res.reason != "edge") withContext(NonCancellable) { port.home() }      // кільце не лишаємо десь збоку; «край» — найкраще з виміряного, лишаємо
                delay(3500); clear(an, my); return
            }
            var switched = false
            if (face != null) {                    // картинка вже різка — шукаємо обличчя там, де натиснули
                val zone = roi
                roi = face; an.roi = face
                switched = outline(an, my, port)
                if (gen != my) return
                if (!switched) { env.say(s("af_noface")); roi = zone; an.roi = zone }
            }
            learn(optics, engine.width); engine.width = width(optics)
            phase = "ok"
            var k = 0
            while (k < 7 && !follow) { delay(250); k++ }           // коротка пауза «сфокусовано»; за цей час можна ввімкнути «Слід»
            if (follow) track(an, my, engine, port) else clear(an, my)
        } catch (e: AfUserStop) {
            env.log("— фокус узяли руками: ${phase}")
            r.searching = false
            if (gen == my) { env.say(s("af_user")); clear(an, my) }
        } catch (e: CancellationException) {
            if (r.homeOnCancel && r.searching) { r.searching = false; runCatching { withContext(NonCancellable) { port.home() } } }
            throw e
        }
    }

    /** Після фокусування: рамка їде за предметом, фокус тримається; коли й куди рушити кільце — вирішує [FocusKeeper]. */
    private suspend fun track(an: RoiAnalyzer, my: Int, engine: AutoFocus, port: FrameAfPort) {
        val z = (current(an) ?: return).copy(track = true)
        roi = z; an.roi = z                                       // шаблон предмета беремо вже з різкої картинки
        phase = "track"
        val face = z.shape == AfShape.FACE
        var o = env.optics()
        // Відстань до людини видно з розміру обличчя; до іншого предмета — ні, беремо звичайні для зали 6 м (далі вчиться сам)
        val meters = if (face && o != null) LensFocus.faceMeters(z.h.toDouble(), o.mm) else 6.0
        val keeper = FocusKeeper(port, engine, LensFocus.gain(meters, o?.let { k(it) } ?: LensFocus.K), sizeSure = face, log = env::log) { fixing = it }
        rebase = false; var zoom = false
        var measured = an.frames; var measuredAt = port.now()
        while (true) {
            delay(150)
            if (gen != my) return
            port.check()
            if (!env.cameraOk()) { fail = "nocam"; phase = "fail"; env.say(s("af_nocam"), true); delay(2500); clear(an, my); return }
            if (env.analyzer() !== an) { fail = "nosignal"; phase = "fail"; env.say(s("af_r_nosignal"), true); delay(2500); clear(an, my); return }
            an.open = env.open()
            val now = env.optics()                                // зум чи діафрагму змінили: інша глибина різкості й розмір предмета
            if (now != null && (o == null || abs(now.mm / o.mm - 1) > 0.02 || abs(now.f / o.f - 1) > 0.1)) { zoom = zoom || o == null || abs(now.mm / o.mm - 1) > 0.02; o = now; engine.width = width(now); rebase = true }
            if (rebase) { rebase = false; keeper.rebase(zoom); zoom = false }
            val stat = an.stat?.takeIf { it.seq == an.seq } ?: continue
            if (stat.lost) { if (phase != "lost") env.log("— не видно: чекаємо"); phase = "lost"; keeper.pause(); continue }
            if (phase == "lost") env.log("— знову видно")
            phase = "track"
            // Свіжих вимірів немає (предмет щойно зник чи дуже швидко їде) — за старими про фокус не судимо
            if (an.frames == measured) { if (port.now() - measuredAt > 1500) keeper.pause(); continue }
            measured = an.frames; measuredAt = port.now()
            val s = an.collect(an.frames - 5, 4) ?: continue
            keeper.tick(s, stat.size.toDouble())
        }
    }

    /** Для знімків екрана й тестів: показати рамку в заданому стані без камери. */
    fun demo(z: Roi?, p: String, why: String = "", led: Boolean = false) { roi = z; phase = p; fail = why; this.led = led }

    private companion object {
        const val SOON = 3000L                                 // мс: стільки на початку чекаємо, доки той, кого веде голова, стане на місці
        const val HAND = 2000L                                 // мс: кільце крутили руками й більше не чіпають
        const val AWAY = 1200L                                 // мс: стільки його не видно напевно — і це вже не «фокус на ньому»
        const val SAME_NS = 10_000_000L                        // сира яскравість і картинка того самого кадру приходять не в одну мить
        const val SURE_NS = 700_000_000L                       // стільки після останнього «це точно він» вимірам ще віримо
    }
}

/** Де в полі [w]×[h] лежить кадр із відношенням сторін [aspect] (fill — картинка заповнює поле й обрізається). */
fun frameRect(w: Float, h: Float, aspect: Float, fill: Boolean): Rect {
    if (aspect <= 0f || w <= 0f || h <= 0f) return Rect(0f, 0f, w, h)
    val widthLimited = (aspect > w / h) != fill
    val fw = if (widthLimited) w else h * aspect
    val fh = if (widthLimited) w / aspect else h
    val x = (w - fw) / 2; val y = (h - fh) / 2
    return Rect(x, y, x + fw, y + fh)
}

/**
 * Жести на картинці: довге натискання — захопити, короткий дотик — скасувати, у режимі «зона» рух із натиснутою кнопкою
 * обводить прямокутник, коліщатко миші — більша / менша зона.
 */
fun Modifier.afGestures(st: AppState): Modifier = this
    .pointerInput(st) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val af = st.af
            val aspect = st.video.session?.aspect ?: 0f
            val fr = frameRect(size.width.toFloat(), size.height.toFloat(), aspect, st.video.fill)
            fun far(p: Offset) = (p - down.position).getDistance() > viewConfiguration.touchSlop
            if (st.follow.phase == FollowPhase.ARM && aspect > 0f && fr.contains(down.position)) { followPick(st, fr, down); return@awaitEachGesture }
            var what = "long"
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (what == "long") {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    what = when {
                        c == null || c.isConsumed -> "cancel"
                        !c.pressed -> "tap"
                        far(c.position) -> "move"
                        else -> "long"
                    }
                }
            }
            if (what == "cancel") return@awaitEachGesture
            if (what == "tap") { if (af.active && !af.led) af.cancel(); return@awaitEachGesture }
            val mark = st.follow.mark?.let { Offset(fr.left + it.x * fr.width, fr.top + it.y * fr.height) }
            if (what == "move" && mark != null && (mark - down.position).getDistance() < FOLLOW_GRAB.toPx()) { followPull(st, fr, down); return@awaitEachGesture }
            if (what == "long") af.press(down.position.x, down.position.y, size.width.toFloat(), size.height.toFloat(), aspect, st.video.fill)
            val canDraw = af.shape == AfShape.ZONE && aspect > 0f && st.video.session?.analyzer != null && fr.contains(down.position)
            fun norm(p: Offset) = Offset(((p.x - fr.left) / fr.width).coerceIn(0f, 1f), ((p.y - fr.top) / fr.height).coerceIn(0f, 1f))
            var rect: Rect? = null
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (canDraw && (rect != null || far(c.position))) {
                    val a = norm(down.position); val b = norm(c.position)
                    rect = Rect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
                    af.drawing = rect
                }
                c.consume()
                if (!c.pressed) break
            }
            rect?.let { af.drawn(it.left, it.top, it.right, it.bottom, aspect) }
        }
    }
    .pointerInput(st) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                if (e.type != PointerEventType.Scroll) continue
                val c = e.changes.firstOrNull() ?: continue
                val dy = c.scrollDelta.y.coerceIn(-3f, 3f)
                val ses = st.video.session
                if (dy == 0f || c.isConsumed || ses?.analyzer == null || ses.state != "running" || st.lens.focusByFz) continue
                val fr = frameRect(size.width.toFloat(), size.height.toFloat(), ses.aspect, st.video.fill)
                st.af.resize(AF_WHEEL.pow(-dy), Offset(((c.position.x - fr.left) / fr.width).coerceIn(0f, 1f), ((c.position.y - fr.top) / fr.height).coerceIn(0f, 1f)))
                c.consume()
            }
        }
    }

/** Стеження головою чекає на ціль: натиснули (хоч коротко, хоч довго) — людина чи предмет, обвели рамкою — ця частина картинки. */
private suspend fun AwaitPointerEventScope.followPick(st: AppState, fr: Rect, down: PointerInputChange) {
    fun norm(p: Offset) = Offset(((p.x - fr.left) / fr.width).coerceIn(0f, 1f), ((p.y - fr.top) / fr.height).coerceIn(0f, 1f))
    var rect: Rect? = null
    try {
        while (true) {
            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return
            if (c.isConsumed) return
            if (rect != null || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                val a = norm(down.position); val b = norm(c.position)
                rect = Rect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y)); st.af.drawing = rect
            }
            c.consume()
            if (!c.pressed) break
        }
    } finally { st.af.drawing = null }
    val r = rect
    if (r != null) st.follow.drawn(r) else norm(down.position).let { st.follow.tap(it.x, it.y) }
}

/** Мітку «тут голова тримає об’єкт» тягнуть на нове місце; відпустили — голова ставить його туди. */
private suspend fun AwaitPointerEventScope.followPull(st: AppState, fr: Rect, down: PointerInputChange) {
    fun to(p: Offset) = FollowCtl.snap(Offset((p.x - fr.left) / fr.width, (p.y - fr.top) / fr.height), 0.015f)
    var at: Offset? = null
    try {
        while (true) {
            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return
            if (c.isConsumed || st.follow.mark == null) return
            at = to(c.position); st.follow.pull = at; c.consume()
            if (!c.pressed) { st.follow.moveMark(at); return }
        }
    } finally { st.follow.pull = null }
}
private val FOLLOW_GRAB = 26.dp

private fun afColor(phase: String): Color = when (phase) {
    "search" -> Pal.amber
    "ok" -> Pal.ok
    "track" -> Pal.accent
    "lost", "fail" -> Pal.rec
    else -> Pal.text
}

/** Рамка зони поверх картинки: кутики кольору стану; під час стеження їде за предметом; під нею (чи над нею, біля краю) — плашка стану. */
@Composable
fun AfOverlay(st: AppState, modifier: Modifier) {
    val af = st.af
    val ses = st.video.session ?: return
    val an = ses.analyzer ?: return
    val z = af.roi
    val draw = af.drawing
    val ghost = af.preview
    val finder = an.finder?.takeIf { af.shape == AfShape.FACE && !st.lens.focusByFz && !af.led }
    var faces by remember(an) { mutableStateOf<List<Face>>(emptyList()) }
    if (finder != null) LaunchedEffect(an) {
        while (true) { an.lookForFaces(); faces = finder.latest?.takeIf { it.fresh(1500) }?.list ?: emptyList(); delay(80) }
    }
    if (z == null && draw == null && ghost == null && (finder == null || faces.isEmpty())) return
    var live by remember(z) { mutableStateOf<RoiStat?>(null) }
    if (z != null) LaunchedEffect(z, an) { while (true) { withFrameNanos { }; an.stat?.let { if (it.seq == an.seq) live = it } } }
    val beat by rememberInfiniteTransition(label = "afz").animateFloat(0.45f, 1f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "afb")
    val col = afColor(af.phase)
    val a = if (af.phase == "search" || af.phase == "lost") beat else 1f
    val fill = st.video.fill
    val aspect = ses.aspect
    BoxWithConstraints(modifier) {
        val wpx = constraints.maxWidth.toFloat(); val hpx = constraints.maxHeight.toFloat()
        val fr = frameRect(wpx, hpx, aspect, fill)
        val cur = live
        val cx = fr.left + (cur?.cx ?: z?.cx ?: 0.5f) * fr.width
        val cy = fr.top + (cur?.cy ?: z?.cy ?: 0.5f) * fr.height
        val zw = (cur?.w ?: z?.w ?: 0f) * fr.height
        val zh = (cur?.h ?: z?.h ?: 0f) * fr.height
        Canvas(Modifier.fillMaxSize()) {
            // знайдені обличчя — тонкими рамками (вибране вже має свою, кольорову)
            if (finder != null) for (f in faces) {
                val fx = fr.left + f.cx * fr.width; val fy = fr.top + f.cy * fr.height
                val fw = f.w * fr.height; val fh = f.h * fr.height
                if (z != null && abs(fx - cx) < fw / 2 && abs(fy - cy) < fh / 2) continue
                val at = Offset(fx - fw / 2, fy - fh / 2); val round = CornerRadius(5.dp.toPx())
                drawRoundRect(Color.Black.copy(alpha = 0.4f), at, Size(fw, fh), round, style = Stroke(3.dp.toPx()))
                drawRoundRect(Color.White.copy(alpha = 0.85f), at, Size(fw, fh), round, style = Stroke(1.dp.toPx()))
            }
            ghost?.let { g ->
                val gw = g.w * fr.height; val gh = g.h * fr.height
                val at = Offset(fr.left + g.cx * fr.width - gw / 2, fr.top + g.cy * fr.height - gh / 2)
                drawRect(Color.Black.copy(alpha = 0.4f), at, Size(gw, gh), style = Stroke(3.dp.toPx()))
                drawRect(Color.White.copy(alpha = 0.85f), at, Size(gw, gh), style = Stroke(1.dp.toPx()))
            }
            draw?.let { d ->
                val at = Offset(fr.left + d.left * fr.width, fr.top + d.top * fr.height)
                val sz = Size(d.width * fr.width, d.height * fr.height)
                drawRect(Color.Black.copy(alpha = 0.4f), at, sz, style = Stroke(3.5.dp.toPx()))
                drawRect(Color.White, at, sz, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))))
            }
            if (z == null) return@Canvas
            val hw = zw / 2; val hh = zh / 2; val l = minOf(minOf(zw, zh) * 0.24f, 26.dp.toPx()); val sw = 2.dp.toPx()
            val c = col.copy(alpha = a)
            drawRect(Color.Black.copy(alpha = 0.35f), Offset(cx - hw - 1, cy - hh - 1), Size(zw + 2, zh + 2), style = Stroke(1.dp.toPx() + 2))
            drawRect(c.copy(alpha = a * 0.35f), Offset(cx - hw, cy - hh), Size(zw, zh), style = Stroke(1.dp.toPx()))
            fun corner(x: Float, y: Float, dx: Float, dy: Float) {
                drawLine(c, Offset(x, y), Offset(x + dx * l, y), sw, StrokeCap.Round); drawLine(c, Offset(x, y), Offset(x, y + dy * l), sw, StrokeCap.Round)
            }
            corner(cx - hw, cy - hh, 1f, 1f); corner(cx + hw, cy - hh, -1f, 1f); corner(cx - hw, cy + hh, 1f, -1f); corner(cx + hw, cy + hh, -1f, -1f)
            if (af.phase == "track" || af.phase == "ok" || z.shape == AfShape.POINT) {
                val k = 4.dp.toPx(); val w = 1.5.dp.toPx()
                drawLine(c, Offset(cx - k, cy), Offset(cx + k, cy), w); drawLine(c, Offset(cx, cy - k), Offset(cx, cy + k), w)
            }
        }
        if (z != null) Layout(content = { AfChip(st) }, modifier = Modifier.fillMaxSize()) { ms, c ->
            val p = ms.first().measure(c.copy(minWidth = 0, minHeight = 0))
            val gap = 8.dp.roundToPx()
            val x = (cx - p.width / 2f).coerceIn(4f, (wpx - p.width - 4f).coerceAtLeast(4f)).toInt()
            val below = cy + zh / 2 + gap + p.height <= hpx - 4
            val y = (if (below) cy + zh / 2 + gap else cy - zh / 2 - gap - p.height).coerceIn(2f, (hpx - p.height - 2f).coerceAtLeast(2f)).toInt()
            layout(c.maxWidth, c.maxHeight) { p.place(x, y) }
        }
    }
}

/** Плашка стану біля зони: «−/+» — розмір, «⟳» — сфокусувати заново, торкнутися деінде на ній — скасувати. */
@Composable
fun AfChip(st: AppState) {
    val af = st.af
    val (color, text) = when (af.phase) {
        "search" -> Pal.amber to s("af_search")
        "ok" -> Pal.ok to s("af_ok")
        "track" -> if (af.fixing) Pal.amber to s("af_fix") else Pal.accent to s("af_track")
        "lost" -> Pal.rec to s(if (af.roi?.shape == AfShape.FACE) "af_lostface" else "af_lost")
        "fail" -> Pal.rec to s("af_failed")
        else -> return
    }
    Row(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x99000000)).clickable { af.cancel() }.padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Pulse(color, 8.dp); Text(text, fontSize = 11.5.sp, color = Pal.text, maxLines = 1)
        if (af.roi?.shape != AfShape.FACE) {                   // розмір обличчя — його власний
            AfKey("−") { af.resize(1f / AF_STEP) }
            AfKey("+") { af.resize(AF_STEP) }
        }
        if (af.phase == "track" || af.phase == "ok" || af.phase == "fail") AfKey("⟳") { af.again() }      // сфокусувати заново
        Ico("x", Pal.dim, 13.dp)
    }
}

@Composable
private fun AfKey(text: String, onClick: () -> Unit) {
    Box(Modifier.size(width = 24.dp, height = 20.dp).clip(RoundedCornerShape(5.dp)).background(Color(0x40FFFFFF)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) { Text(text, fontSize = 14.sp, lineHeight = 14.sp, color = Pal.text) }
}

/** Що захоплює довге натискання — перемикач на самій картинці. */
@Composable
fun AfShapeSwitch(st: AppState, modifier: Modifier) {
    Row(modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x99000000)).padding(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (sh in afShapes()) {
            val on = st.af.shape == sh
            Text(s("af_s_" + sh.id), fontSize = 11.5.sp, color = if (on) Color(0xFF00201D) else Pal.text, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(if (on) Pal.accent else Color.Transparent)
                    .clickable { st.af.changeShape(sh) }.padding(horizontal = 9.dp, vertical = 4.dp))
        }
    }
}

/** Той самий вибір маленькою кнопкою зі списком — у заголовку блока фокуса (коли картинка під блоками, перемикача на ній немає). */
@Composable
fun AfShapeMenu(st: AppState) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text(s("af_s_" + st.af.shape.id) + " ▾", fontSize = 12.sp, color = Pal.text, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(Pal.panel3).clickable { open = true }.padding(horizontal = 9.dp, vertical = 3.dp))
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (sh in afShapes()) DropdownMenuItem(
                text = {
                    Column(Modifier.widthIn(max = 300.dp)) {
                        Text(s("af_s_" + sh.id), color = if (st.af.shape == sh) Pal.accent else Pal.text, fontSize = 14.sp)
                        Text(s("af_d_" + sh.id), color = Pal.dim, fontSize = 11.5.sp, lineHeight = 15.sp)
                    }
                },
                onClick = { open = false; st.af.changeShape(sh) })
        }
    }
}
