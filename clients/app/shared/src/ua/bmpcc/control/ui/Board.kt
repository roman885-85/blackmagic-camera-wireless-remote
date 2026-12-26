// Рухомі блоки вкладки «Зйомка»: тягнути за заголовок — місце, за куток — розмір, ✕ — сховати, «Блоки» — повернути,
// замок — закріпити (заголовки ховаються). Положення — частки поля (однаково лягає на будь-яке вікно) і зберігаються
// окремо для кожного вигляду й орієнтації; вміст масштабується разом із блоком.
package ua.bmpcc.control.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import ua.bmpcc.control.core.Prefs
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Місце блока: частки поля, чи показаний, порядок накладання. */
data class Spot(val x: Float, val y: Float, val w: Float, val h: Float, val shown: Boolean = true, val z: Int = 0)

/** true — вміст стоїть у рухомому блоці: власне тло й рамку (і заголовок) йому не малювати. */
val LocalInBlock = staticCompositionLocalOf { false }

/** true — зовсім низький екран (телефон боком): панелі «Управління» щільніші, без другорядних рядків. */
val LocalTight = staticCompositionLocalOf { false }

class Board(private val prefs: Prefs, private val key: String, private val defaults: Map<String, Spot>) {
    private val spots = mutableStateMapOf<String, Spot>()

    /** Поле блоків і самі блоки, де їх видно зараз (координати вікна): плашки на картинці під ними шукають вільне місце. */
    var field by mutableStateOf<Rect?>(null)
    val seen = mutableStateMapOf<String, Rect>()

    init { load() }

    private fun load() {
        spots.clear(); spots.putAll(defaults)
        for (e in prefs.get(key)?.split(';').orEmpty()) {
            val id = e.substringBefore('=', ""); val v = e.substringAfter('=', "").split(',')
            if (id !in defaults || v.size < 6) continue
            val n = v.take(4).mapNotNull { it.toFloatOrNull() }
            if (n.size != 4 || n[2] <= 0f || n[3] <= 0f) continue
            spots[id] = Spot(n[0].coerceIn(0f, 1f), n[1].coerceIn(0f, 1f), n[2].coerceIn(0.02f, 1f), n[3].coerceIn(0.02f, 1f), v[4] == "1", v[5].toIntOrNull() ?: 0)
        }
    }

    fun save() = prefs.set(key, spots.entries.joinToString(";") { (id, s) ->
        id + "=" + listOf(s.x, s.y, s.w, s.h).joinToString(",") { String.format(Locale.ROOT, "%.4f", it) } + ",${if (s.shown) 1 else 0},${s.z}"
    })
    fun reset() { prefs.set(key, ""); load() }
    fun spot(id: String): Spot? = spots[id]

    /** Торкнулись блока — він зверху. */
    fun front(id: String) {
        val s = spots[id] ?: return
        val top = spots.values.maxOfOrNull { it.z } ?: 0
        if (s.z < top || spots.values.count { it.z == top } > 1) spots[id] = s.copy(z = top + 1)
    }
    fun show(id: String, on: Boolean) { val s = spots[id] ?: return; spots[id] = s.copy(shown = on); if (on) front(id); save() }

    /** Нове місце під час перетягування: у межах поля, з «прилипанням» до країв поля й інших блоків (g — проміжок). */
    fun move(id: String, raw: Spot, tx: Float, ty: Float, gx: Float, gy: Float) {
        val s = spots[id] ?: return
        val w = s.w.coerceAtMost(1f); val h = s.h.coerceAtMost(1f)
        val xs = mutableListOf(0f, 1f - w); val ys = mutableListOf(0f, 1f - h)
        for ((k, o) in spots) if (k != id && o.shown) {
            xs += listOf(o.x, o.x + o.w - w, o.x + o.w + gx, o.x - w - gx)
            ys += listOf(o.y, o.y + o.h - h, o.y + o.h + gy, o.y - h - gy)
        }
        spots[id] = s.copy(x = snap(raw.x, xs, tx).coerceIn(0f, 1f - w), y = snap(raw.y, ys, ty).coerceIn(0f, 1f - h), w = w, h = h)
    }

    /** Новий розмір під час перетягування кутка: не менше найменшого, не за край поля, з «прилипанням». */
    fun resize(id: String, raw: Spot, minW: Float, minH: Float, tx: Float, ty: Float, gx: Float, gy: Float) {
        val s = spots[id] ?: return
        val xs = mutableListOf(1f); val ys = mutableListOf(1f)
        for ((k, o) in spots) if (k != id && o.shown) { xs += listOf(o.x - gx, o.x + o.w); ys += listOf(o.y - gy, o.y + o.h) }
        val right = snap(s.x + raw.w, xs, tx); val bottom = snap(s.y + raw.h, ys, ty)
        val maxW = (1f - s.x).coerceAtLeast(0.02f); val maxH = (1f - s.y).coerceAtLeast(0.02f)
        spots[id] = s.copy(w = (right - s.x).coerceIn(minOf(minW, maxW), maxW), h = (bottom - s.y).coerceIn(minOf(minH, maxH), maxH))
    }

    private fun snap(v: Float, c: List<Float>, tol: Float): Float = c.filter { abs(it - v) <= tol }.minByOrNull { abs(it - v) } ?: v
}

private val HEAD = 26.dp

/**
 * Один блок на полі [area]. [design] — «природний» розмір вмісту: менший блок зменшує вміст, більший — збільшує
 * (null — вміст без масштабу, як відео). [glass] — прозорість тла (0 — непрозорий).
 */
@Composable
fun BoardFrame(board: Board, id: String, title: String, area: IntSize, locked: Boolean, glass: Float, design: DpSize?,
               active: Boolean = false, onPress: () -> Unit = {}, onClose: () -> Unit, content: @Composable (DpSize) -> Unit) {
    val sp = board.spot(id) ?: return
    if (!sp.shown || area.width <= 0 || area.height <= 0) return
    val d = LocalDensity.current
    val slim = with(d) { (sp.w * area.width).toDp() } < 130.dp          // вузький блок (телефон): у заголовку — лише назва й ✕
    val shape = RoundedCornerShape(14.dp)
    val border by animateColorAsState(if (active) Pal.accent.copy(alpha = 0.75f) else if (!locked) Pal.accent.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.07f), tween(200), label = "frame")
    val press by rememberUpdatedState(onPress)
    val gap = with(d) { 6.dp.toPx() }; val tol = with(d) { 9.dp.toPx() }
    val gx = gap / area.width; val gy = gap / area.height; val tx = tol / area.width; val ty = tol / area.height
    val minW = with(d) { maxOf((design?.width ?: 220.dp) * 0.5f, 90.dp).toPx() } / area.width
    val minH = with(d) { (maxOf((design?.height ?: 130.dp) * 0.5f, 40.dp) + HEAD).toPx() } / area.height
    DisposableEffect(board, id) { onDispose { board.seen.remove(id) } }
    Box(
        Modifier.zIndex(sp.z.toFloat())
            .offset { IntOffset((sp.x * area.width).roundToInt(), (sp.y * area.height).roundToInt()) }
            .size(with(d) { (sp.w * area.width).toDp() }, with(d) { (sp.h * area.height).toDp() })
            .onGloballyPositioned { val r = it.boundsInWindow(); if (board.seen[id] != r) board.seen[id] = r }
            .pointerInput(board, id) { awaitPointerEventScope { while (true) { if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) { board.front(id); press() } } } }
            .clip(shape).background(Pal.panel.copy(alpha = 1f - glass)).border(if (active) 2.dp else 1.dp, border, shape),
    ) {
        Column(Modifier.fillMaxSize()) {
            AnimatedVisibility(!locked, enter = expandVertically(tween(200)) + fadeIn(), exit = shrinkVertically(tween(200)) + fadeOut()) {
                Row(
                    Modifier.fillMaxWidth().height(HEAD).background(Pal.panel3.copy(alpha = 1f - glass * 0.5f))
                        .pointerInput(board, id, area) {
                            var raw = Spot(0f, 0f, 0f, 0f)
                            detectDragGestures(onDragStart = { raw = board.spot(id) ?: raw }, onDragEnd = { board.save() }, onDragCancel = { board.save() }) { ch, a ->
                                ch.consume(); raw = raw.copy(x = raw.x + a.x / area.width, y = raw.y + a.y / area.height)
                                board.move(id, raw, tx, ty, gx, gy)
                            }
                        }.padding(start = if (slim) 7.dp else 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!slim) { Ico("blocks", Pal.dim, 12.dp); Spacer(Modifier.width(7.dp)) }
                    FitText(title.uppercase(), 10.sp, Modifier.weight(1f), color = Pal.dim, min = 7.sp, weight = FontWeight.SemiBold, align = TextAlign.Start, spacing = if (slim) 0.sp else 0.8.sp)
                    Box(Modifier.size(width = if (slim) 22.dp else HEAD, height = HEAD).clickable(onClick = onClose), contentAlignment = Alignment.Center) { Ico("x", Pal.dim, if (slim) 12.dp else 14.dp) }
                }
            }
            // куток для зміни розміру не має накривати кнопки вмісту: коли блоки можна рухати, вміст трохи відступає від нього
            val inset = if (locked || design == null) 0.dp else 5.dp
            Box(Modifier.weight(1f).fillMaxWidth().alpha(1f - glass * 0.3f).padding(end = inset, bottom = inset)) { BlockBody(design, content) }
        }
        if (!locked) Box(
            Modifier.align(Alignment.BottomEnd).size(24.dp).pointerInput(board, id, area) {
                var raw = Spot(0f, 0f, 0f, 0f)
                detectDragGestures(onDragStart = { raw = board.spot(id) ?: raw }, onDragEnd = { board.save() }, onDragCancel = { board.save() }) { ch, a ->
                    ch.consume(); raw = raw.copy(w = raw.w + a.x / area.width, h = raw.h + a.y / area.height)
                    board.resize(id, raw, minW, minH, tx, ty, gx, gy)
                }
            },
            contentAlignment = Alignment.BottomEnd,
        ) { Ico("corner", Pal.accent, 15.dp, Modifier.padding(1.dp)) }
    }
}

@Composable
private fun BlockBody(design: DpSize?, content: @Composable (DpSize) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (design == null) content(DpSize(maxWidth, maxHeight))
        else {
            val k = minOf(maxWidth / design.width, maxHeight / design.height).coerceIn(0.5f, 2.2f)
            val inner = DpSize(maxWidth / k, maxHeight / k)
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density * k, d.fontScale), LocalInBlock provides true) { content(inner) }
        }
    }
}
