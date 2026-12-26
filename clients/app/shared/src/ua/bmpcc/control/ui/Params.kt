@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
// Редактор параметра протоколу (для «шухляд» режимів і експертного пошуку в «Пристрої»).
// «Не підтримується» — камера параметр не повідомляє (керування сховане, «Усі команди» відкриває);
// «інша форма» — те саме значення камера повідомляє в іншому вигляді (кут/витримка тощо).
package ua.bmpcc.control.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.bmpcc.control.core.ALT_FORMS
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.CODEC_VARIANTS
import ua.bmpcc.control.core.F
import ua.bmpcc.control.core.Group
import ua.bmpcc.control.core.K
import ua.bmpcc.control.core.Nums
import ua.bmpcc.control.core.P
import ua.bmpcc.control.core.PARAM_BY_KEY
import ua.bmpcc.control.core.SECTIONS
import ua.bmpcc.control.core.Str
import ua.bmpcc.control.core.avFromFnumber
import ua.bmpcc.control.core.bcdToString
import ua.bmpcc.control.core.fieldFromUi
import ua.bmpcc.control.core.fieldToUi
import ua.bmpcc.control.core.fnumberFromAV
import ua.bmpcc.control.core.toBcd
import ua.bmpcc.control.core.fieldFor
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.roundToInt

private fun altKnown(b: Bridge, p: P): List<P> {
    val g = ALT_FORMS.firstOrNull { p.key in it } ?: return emptyList()
    return g.filter { it != p.key && b.decoded.containsKey(it) }.mapNotNull { PARAM_BY_KEY[it] }
}

/** Параметри, які видно в ефірі (перевірено на HDMI живої камери 23.12.2026): напис-попередження просто під назвою. */
private val ON_AIR = mapOf("4.4" to "onair_note", "4.6" to "onair_note", "3.0" to "onair_note", "4.1" to "onair_tools")
/** Звук, написи на виходах, екран, лампочки, колір: Pocket 4K команди приймає, але мовчить, що в неї стоїть (перевірено 23.12.2026).
 *  Керування цими параметрами показуємо завжди; ховаємо лише те, чого в камері, найімовірніше, немає (ND-фільтр тощо). */
private val SILENT = setOf(2, 3, 4, 5, 8)

/** Редактор одного параметра протоколу: назва, «?», позначки, відповідне керування. */
@Composable
fun ParamEditor(st: AppState, p: P) {
    val b = st.bridge
    val known = b.known(p.cat, p.param) || b.assumed(p.cat, p.param)
    val alts = if (known || p.action) emptyList() else altKnown(b, p)
    val untold = !p.action && !known && alts.isEmpty()
    val silent = untold && p.cat in SILENT
    val na = untold && !silent
    var help by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrow = maxWidth < 420.dp                       // телефон: позначки — під назвою, а не замість неї
            val tags = @Composable {
                if (known && b.stale(p.cat, p.param)) Tag(s("stale"), Pal.amber)
                if (na) Tag(s("not_sup"), Pal.amber)
                if (alts.isNotEmpty()) Tag(s("alt_form"))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(tr(p.name), color = if (na) Pal.faint else Pal.text, fontSize = 14.5.sp)
                    if (narrow) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { tags() }
                }
                if (!narrow) tags()
                if (st.adv) Text(p.key, color = Pal.faint, fontSize = 11.sp)
                Text("?", color = if (help) Pal.accent else Pal.dim, fontSize = 13.sp, modifier = Modifier.size(24.dp).clip(CircleShape).background(Pal.panel3).clickable { help = !help }.padding(top = 2.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        if (help) {
            Text(tr(p.d), color = Pal.dim, fontSize = 13.sp)
            if (untold) Text(s(if (silent) "silent_note" else "unsupported"), color = if (silent) Pal.dim else Pal.amber, fontSize = 12.5.sp)
            if (alts.isNotEmpty()) Text(s("alt_note", alts.joinToString(", ") { tr(it.name) }), color = Pal.dim, fontSize = 12.5.sp)
        }
        ON_AIR[p.key]?.let { Text(s(it), color = Pal.amber, fontSize = 12.5.sp) }
        if (na && !st.adv) return@Column
        when {
            p.action -> PillButton(s("run"), color = if (p.danger) androidx.compose.ui.graphics.Color(0xFF3A1418) else null) {
                if (p.danger) st.dialog = {
                    AppDialog(st, tr(p.name), buttons = { androidx.compose.material3.TextButton({ st.dialog = null; b.trigger(p.cat, p.param); st.say(s("sent")) }) { Text(s("run")) } }) {
                        Text(s("confirm", tr(p.name)))
                    }
                } else { b.trigger(p.cat, p.param); st.say(s("sent")) }
            }
            p.readonly -> {
                val v = b.vals(p.cat, p.param)
                p.fields.forEachIndexed { i, f ->
                    val txt = when (v) { is Str -> if (i == 0) v.s else ""; is Nums -> v[i]?.let { fmt(it, null) } ?: "—"; null -> "—" }
                    LabeledRow(tr(f.name)) { Text(txt.ifEmpty { "—" }) }
                }
            }
            p.special == "codec" -> {
                LabeledRow(s("codec")) { EnumCtl(st, p, 0) }
                LabeledRow(s("quality")) { Choice(CODEC_VARIANTS[(b.num(10, 0) ?: 3.0).toInt()].orEmpty().map { it.first to tr(it.second) }, b.num(10, 0, 1)?.toInt(), "—") { b.setField(10, 0, 1, it.toDouble()) } }
            }
            else -> {
                val vis = p.fields.withIndex().filter { !it.value.hidden }
                for ((i, f0) in vis) {
                    val f = b.fieldFor(p, i).first                  // межі моделі камери поверх меж протоколу
                    if (vis.size > 1) LabeledRow(tr(f0.name)) { FieldCtl(st, p, i, f) } else FieldCtl(st, p, i, f)
                }
                Special(st, p)
            }
        }
    }
}

private fun fmt(v: Double, dec: Int?): String = if (dec != null) "%.${dec}f".format(v) else if (v == v.toLong().toDouble()) v.toLong().toString() else "%.2f".format(v)

@Composable
private fun FieldCtl(st: AppState, p: P, i: Int, f: F) {
    when (f.k) {
        K.RANGE -> RangeCtl(st, p, i, f)
        K.ENUM -> EnumCtl(st, p, i)
        K.BOOL -> Switch((st.bridge.num(p.cat, p.param, i) ?: 0.0) != 0.0, { st.bridge.setField(p.cat, p.param, i, if (it) 1.0 else 0.0) })
        K.FLAGS -> {
            val mask = st.bridge.num(p.cat, p.param, i)?.toInt() ?: 0
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((bit, l) in f.bits) PillButton(tr(l), active = mask and (1 shl bit) != 0) { st.bridge.setField(p.cat, p.param, i, (mask xor (1 shl bit)).toDouble()) }
            }
        }
        K.INT -> IntCtl(st, p, i, f)
        K.TEXT -> TextCtl(st, p, f)
    }
}

@Composable
private fun RangeCtl(st: AppState, p: P, i: Int, f: F) {
    val b = st.bridge
    val raw = b.num(p.cat, p.param, i)
    val min = (f.min ?: 0.0).toFloat(); val max = (f.max ?: 1.0).toFloat()
    // повзунок — у одиницях поля (для f-числа — AV), підпис — як людям зручно
    val toUi = { r: Double -> if (f.fnumber) r else fieldToUi(f, r) }
    val fromUi = { u: Double -> if (f.fnumber) u else fieldFromUi(f, u) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val values = b.fieldFor(p, i).second                      // відомі щаблі (ND 0/2/4/6) — повзунок до найближчого
    fun snap(u: Double) = values?.minByOrNull { kotlin.math.abs(it - u) } ?: u
    val shown = drag ?: (raw?.let { toUi(it).toFloat() } ?: (f.def?.let { if (f.fnumber) avFromFnumber(it) else it }?.toFloat() ?: min))
    val label = raw?.let { if (f.fnumber) fnum(fnumberFromAV(it)) else fmt(fieldToUi(f, it), f.dec) + (f.unit?.let { u -> if (u == "°") u else " $u" } ?: "") } ?: "—"
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(shown.coerceIn(min, max), { v -> drag = v; b.setField(p.cat, p.param, i, fromUi(snap(v.toDouble()))) }, valueRange = min..max,
            onValueChangeFinished = { if (f.spring) b.setField(p.cat, p.param, i, 0.0); drag = null },
            colors = SliderDefaults.colors(thumbColor = Pal.accent, activeTrackColor = Pal.accent, inactiveTrackColor = Pal.panel3), modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        Text(label, color = if (raw == null) Pal.faint else Pal.text, modifier = Modifier.width(78.dp).clip(RoundedCornerShape(8.dp)).background(Pal.panel2).clickable {
            askNumber(st, tr(p.name), raw?.let { if (f.fnumber) "%.1f".format(fnumberFromAV(it)) else fmt(fieldToUi(f, it), f.dec) } ?: "") { x ->
                val r = if (f.fnumber) avFromFnumber(maxOf(0.5, x)) else fieldFromUi(f, snap(x))
                b.setField(p.cat, p.param, i, r.coerceIn(minOf(fromUi(min.toDouble()), fromUi(max.toDouble())), maxOf(fromUi(min.toDouble()), fromUi(max.toDouble()))))
            }
        }.padding(horizontal = 8.dp, vertical = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
private fun EnumCtl(st: AppState, p: P, i: Int) {
    val f = p.fields[i]
    val cur = st.bridge.num(p.cat, p.param, i)?.toInt()
    val opts = f.options.map { it.first to tr(it.second) }
    if (opts.size <= 4 && opts.sumOf { it.second.length } <= 30) Seg(opts, cur) { st.bridge.setField(p.cat, p.param, i, it.toDouble()) }
    else Choice(opts, cur, "— ${s("no_data")} —") { st.bridge.setField(p.cat, p.param, i, it.toDouble()) }
}

@Composable
private fun IntCtl(st: AppState, p: P, i: Int, f: F) {
    val b = st.bridge
    val cur = b.num(p.cat, p.param, i)
    val min = f.min ?: 0.0; val max = f.max ?: 100.0; val step = f.step ?: 1.0
    val values = b.fieldFor(p, i).second                      // відомий перелік (ISO, підсилення, частоти) — крок по ньому
    val send = { x: Double -> b.setField(p.cat, p.param, i, x.roundToInt().toDouble().coerceIn(min, max)) }
    fun stepBy(dir: Int) { val c = b.num(p.cat, p.param, i) ?: return; if (values != null) stepIn(values, c, dir)?.let { b.setField(p.cat, p.param, i, it) } else send(c + dir * step) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (values != null || max - min <= 1500) RepeatButton(icon = "minus", enabled = cur != null, modifier = Modifier.width(48.dp), height = 40.dp) { stepBy(-1) }
        Text(cur?.let { fmt(it, null) + (f.unit?.let { u -> " $u" } ?: "") } ?: "—", color = if (cur == null) Pal.faint else Pal.text,
            modifier = Modifier.width(110.dp).clip(RoundedCornerShape(8.dp)).background(Pal.panel2).clickable {
                askNumber(st, tr(p.name), cur?.let { fmt(it, null) } ?: "") { send(it) }
            }.padding(horizontal = 10.dp, vertical = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (values != null || max - min <= 1500) RepeatButton(icon = "plus", enabled = cur != null, modifier = Modifier.width(48.dp), height = 40.dp) { stepBy(1) }
    }
}

@Composable
private fun TextCtl(st: AppState, p: P, f: F) {
    val cur = st.bridge.text(p.cat, p.param) ?: ""
    var txt by remember(cur) { mutableStateOf(cur) }
    OutlinedTextField(txt, { if (it.length <= (f.max ?: 32.0).toInt()) txt = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { st.bridge.set(p.cat, p.param, Str(txt)) }),
        trailingIcon = { if (txt != cur) Text("✓", color = Pal.accent, modifier = Modifier.clickable { st.bridge.set(p.cat, p.param, Str(txt)) }.padding(8.dp)) })
}

@Composable
private fun Special(st: AppState, p: P) {
    val b = st.bridge
    when (p.special) {
        "rtc" -> {
            (b.vals(7, 0) as? Nums)?.let { v -> Text("UTC: " + bcdToString((v[0] ?: 0.0).toLong()) + " · " + "%08x".format((v[1] ?: 0.0).toLong()).replace(Regex("(\\d{4})(\\d\\d)(\\d\\d)"), "$1-$2-$3"), color = Pal.dim) }
            PillButton(s("sync_clock")) {
                val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
                fun z(n: Int, w: Int = 2) = n.toString().padStart(w, '0')
                b.set(7, 0, toBcd(z(c.get(Calendar.HOUR_OF_DAY)) + z(c.get(Calendar.MINUTE)) + z(c.get(Calendar.SECOND)) + "00").toDouble(),
                    toBcd(z(c.get(Calendar.YEAR), 4) + z(c.get(Calendar.MONTH) + 1) + z(c.get(Calendar.DAY_OF_MONTH))).toDouble())
                st.say(s("sent"))
            }
        }
        "timezone" -> PillButton(s("tz_here")) { b.set(7, 2, (TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000).toDouble()); st.say(s("sent")) }
        "location" -> {
            var lat by remember { mutableStateOf("") }; var lon by remember { mutableStateOf("") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(lat, { lat = it }, placeholder = { Text(s("lat")) }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(lon, { lon = it }, placeholder = { Text(s("lon")) }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                PillButton(s("write")) {
                    val a = lat.replace(',', '.').toDoubleOrNull(); val o = lon.replace(',', '.').toDoubleOrNull()
                    if (a == null || o == null || kotlin.math.abs(a) > 90 || kotlin.math.abs(o) > 180) st.say("−90…90 / −180…180", true)
                    else { b.setBytes(7, 3, ua.bmpcc.control.core.Ty.I64, java.nio.ByteBuffer.allocate(16).order(java.nio.ByteOrder.LITTLE_ENDIAN).putLong(encodeCoord(a, true)).putLong(encodeCoord(o, false)).array()); st.say(s("sent")) }
                }
            }
        }
    }
}

// Координати 7.3: BCD «s0DDdddddddddddd» (широта) і «sDDDdddddddddddd» (довгота) — значення як ціле 64 біти
private fun encodeCoord(deg: Double, isLat: Boolean): Long {
    val neg = deg < 0
    val a = kotlin.math.abs(deg)
    val whole = a.toLong()
    val frac = Math.round((a - whole) * 1e12)
    val sign = if (isLat) (if (neg) 1 else 0) else (if (neg) 0 else 1)
    val hex = sign.toString() + (if (isLat) "0" else "") + whole.toString().padStart(if (isLat) 2 else 3, '0') + frac.toString().padStart(12, '0')
    return java.lang.Long.parseUnsignedLong(hex, 16)
}
