// Режим «Зйомка»: живе відео з камери й пульт із рухомих блоків — значення камери (торкнулись — з’являється
// шкала-«диск», якою його крутять), стан, REC, голова з програмами, фокус, колесо фокуса, зум, автоматика, інструменти
// екрана камери. Вигляди «поверх відео» й «окремо».
package ua.bmpcc.control.ui

import androidx.compose.foundation.Canvas
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import ua.bmpcc.control.core.arr
import ua.bmpcc.control.core.bool
import ua.bmpcc.control.core.obj
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.CODEC_VARIANTS
import ua.bmpcc.control.core.Nums
import ua.bmpcc.control.core.PARAM_BY_KEY
import ua.bmpcc.control.core.T
import ua.bmpcc.control.core.avFromFnumber
import ua.bmpcc.control.core.decodeTimecode
import ua.bmpcc.control.core.fnumberFromAV
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

// Назви роздільностей, як у меню камер Blackmagic (ширина×висота → назва)
val RES_NAMES = mapOf("2688x1512" to "2.6K 16:9", "2880x2160" to "2.8K Ana", "2868x1512" to "2.8K 17:9", "3728x3104" to "3.7K Ana", "5744x3024" to "5.7K 17:9", "4096x1720" to "4K 2.4:1", "6144x2560" to "6K 2.4:1", "6144x3456" to "6K", "1920x1080" to "HD", "2048x1080" to "2K DCI", "2048x1152" to "2K 16:9", "3072x2560" to "3K Ana", "3840x2160" to "Ultra HD", "4096x2160" to "4K DCI", "4096x2304" to "4K 16:9", "4608x1920" to "4.6K 2.4:1", "4608x2592" to "4.6K")
fun resName(w: Int, h: Int) = RES_NAMES["${w}x$h"] ?: "$w×$h"
val ANGLE_LIST = listOf(5.0, 11.25, 15.0, 22.5, 30.0, 45.0, 60.0, 72.0, 90.0, 120.0, 144.0, 172.8, 180.0, 216.0, 270.0, 324.0, 360.0)
val SPEED_LIST = listOf(24, 25, 30, 33, 40, 48, 50, 60, 75, 90, 100, 120, 125, 150, 160, 180, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000)
val FSTOPS = listOf(1.4, 1.8, 2.0, 2.4, 2.8, 3.2, 3.5, 4.0, 4.5, 5.0, 5.6, 6.3, 7.1, 8.0, 9.0, 10.0, 11.0, 13.0, 16.0, 22.0)
val WB_PRESETS = listOf(T("Лампа", "Tungsten", "Лампа") to 3200, T("Люмінесц.", "Fluor.", "Люминесц.") to 4000, T("Змішане", "Mixed", "Смешанный") to 4500,
    T("День", "Daylight", "День") to 5600, T("Хмарно", "Cloudy", "Облачно") to 6500, T("Тінь", "Shade", "Тень") to 7500)

fun fnum(f: Double) = "f/" + if (f < 10) "%.1f".format(f).replace(',', '.').trimEnd('0').trimEnd('.') else "%.0f".format(f)
fun gainText(g: Int) = (if (g > 0) "+" else "") + "$g dB"
fun angleText(a: Double) = "%.1f".format(a).replace(',', '.').trimEnd('0').trimEnd('.') + "°"
// Шкали в межах камери: модель — з бібліотеки (CameraModels), витримка — не довше кадру, діафрагма — у межах об’єктива.
fun kelvinList(b: Bridge) = b.camModel.let { m -> (m.kelvinMin..m.kelvinMax step m.kelvinStep).toList() }   // крок 50 K, як у меню камери
fun speedList(b: Bridge) = SPEED_LIST.filter { it >= b.shutterMin() && it <= b.camModel.shutterMax }.ifEmpty { SPEED_LIST }
fun angleList(b: Bridge) = ANGLE_LIST.filter { it >= b.camModel.angleMin && it <= b.camModel.angleMax }
fun fstopList(b: Bridge): List<Double> {
    if (!b.irisKnown) return FSTOPS
    val (lo, hi) = b.irisRange()
    return listOf(Math.round(lo * 10) / 10.0) + FSTOPS.filter { it > lo + 0.15 && it < hi - 0.15 } + listOf(Math.round(hi * 10) / 10.0)
}
internal fun Bridge.angleMode() = (shutterKind ?: if (known(1, 12)) "speed" else if (known(1, 11)) "angle" else "speed") == "angle"

// ---------------------------------------------------------------------------------------------------------------------
// Вкладка «Зйомка»: живе відео з камери (пристрій — у списку вгорі) і пульт із рухомих блоків — параметри камери,
// запис, голова, фокус, зум тощо. Два вигляди: «поверх відео» (картинка на всю вкладку, блоки напівпрозорі) і
// «окремо» (картинка — один із блоків). Усе рухається, міняє розмір і ховається на льоту (Board.kt).
private val KEY_BLOCKS = setOf("head", "focus", "quick", "prog")          // блоки, яким віддаються стрілки

@Composable
fun ShootScreen(st: AppState) {
    val b = st.bridge
    val ctl = st.head
    val video = st.video
    var sel by remember { mutableStateOf<String?>(null) }
    var overlay by remember { mutableStateOf(st.prefs.get("shootView") != "split") }
    var glass by remember { mutableFloatStateOf(st.prefs.get("shootGlass")?.toFloatOrNull()?.coerceIn(0f, 0.9f) ?: 0.4f) }
    var locked by remember { mutableStateOf(st.prefs.get("shootLock") == "1") }
    DisposableEffect(Unit) { video.enter(); onDispose { video.leave() } }
    LaunchedEffect(Unit) { ctl.loadBank() }
    val ptz = rememberPtz(st)

    // клавіатура: стрілки — активному блоку (голова, фокус, швидкі налаштування), пробіл/Esc — стоп, F, W, I
    var active by remember { mutableStateOf("head") }
    var qSel by remember { mutableStateOf(0) }
    val qRows = quickRows(st)
    val rows by rememberUpdatedState(qRows)
    val fr = remember { FocusRequester() }
    val arrows = remember { mutableSetOf<Key>() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    DisposableEffect(Unit) { onDispose { releaseArrows(st, arrows) } }
    ReleaseArrowsWhenAway(st, arrows)
    fun onKey(e: KeyEvent): Boolean {
        if (e.type == KeyEventType.KeyDown && padHotKey(st, e.key, arrows)) return true
        return padArrows(st, e, active, arrows, rows, qSel) { qSel = it }
    }

    BoxWithConstraints(Modifier.fillMaxSize().onFocusChanged { if (!it.hasFocus) releaseArrows(st, arrows) }.focusRequester(fr).focusable().onPreviewKeyEvent { onKey(it) }
        .pointerInput(Unit) { awaitPointerEventScope { while (true) { if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) runCatching { fr.requestFocus() } } } }) {
        val width = maxWidth
        val land = maxWidth > maxHeight
        val low = land && maxHeight < 480.dp                 // телефон боком: інша початкова розкладка
        // телефон стоячи: поле нижче за верхній рядок; початкова розкладка рахується за його справжньою висотою
        val field = if (land) 0 else ((maxHeight.value - 110f) / 20f).roundToInt() * 20
        val board = remember(overlay, land, low, field) { Board(st.prefs, "board.${if (overlay) "over" else "split"}.${if (low) "low" else if (land) "land" else "port"}", shootLayout(overlay, land, low, field.toFloat())) }
        if (overlay) VideoView(st, Modifier.fillMaxSize(), badge = false, quiet = width < 600.dp || low, over = board)
        Column(Modifier.fillMaxSize()) {
            ShootBar(st, board, width, low && !st.wide, overlay, { overlay = it; st.prefs.set("shootView", if (it) "over" else "split") },
                glass, { glass = it }, { st.prefs.set("shootGlass", "%.2f".format(java.util.Locale.ROOT, glass)) },
                locked, { locked = it; st.prefs.set("shootLock", if (it) "1" else "0") })
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(if (width < 700.dp || low) 4.dp else 8.dp).onGloballyPositioned { board.field = it.boundsInWindow() }) {
                val area = IntSize(constraints.maxWidth, constraints.maxHeight)

                @Composable
                fun Block(id: String, design: DpSize?, onClose: () -> Unit = { board.show(id, false) }, content: @Composable (DpSize) -> Unit) = key(board, id) {
                    BoardFrame(board, id, s("bl_$id"), area, locked, if (overlay) glass else 0f, design,
                        active = id in KEY_BLOCKS && active == id, onPress = { if (id in KEY_BLOCKS) active = id }, onClose = onClose, content = content)
                }

                if (!overlay) Block("video", null) { VideoView(st, Modifier.fillMaxSize(), badge = true) }
                Block("hud", DpSize(if (width < 700.dp) 420.dp else 560.dp, 68.dp)) { size -> HudBlock(st, sel, tags = size.height >= 62.dp, low = size.height < 86.dp, roomy = size.width >= 520.dp) { k -> sel = if (sel == k) null else k; if (sel != null) board.show("dial", true) } }
                val slimDial = width < 600.dp              // телефон: вужчий вміст шкали — менше зменшення, підсвічування білого у два ряди
                sel?.let { k -> Block("dial", if (slimDial) DpSize(360.dp, 200.dp) else DpSize(440.dp, 180.dp), onClose = { sel = null }) { Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(6.dp)) { Adjust(st, k, slimDial) } } }
                Block("status", null) { StatusBlock(st, it) }
                Block("rec", DpSize(110.dp, 118.dp)) { RecBlock(st, it) }
                val lensSwitches = st.lens.zoomChoice || st.lens.focusChoice        // перемикачі «FZ-1 | камера» — ще один рядок
                Block("head", DpSize(340.dp, if (lensSwitches) 440.dp else 400.dp)) { size ->
                    HeadBlock(st, ptz, size, board.spot("prog")?.shown == true) { val on = board.spot("prog")?.shown != true; board.show("prog", on); active = if (on) "prog" else "head" }
                }
                Block("programs", DpSize(420.dp, 88.dp)) { size ->
                    ModuleLine(st, ptz.status, ptz.err, ctl, banks = true, onEditBank = { ctl.selectBank(it); board.show("prog", true); active = "prog" }, compact = size.height < 110.dp) { openRadio(st, ptz) }
                }
                Block("prog", DpSize(420.dp, 440.dp), onClose = { board.show("prog", false); active = "head" }) { size ->
                    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { ProgramPanel(st, (size.height - 292.dp).coerceAtLeast(100.dp)) { board.show("prog", false); active = "head" } }
                }
                Block("focus", DpSize(440.dp, 156.dp)) { size -> Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { FocusPanel(st, compact = size.height < 220.dp) } }
                Block("wheel", DpSize(210.dp, 250.dp)) { FocusWheel(st) }
                Block("quick", DpSize(450.dp, 380.dp)) { size ->
                    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { QuickPanel(st, qRows, if (active == "quick") qSel else -1, compact = size.height < 470.dp) { qSel = it } }
                }
                Block("tools", DpSize(270.dp, 156.dp)) { ToolsBlock(st) }
                Block("colors", DpSize(320.dp, 340.dp)) { size -> ColorWheelsBlock(st, size) }
                Block("tone", DpSize(380.dp, 270.dp)) { ToneBlock(st) }
                Block("simple", DpSize(360.dp, 290.dp)) { SimpleBlock(st) }
                Block("sound", DpSize(380.dp, 290.dp)) { SoundBlock(st) }
            }
        }
    }
}

/** Початкове розташування блоків: у точках на полі-зразку (комп’ютер 1240×700, телефон 412×720), далі — частки. */
private fun shootLayout(overlay: Boolean, land: Boolean, low: Boolean, field: Float): Map<String, Spot> {
    val fw = if (low) 860f else if (land) 1240f else 412f
    val tall = if (overlay && !land) field.coerceIn(480f, 720f) else 720f     // стоячий телефон «поверх відео»
    val fh = if (low) 280f else if (land) 700f else tall
    fun at(x: Int, y: Int, w: Int, h: Int, shown: Boolean = true) = Spot(x / fw, y / fh, w / fw, h / fh, shown)
    return when {
        low && overlay -> mapOf(
            // висоти — за вмістом на полі ≈200 точок (телефон боком): «Стоп» голови й ряд A/B/C фокуса не зрізаються
            "hud" to at(150, 0, 560, 88), "status" to at(0, 0, 146, 96), "dial" to at(200, 84, 460, 196),
            "head" to at(0, 100, 250, 180), "focus" to at(254, 128, 342, 152), "tools" to at(600, 128, 166, 152), "rec" to at(770, 128, 90, 152),
            "programs" to at(254, 100, 342, 72, false), "wheel" to at(700, 66, 160, 200, false), "quick" to at(460, 0, 400, 280, false), "prog" to at(460, 0, 400, 280, false),
            "colors" to at(0, 0, 300, 280, false), "tone" to at(560, 0, 300, 280, false), "simple" to at(270, 0, 330, 280, false), "sound" to at(270, 0, 320, 280, false))
        low -> mapOf(                       // фокусу — широкий блок: у вузькому нижній ряд кнопок не вміщався (телефон боком)
            "video" to at(0, 0, 296, 188), "hud" to at(0, 192, 296, 88), "head" to at(300, 0, 224, 280), "focus" to at(528, 0, 332, 146),
            "rec" to at(528, 150, 110, 130), "tools" to at(642, 150, 218, 130), "status" to at(528, 150, 120, 100, false),
            "programs" to at(0, 140, 296, 74, false), "wheel" to at(528, 60, 200, 220, false), "dial" to at(0, 108, 440, 106),
            "quick" to at(300, 0, 560, 280, false), "prog" to at(300, 0, 560, 280, false),
            "colors" to at(300, 0, 284, 280, false), "tone" to at(588, 0, 272, 280, false), "simple" to at(300, 0, 330, 280, false), "sound" to at(300, 0, 320, 280, false))
        land && !overlay -> mapOf(
            "video" to at(0, 0, 800, 430), "hud" to at(0, 436, 800, 96), "focus" to at(0, 538, 490, 162), "status" to at(496, 538, 304, 162),
            "head" to at(806, 0, 434, 420), "programs" to at(806, 426, 434, 108), "tools" to at(806, 540, 300, 160), "rec" to at(1112, 540, 128, 160),
            "wheel" to at(556, 130, 240, 290, false), "quick" to at(806, 0, 434, 534, false), "prog" to at(806, 0, 434, 534, false), "dial" to at(160, 232, 480, 196),
            "colors" to at(806, 0, 434, 232, false), "tone" to at(806, 238, 434, 296, false), "simple" to at(806, 0, 434, 300, false), "sound" to at(0, 436, 496, 264, false))
        land -> mapOf(
            "hud" to at(216, 0, 808, 96), "status" to at(0, 0, 210, 138), "dial" to at(380, 102, 480, 196),
            "head" to at(0, 270, 336, 430), "focus" to at(342, 518, 494, 182), "programs" to at(342, 404, 440, 108),
            "tools" to at(842, 540, 264, 160), "rec" to at(1112, 540, 128, 160), "wheel" to at(1000, 226, 240, 300),
            "quick" to at(790, 0, 450, 520, false), "prog" to at(800, 0, 440, 520, false),
            "colors" to at(342, 402, 494, 298, false), "tone" to at(842, 100, 398, 434, false), "simple" to at(842, 100, 398, 320, false), "sound" to at(342, 100, 494, 296, false))
        !overlay -> mapOf(
            "video" to at(0, 0, 412, 232), "hud" to at(0, 236, 412, 68), "head" to at(0, 306, 298, 250), "rec" to at(302, 306, 110, 118),
            "status" to at(302, 428, 110, 128), "focus" to at(0, 560, 412, 160), "dial" to at(0, 306, 412, 270),
            "programs" to at(0, 560, 412, 110, false), "tools" to at(0, 306, 298, 170, false), "wheel" to at(180, 306, 232, 270, false),
            "quick" to at(0, 306, 412, 414, false), "prog" to at(0, 236, 412, 484, false),
            "colors" to at(0, 236, 412, 240, false), "tone" to at(0, 480, 412, 240, false), "simple" to at(0, 440, 412, 280, false), "sound" to at(0, 480, 412, 240, false))
        else -> {                                   // стоячий телефон «поверх відео»: зверху значення, знизу фокус і голова
            val f = tall.toInt()
            val hh = minOf(256, f - 96 - 150 - 8)    // голова: стільки, скільки лишається між значеннями й фокусом
            val hy = f - 154 - hh
            mapOf(
                "hud" to at(0, 0, 412, 92), "head" to at(0, hy, 298, hh), "rec" to at(302, hy, 110, 110), "status" to at(302, hy + 114, 110, hh - 114),
                "focus" to at(0, f - 150, 412, 150), "dial" to at(0, 96, 412, 270),
                "programs" to at(0, f - 260, 412, 106, false), "tools" to at(164, 96, 248, 150, false), "wheel" to at(180, hy, 232, 270, false),
                "quick" to at(0, 96, 412, f - 96, false), "prog" to at(0, 96, 412, f - 96, false),
                "colors" to at(0, 0, 412, 240, false), "tone" to at(0, f - 240, 412, 240, false), "simple" to at(0, f - 280, 412, 280, false), "sound" to at(0, f - 240, 412, 240, false))
        }
    }
}

private val BLOCK_IDS = listOf("video", "hud", "status", "rec", "head", "programs", "prog", "focus", "wheel", "quick", "tools", "colors", "tone", "simple", "sound")
private val PICTURE = listOf("colors", "tone")                          // налаштування картинки — двома блоками, кнопка вгорі вмикає обидва

/** Верхній рядок вкладки: джерело й режим відео, роздавання, вигляд, прозорість, картинка, звук, замок, блоки, ⚙. */
@Composable
private fun ShootBar(st: AppState, board: Board, width: Dp, phoneLow: Boolean, overlay: Boolean, onOverlay: (Boolean) -> Unit,
                     glass: Float, onGlass: (Float) -> Unit, onGlassDone: () -> Unit, locked: Boolean, onLock: (Boolean) -> Unit) {
    val v = st.video
    val wide = width >= 1215.dp                              // повні підписи: російською рядок довший за 1200
    val inline = width >= 820.dp || (phoneLow && width >= 600.dp)   // прозорість — у тому ж рядку
    val mid = width >= 760.dp && !phoneLow                    // телефон боком: режими й блоки — у ⚙, щоб рядок лишався один
    val tight = width < 440.dp                                // вузький телефон: кнопки трохи менші, щоб список джерел не стискався
    val btn = if (tight) 36.dp else 40.dp
    val picture = PICTURE.any { board.spot(it)?.shown == true }
    val sound = board.spot("sound")?.shown == true
    val simple = board.spot("simple")?.shown == true
    Column(Modifier.fillMaxWidth().background(if (overlay) Color(0x8C0A0C0F) else Pal.bg).padding(horizontal = 8.dp, vertical = if (phoneLow) 4.dp else 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (tight) 5.dp else 8.dp)) {
            SourceList(st, if (mid) Modifier.width(if (width >= 1480.dp) 290.dp else if (wide) 250.dp else 215.dp) else Modifier.weight(1f))
            if (mid && v.device?.modes?.isNotEmpty() == true) ModeList(st, Modifier.width(if (wide) 150.dp else 132.dp))
            val sn = v.session
            // ширини — під російські підписи (найдовші): інакше остання кнопка рядка не влазить
            if (overlay && width >= 1420.dp && sn?.state == "running") Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pulse(Pal.ok, 8.dp); Text(sn.format, fontSize = 11.5.sp, color = Pal.dim, fontFamily = FontFamily.Monospace, maxLines = 1)
            }
            if (wide) {
                Spacer(Modifier.weight(1f))
                Box(Modifier.hint(s("b_view_h"))) { Seg(listOf(0 to s("b_overlay"), 1 to s("b_split")), if (overlay) 0 else 1) { onOverlay(it == 0) } }
                if (overlay) GlassSlider(glass, onGlass, onGlassDone, Modifier.width(if (width >= 1480.dp) 230.dp else if (width >= 1290.dp) 210.dp else 150.dp))
            } else {
                if (overlay && inline) GlassSlider(glass, onGlass, onGlassDone, Modifier.weight(1f)) else if (mid) Spacer(Modifier.weight(1f))
                ToggleIcon(if (overlay) "layers" else "split", overlay, btn, s("b_view_h")) { st.say(s(if (overlay) "b_split" else "b_overlay")); onOverlay(!overlay) }
            }
            // спершу прості повзунки, за ними — повна корекція (круги й тон); телефон: у ⚙ → блоки
            if (width >= 600.dp) ToggleIcon("color", simple, btn, s("b_simple_h"), s("b_picture").takeIf { wide }) { if (!simple) st.say(s("bl_simple")); board.show("simple", !simple) }
            ToggleIcon("palette", picture, btn, s("b_color_h"), s("b_color").takeIf { wide }) { if (!picture) st.say(s("b_color")); for (id in PICTURE) board.show(id, !picture) }
            ToggleIcon("audio", sound, btn, s("b_sound_h"), s("bl_sound").takeIf { wide }) { if (!sound) st.say(s("bl_sound")); board.show("sound", !sound) }
            ToggleIcon(if (locked) "lock" else "unlock", locked, btn, s(if (locked) "b_locked_h" else "b_free"), s(if (locked) "b_lock_on" else "b_lock_off").takeIf { wide }) { st.say(s(if (locked) "b_free" else "b_locked")); onLock(!locked) }
            if (mid) BlocksMenu(board, overlay)
            ToggleIcon("settings", false, btn, s("b_set_h"), s("b_set").takeIf { wide }) { openShootSettings(st, board, overlay) }
            LaunchedEffect(Unit) { if (st.prefs.get("open") == "vset") openShootSettings(st, board, overlay) }          // службове: знімок вікна налаштувань відео (desktop/Shot.kt)
        }
        if (v.canShare) SplitterRow(st)
        if (overlay && !wide && !inline) GlassSlider(glass, onGlass, onGlassDone, Modifier.widthIn(max = 420.dp).fillMaxWidth())
    }
}

/** Програмний сплиттер — окремим рядком із підписом: кнопка, яке джерело NDI вибирати у Wirecast (OBS, vMix) і скільки
 *  програм його приймають. Видно, лише коли вибраний пристрій можна роздавати (Mac, не джерело NDI). */
@Composable
private fun SplitterRow(st: AppState) {
    val v = st.video
    val ss = v.session
    val sh = ss?.share
    val (mark, note) = when {
        !v.share -> null to s("v_split_off")
        sh != null && sh.error.isNotEmpty() -> Pal.amber to shareText(sh)
        ss?.state == "error" -> Pal.amber to s("v_e_" + ss.error.ifEmpty { "start" })
        sh == null || sh.name.isEmpty() -> Pal.amber to s("v_split_wait")
        ss?.state == "nosignal" -> Pal.amber to s("v_split_nosig", sh.name)
        else -> Pal.ok to s("v_split_src", sh.name)
    }
    val bg by animateColorAsState(if (v.share) Pal.accent else Pal.panel3, tween(180), label = "splitter")
    val fg = if (v.share) Color(0xFF00201D) else Pal.text
    val button = @Composable {
        Row(Modifier.hint(s("v_split_h")).heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp)).background(bg).clickable { toggleShare(st) }.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Ico("cast", fg, 18.dp)
            Text(s("v_splitter") + ": " + s(if (v.share) "sw_on" else "sw_off"), color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
    val count = @Composable {
        if (v.share && sh != null && sh.error.isEmpty() && sh.name.isNotEmpty()) Box(Modifier.padding(end = 4.dp)) { Tag(s("v_split_rcv", sh.receivers), if (sh.receivers > 0) Pal.ok else Pal.dim) }
    }
    val text = @Composable { m: Modifier ->
        Row(m, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (mark != null) Pulse(mark, 8.dp)
            Text(note, color = if (v.share) Pal.text else Pal.dim, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xE60C0E12)).border(1.dp, Pal.line, RoundedCornerShape(10.dp)).padding(3.dp)) {
        if (maxWidth >= 620.dp) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            button(); text(Modifier.weight(1f)); count()
        } else Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {                 // вузько: ім’я джерела — окремим рядком, цілком
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) { button(); count() }
            text(Modifier.padding(start = 6.dp, bottom = 2.dp))
        }
    }
}

/** Кнопка-значок верхнього рядка: [hint] — що вона робить (миша зверху чи довге натискання), [label] — підпис, коли є місце. */
@Composable
private fun ToggleIcon(icon: String, on: Boolean, side: Dp = 40.dp, hint: String, label: String? = null, onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) Pal.accent else Pal.panel3, tween(180), label = "toggle")
    val ink = if (on) Color(0xFF00201D) else Pal.text
    Column(Modifier.hint(hint).then(if (label == null) Modifier.size(side) else Modifier.height(40.dp).widthIn(min = 50.dp)).clip(RoundedCornerShape(10.dp)).background(bg)
        .border(1.dp, Pal.line, RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = if (label == null) 0.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Ico(icon, ink, if (label == null) 20.dp else 17.dp)
        if (label != null) Text(label, color = ink, fontSize = 9.5.sp, lineHeight = 12.sp, maxLines = 1)
    }
}

@Composable
private fun GlassSlider(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit, modifier: Modifier) = BoxWithConstraints(modifier) {
    val named = maxWidth >= 190.dp                           // вузький повзунок (телефон боком) — без підпису, щоб було що тягнути
    Row(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xE60C0E12)).border(1.dp, Pal.line, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (named) Text(s("b_glass"), color = Pal.dim, fontSize = 12.sp, maxLines = 1)
        Slider(value, onChange, valueRange = 0f..0.9f, onValueChangeFinished = onDone, modifier = Modifier.weight(1f).height(28.dp),
            colors = SliderDefaults.colors(thumbColor = Pal.accent, activeTrackColor = Pal.accent, inactiveTrackColor = Pal.panel3))
        Text("${(value * 100).roundToInt()} %", fontSize = 12.sp, modifier = Modifier.width(38.dp), maxLines = 1)
    }
}

/** «Блоки ▾»: показати або сховати кожен; тут же — повернути початкову розкладку. */
@Composable
private fun BlocksMenu(board: Board, overlay: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box {
        PillButton(s("b_blocks") + " ▾", modifier = Modifier.hint(s("b_blocks_h"))) { open = true }
        DropdownMenu(open, { open = false }) {
            for (id in BLOCK_IDS) if (id != "video" || !overlay) {
                val on = board.spot(id)?.shown == true
                DropdownMenuItem(text = { Text(s("bl_$id"), color = if (on) Pal.text else Pal.dim) },
                    leadingIcon = { Box(Modifier.size(18.dp)) { if (on) Ico("check", Pal.accent, 18.dp) } }, onClick = { board.show(id, !on) })
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text(s("b_reset")) }, leadingIcon = { Ico("refresh", Pal.dim, 18.dp) }, onClick = { open = false; board.reset() })
        }
    }
}

/** Заголовок розділу у вікні налаштувань. */
@Composable
private fun SetHead(text: String) = Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(text, color = Pal.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    HorizontalDivider(Modifier.weight(1f), color = Pal.line)
}

private fun openShootSettings(st: AppState, board: Board, overlay: Boolean) {
    st.dialog = {
        val v = st.video
        AppDialog(st, s("v_settings")) {
            SetHead(s("v_s_source"))
            LabeledRow(s("v_source")) { SourceList(st, Modifier.fillMaxWidth()) }
            if (v.device?.modes?.isNotEmpty() == true) LabeledRow(s("v_mode")) { ModeList(st, Modifier.fillMaxWidth()) }
            // сеанс, що сам бере картинку за розміром показу, ширини не питає: на екрані вона завжди точка в точку
            if (v.session?.fitsWidth != true) LabeledRow(s("v_quality")) { Seg(listOf(960 to "960", 1280 to "1280", 1920 to "1920", 4096 to s("v_full")), v.quality) { v.changeQuality(it) } }
            PillButton(s("v_refresh")) { v.refresh() }
            if (v.canShare) {
                SetHead(s("v_splitter"))
                LabeledRow(s("v_share")) { Seg(listOf(1 to s("sw_on"), 0 to s("sw_off")), if (v.share) 1 else 0) { if ((it == 1) != v.share) toggleShare(st) } }
                Text(s("v_split_h") + (v.session?.share?.let { "\n" + shareText(it) + if (it.name.isEmpty()) "" else ": " + it.name } ?: ""), color = Pal.dim, fontSize = 12.sp)
            }
            if (v.session?.processes == true) {
                SetHead(s("v_s_proc"))
                LabeledRow(s("v_nr")) { Seg(listOf(0 to s("sw_off"), 1 to s("v_nr1"), 2 to s("v_nr2"), 3 to s("v_nr3")), v.denoise) { v.changeDenoise(it) } }
                LabeledRow(s("v_compare")) { Seg(listOf(0 to s("v_cmp_air"), 1 to s("v_cmp_raw")), if (v.compare) 1 else 0) { v.changeCompare(it == 1) } }
                Text(s("v_nr_note") + (v.session?.engine?.let { "\n" + engineText(it) } ?: ""), color = Pal.dim, fontSize = 12.sp)
            }
            if (v.session?.analyzer != null) {
                SetHead(s("v_s_focus"))
                LabeledRow(s("af_mode")) { Seg(afShapes().map { it.ordinal to s("af_s_" + it.id) }, st.af.shape.ordinal) { st.af.changeShape(AfShape.entries[it]) } }
                if (st.af.shape == AfShape.POINT || st.af.shape == AfShape.ZONE) LabeledRow(s("af_size")) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val p = st.af.shape == AfShape.POINT
                        val aspect = v.session?.aspect?.takeIf { it > 0f } ?: (16f / 9f)
                        PillButton("−") { st.af.resize(1f / AF_STEP) }
                        Text("${(((if (p) st.af.pointSize else st.af.zoneW) / aspect) * 100).roundToInt()} × ${((if (p) st.af.pointSize else st.af.zoneH) * 100).roundToInt()} %",
                            color = Pal.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                        PillButton("+") { st.af.resize(AF_STEP) }
                    }
                }
                Text(s(if (st.af.shape == AfShape.FACE) "af_d_face" else "af_hint"), color = Pal.dim, fontSize = 12.sp)
            }
            if (st.follow.can) {
                SetHead(s("hf_name"))
                FollowSettings(st)
            }
            SetHead(s("v_s_view"))
            LabeledRow(s("v_frame")) { Seg(listOf(0 to s("v_fit"), 1 to s("v_fill")), if (v.fill) 1 else 0) { v.changeFill(it == 1) } }
            LabeledRow(s("v_grid")) { Seg(listOf(1 to s("sw_on"), 0 to s("sw_off")), if (v.grid) 1 else 0) { v.changeGrid(it == 1) } }
            SetHead(s("v_s_blocks"))
            val ids = BLOCK_IDS.filter { it != "video" || !overlay }
            FlowGrid(ids.size, 2) { i ->
                val id = ids[i]; val on = board.spot(id)?.shown == true
                PillButton((if (on) "✓ " else "") + s("bl_$id"), active = on, modifier = Modifier.fillMaxWidth(), pad = 6.dp, lines = 2) { board.show(id, !on) }
            }
            PillButton(s("b_reset")) { board.reset() }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
@Composable
private fun HudBlock(st: AppState, sel: String?, tags: Boolean = true, low: Boolean = false, roomy: Boolean = true, onSel: (String) -> Unit) = CompositionLocalProvider(LocalLowHud provides low) {
    val b = st.bridge
    Column(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = if (low) 2.dp else 4.dp), verticalArrangement = Arrangement.spacedBy(if (low) 3.dp else 5.dp, Alignment.CenterVertically)) {
        val angle = b.angleMode()
        val fps = (b.vals(1, 9) as? Nums)?.get(0)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            HudChip(s("hud_fps"), fps?.let { rateName(it.toInt(), (b.num(1, 9, 4) ?: 0.0).toInt() and 1 != 0) + "p" } ?: "—", sel == "format", Modifier.weight(1f).hint(s("hud_h_fps") + " " + s("h_tap"))) { onSel("format") }
            HudChip(if (angle) s("hud_angle") else s("hud_shutter"), if (angle) b.num(1, 11)?.let { angleText(it / 100) } ?: "—" else b.num(1, 12)?.let { "1/${it.toInt()}" } ?: "—", sel == "shutter", Modifier.weight(1f).hint(s(if (angle) "hud_h_angle" else "hud_h_shutter") + " " + s("h_tap")), b.stale(1, if (angle) 11 else 12)) { onSel("shutter") }
            HudChip(s("hud_iris"), b.num(0, 2)?.let { fnum(fnumberFromAV(it)) } ?: b.num(0, 3)?.let { "${(it * 100).roundToInt()}%" } ?: "—", sel == "iris", Modifier.weight(1f).hint(s("hud_h_iris") + " " + s("h_tap")), b.stale(0, 2)) { onSel("iris") }
            HudChip("ISO", b.num(1, 14)?.toInt()?.toString() ?: "—", sel == "iso", Modifier.weight(1f).hint(s("hud_h_iso") + " " + s("h_tap")), b.stale(1, 14)) { onSel("iso") }
            HudChip(s("hud_wb"), b.num(1, 2, 0)?.let { "${it.toInt()}K" } ?: "—", sel == "wb", Modifier.weight(1f).hint(s("hud_h_wb") + " " + s("h_tap")), b.stale(1, 2)) { onSel("wb") }
        }
        if (tags) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {   // низький блок — лише значення
            val codec = b.num(10, 0)?.toInt()
            val q = b.num(10, 0, 1)?.toInt()
            val cName = PARAM_BY_KEY["10.0"]!!.fields[0].options.firstOrNull { it.first == codec }?.second?.let { tr(it) }?.replace("Blackmagic RAW", "BRAW")
            val qName = CODEC_VARIANTS[codec ?: -1]?.firstOrNull { it.first == q }?.second?.let { tr(it) }
            val format = { st.dialog = { FormatDialog(st) } }
            SmallHud(listOfNotNull(cName, qName).joinToString(" ").ifEmpty { "—" }, s("hud_h_codec"), format)
            (b.vals(1, 9) as? Nums)?.takeIf { it.size >= 4 }?.let { SmallHud(resName(it[2]?.toInt() ?: 0, it[3]?.toInt() ?: 0), s("hud_h_res"), format) }
            b.num(1, 7)?.let { d -> PARAM_BY_KEY["1.7"]!!.fields[0].options.firstOrNull { it.first == d.toInt() }?.second?.let { tr(it) } }?.let { SmallHud(if (roomy) s("hud_dr", it) else it, s("hud_h_dr")) { st.go("look") } }
            b.num(1, 15, 1)?.takeIf { it > 0 }?.let { SmallHud(if (roomy) s("hud_lut") else "LUT", s("hud_h_lut")) { st.go("look") } }
            b.num(1, 10)?.takeIf { it > 0 }?.let { SmallHud(if (roomy) s("hud_ae") else s("hud_ae_short"), s("hud_h_ae")) { st.dialog = { AppDialog(st, tr(PARAM_BY_KEY["1.10"]!!.name)) { ParamEditor(st, PARAM_BY_KEY["1.10"]!!) } } } }
        }
    }
}

/** Стан словами: чи готова камера, часовий код, об’єктив, живлення, хлопавка; до кожного рядка є підказка (Hints.kt).
 *  Розмір справжній, без масштабу блока: у вузькому блоці (телефон) рядки переносяться, а найменш потрібні зникають —
 *  зменшений у пів розміру текст прочитати не можна було (23.12.2026). */
@Composable
private fun StatusBlock(st: AppState, size: DpSize) {
    val b = st.bridge
    val i = b.info
    val narrow = size.width < 190.dp
    val k = minOf(size.width / (if (narrow) 120.dp else 210.dp), size.height / 118.dp).coerceIn(0.85f, 1.5f)
    val lines = if (narrow && size.height > 96.dp) 2 else 1
    var room = ((size.height - 8.dp - 24.dp * k) / ((if (lines == 2) 28.dp else 18.5.dp) * k)).toInt().coerceAtLeast(1)     // скільки рядків під станом
    fun fits(there: Boolean): Boolean = there && room-- > 0
    Column(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp * k, Alignment.CenterVertically)) {
        b.tick
        val noCard = b.noCard()
        val (color, word) = when {
            !b.online -> Pal.rec to s("no_bridge")
            i.ble != "connected" -> Pal.amber to s("st_cam", s("ble_" + i.ble.ifEmpty { "idle" }))
            b.recording -> Pal.rec to s("record") + " %02d:%02d".format(b.recordingSeconds / 60, b.recordingSeconds % 60)
            noCard -> Pal.amber to s("st_nocard")
            b.cardReady() -> Pal.ok to s("rec_ready")
            else -> Pal.ok to s("st_online")
        }
        Row(Modifier.fillMaxWidth().hint(s(if (b.online && i.ble == "connected" && noCard && !b.recording) "st_nocard_h" else "st_state_h")),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)) {
            if (b.recording) Pulse(Pal.rec, 11.dp) else Box(Modifier.size(9.dp).clip(CircleShape).background(color))
            BasicText(word, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 17.sp * k, stepSize = 0.5.sp), modifier = Modifier.weight(1f, fill = false),
                style = TextStyle(color = if (color == Pal.ok) Pal.text else color, fontWeight = FontWeight.SemiBold))
        }
        // що показати, вирішує місце; порядок важливості: часовий код, живлення, хлопавка, об’єктив, його назва
        val tc = decodeTimecode(i.tc)
        val power = b.power()
        val slate = listOfNotNull(b.text(12, 2)?.takeIf { it.isNotBlank() }?.let { s("st_scene", it) }, b.num(12, 3)?.let { s("st_take", it.toInt()) })
        val lens = listOfNotNull(b.num(0, 7)?.takeIf { it > 0 }?.let { s("st_focal", it.toInt()) }, focusDistance(b.text(12, 12))?.let { s("st_focus", it) })
        val name = b.text(12, 9)?.takeIf { it.isNotBlank() }
        val tcOn = fits(tc != null); val powerOn = fits(power != null); val slateOn = fits(slate.isNotEmpty()); val lensOn = fits(lens.isNotEmpty()); val nameOn = fits(name != null)
        if (tcOn) StatusLine(tc!!, s("st_tc_h"), size = 12.sp * k, mono = true)
        if (lensOn) StatusLine(lens.joinToString(" · "), s("st_lens_h"), size = 12.sp * k, lines = lines)
        if (nameOn) StatusLine(name!!, s("st_lensname_h"), color = Pal.faint, size = 11.sp * k, lines = lines)
        if (powerOn) power!!.let { p ->
            if (p.mains) StatusLine(s("st_mains", dec(p.volts)) + if (p.percent < 100) " · " + s("st_bat", p.percent) else "", s("st_mains_h"), size = 12.sp * k, lines = lines)
            else Battery(p.percent, p.volts, Modifier.hint(s("st_bat_h")))
        }
        if (slateOn) StatusLine(s("st_slate", slate.joinToString(", ")), s("st_slate_h"), size = 12.sp * k, lines = lines) { st.go("slate") }
    }
}

@Composable
private fun StatusLine(text: String, hint: String, color: Color = Pal.dim, size: androidx.compose.ui.unit.TextUnit = 12.sp, mono: Boolean = false, lines: Int = 1, onClick: (() -> Unit)? = null) =
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // кегль міряємо самі: автопідгонка пропускала рядок, ширший за блок на пів літери, — «дубль 61» у телефоні був без хвостика
        val own = Modifier.hint(hint).then(if (onClick != null) Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick) else Modifier)
        val style = TextStyle(color = color, fontFamily = if (mono) FontFamily.Monospace else null, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (mono) BasicText(text, maxLines = lines, autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = size, stepSize = 0.5.sp), style = style, modifier = own)
        else BasicText(text, maxLines = lines, style = style.copy(fontSize = fitSize(text, maxWidth, size, 7.sp, lines = lines)), modifier = own)
    }

@Composable
private fun RecBlock(st: AppState, size: DpSize) {
    val b = st.bridge
    val camOk = b.online && b.info.ble == "connected"
    val on = b.recording
    val side = (minOf(size.width, size.height - 22.dp) - 14.dp).coerceIn(36.dp, 170.dp)
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
        Box(Modifier.hint(s(if (on) "rec_stop_h" else if (camOk && b.noCard()) "st_nocard_h" else "rec_start_h")).size(side).clip(CircleShape).background(if (on) Pal.rec.copy(alpha = 0.2f) else Color(0xFF1A0D0F)).border(side / 22, if (on) Pal.rec else Color(0xFF4A1A1F), CircleShape)
            .clickable(enabled = camOk) { b.record(!on) { e -> if (e != null) st.say(errText(e), true) } }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(if (on) side * 0.32f else side * 0.48f).clip(if (on) RoundedCornerShape(5.dp) else CircleShape).background(if (camOk) Pal.rec else Pal.faint))
        }
        b.tick
        val noCard = camOk && !on && b.noCard()
        FitText(if (on) "%02d:%02d".format(b.recordingSeconds / 60, b.recordingSeconds % 60) else s(if (noCard) "rec_nocard" else "record"), 13.sp, Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            color = if (on) Pal.rec else if (noCard) Pal.amber else Pal.dim, min = 8.sp, weight = FontWeight.Bold)
    }
}

/** Голова: той самий пульт, що й на вкладці «Управління», — коло під розмір блока. */
@Composable
private fun HeadBlock(st: AppState, ptz: PtzView, size: DpSize, progShown: Boolean, onProgram: () -> Unit) {
    val ctl = st.head
    val s0 = ptz.status
    val ready = s0?.bool("ready") == true
    val narrow = size.width < 400.dp
    val fzOn = ctl.fzPresent         // блок FZ-1: ряд W/T/F і рядок його стану
    val extra = (if (narrow) 56.dp else 0.dp) + (if (narrow && (ctl.running || progShown)) 24.dp else 0.dp) +       // рядок кроку чи положення: без нього в розрахунку «Стоп» зрізався саме тоді, коли програма йде
        (if (st.lens.unitZoom || st.lens.fzFocus || st.lens.camCanZoom == true) 46.dp else 0.dp) + (if (fzOn) 30.dp else 0.dp) +
        (if (st.lens.zoomChoice || st.lens.focusChoice) 34.dp else 0.dp) +
        (if (!ready) 44.dp else 0.dp) + (if (ctl.smooth && ctl.rampOpen) 142.dp else 0.dp)       // !ready — два рядки пояснення
    val side = !narrow && size.height < 300.dp               // широкий і низький блок (телефон боком): решта — праворуч від кола
    val d = if (side) minOf(size.height - 60.dp, size.width - 328.dp, 520.dp).coerceAtLeast(90.dp) else minOf(size.width - 108.dp, size.height - 170.dp - extra, 520.dp).coerceAtLeast(90.dp)
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) { Joystick(ctl, st.lens, ready, s0, d, narrow, progShown, side, st.follow, brief = size.width < 430.dp, onProgram) }
}

/** Зум-качалка, автоматика камери й інструменти її екрана. */
@Composable
private fun ToolsBlock(st: AppState) {
    val b = st.bridge
    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
        val lens = st.lens
        // об’єктив без мотора зуму й блока FZ-1 немає — кнопки нічого б не крутили: замість них пояснення
        if (!lens.unitZoom && lens.camCanZoom == false) Box(Modifier.hint(s("zoom_none_h")).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(22.dp)).background(Pal.panel2).padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center) { FitText(s("zoom_none"), 13.sp, color = Pal.dim, min = 9.sp, lines = 2) }
        else if (lens.zoomByUnit && st.head.fzPresent) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {     // блок FZ-1: відхилення — швидкість
            LensTrack(lens, false, Modifier.weight(1f), 44.dp)
            if (lens.zoomChoice) PillButton("FZ-1 ⇄", modifier = Modifier.hint(s("lens_zoom_h")), pad = 8.dp) { lens.chooseZoom("cam") }
        }
        else Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(22.dp)).background(Pal.panel2).border(1.dp, Pal.line, RoundedCornerShape(22.dp))) {
            RockerHalf("W", s("zoom_w"), Modifier.weight(1f), onDown = { lens.zoom(-1f) }, onUp = { lens.zoom(0f) })
            Box(Modifier.width(1.dp).fillMaxHeight().background(Pal.line))
            if (lens.zoomChoice) {          // чим крутить: натиснути — інакше
                Box(Modifier.hint(s("lens_zoom_h")).fillMaxHeight().clickable { lens.chooseZoom(if (lens.zoomByUnit) "cam" else "fz") }.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                    Text(if (lens.zoomByUnit) "FZ-1 ⇄" else s("lens_cam") + " ⇄", fontSize = 12.sp, color = Pal.accent, maxLines = 1)
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(Pal.line))
            }
            RockerHalf("T", s("zoom_t"), Modifier.weight(1f), onDown = { lens.zoom(1f) }, onUp = { lens.zoom(0f) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(s("auto_iris"), modifier = Modifier.weight(1f).hint(s("auto_iris_h")), pad = 6.dp, fit = true) { b.trigger(0, 5); st.say(s("sent")) }
            PillButton(s("awb"), modifier = Modifier.weight(1f).hint(s("awb_h")), pad = 6.dp, fit = true) { b.trigger(1, 3); st.say(s("sent")) }
        }
        ToolToggles(st)
    }
}

/** Низький блок значень: той самий вміст, лише щільніший — а не дрібніший. */
private val LocalLowHud = androidx.compose.runtime.compositionLocalOf { false }

@Composable
private fun HudChip(label: String, value: String, selected: Boolean, modifier: Modifier, stale: Boolean = false, onClick: () -> Unit) {
    val low = LocalLowHud.current
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(if (selected) Pal.accent.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.35f))
        .border(1.dp, if (selected) Pal.accent else Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = if (low) 2.dp else 7.dp)) {
        // підпис і значення стискаються під ширину (телефон: п’ять значень в один ряд)
        BasicText(label, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = 10.5.sp, stepSize = 0.5.sp),
            style = TextStyle(color = if (selected) Pal.accent else Pal.dim, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp))
        BasicText(value, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = if (low) 17.sp else 20.sp, stepSize = 0.5.sp),
            style = TextStyle(color = if (stale) Pal.amber else Pal.text, fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun SmallHud(t: String, hint: String, onClick: () -> Unit) = Text(t, fontSize = 12.sp, color = Pal.dim, maxLines = 1,
    modifier = Modifier.hint(hint).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = if (LocalLowHud.current) 1.5.dp else 3.dp))

/** Роздільності запису за офіційними посібниками: Blackmagic RAW і ProRes. Pocket 4K перевірено на живій камері (23.12.2026):
 *  роздільність міняє й картинку на HDMI — 4K DCI дає смуги зверху й знизу, менші за Ultra HD беруть середину матриці. */
private val RES_P4K = listOf("4096x2160", "3840x2160", "2880x2160", "2688x1512", "1920x1080")
private val RES_P6K = listOf("6144x3456", "6144x2560", "5744x3024", "4096x2160", "3728x3104", "2868x1512")
private val RES_PRORES = listOf("4096x2160", "3840x2160", "1920x1080")
private val RES_NOTES = mapOf("4096x2160" to "fmt_r_dci", "3840x2160" to "fmt_r_uhd", "2880x2160" to "fmt_r_ana", "2688x1512" to "fmt_r_26k", "1920x1080" to "fmt_r_hd")

/** Частоти кадрів моделі: ціла й «на 0,1 % менша» (23.98, 29.97, 59.94) — у протоколі це та сама цифра з прапорцями M-rate. */
private fun rates(b: Bridge) = b.camModel.fps.flatMap { f -> if (f == 24 || f == 30 || f == 60) listOf(f to true, f to false) else listOf(f to false) }
private fun rateName(f: Int, m: Boolean) = if (!m) "$f" else when (f) { 24 -> "23.98"; 30 -> "29.97"; 48 -> "47.95"; 60 -> "59.94"; else -> "$f" }
private fun mRate(v: Nums) = (v[4] ?: 0.0).toInt() and 1 != 0
private fun setRate(b: Bridge, v: Nums, f: Int, m: Boolean) =
    b.set(1, 9, f.toDouble(), f.toDouble(), v[2] ?: 4096.0, v[3] ?: 2160.0, (((v[4] ?: 0.0).toInt() and 3.inv()) or (if (m) 3 else 0)).toDouble())

/** Формат запису на картку: кодек, якість, роздільність, кадри. */
@Composable
private fun FormatDialog(st: AppState) = AppDialog(st, s("fmt_title")) {
    val b = st.bridge
    val free = !b.recording
    val v = (b.vals(1, 9) as? Nums)?.takeIf { it.size >= 5 }
    val codec = b.num(10, 0)?.toInt()
    val quality = b.num(10, 0, 1)?.toInt()
    val pocket = b.camModel.id == "p4k" || b.camModel.id == "p6k"
    val was = remember { mutableStateMapOf<Int, Int>() }                                  // якість кожного кодека: повернулися до нього — вона та сама
    LaunchedEffect(codec, quality) { if (codec != null && quality != null) was[codec] = quality }
    Text(s(if (free) "fmt_air" else "fmt_rec"), color = if (free) Pal.dim else Pal.amber, fontSize = 13.sp, lineHeight = 18.sp)
    LabeledRow(s("fmt_res")) {
        val now = v?.let { "${it[2]?.toInt()}x${it[3]?.toInt()}" }
        val list = when { !pocket -> listOfNotNull(now); codec == 2 -> RES_PRORES; b.camModel.id == "p6k" -> RES_P6K; else -> RES_P4K }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Choice(list.mapIndexed { i, r -> i to r.split('x').let { (w, h) -> resName(w.toInt(), h.toInt()).let { n -> if ('×' in n) n else "$n · $w×$h" } } }, list.indexOf(now).takeIf { it >= 0 }, now?.replace('x', '×') ?: "—") { i ->
                val (w, h) = list[i].split('x').map { it.toDouble() }
                if (free && v != null) b.set(1, 9, v[0] ?: 25.0, v[1] ?: 25.0, w, h, ((v[4] ?: 0.0).toInt() and 0x10.inv()).toDouble())      // «кадрування» (біт 4) камера ставить сама
            }
            Text(s(RES_NOTES[now].takeIf { b.camModel.id == "p4k" } ?: "fmt_res_note"), color = Pal.dim, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
    }
    LabeledRow(s("fmt_fps")) {
        val all = rates(b)
        Choice(all.mapIndexed { i, (f, m) -> i to rateName(f, m) }, v?.let { all.indexOf((it[0]?.toInt() ?: 0) to mRate(it)) }?.takeIf { it >= 0 }, v?.let { rateName(it[0]?.toInt() ?: 0, mRate(it)) } ?: "—") { i ->
            if (free && v != null) setRate(b, v, all[i].first, all[i].second)
        }
    }
    LabeledRow(s("codec")) {
        val all = PARAM_BY_KEY["10.0"]!!.fields[0].options.map { it.first to tr(it.second) }
        Seg(all.filter { it.first == 2 || it.first == 3 || it.first == codec }, codec) { if (free && it != codec) b.set(10, 0, it.toDouble(), (was[it] ?: if (it == 3) 3 else 0).toDouble()) }      // 3 — стиснення 5:1
    }
    LabeledRow(s("quality")) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            // 444 у Pocket немає
            Choice(CODEC_VARIANTS[codec ?: -1].orEmpty().filter { codec != 2 || !pocket || it.first < 4 }.map { it.first to tr(it.second) }, quality, "—") { if (free) b.setField(10, 0, 1, it.toDouble()) }
            if (codec == 2 || codec == 3) Text(s(if (codec == 3) "fmt_q_braw" else "fmt_q_prores"), color = Pal.dim, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun Battery(pct: Int, volts: Double, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(26.dp).height(13.dp)) {
            val c = if (pct <= 20) Pal.rec else Pal.text
            drawRoundRect(c, size = androidx.compose.ui.geometry.Size(size.width - 3, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f), style = Stroke(1.6f))
            drawRect(c, Offset(size.width - 3, size.height * 0.3f), androidx.compose.ui.geometry.Size(3f, size.height * 0.4f))
            drawRect(c, Offset(3f, 3f), androidx.compose.ui.geometry.Size((size.width - 9) * pct / 100f, size.height - 6))
        }
        Spacer(Modifier.width(6.dp))
        Text("$pct % · ${dec(volts)} ${s("u_v")}", color = if (pct <= 20) Pal.rec else Pal.dim, fontSize = 12.sp)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Лінійка-«диск»: значення стоять на шкалі, тягнете — шкала їде, відпустили — береться значення під міткою.
@Composable
fun DialStrip(items: List<Pair<Double, String>>, current: Double?, enabled: Boolean = true, onPick: (Double) -> Unit) {
    val tm = rememberTextMeasurer()
    val idx = current?.let { c -> items.indices.minByOrNull { abs(items[it].first - c) } } ?: (items.size / 2)
    // Тягнуть — значення діє одразу, на кожній поділці (до 25.12.2026 — лише коли відпустили)
    var drag by remember { mutableFloatStateOf(0f) }
    var from by remember { mutableIntStateOf(-1) }                          // від якої поділки тягнуть; −1 — не тягнуть
    val now by rememberUpdatedState(idx); val pick by rememberUpdatedState(onPick)
    val stepPx = 64f
    Row(verticalAlignment = Alignment.CenterVertically) {
        RepeatButton(icon = "left", enabled = enabled && idx > 0, modifier = Modifier.width(44.dp), height = 52.dp) { if (idx > 0) onPick(items[idx - 1].first) }
        Box(Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.55f))
            .pointerInput(items, enabled) {
                if (!enabled) return@pointerInput
                var last = -1
                detectHorizontalDragGestures(onDragStart = { from = now; last = now; drag = 0f }, onDragEnd = { from = -1; drag = 0f }, onDragCancel = { from = -1; drag = 0f }) { ch, dx ->
                    ch.consume(); drag += dx
                    val n = (from - (drag / (stepPx * density)).roundToInt()).coerceIn(0, items.size - 1)
                    if (n != last) { last = n; pick(items[n].first) }
                }
            }
            .pointerInput(items, idx, enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { o ->
                    val n = (idx + ((o.x - size.width / 2) / (stepPx * density)).roundToInt()).coerceIn(0, items.size - 1)
                    if (n != idx) onPick(items[n].first)
                }
            }) {
            Canvas(Modifier.fillMaxSize()) {
                val step = stepPx * density
                val cx = size.width / 2
                val live = ((if (from >= 0) from else idx) - drag / step).coerceIn(0f, (items.size - 1).toFloat())
                for (k in items.indices) {
                    val x = cx + (k - live) * step
                    if (x < -step || x > size.width + step) continue
                    val near = abs(k - live) < 0.5f
                    val u = density
                    drawLine(if (near) Pal.accent else Color.White.copy(alpha = 0.25f), Offset(x, 6f * u), Offset(x, (if (near) 22f else 16f) * u), (if (near) 3f else 2f) * u)
                    for (h in 1..3) { val hx = x + h * step / 4; drawLine(Color.White.copy(alpha = 0.1f), Offset(hx, 6f * u), Offset(hx, 11f * u), u) }
                    val l = tm.measure(items[k].second, TextStyle(color = if (near) Pal.text else Pal.dim, fontSize = if (near) 16.sp else 13.sp, fontWeight = if (near) FontWeight.Bold else FontWeight.Normal))
                    drawText(l, topLeft = Offset(x - l.size.width / 2, size.height - l.size.height - 6 * u))
                }
                val p = Path().apply { moveTo(cx - 7 * density, 0f); lineTo(cx + 7 * density, 0f); lineTo(cx, 8f * density); close() }
                drawPath(p, Pal.accent)
            }
        }
        RepeatButton(icon = "right", enabled = enabled && idx < items.size - 1, modifier = Modifier.width(44.dp), height = 52.dp) { if (idx < items.size - 1) onPick(items[idx + 1].first) }
    }
}

@Composable
private fun Adjust(st: AppState, sel: String, narrow: Boolean = false) {
    val b = st.bridge
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.6f)).border(1.dp, Pal.line, RoundedCornerShape(14.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (sel) {
            "iso" -> {
                val m = b.camModel
                if (m.iso.isEmpty() && m.gain.isNotEmpty()) DialStrip(m.gain.map { it.toDouble() to gainText(it) }, b.num(1, 13)) { b.set(1, 13, it) }   // URSA Broadcast G2 — підсилення
                else DialStrip(m.iso.map { it.toDouble() to it.toString() }, b.num(1, 14)) { b.set(1, 14, it) }
            }
            "shutter" -> {
                val angle = b.angleMode()
                Seg(listOf(0 to s("hud_shutter"), 1 to s("hud_angle")), if (angle) 1 else 0) {
                    if (it == 1 && !angle) b.set(1, 11, 18000.0) else if (it == 0 && angle) b.set(1, 12, 50.0)
                }
                if (angle) DialStrip(angleList(b).map { it to angleText(it) }, b.num(1, 11)?.div(100)) { b.set(1, 11, (it * 100).roundToInt().toDouble()) }
                else DialStrip(speedList(b).map { it.toDouble() to "1/$it" }, b.num(1, 12)) { b.set(1, 12, it) }
            }
            "iris" -> {
                DialStrip(fstopList(b).map { it to fnum(it) }, b.irisF(), (b.known(0, 2) || st.adv) && !b.irisProbing) { b.irisSetF(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PillButton(s("auto_iris")) { b.trigger(0, 5); st.say(s("sent")) } }
            }
            "wb" -> {
                DialStrip(kelvinList(b).map { it.toDouble() to "${it}K" }, b.num(1, 2, 0)) { b.setField(1, 2, 0, it) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(s("q_tint"), color = Pal.dim, modifier = Modifier.hint(s("q_tint_h")))
                    RepeatButton(icon = "minus", enabled = b.num(1, 2) != null, modifier = Modifier.width(44.dp), height = 40.dp) { b.num(1, 2, 1)?.let { b.setField(1, 2, 1, (it - 1).coerceIn(b.camModel.tintMin.toDouble(), b.camModel.tintMax.toDouble())) } }
                    Text(b.num(1, 2, 1)?.toInt()?.let { (if (it > 0) "+" else "") + it } ?: "—", modifier = Modifier.width(40.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    RepeatButton(icon = "plus", enabled = b.num(1, 2) != null, modifier = Modifier.width(44.dp), height = 40.dp) { b.num(1, 2, 1)?.let { b.setField(1, 2, 1, (it + 1).coerceIn(b.camModel.tintMin.toDouble(), b.camModel.tintMax.toDouble())) } }
                    Spacer(Modifier.weight(1f))
                    PillButton(s("awb")) { b.trigger(1, 3); st.say(s("sent")) }
                }
                for (row in WB_PRESETS.chunked(if (narrow) 3 else WB_PRESETS.size)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((n, k) in row) PillButton(tr(n), modifier = Modifier.weight(1f), pad = 4.dp, fit = true) { b.setField(1, 2, 0, k.toDouble()) }
                }
            }
            "format" -> {
                val v = b.vals(1, 9) as? Nums
                for (row in rates(b).chunked(if (narrow) 4 else 8)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((f, m) in row) PillButton(rateName(f, m), active = v != null && v[0]?.toInt() == f && mRate(v) == m, enabled = v != null && v.size >= 5 && !b.recording, modifier = Modifier.weight(1f), pad = 4.dp, fit = true) { v?.let { setRate(b, it, f, m) } }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s("format_note"), color = Pal.dim, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f))
                    PillButton(s("fmt_more")) { st.dialog = { FormatDialog(st) } }
                }
            }
        }
    }
}

@Composable
private fun RockerHalf(label: String, word: String, modifier: Modifier, onDown: () -> Unit, onUp: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    Box(modifier.fillMaxHeight().background(if (pressed) Pal.accentDim else Color.Transparent).pointerInput(Unit) {
        // finally: блок прибрали посеред натискання — зум об’єктива все одно зупиняється
        awaitEachGesture { awaitFirstDown(); pressed = true; down(); try { waitForUpOrCancellation() } finally { pressed = false; up() } }
    }, contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (pressed) Pal.text else Pal.dim)
            Text(word, fontSize = 12.5.sp, color = if (pressed) Pal.text else Pal.dim, maxLines = 1)
        }
    }
}

// Колесо фокуса: крутите по колу — фокус їде (відносні команди, бо Pocket 4K положення не повідомляє); у центрі — AF.
@Composable
private fun FocusWheel(st: AppState) {
    val b = st.bridge
    val scope = rememberCoroutineScope()
    var rot by remember { mutableFloatStateOf(0f) }
    var pendingDeg by remember { mutableFloatStateOf(0f) }
    var job by remember { mutableStateOf<Job?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (st.lens.focusChoice) ViaSwitch("", st.lens.focusVia) { st.lens.chooseFocus(it) } else if (st.lens.focusByFz) Text("FZ-1", color = Pal.accent, fontSize = 12.sp) else Spacer(Modifier)
            Text(focusDistance(b.text(12, 12)) ?: "—", color = Pal.text, fontSize = 13.sp, modifier = Modifier.hint(s("focus_dist_h")))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight)
            Box(Modifier.size(side).pointerInput(Unit) {
                var last = 0f
                detectDragGestures(
                    onDragStart = { o ->
                        last = Math.toDegrees(atan2((o.y - size.height / 2).toDouble(), (o.x - size.width / 2).toDouble())).toFloat()
                        job?.cancel()
                        job = scope.launch {
                            while (true) {
                                val d = pendingDeg; pendingDeg = 0f
                                // камера — відносні кроки; блок FZ-1 — швидкість за тим, як швидко крутять колесо
                                if (st.lens.focusByFz) { if (abs(d) > 0.5f) st.lens.focus((d / 22f).coerceIn(-1f, 1f)) else st.lens.stopFocus() }
                                else if (abs(d) > 0.5f) b.offset(0, 0, (d * 0.0012).toDouble())
                                delay(90)
                            }
                        }
                    },
                    onDragEnd = { job?.cancel(); st.lens.stopFocus() }, onDragCancel = { job?.cancel(); st.lens.stopFocus() },
                ) { ch, _ ->
                    ch.consume()
                    val a = Math.toDegrees(atan2((ch.position.y - size.height / 2).toDouble(), (ch.position.x - size.width / 2).toDouble())).toFloat()
                    var d = a - last; if (d > 180) d -= 360; if (d < -180) d += 360
                    last = a; rot += d; pendingDeg += d
                }
            }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2
                    drawCircle(Brush.radialGradient(listOf(Pal.panel3, Color(0xFF0E1115)), center, r), r)
                    drawCircle(Pal.line, r, style = Stroke(2f))
                    rotate(rot) {
                        for (k in 0 until 48) {
                            val a = Math.toRadians(k * 7.5)
                            val o1 = Offset(center.x + (r - r * 0.05f) * kotlin.math.cos(a).toFloat(), center.y + (r - r * 0.05f) * kotlin.math.sin(a).toFloat())
                            val inner = r - r * (if (k % 4 == 0) 0.19f else 0.12f)
                            val o2 = Offset(center.x + inner * kotlin.math.cos(a).toFloat(), center.y + inner * kotlin.math.sin(a).toFloat())
                            drawLine(if (k == 0) Pal.amber else Color.White.copy(alpha = if (k % 4 == 0) 0.35f else 0.15f), o1, o2, if (k == 0) 4f else 2f)
                        }
                    }
                }
                Box(Modifier.hint(s(if (st.af.led) "hf_f_again_h" else "focus_af_h")).size((side * 0.32f).coerceIn(34.dp, 78.dp)).clip(CircleShape).background(Pal.accent).clickable { st.autofocus() }, contentAlignment = Alignment.Center) {
                    Text("AF", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color(0xFF00201D))
                }
            }
        }
        Text(s("wheel_hint"), color = Pal.dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Підпис інструмента — стискається під ширину кнопки, а не обрізається. */
