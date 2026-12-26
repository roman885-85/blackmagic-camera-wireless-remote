// «Прості налаштування» (06.12.2026): шість регуляторів вигляду картинки в одній картці — колір (насиченість), яскравість,
// гама, контраст, чіткість і барвистість. Перші п’ять — звичайні параметри камери (ті самі, що в «Картинці»: 8.6, 8.3, 8.1,
// 8.4, 1.8), тут лише в простому вигляді: посередині — як у камери за замовчуванням, ±100 % — помірний, а не крайній зсув
// (крайні значення — на вкладці «Картинка» нижче). Барвистість у камери аналога не має: її додає програма (як шумодав) —
// підсилює слабкі кольори сильніше, ніж уже насичені. З 23.12.2026 діє однаково на вікно, NDI (ефір) і монітор пульта: раніше
// вона була лише у вікні, і картинка в програмі відрізнялася кольором від ефіру. У запис камери не йде.
package ua.bmpcc.control.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.bmpcc.control.core.PARAM_BY_KEY
import kotlin.math.roundToInt

/** Рядок картки: що показуємо, який параметр камери (категорія.параметр, поле), значення «0 %» і скільки це на ±100 %. */
private class SRow(val label: String, val cat: Int, val param: Int, val idx: Int, val def: Double, val scale: Double)

private val ROWS = listOf(
    SRow("simple_color", 8, 6, 1, 1.0, 1.0),        // насиченість 0…2 (у камери 1 — типово): ±100 % = повний діапазон
    SRow("simple_bright", 8, 3, 3, 0.0, 1.0),       // Offset, спільний для трьох кольорів: ±1 із можливих ±8 (±0,25 у темній залі ледь видно — заміряно 25.12.2026)
    SRow("simple_gamma", 8, 1, 3, 0.0, 0.6),        // Gamma, яскравість (Y): ±0,6 із можливих ±4
    SRow("simple_contrast", 8, 4, 1, 1.0, 1.0),     // контраст, сила 0…2 (опорну точку не чіпаємо)
)

private fun pct(st: AppState, r: SRow): Int? = st.bridge.num(r.cat, r.param, r.idx)?.let { ((it - r.def) / r.scale * 100).roundToInt() }
private fun send(st: AppState, r: SRow, p: Int) = st.bridge.setField(r.cat, r.param, r.idx, r.def + p.coerceIn(-100, 100) / 100.0 * r.scale)

/** Усі шість регуляторів. [compact] — у блоці «Зйомки» (щільно, без пояснення), інакше — на вкладці «Картинка». */
@Composable
fun SimpleLook(st: AppState, compact: Boolean) {
    val v = st.video
    val b = st.bridge
    BoxWithConstraints { val narrow = maxWidth < 440.dp                       // телефон: чіткість — одним рядком, пояснення — над кнопкою на всю ширину
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 4.dp)) {
        // на вкладці «Картинка» ця примітка одна на всю вкладку (LookScreen)
        if (compact) blindNote(st)?.let { Text(it, color = Pal.amber, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        for (r in ROWS) SimpleRow(s(r.label), s(r.label + "_h"), pct(st, r), b.assumed(r.cat, r.param), compact, { send(st, r, it) }, { send(st, r, 0) })
        SharpRow(st, compact, narrow)
        if (VideoHost.backend?.canGrade == true) SimpleRow(s("simple_vivid"), s("simple_vivid_h"), v.vibrance, false, compact, { v.changeVibrance(it) }, { v.changeVibrance(0) }, app = true)
        if (!compact && narrow) Text(s("simple_note"), color = Pal.faint, fontSize = 11.5.sp, lineHeight = 14.sp, modifier = Modifier.padding(top = 6.dp))
        Row(Modifier.padding(top = if (compact) 2.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (compact || !narrow) Text(s(if (compact) "simple_note_s" else "simple_note"), color = Pal.faint, fontSize = if (compact) 9.5.sp else 11.5.sp, lineHeight = if (compact) 11.sp else 14.sp,
                maxLines = if (compact) 2 else 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
            PillButton(s("simple_reset"), pad = 10.dp, color = Color(0xFF3A1418)) {
                for (r in ROWS) send(st, r, 0)
                v.changeVibrance(0)
            }
        }
    }
    }
}

@Composable
private fun SimpleRow(label: String, hint: String, pct: Int?, assumed: Boolean, compact: Boolean, onChange: (Int) -> Unit, onReset: () -> Unit, app: Boolean = false) {
    val font = if (compact) 11.5.sp else 13.sp
    Row(if (compact) Modifier.height(28.dp) else Modifier.heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(if (compact) 96.dp else 118.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FitText(label, font, Modifier.weight(1f, fill = false).hint(hint), color = Pal.dim, min = 9.sp, lines = if (compact) 1 else 2, align = TextAlign.Start)
            if (app) Ico("monitor", Pal.faint, if (compact) 12.dp else 14.dp)                  // робить програма, а не камера
        }
        Slider((pct ?: 0).coerceIn(-100, 100).toFloat(), { onChange(it.roundToInt()) }, valueRange = -100f..100f, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Pal.amber, activeTrackColor = Pal.panel3, inactiveTrackColor = Pal.panel3))     // шкала в обидва боки від середини: заливки «до повзунка» не робимо
        Text(pct?.let { (if (it > 0) "+" else "") + it } ?: "—", Modifier.width(if (compact) 40.dp else 46.dp).hint(s("value_reset_h")).clickable(enabled = pct != null && pct != 0) { onReset() },
            textAlign = TextAlign.End, color = if (assumed || pct == 0) Pal.dim else Pal.text, fontSize = font)
    }
}

/** Чіткість — рівень різкості камери (1.8): вимк., низька, середня, висока. */
@Composable
private fun SharpRow(st: AppState, compact: Boolean, narrow: Boolean) {
    val p = PARAM_BY_KEY["1.8"] ?: return
    val opts = p.fields[0].options.map { it.first to tr(it.second) }
    val cur = st.bridge.num(p.cat, p.param)?.toInt()
    fun pick(v: Int) = st.bridge.setField(p.cat, p.param, 0, v.toDouble())
    Row(if (compact) Modifier.height(30.dp) else Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        FitText(s("simple_sharp"), if (compact) 11.5.sp else 13.sp, Modifier.width(if (compact) 96.dp else 118.dp).padding(end = 4.dp).hint(tr(p.d)), color = Pal.dim, min = 9.sp, lines = if (compact) 1 else 2, align = TextAlign.Start)
        if (compact || narrow) Row(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0C0E12)).border(1.dp, Pal.line, RoundedCornerShape(8.dp)).padding(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((v, l) in opts) {
                val on = v == cur
                Box(Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).background(if (on) Pal.accent else Color.Transparent).clickable { pick(v) }.padding(horizontal = 2.dp, vertical = if (compact) 4.dp else 8.dp), contentAlignment = Alignment.Center) {
                    FitText(l, if (compact) 11.sp else 13.sp, color = if (on) Color(0xFF00201D) else Pal.dim, min = 8.sp)
                }
            }
        } else Box(Modifier.weight(1f)) { Seg(opts, cur) { pick(it) } }
    }
}

/** Блок «Прості налаштування» на «Зйомці». */
@Composable
fun SimpleBlock(st: AppState) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) { SimpleLook(st, compact = true) }
}

/**
 * Барвистість (vibrance) на процесорі (Windows; на Mac — відеокарта, native/mac/chain.h): колір кожного пікселя відсувається від сірого на (1 + k·(1 − насиченість)) —
 * слабкі кольори підсилюються сильно, насичені майже не змінюються (шкіра, небо не «вибухають»); мінус — навпаки, слабкі
 * кольори гаснуть першими. [level] −100…100 (0 — нічого не робимо). Кадр BGRA, rowBytes = ширина·4, правиться на місці.
 */
class Vibrance {
    private var kr = 77; private var kg = 150; private var kb = 29
    fun apply(px: ByteArray, width: Int, height: Int, rowBytes: Int, level: Int) {
        if (level == 0 || rowBytes != width * 4 || px.size < width * height * 4) return
        val k256 = (level.coerceIn(-100, 100) * 256) / 100
        if (height > 576) { kr = 54; kg = 183; kb = 19 } else { kr = 77; kg = 150; kb = 29 }       // яскравість: BT.709 / BT.601
        val parts = PAR
        if (parts <= 1 || height < 64) { run(px, 0, width * height * 4, k256); return }
        val rows = (height + parts - 1) / parts
        java.util.stream.IntStream.range(0, parts).parallel().forEach { k ->
            val from = k * rows * width * 4; val to = minOf(width * height * 4, (k + 1) * rows * width * 4)
            if (from < to) run(px, from, to, k256)
        }
    }

    private fun run(px: ByteArray, from: Int, to: Int, k256: Int) {
        var i = from
        while (i < to) {
            val b = px[i].toInt() and 255; val g = px[i + 1].toInt() and 255; val r = px[i + 2].toInt() and 255
            val mx = if (r > g) (if (r > b) r else b) else (if (g > b) g else b)
            val mn = if (r < g) (if (r < b) r else b) else (if (g < b) g else b)
            if (mx > mn) {
                val sat = ((mx - mn) * RECIP[mx]) shr 8              // 0…256 (ділення — таблицею: на кожному пікселі воно задороге)
                val gain = 256 + ((k256 * (256 - sat)) shr 8)        // 256 — без змін
                val y = (r * kr + g * kg + b * kb) shr 8
                var nr = y + ((r - y) * gain shr 8); var ng = y + ((g - y) * gain shr 8); var nb = y + ((b - y) * gain shr 8)
                if (nr < 0) nr = 0 else if (nr > 255) nr = 255
                if (ng < 0) ng = 0 else if (ng > 255) ng = 255
                if (nb < 0) nb = 0 else if (nb > 255) nb = 255
                px[i] = nb.toByte(); px[i + 1] = ng.toByte(); px[i + 2] = nr.toByte()
            }
            i += 4
        }
    }

    companion object {
        private val PAR = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
        private val RECIP = IntArray(256) { if (it == 0) 0 else 65536 / it }
    }
}
