// Каркас програми: шість робочих режимів (Зйомка, Картинка, Звук, Хлопавка, Голова, Пристрій), перемикач режимів
// угорі (комп’ютер) або внизу (телефон), стан зв’язку, REC, довідка; пошук моста; вікна й сповіщення.
package ua.bmpcc.control.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.Discovery
import ua.bmpcc.control.core.Lang
import ua.bmpcc.control.core.Prefs

/** Версія програми — тримати нарівні з desktop/build.gradle.kts, android/app/build.gradle.kts і tools/win-package.ps1. */
const val APP_VERSION = "2.2.19"

data class Mode(val id: String, val icon: String, val key: String)

val MODES = listOf(
    Mode("shoot", "camera", "m_shoot"), Mode("look", "palette", "m_look"), Mode("audio", "audio", "m_audio"),
    Mode("slate", "media", "m_slate"), Mode("head", "head", "m_head"), Mode("device", "system", "m_device"),
)

class AppState(val bridge: Bridge, val prefs: Prefs, val scope: CoroutineScope, wide0: Boolean) {
    var wide by mutableStateOf(wide0)                       // широкий вигляд (комп’ютер) чи вузький (телефон, вузьке вікно)
    var mode by mutableStateOf(prefs.get("mode")?.takeIf { m -> MODES.any { it.id == m } } ?: "shoot")
    var adv by mutableStateOf(prefs.get("adv") == "1")
    var toast by mutableStateOf<Pair<String, Boolean>?>(null)
    var dialog by mutableStateOf<(@Composable () -> Unit)?>(null)
    val head by lazy { HeadCtl(bridge, scope, prefs).also { h -> h.say = { m -> say(m, true) }; h.tell = { m -> say(m) }; h.sight = sight } }        // пульт голови: живе, поки живе програма (оцінка положення, програма руху)
    val sight by lazy { HeadSight(this, prefs) }                                                                      // «зір» голови: де вона — за картинкою (HeadSight.kt)
    val video by lazy { VideoCtl(prefs, scope).also { it.turn = { from, to -> head.turn(from, to, sight.scale / 256) } } }                                                                      // джерело відео вкладки «Зйомка»
    val af by lazy { AfCtl(AppAfEnv(this)) }                                                                          // автофокус по зоні екрана й стеження (Af.kt)
    val lens by lazy { LensCtl(this) }                                                                                // чим крутити зум і фокус: камерою чи FZ-1 (Lens.kt)
    val fz by lazy { FzCtl(this) }                                                                                    // блок FZ-1: зв’язок, режим, швидкість, плавність (Fz.kt)
    val update by lazy { UpdateCtl(this) }                                                                            // оновлення моста й блока (Update.kt)
    val follow by lazy { FollowCtl(this) }                                                                            // стеження головою за об’єктом (HeadFollow.kt)
    val ptz by lazy { PtzLink(this) }                                                                                 // PTZ-пульт (ONVIF/VISCA/NDI) → голова й камера (PtzLink.kt)
    private var toastN = 0

    fun go(id: String) { mode = id; prefs.set("mode", id) }
    fun say(msg: String, err: Boolean = false) {
        val n = ++toastN
        toast = msg to err
        scope.launch { delay(readMs(msg)); if (toastN == n) toast = null }
    }
    /** На напис натиснули: прочитано. */
    fun hushToast() { toastN++; toast = null }
    fun run(block: suspend () -> Unit, ok: String? = null) = scope.launch {
        runCatching { block() }.onSuccess { if (ok != null) say(ok) }.onFailure { say(errText(it), true) }
    }
    fun toggleAdv(v: Boolean) { adv = v; prefs.set("adv", if (v) "1" else "0") }
    /** Кнопки «AF» і клавіша F. Голова когось веде — наводимо на нього ж і тримаємо далі: AF камери ловить те, що в її рамці. */
    fun autofocus() { if (af.led) af.again() else { bridge.trigger(0, 1); say(s("sent")) } }
}

@Composable
fun App(prefs: Prefs, wide: Boolean) {
    val scope = rememberCoroutineScope()
    val st = remember {
        Ui.lang = Lang.entries.firstOrNull { it.code == prefs.get("lang") } ?: Lang.UK
        val b = Bridge(scope, prefs)
        prefs.get("host")?.let { b.connect(it) }
        AppState(b, prefs, scope, wide).also { st ->
            HardKeys.onVolume = {
                if (prefs.get("volRec") == "1" && st.bridge.online && st.bridge.info.ble == "connected") {
                    val on = !st.bridge.recording
                    st.bridge.record(on) { e -> st.say(if (e == null) s(if (on) "rec_on" else "rec_off") else errText(e), e != null) }
                    true
                } else false
            }
        }
    }
    SideEffect { st.wide = wide }
    LaunchedEffect(Unit) { st.ptz.autostart() }            // пульт був увімкнений — слухати порти одразу
    LaunchedEffect(st.bridge.errors) { if (st.bridge.errors > 0 && st.bridge.online) st.say(errText(Exception(st.bridge.lastError)), true) }   // команда не дійшла — сказати
    LaunchedEffect(Unit) { st.sight.watch() }
    LaunchedEffect(Unit) { st.fz.loop() }
    LaunchedEffect(st.af.active) { st.video.wantFocus(st.af.active) }                 // фокус стежить — кадри йдуть і на інших вкладках
    LaunchedEffect(st.follow.active) { st.video.wantFollow(st.follow.active) }        // голова веде об’єкт — так само
    LaunchedEffect(Unit) { st.video.watch() }              // відео: підхоплення від’єднаного й роздавання по NDI
    DisposableEffect(Unit) {
        VideoHost.mayExit = { exit ->
            val n = st.video.receivers
            if (n > 0) st.dialog = { AppDialog(st, s("v_share"), buttons = { TextButton({ st.dialog = null; exit() }) { Text(s("v_quit")) } }) { Text(s("v_quit_q", n)) } }
            n == 0
        }
        onDispose { VideoHost.mayExit = null; st.ptz.shutdown() }          // програма закривається — відпустити порти пульта
    }
    val bridge = st.bridge
    LaunchedEffect(Unit) {
        prefs.get("open")?.takeIf { it.startsWith("help") }?.let { showHelp(st, it.substringAfter(':', "").ifEmpty { null }) }          // службове: знімок довідки (desktop/Shot.kt)
        bridge.start()
        // Пошук моста, поки зв’язку немає: тихо (збережена адреса, bmpcc.local, mDNS); перебір мережі — якщо моста
        // немає довше хвилини й не частіше, ніж раз на 2 хвилини (254 запити забивають Wi-Fi).
        var lastOnline = System.currentTimeMillis()
        var lastScan = 0L
        while (true) {
            if (bridge.online) { lastOnline = System.currentTimeMillis(); delay(2000); continue }
            delay(if (bridge.base.isEmpty()) 300 else 3000)
            if (bridge.online) continue
            val longOff = bridge.base.isEmpty() || System.currentTimeMillis() - lastOnline > 60000
            val scan = longOff && System.currentTimeMillis() - lastScan > 120000
            if (scan) lastScan = System.currentTimeMillis()
            val r = Discovery.find(listOfNotNull(prefs.get("host"), bridge.base.ifEmpty { null }), scan) { stage, a, b ->
                bridge.finding = if (stage == "f_scan") s(stage, a, b) else s(stage)
            }
            bridge.finding = null
            if (r != null) { if (r.base != bridge.base) { bridge.connect(r.base); st.say(s("found", r.base.removePrefix("http://"))) } }
            else delay(if (longOff) 8000 else 2000)
        }
    }
    AppTheme {
        Surface(color = Pal.bg, modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // телефон боком: нижня смуга режимів і висока шапка з’їдали пів екрана — режими значками у верхньому рядку
                val side = !st.wide && maxWidth > maxHeight && maxHeight < 480.dp
                Column(Modifier.fillMaxSize()) {
                    TopBar(st, side)
                    Banner(st)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (st.mode) {
                            "look" -> LookScreen(st)
                            "audio" -> AudioScreen(st)
                            "slate" -> SlateScreen(st)
                            "head" -> HeadScreen(st)
                            "device" -> DeviceScreen(st)
                            else -> ShootScreen(st)
                        }
                    }
                    if (!st.wide && !side) ModeBar(st)
                }
                Toast(st, Modifier.align(Alignment.BottomCenter).padding(bottom = if (st.wide || side) 24.dp else 90.dp))
                st.dialog?.invoke()
                HintBubble()
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
@Composable
private fun TopBar(st: AppState, side: Boolean = false) = BoxWithConstraints(Modifier.fillMaxWidth().background(Pal.panel)) {   // side — телефон боком
    val b = st.bridge
    val i = b.info
    val camOk = b.online && i.ble == "connected"
    val tight = !st.wide && !side && maxWidth < 480.dp      // телефон: усе щільніше — назві камери потрібне місце
    val tiny = tight && maxWidth < 340.dp
    val mid = st.wide && maxWidth < 1010.dp                  // вузьке вікно комп’ютера: назва камери — у два рядки, щоб на вкладках лишилися слова, а не самі значки
    val nameMax = if (mid) (maxWidth - 776.dp).coerceIn(70.dp, 250.dp) else 250.dp
    Row(Modifier.fillMaxWidth().padding(horizontal = if (tight || side) 10.dp else 14.dp, vertical = if (side) 4.dp else if (tight) 8.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
        // знак програми зі станом: зелений — камера на зв’язку, бурштиновий — лише міст, червоний — моста немає
        val dot = if (camOk) Pal.ok else if (b.online) Pal.amber else Pal.rec
        if (tight && camOk && !tiny) {                       // телефон: стан — крапкою на мініатюрі камери
            Box {
                CameraThumb(b.camModel.id, Modifier.size(width = 44.dp, height = 30.dp))
                Box(Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(10.dp).clip(CircleShape).background(dot).border(1.5.dp, Pal.panel, CircleShape))
            }
            Spacer(Modifier.width(10.dp))
        } else {
            Box(Modifier.size(if (tight || side) 28.dp else 34.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF15191F)).border(1.dp, Pal.line, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(dot))
            }
            Spacer(Modifier.width(if (tight || side) 8.dp else 10.dp))
            // мініатюра підключеної камери (офіційне фото моделі)
            if (camOk && !tight && !side) { CameraThumb(b.camModel.id, Modifier.size(width = 52.dp, height = 34.dp)); Spacer(Modifier.width(8.dp)) }
        }
        Column((if (st.wide) Modifier.widthIn(max = nameMax) else if (side) Modifier.width(150.dp) else Modifier.weight(1f))
            .hint(s(if (camOk) "top_ok_h" else if (b.online) "top_nocam_h" else "top_nobridge_h")).clip(RoundedCornerShape(8.dp)).clickable { st.go("device") }) {
            val host = b.base.removePrefix("http://")
            val title = if (b.online) i.model.ifEmpty { i.camera.ifEmpty { s("camera") } } else s("no_bridge")
            // телефон: назва камери цілком, до двох рядків (адреса — лише коли щось не так)
            // без зв’язку — так само два рядки: адресу показує смуга під верхнім рядком
            val f = st.fz; val fzOn = f.present
            @Composable fun FzLine(size: androidx.compose.ui.unit.TextUnit) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.hint(f.trouble ?: s("fz_top_h"))) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(if (f.trouble != null) Pal.amber else Pal.ok))
                FitText("FZ-1 · " + f.modeText, size, Modifier.weight(1f, fill = false), color = if (f.trouble != null) Pal.amber else Pal.dim, min = 8.5.sp, align = TextAlign.Start)
            }
            if ((tight || side || mid) && fzOn && b.failures == 0) {
                FitText(title, if (side) 12.5.sp else 13.sp, Modifier.fillMaxWidth(), min = 9.sp, weight = FontWeight.SemiBold, align = TextAlign.Start)
                FzLine(11.sp)
            } else if ((tight || side || mid) && (!b.online || b.failures == 0)) FitText(title, if (side) 13.sp else 13.5.sp, Modifier.fillMaxWidth(), min = 9.5.sp, weight = FontWeight.SemiBold, lines = 2, align = TextAlign.Start)
            else {
                if (tight) FitText(title, 14.sp, Modifier.fillMaxWidth(), min = 9.5.sp, weight = FontWeight.SemiBold, align = TextAlign.Start)
                else Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (fzOn && b.failures == 0) FzLine(12.sp)
                else Text(if (b.online) (if (i.name.isNotEmpty()) "${i.name}.local" else host) + (if (b.failures > 0) " · " + s("slow") else "") else host,
                    color = Pal.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (st.wide || side) {
            Spacer(Modifier.width(if (side || mid) 10.dp else 20.dp))
            Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0xFF0C0E12)).border(1.dp, Pal.line, RoundedCornerShape(14.dp)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (m in MODES) {
                    val on = st.mode == m.id
                    // вузька вкладка: спершу зникає значок, а слово лишається; лише в зовсім вузькій — самий значок
                    BoxWithConstraints(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Pal.panel3 else Color.Transparent).clickable { st.go(m.id) },
                        contentAlignment = Alignment.Center) {
                        val label = maxWidth > 116.dp
                        if (!label && maxWidth > 60.dp)           // тісно — лишаємо слово, а не значок: вкладку має бути зрозуміло без здогадок
                            FitText(s(m.key), 13.sp, Modifier.fillMaxWidth().padding(horizontal = 3.dp), color = if (on) Pal.accent else Pal.dim, min = 9.sp)
                        else Row(verticalAlignment = Alignment.CenterVertically) {
                            Ico(m.icon, if (on) Pal.accent else Pal.dim, if (label) 18.dp else 21.dp)
                            if (label) {
                                Spacer(Modifier.width(8.dp))
                                Text(s(m.key), color = if (on) Pal.text else Pal.dim, fontSize = 14.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.width(if (side) 10.dp else 16.dp))
        } else Spacer(Modifier.width(if (tight) 6.dp else 8.dp))
        if (st.af.active && !st.af.led && st.mode != "shoot") {        // фокус стежить далі, хоч картинки на цій вкладці й не видно
            val lost = st.af.phase == "lost" || st.af.phase == "fail"
            Row(Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(Pal.panel3).border(1.dp, if (lost) Pal.amber else Pal.ok, RoundedCornerShape(20.dp)),
                verticalAlignment = Alignment.CenterVertically) {
                Text(s(if (lost) "af_lost" else if (st.af.phase == "search") "af_search" else "af_track"), color = if (lost) Pal.amber else Pal.text, fontSize = 13.sp, maxLines = 1,
                    modifier = Modifier.clickable { st.go("shoot") }.padding(start = 14.dp, end = 4.dp, top = 9.dp, bottom = 9.dp))
                Box(Modifier.size(36.dp).clip(CircleShape).clickable { st.af.cancel() }, contentAlignment = Alignment.Center) { Ico("x", Pal.dim, 14.dp) }
            }
            Spacer(Modifier.width(8.dp))
        }
        if (st.follow.active && st.mode != "shoot") {           // голова веде об’єкт далі — те саме
            val (ink, text) = followText(st.follow.phase)
            Row(Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(Pal.panel3).border(1.dp, ink, RoundedCornerShape(20.dp)), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.clickable { st.go("shoot") }.padding(start = 12.dp, end = 4.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Ico("follow", ink, 16.dp); Text(text, color = Pal.text, fontSize = 13.sp, maxLines = 1)
                    followFocus(st)?.let { f -> Ico("lens", f.ink, 15.dp, Modifier.hint(f.text)) }            // що з фокусом: колір, слово — у підказці
                }
                Box(Modifier.size(36.dp).clip(CircleShape).clickable { st.follow.toggle() }, contentAlignment = Alignment.Center) { Ico("x", Pal.dim, 14.dp) }
            }
            Spacer(Modifier.width(8.dp))
        }
        RecPill(st, camOk, tight || side)
        Spacer(Modifier.width(if (tight || side) 6.dp else 8.dp))
        PillButton(Ui.lang.short, modifier = Modifier.hint(s("top_lang_h")), pad = if (tight || side) 9.dp else 14.dp) {
            val next = Lang.entries[(Ui.lang.ordinal + 1) % Lang.entries.size]
            Ui.lang = next; st.prefs.set("lang", next.code)
        }
        Spacer(Modifier.width(6.dp))
        Box(Modifier.hint(s("top_help_h"))) { IconBtn("help", size = if (tight || side) 36.dp else 40.dp) { showHelp(st) } }
    }
}

@Composable
private fun ModeBar(st: AppState) {
    Row(Modifier.fillMaxWidth().background(Pal.panel).padding(vertical = 4.dp)) {
        for (m in MODES) {
            val on = st.mode == m.id
            val name = s(m.key)
            // ширина вкладки — за довжиною назви («Управление» ширше за «Звук»), кегль — під свою ширину
            Column(Modifier.weight(name.length.coerceAtLeast(7).toFloat()).clip(RoundedCornerShape(12.dp)).clickable { st.go(m.id) }.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.width(44.dp).height(28.dp).clip(RoundedCornerShape(14.dp)).background(if (on) Pal.accent.copy(alpha = 0.18f) else Color.Transparent), contentAlignment = Alignment.Center) {
                    Ico(m.icon, if (on) Pal.accent else Pal.dim, 20.dp)
                }
                Spacer(Modifier.height(2.dp))
                FitText(name, 10.5.sp, Modifier.fillMaxWidth().padding(horizontal = 1.dp), color = if (on) Pal.text else Pal.dim, min = 7.5.sp)
            }
        }
    }
}

@Composable
private fun RecPill(st: AppState, enabled: Boolean, tight: Boolean = false) {
    val b = st.bridge
    val on = b.recording
    b.tick
    Row(Modifier.hint(s(if (on) "rec_stop_h" else if (enabled && b.noCard()) "st_nocard_h" else "rec_start_h")).height(40.dp).clip(RoundedCornerShape(20.dp)).background(if (on) Pal.rec else Color(0xFF3A1216))
        .border(1.dp, if (on) Pal.rec else Color(0xFF5A1B21), RoundedCornerShape(20.dp))
        .clickable(enabled = enabled) { b.record(!on) { e -> if (e != null) st.say(errText(e), true) } }.padding(horizontal = if (tight) 10.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(if (on) RoundedCornerShape(2.dp) else CircleShape).background(if (enabled) Color.White else Pal.faint))
        Spacer(Modifier.width(8.dp))
        Text(if (on) "%02d:%02d".format(b.recordingSeconds / 60, b.recordingSeconds % 60) else "REC", fontWeight = FontWeight.Bold, color = if (enabled) Color.White else Pal.faint)
    }
}

@Composable
private fun Banner(st: AppState) {
    val b = st.bridge
    val i = b.info
    val host = b.base.removePrefix("http://")
    val pin = b.online && i.ble == "waiting_pin"
    val (msg, bad) = when {
        !b.online && b.finding != null -> s("b_find", b.finding) to false
        b.base.isEmpty() -> s("b_none") to false
        !b.online -> s("b_off", host) to true
        pin -> s("b_pin") to false
        i.ble != "connected" && i.error.startsWith("Pairing failed") -> s("b_pin_bad") to false
        i.ble != "connected" && i.error.startsWith("Camera sends no data") -> s("b_again") to false           // міст помітив, що камера мовчить, і лагодить зв’язок сам
        i.ble != "connected" -> s("b_nocam", s("ble_" + i.ble.ifEmpty { "idle" })) to false
        else -> "" to false
    }
    AnimatedVisibility(msg.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
        Row(Modifier.fillMaxWidth().background(if (bad) Color(0xFF351014) else Color(0xFF2F260A)).padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(msg, color = if (bad) Color(0xFFFFB4B4) else Color(0xFFFFD98A), fontSize = 13.5.sp, modifier = Modifier.weight(1f))
            if (pin) PillButton(s("pin_go"), active = true) { askPin(st) }
        }
    }
}

/** Камера показала PIN: 6 цифр можна ввести й тут, а не лише на екрані моста. */
private fun askPin(st: AppState) {
    st.dialog = {
        var txt by remember { mutableStateOf("") }
        val ready = txt.length == 6
        val apply = { if (ready) { val pin = txt; st.dialog = null; st.run({ st.bridge.submitPin(pin) }, s("pin_sent")) } }
        AppDialog(st, s("pin_title"), buttons = { TextButton(onClick = apply, enabled = ready) { Text(s("pin_ok")) } }) {
            Text(s("pin_note"), color = Pal.dim, fontSize = 13.5.sp)
            OutlinedTextField(txt, { v -> txt = v.filter(Char::isDigit).take(6) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                textStyle = TextStyle(fontSize = 24.sp, letterSpacing = 6.sp, color = Pal.text),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { apply() }))
        }
    }
}

/** Скільки тримати напис: коротке «Надіслано» — 3 с, пояснення на кілька рядків — поки його прочитають. */
internal fun readMs(msg: String): Long = (1500L + 50L * msg.length).coerceIn(3000L, 12000L)

@Composable
private fun Toast(st: AppState, modifier: Modifier) {
    val t = st.toast
    AnimatedVisibility(t != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        if (t != null) Text(t.first, color = Pal.text, modifier = Modifier.widthIn(max = 520.dp).clip(RoundedCornerShape(10.dp))
            .background(if (t.second) Color(0xFF4A1A1F) else Pal.panel3).pointerInput(Unit) { detectTapGestures { st.hushToast() } }.padding(horizontal = 16.dp, vertical = 10.dp))
    }
}
