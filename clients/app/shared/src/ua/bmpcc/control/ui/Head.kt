// Поворотна голова (радіомодуль nRF24 на мосту): джойстик, стан модуля, радіоканал, пакети/приймач/сканер, схема.
package ua.bmpcc.control.ui

import androidx.compose.foundation.gestures.detectTapGestures




import androidx.compose.animation.animateContentSize

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.bmpcc.control.core.arr
import ua.bmpcc.control.core.bool
import ua.bmpcc.control.core.num
import ua.bmpcc.control.core.obj
import ua.bmpcc.control.core.str
import kotlin.math.hypot
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import kotlinx.coroutines.CoroutineScope
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.Prefs

// Рядок швидких налаштувань (спільний для екрана й клавіатури: ↑↓ — рядок, ←→ — значення)
class QRow(val label: String, val value: String, val minus: (() -> Unit)?, val plus: (() -> Unit)?, val extra: Pair<String, () -> Unit>? = null, val hint: String? = null)

/** Стан радіомодуля голови (/api/ptz) — його опитує вкладка, на якій є голова («Управління» чи «Зйомка»). */
internal class PtzView {
    var status by mutableStateOf<Map<String, Any?>?>(null)
    var err by mutableStateOf<String?>(null)
    val rx = mutableStateListOf<String>()
    var rxSeq = 0L
}

@Composable
internal fun rememberPtz(st: AppState): PtzView {
    val b = st.bridge
    val ctl = st.head
    val v = remember { PtzView() }
    LaunchedEffect(b.base) {
        v.status = null; v.err = null
        var fails = 0
        var lastOk = 0L
        while (true) {
            try {
                val s0 = ctl.poll(); v.status = s0; v.err = null; fails = 0; lastOk = System.currentTimeMillis()
                if (s0.bool("listen") && (s0.num("rxSeq") ?: 0.0).toLong() != v.rxSeq) {
                    val r = b.ptz("/rx", mapOf("since" to v.rxSeq.toString()))
                    for (it in r["items"].arr()) { val a = it.arr(); v.rx += "%.3f  %s".format(((a.getOrNull(1) as? Double) ?: 0.0) / 1000, (a.getOrNull(2) as? String ?: "").chunked(2).joinToString(" ")) }
                    while (v.rx.size > 60) v.rx.removeAt(0)
                    v.rxSeq = (r.num("seq") ?: 0.0).toLong()
                }
            } catch (e: Exception) {
                // один-два пропущені опитування — не обрив: тримаємо останній стан. Раніше перша ж невдача гасила пульт —
                // джойстик вимикався посеред руху, а програма слала останній рух далі («залипання», 05.12.2026)
                fails++
                if (v.status == null || fails >= 3 && System.currentTimeMillis() - lastOk > 4000) { v.err = e.message ?: "e_net"; v.status = null }
            }
            // під час програми й руху — частіше (крок і положення), у спокої — рідше: зайві запити заважають самому керуванню
            b.pause { if (fails in 1..2) 300 else ctl.pollGap() }
        }
    }
    return v
}

// Радіо (канал, адреса, пакети, приймач, сканер) — у окремому вікні: у робочому екрані лише те, чим керують
internal fun openRadio(st: AppState, v: PtzView) {
    st.dialog = { AppDialog(st, s("head_radio_title")) {
        ModulePanel(v.status, v.err)
        RadioPanel(st, v.status) { v.status = it }
        PacketsPanel(st, v.status, v.rx) { v.status = it }
        Panel(s("head_cam_ptz")) { for (k in listOf("11.0", "11.1")) ua.bmpcc.control.core.PARAM_BY_KEY[k]?.let { ParamEditor(st, it) } }
    } }
}

/** Спільні клавіші пультів: пробіл / Esc — стоп голови, F — автофокус, W — автобаланс, I — авто-діафрагма. */
internal fun padHotKey(st: AppState, k: Key, arrows: MutableSet<Key>): Boolean {
    val b = st.bridge
    when (k) {
        Key.Spacebar, Key.Escape -> { arrows.clear(); st.head.stop() }
        Key.F -> st.autofocus()
        Key.W -> { b.trigger(1, 3); st.say(s("sent")) }
        Key.I -> { b.trigger(0, 5); st.say(s("sent")) }
        else -> return false
    }
    return true
}

/** Стрілки — активному блоку: голова й програма — наводити (дві разом — по діагоналі), фокус — крок (Shift — грубо),
 *  швидкі налаштування — ↑↓ рядок, ←→ значення. */
internal fun padArrows(st: AppState, e: androidx.compose.ui.input.key.KeyEvent, active: String, arrows: MutableSet<Key>, rows: List<QRow>, qSel: Int, onSel: (Int) -> Unit): Boolean {
    val down = e.type == KeyEventType.KeyDown
    val k = e.key
    if (k != Key.DirectionUp && k != Key.DirectionDown && k != Key.DirectionLeft && k != Key.DirectionRight) return false
    val ctl = st.head
    fun drive() {
        val nx = (if (Key.DirectionRight in arrows) 1f else 0f) - (if (Key.DirectionLeft in arrows) 1f else 0f)
        val ny = (if (Key.DirectionDown in arrows) 1f else 0f) - (if (Key.DirectionUp in arrows) 1f else 0f)
        if (nx == 0f && ny == 0f) { if (ctl.moving) ctl.release() } else { ctl.x = nx; ctl.y = ny; ctl.begin() }
    }
    // відпускання стрілки, якою вели голову, враховуємо завжди — навіть якщо активним уже став інший блок
    if (e.type == KeyEventType.KeyUp && arrows.remove(k)) { drive(); return true }
    when (active) {
        "focus" -> if (down) {
            val stp = if (e.isShiftPressed) FOCUS_COARSE else FOCUS_FINE
            st.lens.step(if (k == Key.DirectionUp || k == Key.DirectionRight) stp else -stp)
        }
        "quick" -> if (down) when (k) {
            Key.DirectionUp -> onSel((qSel - 1).coerceAtLeast(0))
            Key.DirectionDown -> onSel((qSel + 1).coerceAtMost(rows.lastIndex))
            Key.DirectionLeft -> rows.getOrNull(qSel)?.minus?.invoke()
            else -> rows.getOrNull(qSel)?.plus?.invoke()
        }
        else -> if (down) { arrows += k; drive() }             // голова (і програма: стрілки теж наводять)
    }
    return true
}

/** Відпустити всі стрілки голови: коли відпускання клавіші вже не прийде (інше вікно, діалог, інший блок). */
internal fun releaseArrows(st: AppState, arrows: MutableSet<Key>) { if (arrows.isNotEmpty()) { arrows.clear(); st.head.release() } }

/** Вікно втратило фокус, поки тримають стрілку, — відпускаємо самі (інакше голова їде далі, 05.12.2026). */
@Composable
internal fun ReleaseArrowsWhenAway(st: AppState, arrows: MutableSet<Key>) {
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (!focused) releaseArrows(st, arrows) }
}

@Composable
fun HeadScreen(st: AppState) {
    val b = st.bridge
    val scope = rememberCoroutineScope()
    val ctl = st.head
    var active by remember { mutableStateOf("head") }       // активний блок: head / focus / quick
    var qSel by remember { mutableStateOf(0) }
    // панель програми руху — лише коли її відкрили (кнопка «Програма»); на телефоні — третя вкладка
    var progOpen by remember { mutableStateOf(st.prefs.get("open") == "prog") }
    var tab by remember { mutableStateOf(st.prefs.get("headTab")?.toIntOrNull()?.coerceIn(0, 2) ?: 0) }   // телефон: 0 голова, 1 камера, 2 програма
    var tabbed by remember { mutableStateOf(!st.wide) }     // вузька або низька раскладка — вкладками (ставиться нижче, за розміром)
    val prog = progOpen || (tabbed && tab == 2)
    val fr = remember { FocusRequester() }
    val qRows = quickRows(st)
    val rows by rememberUpdatedState(qRows)
    val arrows = remember { mutableSetOf<Key>() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() }; ctl.loadBank() }
    // Клавіатура (побажання: «стрелками при активном блоке… то же ко всем блокам, плюс дополнительные команды»)
    DisposableEffect(Unit) { onDispose { releaseArrows(st, arrows) } }
    ReleaseArrowsWhenAway(st, arrows)
    fun onKey(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val down = e.type == KeyEventType.KeyDown
        if (down && padHotKey(st, e.key, arrows)) return true
        if (down) when (e.key) {
            Key.Tab -> { releaseArrows(st, arrows); active = if (prog) (if (active == "head") "prog" else "head") else when (active) { "head" -> "focus"; "focus" -> "quick"; else -> "head" }; return true }
            Key.Enter, Key.NumPadEnter -> if (prog && !ctl.running) { ctl.addHere(); return true }   // «Точка тут»
            else -> {}
        }
        return padArrows(st, e, active, arrows, rows, qSel) { qSel = it }
    }
    // блок: клацнули всередині — став активним і забрав клавіатуру (подію не «з’їдаємо» — керування працює як було)
    @Composable
    fun Block(id: String, content: @Composable () -> Unit) {
        val bc by androidx.compose.animation.animateColorAsState(if (active == id) Pal.accent.copy(alpha = 0.7f) else Color.Transparent, androidx.compose.animation.core.tween(200), label = "block")
        Box(Modifier.fillMaxWidth()
            .border(2.dp, bc, RoundedCornerShape(18.dp))
            .pointerInput(id) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (ev.type == PointerEventType.Press) { active = id; runCatching { fr.requestFocus() } }
                    }
                }
            }) { content() }
    }
    val ptz = rememberPtz(st)
    val status = ptz.status
    val err = ptz.err
    val s0 = status
    val ready = s0?.bool("ready") == true
    // Усе — в одне вікно без прокрутки (побажання: «все блоки должны помещаться в окно без прокруток»): коло джойстика
    // рахується від висоти вікна; прокрутка лишається тільки запасом для зовсім малого вікна.
    // клавіатура лишається за екраном: будь-яке натискання повертає їй фокус (інакше кнопка, що зникла після
    // натискання, — «Готово», банк — забирала фокус із собою, і стрілки/Enter переставали діяти; 01.12.2026)
    LaunchedEffect(progOpen, tab) { runCatching { fr.requestFocus() } }
    BoxWithConstraints(Modifier.fillMaxSize().onFocusChanged { if (!it.hasFocus) releaseArrows(st, arrows) }.focusRequester(fr).focusable().onPreviewKeyEvent { onKey(it) }
        .pointerInput(Unit) { awaitPointerEventScope { while (true) { if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) runCatching { fr.requestFocus() } } } }) {
        val w = maxWidth
        val pad = if (st.wide) 14.dp else 10.dp
        val h = maxHeight - pad * 2
        // дві колонки — лише коли є й висота: на широкому телефоні боком (>860) «Стоп» опинявся за краєм екрана
        val two = maxWidth > 860.dp && h >= 420.dp
        SideEffect { tabbed = !two }
        val fzOn = ctl.fzPresent
        val lensRows = (if (st.lens.unitZoom || st.lens.fzFocus || st.lens.camCanZoom == true) 46.dp else 0.dp) + (if (fzOn) 24.dp else 0.dp) +   // W/T(/F), рядок стану FZ-1
            (if (st.lens.zoomChoice || st.lens.focusChoice) 34.dp else 0.dp)                                                  // і перемикачі «FZ-1 | камера»
        val fixed = (if (ready) 194.dp else 240.dp) + (if (ctl.smooth && ctl.rampOpen) 142.dp else 0.dp) + lensRows   // усе в панелі голови, крім кола
        val compact = h < 700.dp                                 // низьке вікно: щільніші рядки, без підказок
        val across = w > h && h < 420.dp                         // телефон боком: дві колонки замість довгої прокрутки
        // щільно: невеликий телефон боком (інакше «Стоп» — за краєм) і «Програма» стоячи (щоб «Точка тут» і «Пуск» були на виду)
        val tight = (across && h < 300.dp) || (!two && !across && tab == 2 && h < 700.dp)
        androidx.compose.runtime.CompositionLocalProvider(LocalTight provides tight) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad), verticalArrangement = Arrangement.spacedBy(if (tight) 8.dp else 12.dp)) {
                if (two) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    BoxWithConstraints(Modifier.weight(1f)) {
                        val d = minOf(maxWidth - 32.dp - 76.dp, h - fixed - 50.dp, 470.dp).coerceAtLeast(140.dp)
                        val brief = maxWidth < 600.dp                 // тісно: кнопка стеження — лише значком
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Block("head") { Joystick(ctl, st.lens, ready, s0, d, narrow = false, progOpen, follow = st.follow, brief = brief) { progOpen = !progOpen; if (progOpen) active = "head" } }
                            Text(s(if (progOpen) "keys_hint_prog" else "keys_hint"), color = Pal.faint, fontSize = 11.5.sp, lineHeight = 15.sp)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                        androidx.compose.animation.Crossfade(progOpen, animationSpec = androidx.compose.animation.core.tween(260), label = "right") { open ->
                            Column(verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                                if (open) Block("prog") { ProgramPanel(st, (h - 372.dp).coerceAtLeast(120.dp), short = h < 500.dp) { progOpen = false; active = "head" } }
                                else {
                                    Block("quick") { QuickPanel(st, qRows, if (active == "quick") qSel else -1, compact) { qSel = it } }
                                    Block("focus") { FocusPanel(st, compact) }
                                }
                            }
                        }
                        ModuleLine(st, s0, err, ctl, banks = !progOpen, onEditBank = { ctl.selectBank(it); progOpen = true; active = "head" }, compact = compact) { openRadio(st, ptz) }
                    }
                } else {
                    Seg(listOf(0 to s("head_tab_head"), 1 to s("head_tab_cam"), 2 to s("head_tab_prog")), tab) { tab = it; st.prefs.set("headTab", it.toString()) }
                    @Composable
                    fun Pair2(a: @Composable () -> Unit, b: @Composable () -> Unit) {
                        if (across) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Box(Modifier.weight(1f)) { a() }; Box(Modifier.weight(1f)) { b() } } else { a(); b() }
                    }
                    if (tab == 0) {
                        // боком — коло невисоке, решта праворуч від нього (як у блоці «Голова» на «Зйомці»)
                        val d = if (across) (h - 160.dp).coerceIn(110.dp, 220.dp) else minOf(w - pad * 2 - 32.dp - 76.dp, h - 60.dp - fixed - 54.dp - 92.dp - 64.dp, 420.dp).coerceAtLeast(120.dp)
                        Block("head") { Joystick(ctl, st.lens, ready, s0, d, narrow = true, false, side = across, follow = st.follow) { tab = 2; st.prefs.set("headTab", "2") } }
                        ModuleLine(st, s0, err, ctl, banks = true, onEditBank = { ctl.selectBank(it); tab = 2; st.prefs.set("headTab", "2") }) { openRadio(st, ptz) }
                    } else if (tab == 2) {
                        // програма на телефоні: маленький джойстик (навести), повзунки й «Стоп» — праворуч від нього, щоб уся панель програми з кнопками вміщалась без прокрутки
                        val d = if (across || tight) 110.dp else 130.dp
                        val beside = (if (tight) 112.dp else 140.dp) + lensRows + (if (ready) 0.dp else 44.dp)
                        val top = (if (tight) 66.dp else 110.dp) + (if (d > beside) d else beside) + (if (ctl.smooth && ctl.rampOpen) 142.dp else 0.dp)
                        val list = if (across) h - 384.dp - fixed - 56.dp else h - 68.dp - top - (if (tight) 250.dp else 320.dp)
                        Pair2({ Block("head") { Joystick(ctl, st.lens, ready, s0, d, narrow = true, true, side = true) { tab = 0; st.prefs.set("headTab", "0") } } },
                              { Block("prog") { ProgramPanel(st, list.coerceAtLeast(110.dp), short = across || tight) { tab = 0; st.prefs.set("headTab", "0") } } })
                    } else {
                        Pair2({ Block("quick") { QuickPanel(st, qRows, if (active == "quick") qSel else -1, compact) { qSel = it } } },
                              { Block("focus") { FocusPanel(st, compact) } })
                    }
                }
            }
        }
    }
}

@Composable
internal fun Joystick(ctl: HeadCtl, lens: LensCtl, ready: Boolean, s0: Map<String, Any?>?, d: androidx.compose.ui.unit.Dp, narrow: Boolean, progOpen: Boolean,
                      side: Boolean = false, follow: FollowCtl? = null, brief: Boolean = narrow, onProgram: () -> Unit) {          // side: низький блок — решта праворуч від кола; brief — кнопка стеження лише значком
    var x by ctl::x
    var y by ctl::y
    val speed = ctl.speed
    fun begin() = ctl.begin()
    fun stop() = ctl.stop()
    // коло (обидві осі) + праворуч окрема вертикаль; під ними — окрема горизонталь (побажання: «бывает полезно»)
    // заголовок: крок програми / оцінка положення (лише коли програма відкрита), «Плавно» (+ ⚙ його налаштувань), «Програма»
    val note = if (ctl.running) runNote(ctl) else if (progOpen) "≈ ${deg(ctl.panNow)} · ${deg(ctl.tiltNow)}" else null
    val tight = LocalTight.current                              // низький екран: щільніше
    val squeeze = tight && side                                 // ще й боком: без окремого рядка кроку/положення
    Panel(s("head_ctl"), trailing = {
        if (note != null && !narrow) Text(note, color = if (ctl.running) Pal.accent else Pal.faint, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
        if (follow?.can == true) FollowPill(follow, short = brief || note != null, modifier = Modifier.padding(end = 6.dp), bare = ctl.smooth && brief)
        // у блоці заголовок — свій, тож слову є місце й у вузькому
        PillButton(if (narrow && !LocalInBlock.current) "〰" else "〰 " + s("smooth_btn"), active = ctl.smooth, modifier = Modifier.padding(end = 6.dp).hint(s("smooth_h")), pad = if (narrow) 10.dp else 14.dp) { ctl.switchSmooth(!ctl.smooth); if (!ctl.smooth) ctl.rampOpen = false }
        androidx.compose.animation.AnimatedVisibility(ctl.smooth, enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandHorizontally(), exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkHorizontally()) {
            PillButton("⚙", active = ctl.rampOpen, modifier = Modifier.padding(end = 6.dp).hint(s("ramp_h")), pad = if (narrow) 10.dp else 14.dp) { ctl.rampOpen = !ctl.rampOpen }
        }
        PillButton(s("prog_btn"), active = progOpen, modifier = Modifier.hint(s("prog_btn_h")), pad = if (narrow) 10.dp else 14.dp) { onProgram() }
    }) {
        // телефон: крок програми / положення — рядком під назвою (поряд із кнопками стискали їх)
        if (note != null && narrow && !squeeze) Text(note, color = if (ctl.running) Pal.accent else Pal.faint, fontSize = 12.sp, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        // налаштування плавності — лише на прохання (⚙)
        androidx.compose.animation.AnimatedVisibility(ctl.smooth && ctl.rampOpen, enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(), exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically()) {
            RampSettings(ctl)
        }
        // ручка: за пальцем — одразу, відпустили — м’яко «пружинить» у центр; кільце — швидкість, що реально йде на голову
        val back = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.62f, stiffness = 320f)
        val ax by androidx.compose.animation.core.animateFloatAsState(x, if (x == 0f && y == 0f) back else androidx.compose.animation.core.snap(), label = "jx")
        val ay by androidx.compose.animation.core.animateFloatAsState(y, if (x == 0f && y == 0f) back else androidx.compose.animation.core.snap(), label = "jy")
        val sp = (speed / 100f).coerceAtLeast(0.1f)
        val gx = (ctl.outPan / sp).coerceIn(-1f, 1f); val gy = (-ctl.outTilt / sp).coerceIn(-1f, 1f)
        val showGhost = (ctl.smooth || ctl.running || ctl.guided) && (ctl.outPan != 0f || ctl.outTilt != 0f)
        @Composable
        fun Pads() {
            Box(Modifier.size(d)
                .pointerInput(ready) {
                    if (!ready) return@pointerInput
                    var held = false
                    fun letGo() { if (held) { held = false; ctl.release() } }
                    // finally: якщо жест обірвали (пульт став «не готовий», блок прибрали), onDragEnd/onDragCancel не
                    // викликаються — без цього програма слала останній рух далі («залипання», 05.12.2026)
                    try {
                        detectDragGestures(
                            onDragStart = { o ->
                                val r = size.width / 2f
                                x = ((o.x - r) / r).coerceIn(-1f, 1f); y = ((o.y - r) / r).coerceIn(-1f, 1f)
                                held = true
                                begin()                                       // повтор: міст зупиняє голову без команд за 1 с
                            },
                            onDragEnd = { letGo() }, onDragCancel = { letGo() },
                        ) { ch, _ ->
                            ch.consume()
                            val r = size.width / 2f
                            var nx = (ch.position.x - r) / r; var ny = (ch.position.y - r) / r
                            val m = hypot(nx, ny); if (m > 1) { nx /= m; ny /= m }
                            x = nx; y = ny
                        }
                    } finally { letGo() }
                }) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2
                    val c = Offset(size.width / 2, size.height / 2)
                    drawCircle(Color(0xFF10141A), r, c)
                    drawCircle(Pal.line, r, c, style = Stroke(2f))
                    drawCircle(Pal.line, r * 0.5f, c, style = Stroke(1f))
                    drawLine(Pal.line, Offset(c.x - r * 0.8f, c.y), Offset(c.x + r * 0.8f, c.y), 1f)
                    drawLine(Pal.line, Offset(c.x, c.y - r * 0.8f), Offset(c.x, c.y + r * 0.8f), 1f)
                    if (showGhost) drawCircle(Pal.accent.copy(alpha = 0.55f), r * 0.24f, Offset(c.x + gx * r * 0.8f, c.y + gy * r * 0.8f), style = Stroke(3f))
                    val k = Offset(c.x + ax * r * 0.8f, c.y + ay * r * 0.8f)
                    drawCircle(if (ready) Pal.accent else Pal.panel3, r * 0.2f, k)
                    drawCircle(Color.White.copy(alpha = 0.15f), r * 0.2f, k, style = Stroke(2f))
                }
            }
            SpringTrack(vertical = true, enabled = ready, value = -y, ends = "▲" to "▼", modifier = Modifier.width(64.dp).height(d),
                onStart = { v -> x = 0f; y = -v; begin() }, onMove = { v -> x = 0f; y = -v }, onEnd = { ctl.release() })
        }
        @Composable
        fun Rest() {
        SpringTrack(vertical = false, enabled = ready, value = x, ends = "◀" to "▶", modifier = Modifier.fillMaxWidth().height(if (tight) 40.dp else 48.dp),
            onStart = { v -> y = 0f; x = v; begin() }, onMove = { v -> y = 0f; x = v }, onEnd = { ctl.release() })
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            // вузька колонка (телефон боком): підпис — над повзунком, інакше від повзунка лишалася сама ручка
            val stack = maxWidth < 280.dp
            // щільна розкладка: крок програми, що йде, пишеться на місці підпису повзунка
            val running = squeeze && ctl.running && note != null
            val label = if (running) note.orEmpty() else s("head_speed")
            val ink = if (running) Pal.accent else Pal.dim
            @Composable
            fun Speed(m: Modifier) = Slider(speed, { ctl.changeSpeed(it) }, valueRange = 10f..100f, modifier = m,
                colors = SliderDefaults.colors(thumbColor = Pal.accent, activeTrackColor = Pal.accent, inactiveTrackColor = Pal.panel3))
            Column {
                if (stack) Text(label, color = ink, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!stack) Text(label, color = ink, fontSize = 12.5.sp, lineHeight = 15.sp, modifier = Modifier.widthIn(max = if (squeeze) 190.dp else 108.dp).hint(s("head_speed_h")),
                        maxLines = if (squeeze) 1 else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Speed(if (stack) Modifier.weight(1f).height(if (tight) 28.dp else 32.dp) else if (tight) Modifier.weight(1f).height(32.dp) else Modifier.weight(1f))
                    Text("${speed.toInt()} %", modifier = Modifier.widthIn(min = 42.dp), maxLines = 1)
                    if (!narrow && !side) PillButton(s("stop"), color = Color(0xFF3A1418), modifier = Modifier.width(110.dp).hint(s("stop_h"), touch = false)) { stop() }
                }
            }
        }
        if (narrow || side) PillButton(s("stop"), color = Color(0xFF3A1418), modifier = Modifier.fillMaxWidth()) { stop() }      // телефон: стоп — на всю ширину
        // зум і фокус: блоком FZ-1 на об’єктиві (чи модулем зуму v1) або камерою — як вибрано перемикачами (Lens.kt).
        // Тримати — їде, відпустити — стоп
        val fzOn = ctl.fzPresent
        val zoomRow = lens.unitZoom || lens.camCanZoom == true
        val focusRow = lens.fzFocus
        if (zoomRow || focusRow) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (zoomRow) LensTrack(lens, false, Modifier.weight(1f))
            if (focusRow) LensTrack(lens, true, Modifier.weight(1f))
            if (fzOn) IconBtn("settings", size = 36.dp) { showFz(lens.st) }
        }
        LensSwitches(lens)
        if (fzOn) FzNote(ctl.fz, side)
        // без відповіді моста (s0 == null) про модуль нічого не відомо — не радимо його під’єднувати
        if (!ready && s0 != null) Text(if (s0.bool("present")) s("head_note_proto") else s("head_note_abs"), color = Pal.amber, fontSize = if (side) 10.5.sp else 12.sp, lineHeight = if (side) 12.5.sp else 15.sp)
        }
        if (side) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pads()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { Rest() }
        } else {
            Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Pads() }
            Rest()
        }
    }
}

// Налаштування плавності: наростання, затухання, м’якість; праворуч — як поведеться швидкість (натиснули → відпустили)
@Composable
private fun RampSettings(ctl: HeadCtl) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF0C0E12)).border(1.dp, Pal.line, RoundedCornerShape(12.dp)).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            @Composable
            fun R(label: String, value: String, onStep: (Int) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(label, color = Pal.dim, fontSize = 12.5.sp, modifier = Modifier.weight(1f), maxLines = 1)
                RepeatButton(icon = "minus", modifier = Modifier.width(40.dp), height = 32.dp) { onStep(-1) }
                Text(value, fontSize = 14.sp, modifier = Modifier.width(58.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                RepeatButton(icon = "plus", modifier = Modifier.width(40.dp), height = 32.dp) { onStep(1) }
            }
            fun sec(v: Float) = String.format(java.util.Locale.ROOT, "%.1f", v) + " " + s("sec")
            R(s("ramp_up"), sec(ctl.rampUp)) { ctl.setRamp(up = ctl.rampUp + it * 0.1f) }
            R(s("ramp_down"), sec(ctl.rampDown)) { ctl.setRamp(down = ctl.rampDown + it * 0.1f) }
            R(s("ramp_soft"), "${ctl.soft.toInt()} %") { ctl.setRamp(softPct = ctl.soft + it * 10f) }
        }
        val prof = ctl.profile()
        Canvas(Modifier.width(120.dp).height(108.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF10141A))) {
            val w = size.width; val h = size.height; val pad = 8f
            val path = Path()
            prof.forEachIndexed { i, v -> val px = pad + (w - 2 * pad) * i / (prof.size - 1); val py = h - pad - (h - 2 * pad) * v; if (i == 0) path.moveTo(px, py) else path.lineTo(px, py) }
            drawLine(Pal.line, Offset(pad, h - pad), Offset(w - pad, h - pad), 1f)
            drawPath(path, Pal.accent, style = Stroke(2.5f))
        }
    }
}

// Повзунок «з пружиною»: тягнете — значення −1..+1 (праворуч / вгору — плюс), відпустили — повертається в центр.
@Composable
internal fun SpringTrack(vertical: Boolean, enabled: Boolean, value: Float, ends: Pair<String, String>, modifier: Modifier,
                        onStart: (Float) -> Unit, onMove: (Float) -> Unit, onEnd: () -> Unit) {
    val tm = rememberTextMeasurer()
    val av by androidx.compose.animation.core.animateFloatAsState(value,
        if (value == 0f) androidx.compose.animation.core.spring(dampingRatio = 0.62f, stiffness = 320f) else androidx.compose.animation.core.snap(), label = "track")
    // дії — завжди свіжі: жест живе між перемальовуваннями
    val start by rememberUpdatedState(onStart)
    val move by rememberUpdatedState(onMove)
    val end by rememberUpdatedState(onEnd)
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xFF10141A))
        .pointerInput(enabled, vertical) {
            if (!enabled) return@pointerInput
            fun v(o: Offset): Float = if (vertical) (-(o.y - size.height / 2f) / (size.height / 2f * 0.82f)).coerceIn(-1f, 1f)
                                      else ((o.x - size.width / 2f) / (size.width / 2f * 0.82f)).coerceIn(-1f, 1f)
            var held = false
            fun letGo() { if (held) { held = false; end() } }
            // finally — як у колі джойстика: обірваний жест теж «відпускає» повзунок
            try {
                detectDragGestures(onDragStart = { held = true; start(v(it)) }, onDragEnd = { letGo() }, onDragCancel = { letGo() }) { ch, _ -> ch.consume(); move(v(ch.position)) }
            } finally { letGo() }
        }) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height / 2)
            drawRoundRect(Pal.line, cornerRadius = CornerRadius(16.dp.toPx()), style = Stroke(2f))
            if (vertical) drawLine(Pal.line, Offset(c.x, size.height * 0.12f), Offset(c.x, size.height * 0.88f), 1.5f)
            else drawLine(Pal.line, Offset(size.width * 0.06f, c.y), Offset(size.width * 0.94f, c.y), 1.5f)
            var st = TextStyle(color = Pal.faint, fontSize = 13.sp)
            var a = tm.measure(ends.first, st); var z = tm.measure(ends.second, st)
            if (!vertical) {
                // вузька доріжка (фокус на телефоні): підписи не мають лягати під ручку — дрібніший кегль, а як і так тісно — стрілки
                val room = size.width / 2f - size.height * 0.36f - 12f
                if (maxOf(a.size.width, z.size.width) > room) { st = st.copy(fontSize = 11.sp); a = tm.measure(ends.first, st); z = tm.measure(ends.second, st) }
                if (maxOf(a.size.width, z.size.width) > room) { a = tm.measure("◀", st); z = tm.measure("▶", st) }
            }
            if (vertical) { drawText(a, topLeft = Offset(c.x - a.size.width / 2f, 6f)); drawText(z, topLeft = Offset(c.x - z.size.width / 2f, size.height - z.size.height - 6f)) }
            else { drawText(a, topLeft = Offset(8f, c.y - a.size.height / 2f)); drawText(z, topLeft = Offset(size.width - z.size.width - 8f, c.y - z.size.height / 2f)) }
            val k = if (vertical) Offset(c.x, c.y - av * size.height / 2f * 0.82f) else Offset(c.x + av * size.width / 2f * 0.82f, c.y)
            val r = (if (vertical) size.width else size.height) * 0.36f
            drawCircle(if (enabled) Pal.accent else Pal.panel3, r, k)
            drawCircle(Color.White.copy(alpha = 0.15f), r, k, style = Stroke(2f))
        }
    }
}

// Швидкі налаштування камери в тому ж вікні, що й голова (побажання: «быстрые настройки по яркости, цветности,
// диафрагме и выдержке… все в одном окне»). Шкали — у межах моделі камери (CameraModels) і об’єктива (діафрагма
// визначається при підключенні); витримка — не довша за кадр. Без відомого значення камери кнопки вимкнені — крок від
// невідомого збив би камеру (як на платі). Кожна дія читає значення в момент натискання (а не з минулого кадру).

@Composable
internal fun quickRows(st: AppState): List<QRow> {
    val b = st.bridge
    val m = b.camModel
    val rows = ArrayList<QRow>(5)
    fun stepper(cat: Int, param: Int, list: List<Double>, field: Int = -1, scale: Double = 1.0): Pair<(() -> Unit)?, (() -> Unit)?> {
        val known = b.num(cat, param, maxOf(field, 0)) != null
        fun go(dir: Int) {
            val cur = b.num(cat, param, maxOf(field, 0))?.div(scale) ?: return
            val v = stepIn(list, cur, dir) ?: return
            if (field >= 0) b.setField(cat, param, field, v * scale) else if (cat == 1 && param == 16) b.setField(1, 16, 0, v) else b.set(cat, param, Math.round(v * scale).toDouble())
        }
        return if (known) ({ go(-1) } to { go(1) }) else (null to null)
    }
    if (m.iso.isEmpty() && m.gain.isNotEmpty()) {                     // URSA Broadcast G2 — підсилення замість ISO
        val g = b.num(1, 13)
        stepper(1, 13, m.gain.map { it.toDouble() }).let { (mi, pl) -> rows += QRow(s("q_gain"), g?.toInt()?.let { gainText(it) } ?: "—", mi, pl, hint = s("hud_h_iso")) }
    } else {
        val iso = b.num(1, 14)
        stepper(1, 14, m.iso.map { it.toDouble() }).let { (mi, pl) -> rows += QRow(s("q_iso"), iso?.toInt()?.toString() ?: "—", mi, pl, hint = s("hud_h_iso")) }
    }
    val k = b.num(1, 2, 0)
    stepper(1, 2, kelvinList(b).map { it.toDouble() }, field = 0).let { (mi, pl) ->
        rows += QRow(s("q_wb"), k?.let { "${it.toInt()}K" } ?: "—", mi, pl, s("auto_iris_short") to { b.trigger(1, 3); st.say(s("sent")) }, s("hud_h_wb"))
    }
    val tint = b.num(1, 2, 1)
    stepper(1, 2, (m.tintMin..m.tintMax).map { it.toDouble() }, field = 1).let { (mi, pl) ->
        rows += QRow(s("q_tint"), tint?.toInt()?.let { (if (it > 0) "+" else "") + it } ?: "—", mi, pl, hint = s("q_tint_h"))
    }
    val f = b.irisF()
    val irisOk = b.num(0, 2) != null && !b.irisProbing
    rows += QRow(s("q_iris"), if (b.irisProbing) "…" else f?.let { fnum(it) } ?: "—",
        if (irisOk) ({ b.irisStep(-1) }) else null, if (irisOk) ({ b.irisStep(1) }) else null,
        s("auto_iris_short") to { b.trigger(0, 5); st.say(s("sent")) }, s("hud_h_iris"))
    // ND — лише в камер із вбудованим фільтром (за посібником) і коли камера сама його повідомляє (6K G2 і 6K Pro
    // звуться однаково, а ND має тільки Pro)
    if (m.nd.isNotEmpty() && b.known(1, 16)) {
        val nd = b.num(1, 16)
        stepper(1, 16, m.nd).let { (mi, pl) -> rows += QRow(s("q_nd"), nd?.let { if (it < 0.5) s("q_nd_clear") else "%.0f".format(it) + " " + s("q_nd_stops") } ?: "—", mi, pl, hint = s("q_nd_h")) }
    }
    if (b.angleMode()) {
        val a = b.num(1, 11)?.div(100)
        stepper(1, 11, angleList(b), scale = 100.0).let { (mi, pl) -> rows += QRow(s("q_shutter"), a?.let { angleText(it) } ?: "—", mi, pl, hint = s("hud_h_angle")) }
    } else {
        val sp = b.num(1, 12)
        stepper(1, 12, speedList(b).map { it.toDouble() }).let { (mi, pl) -> rows += QRow(s("q_shutter"), sp?.let { "1/${it.toInt()}" } ?: "—", mi, pl, hint = s("hud_h_shutter")) }
    }
    return rows
}

@Composable
internal fun QuickPanel(st: AppState, rows: List<QRow>, sel: Int, compact: Boolean, onSel: (Int) -> Unit) {
    val b = st.bridge
    val camOk = b.online && b.info.ble == "connected"
    Panel(s("quick")) {
      BoxWithConstraints(Modifier.fillMaxWidth()) {
        // вузько (телефон): вужчі кнопки й значення; зовсім вузько — назва окремим рядком (інакше вона ставала
        // стовпчиком по одній літері — 05.12.2026)
        val tier = if (maxWidth >= 380.dp) 0 else if (maxWidth >= 270.dp) 1 else 2
        val btn = if (tier == 0) 46.dp else 40.dp
        val valW = if (tier == 0) 78.dp else 68.dp
        val extraW = if (tier == 0) 76.dp else 56.dp
        val gap = if (tier == 0) 8.dp else 5.dp
        val bh = if (compact) 30.dp else 36.dp
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else if (tier == 2) 6.dp else 10.dp)) {
            rows.forEachIndexed { i, r ->
                val frame = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (i == sel) Pal.accent.copy(alpha = 0.14f) else Color.Transparent)
                    .pointerInput(i) { awaitPointerEventScope { while (true) { if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) onSel(i) } } }
                    .padding(horizontal = if (tier == 0) 4.dp else 2.dp, vertical = 2.dp)
                val color = if (i == sel) Pal.text else Pal.dim
                @Composable
                fun Extra() = Box(Modifier.width(extraW)) { r.extra?.let { (t, go) -> PillButton(t, enabled = camOk, pad = if (tier == 0) 14.dp else 4.dp, modifier = if (tier == 0) Modifier else Modifier.fillMaxWidth()) { go() } } }
                if (tier < 2) Row(frame, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Box(Modifier.weight(1f)) { Text(r.label, color = color, fontSize = if (tier == 0) 13.sp else 12.sp, lineHeight = 15.sp, modifier = Modifier.hint(r.hint)) }
                    RepeatButton(icon = "minus", enabled = camOk && r.minus != null, modifier = Modifier.width(btn), height = bh) { r.minus?.invoke() }
                    FitText(r.value, if (tier == 0) 17.sp else 16.sp, Modifier.width(valW), weight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    RepeatButton(icon = "plus", enabled = camOk && r.plus != null, modifier = Modifier.width(btn), height = bh) { r.plus?.invoke() }
                    Extra()
                } else Column(frame, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(r.label, color = color, fontSize = 12.sp, modifier = Modifier.hint(r.hint))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                        RepeatButton(icon = "minus", enabled = camOk && r.minus != null, modifier = Modifier.weight(1f), height = bh) { r.minus?.invoke() }
                        FitText(r.value, 16.sp, Modifier.weight(1.4f), weight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                        RepeatButton(icon = "plus", enabled = camOk && r.plus != null, modifier = Modifier.weight(1f), height = bh) { r.plus?.invoke() }
                        Extra()
                    }
                }
            }
        }
      }
        // сцени 1–10 (у мості): натиснути — повернути; порожня — зберегти поточні; тримати — перезаписати чи стерти
        SceneRow(st)
        if (!camOk) Text(s("set_nocam"), color = Pal.amber, fontSize = 12.sp)
    }
}

// Фокус камери (через Bluetooth моста, як колесо в «Зйомці»): тягнете повзунок — фокус їде, що далі від центру — то
// швидше (праворуч — далі, ліворуч — ближче); відпустили — зупинився. Кнопки: − / + — точно, −− / ++ — грубо (з
// автоповтором); з клавіатури ↑↓ (Shift — грубо). AF — автофокус. Pocket 4K положення фокуса не повідомляє, лише
// дистанцію текстом (12.12) — її й показуємо.
const val FOCUS_FINE = 0.005
const val FOCUS_COARSE = 0.03

@Composable
internal fun FocusPanel(st: AppState, compact: Boolean) {
    val b = st.bridge
    val scope = rememberCoroutineScope()
    var v by remember { mutableFloatStateOf(0f) }
    val lens = st.lens
    val byFz = lens.focusByFz                              // фокус крутить блок FZ-1, а не камера
    val camOk = b.online && b.info.ble == "connected"
    val moveOk = if (byFz) b.online else camOk             // кроки й повзунок руху
    fun end() { lens.stopFocus(); v = 0f }
    DisposableEffect(Unit) { onDispose { if (v != 0f) end() } }          // блок прибрали посеред руху повзунком
    // фокус A/B/C — у мості (/api/camx): положення — оцінка моста (Pocket 4K фокус не повідомляє)
    val fx = b.camx["focus"].obj()
    val pos = fx.num("pos")?.toFloat()
    val slots = fx["slots"].arr().map { (it as? Double)?.toFloat() }
    val tSec = (fx.num("t") ?: 1.5).toFloat()
    var drag by remember { mutableStateOf<Float?>(null) }
    var lastSend by remember { mutableStateOf(0L) }
    fun camx(q: Map<String, String>, ok: String? = null) = scope.launch {
        if (q["focus"] == "go") b.userFocus()                  // фокус крутять руками — автофокус по зоні відступає
        runCatching { b.camxOp(q) }.onSuccess { if (ok != null) st.say(ok) }.onFailure { st.say(errText(it)) }
    }
    fun setPos(x: Float) = b.focusTo(x) { st.say(errText(it)) }
    val at = lens.position(pos)
    Panel(s(if (byFz) "head_focus_fz" else "head_focus"), trailing = {
        if (lens.focusChoice) { ViaSwitch("", lens.focusVia) { lens.chooseFocus(it) }; Spacer(Modifier.width(10.dp)) }
        // що захоплює довге натискання на картинці (точка / об’єкт / зона) — тут, у заголовку: рядок із повзунком не вужчає
        if (st.video.session?.analyzer != null && !byFz) { AfShapeMenu(st); Spacer(Modifier.width(10.dp)) }
        focusDistance(b.text(12, 12))?.let { Text(s("focus_at", it), color = Pal.dim, fontSize = 12.5.sp, maxLines = 1, modifier = Modifier.hint(s("focus_dist_h"))) }
    }) {
      val gap = if (LocalInBlock.current) 8.dp else 10.dp
      BoxWithConstraints(Modifier.fillMaxWidth()) {
       val roomy = maxWidth >= 430.dp
       val narrow = maxWidth < 330.dp                // телефон: без слова «перехід», менші ±, кроки окремим рядком
       val inline = compact && !narrow               // −− − [повзунок] + ++ AF одним рядком
       Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        // положення фокуса (0 — близько, 1 — далеко): як кільце фокуса; без нього A/B/C не знають, звідки їхати
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(s("focus_pos"), color = Pal.dim, fontSize = 12.5.sp, modifier = Modifier.widthIn(max = 100.dp).hint(s(if (byFz) "focus_pos_fz_h" else "focus_pos_h")), maxLines = 1)
            Slider(drag ?: at ?: 0.5f, { x ->
                drag = x
                val now = System.currentTimeMillis()
                if (byFz) { if (now - lastSend > 90) { lastSend = now; lens.moveTo(x) } }
                else setPos(x)
            }, onValueChangeFinished = { drag?.let { if (byFz) lens.moveTo(it) else setPos(it) }; drag = null },     // останнє значення — завжди, вслід за поточним
                enabled = if (byFz) b.online && at != null else camOk, modifier = Modifier.weight(1f).height(30.dp),
                colors = SliderDefaults.colors(thumbColor = if (at == null) Pal.panel3 else Pal.accent, activeTrackColor = Pal.accent.copy(alpha = 0.5f), inactiveTrackColor = Pal.panel3))
            Text(at?.let { "${Math.round(it * 100)} %" } ?: "—", fontSize = 13.sp, modifier = Modifier.widthIn(min = 34.dp).hint(s(if (byFz) "focus_pos_fz_h" else "focus_pos_h")), maxLines = 1)
        }
        // кнопки −− / − / + / ++ — завжди (побажання: «кнопки −− − + ++ нужны!»): у низькому вікні — у рядку повзунка
        // (−− − [повзунок] + ++ AF), щоб не додавати висоти; у звичайному — окремим рядком, більші
        val steps = listOf("−−" to -FOCUS_COARSE, "−" to -FOCUS_FINE, "+" to FOCUS_FINE, "++" to FOCUS_COARSE)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact || narrow) 6.dp else 10.dp)) {
            if (inline) for ((t, d) in steps.take(2))
                RepeatButton(label = t, enabled = moveOk, modifier = Modifier.width(40.dp).hint(s("focus_hint"), touch = false), height = 36.dp) { lens.step(d) }
            SpringTrack(vertical = false, enabled = moveOk, value = v, ends = s("near") to s("far"), modifier = Modifier.weight(1f).height(if (compact) 36.dp else 44.dp),
                onStart = { x -> v = x; lens.focusTrack(x) }, onMove = { x -> v = x; lens.focusTrack(x) }, onEnd = { end() })
            if (inline) for ((t, d) in steps.drop(2))
                RepeatButton(label = t, enabled = moveOk, modifier = Modifier.width(40.dp).hint(s("focus_hint"), touch = false), height = 36.dp) { lens.step(d) }
            PillButton("AF", enabled = camOk, modifier = Modifier.hint(s(if (st.af.led) "hf_f_again_h" else "focus_af_h")), pad = if (narrow) 10.dp else 14.dp) { st.autofocus() }
            // «Слід»: після фокусування по зоні (довге натискання на картинці) стежити за предметом; лише там, де програма бачить кадри
            // Поки голова когось веде, вона ж каже й про фокус на ньому
            if (st.video.session?.analyzer != null && !byFz) { val hf = st.follow; val lead = hf.leading
                PillButton(s("af_follow"), enabled = camOk, active = if (lead) st.af.led else st.af.follow, modifier = Modifier.hint(s(if (lead) "hf_focus_h" else "af_follow_h")), pad = if (narrow) 8.dp else 10.dp) {
                    if (lead) hf.changeFocus(if (st.af.led) 0 else 1) else st.af.changeFollow(!st.af.follow)
                } }
        }
        if (!inline) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((t, d) in steps)
                RepeatButton(label = t, enabled = moveOk, modifier = Modifier.weight(1f).hint(s("focus_hint"), touch = false), height = if (compact) 32.dp else 36.dp) { lens.step(d) }
        }
        // A/B/C: натиснути — плавно перейти (за «перехід»), тримати — запам’ятати поточний фокус (лише фокус камерою:
        // положення рахує міст за її командами)
        val step = if (narrow) 30.dp else 34.dp
        if (byFz) Text(s(if (at == null) "focus_fz_nolim" else "focus_fz_note"), color = if (at == null) Pal.amber else Pal.faint, fontSize = 11.5.sp, lineHeight = 15.sp)
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrow) 5.dp else 8.dp)) {
            if (roomy) Text(s("focus_mem"), color = Pal.dim, fontSize = 12.5.sp, maxLines = 1, modifier = Modifier.hint(s("focus_abc_hint")))
            for (i in 0..2) {
                val name = "ABC"[i].toString()
                val set = slots.getOrNull(i) != null
                val bg by androidx.compose.animation.animateColorAsState(if (set) Pal.accent.copy(alpha = 0.22f) else Pal.panel3, androidx.compose.animation.core.tween(200), label = "abc")
                Box(Modifier.weight(1f).hint(s("focus_abc_hint"), touch = false).height(if (compact) 34.dp else 38.dp).clip(RoundedCornerShape(10.dp)).background(bg)
                    .border(1.dp, if (set) Pal.accent else Pal.line, RoundedCornerShape(10.dp))
                    .pointerInput(camOk, set) {
                        if (!camOk) return@pointerInput
                        detectTapGestures(
                            onTap = { if (set) camx(mapOf("focus" to "go", "slot" to i.toString())) else st.say(s("focus_abc_hint")) },
                            onLongPress = { camx(mapOf("focus" to "store", "slot" to i.toString()), s("focus_stored", name)) })
                    }, contentAlignment = Alignment.Center) {
                    FitText(name + (slots.getOrNull(i)?.let { " · ${Math.round(it * 100)} %" } ?: ""), 14.sp,
                        Modifier.padding(horizontal = 2.dp), color = if (camOk) Pal.text else Pal.faint, weight = androidx.compose.ui.text.font.FontWeight.SemiBold, min = 9.sp)
                }
            }
            if (!narrow) Text(s("focus_abc_t"), color = Pal.faint, fontSize = 11.5.sp, modifier = Modifier.hint(s("focus_abc_t_h")))
            RepeatButton(icon = "minus", enabled = camOk, modifier = Modifier.width(step), height = 34.dp) { camx(mapOf("focus" to "t", "v" to "%.1f".format(java.util.Locale.ROOT, (tSec - 0.5f).coerceAtLeast(0.2f)))) }
            FitText(dec(tSec.toDouble()) + " " + s("sec"), 13.sp, Modifier.width(if (narrow) 36.dp else 40.dp).hint(s("focus_abc_t_h")), min = 9.sp)
            RepeatButton(icon = "plus", enabled = camOk, modifier = Modifier.width(step), height = 34.dp) { camx(mapOf("focus" to "t", "v" to "%.1f".format(java.util.Locale.ROOT, (tSec + 0.5f).coerceAtMost(10f)))) }
        }
        if (!camOk && !byFz) Text(s("focus_nocam"), color = Pal.amber, fontSize = 11.5.sp, lineHeight = 15.sp)
       }
      }
    }
}

// Пресети камери 1–10: натиснути — повернути налаштування (міст шле їх камері); порожній — зберегти поточні значення камери
// вибраними групами; тримати збережений — перезаписати чи стерти. Зберігає міст (спільне для веба й програм).
// Без вибору — лише експозиція й баланс: формат запису міняє і картинку в ефірі (23.12.2026), його — свідомо.
@Composable
private fun SceneRow(st: AppState) {
    val b = st.bridge
    val groups = listOf(1, 2, 4, 8, 16, 32, 64).filter { it != 4 || b.limits.nd.isNotEmpty() }       // ND-фільтра в моделі немає — не пропонуємо
    val scope = rememberCoroutineScope()
    val camOk = b.online && b.info.ble == "connected"
    val sc = b.camx["scenes"].arr().map { it.arr().mapNotNull { x -> (x as? Double)?.toInt() } }
    fun saveDialog(i: Int) {
        st.dialog = {
            var mask by remember { mutableStateOf(sc.getOrNull(i)?.getOrNull(1)?.takeIf { it > 0 } ?: 3) }
            AppDialog(st, s("scene_save", i + 1), buttons = {
                androidx.compose.material3.TextButton(enabled = mask != 0, onClick = { st.dialog = null; scope.launch { runCatching { b.presetSave(i, mask) }.onSuccess { st.say(s("saved")) }.onFailure { st.say(errText(it)) } } }) { Text(s("save")) }
                if ((sc.getOrNull(i)?.getOrNull(0) ?: 0) > 0) androidx.compose.material3.TextButton({ st.dialog = null; scope.launch { runCatching { b.presetClear(i) } } }) { Text(s("scene_clear"), color = Pal.rec) }
            }) {
                Text(s("scene_groups"), color = Pal.dim, fontSize = 13.sp)
                for (g in groups) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { mask = mask xor g }, verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(mask and g != 0, { mask = mask xor g })
                    Text(s("scene_g$g"), modifier = Modifier.weight(1f))
                }
                if (mask and (16 or 32 or 64) != 0) Text(s("scene_silent"), color = Pal.dim, fontSize = 12.5.sp)
            }
        }
    }
    @Composable
    fun RowScope.Scenes() {
        for (i in 0 until 10) {
            val n = sc.getOrNull(i)?.getOrNull(0) ?: 0
            val bg by androidx.compose.animation.animateColorAsState(if (n > 0) Pal.panel3 else Color(0xFF0C0E12), androidx.compose.animation.core.tween(200), label = "scene")
            val has = if (n > 0) sc[i].getOrNull(1) ?: 0 else 0                            // що всередині: назви груп без пояснень у дужках
            val what = if (has == 0) s("scene_hint") else s("scene_has", i + 1, groups.filter { has and it != 0 }.joinToString(", ") { s("scene_g$it").substringBefore(" (").lowercase() })
            Box(Modifier.weight(1f).hint(what, touch = false).height(34.dp).clip(RoundedCornerShape(8.dp)).background(bg).border(1.dp, Pal.line, RoundedCornerShape(8.dp))
                .pointerInput(camOk, n) {
                    if (!camOk) return@pointerInput
                    detectTapGestures(
                        onTap = { if (n > 0) scope.launch { runCatching { b.presetLoad(i) }.onSuccess { st.say(s("scene_loaded", i + 1)) }.onFailure { st.say(errText(it)) } } else saveDialog(i) },
                        onLongPress = { saveDialog(i) })
                }, contentAlignment = Alignment.Center) {
                FitText("${i + 1}", 13.5.sp, color = if (n > 0 && camOk) Pal.text else Pal.faint, min = 9.sp)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // вузько — підпис над рядом, щоб усі десять кнопок мали ширину
        if (maxWidth < 330.dp) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(s("scenes"), color = Pal.dim, fontSize = 11.5.sp, modifier = Modifier.hint(s("scene_hint")))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { Scenes() }
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(s("scenes"), color = Pal.dim, fontSize = 12.5.sp, modifier = Modifier.padding(end = 4.dp).hint(s("scene_hint")))
            Scenes()
        }
    }
}

@Composable
internal fun ModuleLine(st: AppState, s0: Map<String, Any?>?, err: String?, ctl: HeadCtl, banks: Boolean, onEditBank: (Int) -> Unit, compact: Boolean = false, onRadio: () -> Unit) {
    val present = s0?.bool("present") == true
    val inBlock = LocalInBlock.current
    Column(Modifier.fillMaxWidth().then(if (inBlock) Modifier else Modifier.clip(RoundedCornerShape(16.dp)).background(Pal.panel).border(1.dp, Pal.line, RoundedCornerShape(16.dp)))
        .animateContentSize(androidx.compose.animation.core.tween(220)).padding(horizontal = if (inBlock) 8.dp else 16.dp, vertical = if (compact) 6.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val ready = s0?.bool("ready") == true
            val silent = ready && ctl.answers == false
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(if (silent) Pal.rec else if (ready) Pal.ok else if (present) Pal.amber else if (s0 == null && err == null) Pal.faint else Pal.rec))
            Column(Modifier.weight(1f).hint(s("head_state_h"))) {
                Text(when {
                    s0 == null && err == null -> s("head_loading")
                    s0 == null -> errText(Exception(err))
                    silent -> s("head_silent")
                    ready -> s(if (ctl.answers == true) "head_online" else "head_ready")
                    present -> s("head_found")
                    else -> s("head_absent")
                }, color = if (silent) Pal.rec else Pal.text, fontSize = 14.sp)
                if (s0 != null && !compact) Text(protoName(s0["protocol"].obj()).ifEmpty { s("head_noproto") }, color = Pal.faint, fontSize = 11.5.sp, lineHeight = 14.sp,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            PillButton(s("head_radio_btn"), modifier = Modifier.hint(s("head_radio_h"))) { onRadio() }
        }
        // банки готових програм — завжди тут, у зоні керування головою (побажання: «банки с готовыми программами всегда
        // должны находиться в зоне панели управления головой… внизу панели вижу для них место»): банк із програмою —
        // одне натискання пускає, під час ходу на ньому ■ і крок (натиснули — стоп); порожній — відкриває запис у нього
        if (banks) BoxWithConstraints(Modifier.fillMaxWidth()) {
          val stacked = maxWidth < 400.dp          // телефон: підпис над банками, інакше номерам не лишалося ширини
          Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
           if (stacked) Text(s("prog_bar"), color = Pal.dim, fontSize = 11.sp, modifier = Modifier.hint(s("prog_bar_h")))
           Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (stacked) 3.dp else 4.dp)) {
            if (!stacked) Text(s("prog_bar"), color = Pal.dim, fontSize = 12.sp, modifier = Modifier.padding(end = 4.dp).hint(s("prog_bar_h")))
            for (i in 0 until HeadCtl.BANKS) {
                val n = ctl.bankSize(i)
                val run = ctl.running && ctl.runningBank == i
                val bg by androidx.compose.animation.animateColorAsState(if (run) Pal.accent else if (n > 0) Pal.panel3 else Color(0xFF0C0E12), androidx.compose.animation.core.tween(200), label = "bar")
                val hint = when { run -> s("bank_run_h", i + 1); n > 1 -> s("bank_prog_h", i + 1, n); n == 1 -> s("bank_place_h", i + 1); else -> s("bank_empty_h", i + 1) }
                val edit by androidx.compose.runtime.rememberUpdatedState(onEditBank)
                Box(Modifier.weight(1f).hint(hint, touch = false).height(if (compact) 34.dp else 40.dp).clip(RoundedCornerShape(8.dp)).background(bg).border(1.dp, Pal.line, RoundedCornerShape(8.dp))
                    // долге натискання чи права кнопка — меню номера: відкрити або видалити
                    .pointerInput(i) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; programMenu(st, i) { edit(it) } } } } }
                    .pointerInput(i) { detectTapGestures(onLongPress = { programMenu(st, i) { edit(it) } }) {
                        when { ctl.running && ctl.runningBank == i -> ctl.stop(); ctl.bankSize(i) > 0 -> ctl.runBank(i); else -> edit(i) }
                    } },
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FitText(if (run) "■ ${i + 1}" else "${i + 1}", 13.5.sp, min = 8.5.sp, color = if (run) Color.Black else if (n > 0) Pal.text else Pal.faint)
                        if (run && n > 1) FitText("${ctl.runStepAny + 1}/$n", 9.5.sp, min = 7.sp, color = Color.Black.copy(alpha = 0.65f))
                        else if (n > 0) FitText(bankMark(n), 9.5.sp, min = 7.sp, color = Pal.faint)
                    }
                }
            }
            PillButton("⟳", active = ctl.loop, modifier = Modifier.width(if (stacked) 38.dp else 44.dp).hint(s("prog_loop_h")), pad = 4.dp) { ctl.setLoop(!ctl.loop) }
           }
          }
        }
    }
}

@Composable
private fun ModulePanel(s0: Map<String, Any?>?, err: String?) {
    Panel(s("head_mod")) {
        val present = s0?.bool("present") == true
        Row(verticalAlignment = Alignment.CenterVertically) {
            // до першої відповіді моста — «Читаю стан…», а не «Міст не відповідає» (так було на секунду при кожному вході)
            Box(Modifier.width(10.dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(if (s0?.bool("ready") == true) Pal.ok else if (present) Pal.amber else if (s0 == null && err == null) Pal.faint else Pal.rec))
            Spacer(Modifier.width(10.dp))
            Text(when { s0 == null && err == null -> s("head_loading"); s0 == null -> errText(Exception(err)); s0.bool("ready") -> s("head_ready"); present -> s("head_found"); else -> s("head_absent") }, style = MaterialTheme.typography.titleMedium)
        }
        if (s0 != null) {
            val r = s0["radio"].obj()
            val tx = s0["tx"].obj()
            val proto = s0["protocol"].obj()
            for ((k, v) in listOf(
                s("head_proto") to (protoName(proto).ifEmpty { s("head_noproto") }),
                s("radio") to listOf("${s("channel")} ${(r.num("ch") ?: 0.0).toInt()}", "${2400 + (r.num("ch") ?: 0.0).toInt()} MHz", r.str("rate"), r.str("addr").uppercase()).filter { it.isNotBlank() }.joinToString(" · "),
                s("radio_tx") to s("radio_tx_n", (tx.num("ok") ?: 0.0).toInt(), (tx.num("noack") ?: 0.0).toInt(), (tx.num("fail") ?: 0.0).toInt()),
            )) Row { Text(k, color = Pal.dim, modifier = Modifier.width(130.dp)); Text(v) }
        }
    }
}

@Composable
private fun RadioPanel(st: AppState, s0: Map<String, Any?>?, onStatus: (Map<String, Any?>) -> Unit) {
    val r = s0?.get("radio").obj()
    var ch by remember(r.num("ch")) { mutableStateOf((r.num("ch") ?: 2.0).toInt().toString()) }
    var addr by remember(r.str("addr")) { mutableStateOf(r.str("addr").uppercase()) }
    var payload by remember(r.num("payload")) { mutableStateOf((r.num("payload") ?: 32.0).toInt().toString()) }
    var rate by remember(r.str("rate")) { mutableStateOf(r.str("rate").ifEmpty { "2M" }) }
    var pwr by remember(r.num("pwr")) { mutableStateOf((r.num("pwr") ?: 3.0).toInt()) }
    var crc by remember(r.num("crc")) { mutableStateOf((r.num("crc") ?: 1.0).toInt()) }
    var ack by remember(r["ack"]) { mutableStateOf(r.bool("ack")) }
    val zd = s0?.get("zoomDev").obj()
    var zOn by remember(zd["on"]) { mutableStateOf(zd.bool("on")) }
    var zAddr by remember(zd.str("addr")) { mutableStateOf(zd.str("addr").uppercase().ifEmpty { "425A4F4F4D" }) }
    Panel(s("radio")) {
        Text(s("radio_note"), color = Pal.dim, fontSize = 12.sp, lineHeight = 16.sp)
        LabeledRow(s("channel")) { OutlinedTextField(ch, { ch = it.filter(Char::isDigit).take(3) }, singleLine = true, modifier = Modifier.width(120.dp)) }
        LabeledRow(s("rate")) { Seg(listOf(0 to "250k", 1 to "1M", 2 to "2M"), listOf("250k", "1M", "2M").indexOf(rate)) { rate = listOf("250k", "1M", "2M")[it] } }
        LabeledRow(s("pwr")) { Seg(listOf(0 to "−18", 1 to "−12", 2 to "−6", 3 to "0 dBm"), pwr) { pwr = it } }
        LabeledRow(s("addr")) { OutlinedTextField(addr, { addr = it.uppercase().filter { c -> c.isDigit() || c in 'A'..'F' }.take(10) }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        LabeledRow(s("payload")) { OutlinedTextField(payload, { payload = it.filter(Char::isDigit).take(2) }, singleLine = true, modifier = Modifier.width(120.dp)) }
        LabeledRow("CRC") { Seg(listOf(0 to "—", 1 to "1 B", 2 to "2 B"), crc) { crc = it } }
        LabeledRow(s("ack")) { Switch(ack, { ack = it }) }
        // модуль зуму на об’єктив (nRF24, у розробці): той самий канал, своя адреса; протокол — у src/ptz.cpp
        LabeledRow(s("zoom_dev")) { Switch(zOn, { zOn = it }) }
        if (zOn) LabeledRow(s("zoom_addr")) { OutlinedTextField(zAddr, { zAddr = it.uppercase().filter { c -> c.isDigit() || c in 'A'..'F' }.take(10) }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        if (zOn) Text(s("zoom_note", (zd.num("ok") ?: 0.0).toInt(), (zd.num("noack") ?: 0.0).toInt()), color = Pal.faint, fontSize = 12.sp)
        // блок FZ-1 міст шукає сам (адреса — від адреси модуля зуму), вимикач модуля зуму v1 йому не потрібен
        val fzd = st.head.fz
        if (fzd.bool("present")) Text(s("fz_found", (fzd.num("ok") ?: 0.0).toInt(), (fzd.num("noack") ?: 0.0).toInt()), color = Pal.faint, fontSize = 12.sp)
        PillButton(s("save"), active = true) {
            st.run({
                val res = st.bridge.ptz("/config", mapOf("ch" to ch, "rate" to rate, "pwr" to pwr.toString(), "addr" to addr, "payload" to payload, "crc" to crc.toString(), "ack" to if (ack) "1" else "0", "zoom" to if (zOn) "1" else "0", "zaddr" to zAddr))
                if (res["ok"] == false) throw Exception(res.str("error"))
                onStatus(res)
            }, s("saved"))
        }
    }
}

@Composable
private fun PacketsPanel(st: AppState, s0: Map<String, Any?>?, rx: List<String>, onStatus: (Map<String, Any?>) -> Unit) {
    var hex by remember { mutableStateOf("") }
    var bars by remember { mutableStateOf<List<Int>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    val present = s0?.bool("present") == true
    Panel(s("packets")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(hex, { hex = it }, singleLine = true, placeholder = { Text("A5 01 7F 00 …") }, modifier = Modifier.weight(1f), enabled = present)
            PillButton(s("send"), enabled = present) { st.run({ val r = st.bridge.ptz("/raw", post = hex); st.say("TX: " + r.str("result")) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s("listen"), modifier = Modifier.weight(1f))
            Switch(s0?.bool("listen") == true, { on -> st.run({ onStatus(st.bridge.ptz("/listen", mapOf("on" to if (on) "1" else "0"))) }) }, enabled = present)
        }
        if (rx.isNotEmpty()) Text(rx.takeLast(12).joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Pal.dim,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF07080A)).padding(10.dp))
        PillButton(if (scanning) "…" else s("scan"), enabled = present && !scanning) {
            scanning = true
            st.run({ try { bars = st.bridge.ptz("/scan", mapOf("sweeps" to "4"), timeout = 15000)["counts"].arr().map { ((it as? Double) ?: 0.0).toInt() } } finally { scanning = false } })
        }
        if (bars.isNotEmpty()) {
            val mx = (bars.maxOrNull() ?: 1).coerceAtLeast(1)
            Canvas(Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0C0E12))) {
                val w = size.width / bars.size
                bars.forEachIndexed { i, c ->
                    val h = size.height * c / mx
                    drawRect(if (i in listOf(12, 37, 62)) Pal.amber else Pal.accent, Offset(i * w, size.height - h), Size(w * 0.8f, h))
                }
            }
            Text(s("scan_hint"), color = Pal.faint, fontSize = 12.sp)
        }
    }
}

// ---- Схема підключення nRF24 до плати (малюється програмою) — лише в довідці, не в робочому режимі
@Composable
fun WiringFigure() {
    val tm = rememberTextMeasurer()
    Canvas(Modifier.fillMaxWidth().aspectRatio(760f / 360f).clip(RoundedCornerShape(10.dp)).background(Color(0xFF101318))) { drawWiring(tm) }
    Text(s("w_notes"), color = Pal.dim, fontSize = 12.5.sp)
}

private fun DrawScope.drawWiring(tm: androidx.compose.ui.text.TextMeasurer) {
    val k = size.width / 760f
    fun o(x: Float, y: Float) = Offset(x * k, y * k)
    fun txt(t: String, x: Float, y: Float, c: Color = Pal.text, sz: Float = 12f, right: Boolean = false) {
        val l = tm.measure(t, TextStyle(color = c, fontSize = (sz * k * 0.75f).sp))
        drawText(l, topLeft = Offset(if (right) x * k - l.size.width else x * k, y * k - l.size.height * 0.75f))
    }
    drawRoundRect(Pal.panel2, o(30f, 34f), Size(230 * k, 312 * k), CornerRadius(12 * k))
    txt("ESP32-32E 2.8″", 48f, 62f, Pal.text, 16f)
    txt("P3 · SPI · MX1.25", 228f, 104f, Pal.dim, right = true)
    txt("P4 · MX1.25", 228f, 242f, Pal.dim, right = true)
    val left = listOf("1 · MOSI · IO23" to 124f, "2 · MISO · IO19" to 149f, "3 · SCK · IO18" to 174f, "4 · CS · IO27" to 199f, "1 · 3V3" to 262f, "2 · IO35" to 282f, "3 · —" to 302f, "4 · GND" to 322f)
    for ((t, y) in left) { txt(t, 228f, y + 4, if (t.contains("—")) Pal.faint else Pal.text, right = true); drawCircle(Pal.dim, 4 * k, o(248f, y)) }
    // Модуль nRF24L01+ mini (Si24R1): чорна плата, 8 виводів в один ряд — 1 +3.3V, 2 GND, 3 CE, 4 CSN, 5 SCK, 6 MOSI,
    // 7 MISO, 8 IRQ (як надруковано на модулі). 01.12.2026: раніше малювали модуль 2×4 (1 — GND, 2 — VCC) — у mini
    // живлення навпаки. Смуги проводів розведені так, щоб жоден не йшов упритул до іншого.
    val red = Color(0xFFEF4444); val white = Color(0xFFE9ECF1); val gold = Color(0xFFC9A24A)
    txt("nRF24L01+ mini · Si24R1", 548f, 52f, Pal.text, 14f)
    drawRoundRect(Color(0xFF0B0C0F), o(530f, 92f), Size(200 * k, 246 * k), CornerRadius(8 * k))
    drawRoundRect(Pal.line, o(530f, 92f), Size(200 * k, 246 * k), CornerRadius(8 * k), style = Stroke(1.2f * k))
    drawRoundRect(Color(0xFF1A1C21), o(618f, 128f), Size(40 * k, 40 * k), CornerRadius(3 * k))
    txt("Si24R1", 624f, 152f, Pal.dim, 9f)
    drawRoundRect(Color(0xFF9AA0A8), o(616f, 270f), Size(36 * k, 22 * k), CornerRadius(4 * k))
    val ant = Path().apply {
        moveTo(690 * k, 318 * k); lineTo(690 * k, 110 * k); lineTo(716 * k, 110 * k)
        var y = 110f; var right = true
        while (y < 290f) { lineTo((if (right) 716f else 700f) * k, (y + 30) * k); y += 30; right = !right; lineTo((if (right) 716f else 700f) * k, y * k) }
        lineTo(716 * k, 318 * k)
    }
    drawPath(ant, gold, style = Stroke(4 * k))
    val pins = listOf("+3.3V", "GND", "CE", "CSN", "SCK", "MOSI", "MISO", "IRQ")
    pins.forEachIndexed { i, t ->
        val y = 110f + i * 30
        txt(t, 554f, y + 4, if (t == "IRQ") Pal.dim else Pal.text)
        drawCircle(gold, 6 * k, o(540f, y))
    }
    fun wire(c: Color, vararg pts: Pair<Float, Float>, dashed: Boolean = false) {
        for (i in 0 until pts.size - 1) drawLine(c, o(pts[i].first, pts[i].second), o(pts[i + 1].first, pts[i + 1].second), 3 * k,
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(7 * k, 5 * k)) else null)
    }
    wire(Color(0xFF4C8DFF), 252f to 124f, 330f to 124f, 330f to 260f, 534f to 260f)          // MOSI → 6
    wire(Color(0xFFB07CFF), 252f to 149f, 352f to 149f, 352f to 290f, 534f to 290f)          // MISO → 7
    wire(Color(0xFFF0B429), 252f to 174f, 374f to 174f, 374f to 230f, 534f to 230f)          // SCK → 5
    wire(Color(0xFF2FBF71), 252f to 199f, 534f to 199f)                                       // CS → CSN 4
    wire(red, 252f to 262f, 300f to 262f, 300f to 110f, 534f to 110f)                         // 3V3 → +3.3V 1
    wire(Color(0xFF8D95A5), 252f to 282f, 440f to 282f, 440f to 320f, 534f to 320f, dashed = true)   // IO35 → IRQ 8
    wire(white, 252f to 322f, 418f to 322f, 418f to 140f, 534f to 140f)                       // GND → GND 2
    // CE → +3.3V: перемичка «перестрибує» провід GND (з ним не з’єднана)
    wire(red, 534f to 170f, 516f to 170f, 516f to 146f); wire(red, 516f to 134f, 516f to 110f)
    drawArc(red, 90f, 180f, false, o(510f, 134f), Size(12 * k, 12 * k), style = Stroke(3 * k))
    drawCircle(red, 4 * k, o(516f, 110f))
    // конденсатор між +3.3V і GND біля модуля
    drawLine(white, o(483f, 121f), o(501f, 121f), 2.4f * k); drawLine(white, o(483f, 129f), o(501f, 129f), 2.4f * k)
    drawLine(white, o(492f, 110f), o(492f, 121f), 2.4f * k); drawLine(white, o(492f, 129f), o(492f, 140f), 2.4f * k)
    drawCircle(red, 3.5f * k, o(492f, 110f)); drawCircle(white, 3.5f * k, o(492f, 140f))
    txt("10–47 µF", 478f, 100f, Pal.text, 11f, right = true)
}

/** Назва протоколу голови від моста: «канал» у ній — мовою програми. */
internal fun protoName(p: Map<String, Any?>): String = p.str("name").replace("канал", s("channel").lowercase())

/** Рядок стану блока FZ-1: положення кілець (частка між межами) або те, що заважає — живлення, драйвер, вимкнені на
 *  блоці команди моста, «перевірте положення» після вимкнення без збереження. */
@Composable
internal fun FzNote(fz: Map<String, Any?>, small: Boolean) {
    val drv = fz["drv"].arr()
    fun pct(k: String) = fz.num(k)?.let { "${Math.round(it * 100)} %" } ?: s("fz_nolim")
    val ax = fz["axes"].arr(); fun on(i: Int) = ax.getOrNull(i) != false                         // режим «лише фокус» / «лише зум»: про вимкнену вісь — ані слова
    val (text, warn) = when {
        "boot" in fz -> "FZ-1 · ${s("fz_loader")}" to true                                       // чекає в завантажувачі: кілець зараз не крутить
        fz.num("age") == null -> "FZ-1" to false
        !fz.bool("vinOk") -> s("fz_novin") to true
        !(drv.size == 2 && drv.withIndex().all { (i, v) -> v == true || !on(i) }) -> s("fz_drv") to true
        fz.bool("locked") -> s("fz_locked") to true
        !fz.bool("trusted") -> s("fz_check") to true
        else -> listOfNotNull("FZ-1", if (on(0)) s("fz_st_z", pct("zoom")) else null, if (on(1)) s("fz_st_f", pct("focus")) else null).joinToString(" · ") to false
    }
    Text(text, color = if (warn) Pal.amber else Pal.dim, fontSize = if (small) 10.5.sp else 12.sp, lineHeight = if (small) 12.5.sp else 15.sp,
        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}
