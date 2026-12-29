// «Оновлення» — усе залізо комплексу прошивається звідси: міст по Wi-Fi, блок FZ-1 — через міст по радіо (Updates.kt у core).
package ua.bmpcc.control.ui

import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.bmpcc.control.core.BadImage
import ua.bmpcc.control.core.BridgeError
import ua.bmpcc.control.core.BridgeVersion
import ua.bmpcc.control.core.Firmware
import ua.bmpcc.control.core.Flash
import ua.bmpcc.control.core.Images
import ua.bmpcc.control.core.Target
import ua.bmpcc.control.core.compareVersions
import ua.bmpcc.control.core.num
import ua.bmpcc.control.core.obj
import ua.bmpcc.control.core.str

/** Вибрати файл прошивки — задає кожна система; null — вибору файлів немає. */
object FilePick { var open: ((onFile: (String, ByteArray) -> Unit) -> Unit)? = null }

class UpdateCtl(private val st: AppState) {
    private val b get() = st.bridge
    /** Що стоїть у мості: null — ще не питали; [none] — прошивка до 2.2.13, версії не каже. */
    var bridge by mutableStateOf<BridgeVersion?>(null); private set
    var none by mutableStateOf(false); private set
    private var askedOf = ""                          // адреса й «котрий старт» моста: після перезапуску прошивка може бути інша
    private val who get() = "${b.base}#${b.boots}"
    /** Найновіші образи: ті, що в програмі, або новіші з мережі. */
    var newBridge by mutableStateOf(Images.bundled(Target.BRIDGE)); private set
    var newUnit by mutableStateOf(Images.bundled(Target.FZ)); private set
    var appNews by mutableStateOf<Pair<String, String>?>(null); private set          // версія програми в мережі й сторінка
    /** Ключ моста (пароль його точки доступу) — потрібен один раз, далі програма пам’ятає. */
    var key by mutableStateOf(st.prefs.get("bridgeKey") ?: "")
    var askKey by mutableStateOf(false)

    class Stage(val target: Target?, val text: String, val pct: Float?)              // target = null — пристроїв не чіпаємо (пошук у мережі)
    var stage by mutableStateOf<Stage?>(null); private set
    var result by mutableStateOf<Pair<String, Boolean>?>(null); private set          // чим скінчилося; true — помилка
    val busy: Boolean get() = stage != null

    val bridgeOld: Boolean get() = newBridge != null && b.online && (none || bridge?.let { compareVersions(it.version, newBridge!!.version) < 0 } == true)
    /** Блок оновлюється по радіо від прошивки 3; 1–2 — перший раз лише по USB. */
    val unitOld: Boolean get() = st.fz.let { f -> f.present && newUnit != null && (f.loader || f.fw >= 3 && f.version.isNotEmpty() && compareVersions(f.version, newUnit!!.version) < 0) }
    val unitUsb: Boolean get() = st.fz.present && !st.fz.loader && st.fz.fw in 1..2

    suspend fun refresh(again: Boolean = false) {
        if (busy || !b.online || !again && askedOf == who && (bridge != null || none)) return
        try { val w = who; bridge = Flash.version(b.base); none = bridge == null; askedOf = w } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }

    private fun run(first: Target?, block: suspend () -> Unit) {
        if (busy) return
        result = null
        stage = Stage(first, s(if (first == null) "upd_look" else "upd_prepare"), null)
        st.scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Throwable) { if ((e as? BridgeError)?.code in setOf("key", "nokey")) askKey = true; result = say(e) to true }
            finally { stage = null; st.fz.again(); refresh(true) }
        }
    }
    private fun say(e: Throwable): String {
        val c = (e as? BridgeError)?.code ?: (e as? BadImage)?.message ?: return s("upd_net")
        return listOf("upd_e_$c", c).firstNotNullOfOrNull { k -> s(k).takeIf { it != k } } ?: s("upd_failed", c)
    }

    fun one(fw: Firmware) = run(fw.target) { flash(fw); result = s("upd_done", name(fw.target), fw.version.ifEmpty { fw.name }) to false }
    /** Спершу міст: нова прошивка бачить і старі, і нові блоки, а стара нового блока на його каналі не чує. */
    fun all() = run(if (bridgeOld) Target.BRIDGE else Target.FZ) {
        val did = ArrayList<String>()
        if (bridgeOld) { flash(newBridge!!); did += name(Target.BRIDGE) + " " + newBridge!!.version; waitUnit() }
        if (unitOld) { flash(newUnit!!); did += name(Target.FZ) + " " + newUnit!!.version }
        result = (if (did.isEmpty()) s("upd_nothing") else s("upd_done", did.joinToString(", "), "").trim()) to false
        if (unitUsb) result = (result!!.first + ". " + s("fze_old_fw")) to false
    }
    /** Головна дія картки: оновити те, що застаріло. */
    fun go() = when { bridgeOld && unitOld -> all(); bridgeOld -> one(newBridge!!); unitOld -> one(newUnit!!); else -> Unit }
    fun file(name: String, data: ByteArray) {
        val fw = try { Images.read(name, data) } catch (e: Exception) { result = say(e) to true; return }
        val what = name(fw.target) + " " + fw.version.ifEmpty { s("upd_nover") }
        st.dialog = { AppDialog(st, s("upd_title"), buttons = { androidx.compose.material3.TextButton({ st.dialog = null; one(fw) }) { Text(s("upd_go")) } }) { Text(s("upd_ask", what, name)) } }
    }
    private fun name(t: Target) = if (t == Target.BRIDGE) s("upd_bridge") else "FZ-1"
    /** Міст щойно перезапустився: блок знаходиться сам за секунду-дві. */
    private suspend fun waitUnit() { stage = Stage(Target.FZ, s("upd_find"), null); for (i in 0 until 12) { runCatching { st.head.noteFz(b.fz()) }; if (st.fz.present) return; delay(700) } }

    private suspend fun flash(fw: Firmware) {
        if (key.isBlank()) throw BridgeError("nokey")
        if (b.recording) throw BridgeError("recording")
        if (st.head.streaming || st.head.running) throw BridgeError("moving")
        val base = b.base; val at = System.currentTimeMillis()
        stage = Stage(fw.target, s("upd_send"), 0f)
        Flash.send(base, fw, key) { p -> stage = Stage(fw.target, s(if (p < 1f) "upd_send" else "upd_write"), p) }
        st.prefs.set("bridgeKey", key); askKey = false
        if (fw.target == Target.BRIDGE) bridge(base, fw, System.currentTimeMillis()) else unit(base, at)
    }

    /** Скільки чекати міст після перезапуску (стенд ставить менше). */
    var limitMs = 90_000L
    private suspend fun bridge(base: String, fw: Firmware, sentAt: Long) {
        stage = Stage(Target.BRIDGE, s("upd_restart"), null)
        var v = Flash.reborn(base, sentAt, limitMs)
        // загальна прошивка починає зі стандартного ключа: повернути мосту той, що був (міст запам’ятає його сам)
        if (v != null && v.defaultKey && key != Flash.DEFAULT_KEY) { for (i in 0 until 4) { if (runCatching { Flash.setKey(base, Flash.DEFAULT_KEY, key) }.getOrDefault(false)) break; delay(1500) } }
        if (v == null || fw.version.isEmpty()) return                                // стара прошивка (відкат) версії не каже
        if (compareVersions(v.version, fw.version) != 0) throw BridgeError("rolled_back")
        // перші 20 с нова прошивка «на пробі»: впала б — завантажувач повернув би попередню
        stage = Stage(Target.BRIDGE, s("upd_check"), null)
        val end = System.currentTimeMillis() + 60_000
        while (v?.trial == true && System.currentTimeMillis() < end) {
            delay(2000)
            runCatching { Flash.version(base) }.getOrNull()?.let { v = it }
            if (compareVersions(v!!.version, fw.version) != 0) throw BridgeError("rolled_back")
        }
        this.bridge = v; none = false                                                // рядок моста вже про нову, хоч блок ще попереду
    }

    private suspend fun unit(base: String, startedAt: Long) {
        var bad = 0
        while (System.currentTimeMillis() - startedAt < 240_000) {
            delay(400)
            val m = try { Flash.unit(base).also { bad = 0 } } catch (e: CancellationException) { throw e } catch (e: Exception) { if (++bad > 25) throw e; continue }
            st.head.noteFz(m)
            val u = m["upd"].obj(); val p = ((u.num("pct") ?: 0.0) / 100).toFloat()
            when (u.str("phase")) {
                "done" -> return
                "fail" -> throw BridgeError("fz_" + u.str("err").ifEmpty { "fail" })
                "wait" -> stage = Stage(Target.FZ, s("upd_find"), null)
                "send" -> stage = Stage(Target.FZ, s("upd_radio"), p)
                "start" -> stage = Stage(Target.FZ, s("upd_start"), null)
            }
        }
        throw BridgeError("fz_no_answer")
    }

    fun online() = run(null) {
        val n = Flash.news(st.prefs.get("updUrl") ?: Flash.NEWS)
        for ((t, f) in n.files) { val have = if (t == Target.BRIDGE) newBridge else newUnit
            if (have == null || compareVersions(have.version, f.first) < 0) { val fw = Flash.fetch(t, f); if (t == Target.BRIDGE) newBridge = fw else newUnit = fw } }
        appNews = if (compareVersions(APP_VERSION, n.app) < 0) n.app to n.page else null
        result = s(if (appNews != null || bridgeOld || unitOld) "upd_news" else "upd_newest") to false
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UpdateCard(st: AppState) {
    val u = st.update; val b = st.bridge; val f = st.fz
    LaunchedEffect(b.base, b.online) { while (true) { u.refresh(); delay(4000) } }
    DisposableEffect(Unit) { f.watching++; onDispose { f.watching-- } }
    Panel(s("upd_title")) {
        @Composable fun Line(name: String, now: String, new: String?, on: Boolean, old: Boolean = false, go: (() -> Unit)?) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(if (!on) Pal.panel3 else if (new != null || old) Pal.amber else Pal.ok))
            Column(Modifier.weight(1f)) {
                Text(name, fontSize = 14.sp, maxLines = 1)
                Text(if (new != null) "$now → $new" else now, color = if (new != null || old) Pal.amber else Pal.dim, fontSize = 12.sp, lineHeight = 15.sp)
            }
            if (go != null && !u.busy) PillButton(s("upd_go"), active = true, pad = 12.dp) { go() }
        }
        Line(s("dev_app"), APP_VERSION, u.appNews?.first, true, go = null)
        val nb = u.newBridge
        Line(s("upd_bridge"), if (!b.online) s("no_bridge") else if (u.none) s("upd_before") else u.bridge?.version ?: "…", nb?.version?.takeIf { u.bridgeOld }, b.online, go = if (u.bridgeOld) ({ u.one(nb!!) }) else null)
        val nf = u.newUnit
        Line("FZ-1", when { !f.present -> s("upd_nofz"); f.loader -> s("fz_loader"); f.version.isNotEmpty() -> f.version; f.fw > 0 -> "fw${f.fw} · " + s("upd_usb"); else -> "…" }, nf?.version?.takeIf { u.unitOld }, f.present, old = u.unitUsb, go = if (u.unitOld) ({ u.one(nf!!) }) else null)
        // ключ — лише коли ще не знаємо його чи він не підійшов
        if (u.askKey || u.key.isBlank() && (u.bridgeOld || u.unitOld)) {
            OutlinedTextField(u.key, { u.key = it.trim(); u.askKey = true }, singleLine = true, enabled = !u.busy, label = { Text(s("upd_key"), fontSize = 12.sp) }, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (u.key.isNotBlank()) u.go() }), modifier = Modifier.fillMaxWidth())
            Text(s("upd_key_h"), color = Pal.faint, fontSize = 11.5.sp, lineHeight = 15.sp)
        }
        val g = u.stage
        if (g != null) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text((when (g.target) { null -> ""; Target.BRIDGE -> s("upd_bridge") + " · "; Target.FZ -> "FZ-1 · " }) + g.text + (g.pct?.let { " · ${(it * 100).toInt()} %" } ?: ""), fontSize = 13.sp)
            UpdateBar(g.pct)
            if (g.target != null) Text(s("upd_power"), color = Pal.amber, fontSize = 12.sp)
        }
        u.result?.let { (t, err) -> Text(t, color = if (err) Pal.amber else Pal.ok, fontSize = 13.sp, lineHeight = 17.sp) }
        if (!u.busy) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (u.bridgeOld && u.unitOld) PillButton(s("upd_all"), active = true) { u.all() }
            FilePick.open?.let { open -> PillButton(s("upd_file"), enabled = b.online, modifier = Modifier.hint(s("upd_file_h"))) { open { n, d -> u.file(n, d) } } }
            PillButton(s("upd_online"), modifier = Modifier.hint(s("upd_online_h"))) { u.online() }
        }
    }
}

/** Смуга ходу: частка відома — заповнюється, ні — смужка м’яко бігає. */
@Composable
private fun UpdateBar(pct: Float?) = androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Pal.panel3)) {
    if (pct != null) Box(Modifier.fillMaxHeight().fillMaxWidth(androidx.compose.animation.core.animateFloatAsState(pct, label = "upd").value.coerceIn(0f, 1f)).clip(RoundedCornerShape(4.dp)).background(Pal.accent))
    else {
        val x = androidx.compose.animation.core.rememberInfiniteTransition(label = "upd").animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1100), androidx.compose.animation.core.RepeatMode.Reverse), label = "upd")
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((maxWidth.toPx() * 0.7f * x.value).toInt(), 0) }.fillMaxHeight().fillMaxWidth(0.3f).clip(RoundedCornerShape(4.dp)).background(Pal.accent))
    }
}
