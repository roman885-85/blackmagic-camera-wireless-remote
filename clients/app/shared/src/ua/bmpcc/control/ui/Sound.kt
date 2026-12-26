// Звук (23.12.2026: «немає звуку з камери», «налаштування звуку не працюють… включно з пік-метром у реальному часі»).
// Тут дві різні речі, які раніше були змішані в одну:
//   • СИГНАЛ — що програма справді чує в картинці (SDI / HDMI / NDI) чи на окремому вході комп’ютера: живі рівні, вибір пари
//     каналів, яка йде в ефір, прослуховування. Міряє помічник захоплення (AudioLevels); камера тут ні до чого.
//   • КАМЕРА — її власні регулятори по Bluetooth. Pocket 4K ці команди виконує, але ніколи не повідомляє, що в неї стоїть, тож
//     видно останнє, що задала програма. Рівнів звуку в протоколі Blackmagic немає — пік-метр можливий лише із сигналу.
package ua.bmpcc.control.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ua.bmpcc.control.core.PARAM_BY_KEY
import kotlin.math.max
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------------------------------
// Пік-метр

/** Місце рівня [db] на шкалі 0…1 — розтягнута вгорі шкала пік-метрів (IEC 60268-18): робоча ділянка займає більшу її частину. */
internal fun meterPos(db: Float): Float = when {
    db < -70f -> 0f
    db < -60f -> (db + 70) * 0.0025f
    db < -50f -> (db + 60) * 0.005f + 0.025f
    db < -40f -> (db + 50) * 0.0075f + 0.075f
    db < -30f -> (db + 40) * 0.015f + 0.15f
    db < -20f -> (db + 30) * 0.02f + 0.3f
    db < 0f -> (db + 20) * 0.025f + 0.5f
    else -> 1f
}
private const val AMBER_DB = -12f
private const val RED_DB = -3f
private val TICKS = listOf(-60, -40, -30, -20, -12, -6, -3, 0)

/** Рух стрілки: вгору — миттєво, вниз — 24 дБ за секунду; риска найбільшого рівня стоїть 1,5 с; обрізання світиться 2 с. */
private class Ballistics {
    var level = FloatArray(0); var hold = FloatArray(0); private var holdAt = LongArray(0); private var clipAt = LongArray(0); private var last = 0L
    fun take(l: AudioLevels?) {
        val now = System.nanoTime()
        val p = l?.takeIf { it.fresh && it.error.isEmpty() }?.peak ?: FloatArray(level.size) { -120f }
        if (p.size != level.size) { level = FloatArray(p.size) { -120f }; hold = level.copyOf(); holdAt = LongArray(p.size); clipAt = LongArray(p.size) { now - 10_000_000_000L } }
        val fall = ((now - last) / 1e9f * 24f).coerceIn(0f, 120f); last = now
        for (c in p.indices) {
            level[c] = max(p[c], level[c] - fall)
            if (p[c] >= hold[c] || now - holdAt[c] > 1_500_000_000L) { hold[c] = level[c]; holdAt[c] = now }
            if (p[c] > -0.2f) clipAt[c] = now
        }
    }
    fun clip(c: Int) = c < clipAt.size && System.nanoTime() - clipAt[c] < 2_000_000_000L
    /** Стрілка ще не лягла на нуль. */
    fun up() = level.any { it > -119f } || hold.any { it > -119f }
}

/** Рівні перестали надходити (пристрій зник, джерело закрили): стрілка має впасти, а не застигнути на останньому числі, —
 *  тож домальовуємо самі. Повернене число читають під час малювання. Поки рівні йдуть, нічого зайвого не перемальовується. */
@Composable
private fun fallTick(v: VideoCtl, b: Ballistics): androidx.compose.runtime.IntState {
    val tick = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(v, b) { while (true) { delay(60); if (v.session?.levels?.fresh != true && b.up()) tick.intValue++ } }
    return tick
}

/** Смужка рівня в прямокутнику: зелена до −12, жовта до −3, далі червона; [up] — знизу вгору, інакше зліва направо. */
private fun DrawScope.meterBar(at: Offset, size: Size, up: Boolean, level: Float, hold: Float, clip: Boolean) {
    val a = meterPos(AMBER_DB); val r = meterPos(RED_DB)
    fun part(from: Float, to: Float, c: Color) {
        if (to <= from) return
        if (up) drawRect(c, Offset(at.x, at.y + size.height * (1 - to)), Size(size.width, size.height * (to - from)))
        else drawRect(c, Offset(at.x + size.width * from, at.y), Size(size.width * (to - from), size.height))
    }
    part(0f, a, Pal.ok.copy(alpha = 0.16f)); part(a, r, Pal.amber.copy(alpha = 0.18f)); part(r, 1f, Pal.rec.copy(alpha = if (clip) 1f else 0.24f))
    val v = meterPos(level)
    part(0f, minOf(v, a), Pal.ok); part(a, minOf(v, r), Pal.amber); part(r, v, Pal.rec)
    val h = meterPos(hold)
    if (h > 0.004f) { val w = 2f * density / (if (up) size.height else size.width); part((h - w).coerceAtLeast(0f), h, if (hold > RED_DB) Pal.rec else Color.White) }
}

/** Живі рівні пари каналів, що йде в ефір: дві смуги зі шкалою, праворуч — найбільший рівень у дБ. */
@Composable
fun PairMeter(v: VideoCtl, modifier: Modifier = Modifier, numbers: Boolean = true) {
    val tm = rememberTextMeasurer(cacheSize = 48)
    val b = remember { Ballistics() }
    val fall = fallTick(v, b)
    Canvas(modifier.fillMaxWidth()) {
        fall.intValue
        val l = v.session?.levels
        b.take(l)
        val u = density
        val first = l?.first ?: 0
        val left = if (numbers) 18f * u else 0f; val right = if (numbers) 40f * u else 0f
        val scale = if (size.height >= 44 * u) 15f * u else 0f                     // низький блок — без підписів шкали
        val gap = 4f * u; val h = ((size.height - scale - gap) / 2).coerceAtLeast(3f)
        val w = size.width - left - right
        for (k in 0..1) {
            val c = if (b.level.isEmpty() || first + k < b.level.size) first + k else first        // рівнів ще не було — просто «1» і «2»
            val y = k * (h + gap)
            val lv = b.level.getOrElse(c) { -120f }; val hd = b.hold.getOrElse(c) { -120f }
            meterBar(Offset(left, y), Size(w, h), false, lv, hd, b.clip(c))
            if (numbers) {
                val name = tm.measure("${c + 1}", TextStyle(color = Pal.dim, fontSize = 12.sp))
                drawText(name, topLeft = Offset(0f, y + (h - name.size.height) / 2))
                val num = tm.measure(if (hd > -70) "${hd.roundToInt()}" else "—", TextStyle(color = if (hd > RED_DB) Pal.rec else Pal.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace))
                drawText(num, topLeft = Offset(size.width - num.size.width, y + (h - num.size.height) / 2))
            }
        }
        if (scale > 0) for (t in TICKS) {
            val x = left + w * meterPos(t.toFloat())
            drawLine(Pal.line, Offset(x, 2 * h + gap), Offset(x, 2 * h + gap + 4 * u), u)
            val lab = tm.measure("$t", TextStyle(color = Pal.faint, fontSize = 9.5.sp))
            drawText(lab, topLeft = Offset((x - lab.size.width / 2).coerceIn(left, left + w - lab.size.width), size.height - lab.size.height))
        }
    }
}

/** Усі канали сигналу вузькими смужками, парами; натиснули — ця пара йде в ефір і в навушники. */
@Composable
private fun ChannelStrip(v: VideoCtl, n: Int) {
    val tm = rememberTextMeasurer(cacheSize = 48)
    val b = remember { Ballistics() }
    val fall = fallTick(v, b)
    val count by rememberUpdatedState(n)
    Canvas(Modifier.fillMaxWidth().height(74.dp).pointerInput(Unit) {
        detectTapGestures { o -> v.changeAudioFirst(((o.x / size.width * ((count + 1) / 2)).toInt()).coerceIn(0, (count - 1) / 2) * 2) }
    }) {
        fall.intValue
        val l = v.session?.levels
        b.take(l)
        val u = density; val pairs = (n + 1) / 2; val pw = size.width / pairs; val lab = 15f * u
        val on = (l?.first ?: v.audioFirst) / 2
        for (p in 0 until pairs) {
            val x = p * pw
            drawRoundRect(if (p == on) Pal.accent.copy(alpha = 0.22f) else Color(0xFF0B0D10), Offset(x + 2 * u, 0f), Size(pw - 4 * u, size.height), CornerRadius(6 * u))
            val bw = ((pw - 4 * u) / 2 - 7 * u).coerceIn(3 * u, 12 * u); val mid = x + pw / 2
            for (k in 0..1) { val c = p * 2 + k
                if (c < n) meterBar(Offset(if (k == 0) mid - bw - 1.5f * u else mid + 1.5f * u, 5 * u), Size(bw, size.height - lab - 7 * u), true, b.level.getOrElse(c) { -120f }, b.hold.getOrElse(c) { -120f }, b.clip(c)) }
            val t = tm.measure(if (p * 2 + 1 < n) "${p * 2 + 1}–${p * 2 + 2}" else "${p * 2 + 1}", TextStyle(color = if (p == on) Pal.accent else Pal.dim, fontSize = 10.sp))
            drawText(t, topLeft = Offset(mid - t.size.width / 2, size.height - t.size.height - u))
        }
    }
}

/**
 * Чи це звуковий вхід ТІЄЇ САМОЇ карти захоплення, з якої йде відео: у ньому той самий сигнал, що й у «Із відеосигналу», тож узяти з нього
 * звук, якого в сигналі немає, не вийде (24.12.2026: саме його вибрали, шукаючи звук камери). Карту впізнаємо за її сталим номером:
 * відео «dl:p01234567:1» ↔ звук «dev:71:01234567:00000000:Audio».
 */
internal fun sameCardInput(videoId: String, audioId: String): Boolean {
    if (!videoId.startsWith("dl:") || !audioId.startsWith("dev:")) return false
    val card = videoId.removePrefix("dl:").substringBefore(':').removePrefix("p")          // «p» — ознака сталого номера карти (шістнадцятковий, без нулів попереду)
    if (card.length < 4) return false
    val n = card.toLongOrNull(16)
    return audioId.removePrefix("dev:").split(':').any { it.equals(card, ignoreCase = true) || (n != null && it.length >= 4 && it.toLongOrNull(16) == n) }
}

/** Що не так зі звуком сигналу: ключ пояснення; null — звук є. */
private fun trouble(v: VideoCtl): String? {
    val s = v.session; val l = s?.levels; val emb = v.audioEmbedded
    return when {
        v.deviceId.isEmpty() -> "snd_e_off"
        s == null || s.state == "starting" || s.state == "permission" -> "snd_e_wait"
        !s.hasSound -> "snd_e_cannot"
        v.audioSource == "none" -> "snd_e_none"
        l != null && l.error.isNotEmpty() -> "snd_e_" + l.error
        l == null || !l.fresh -> if (!emb) "snd_e_wait" else if (s.state == "nosignal") "snd_e_nosignal" else if (v.device?.kind == "camera") "snd_e_camera" else "snd_e_wait"
        l.zero -> if (v.audioSource != "embedded" && emb) "snd_e_zero_same" else if (emb) "snd_e_zero" else "snd_e_zero_in"
        else -> null
    }
}

/** Те саме, оновлюване кілька разів на секунду (рівні міняються 20 разів — перескладати через них увесь екран не треба). */
@Composable
private fun soundTrouble(v: VideoCtl): String? = produceState(trouble(v), v) { while (true) { value = trouble(v); delay(250) } }.value

/** Мініатюрні рівні для картинки на «Зйомці»: є звук — дві смужки, немає — перекреслений мікрофон із підписом. */
@Composable
internal fun SoundChip(v: VideoCtl) {
    when (soundTrouble(v)) {
        null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Ico("audio", Pal.text, 14.dp); PairMeter(v, Modifier.width(92.dp).height(11.dp), numbers = false) }
        "snd_e_zero", "snd_e_zero_in", "snd_e_zero_same", "snd_e_camera" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) { Ico("mute", Pal.amber, 14.dp); Text(s("snd_chip_none"), color = Pal.amber, fontSize = 11.5.sp, maxLines = 1) }
        else -> {}
    }
}
/** Чи є що показати в [SoundChip]. */
@Composable internal fun soundWorth(v: VideoCtl) = v.session?.hasSound == true && soundTrouble(v).let { it == null || it == "snd_e_zero" || it == "snd_e_zero_in" || it == "snd_e_zero_same" || it == "snd_e_camera" }

// ---------------------------------------------------------------------------------------------------------------------
// Вкладка «Звук»
@Composable
fun AudioScreen(st: AppState) {
    DisposableEffect(Unit) { st.video.soundTab(true); onDispose { st.video.soundTab(false) } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val two = maxWidth >= 900.dp
        val signal: @Composable (Modifier) -> Unit = { m -> SignalPanel(st, m) }
        val camera: @Composable (Modifier) -> Unit = { m -> CameraPanel(st, m) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (two) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { signal(Modifier.weight(1f)); camera(Modifier.weight(1f)) }
            else { signal(Modifier); camera(Modifier) }
        }
    }
}

/** Звук, який програма чує: він і йде в ефір. */
@Composable
private fun SignalPanel(st: AppState, modifier: Modifier) {
    val v = st.video
    Panel(s("snd_air"), modifier) {
        if (v.session?.hasSound != false) LabeledRow(s("snd_from")) { SoundSource(v) }
        val bad = soundTrouble(v)
        PairMeter(v, Modifier.height(74.dp))
        if (bad != null) SoundTrouble(st, bad) else Text(s("snd_hint"), color = Pal.dim, fontSize = 12.5.sp)
        // кількість каналів міняється рідко — рівні 20 разів на секунду панель не перескладають
        val n = produceState(0, v) { while (true) { value = v.session?.levels?.takeIf { it.fresh }?.peak?.size ?: 0; delay(500) } }.value
        if (n > 2 && bad == null) { Text(s("snd_pairs"), color = Pal.dim, fontSize = 12.5.sp); ChannelStrip(v, n) }
        if (v.session?.hasSound == true) {
            val volume: @Composable (Modifier) -> Unit = { m ->
                Row(m, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Slider(v.volume / 100f, { v.changeVolume((it * 100).roundToInt()) }, enabled = v.listen, modifier = Modifier.weight(1f).height(28.dp),
                        colors = SliderDefaults.colors(thumbColor = Pal.accent, activeTrackColor = Pal.accent, inactiveTrackColor = Pal.panel3))
                    Text("${v.volume} %", color = if (v.listen) Pal.text else Pal.faint, fontSize = 12.5.sp, modifier = Modifier.width(42.dp), maxLines = 1)
                }
            }
            BoxWithConstraints { val narrow = maxWidth < 440.dp
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Switch(v.listen, { v.changeListen(it) })
                        Text(s("snd_listen"), modifier = Modifier.weight(1f), maxLines = 2)
                        if (!narrow) volume(Modifier.weight(1f))
                    }
                    if (narrow) volume(Modifier.fillMaxWidth())
                }
            }
            Text(s("snd_listen_note"), color = Pal.faint, fontSize = 12.sp)
        }
    }
}

/** Звідки брати звук: із самого відеосигналу чи з окремого входу комп’ютера. */
@Composable
private fun SoundSource(v: VideoCtl) {
    val ids = listOf("embedded") + v.audioInputs.map { it.id } + "none"
    val names = listOf(s("snd_emb")) + v.audioInputs.map { if (sameCardInput(v.deviceId, it.id)) it.name + s("snd_same_card") else it.name } + s("snd_off")
    val at = ids.indexOf(v.audioSource)
    Choice(ids.indices.map { it to names[it] }, at.takeIf { it >= 0 }, s("snd_e_gone")) { v.changeAudioSource(ids[it]) }
}

/** Чому тихо — словами, з тим, що можна зробити. */
@Composable
private fun SoundTrouble(st: AppState, key: String) {
    val hard = key == "snd_e_zero" || key == "snd_e_zero_in" || key == "snd_e_zero_same" || key == "snd_e_camera" || key == "snd_e_denied" || key == "snd_e_busy" || key == "snd_e_gone" || key == "snd_e_silent"
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (hard) Pal.amber.copy(alpha = 0.12f) else Color(0xFF0C0E12)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(s(key), color = if (hard) Pal.amber else Pal.dim, fontSize = 13.sp, lineHeight = 18.sp)
        if ((key == "snd_e_zero" || key == "snd_e_zero_same") && st.bridge.online) {      // запасний спосіб бачити рівні: індикатор самої камери
            val on = ((st.bridge.num(3, 0) ?: 0.0).toInt() and 1) != 0
            PillButton(s(if (on) "snd_osd_off" else "snd_osd_on"), lines = 2) { st.bridge.setField(3, 0, 0, (((st.bridge.num(3, 0) ?: 0.0).toInt()) xor 1).toDouble()) }
            Text(s("snd_osd_note"), color = Pal.dim, fontSize = 12.sp)
        }
    }
}

/** Регулятори самої камери. */
@Composable
private fun CameraPanel(st: AppState, modifier: Modifier) {
    val b = st.bridge
    Panel(s("snd_cam"), modifier) {
        LabeledRow(s("audio_src")) { CameraSource(st) }
        val low = b.camModel.id != "p4k"                                     // 2.0 «рівень мікрофона»: Pocket 4K на нього не реагує (перевірено)
        val names = listOfNotNull("fd_in1", "fd_in2", "fd_mic".takeIf { low }, "fd_hp", "fd_mix", "fd_spk")
        BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF0F1216)).padding(vertical = 12.dp)) {
            val fw = ((maxWidth - 12.dp) / names.size).coerceAtMost(72.dp)      // телефон: усі повзунки — у ширину екрана
            val ls = names.minOf { fitSize(s(it), fw, 11.5.sp, min = 8.sp, lines = 2).value }.sp                      // підписи — одним кеглем
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Fader(st, 2, 5, 0, s("fd_in1"), wide = fw, text = ls, meter = 0)
                Fader(st, 2, 5, 1, s("fd_in2"), wide = fw, text = ls, meter = 1)
                if (low) Fader(st, 2, 0, 0, s("fd_mic"), wide = fw, text = ls)
                Box(Modifier.width(1.dp).height(230.dp).background(Pal.line))
                Fader(st, 2, 1, 0, s("fd_hp"), wide = fw, text = ls)
                Fader(st, 2, 2, 0, s("fd_mix"), wide = fw, text = ls)
                Fader(st, 2, 3, 0, s("fd_spk"), wide = fw, text = ls)
            }
        }
        Text(s("snd_fd_note"), color = Pal.dim, fontSize = 12.5.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) { Text(s("snd_ph")); Text(s("snd_ph_note"), color = Pal.faint, fontSize = 12.sp) }
            Phantom(st)
        }
        if (listOf(0, 1, 2, 3, 4, 5).none { b.known(2, it) }) {
            Text(s("audio_blind"), color = Pal.dim, fontSize = 12.5.sp)
            PillButton(s("snd_again"), enabled = b.online && b.info.ble == "connected") { val n = b.resend("2."); st.say(if (n > 0) s("snd_again_ok", n) else s("snd_again_none")) }
        }
    }
}

@Composable
private fun CameraSource(st: AppState) {
    val p = PARAM_BY_KEY["2.4"]!!
    Choice(p.fields[0].options.map { it.first to tr(it.second) }, st.bridge.num(2, 4)?.toInt(), s("snd_unset")) { st.bridge.setField(2, 4, 0, it.toDouble()) }
}

/** +48 В вмикаємо лише після запитання: стрічковому мікрофону чи лінійному виходу мікшера воно може зашкодити. */
@Composable
private fun Phantom(st: AppState) = Switch((st.bridge.num(2, 6) ?: 0.0) != 0.0, { on ->
    if (!on) st.bridge.set(2, 6, 0.0)
    else st.dialog = { AppDialog(st, s("snd_ph"), buttons = { TextButton({ st.dialog = null; st.bridge.set(2, 6, 1.0) }) { Text(s("sw_turn_on")) } }) { Text(s("snd_ph_q")) } }
})

/** Блок «Звук» на «Зйомці»: живі рівні того, що йде в ефір, і головні регулятори камери. */
@Composable
fun SoundBlock(st: AppState) {
    val v = st.video
    val bad = soundTrouble(v)
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PairMeter(v, Modifier.height(48.dp))
        if (bad != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { st.go("audio") }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(s(if (bad == "snd_e_zero" || bad == "snd_e_zero_same") "snd_s_zero" else if (bad == "snd_e_camera") "snd_s_camera" else bad), color = Pal.amber, fontSize = 11.5.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(s("more_here") + " ›", color = Pal.accent, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        }
        Row(Modifier.weight(1f).fillMaxWidth().padding(bottom = 2.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Fader(st, 2, 5, 0, s("fd_in1"), compact = true, meter = 0)
            Fader(st, 2, 5, 1, s("fd_in2"), compact = true, meter = 1)
            Box(Modifier.width(1.dp).fillMaxHeight().background(Pal.line))
            Fader(st, 2, 1, 0, s("fd_hp"), compact = true)
            Fader(st, 2, 2, 0, s("fd_mix"), compact = true)
            Fader(st, 2, 3, 0, s("fd_spk"), compact = true)
        }
    }
}

/** Вертикальний повзунок (0…100 %): тягнути чи крутити коліщатком; подвійне натискання — 50 %. [meter] — канал сигналу, чиї
 *  живі рівні показати поруч (0 — перший із пари, що йде в ефір). */
@Composable
private fun Fader(st: AppState, cat: Int, param: Int, i: Int, label: String, compact: Boolean = false, wide: Dp = 64.dp, text: TextUnit = 11.5.sp, meter: Int = -1) {
    val width = if (compact) 56.dp else wide
    val b = st.bridge
    val v = b.num(cat, param, i)
    val bars = remember { Ballistics() }
    val fall = if (meter >= 0) fallTick(st.video, bars) else null
    // обидва канали входу — один параметр (2.5): поки другий невідомий, задаємо обом те саме — камера не дозволяє «лише один»
    fun put(x: Double) { val t = x.coerceIn(0.0, 1.0); if (param == 5 && b.vals(cat, param) == null) b.set(cat, param, t, t) else b.setField(cat, param, i, t) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = if (compact) Modifier.width(width).fillMaxHeight() else Modifier.width(width)) {
        Text(v?.let { "${(it * 100).roundToInt()} %" } ?: "—", fontFamily = FontFamily.Monospace, color = if (v != null) Pal.text else Pal.faint, fontSize = if (compact) 11.5.sp else 13.sp, maxLines = 1)
        Spacer(Modifier.height(5.dp))
        Box((if (compact) Modifier.width(52.dp).weight(1f) else Modifier.width(minOf(56.dp, width)).height(200.dp))
            .pointerInput(cat, param, i) { detectTapGestures(onDoubleTap = { put(0.5) }) }
            .pointerInput(cat, param, i) {
                val pad = 12.dp.toPx()
                fun at(y: Float) = (1 - (y - pad) / (size.height - 2 * pad)).toDouble()
                awaitEachGesture { val d = awaitFirstDown(); var moved = false
                    drag(d.id) { ch -> if (!moved && kotlin.math.abs(ch.position.y - d.position.y) > viewConfiguration.touchSlop) moved = true; if (moved) { ch.consume(); put(at(ch.position.y)) } } }
            }
            .pointerInput(cat, param, i) {                                     // коліщатко миші — по 2 %
                awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.type == PointerEventType.Scroll) {
                    val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f; if (dy != 0f) { e.changes.forEach { it.consume() }; put((b.num(cat, param, i) ?: 0.5) - 0.02 * (if (dy > 0) 1 else -1)) } } } }
            }) {
            Canvas(Modifier.fillMaxSize()) {
                val u = density                     // розміри в dp: на телефоні (щільність 3) ручка в пікселях виходила крихітною
                val cx = size.width / 2; val pad = 12f * u; val h = size.height - 2 * pad
                drawRoundRect(Color(0xFF07090B), Offset(cx - 5 * u, pad), Size(10f * u, h), CornerRadius(5f * u))
                for (k in 0..10) { val y = pad + h * k / 10; val w = if (k % 5 == 0) 9 * u else 6 * u; drawLine(Pal.line, Offset(cx - 9 * u - w, y), Offset(cx - 9 * u, y), u); if (meter < 0) drawLine(Pal.line, Offset(cx + 9 * u, y), Offset(cx + 9 * u + w, y), u) }
                val y = pad + h * (1 - (v ?: 0.5).toFloat().coerceIn(0f, 1f))
                if (v != null) drawRoundRect(Pal.accent, Offset(cx - 5 * u, y), Size(10f * u, pad + h - y), CornerRadius(5f * u))
                if (meter >= 0) { fall?.intValue; val l = st.video.session?.levels; bars.take(l); val c = (l?.first ?: 0) + meter
                    if (st.video.audioEmbedded) meterBar(Offset(cx + 21 * u, pad), Size(5 * u, h), true, bars.level.getOrElse(c) { -120f }, bars.hold.getOrElse(c) { -120f }, bars.clip(c)) }
                drawRoundRect(if (v != null) Pal.panel3 else Color(0xFF1A1E24), Offset(cx - 18 * u, y - 10 * u), Size(36f * u, 20f * u), CornerRadius(5f * u))
                drawLine(if (v != null) Color.White else Pal.faint, Offset(cx - 12 * u, y), Offset(cx + 12 * u, y), 2f * u)
            }
        }
        Spacer(Modifier.height(if (compact) 2.dp else 6.dp))
        FitText(label, if (compact) 10.sp else text, Modifier.fillMaxWidth(), color = Pal.dim, min = 8.sp, lines = 2)
    }
}
