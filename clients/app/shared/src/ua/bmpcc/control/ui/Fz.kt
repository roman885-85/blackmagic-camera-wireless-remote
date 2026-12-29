// Блок FZ-1 (зум і фокус на об’єктиві) у програмі: чи на зв’язку, режим роботи, швидкість і плавність осей. Усі налаштування живуть у
// самому блоці: програма їх читає і міняє через міст (GET /api/fz), тож у вебі, на екрані блока й тут — ті самі числа.
package ua.bmpcc.control.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.bmpcc.control.core.BridgeError
import ua.bmpcc.control.core.arr
import ua.bmpcc.control.core.bool
import ua.bmpcc.control.core.num
import ua.bmpcc.control.core.obj
import ua.bmpcc.control.core.str
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

/** Розгін від нуля до найбільшої швидкості, с, — ступені плавності 0…10 блока (firmware FZ1, motion.cpp); 0 — лише прискорення. */
val SMOOTH_SECS = listOf(0.0, 0.4, 0.5, 0.65, 0.8, 1.0, 1.3, 1.7, 2.2, 3.0, 4.0)

/** Відхилення качельки → швидкість: біля центра — повільно й точно, на краю — вся. */
fun lensCurve(x: Float): Float { val a = abs(x); return if (a <= 0.04f) 0f else sign(x) * ((a.coerceAtMost(1f) - 0.04f) / 0.96f).pow(1.8f) }

class FzCtl(private val st: AppState) {
    private val b get() = st.bridge
    private val head get() = st.head
    val data: Map<String, Any?> get() = head.fz
    private val info get() = data["info"].obj()
    val present: Boolean get() = b.online && data.bool("present")
    /** Блок чекає прошивку (завантажувач): кільцями не керує. */
    val loader: Boolean get() = "boot" in data
    val fw: Int get() = (info.num("fw") ?: data.num("fw") ?: 0.0).toInt()
    val version: String get() = info.str("ver")
    /** 0 — фокус і зум, 1 — лише фокус, 2 — лише зум. */
    val mode: Int get() = if (data["axes"].arr().size == 2) { val (z, f) = data["axes"].arr().map { it == true }; if (z && f) 0 else if (f) 1 else 2 } else 0
    val modeText: String get() = if (loader) s("fz_loader") else s("fz_mode_$mode")
    /** Щось заважає роботі — на це треба глянути. */
    val trouble: String? get() = when {
        !present || data.num("age") == null -> null
        loader -> s("fz_loader")
        !data.bool("vinOk") -> s("fz_novin")
        data["drv"].arr().withIndex().any { (i, ok) -> ok != true && head.fzAxis(if (i == 0) "zoom" else "focus") } -> s("fz_drv")
        data.bool("locked") -> s("fz_locked")
        !data.bool("trusted") -> s("fz_check")
        else -> null
    }
    val canSet: Boolean get() = present && fw >= 3 && !loader
    /** Блок уміє реверс моторів (прошивка від 3.1.0, міст від 2.2.14). */
    val canTurn: Boolean get() = info["reverse"].arr().isNotEmpty()

    // ---- зв’язок: новий міст розказує про блок коротко (/api/fz), старий — лише разом із головою (/api/ptz)
    private var told = -1                            // що вже сказали: −1 — ще не знаємо, 0 — немає, 1… — режим + 1
    private var goneAt = 0L
    private var old: String? = null                  // міст, що /api/fz не знає (адреса й «котрий старт»: оновили — питаємо знову)
    private val who get() = "${b.base}#${b.boots}"
    init { head.onFz = ::watch }
    /** Міст оновлено — питаємо його наново, що він уміє. */
    fun again() { old = null }
    suspend fun loop() {
        while (true) {
            delay(500)
            if (!b.online) { if (told != -1) { told = -1; head.noteFz(emptyMap()) }; continue }
            val gap = if (data["upd"].obj().str("phase") !in setOf("", "idle", "done", "fail")) 700 else if (st.lens.turning("zoom") || st.lens.turning("focus")) 450 else if (watching > 0) 900 else 2500
            if (System.currentTimeMillis() - head.fzAt < gap) continue
            runCatching { if (old == who) { if (System.currentTimeMillis() - head.statusAt > 4000) head.poll() } else head.noteFz(b.fz()) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; if (it is BridgeError && it.code == "old_bridge") old = who; delay(1500) }
        }
    }
    /** Картка блока на екрані: стан свіжіший. */
    var watching = 0
    private fun watch() {
        if (st.update.busy) return                   // під час оновлення блок «зникає» — так і має бути
        val now = if (!data.bool("present")) 0 else if (loader) 9 else mode + 1
        if (now == 0 && told > 0) { val t = System.currentTimeMillis(); if (goneAt == 0L) goneAt = t; if (t - goneAt < 1200) return }        // один пропуск — ще не втрата
        goneAt = 0
        if (now == told) return
        val first = told == -1; told = now
        when {
            now == 0 -> if (!first) st.say(s("fz_lost"), true)
            now == 9 -> st.say(s("fz_said", s("fz_loader")), true)
            else -> st.say(s("fz_said", s("fz_mode_${now - 1}")))
        }
    }

    // ---- налаштування: показуємо задане одразу, шлемо не частіше 5 разів/с, чекаємо, поки блок підтвердить
    /** Задане людиною: [at] — коли задали, а по тому, як міст прийняв, — коли надіслали ([sent]). */
    private class Want(val v: Int, val at: Long, val sent: Boolean)
    private val want = mutableStateMapOf<String, Want>()
    private var job: Job? = null
    fun value(key: String): Int? {
        val real = when (key) {
            "mode" -> info.num("mode"); "accel" -> info.num("accel"); "lang" -> info.num("lang")
            "smoothZoom" -> info["smooth"].arr().getOrNull(0) as? Double; "smoothFocus" -> info["smooth"].arr().getOrNull(1) as? Double
            "speedZoom" -> info["vmax"].arr().getOrNull(0) as? Double; "speedFocus" -> info["vmax"].arr().getOrNull(1) as? Double
            "reverseZoom" -> turned(0); "reverseFocus" -> turned(1)
            else -> null
        }?.toInt()
        val w = want[key] ?: return real
        return if (w.v == real || w.sent && System.currentTimeMillis() - w.at > 6000) real else w.v
    }
    private fun turned(ax: Int): Double? = (info["reverse"].arr().getOrNull(ax) as? Boolean)?.let { if (it) 1.0 else 0.0 }
    /** Повний хід осі між межами, кроків мотора (0 — межі не задані). */
    fun span(ax: Int): Int = (info["span"].arr().getOrNull(ax) as? Double)?.toInt() ?: 0
    /** Частка найбільшої швидкості, з якою кільце [ax] пройде [d] ходу (0…1) за [sec] секунд разом із плавним початком і кінцем;
     *  null — блок не сказав меж і швидкості. Рух блока — рівне прискорення (0 → повна за [ta]), згладжене вікном [win]:
     *  час = шлях / швидкість + частка·ta + win (той самий розрахунок, що в прошивці, — sim/app_test «time»). */
    fun partFor(ax: Int, d: Float, sec: Float): Float? {
        val v = value(if (ax == 0) "speedZoom" else "speedFocus")?.toDouble() ?: return null
        if (span(ax) <= 0 || v <= 0) return null
        val win = maxOf(0.066, SMOOTH_SECS[(value(if (ax == 0) "smoothZoom" else "smoothFocus") ?: 3).coerceIn(0, 10)] / 2.0)
        val ta = maxOf(win, v / (value("accel") ?: 1500)); val full = span(ax) / v * d; val t = sec - win; val q = t * t - 4 * ta * full
        return (if (t <= 0 || q <= 0) 1.0 else (t - kotlin.math.sqrt(q)) / (2 * ta)).toFloat().coerceIn(0.0001f, 1f)
    }
    fun set(key: String, v: Int) {
        want[key] = Want(v, System.currentTimeMillis(), false)
        if (job?.isActive == true) return
        job = st.scope.launch {
            var calm = 0                                                          // скільки разів поспіль слати було нічого
            while (true) {
                val now = want.filter { !it.value.sent }
                if (now.isEmpty()) {
                    if (calm++ < 4) { delay(170); continue }
                    runCatching { head.noteFz(b.fz()) }                           // блок уже записав — показати його слово
                    if (want.any { !it.value.sent }) { calm = 0; continue }       // а поки питали, задали ще
                    break
                }
                calm = 0
                try {
                    b.fz(now.mapValues { it.value.v.toString() })
                    for ((k, w) in now) if (want[k] === w) want[k] = Want(w.v, System.currentTimeMillis(), true)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { now.forEach { (k, w) -> if (want[k] === w) want.remove(k) }; st.say(fzError(e), true) }
                delay(200)
            }
        }
    }
}

/** Що відповів міст про блок — словами. */
fun fzError(e: Throwable): String = e.message?.let { m -> s("fze_$m").takeIf { it != "fze_$m" } } ?: errText(e)

@Composable
internal fun AxisSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String, hint: String, enabled: Boolean, steps: Int = 0, onChange: (Float) -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, color = Pal.dim, fontSize = 12.5.sp, maxLines = 1, modifier = Modifier.width(96.dp).hint(hint))
            Slider(drag ?: value, { drag = it; onChange(it) }, enabled = enabled, valueRange = range, steps = steps, onValueChangeFinished = { drag = null }, modifier = Modifier.weight(1f).height(28.dp).hint(hint, touch = false),
                colors = SliderDefaults.colors(thumbColor = Pal.accent, activeTrackColor = Pal.accent.copy(alpha = 0.5f), inactiveTrackColor = Pal.panel3, activeTickColor = androidx.compose.ui.graphics.Color.Transparent, inactiveTickColor = androidx.compose.ui.graphics.Color.Transparent))
            FitText(text, 12.5.sp, Modifier.width(92.dp), align = androidx.compose.ui.text.style.TextAlign.End, min = 9.sp)
        }
    }
}

// повзунок швидкості — за відсотковим відчуттям: 100 → 1500 кроків/с, кожен крок ×1,x
private const val V0 = 100.0
private const val V1 = 1500.0
private fun toBar(v: Int) = (kotlin.math.ln(v.coerceIn(100, 1500) / V0) / kotlin.math.ln(V1 / V0)).toFloat()
private fun fromBar(x: Float) = ((V0 * (V1 / V0).pow(x.toDouble())) / 10).roundToInt() * 10

/** Режим, швидкість, плавність — усе, чим блок керується; зберігає сам блок. */
@Composable
internal fun FzSettings(st: AppState) {
    val f = st.fz
    androidx.compose.runtime.DisposableEffect(Unit) { f.watching++; onDispose { f.watching-- } }
    if (f.fw in 1..2) { Text(s("fz_old_h"), color = Pal.amber, fontSize = 13.sp, lineHeight = 17.sp); return }          // старий блок цього не вміє — повзунків і не показуємо
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Seg(listOf(0 to s("fz_mode_0"), 1 to s("fz_mode_1"), 2 to s("fz_mode_2")), f.value("mode") ?: f.mode) { if (f.canSet) f.set("mode", it) else st.say(fzError(BridgeError("no_unit")), true) }
        val mode = f.value("mode") ?: f.mode
        for ((ax, key) in listOf(0 to "Zoom", 1 to "Focus")) {
            if (mode == 1 && ax == 0 || mode == 2 && ax == 1) continue
            val v = f.value("speed$key"); val sm = f.value("smooth$key")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s(if (ax == 0) "lens_zoom" else "lens_focus"), fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (f.canTurn) {                                                 // мотор поставили розвернутим — крутить навпаки
                    Text(s("fz_rev"), color = Pal.dim, fontSize = 12.5.sp, maxLines = 1, modifier = Modifier.hint(s("fz_rev_h")))
                    Switch(f.value("reverse$key") == 1, { on -> f.set("reverse$key", if (on) 1 else 0) }, Modifier.height(24.dp).scale(0.7f).hint(s("fz_rev_h"), touch = false), enabled = f.canSet)
                }
            }
            AxisSlider(s("fz_speed"), toBar(v ?: 500), 0f..1f, v?.let { n -> f.span(ax).takeIf { it > 0 }?.let { s("fz_travel", dec(it / n.toDouble())) } ?: s("fz_steps", n) } ?: "—", s("fz_speed_h"), f.canSet) { f.set("speed$key", fromBar(it)) }
            AxisSlider(s("fz_smooth"), (sm ?: 3).toFloat(), 0f..10f, sm?.let { if (it == 0) s("fz_smooth_off") else s("fz_ramp", SMOOTH_SECS[it].let { x -> dec(x, if (x == 0.65) 2 else 1) }) } ?: "—", s("fz_smooth_h"), f.canSet, steps = 9) { f.set("smooth$key", it.roundToInt()) }
        }
        val a = f.value("accel")
        AxisSlider(s("fz_accel"), (a ?: 1500).toFloat(), 200f..5000f, a?.let { s("fz_steps2", it) } ?: "—", s("fz_accel_h"), f.canSet) { f.set("accel", (it / 100).roundToInt() * 100) }
        Text(s("fz_saved"), color = Pal.faint, fontSize = 11.5.sp, lineHeight = 15.sp)
    }
}

/** Картка «FZ-1» на вкладці «Пристрій» — лише коли блок на зв’язку. */
@Composable
internal fun FzCard(st: AppState) {
    val f = st.fz
    if (!f.present) return
    Panel(s("fz_title"), trailing = { Text(listOfNotNull(f.version.ifEmpty { if (f.fw > 0) "fw${f.fw}" else null }, f.data.num("vin")?.takeIf { f.data.bool("vinOk") }?.let { dec(it) + " " + s("volt") }).joinToString(" · "), color = Pal.dim, fontSize = 12.sp) }) {
        val t = f.trouble
        if (f.loader) Text(s("fz_loader_h"), color = Pal.amber, fontSize = 13.sp, lineHeight = 17.sp)
        else if (t != null) Text(t, color = Pal.amber, fontSize = 13.sp, lineHeight = 17.sp)
        else FzNote(f.data, false)
        if (!f.loader) FzSettings(st)
    }
}

internal fun showFz(st: AppState) { st.dialog = { AppDialog(st, s("fz_title")) { FzSettings(st) } } }

/** Качелька зуму чи фокуса: відхилення — швидкість, край — уся; відпустили — стоп. Обидві можна тримати разом (телефон — двома пальцями). */
@Composable
internal fun LensTrack(l: LensCtl, focus: Boolean, modifier: Modifier, height: androidx.compose.ui.unit.Dp = 40.dp) {
    var v by remember { mutableFloatStateOf(0f) }
    SpringTrack(vertical = false, enabled = true, value = v, ends = if (focus) s("near") to s("far") else "W" to "T", modifier = modifier.height(height).hint(s(if (focus) "fz_track_f" else "fz_track_z"), touch = false),
        onStart = { x -> v = x; if (focus) l.focusTrack(x) else l.zoomTrack(x) }, onMove = { x -> v = x; if (focus) l.focusTrack(x) else l.zoomTrack(x) },
        onEnd = { v = 0f; if (focus) l.stopFocus() else l.stopZoom() })
}
