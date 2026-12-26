// Підказки: що це за кнопка чи значення (побажання 23.12.2026: «Пользователю везде все должно быть понятно и легко»).
// Комп’ютер — миша постояла над елементом пів секунди; телефон — довге натискання (сама кнопка тоді не спрацьовує).
// Підказка одна на все вікно й малюється поверх блоків і діалогів, тому нічого не зсуває й не заступає дотиків.
package ua.bmpcc.control.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val REST_MS = 550L                 // стільки миша стоїть над елементом, перш ніж з’явиться підказка
private const val HOLD_MS = 450L                 // стільки тримають палець
private const val KEEP_MS = 4500L                // стільки підказка лишається після того, як палець прибрали

internal object Hints {
    var text by mutableStateOf<String?>(null)
        private set
    var box by mutableStateOf(Rect.Zero)
        private set
    private var owner: Any? = null
    fun show(who: Any, t: String, at: Rect) { owner = who; text = t; box = at }
    fun hide(who: Any) { if (owner === who) { owner = null; text = null } }
}

/** Пояснення до елемента: ставити зовні від `clickable`. [touch] = false — там, де довге натискання вже має свою дію. */
fun Modifier.hint(text: String?, touch: Boolean = true): Modifier = if (text.isNullOrBlank()) this else composed {
    val me = remember { Any() }
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(text)
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    DisposableEffect(Unit) { onDispose { Hints.hide(me) } }
    onGloballyPositioned { at[0] = it }.pointerInput(touch) {
        fun show() { at[0]?.takeIf { it.isAttached }?.let { Hints.show(me, now, it.boundsInRoot()) } }
        awaitPointerEventScope {
            var wait: Job? = null
            var quiet = false                    // натиснули мишею — підказка не лізе, доки миша не вийде й не повернеться
            var held = false                     // палець дотримав до підказки: відпускання не натискає кнопку
            var from = Offset.Zero
            fun stop() { wait?.cancel(); wait = null }
            try {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull() ?: continue
                    val mouse = c.type == PointerType.Mouse
                    when (e.type) {
                        PointerEventType.Enter, PointerEventType.Move -> when {
                            mouse && !c.pressed && !quiet -> if (wait == null) wait = scope.launch { delay(REST_MS); show() }
                            !mouse && !held && (c.position - from).getDistance() > viewConfiguration.touchSlop -> stop()      // гортають, а не тримають
                        }
                        PointerEventType.Exit -> { stop(); quiet = false; if (mouse) Hints.hide(me) }
                        PointerEventType.Press -> {
                            stop(); Hints.hide(me)
                            if (mouse) quiet = true
                            else if (touch) { held = false; from = c.position; wait = scope.launch { delay(HOLD_MS); held = true; show() } }
                        }
                        PointerEventType.Release -> if (!mouse) {
                            stop()
                            if (held) { held = false; e.changes.forEach { it.consume() }; wait = scope.launch { delay(KEEP_MS); Hints.hide(me) } }
                        }
                        PointerEventType.Scroll -> { stop(); Hints.hide(me) }
                    }
                }
            } finally { stop(); Hints.hide(me) }
        }
    }
}

/** Сама підказка — у корені вікна, останньою: під елементом, а як немає місця — над ним; за край вікна не виходить. */
@Composable
internal fun HintBubble() {
    val t = Hints.text
    var last by remember { mutableStateOf("" to Rect.Zero) }          // текст і місце лишаються, поки підказка згасає
    if (t != null && (last.first != t || last.second != Hints.box)) last = t to Hints.box
    val seen by animateFloatAsState(if (t != null) 1f else 0f, tween(if (t != null) 140 else 110), label = "hint")
    if (t == null && seen < 0.02f) return
    var root by remember { mutableStateOf(Offset.Zero) }
    Layout(
        content = {
            Text(last.first, color = Pal.text, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(Color(0xFA23282F))
                .border(1.dp, Pal.dim.copy(alpha = 0.35f), RoundedCornerShape(9.dp)).padding(horizontal = 12.dp, vertical = 8.dp))
        },
        modifier = Modifier.fillMaxSize().onGloballyPositioned { root = it.positionInRoot() },
    ) { m, c ->
        val edge = 8.dp.roundToPx()
        val gap = 7.dp.roundToPx()
        val p = m[0].measure(Constraints(maxWidth = minOf(330.dp.roundToPx(), (c.maxWidth - 2 * edge).coerceAtLeast(0))))
        layout(c.maxWidth, c.maxHeight) {
            val b = last.second.translate(-root.x, -root.y)
            val x = (b.center.x - p.width / 2f).roundToInt().coerceIn(edge, maxOf(edge, c.maxWidth - edge - p.width))
            val below = b.bottom.roundToInt() + gap
            val y = if (below + p.height <= c.maxHeight - edge) below else (b.top.roundToInt() - gap - p.height).coerceAtLeast(edge)
            p.placeWithLayer(x, y) { alpha = seen }
        }
    }
}
