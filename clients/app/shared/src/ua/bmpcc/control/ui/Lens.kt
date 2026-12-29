// Чим крутити зум і фокус: камерою (по Bluetooth через міст — лише об’єктиви з моторами) чи блоком FZ-1 на кільцях об’єктива.
// 08.12.2026, побажання: «якщо камера з цим об’єктивом вміє зум і фокус — мають бути перемикачі: з камери чи з FZ-1».
// Вибір один на всю програму: кнопки «Управління» і «Зйомки», колесо, стрілки клавіатури, PTZ-пульт. Немає блока — крутить
// камера; камера цей об’єктив крутити не може — блок.
package ua.bmpcc.control.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.bmpcc.control.core.BridgeError
import ua.bmpcc.control.core.arr
import ua.bmpcc.control.core.bool
import ua.bmpcc.control.core.obj
import ua.bmpcc.control.core.str
import kotlin.math.abs
import kotlin.math.sign

/** Позначки моторного зуму в назві об’єктива: «PZ» (Panasonic), «EZ» (Olympus), «Power Zoom». */
private val POWER_ZOOM = Regex("(^|[^A-Za-z])(PZ|EZ)([^A-Za-z]|$)|(?i:power ?zoom)")
fun hasPowerZoom(lens: String) = POWER_ZOOM.containsMatchIn(lens)

class LensCtl(internal val st: AppState) {
    private val b get() = st.bridge
    private val head get() = st.head
    private val prefs get() = st.prefs

    /** "fz" — блоком (якщо він є), "cam" — камерою (якщо вона це вміє). */
    var focusVia by mutableStateOf(if (prefs.get("lensFocusVia") == "cam") "cam" else "fz")
        private set
    var zoomVia by mutableStateOf(if (prefs.get("lensZoomVia") == "cam") "cam" else "fz")
        private set
    /** Моторний зум в об’єктива: "auto" (за назвою) | "yes" | "no". */
    var powerZoom by mutableStateOf(prefs.get("lensPowerZoom")?.takeIf { it == "yes" || it == "no" } ?: "auto")
        private set
    fun chooseFocus(v: String) { stopFocus(); focusVia = v; prefs.set("lensFocusVia", v) }
    fun chooseZoom(v: String) { stopZoom(); zoomVia = v; prefs.set("lensZoomVia", v) }
    fun choosePowerZoom(v: String) { stopZoom(); powerZoom = v; prefs.set("lensPowerZoom", v) }

    /** Назва об’єктива: з камери (12.9), а поки її немає — з меж моста (/api/limits); null — ще невідома,
     *  "" — об’єктив без електроніки (камера прислала порожню назву). */
    val name: String? get() = b.text(12, 9)?.trim() ?: b.limits.lensName.trim().takeIf { it.isNotEmpty() }
    /** Камера крутить фокус цього об’єктива: null — ще невідомо. */
    val camCanFocus: Boolean? get() = name?.isNotEmpty()
    val camCanZoom: Boolean? get() = when (powerZoom) { "yes" -> true; "no" -> false; else -> name?.let(::hasPowerZoom) }
    /** Є чим крутити кільце фокуса / зуму на об’єктиві. Зум уміє ще модуль зуму попередньої версії (прапорець протоколу голови). */
    val fzFocus: Boolean get() = head.fzAxis("focus")
    val unitZoom: Boolean get() = if (head.fzPresent) head.fzAxis("zoom") else head.status["protocol"].obj().bool("zoom")
    /** Хто крутить зараз. */
    val focusByFz: Boolean get() = fzFocus && (focusVia == "fz" || camCanFocus == false)
    val zoomByUnit: Boolean get() = unitZoom && (zoomVia == "fz" || camCanZoom == false)
    /** Є з чого вибирати — показуємо перемикач. */
    val focusChoice: Boolean get() = fzFocus && camCanFocus != false
    val zoomChoice: Boolean get() = unitZoom && camCanZoom != false
    private val camOk get() = b.online && b.info.ble == "connected"

    // ---- зум
    private var camZoom = 0f
    val zooming: Boolean get() = camZoom != 0f || head.zoom != 0f
    /** Тримають W/T чи ручку пульта: v −1…1 (+ — наблизити), 0 — стоп. Швидкість — частка «Швидкості» голови. */
    fun zoom(v: Float) {
        if (v == 0f) { stopZoom(); return }
        ring("zoom").drop()                                       // рука головніша за рух «у положення»
        if (zoomByUnit) { stopCamZoom(); head.zoomSet(v) }
        else {
            if (head.zoom != 0f) head.zoomStop()
            camZoom = v.coerceIn(-1f, 1f)
            b.set(0, 9, (camZoom * head.speed / 100f).toDouble())
        }
    }
    /** Качелька на екрані (−1…1 — відхилення): блоку — з плавнішим початком, камері — як є. */
    fun zoomTrack(x: Float) { val v = if (zoomByUnit) lensCurve(x) else if (abs(x) > 0.05f) x else 0f; if (v == 0f && !zooming) return; zoom(v) }
    fun focusTrack(x: Float) { val v = if (focusByFz) lensCurve(x) else if (abs(x) > 0.06f) x else 0f; if (v == 0f && !focusing) return; focus(v) }
    fun stopZoom() { stopCamZoom(); if (head.zoom != 0f) head.zoomStop(); rest("zoom") }
    private fun stopCamZoom() { if (camZoom != 0f) { camZoom = 0f; b.set(0, 9, 0.0) } }

    // ---- фокус
    private var focusV = 0f
    private var camJob: Job? = null
    private var pulse: Job? = null
    /** Тримають «ближче / далі»: v −1…1 (+ — далі), 0 — стоп. [kick] — перший крок камері одразу (і не замалий): ручка
     *  PTZ-пульта може прислати «стоп» раніше, ніж піде перший крок потоку. */
    fun focus(v: Float, kick: Boolean = false) {
        if (v == 0f) { stopFocus(); return }
        pulse?.cancel(); pulse = null; ring("focus").drop()
        if (focusByFz) { camJob?.cancel(); camJob = null; b.userFocus(); head.focusSet(v) }
        else {
            if (head.lensFocus != 0f) head.focusStop()
            focusV = v.coerceIn(-1f, 1f)
            if (camJob?.isActive != true) {
                if (kick && abs(focusV) > 0.06f) b.offset(0, 0, sign(focusV) * maxOf(0.045 * focusV * focusV, 0.008))
                camJob = st.scope.launch {
                    if (kick) delay(110)
                    while (true) { val d = focusV; if (abs(d) > 0.06f) b.offset(0, 0, (sign(d) * 0.045 * d * d).toDouble()); delay(110) }    // як екранний повзунок
                }
            }
        }
    }
    val focusing: Boolean get() = camJob?.isActive == true || head.lensFocus != 0f
    fun stopFocus() {
        camJob?.cancel(); camJob = null; focusV = 0f
        pulse?.cancel(); pulse = null
        if (head.lensFocus != 0f) head.focusStop()
        rest("focus")
    }
    private var target = 0f
    private var targetAt = 0L
    /** Один крок (кнопки −− − + ++, стрілки, колесо): d — крок камери (+ — далі). Блок крутить кільце приблизно вдвічі
     *  більшим кроком: межі задані — у положення, ні — коротким поштовхом мотора. */
    fun step(d: Double) {
        if (!focusByFz) { b.offset(0, 0, d); return }
        b.userFocus()
        val pos = head.fzPos("focus")
        if (pos != null) {
            val now = System.currentTimeMillis()
            if (now - targetAt > 1500) target = pos          // нова серія кроків — від того, де кільце стоїть
            targetAt = now
            moveTo((target + (d * 2).toFloat()).coerceIn(0f, 1f))
        } else {
            val ms = if (abs(d) >= FOCUS_COARSE) 320L else 90L
            pulse?.cancel(); ring("focus").drop()
            head.focusSet(if (d > 0) 1f else -1f)
            pulse = st.scope.launch { delay(ms); head.focusStop() }
        }
    }
    /** Положення фокуса 0…1 (0 — близько): блока (якщо на ньому задані межі) або оцінка моста для камери. */
    fun position(camPos: Float?): Float? = if (focusByFz) head.fzPos("focus") else camPos
    // ---- кільце у положення (межі на блоці задані): у дорозі — лише остання ціль кожної осі
    private inner class Ring(val axis: String) {
        var goal: Float? = null; var part = 1f; var busy = false
        /** Їде в положення за нашою командою: «стоп» і «скасувати» мають спинити й це. */
        var sent by mutableStateOf(false); var at = 0L
        /** Стоїть — за станом блока, прочитаним уже після команди. */
        val there: Boolean get() = System.currentTimeMillis() - at > 1200 && head.fzAt > at + 800 && head.fz["moving"].arr().getOrNull(if (axis == "zoom") 0 else 1) != true
        fun drop() { goal = null; sent = false }
    }
    private val rings = listOf(Ring("zoom"), Ring("focus"))
    private fun ring(axis: String) = rings[if (axis == "zoom") 0 else 1]
    init { head.onStop = { rest("zoom"); rest("focus") } }
    /** Кільце їде в положення, яке задали тут. */
    fun going(axis: String): Boolean = ring(axis).let { it.sent && !it.there }
    /** Кільце рухається: його веде рука або воно їде в положення. */
    fun turning(axis: String): Boolean = (if (axis == "zoom") zooming else focusing) || going(axis)
    /** Кільце блока в положення [x] 0…1 зі швидкістю [part] від найбільшої (старі блоки — не швидше 60 %). Поки попередня
     *  команда в дорозі, чекає лише остання. */
    fun goTo(axis: String, x: Float, part: Float = 1f) {
        val r = ring(axis)
        if (axis == "zoom") { stopCamZoom(); if (head.zoom != 0f) head.zoomStop() }
        else { target = x; targetAt = System.currentTimeMillis(); if (head.lensFocus != 0f) head.focusStop() }
        r.goal = x; r.part = part; r.sent = true; r.at = System.currentTimeMillis()
        if (r.busy) return
        r.busy = true
        st.scope.launch {
            try {
                while (true) {
                    val v = r.goal ?: break; r.goal = null
                    runCatching { b.ptzLens(axis, v.toDouble(), (if (st.fz.fw >= 3) 100.0 else 60.0) * r.part) }.onSuccess { a -> if (a["ok"] == false) { r.sent = false; st.say("FZ-1: " + fzError(BridgeError(a.str("error"))), true) } }
                        .onFailure { r.sent = false; st.say(errText(it), true) }
                }
            } finally { r.busy = false }
        }
    }
    /** Спинити кільце, що їде в положення, — плавно; друге кільце й голова їдуть далі. */
    fun rest(axis: String) {
        val r = ring(axis); if (!r.sent) return
        r.drop()
        st.scope.launch { runCatching { b.ptzLensRest(axis) } }                  // та сама черга, що й «у положення»: стане в ній після
    }
    /** Фокус блоком у положення (межі кільця задані). */
    fun moveTo(x: Float) = goTo("focus", x)
    /** Камера доступна для того, що лишається за нею (AF, A/B/C, «Стеження»). */
    val camFocusReady: Boolean get() = camOk && !focusByFz
}

/** Маленький перемикач «FZ-1 | камера» з підписом (рядок під кнопками, заголовок панелі фокуса). */
@Composable
internal fun ViaSwitch(label: String, via: String, onPick: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label.isNotEmpty()) Text(label, color = Pal.dim, fontSize = 12.sp, maxLines = 1)
        Row(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFF0C0E12)).border(1.dp, Pal.line, RoundedCornerShape(8.dp)).padding(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((v, t) in listOf("fz" to "FZ-1", "cam" to s("lens_cam"))) {
                val on = v == via
                Box(Modifier.clip(RoundedCornerShape(6.dp)).background(if (on) Pal.accent else Color.Transparent).clickable { onPick(v) }.padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text(t, color = if (on) Color(0xFF00201D) else Pal.dim, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

/** Перемикачі зуму й фокуса — лише ті, де є з чого вибирати. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LensSwitches(lens: LensCtl, modifier: Modifier = Modifier) {
    if (!lens.zoomChoice && !lens.focusChoice) return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (lens.zoomChoice) ViaSwitch(s("lens_zoom"), lens.zoomVia) { lens.chooseZoom(it) }
        if (lens.focusChoice) ViaSwitch(s("lens_focus"), lens.focusVia) { lens.chooseFocus(it) }
    }
}

/** Картка «Об’єктив» на вкладці «Пристрій»: вибір, моторний зум і що зараз крутить насправді. */
@Composable
internal fun LensCard(st: AppState) {
    val l = st.lens
    rememberPtz(st)                                 // стан блока FZ-1 — свіжий, поки картка на екрані
    Panel(s("lens_title")) {
        val zoomWho = if (l.zoomByUnit) "FZ-1" else if (l.camCanZoom == false) s("lens_by_hand") else s("lens_by_cam")
        val focusWho = if (l.focusByFz) "FZ-1" else if (l.camCanFocus == false) s("lens_by_hand") else s("lens_by_cam")
        l.name?.takeIf { it.isNotEmpty() }?.let { Text(it, fontSize = 14.sp) }
        Text(s("lens_now", zoomWho, focusWho), fontSize = 13.sp)
        if (l.unitZoom || l.fzFocus) {
            Text(s("lens_note"), color = Pal.faint, fontSize = 11.5.sp, lineHeight = 15.sp)
            if (l.unitZoom) LabeledRow(s("lens_zoom")) { Seg(listOf(0 to "FZ-1", 1 to s("lens_cam")), if (l.zoomVia == "cam") 1 else 0) { l.chooseZoom(if (it == 1) "cam" else "fz") } }
            if (l.fzFocus) LabeledRow(s("lens_focus")) { Seg(listOf(0 to "FZ-1", 1 to s("lens_cam")), if (l.focusVia == "cam") 1 else 0) { l.chooseFocus(if (it == 1) "cam" else "fz") } }
        }
        LabeledRow(s("lens_pz")) {
            Seg(listOf(0 to s("lens_pz_auto"), 1 to s("lens_pz_yes"), 2 to s("lens_pz_no")), listOf("auto", "yes", "no").indexOf(l.powerZoom)) { l.choosePowerZoom(listOf("auto", "yes", "no")[it]) }
        }
        val notes = listOfNotNull(
            s("lens_unknown").takeIf { l.name == null },
            s("lens_cam_nofocus").takeIf { l.camCanFocus == false },
            s("lens_cam_nozoom").takeIf { l.camCanZoom == false && l.camCanFocus != false },
            s("lens_no_fz").takeIf { !l.fzFocus && !l.unitZoom },
        )
        for (n in notes) Text(n, color = Pal.dim, fontSize = 11.5.sp, lineHeight = 15.sp)
    }
}
