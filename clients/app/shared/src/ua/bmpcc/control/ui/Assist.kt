// Підказки операторові поверх картинки: зебра, підсвічування різкого (фокус-асист), псевдоколір.
// До 23.12.2026 ці кнопки вмикали інструменти самої камери (4.1) «на всіх виходах» — і вони йшли в HDMI, тобто в ефір.
// Тепер на комп’ютері програма малює свої, лише у власному вікні, — ні в ефір, ні на пульт, ні в запис вони не потрапляють;
// інструменти камери вмикаються окремо й лише на її екрані (вікно «Екран»). Телефон до кадру не дістається — там кнопки
// одразу керують екраном камери.
package ua.bmpcc.control.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.Nums
import ua.bmpcc.control.core.PARAM_BY_KEY
import ua.bmpcc.control.core.Ty
import ua.bmpcc.control.core.encodePacket

/** Що намалювати поверх картинки: [from] — зебра від такої яскравості, %; [sense] 1…3 — чутливість підсвічування різкого; [tint] — його колір. */
data class Assist(val zebra: Boolean = false, val focus: Boolean = false, val falseColor: Boolean = false, val from: Int = 95, val sense: Int = 2, val tint: Int = 0) {
    val any: Boolean get() = zebra || focus || falseColor
    fun has(tool: Int) = when (tool) { 0 -> zebra; 1 -> focus; else -> falseColor }
    fun toggled(tool: Int) = when (tool) { 0 -> copy(zebra = !zebra); 1 -> copy(focus = !focus); else -> copy(falseColor = !falseColor) }
    // псевдоколір після перезапуску вимкнений: замальована картинка злякала б
    fun save() = "${if (zebra) 1 else 0};${if (focus) 1 else 0};$from;$sense;$tint"
    companion object {
        fun load(s: String?): Assist {
            val p = s?.split(';')?.mapNotNull { it.toIntOrNull() } ?: return Assist()
            return if (p.size < 5) Assist() else Assist(p[0] == 1, p[1] == 1, false, p[2].coerceIn(50, 100), p[3].coerceIn(1, 3), p[4].coerceIn(0, TINTS.size - 1))
        }
    }
}

/** Псевдоколір: смуга яскравості (частка білого) → колір; усе між смугами — сіре. Розкладка звична операторам (Blackmagic, ARRI):
 *  зелений — середнє сіре й темна шкіра, рожевий — світла шкіра, жовтий — ось-ось пересвіт, червоний — пересвіт. */
class FalseBand(val from: Float, val to: Float, val color: Color, val key: String)
val FALSE_BANDS = listOf(
    FalseBand(-1f, 0.025f, Color(0xFF7A2BD6), "fc_black"), FalseBand(0.025f, 0.08f, Color(0xFF2458F0), "fc_dark"), FalseBand(0.38f, 0.44f, Color(0xFF38B24D), "fc_mid"),
    FalseBand(0.52f, 0.60f, Color(0xFFF58CB6), "fc_skin"), FalseBand(0.94f, 0.985f, Color(0xFFF6E11C), "fc_near"), FalseBand(0.985f, 9f, Color(0xFFEE2020), "fc_over"))

val TINTS = listOf(Color(0xFFFF2A2A), Color(0xFF29E03C), Color(0xFF3FA0FF), Color.White)
private val TINT_KEYS = listOf("as_red", "as_green", "as_blue", "as_white")
/** Зебра: від якої яскравості її малювати, %. */
val ZEBRA_FROM = listOf(70, 80, 90, 95, 100)

private val TOOLS = listOf("zebra" to "zebra", "peak" to "fa", "palette" to "fc")
private val TOOL_HINTS = listOf("as_zebra_h", "as_focus_h", "as_fc_h")

// ---------------------------------------------------------------------------------------------------------------------
// Інструменти на екрані самої камери (4.1). Друге число пакета — не «де показувати», а «на яких виходах змінити» (перевірено на
// живій камері 23.12.2026): щоб не пустити їх у HDMI, вмикаємо лише на екрані камери, а решту виходів перед цим очищаємо.
private const val LCD = 1
private const val EVERYWHERE = 31

/** Що ввімкнено на екрані камери останньою командою (сама камера цього не повідомляє). */
internal fun Bridge.lcdTools(): Int { val v = vals(4, 1) as? Nums ?: return 0; return if ((v[1] ?: 0.0).toInt() and LCD != 0) (v[0] ?: 0.0).toInt() else 0 }

internal fun setLcdTools(st: AppState, mask: Int) = st.run({
    val b = st.bridge
    if (mask != 0) {      // окремим пакетом і з паузою: два пакети одного параметра в черзі склеїлися б в один
        val off = EVERYWHERE - LCD
        b.sendRaw(encodePacket(4, 1, Ty.I16, 0, byteArrayOf(0, 0, off.toByte(), 0)))
        delay(350)
    }
    b.set(4, 1, mask.toDouble(), (if (mask == 0) EVERYWHERE else LCD).toDouble())
})

// ---------------------------------------------------------------------------------------------------------------------
@Composable
private fun RowScope.ToolButton(icon: String, label: String, hint: String, on: Boolean, onClick: () -> Unit) =
    Column(Modifier.weight(1f).hint(hint).clip(RoundedCornerShape(14.dp)).background(if (on) Pal.accent else Pal.panel).border(1.dp, if (on) Pal.accent else Pal.line, RoundedCornerShape(14.dp))
        .clickable(onClick = onClick).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Ico(icon, if (on) Color(0xFF00201D) else Pal.text)
        FitText(label, 11.5.sp, Modifier.padding(horizontal = 2.dp), color = if (on) Color(0xFF00201D) else Pal.dim, min = 7.sp)
    }

/** Три підказки й вікно «Екран». На комп’ютері — у вікні програми, на телефоні — на екрані камери. */
@Composable
internal fun ToolToggles(st: AppState) {
    val v = st.video
    val own = VideoHost.backend?.canAssist == true
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((i, t) in TOOLS.withIndex()) {
            val lcd = if (own) 0 else st.bridge.lcdTools()
            val on = if (own) v.assist.has(i) else lcd and (1 shl i) != 0
            ToolButton(t.first, s(t.second), s(TOOL_HINTS[i]) + "\n" + s(if (own) "as_where_win" else "as_where_cam"), on) {
                if (own) { v.changeAssist(v.assist.toggled(i)); if (v.session?.assists != true && !on) st.say(s("as_nopic")) } else setLcdTools(st, lcd xor (1 shl i))
            }
        }
        ToolButton("frame", s("screen"), s("as_screen_h"), false) { st.dialog = { ScreenToolsDialog(st) } }
    }
}

/** Вікно «Екран»: підказки у вікні програми, на екрані камери й те, що побачать усі (кольорові смуги). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScreenToolsDialog(st: AppState) = AppDialog(st, s("screen_tools")) {
    val v = st.video; val b = st.bridge
    if (VideoHost.backend?.canAssist == true) {
        val a = v.assist
        Head2(s("as_win"), s("as_where_win"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((i, t) in TOOLS.withIndex()) PillButton(s(t.second), active = a.has(i), modifier = Modifier.hint(s(TOOL_HINTS[i]))) { v.changeAssist(a.toggled(i)) }
        }
        LabeledRow(s("as_from")) { Seg(ZEBRA_FROM.map { it to "$it %" }, a.from) { v.changeAssist(a.copy(from = it, zebra = true)) } }
        Text(s("as_from_note"), color = Pal.faint, fontSize = 12.sp)
        LabeledRow(s("as_sense")) { Seg((1..3).map { it to s("as_s$it") }, a.sense) { v.changeAssist(a.copy(sense = it, focus = true)) } }
        LabeledRow(s("as_tint")) { Seg(TINT_KEYS.indices.map { it to s(TINT_KEYS[it]) }, a.tint) { v.changeAssist(a.copy(tint = it, focus = true)) } }
        LabeledRow(s("as_fc_scale")) { FalseLegend(12) }
    }
    Head2(s("as_cam"), s("as_cam_note"))
    val lcd = b.lcdTools()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((i, t) in TOOLS.withIndex()) PillButton(s(t.second), active = lcd and (1 shl i) != 0, modifier = Modifier.hint(s(TOOL_HINTS[i]))) { setLcdTools(st, lcd xor (1 shl i)) }
    }
    for (k in listOf("4.2", "4.3", "4.5", "3.3", "4.0", "1.15", "4.7", "5.0")) PARAM_BY_KEY[k]?.let { ParamEditor(st, it) }
    Head2(s("as_air"), s("as_bars_note"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PillButton(s("as_bars"), color = Color(0xFF3A1418)) {
            st.dialog = { AppDialog(st, s("as_bars_t"), buttons = { TextButton({ st.dialog = null; b.set(4, 4, 10.0); st.say(s("sent")) }) { Text(s("as_bars_go")) } }) { Text(s("as_bars_q")) } }
        }
        PillButton(s("as_bars_off")) { b.set(4, 4, 0.0); st.say(s("sent")) }
    }
}

@Composable
private fun Head2(title: String, note: String) = Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(title, color = Pal.accent, fontSize = 14.sp)
    Text(note, color = Pal.dim, fontSize = 12.5.sp)
}

/** Що означає який колір. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FalseLegend(size: Int) = FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
    for (f in FALSE_BANDS) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(size.dp).clip(RoundedCornerShape(3.dp)).background(f.color)); Text(s(f.key), color = Pal.text, fontSize = 11.5.sp, maxLines = 1)
    }
}

/** Увімкнені підказки — словами в куті картинки: що означає побачене й чим це підкрутити. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssistChips(v: VideoCtl) {
    val a = v.assist
    if (a.falseColor) VideoChip { FalseLegend(11) }
    if (a.zebra || a.focus) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (a.zebra) VideoChip {
            Ico("zebra", Pal.text, 14.dp); Text(s("as_zebra_chip", a.from), color = Pal.text, fontSize = 11.5.sp, maxLines = 1, modifier = Modifier.hint(s("as_zebra_h") + "\n" + s("as_where_win")))
            Step("−", ZEBRA_FROM.lastOrNull { it < a.from }) { v.changeAssist(a.copy(from = it)) }; Step("+", ZEBRA_FROM.firstOrNull { it > a.from }) { v.changeAssist(a.copy(from = it)) }
        }
        if (a.focus) VideoChip {
            Ico("peak", TINTS[a.tint], 14.dp); Text(s("as_focus_chip", s("as_s${a.sense}")), color = Pal.text, fontSize = 11.5.sp, maxLines = 1, modifier = Modifier.hint(s("as_focus_h") + "\n" + s("as_where_win")))
            Step("−", (a.sense - 1).takeIf { it >= 1 }) { v.changeAssist(a.copy(sense = it)) }; Step("+", (a.sense + 1).takeIf { it <= 3 }) { v.changeAssist(a.copy(sense = it)) }
        }
    }
}
@Composable
private fun Step(sign: String, to: Int?, pick: (Int) -> Unit) = Box(Modifier.size(20.dp).clip(CircleShape).background(if (to == null) Color.Transparent else Pal.panel3).clickable(enabled = to != null) { pick(to!!) }, contentAlignment = Alignment.Center) {
    Text(sign, color = if (to == null) Pal.faint else Pal.text, fontSize = 13.sp, lineHeight = 13.sp)
}
