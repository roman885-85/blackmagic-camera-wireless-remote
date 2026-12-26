// Панель «Рух за програмою» — з’являється лише на прохання (кнопка «Програма» в заголовку голови), джойстик лишається
// поруч (побажання: «программы не должны загромождать… настройки должны прятаться, когда они не нужны»). Порожній банк:
// початок руху запам’ятовано, щойно панель відкрили (побажання 23.12.2026: «не запоминает исходное положение»); далі —
// навів голову → «＋ Точка тут» → «▶ Пуск». Кожна точка має знімок: за ним програма й звіряє, чи голова справді там.
package ua.bmpcc.control.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val DARK = Color(0xFF0C0E12)
private val STOP = Color(0xFF3A1418)

/** Назва точки: перша — «Початок», єдина в банку — «Місце». */
internal fun pointName(i: Int, n: Int) = if (n == 1) s("prog_place_name") else if (i == 0) s("prog_start_name") else s("prog_point_name", i + 1)

/** Що голова робить за програмою зараз — коротко, для рядка точки й заголовка пульта. */
internal fun phaseText(c: HeadCtl): String = when (c.phase) {
    "hold" -> if (c.left >= 0.5f) s("prog_ph_hold", secs(c.left)) else s("prog_ph_here")
    "settle", "align" -> s("prog_ph_align")
    else -> if (c.left >= 0.5f) s("prog_ph_move", secs(c.left)) else s("prog_ph_move0")
}
internal fun secs(v: Float) = if (v >= 9.95f) "${(v + 0.5f).toInt()}" else num1(v)

/** Рядок для заголовка пульта голови, поки програма йде. */
internal fun runNote(c: HeadCtl): String {
    val n = c.runN; val i = c.runStepAny
    val where = if (n <= 1) s("prog_run_place", c.runningBank + 1) else if (i <= 0) s("prog_run_start", c.runningBank + 1) else s("prog_step", c.runningBank + 1, i + 1, n)
    return if (c.precise) where + " · " + phaseText(c) else where
}

@Composable
fun ProgramPanel(st: AppState, listMax: Dp, short: Boolean = false, onClose: () -> Unit) {   // short — телефон боком
    val c = st.head
    DisposableEffect(Unit) { c.panel(true); onDispose { c.panel(false) } }
    val gone = c.lost?.takeIf { it.bank == c.bank && (c.program.isEmpty() || it.over) }      // щойно видалена (чи замінена з пульта) — ще можна повернути
    var edit by remember { mutableStateOf(-1) }
    var adv by remember { mutableStateOf(false) }
    Panel(s("prog_title"), trailing = {
        PillButton("⚙", active = adv, modifier = Modifier.padding(end = 8.dp)) { adv = !adv }
        if (short && !adv && c.program.isNotEmpty()) Box(Modifier.padding(end = 8.dp).hint(s("prog_wipe", c.bank + 1))) { IconBtn("trash", size = 38.dp, tint = Pal.rec) { edit = -1; askWipe(st, c.bank) } }     // низько: видалити — значком угорі
        PillButton(s("prog_done")) { onClose() }
    }) {
        BankRow(c) { edit = -1 }
        if (adv) { Advanced(c); return@Panel }
        if (gone != null) PillButton(s(if (gone.over) "prog_unwipe_old" else "prog_unwipe"), active = true, enabled = !c.running, modifier = Modifier.fillMaxWidth(), pad = 8.dp, fit = true) { c.restore(); edit = -1 }
        val empty = c.loaded && c.program.isEmpty()
        val place = if (empty) c.onePlace else c.program.size == 1
        val actions = @Composable {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("＋ " + s(if (empty && place) "prog_add_place" else if (empty && !c.precise) "prog_add_first" else "prog_add"), active = c.program.size < 2, enabled = !c.running, modifier = Modifier.weight(1.25f), pad = 4.dp, lines = 2, fit = true) { c.addHere(); edit = -1 }
                if (!empty && !place) PillButton("⇤ " + s("prog_first"), enabled = !c.running, modifier = Modifier.weight(1f), pad = 4.dp, lines = 2, fit = true) { c.run(0, only = true) }
                if (c.running) PillButton("■ " + s("stop"), color = STOP, modifier = Modifier.weight(1f), pad = 4.dp, fit = true) { c.stop() }
                else if (!empty) PillButton("▶ " + s(if (place) "prog_go" else "prog_run"), active = c.program.size > 1, modifier = Modifier.weight(1f), pad = 4.dp, fit = true) { c.run() }
                if (!empty && !place) PillButton("⟳ " + s("prog_loop"), active = c.loop, modifier = Modifier.weight(1.1f), pad = 4.dp, lines = 2, fit = true) { c.setLoop(!c.loop) }
            }
        }
        if (short) actions()
        if (empty) Blank(c) else {
            if (!short && c.program.size > 1 && c.eta.size == c.program.size) {
                val go = c.eta.drop(1).sum() + c.program.sumOf { it.hold.toDouble() }.toFloat()
                Text(if (c.loop) s("prog_total_loop", secs(go + c.eta[0])) else s("prog_total", secs(go)), color = Pal.dim, fontSize = 12.5.sp)
            }
            Column(Modifier.fillMaxWidth().heightIn(max = if (gone == null) listMax else (listMax - 48.dp).coerceAtLeast(100.dp)).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in c.program.indices) {
                    PointRow(c, i, edit == i) { edit = if (edit == i) -1 else i }
                    AnimatedVisibility(edit == i, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) { PointEditor(c, i, st.sight.state == SightState.OK) { edit = -1 } }
                }
            }
            if (!short && c.program.size == 1) Text(s("prog_one_hint"), color = Pal.faint, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (!short) actions()
        // видалити всю програму — на видноті, а не під ⚙ (побажання 25.12.2026: «в программе головы нет кнопки для удаления программ»)
        if (short) EyeLine(st)
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { EyeLine(st) }
            if (c.program.isNotEmpty()) PillButton(s("prog_wipe", c.bank + 1), color = STOP, modifier = Modifier.width(124.dp), pad = 6.dp, lines = 2, fit = true) { edit = -1; askWipe(st, c.bank) }
        }
    }
}

/** Що записано під номером: словами й знімками точок — щоб не видалити не те. */
@Composable
private fun Inside(i: Int, n: Int) {
    var pics by remember(i, n) { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    LaunchedEffect(i, n) { pics = withContext(Dispatchers.IO) { if (n == 0) emptyList() else HeadPics.load(i).take(n).mapNotNull { it.image }.take(4) } }
    Text(if (n == 0) s("prog_in_none") else if (n == 1) s("prog_in_place") else s("prog_in_run", n), color = Pal.dim, fontSize = 14.sp, lineHeight = 19.sp)
    if (pics.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (p in pics) Shot(p, 72.dp, 40.dp) }
}
/** Кнопка «Видалити програму» в панелі: спершу показує, що саме зникне. */
private fun askWipe(st: AppState, i: Int) {
    val n = st.head.program.size
    st.dialog = {
        AppDialog(st, s("prog_wipe_q", i + 1), buttons = { TextButton(onClick = { st.dialog = null; st.head.wipeBank(i) }) { Text(s("prog_wipe_yes"), color = Pal.rec) } }) {
            Inside(i, n)
            Text(s("prog_wipe_note"), color = Pal.faint, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
    }
}
/** Долге натискання чи права кнопка на номері в ряду «Програми»: відкрити, видалити, повернути. */
internal fun programMenu(st: AppState, i: Int, onOpen: (Int) -> Unit) {
    if (st.head.bankSize(i) == 0 && st.head.lost?.bank != i) { onOpen(i); return }
    st.dialog = {
        val c = st.head; val n = c.bankSize(i); val gone = c.lost?.takeIf { it.bank == i && (n == 0 || it.over) }
        AppDialog(st, s("prog_run_place", i + 1)) {
            Inside(i, n)
            if (gone != null) PillButton(s(if (gone.over) "prog_unwipe_old" else "prog_unwipe"), active = true, modifier = Modifier.fillMaxWidth()) { c.restore() }
            PillButton("✎ " + s(if (n > 0) "prog_open" else "prog_open_new"), modifier = Modifier.fillMaxWidth()) { st.dialog = null; onOpen(i) }
            if (n > 0) PillButton(s("prog_wipe", i + 1), color = STOP, modifier = Modifier.fillMaxWidth()) { c.wipeBank(i) }      // вікно лишається: помилились — «Повернути» одразу тут
            Text(s("prog_wipe_note"), color = Pal.faint, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
    }
}

// банки 1…10: номер і кількість точок; вибір — відкрити інший
@Composable
private fun BankRow(c: HeadCtl, onPick: () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val stacked = maxWidth < 360.dp           // телефон: підпис над банками
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (stacked) Text(s("prog_bank"), color = Pal.dim, fontSize = 11.5.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (stacked) 3.dp else 4.dp)) {
            if (!stacked) Text(s("prog_bank"), color = Pal.dim, fontSize = 13.sp, modifier = Modifier.padding(end = 4.dp))
            for (i in 0 until HeadCtl.BANKS) {
                val n = c.bankSize(i)
                Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(8.dp))
                    .background(androidx.compose.animation.animateColorAsState(if (i == c.bank) Pal.accent else if (n > 0) Pal.panel3 else DARK, androidx.compose.animation.core.tween(200), label = "bank").value)
                    .border(1.dp, Pal.line, RoundedCornerShape(8.dp)).clickable { c.selectBank(i); onPick() }, contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FitText("${i + 1}", 14.sp, color = if (i == c.bank) Color.Black else Pal.text, min = 8.5.sp)
                        if (n > 0) FitText(bankMark(n), 9.5.sp, color = if (i == c.bank) Color.Black.copy(alpha = 0.6f) else Pal.faint, min = 7.sp)
                    }
                }
            }
        }
    }
}
/** Позначка банку: одне місце чи рух із кількох точок. */
internal fun bankMark(n: Int) = if (n == 1) "⌖" else "▶ $n"

/** Знімок точки; без нього — темна плашка зі значком. */
@Composable
private fun Shot(img: ImageBitmap?, w: Dp, h: Dp) = Box(Modifier.size(w, h).clip(RoundedCornerShape(6.dp)).background(DARK).border(1.dp, Pal.line, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
    if (img != null) Image(img, null, Modifier.size(w, h), contentScale = ContentScale.Crop) else Ico("camera", Pal.faint, 16.dp)
}

// Порожній банк: що записуємо й звідки починаємо
@Composable
private fun Blank(c: HeadCtl) {
    Seg(listOf(0 to s("prog_kind_run"), 1 to s("prog_kind_place")), if (c.onePlace) 1 else 0) { c.kind(it == 1) }
    if (c.onePlace) { Text(s("prog_place_how"), color = Pal.dim, fontSize = 13.sp, lineHeight = 17.sp); return }
    if (!c.precise) { Text(s("prog_how"), color = Pal.dim, fontSize = 13.sp, lineHeight = 17.sp); return }
    val o = c.origin
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Pal.panel2).padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("1", color = Pal.dim, fontSize = 14.sp)
        Shot(o?.image, 80.dp, 45.dp)
        Column(Modifier.weight(1f)) {
            Text(s("prog_start_name"), fontSize = 14.sp)
            Text(s(if (o == null) "prog_start_wait" else "prog_start_here"), color = Pal.faint, fontSize = 11.5.sp, lineHeight = 14.sp)
        }
        PillButton(s("prog_start_again"), modifier = Modifier.width(104.dp), pad = 6.dp, lines = 2, fit = true) { c.markStart() }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("2", color = Pal.dim, fontSize = 14.sp)
        Text(s("prog_next"), color = Pal.dim, fontSize = 13.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun PointRow(c: HeadCtl, i: Int, open: Boolean, onEdit: () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val p = c.program.getOrNull(i) ?: return@BoxWithConstraints
    val tight = maxWidth < 330.dp                     // телефон: вужчі кнопки й знімок
    val bw = if (tight) 36.dp else 46.dp
    val now = c.runStep == i
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (now) Pal.accent.copy(alpha = 0.22f) else if (open) Pal.panel3 else Pal.panel2).clickable { onEdit() }
        .padding(horizontal = if (tight) 6.dp else 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (tight) 5.dp else 8.dp)) {
        Text("${i + 1}", color = Pal.dim, fontSize = 14.sp, modifier = Modifier.width(if (tight) 12.dp else 16.dp))
        Shot(c.pics.getOrNull(i)?.image, if (tight) 50.dp else 72.dp, if (tight) 28.dp else 40.dp)
        Column(Modifier.weight(1f)) {
            FitText(pointName(i, c.program.size), 14.sp, Modifier.fillMaxWidth(), min = 10.sp, align = TextAlign.Start)
            FitText(if (now && c.precise) phaseText(c) else pointNote(c, i, p), 11.5.sp, Modifier.fillMaxWidth(), color = if (now) Pal.accent else Pal.faint, min = 8.5.sp, lines = 2, align = TextAlign.Start)
        }
        PillButton("▶", enabled = !c.running, modifier = Modifier.width(bw), pad = 2.dp) { c.run(i, only = true) }   // поїхати сюди
        PillButton("✎", active = open, modifier = Modifier.width(bw), pad = 2.dp) { onEdit() }
    }
}
private fun pointNote(c: HeadCtl, i: Int, p: MovePoint): String {
    val pause = if (p.hold > 0f) s("prog_pause", num1(p.hold)) else s("prog_pause0")
    val road = c.eta.getOrNull(i)?.takeIf { c.program.size > 1 }
    return when {
        c.program.size == 1 -> "${deg(p.pan)} · ${deg(p.tilt)}"
        road == null -> s("prog_point_sub", p.speed.toInt(), num1(p.accel), num1(p.hold))
        i == 0 -> if (c.loop) s("prog_back", secs(road)) + " · " + pause else pause
        else -> s("prog_road", secs(road)) + " · " + pause
    }
}

// Параметри однієї точки — лише коли її відкрили (✎)
@Composable
private fun PointEditor(c: HeadCtl, i: Int, ok: Boolean, onDone: () -> Unit) {        // ok — програма впізнає кадр: казати їй, де голова, не треба
    val p = c.program.getOrNull(i) ?: return
    val n = c.program.size
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(DARK).border(1.dp, Pal.line, RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        @Composable
        fun StepRow(label: String, value: String, faint: Boolean = false, onStep: (Int) -> Unit) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, color = Pal.dim, fontSize = 13.sp, lineHeight = 15.sp, modifier = Modifier.weight(1f))
                RepeatButton(icon = "minus", modifier = Modifier.width(44.dp), height = 34.dp) { onStep(-1) }
                FitText(value, 15.sp, Modifier.width(72.dp), color = if (faint) Pal.faint else Pal.text, min = 9.sp)
                RepeatButton(icon = "plus", modifier = Modifier.width(44.dp), height = 34.dp) { onStep(1) }
            }
        }
        val road = c.eta.getOrNull(i)
        if (road != null && n > 1) StepRow(s(if (i == 0) "prog_time0_l" else "prog_time_l"), (if (p.time > 0f) "" else "≈ ") + secs(road) + " " + s("sec")) { d ->
            c.edit(i) { val t = (if (it.time > 0f) it.time else road); it.copy(time = (((t * 2).toInt() + d) / 2f).coerceIn(0.5f, 600f)) }
        }
        StepRow(s("prog_speed_l"), "${p.speed.toInt()} %", faint = p.time > 0f) { d -> c.edit(i) { it.copy(speed = (it.speed + d * 10).coerceIn(10f, 100f), time = 0f) } }
        StepRow(s("prog_accel_l"), num1(p.accel) + " " + s("sec")) { d -> c.edit(i) { it.copy(accel = (it.accel + d * 0.5f).coerceIn(0f, 10f)) } }
        StepRow(s("prog_smooth_l"), "${p.smooth.toInt()} %") { d -> c.edit(i) { it.copy(smooth = (it.smooth + d * 10).coerceIn(0f, 100f)) } }
        StepRow(s("prog_hold_l"), num1(p.hold) + " " + s("sec")) { d -> c.edit(i) { it.copy(hold = (it.hold + d * 0.5f).coerceIn(0f, 600f)) } }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PillButton(s("prog_here"), modifier = Modifier.weight(1f), pad = 6.dp, lines = 2, fit = true) { c.setHere(i) }
            if (c.precise && !ok) PillButton(s("prog_is_here"), modifier = Modifier.weight(1f), pad = 6.dp, lines = 2, fit = true) { c.hereIs(i) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            PillButton("↑", enabled = i > 0, modifier = Modifier.width(44.dp), pad = 2.dp) { c.move(i, -1); onDone() }
            PillButton("↓", enabled = i < n - 1, modifier = Modifier.width(44.dp), pad = 2.dp) { c.move(i, 1); onDone() }
            PillButton(s("prog_del"), color = STOP, modifier = Modifier.weight(1f), pad = 6.dp, fit = true) { c.remove(i); onDone() }
            PillButton(s("prog_done"), active = true, modifier = Modifier.weight(1f), pad = 6.dp, fit = true) { onDone() }
        }
    }
}

/** Один рядок: чи бачить програма, де голова, і що зробити, якщо ні. */
@Composable
private fun EyeLine(st: AppState) {
    val c = st.head
    if (c.status.isEmpty()) return
    val key = if (!c.precise) "prog_old" else when (st.sight.state) {
        SightState.OK -> "prog_eye_ok"; SightState.NOVIDEO -> "prog_eye_novideo"; SightState.NOLENS -> "prog_eye_nolens"; SightState.DARK -> "prog_eye_dark"
        SightState.LOST -> "prog_eye_lost"; SightState.ZOOM -> "prog_eye_zoom"; SightState.ALIEN -> "prog_eye_alien"; SightState.NOPICS -> "prog_eye_nopics"; SightState.WAIT -> "prog_eye_wait"; SightState.CANT -> "prog_eye_cant"; SightState.OFF -> return
    }
    val good = key == "prog_eye_ok" || key == "prog_eye_wait"
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.padding(top = 4.dp).size(8.dp).clip(RoundedCornerShape(4.dp)).background(if (good) Pal.ok else Pal.amber))
        Text(if (key == "prog_eye_zoom") s(key, st.sight.pointsFocal.toInt(), st.sight.focal.toInt()) else s(key), color = if (good) Pal.faint else Pal.dim, fontSize = 11.5.sp, lineHeight = 14.5.sp)
    }
}

// «⚙»: положення, швидкості
@Composable
private fun Advanced(c: HeadCtl) {
    Text(s("prog_pos_now", deg(c.panNow), deg(c.tiltNow)), fontSize = 13.sp, modifier = Modifier.hint(s("prog_pos_h")))
    if (c.precise) {
        Text(s("prog_speeds", num1(c.calPan), num1(c.calTilt), c.taught), color = Pal.faint, fontSize = 12.sp, lineHeight = 16.sp)
    } else {
        Text(s("prog_adv_note"), color = Pal.faint, fontSize = 12.sp, lineHeight = 16.sp)
        for (pan in listOf(true, false)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(s(if (pan) "prog_axis_pan" else "prog_axis_tilt"), color = Pal.dim, fontSize = 13.sp, modifier = Modifier.width(72.dp))
            NumCell(if (pan) c.calPan else c.calTilt, Modifier.width(64.dp)) { if (it in 1f..360f) { if (pan) c.setCal(pan = it) else c.setCal(tilt = it) } }
            Text("°/с", color = Pal.faint, fontSize = 12.sp)
            HoldButton(if (pan) s("prog_cal_pan") else s("prog_cal_tilt"), Modifier.weight(1f), onDown = { c.calStart(pan) }, onUp = { c.calEnd(pan, if (pan) 90f else 45f) }, onAbort = { c.stop() })
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!c.precise) PillButton(s("prog_reset"), modifier = Modifier.weight(1f), pad = 6.dp, lines = 2, fit = true) { c.zero() }
        else PillButton(s("prog_speeds_reset"), enabled = c.taught > 0, modifier = Modifier.weight(1f), pad = 6.dp, lines = 2, fit = true) { c.resetSpeeds() }
    }
}
