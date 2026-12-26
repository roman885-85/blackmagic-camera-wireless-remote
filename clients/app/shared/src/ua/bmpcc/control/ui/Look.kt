// Режим «Картинка»: вигляд зображення — колірні круги Lift/Gamma/Gain/Offset (тягнете точку в колі — зсув кольору,
// повзунок — яскравість), контраст, насиченість, відтінок, діапазон, LUT, різкість. Ті самі регулятори в стислому вигляді —
// блоки «Картинка» на вкладці «Зйомка» (ColorWheelsBlock, ToneBlock).
package ua.bmpcc.control.ui

import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.bmpcc.control.core.Nums
import ua.bmpcc.control.core.PARAM_BY_KEY
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private val ANG = listOf(90.0, 210.0, 330.0).map { Math.toRadians(it) }      // напрямки R, G, B на колі (R — угорі)

private val WHEELS = listOf("8.0", "8.1", "8.2", "8.3")
private val TONE = listOf("8.4" to 0, "8.4" to 1, "8.6" to 0, "8.6" to 1, "8.5" to 0)

private fun blind(st: AppState) = WHEELS.none { val (c, p) = it.split('.').map(String::toInt); st.bridge.known(c, p) }
// Камера не повідомляє корекцію, але ми пам’ятаємо, що задавали (Bridge.assumed): тоді повзунки — не «типові», а останні задані.
private fun assumedAny(st: AppState) = (WHEELS + listOf("8.4", "8.5", "8.6")).any { val (c, p) = it.split('.').map(String::toInt); st.bridge.assumed(c, p) }
internal fun blindNote(st: AppState): String? = if (!blind(st)) null else if (assumedAny(st)) s("look_assumed") else s("look_blind")

private fun askReset(st: AppState) {
    st.dialog = { AppDialog(st, s("look_reset"), buttons = { TextButton({ st.dialog = null; st.bridge.trigger(8, 7); st.say(s("sent")) }) { Text(s("run")) } }) { Text(s("confirm", s("look_reset"))) } }
}

private fun hueColor(screenDeg: Double): Color {
    val th = Math.toRadians(-screenDeg)
    fun ch(a: Double) = (0.5 + 0.5 * cos(th - a)).toFloat()
    return Color(ch(ANG[0]), ch(ANG[1]), ch(ANG[2]))
}

@Composable
fun LookScreen(st: AppState) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 900.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(if (wide) 18.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            blindNote(st)?.let { Text(it, color = Pal.amber, fontSize = 12.5.sp, lineHeight = 17.sp) }
            Panel(s("look_simple")) { SimpleLook(st, compact = false) }
            Panel(s("look_base")) {
                LabeledRow(s("dr")) { EnumQuick(st, "1.7") }
                About("1.7")
                LabeledRow(s("lut")) { EnumQuick(st, "1.15") }
                About("1.15")
            }
            Text(s("look_wheels_note"), color = Pal.dim, fontSize = 12.5.sp, lineHeight = 17.sp)
            val cols = if (wide) 4 else 2
            for (row in WHEELS.chunked(cols)) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                for (key in row) ColorWheel(st, key, Modifier.weight(1f))
            }
            Panel(s("look_tone")) {
                for ((key, i) in TONE) ToneSlider(st, key, i)
                Row { Spacer(Modifier.weight(1f)); PillButton(s("look_reset"), color = Color(0xFF3A1418)) { askReset(st) } }
            }
        }
    }
}

/** Пояснення параметра з таблиці протоколу — рядком під ним. */
@Composable
private fun About(key: String) { PARAM_BY_KEY[key]?.let { Text(tr(it.d), color = Pal.faint, fontSize = 12.sp, lineHeight = 16.sp) } }

/** Блок «Картинка: круги» на «Зйомці»: чотири колірні круги — в ряд у широкому блоці, 2×2 у вищому. */
@Composable
fun ColorWheelsBlock(st: AppState, size: DpSize) {
    val cols = if (size.width > size.height * 1.55f) 4 else 2
    Column(Modifier.fillMaxSize().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        blindNote(st)?.let { Text(it, color = Pal.amber, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        for (row in WHEELS.chunked(cols)) Row(Modifier.weight(1f).fillMaxWidth()) {
            for (key in row) ColorWheel(st, key, Modifier.weight(1f).fillMaxHeight(), compact = true)
        }
    }
}

/** Блок «Картинка: тон і LUT» на «Зйомці»: діапазон, різкість, LUT, контраст, насиченість, відтінок, скидання. */
@Composable
fun ToneBlock(st: AppState) {
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.SpaceEvenly) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((key, label) in listOf("1.7" to s("dr"), "1.8" to s("simple_sharp"), "1.15" to s("lut"))) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val p = PARAM_BY_KEY[key]
                FitText(label, 11.sp, Modifier.fillMaxWidth().hint(p?.let { tr(it.d) }), color = Pal.dim, min = 8.sp, align = TextAlign.Start)
                if (p != null) Choice(p.fields[0].options.map { it.first to tr(it.second) }, st.bridge.num(p.cat, p.param)?.toInt(), "—") { st.bridge.setField(p.cat, p.param, 0, it.toDouble()) }
            }
        }
        for ((key, i) in TONE) ToneSlider(st, key, i, compact = true)
        Row { PillButton(s("look_reset"), color = Color(0xFF3A1418)) { askReset(st) } }
    }
}

@Composable
private fun EnumQuick(st: AppState, key: String) {
    val p = PARAM_BY_KEY[key] ?: return
    val opts = p.fields[0].options.map { it.first to tr(it.second) }
    val cur = st.bridge.num(p.cat, p.param)?.toInt()
    if (opts.size <= 4 && opts.sumOf { it.second.length } <= 34) Seg(opts, cur) { st.bridge.setField(p.cat, p.param, 0, it.toDouble()) }
    else Choice(opts, cur, "— ${s("no_data")} —") { st.bridge.setField(p.cat, p.param, 0, it.toDouble()) }
}

@Composable
private fun ToneSlider(st: AppState, key: String, i: Int, compact: Boolean = false) {
    val b = st.bridge
    val p = PARAM_BY_KEY[key] ?: return
    val f = p.fields[i]
    val v = b.num(p.cat, p.param, i)
    val font = if (compact) 11.5.sp else 13.sp
    Row(if (compact) Modifier.height(26.dp) else Modifier, verticalAlignment = Alignment.CenterVertically) {
        FitText(tr(f.name), font, Modifier.width(if (compact) 110.dp else 150.dp).padding(end = 4.dp).hint(tr(p.d)), color = Pal.dim, min = 9.sp, lines = if (compact) 1 else 2, align = TextAlign.Start)
        Slider((v ?: f.def ?: 0.0).toFloat(), { b.setField(p.cat, p.param, i, it.toDouble()) }, valueRange = (f.min ?: 0.0).toFloat()..(f.max ?: 1.0).toFloat(),
            modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = Pal.amber, activeTrackColor = Pal.amber, inactiveTrackColor = Pal.panel3))
        // натиснути на число — повернути типове
        Text(v?.let { dec(it, 2) } ?: "—", color = if (b.assumed(p.cat, p.param)) Pal.dim else Pal.text, fontSize = font, textAlign = TextAlign.End,
            modifier = Modifier.width(if (compact) 42.dp else 52.dp).hint(s("value_reset_h")).clickable(enabled = v != null && v != f.def) { b.setField(p.cat, p.param, i, f.def ?: 0.0) })
    }
}

@Composable
private fun ColorWheel(st: AppState, key: String, modifier: Modifier, compact: Boolean = false) {
    val b = st.bridge
    val p = PARAM_BY_KEY[key] ?: return
    val def = p.fields[0].def ?: 0.0
    val scale = 0.5
    val v = (b.vals(p.cat, p.param) as? Nums)?.v
    val o = listOf(0, 1, 2).map { ((v?.getOrNull(it) ?: def) - def) }
    val x = (2.0 / 3) * o.indices.sumOf { o[it] * cos(ANG[it]) } / scale
    val y = (2.0 / 3) * o.indices.sumOf { o[it] * sin(ANG[it]) } / scale
    val luma = v?.getOrNull(3) ?: p.fields[3].def ?: def
    fun send(nx: Double, ny: Double, l: Double) {
        var m = hypot(nx, ny); val th = Math.atan2(ny, nx)
        if (m > 1) m = 1.0
        val rgb = ANG.map { def + m * scale * cos(th - it) }
        b.set(p.cat, p.param, rgb[0], rgb[1], rgb[2], l)
    }
    val title: @Composable () -> Unit = {
        FitText(tr(p.name), if (compact) 11.5.sp else 14.sp, Modifier.fillMaxWidth().hint(tr(p.d) + " " + s("wheel_h")), color = Pal.text, min = 8.sp, weight = FontWeight.SemiBold)
    }
    val circle: @Composable (Modifier) -> Unit = { m ->
        Box(m
            .pointerInput(key) { detectTapGestures(onDoubleTap = { send(0.0, 0.0, p.fields[3].def ?: def) }) }
            .pointerInput(key, luma) {
                detectDragGestures { ch, _ ->
                    ch.consume()
                    val r = size.width / 2f * 0.86f
                    send(((ch.position.x - size.width / 2) / r).toDouble(), (-(ch.position.y - size.height / 2) / r).toDouble(), luma)
                }
            }) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2 * 0.86f
                val sweep = Brush.sweepGradient((0..12).map { hueColor(it * 30.0) }, center)
                // стислий круг маленький: кільце рахуємо від його розміру, щоб не вилазило за межі
                if (compact) drawCircle(sweep, size.minDimension / 2 * 0.95f, style = Stroke(size.minDimension * 0.045f))
                else drawCircle(sweep, r + 10 * density, style = Stroke(8f * density))
                drawCircle(Brush.radialGradient(listOf(Color(0xFF2A2F37), Color(0xFF12161B)), center, r), r)
                drawLine(Pal.line, Offset(center.x - r, center.y), Offset(center.x + r, center.y), density)
                drawLine(Pal.line, Offset(center.x, center.y - r), Offset(center.x, center.y + r), density)
                val px = center.x + (x.coerceIn(-1.0, 1.0) * r).toFloat()
                val py = center.y - (y.coerceIn(-1.0, 1.0) * r).toFloat()
                val dot = if (compact) size.minDimension * 0.055f else 9f * density
                drawCircle(Color.White, dot, Offset(px, py)); drawCircle(Color.Black, dot, Offset(px, py), style = Stroke(2f * density))
            }
        }
    }
    val brightness: @Composable (Modifier) -> Unit = { m ->
        Row(m, verticalAlignment = Alignment.CenterVertically) {
            Ico("system", Pal.dim, if (compact) 14.dp else 18.dp, Modifier.hint(s("wheel_luma_h")))
            Slider(luma.toFloat(), { send(x, y, it.toDouble()) }, valueRange = (p.fields[3].min ?: 0.0).toFloat()..(p.fields[3].max ?: 1.0).toFloat(), modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = Pal.text, activeTrackColor = Pal.dim, inactiveTrackColor = Pal.panel3))
        }
    }
    if (compact) Column(modifier.padding(horizontal = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        title()
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 2.dp), contentAlignment = Alignment.Center) { circle(Modifier.aspectRatio(1f, matchHeightConstraintsFirst = true)) }
        brightness(Modifier.height(24.dp))
    } else Column(modifier.clip(RoundedCornerShape(16.dp)).background(Pal.panel).border(1.dp, Pal.line, RoundedCornerShape(16.dp)).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        title()
        Spacer(Modifier.height(8.dp))
        circle(Modifier.fillMaxWidth().aspectRatio(1f))
        brightness(Modifier)
        Text(listOf("R", "G", "B").mapIndexed { i, c -> "$c ${dec(v?.getOrNull(i) ?: def, 2)}" }.joinToString("  "), fontSize = 11.sp, color = Pal.faint, modifier = Modifier.hint(s("wheel_rgb_h")))
    }
}
