// Режим «Пристрій»: міст і зв’язок, камера (модель, сумісність, батарея, оновлення, живлення), годинник і місце,
// мова — і «експерт»: пошук серед усіх параметрів протоколу (рядок → редактор параметра у вікні).
package ua.bmpcc.control.ui

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size

import ua.bmpcc.control.core.fnumberFromAV
import ua.bmpcc.control.core.bool

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ua.bmpcc.control.core.Discovery
import ua.bmpcc.control.core.Lang
import ua.bmpcc.control.core.Nums
import ua.bmpcc.control.core.PARAMS
import ua.bmpcc.control.core.PARAM_BY_KEY
import ua.bmpcc.control.core.Str
import ua.bmpcc.control.core.compatFor

@Composable
fun DeviceScreen(st: AppState) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 900.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(if (wide) 18.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // від головного до рідкісного: зв’язок, камера, об’єктив, пульт, програма (мова), годинник, усі параметри
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) { BridgeCard(st); UpdateCard(st); CameraCard(st); AppCard(st); ClockCard(st) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) { FzCard(st); LensCard(st); PtzCard(st); ExpertCard(st) }
            } else { BridgeCard(st); FzCard(st); UpdateCard(st); CameraCard(st); LensCard(st); PtzCard(st); AppCard(st); ClockCard(st); ExpertCard(st) }
        }
    }
}

@Composable
private fun BridgeCard(st: AppState) {
    val b = st.bridge
    var addr by remember(b.base) { mutableStateOf(b.base.removePrefix("http://")) }
    var status by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf<Boolean?>(null) }
    Panel(s("dev_bridge")) {
        val i = b.info
        val cam = b.online && i.ble == "connected"
        Dot(if (b.online) Pal.ok else Pal.rec, if (b.online) s("dev_bridge_ok", if (i.name.isNotEmpty()) "${i.name}.local · ${i.ip}" else addr) else s("no_bridge")) {
            if (b.online && b.failures > 0) Tag(s("slow"), Pal.amber)
        }
        if (b.online) Dot(if (cam) Pal.ok else Pal.amber, s("dev_cam_state", s("ble_" + i.ble.ifEmpty { "idle" })))
        fun find() {
            status = "…"
            st.scope.launch {
                val r = Discovery.find(listOfNotNull(addr.ifBlank { null }, st.prefs.get("host")), true) { stage, a, c -> status = if (stage == "f_scan") s(stage, a, c) else s(stage) }
                if (r != null) { addr = r.base.removePrefix("http://"); b.connect(r.base); status = s("found", addr) } else status = s("not_found")
            }
        }
        // адреса потрібна, лише коли моста не видно: коли все працює, поле сховано
        val open = edit ?: !b.online
        Fold(s("dev_addr"), open, { edit = !open }) { BoxWithConstraints(Modifier.fillMaxWidth()) {
            // вузько (телефон): поле адреси на всю ширину, кнопки під ним — інакше адреса обрізалася
            val narrow = maxWidth < 420.dp
            val field = @Composable { m: Modifier -> OutlinedTextField(addr, { addr = it.trim() }, singleLine = true, placeholder = { Text("bmpcc.local") }, modifier = m) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (narrow) field(Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!narrow) field(Modifier.weight(1f))
                    PillButton(s("connect"), modifier = if (narrow) Modifier.weight(1f) else Modifier, pad = 8.dp, fit = narrow) { if (addr.isNotBlank()) b.connect(addr) }
                    if (narrow) PillButton(s("find"), modifier = Modifier.weight(1f), pad = 8.dp, fit = true) { find() }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!narrow) PillButton(s("find")) { find() }
                    if (status.isNotEmpty()) Text(status, color = Pal.dim, fontSize = 13.sp)
                }
            }
        }
        Text(s("conn_hint"), color = Pal.faint, fontSize = 12.sp, lineHeight = 16.sp) }
    }
}

/** Рядок стану: кольорова крапка й текст. */
@Composable
private fun Dot(color: androidx.compose.ui.graphics.Color, text: String, end: (@Composable () -> Unit)? = null) = Row(verticalAlignment = Alignment.CenterVertically) {
    androidx.compose.foundation.layout.Box(Modifier.size(9.dp).clip(androidx.compose.foundation.shape.CircleShape).background(color))
    Text(text, modifier = Modifier.weight(1f).padding(start = 9.dp))
    end?.invoke()
}

/** Програма: мова, версія, довідка. */
@Composable
private fun AppCard(st: AppState) {
    Panel(s("dev_app")) {
        LabeledRow(s("language")) {
            Seg(Lang.entries.map { it.ordinal to when (it) { Lang.UK -> "Українська"; Lang.RU -> "Русский"; Lang.EN -> "English" } }, Ui.lang.ordinal) {
                Ui.lang = Lang.entries[it]; st.prefs.set("lang", Ui.lang.code)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s("dev_version", APP_VERSION), color = Pal.dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
            PillButton(s("nav_help")) { showHelp(st) }
        }
    }
}

private val STATUS_BITS = listOf(1 to "st_power", 2 to "st_conn", 4 to "st_paired", 8 to "st_ver", 0x10 to "st_payload", 0x20 to "st_ready")

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CameraCard(st: AppState) {
    val b = st.bridge
    val i = b.info
    var details by remember { mutableStateOf(false) }
    Panel(s("dev_camera")) {
        // картка камери: фото моделі, межі з бази (офіційні посібники) і об’єктив, який міст прочитав з камери
        val m = st.bridge.camModel
        val about = @Composable { m2: Modifier ->
            Column(m2, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(i.model.ifEmpty { "—" }, style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                if (i.model.isNotEmpty()) {
                    val sp = speedList(st.bridge)
                    Text(s("cam_limits") + " " + listOf(if (m.iso.isNotEmpty()) "ISO ${m.iso.first()}–${m.iso.last()}" else "${m.gain.first()}…${m.gain.last()} dB",
                        "${m.kelvinMin}–${m.kelvinMax} K", if (sp.isNotEmpty()) "1/${sp.first()}–1/${sp.last()}" else "",
                        "${angleText(m.angleMin)}–${angleText(m.angleMax)}", if (m.nd.isNotEmpty()) "ND ${m.nd.joinToString("/") { it.toInt().toString() }}" else "")
                        .filter { it.isNotEmpty() }.joinToString(" · ") + if (!m.verified) " · " + s("q_unverified") else "", color = Pal.dim, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.hint(s("cam_limits_h")))
                    if (m.lensName.isNotEmpty()) Text(s("lens_line", m.lensName, if (m.focal > 0) s("st_focal", m.focal) else "—",
                        if (m.lensProbing) s("q_lens_probing") else if (m.lensKnown) fnum(fnumberFromAV(m.avLo)) + "–" + fnum(fnumberFromAV(m.avHi)) else s("q_lens_typical")),
                        color = Pal.dim, fontSize = 12.5.sp, lineHeight = 17.sp)
                    // перевірка відкриває й закриває діафрагму — це видно в ефірі, тому спершу питаємо
                    if (i.ble == "connected" && m.lensName.isNotEmpty()) PillButton(s("q_lens_probe"), enabled = !m.lensProbing && !st.bridge.recording, modifier = Modifier.hint(s("q_lens_probe_h"))) {
                        st.dialog = { AppDialog(st, s("q_lens_probe"), buttons = { androidx.compose.material3.TextButton({ st.dialog = null; st.bridge.lensProbe() }) { Text(s("run")) } }) { Text(s("q_lens_probe_h")) } }
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val photo = @Composable { if (i.model.isNotEmpty()) CameraThumb(m.id, Modifier.size(width = 150.dp, height = 100.dp)) }
            if (maxWidth < 420.dp) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { photo(); about(Modifier.fillMaxWidth()) }
            else Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) { photo(); about(Modifier.weight(1f)) }
        }
        val c = if (i.model.isNotEmpty()) compatFor(i.model) else null
        val bat = b.power()
        for ((k, v) in listOfNotNull(
            bat?.let { p -> s("power") to if (p.mains) s("st_mains", dec(p.volts)) + (if (p.percent < 100) " · " + s("st_bat", p.percent) else "") else s("cam_battery", p.percent, dec(p.volts)) },
            (if (b.noCard()) s("st_nocard") else if (b.cardReady()) s("cam_card_ok") else null)?.let { s("cam_card") to it },
        )) Row { Text(k, color = Pal.dim, modifier = Modifier.width(130.dp)); Text(v, modifier = Modifier.weight(1f)) }

        // блокування налаштувань під час запису (у мості — діє для веба, програм і екрана плати)
        val lockOn = st.bridge.camx.bool("lockRec")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) { Text(s("lock_rec")); Text(s("lock_rec_note"), color = Pal.faint, fontSize = 11.5.sp, lineHeight = 15.sp) }
            androidx.compose.material3.Switch(lockOn, { on -> st.run({ st.bridge.camxOp(mapOf("lock" to if (on) "1" else "0")) }) })
        }
        if (HardKeys.supported) {                                  // Android: запис кнопками гучності
            var vol by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(st.prefs.get("volRec") == "1") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) { Text(s("vol_rec")); Text(s("vol_rec_note"), color = Pal.faint, fontSize = 11.5.sp, lineHeight = 15.sp) }
                androidx.compose.material3.Switch(vol, { on -> vol = on; st.prefs.set("volRec", if (on) "1" else "0") })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {   // телефон: кнопка переходить нижче, а не обрізається
            PillButton(s("refresh"), modifier = Modifier.hint(s("refresh_h"))) { st.run({ b.resync() }, s("refreshed")) }
            // Pocket команд живлення не виконує (перевірено) — кнопки, яка нічого не робить, не показуємо
            if (st.adv || (i.model.isNotEmpty() && !i.model.contains("Pocket", true))) PillButton(s("power")) { st.dialog = { PowerDialog(st) } }
        }
        Fold(s("cam_details"), details, { details = !details }) {
            for ((k, v) in listOf(
                s("compat") to (if (i.model.isEmpty()) "—" else s(if (c != null) "c_" + c.status else "c_unknown")),
                s("state") to (i.status?.let { st0 -> STATUS_BITS.filter { st0 and it.first != 0 }.joinToString(", ") { s(it.second) }.ifEmpty { s("st_off") } } ?: "—"),
                s("protocol") to i.proto.ifEmpty { "—" },
                s("params_n") to b.decoded.size.toString(),
            )) Row { Text(k, color = Pal.dim, fontSize = 13.sp, modifier = Modifier.width(150.dp).padding(end = 8.dp)); Text(v, fontSize = 13.sp, modifier = Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun ClockCard(st: AppState) {
    // камера цього не повідомляє (Pocket 4K по Bluetooth — ні) — картки з чотирьох мертвих рядків немає; «Усі команди» її повертає
    val b = st.bridge
    val rows = listOf("7.0", "7.2", "7.3", "7.1").mapNotNull { PARAM_BY_KEY[it] }.filter { st.adv || b.known(it.cat, it.param) || b.assumed(it.cat, it.param) }
    if (rows.isNotEmpty()) Panel(s("dev_clock")) { for (p in rows) ParamEditor(st, p) }
}

// Експерт: усі параметри протоколу одним списком з пошуком (номер, назва чи опис)
@Composable
private fun ExpertCard(st: AppState) {
    val b = st.bridge
    var q by remember { mutableStateOf("") }
    var all by remember { mutableStateOf(false) }
    Panel(s("dev_expert")) {
        Text(s("expert_hint"), color = Pal.faint, fontSize = 12.sp, lineHeight = 16.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text(s("search")) }, leadingIcon = { Ico("search", Pal.dim, 18.dp) }, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.hint(s("adv_hint")), horizontalAlignment = Alignment.CenterHorizontally) { Switch(st.adv, { st.toggleAdv(it) }); Text(s("adv"), fontSize = 10.sp, color = Pal.dim) }
        }
        if (q.isBlank()) PillButton(s(if (all) "expert_hide" else "expert_all", PARAMS.size), modifier = Modifier.fillMaxWidth()) { all = !all }
        val list = if (q.isBlank() && !all) emptyList() else PARAMS.filter { p -> q.isBlank() || p.key.startsWith(q.trim()) || tr(p.name).contains(q, true) || tr(p.d).contains(q, true) || p.name.en.contains(q, true) }
        for (p in list.take(if (q.isBlank()) 400 else 80)) {
            val v = b.vals(p.cat, p.param)
            val txt = when (v) { is Str -> v.s.ifEmpty { "—" }; is Nums -> v.v.joinToString(" · ") { x -> if (x == x.toLong().toDouble()) x.toLong().toString() else "%.2f".format(x) }.ifEmpty { "✓" }; null -> if (p.action) "▶" else "—" }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { st.dialog = { AppDialog(st, tr(p.name)) { ParamEditor(st, p) } } }.padding(vertical = 7.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(p.key, color = Pal.faint, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(46.dp))
                Text(tr(p.name), modifier = Modifier.weight(1f), color = if (b.known(p.cat, p.param) || b.assumed(p.cat, p.param) || p.action) Pal.text else Pal.faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(txt, color = Pal.dim, fontSize = 12.5.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp).widthIn(max = 120.dp).background(Pal.panel2, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
    }
}
