// Картка «PTZ-пульт» на вкладці «Пристрій»: вимикачі (ONVIF, картинка по RTSP, VISCA, NDI), стан простими рядками, покрокова
// інструкція з підключення пульта й журнал того, що він шле. Логіка — PtzLink.kt.
package ua.bmpcc.control.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.bmpcc.control.core.PtzServer
import ua.bmpcc.control.core.RtspHost

private fun clock(at: Long) = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date(at))

@Composable
private fun SwitchRow(title: String, note: String, value: Boolean, onChange: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 8.dp)) { Text(title); if (note.isNotEmpty()) Text(note, color = Pal.faint, fontSize = 11.5.sp, lineHeight = 15.sp) }
    Switch(value, onChange)
}

@Composable
private fun Note(text: String, color: Color = Pal.faint) = Text(text, color = color, fontSize = 11.5.sp, lineHeight = 15.sp)

@Composable
private fun StatusLine(color: Color, text: String) = Row(verticalAlignment = Alignment.Top) {
    Box(Modifier.padding(top = 4.dp, end = 8.dp).size(8.dp).clip(CircleShape).background(color))
    Text(text, color = Pal.text, fontSize = 12.5.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f))
}

@Composable
private fun Step(n: Int, text: String) = Row {
    Text("$n.", color = Pal.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(20.dp))
    Text(text, color = Pal.text, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
}

@Composable
internal fun PtzCard(st: AppState) {
    val p = st.ptz
    val local = remember(p.on, p.onvifOn) { PtzServer.localIps() }
    val ips = p.ips.ifEmpty { local }
    val ip = ips.firstOrNull() ?: "192.168.1.…"
    val url = RtspHost.url(ip)
    val listening = p.on || p.onvifOn
    Panel(s("dev_ptz")) {
        // 1. головне — щоб пульт знайшов програму й бачив картинку
        SwitchRow(s("ptz_onvif_on"), s("ptz_onvif_note"), p.onvifOn) { p.switchOnvif(it) }
        if (listening) {
            if (p.videoAvailable) SwitchRow(s("ptz_video_on"), s("ptz_video_note"), p.videoOn) { p.switchVideo(it) }
            else Note(s("ptz_video_only_mac"))
        }
        // 2. стан простими рядками
        if (listening) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Pal.panel2).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row { Text(s("ptz_addr"), color = Pal.dim, fontSize = 12.5.sp, modifier = Modifier.width(130.dp)); SelectionContainer { Text(ips.joinToString(" · ").ifEmpty { s("ptz_noip") }, fontSize = 13.sp) } }
            if (p.onvifOn) StatusLine(if (p.onvifOpened.isEmpty()) Pal.amber else Pal.ok, s("ptz_st_onvif", p.onvifOpened.joinToString(" · ").ifEmpty { "—" }))
            if (p.on) StatusLine(if (p.opened.isEmpty()) Pal.amber else Pal.ok, s("ptz_st_visca", p.opened.joinToString(" · ").ifEmpty { "—" }))
            val bad = (if (p.onvifOn) p.onvifFailed else emptyList()) + (if (p.on) p.failed else emptyList())
            if (bad.isNotEmpty()) Note(s("ptz_failed", bad.joinToString("; ")), Pal.amber)
            if (p.videoOn && p.videoAvailable) {
                when {
                    p.rtspError == "bind" -> StatusLine(Pal.amber, s("ptz_st_video_bind"))
                    p.rtspError == "encoder" -> StatusLine(Pal.amber, s("ptz_st_video_encoder"))
                    p.rtspError == "start" -> StatusLine(Pal.amber, s("ptz_st_video_start"))
                    p.rtspPort == 0 -> StatusLine(Pal.faint, s("ptz_st_video_wait"))
                    else -> SelectionContainer { StatusLine(Pal.ok, s("ptz_st_video_ok", url, s(if (p.rtspEncoder == "sw") "ptz_enc_sw" else "ptz_enc_hw"), p.rtspViewers)) }
                }
                if (st.video.deviceId.isEmpty()) Note(s("ptz_st_slate"), Pal.amber)
            }
            if (p.ctrlAt > 0) StatusLine(Pal.ok, s("ptz_st_ctrl", p.ctrlFrom, clock(p.ctrlAt))) else StatusLine(Pal.faint, s("ptz_st_noctrl"))
        }
        // 3. покрокова інструкція: відкрита, поки пульт ще не звертався
        var guide by remember { mutableStateOf<Boolean?>(null) }
        val open = guide ?: (p.ctrlAt == 0L)
        Fold(s("ptz_guide"), open, { guide = !open }, icon = "help") { SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Step(1, s("ptz_g1"))
                Step(2, s("ptz_g2"))
                Step(3, s("ptz_g3", ips.joinToString(" / ").ifEmpty { ip }))
                Step(4, s("ptz_g4"))
                Step(5, s("ptz_g5"))
                Text(s("ptz_g_manual"), color = Pal.dim, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                Note(s("ptz_g_m1", ip, url), Pal.dim)
                Note(s("ptz_g_m2", ip, url), Pal.dim)
                Note(s("ptz_g_check"))
            }
        } }
        // рідкісне — згорнуто: запасні способи, напрями, пресети, запобіжник
        var more by remember { mutableStateOf(false) }
        Fold(s("ptz_more"), more, { more = !more }, icon = "settings") {
        // 4. VISCA — запасний шлях
        SwitchRow(s("ptz_on"), s("ptz_note"), p.on) { p.switchOn(it) }
        // 5. спільні налаштування пульта
        if (p.onvifOn || p.ndiOn) {
            LabeledRow(s("ptz_ndi_pan")) { Seg(listOf(0 to s("ptz_ndi_dir0"), 1 to s("ptz_ndi_dir1")), if (p.ndiFlipPan) 1 else 0) { p.setNdiFlip(pan = it == 1) } }
            LabeledRow(s("ptz_ndi_tilt")) { Seg(listOf(0 to s("ptz_ndi_dir0"), 1 to s("ptz_ndi_dir1")), if (p.ndiFlipTilt) 1 else 0) { p.setNdiFlip(tilt = it == 1) } }
            Note(s("ptz_ndi_dir_note"))
        }
        LabeledRow(s("ptz_base")) { Seg(listOf(1 to s("ptz_base1"), 0 to s("ptz_base0")), p.presetBase) { p.setBase(it) } }
        Note(s("ptz_base_note", 2 - p.presetBase))
        SwitchRow(s("ptz_store"), s("ptz_store_note"), p.allowStore) { p.setStore(it) }
        LabeledRow(s("ptz_dog")) {
            Seg(listOf(0 to s("ptz_dog_off"), 5 to "5 " + s("sec"), 15 to "15 " + s("sec"), 30 to "30 " + s("sec"), 60 to "60 " + s("sec")), p.dogSec) { p.setDog(it) }
        }
        Note(s("ptz_dog_note"))
        // 6. NDI
        if (p.ndiAvailable) {
            SwitchRow(s("ptz_ndi_on"), s("ptz_ndi_note"), p.ndiOn) { p.switchNdi(it) }
            if (p.ndiOn) {
                Row { Text(s("ptz_ndi_src"), color = Pal.dim, modifier = Modifier.width(130.dp)); Text(p.ndiName.ifEmpty { s("ptz_ndi_starting") }, modifier = Modifier.weight(1f)) }
                Text(s("ptz_ndi_rx", p.ndiReceivers, p.ndiReceived), color = Pal.dim, fontSize = 12.5.sp)
                if (p.ndiError.isNotEmpty()) Note(s(if (p.ndiError == "ndilib") "v_e_ndilib" else "v_share_failed"), Pal.amber)
            }
        } else Note(s("ptz_ndi_only_mac"))
        }
        // 7. журнал: байти «як є» — видно, що саме шле пульт, навіть якщо якусь команду програма ще не вміє
        var log by remember { mutableStateOf(false) }
        Fold(s("ptz_log") + if (p.received > 0) " · ${p.received}" else "", log, { log = !log }, icon = "info") {
        if (p.events.isNotEmpty()) PillButton(s("ptz_clear"), pad = 6.dp) { p.clearLog() }
        if (p.events.isEmpty()) Note(s(if (listening || p.ndiOn) "ptz_log_empty" else "ptz_log_off"))
        for (e in p.events.take(12)) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Pal.panel2).padding(horizontal = 8.dp, vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("${clock(e.at)} · ${e.tag}" + (if (e.from.isNotEmpty()) " · ${e.from}" else "") + (if (e.n > 1) " · ×${e.n}" else ""), color = Pal.faint, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (e.hex.isNotEmpty()) Text(e.hex, color = Pal.dim, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 14.sp)
            Text(e.text, color = if (e.ok) Pal.text else Pal.amber, fontSize = 12.5.sp, lineHeight = 15.sp)
        }
        }
    }
}
