@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
// «Хлопавка»: дані наступного кліпу, як на справжній хлопавці. (Звук — у Sound.kt.)
package ua.bmpcc.control.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.bmpcc.control.core.PARAM_BY_KEY
import ua.bmpcc.control.core.Str

// ---------------------------------------------------------------------------------------------------------------------
@Composable
fun SlateScreen(st: AppState) {
    val b = st.bridge
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = maxWidth < 600.dp
        val focus = LocalFocusManager.current
        // клацнули повз поле — воно віддає написане камері й відпускає клавіатуру
        Column(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }.verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF111111)).border(2.dp, Color(0xFF333333), RoundedCornerShape(14.dp))) {
                Canvas(Modifier.fillMaxWidth().height(34.dp)) {                       // смуги хлопавки
                    val w = 46f * density
                    var x = -w
                    var k = 0
                    while (x < size.width + w) {
                        val p = Path().apply { moveTo(x, size.height); lineTo(x + w, 0f); lineTo(x + 2 * w, 0f); lineTo(x + w, size.height); close() }
                        drawPath(p, if (k % 2 == 0) Color(0xFFEDEDED) else Color(0xFF151515)); x += w; k++
                    }
                }
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SlateText(st, "12.8", s("sl_project"), big = false)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.weight(1.4f).hint(s("sl_scene_h"), touch = false)) { SlateText(st, "12.2", s("sl_scene"), big = true) }
                        Box(Modifier.weight(1f).hint(s("sl_take_h"), touch = false)) { SlateNumber(st, "12.3", s("sl_take")) }
                        Box(Modifier.weight(1f).hint(tr(PARAM_BY_KEY["12.0"]!!.d), touch = false)) { SlateNumber(st, "12.0", s("sl_reel")) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.weight(1f)) { SlateText(st, "12.5", s("sl_cam"), big = false) }
                        Box(Modifier.weight(1f)) { SlateText(st, "12.7", s("sl_dir"), big = false) }
                        Box(Modifier.weight(1f)) { SlateText(st, "12.6", s("sl_op"), big = false) }
                    }
                    val tags = PARAM_BY_KEY["12.1"]!!
                    SlateChips(st, s("sl_shot"), 12, 1, 0, tags.fields[0].options.map { it.first to tr(it.second) })
                    val sides: @Composable () -> Unit = {
                        for (k in 1..2) SlateChips(st, tr(tags.fields[k].name), 12, 1, k, tags.fields[k].options.map { it.first to tr(it.second) })
                    }
                    // вузький телефон: поряд «День / Ніч» стискалися в стовпчик літер — рядками
                    if (narrow) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { sides() } else Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) { sides() }
                    val good = (b.num(12, 4) ?: 0.0) != 0.0
                    val star: @Composable () -> Unit = {
                        Text(if (good) "★ " + s("sl_good") else "☆ " + s("sl_good"), color = if (good) Pal.amber else Pal.dim, fontWeight = FontWeight.Bold, maxLines = 1,
                            modifier = Modifier.hint(tr(PARAM_BY_KEY["12.4"]!!.d)).clip(RoundedCornerShape(8.dp)).border(1.dp, if (good) Pal.amber else Pal.line, RoundedCornerShape(8.dp)).clickable { b.set(12, 4, if (good) 0.0 else 1.0) }.padding(horizontal = 12.dp, vertical = 6.dp))
                    }
                    val types = PARAM_BY_KEY["12.3"]!!.fields[1].options.map { it.first to tr(it.second) }
                    if (narrow) {
                        SlateChips(st, s("sl_take_type"), 12, 3, 1, types)
                        star()
                    } else Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SlateChips(st, s("sl_take_type"), 12, 3, 1, types)
                        Spacer(Modifier.weight(1f))
                        star()
                    }
                    // об’єктив камера вписує в хлопавку сама — показуємо словами
                    val lens = listOfNotNull(b.text(12, 9), b.text(12, 11)?.replace("mm", " " + s("u_mm")), b.text(12, 10)?.replace("f", "f/"),
                        focusDistance(b.text(12, 12))?.let { s("st_focus", it) }, b.text(12, 13)).filter { it.isNotBlank() }
                    if (lens.isNotEmpty()) Text(s("sl_lens", lens.joinToString(" · ")), color = Pal.dim, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.hint(s("sl_lens_h")))
                }
            }
            // чиї це дані: наступного запису (0) чи вже знятого кліпу (1) — тоді його назву каже камера
            val clip = b.text(12, 15)?.takeIf { it.isNotBlank() && b.num(12, 14) == 1.0 }
            Text(if (clip != null) s("slate_clip", clip) else s("slate_note"), color = Pal.dim, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.widthIn(max = 820.dp))
        }
    }
}

/** Те, що саме зараз пишуть у полі хлопавки; [base] — що там було, коли почали. */
private class SlateEdit {
    var v by mutableStateOf(TextFieldValue("")); private set
    var on by mutableStateOf(false)
    private var base by mutableStateOf(""); private var at = 0L
    val dirty: Boolean get() = on && v.text != base
    fun put(t: String) { base = t; v = TextFieldValue(t, TextRange(0, t.length)) }
    fun enter(t: String) { put(t); on = true; at = System.nanoTime() }
    fun type(n: TextFieldValue, digits: Int) {
        val t = if (digits > 0) n.text.filter { it.isDigit() }.take(digits) else n.text.take(32)
        // клацання, що відкрило поле, одразу ж ставить курсор і зняло б виділення — а нове пишуть поверх старого
        v = if (t == v.text && System.nanoTime() - at < 400_000_000L) TextFieldValue(t, TextRange(0, t.length)) else if (t == n.text) n else TextFieldValue(t, TextRange(minOf(n.selection.end, t.length)))
    }
}

/**
 * Поле хлопавки — текст чи число: клацнули, вписали своє поверх старого. Enter, клік деінде або «застосувати» — камері, Esc — як було. Поки пишуть,
 * звіти камери написаного не чіпають. (Побажання 25.12.2026: «номер дубля не редактируется» — число було лише підписом біля «+» і «−».)
 */
@Composable
private fun SlateField(e: SlateEdit, cur: String, size: TextUnit, modifier: Modifier = Modifier, digits: Int = 0, onSet: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val set by rememberUpdatedState(onSet)
    fun leave() { if (!e.on) return; val t = e.v.text.trim(); val send = e.dirty; e.on = false; if (send) set(t) }
    LaunchedEffect(cur) { if (e.on && !e.dirty) e.put(cur) }
    DisposableEffect(Unit) { onDispose { leave() } }                  // пішли з вкладки, не натиснувши Enter: написане не губиться
    val style = TextStyle(color = Color.White, fontSize = size, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    Column(modifier) {
        BasicTextField(if (e.on) e.v else TextFieldValue(cur), { e.type(it, digits) }, singleLine = true, cursorBrush = SolidColor(Pal.accent), textStyle = style,
            keyboardOptions = KeyboardOptions(keyboardType = if (digits > 0) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                .onPreviewKeyEvent { k -> if (k.key == Key.Escape && k.type == KeyEventType.KeyDown) { e.put(cur); focus.clearFocus(); true } else false }
                .onFocusChanged { if (it.isFocused) { if (!e.on) e.enter(cur) } else leave() },
            decorationBox = { inner -> Box { if ((if (e.on) e.v.text else cur).isEmpty()) Text("—", style = style, color = Color(0xFF5A5A5A)); inner() } })
        Box(Modifier.fillMaxWidth().height(2.dp).background(if (e.on) Pal.accent else Color(0xFF3A3A3A)))
        if (e.dirty) Text("↵ " + s("apply"), color = Pal.accent, fontSize = 11.sp, modifier = Modifier.clickable { focus.clearFocus() })
    }
}

@Composable
private fun SlateLabel(label: String) =
    FitText(label, 10.5.sp, Modifier.fillMaxWidth(), color = Color(0xFF9A9A9A), min = 7.5.sp, weight = FontWeight.SemiBold, align = TextAlign.Start, spacing = 1.2.sp)

@Composable
private fun SlateText(st: AppState, key: String, label: String, big: Boolean) {
    val (c, p) = key.split('.').map(String::toInt)
    val e = remember { SlateEdit() }
    Column {
        SlateLabel(label)
        SlateField(e, st.bridge.text(c, p) ?: "", if (big) 30.sp else 18.sp) { st.bridge.set(c, p, Str(it)) }
    }
}

@Composable
private fun SlateNumber(st: AppState, key: String, label: String) {
    val b = st.bridge
    val (c, p) = key.split('.').map(String::toInt)
    val f = PARAM_BY_KEY[key]!!.fields[0]
    val range = (f.min ?: 0.0).toInt()..(f.max ?: 999.0).toInt()
    val v = b.num(c, p)?.toInt()
    val e = remember { SlateEdit() }
    fun step(d: Int) {                                                // «+» і «−» рахують від того, що видно в полі, — навіть якщо його ще пишуть
        val n = (((if (e.on) e.v.text.toIntOrNull() else null) ?: v ?: 0) + d).coerceIn(range)
        if (e.on) e.put(n.toString())
        if (n != v) b.setField(c, p, 0, n.toDouble())
    }
    Column {
        SlateLabel(label)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SlateField(e, v?.toString() ?: "", if ((if (e.on) e.v.text else v.toString()).length > 2) 24.sp else 30.sp, Modifier.weight(1f), range.last.toString().length) { t ->
                val n = t.toIntOrNull()
                if (n != null && n in range) { if (n != v) b.setField(c, p, 0, n.toDouble()) } else if (n != null) st.say(s("sl_range", range.first, range.last), true)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RepeatButton(icon = "plus", modifier = Modifier.width(40.dp), height = 30.dp) { step(1) }
                RepeatButton(icon = "minus", modifier = Modifier.width(40.dp), height = 30.dp) { step(-1) }
            }
        }
    }
}

@Composable
private fun SlateChips(st: AppState, label: String, cat: Int, param: Int, i: Int, opts: List<Pair<Int, String>>) = Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
    val cur = st.bridge.num(cat, param, i)?.toInt()
    Text(label.uppercase(), color = Color(0xFF9A9A9A), fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, maxLines = 1)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((v, l) in opts) Text(l, color = if (v == cur) Color.Black else Color(0xFFCFCFCF), fontWeight = FontWeight.Bold, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(if (v == cur) Color(0xFFEDEDED) else Color(0xFF222222)).clickable { st.bridge.setField(cat, param, i, v.toDouble()) }.padding(horizontal = 10.dp, vertical = 5.dp))
    }
}
