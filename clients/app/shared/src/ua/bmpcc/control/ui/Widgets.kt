// Спільні елементи інтерфейсу програми.
package ua.bmpcc.control.ui

import androidx.compose.animation.animateContentSize

import androidx.compose.animation.animateColorAsState

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Panel(title: String? = null, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val inBlock = LocalInBlock.current                    // у рухомому блоці: тло, рамку й назву дає сам блок
    val tight = LocalTight.current
    Column(
        (if (inBlock) modifier.fillMaxWidth() else modifier.clip(RoundedCornerShape(16.dp)).background(Pal.panel).border(1.dp, Pal.line, RoundedCornerShape(16.dp)))
            .animateContentSize(androidx.compose.animation.core.tween(220)).padding(horizontal = if (inBlock) 10.dp else 16.dp, vertical = if (inBlock) 6.dp else if (tight) 8.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (inBlock || tight) 8.dp else 10.dp),
    ) {
        if (inBlock) { if (trailing != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) { trailing() } }
        else if (title != null || trailing != null) HeadRow(title, trailing)
        content()
    }
}

/** Назва блока й кнопки праворуч в один рядок; найдовше слово назви не вміщається поряд із кнопками (вузький телефон,
 *  великий кегль) — кнопки переходять рядком нижче, а не стискають назву в стовпчик літер (05.12.2026). */
@Composable
private fun HeadRow(title: String?, trailing: (@Composable () -> Unit)?) {
    Layout(
        content = {
            if (title != null) Text(title.uppercase(), style = MaterialTheme.typography.titleSmall, color = Pal.dim) else Spacer(Modifier)
            Row(verticalAlignment = Alignment.CenterVertically) { trailing?.invoke() }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { m, c ->
        val buttons = m[1].measure(Constraints(maxWidth = c.maxWidth))
        val gap = if (buttons.width > 0) 8.dp.roundToPx() else 0
        val side = (c.maxWidth - buttons.width - gap).coerceAtLeast(0)
        val below = title != null && buttons.width > 0 && m[0].minIntrinsicWidth(Constraints.Infinity) > side
        val name = m[0].measure(Constraints(maxWidth = if (below) c.maxWidth else side))
        val h = if (below) name.height + gap + buttons.height else maxOf(name.height, buttons.height)
        layout(c.maxWidth, h) {
            name.place(0, if (below) 0 else (h - name.height) / 2)
            buttons.place(c.maxWidth - buttons.width, if (below) name.height + gap else (h - buttons.height) / 2)
        }
    }
}

/** Кегль, за якого текст вміщується в ширину [width] за [lines] рядків і жодне слово не рветься посередині; не менший
 *  за [min]. На вузьких телефонах і зі збільшеним шрифтом написи не обрізаються (05.12.2026). */
@Composable
fun fitSize(text: String, width: Dp, size: TextUnit, min: TextUnit = 8.sp, weight: FontWeight? = null, lines: Int = 1, spacing: TextUnit = TextUnit.Unspecified): TextUnit {
    val measurer = rememberTextMeasurer()
    val d = LocalDensity.current
    val base = LocalTextStyle.current
    val style = base.copy(fontWeight = weight ?: base.fontWeight, letterSpacing = if (spacing == TextUnit.Unspecified) base.letterSpacing else spacing, lineHeight = TextUnit.Unspecified)
    return remember(text, width, size, min, lines, style, d.density, d.fontScale) {
        if (text.isEmpty() || width <= 0.dp || width == Dp.Infinity) return@remember size
        val room = with(d) { width.toPx() }.toInt() - 1
        val words = text.split(' ', '\n').filter { it.isNotEmpty() }
        fun fits(f: Float): Boolean {
            val st = style.copy(fontSize = f.sp)
            if (lines == 1) return measurer.measure(text, st, softWrap = false, maxLines = 1).size.width <= room
            if (words.any { measurer.measure(it, st, softWrap = false, maxLines = 1).size.width > room }) return false
            return !measurer.measure(text, st, maxLines = lines, constraints = Constraints(maxWidth = room.coerceAtLeast(1))).hasVisualOverflow
        }
        var f = size.value
        while (f > min.value && !fits(f)) f -= 0.5f
        maxOf(f, min.value).sp
    }
}

/** Напис, що підлаштовує кегль під свою ширину (див. [fitSize]). */
@Composable
fun FitText(text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color = Pal.text, min: TextUnit = 8.sp,
            weight: FontWeight? = null, lines: Int = 1, align: TextAlign = TextAlign.Center, spacing: TextUnit = TextUnit.Unspecified) {
    BoxWithConstraints(modifier) {
        val fs = fitSize(text, maxWidth, size, min, weight, lines, spacing)
        Text(text, color = color, fontSize = fs, lineHeight = fs * 1.2f, fontWeight = weight, textAlign = align, maxLines = lines,
            letterSpacing = spacing, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun PillButton(text: String, enabled: Boolean = true, active: Boolean = false, color: Color? = null, modifier: Modifier = Modifier,
               pad: Dp = 14.dp, lines: Int = 1, fit: Boolean = false, onClick: () -> Unit) {      // fit — лише для кнопок заданої ширини
    val bg by animateColorAsState(color ?: if (active) Pal.accent else Pal.panel3, androidx.compose.animation.core.tween(180), label = "pill")
    val bd by animateColorAsState(if (active) Pal.accent else Pal.line, androidx.compose.animation.core.tween(180), label = "pillB")
    Box(
        modifier.heightIn(min = 38.dp).clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, bd, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = pad, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (!enabled) Pal.faint else if (active) Color(0xFF00201D) else Pal.text
        if (fit) FitText(text, 14.sp, Modifier.fillMaxWidth(), color = ink, min = 9.sp, weight = FontWeight.SemiBold, lines = lines)
        else Text(text, color = ink, fontWeight = FontWeight.SemiBold, maxLines = lines, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun IconBtn(icon: String, enabled: Boolean = true, size: Dp = 40.dp, tint: Color = Pal.text, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(Pal.panel3).border(1.dp, Pal.line, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(icon, if (enabled) tint else Pal.faint, 20.dp) }
}

/** Кнопка з автоповтором при утриманні (кроки ISO, фокуса тощо). */
@Composable
fun RepeatButton(label: String? = null, icon: String? = null, enabled: Boolean = true, modifier: Modifier = Modifier, height: Dp = 48.dp, onStep: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }
    // дія — завжди свіжа: pointerInput живе між перемальовуваннями, і без цього кнопка крокувала від значення, яке
    // було на екрані при її появі (цифра «стрибала» назад і не доходила до краю — 01.12.2026)
    val step by androidx.compose.runtime.rememberUpdatedState(onStep)
    val bg by animateColorAsState(if (pressed) Pal.accentDim else Pal.panel3, androidx.compose.animation.core.tween(120), label = "rep")
    Box(
        modifier.height(height).clip(RoundedCornerShape(12.dp)).background(bg)
            .border(1.dp, Pal.line, RoundedCornerShape(12.dp))
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown()
                    pressed = true
                    step()
                    val job = scope.launch { delay(450); while (true) { step(); delay(130) } }
                    // finally: кнопку вимкнули чи прибрали посеред утримання — автоповтор не лишається (05.12.2026)
                    try { waitForUpOrCancellation() } finally { job.cancel(); pressed = false }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Ico(icon, if (enabled) Pal.text else Pal.faint, 22.dp)
        else Text(label ?: "", fontSize = 20.sp, color = if (enabled) Pal.text else Pal.faint)
    }
}

/** Вибір із кількох варіантів (сегменти). Не вміщуються в рядок — переходять на наступний (а не ховаються за краєм). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Seg(options: List<Pair<Int, String>>, value: Int?, onPick: (Int) -> Unit) {
    FlowRow(Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF0C0E12)).border(1.dp, Pal.line, RoundedCornerShape(10.dp)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((v, l) in options) {
            val on = v == value
            val bg by animateColorAsState(if (on) Pal.accent else Color.Transparent, androidx.compose.animation.core.tween(200), label = "seg")
            Box(Modifier.clip(RoundedCornerShape(7.dp)).background(bg).clickable { onPick(v) }.padding(horizontal = 10.dp, vertical = 7.dp)) {
                Text(l, color = if (on) Color(0xFF00201D) else Pal.dim, fontSize = 13.5.sp, maxLines = 1)
            }
        }
    }
}

/** Випадний список. */
@Composable
fun Choice(options: List<Pair<Int, String>>, value: Int?, placeholder: String, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF0C0E12))
                .border(1.dp, Pal.line, RoundedCornerShape(10.dp)).clickable { open = true }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val cur = options.firstOrNull { it.first == value }?.second ?: if (value == null) placeholder else s("value_n", value)
            Text(cur, color = if (value == null) Pal.faint else Pal.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("▾", color = Pal.dim)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((v, l) in options) DropdownMenuItem(text = { Text(l, color = if (v == value) Pal.accent else Pal.text) }, onClick = { open = false; onPick(v) })
        }
    }
}

@Composable
fun Tag(text: String, color: Color = Pal.faint) {
    Text(text, color = color, fontSize = 11.sp, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp))
}

/** Розділ, що згортається: рядок із «＋ / −», вміст — лише коли відкрито. */
@Composable
fun Fold(title: String, open: Boolean, onToggle: () -> Unit, icon: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onToggle).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Ico(icon, Pal.accent, 18.dp); Spacer(Modifier.width(8.dp)) }
        Text(title, color = Pal.accent, fontSize = 13.5.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Ico(if (open) "minus" else "plus", Pal.dim, 18.dp)
    }
    if (open) content()
}

@Composable
fun LabeledRow(label: String, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 440.dp) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {      // вузько — підпис над керуванням
            Text(label, color = Pal.dim, fontSize = 12.5.sp)
            content()
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Pal.dim, fontSize = 13.sp, modifier = Modifier.width(142.dp).padding(end = 10.dp))   // «Автопідтвердження» — одним рядком
            Box(Modifier.weight(1f)) { content() }
        }
    }
}

@Composable
fun AppDialog(st: AppState, title: String, buttons: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0xB0000000)).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { st.dialog = null }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(16.dp).widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 1000.dp).clip(RoundedCornerShape(18.dp)).background(Pal.panel)
                .border(1.dp, Pal.line, RoundedCornerShape(18.dp)).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {}
                .padding(20.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(14.dp))
            val scroll = rememberScrollState()
            Box(Modifier.weight(1f, fill = false)) {
                Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
                val more by androidx.compose.animation.core.animateFloatAsState(if (scroll.canScrollForward) 1f else 0f, label = "more")       // нижче є ще: край тане, а не обривається посеред рядка
                if (more > 0f) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(34.dp)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Pal.panel.copy(alpha = 0f), Pal.panel.copy(alpha = more)))), contentAlignment = Alignment.BottomCenter) {
                    Text("▾", color = Pal.accent.copy(alpha = more), fontSize = 13.sp, lineHeight = 14.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                buttons?.invoke()
                TextButton(onClick = { st.dialog = null }) { Text(s("close")) }
            }
        }
    }
}

/** Діалог введення числа. */
fun askNumber(st: AppState, title: String, initial: String, onOk: (Double) -> Unit) {
    st.dialog = {
        var txt by remember { mutableStateOf(initial) }
        val apply = { txt.replace(',', '.').toDoubleOrNull()?.let { onOk(it) }; st.dialog = null }
        AppDialog(st, title, buttons = { TextButton(onClick = apply) { Text(s("apply")) } }) {
            OutlinedTextField(txt, { txt = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { apply() }))
        }
    }
}

/** Діалог вибору зі списку (значення ISO, витримки…). */
fun <V> askPick(st: AppState, title: String, groups: List<Pair<String?, List<Pair<V, String>>>>, current: V?, onPick: (V) -> Unit) {
    st.dialog = {
        AppDialog(st, title) {
            BoxWithConstraints {                                       // вузький екран — три в ряд, щоб «25600» не обрізалося
                val cols = if (maxWidth < 340.dp) 3 else 4
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for ((head, items) in groups) {
                        if (head != null) Text(head, color = Pal.dim, fontSize = 13.sp)
                        FlowGrid(items.size, cols) { i ->
                            val (v, l) = items[i]
                            PillButton(l, active = v == current, modifier = Modifier.fillMaxWidth(), pad = 4.dp) { onPick(v); st.dialog = null }
                        }
                    }
                }
            }
        }
    }
}

/** Проста сітка: n елементів по cols у ряд. */
@Composable
fun FlowGrid(n: Int, cols: Int, item: @Composable (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (r in 0 until (n + cols - 1) / cols) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in 0 until cols) {
                val i = r * cols + c
                Box(Modifier.weight(1f)) { if (i < n) item(i) }
            }
        }
    }
}

/** Крок по переліку значень: від поточного (між щаблями — до найближчого в потрібний бік), у межах переліку. */
fun stepIn(list: List<Double>, cur: Double?, dir: Int): Double? {
    if (cur == null || list.isEmpty()) return null
    val i = list.indices.minByOrNull { kotlin.math.abs(list[it] - cur) } ?: return null
    // значення між щаблями: перший крок — до найближчого в потрібний бік
    val j = if (dir > 0 && list[i] > cur + 1e-6 || dir < 0 && list[i] < cur - 1e-6) i else i + dir
    return list[j.coerceIn(0, list.lastIndex)]
}
