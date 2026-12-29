// PTZ-пульт (Fomako KC608 Pro та подібні) → програма → міст → голова й камера. Три шляхи пульта: ONVIF (основний —
// пульт знаходить програму пошуком і бере картинку по RTSP; core/Onvif.kt), VISCA по IP (core/PtzServer.kt, розбір —
// core/Visca.kt) і NDI PTZ (core/NdiPtz.kt). Розібрані дії виконуються тими самими засобами, що й екран «Управління»:
// ручка — HeadCtl (плавність, швидкість), зум — HeadCtl, фокус — блоком FZ-1 на об’єктиві (HeadCtl, якщо блок є) або
// відносні кроки камері, як на екранному повзунку; діафрагма, автофокус, баланс білого — команди камері через міст,
// пресети — банки програм голови.
//
// Безпека: загублений «стоп» чи вимкнений пульт не повинні лишити голову їхати вічно — «автостоп» через заданий час
// після останньої команди руху (0 — вимкнено). Короткого «2 с після повтору» більше немає: пульт шле команду, лише коли
// ручку зрушили (буває двічі поспіль), і рух обривався посеред утримання (08.12.2026). Натомість KC608 і під
// час утримання ручки щочверть секунди щось питає: якщо такий пульт замовк — зупиняємо голову за 3 с (PtzPulse).
// Пресети: відновлення дозволене завжди, збереження (воно замінює банк однією точкою) — лише за окремим вимикачем.
package ua.bmpcc.control.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.bmpcc.control.core.CamKnob
import ua.bmpcc.control.core.IRIS_MAX
import ua.bmpcc.control.core.NdiPtz
import ua.bmpcc.control.core.NdiPtzHost
import ua.bmpcc.control.core.NdiPtzListener
import ua.bmpcc.control.core.OnvifHost
import ua.bmpcc.control.core.OnvifServer
import ua.bmpcc.control.core.PtzCmd
import ua.bmpcc.control.core.PtzEngine
import ua.bmpcc.control.core.PtzInfo
import ua.bmpcc.control.core.PtzPulse
import ua.bmpcc.control.core.PtzServer
import ua.bmpcc.control.core.PtzSink
import ua.bmpcc.control.core.PtzText
import ua.bmpcc.control.core.RtspHost
import ua.bmpcc.control.core.RtspListener
import ua.bmpcc.control.core.T
import ua.bmpcc.control.core.str
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

/** Рядок журналу пульта: коли, звідки (протокол, адреса), байти як є, що це означає; ask — це запит, а не команда;
 *  n — скільки разів підряд те саме. */
data class PtzEvent(val at: Long, val tag: String, val from: String, val hex: String, val text: String, val ok: Boolean, val ask: Boolean = false, val n: Int = 1)

/** Журнал пульта у файл (його пише програма на комп’ютері — desktop/FileLog.kt): за ним видно, що саме шле кожна
 *  кнопка пульта й чому рух зупинився. Запити (пульт повторює їх постійно) — не частіше разу на хвилину кожен. */
object PtzLog {
    var sink: ((String) -> Unit)? = null
    private val asked = HashMap<String, Long>()
    private val time = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.ROOT)
    fun line(text: String, at: Long = System.currentTimeMillis()) { val out = sink ?: return; synchronized(time) { out(time.format(java.util.Date(at)) + " " + text) } }
    fun event(e: PtzEvent) {
        if (sink == null) return
        if (e.ask) synchronized(asked) {
            val key = e.tag + e.from.substringBeforeLast(':') + e.text
            if (e.at - (asked[key] ?: 0L) < 60_000) return
            asked[key] = e.at
        }
        line("${e.tag} ${e.from} | ${e.hex} | ${e.text}" + if (e.ok) "" else " | !", e.at)
    }
}

/** Куди ставити сокети й чи захоплений порт: усе, що потрібно екрану «Пристрій». */
/** Швидкості кільця блока FZ-1 від пульта, % його найбільшої: найповільніша (крок 0), звичайна (кнопка без кроку, середина шкали)
 *  і найшвидша (крок 7). Між ними швидкість росте в однакову кількість разів: унизу — тонкий хід, угорі — розгін. */
data class Pace(val lo: Float = 3f, val mid: Float = 35f, val hi: Float = 100f) {
    /** [part] — місце на шкалі пульта 0…1 → частка найбільшої швидкості. */
    fun at(part: Float): Float {
        val p = part.coerceIn(0f, 1f) * 2
        return (if (p < 1f) lo * (mid / lo).pow(p) else mid * (hi / mid).pow(p - 1)) / 100f
    }
    fun save() = "$lo $mid $hi"
    /** Змінили одну — решта поступається, щоб лад не зламався. */
    fun lo(v: Float) = Pace(v, maxOf(v, mid), maxOf(v, hi)); fun mid(v: Float) = Pace(minOf(v, lo), v, maxOf(v, hi)); fun hi(v: Float) = Pace(minOf(v, lo), minOf(v, mid), v)
    companion object {
        const val MIN = 0.5f
        fun read(s: String?): Pace { val v = s?.split(" ")?.mapNotNull { it.toFloatOrNull()?.takeIf { x -> x in MIN..100f } }; return if (v?.size == 3 && v[0] <= v[1] && v[1] <= v[2]) Pace(v[0], v[1], v[2]) else Pace() }
    }
}

class PtzLink(private val st: AppState) : PtzSink {
    private val b get() = st.bridge
    private val scope get() = st.scope
    private val prefs get() = st.prefs

    var on by mutableStateOf(prefs.get("ptzLink") == "1")
        private set
    /** Номер пресета пульта, що відповідає першому банку голови: 0 (стандарт VISCA) або 1. */
    var presetBase by mutableIntStateOf(if (prefs.get("ptzLinkBase") == "0") 0 else 1)
        private set
    var allowStore by mutableStateOf(prefs.get("ptzLinkStore") == "1")
        private set
    var dogSec by mutableIntStateOf(prefs.get("ptzLinkDog")?.toIntOrNull() ?: 60)
        private set

    // ---- NDI: пульт знаходить наше джерело NDI як PTZ-камеру (Mac: його віддає помічник bmpcc-capture — сплиттер або заставка)
    // й керує через NDI замість VISCA (без RTSP: картинку пульт бере з самого NDI). Розбір — core/NdiPtz.kt.
    var ndiOn by mutableStateOf(prefs.get("ptzNdi") == "1")
        private set
    var ndiFlipPan by mutableStateOf(prefs.get("ptzNdiPan") == "1")
        private set
    var ndiFlipTilt by mutableStateOf(prefs.get("ptzNdiTilt") == "1")
        private set
    var ndiName by mutableStateOf("")                     // повна назва нашого джерела в мережі — її шукає пульт
        private set
    var ndiReceivers by mutableIntStateOf(0)              // скільки програм і пультів його приймають
        private set
    var ndiError by mutableStateOf("")
        private set
    var ndiReceived by mutableIntStateOf(0)               // скільки команд NDI PTZ прийшло
        private set
    val ndiAvailable: Boolean get() = NdiPtzHost.backend?.available == true

    // ---- ONVIF: пульт знаходить програму своїм пошуком (SEARCH → ONVIF); картинка на його моніторі — наш потік RTSP
    var onvifOn by mutableStateOf(prefs.get("ptzOnvif") == "1")
        private set
    var onvifOpened by mutableStateOf<List<String>>(emptyList())
        private set
    var onvifFailed by mutableStateOf<List<String>>(emptyList())
        private set
    /** Віддавати пульту картинку (RTSP). Сама по собі не працює — лише разом з ONVIF або VISCA. */
    var videoOn by mutableStateOf(prefs.get("ptzRtsp") == "1")
        private set
    var rtspPort by mutableIntStateOf(0)                  // порт, що справді слухається
        private set
    var rtspViewers by mutableIntStateOf(0)
        private set
    var rtspEncoder by mutableStateOf("")                 // "hw" — апаратний, "sw" — програмний
        private set
    var rtspError by mutableStateOf("")
        private set
    val videoAvailable: Boolean get() = RtspHost.backend?.available == true || prefs.get("ptzDemo") == "1"          // «1» — знімок для інструкції: вигляд на комп’ютері
    /** Коли пульт востаннє щось питав чи наказував і звідки (будь-яким шляхом). */
    var ctrlAt by mutableLongStateOf(0L)
        private set
    var ctrlFrom by mutableStateOf("")
        private set

    val events = mutableStateListOf<PtzEvent>()
    var opened by mutableStateOf<List<String>>(emptyList())
        private set
    var failed by mutableStateOf<List<String>>(emptyList())
        private set
    var ips by mutableStateOf<List<String>>(emptyList())
        private set
    var received by mutableIntStateOf(0)
        private set

    /** Порти, що слухаємо; змінюють лише перевірки (desktop/PtzSim.kt), щоб не займати справжні. */
    var udpPorts: List<Int> = PtzServer.UDP
    var tcpPorts: List<Int> = PtzServer.TCP

    init { PtzText.lang = { Ui.lang } }                                 // журнал — мовою інтерфейсу
    private val pulse = PtzPulse()
    private val engine = PtzEngine(this) { tag, from, hex, text, ok, ask ->
        seen(from); pulse.packet(ipOf(from), ask)
        post(PtzEvent(System.currentTimeMillis(), tag, from, hex, text, ok, ask))
    }
    private val server = PtzServer(engine)
    /** Порти ONVIF (HTTP); перевірки підставляють свої й вимикають оголошення в мережі. */
    var onvifPorts: List<Int> = OnvifServer.PORTS
    var onvifAnnounce = true
    private val onvifHost = object : OnvifHost {
        override val uuid: String by lazy { prefs.get("ptzUuid") ?: java.util.UUID.randomUUID().toString().also { prefs.set("ptzUuid", it) } }
        override val appVersion: String get() = APP_VERSION
        override fun streamUrl(ip: String) = RtspHost.url(ip)
        override fun presetBase() = this@PtzLink.presetBase
        override fun flipPan() = ndiFlipPan
        override fun flipTilt() = ndiFlipTilt
        override fun alive(from: String) = seen(from)
        override fun log(from: String, text: String, ok: Boolean, ask: Boolean) = post(PtzEvent(System.currentTimeMillis(), "ONVIF", from, "", text, ok, ask))
    }
    private val onvif = OnvifServer(this, onvifHost)
    private var seenAt = 0L
    private fun ipOf(from: String) = from.substringAfter('/').let { it.substringBeforeLast(':', it) }
    private fun seen(from: String) {
        val now = System.currentTimeMillis()
        val ip = ipOf(from)
        if (now - seenAt < 900) return
        seenAt = now
        scope.launch { ctrlAt = now; ctrlFrom = ip }
    }

    // ---- налаштування
    fun switchOn(v: Boolean) { on = v; prefs.set("ptzLink", if (v) "1" else "0"); if (v) start() else stop(); videoRefresh(); keepFresh() }
    /** Головний вимикач пульта: оголошення в мережі, ONVIF і (вперше) картинка. */
    fun switchOnvif(v: Boolean) {
        onvifOn = v; prefs.set("ptzOnvif", if (v) "1" else "0")
        if (v && prefs.get("ptzRtsp") == null) { videoOn = true; prefs.set("ptzRtsp", "1") }
        if (v) startOnvif() else stopOnvif()
        videoRefresh(); keepFresh()
    }
    fun switchVideo(v: Boolean) { videoOn = v; prefs.set("ptzRtsp", if (v) "1" else "0"); videoRefresh() }
    fun setBase(v: Int) { presetBase = v; prefs.set("ptzLinkBase", v.toString()) }
    fun setStore(v: Boolean) { allowStore = v; prefs.set("ptzLinkStore", if (v) "1" else "0") }
    var zoomPace by mutableStateOf(Pace.read(prefs.get("ptzPaceZoom"))); private set
    var focusPace by mutableStateOf(Pace.read(prefs.get("ptzPaceFocus"))); private set
    fun setPace(zoom: Boolean, p: Pace) { if (zoom) zoomPace = p else focusPace = p; prefs.set(if (zoom) "ptzPaceZoom" else "ptzPaceFocus", p.save()) }
    /** Який крок пульт тримає зараз (0…1), −1 — ніякого: видно в картці, що саме він шле. */
    var zoomPart by mutableFloatStateOf(-1f); private set
    var focusPart by mutableFloatStateOf(-1f); private set
    fun setDog(v: Int) { dogSec = v; prefs.set("ptzLinkDog", v.toString()); if (v <= 0) { dog?.cancel(); dog = null } else if (moving()) armDog() }
    fun clearLog() { events.clear(); received = 0; ndiReceived = 0 }
    /** Викликається один раз при запуску програми: якщо пульт був увімкнений — слухати знову. */
    fun autostart() { if (prefs.get("ptzDemo") != null) demo() else { if (on) start(); if (onvifOn) startOnvif(); if (ndiOn) ndiRefresh(); videoRefresh(); keepFresh() } }       // ptzDemo — службове: знімок екрана (desktop/Shot.kt)
    /** Програма закривається (чи перевірка закінчилась): відпустити порти. */
    fun shutdown() { stopOnvif(); stop(); RtspHost.backend?.serve(0, null) }

    private fun startOnvif() {
        st.head; st.lens
        onvifHost.uuid                            // створити ідентифікатор тут, а не з потоку сокета
        onvif.start(onvifPorts, onvifAnnounce)
        onvifOpened = onvif.opened; onvifFailed = onvif.failed; ips = PtzServer.localIps()
    }
    private fun stopOnvif() {
        if (drove) stopAll("")
        onvif.stop(); onvifOpened = emptyList(); onvifFailed = emptyList()
    }

    // ---- картинка для монітора пульта (RTSP)
    private val rtspListener = object : RtspListener {
        override fun state(port: Int, viewers: Int, encoder: String, error: String) {
            scope.launch { if (videoWanted) { rtspPort = port; rtspViewers = viewers; rtspEncoder = encoder; rtspError = error; if (port != 0) ips = PtzServer.localIps() } }
        }
    }
    private val videoWanted: Boolean get() = videoOn && (onvifOn || on) && videoAvailable
    /** Привести потік до налаштувань: увімкнений — тримати захоплення відео й слухати порт; ні — відпустити. */
    private fun videoRefresh() {
        val want = videoWanted
        if (!want) { rtspPort = 0; rtspViewers = 0; rtspEncoder = ""; rtspError = "" }
        st.video.wantFeed(want)
        RtspHost.backend?.serve(if (want) RtspHost.PORT else 0, if (want) rtspListener else null)
    }

    // ---- NDI PTZ
    fun switchNdi(v: Boolean) { ndiOn = v; prefs.set("ptzNdi", if (v) "1" else "0"); if (!v && drove) stopAll(""); ndiRefresh(); keepFresh() }

    // стан голови й блока FZ-1 опитують екрани «Управління» і «Зйомка»; коли їх не відкрито, а пульт слухаємо, —
    // підтягуємо самі (раз на 3 с і лише застарілий): інакше фокус пульта не знав би, що блок FZ-1 є
    private var freshJob: Job? = null
    private fun keepFresh() {
        if (!on && !ndiOn && !onvifOn) { freshJob?.cancel(); freshJob = null; return }
        if (freshJob?.isActive == true) return
        freshJob = scope.launch {
            var link: Boolean? = null
            var round = 0
            while (true) {
                if (link != b.online) { if (link != null) PtzLog.line(tr(if (b.online) BRIDGE_ON else BRIDGE_OFF)); link = b.online }
                if (b.online && System.currentTimeMillis() - st.head.statusAt > st.head.pollGap() + 500) runCatching { st.head.poll() }
                if (++round % 5 == 0) network()
                delay(3000)
            }
        }
    }
    /** Адреса комп’ютера могла змінитися (роутер видав іншу, під’єднали кабель): показуємо справжню і слухаємо там пошук камер. */
    private suspend fun network() {
        val now = withContext(Dispatchers.IO) { runCatching { if (onvifOn) onvif.follow() }; PtzServer.localIps() }
        if (now != ips) ips = now
        if (onvifOn && (onvif.opened != onvifOpened || onvif.failed != onvifFailed)) { onvifOpened = onvif.opened; onvifFailed = onvif.failed }
    }
    fun setNdiFlip(pan: Boolean? = null, tilt: Boolean? = null) {
        pan?.let { ndiFlipPan = it; prefs.set("ptzNdiPan", if (it) "1" else "0") }
        tilt?.let { ndiFlipTilt = it; prefs.set("ptzNdiTilt", if (it) "1" else "0") }
    }
    /** Сказати системі, чи потрібне джерело NDI для пульта. Викликають і після зміни відеосеансу: сплиттер роздає — окреме джерело не потрібне. */
    fun ndiRefresh() {
        if (!ndiOn) { ndiName = ""; ndiReceivers = 0; ndiError = "" }
        NdiPtzHost.backend?.configure(ndiOn, if (ndiOn) ndiListener else null)
    }
    private val ndiListener = object : NdiPtzListener {
        override fun command(xml: String) { scope.launch { ndiCommand(xml) } }
        override fun state(name: String, receivers: Int, error: String) { scope.launch { ndiName = name; ndiReceivers = receivers; ndiError = error } }
    }
    /** Команда пульта NDI: розібрати й виконати тими ж засобами, що й VISCA; у журнал — XML як є й що з цим зроблено. */
    private fun ndiCommand(xml: String) {
        if (!ndiOn) return
        ctrlAt = System.currentTimeMillis(); ctrlFrom = "NDI"
        for (c in NdiPtz.parse(xml, NdiPtz.Opts(ndiFlipPan, ndiFlipTilt))) {
            val why = apply(c)
            ndiReceived++
            add(PtzEvent(System.currentTimeMillis(), "NDI", "", xml.trim(), c.text() + (why?.let { " → $it" } ?: ""), why == null))
        }
    }

    private fun start() {
        st.head; st.lens                          // створюємо пульт голови й об’єктива тут, у головному потоці, а не з потоку сокета
        server.start(udpPorts, tcpPorts)
        opened = server.opened; failed = server.failed; ips = PtzServer.localIps()
    }
    private fun stop() {
        if (drove) stopAll("")
        server.stop(); opened = emptyList(); failed = emptyList()
    }

    // ---- журнал (з потоків сокетів — у головний потік)
    private fun post(e: PtzEvent) { scope.launch { add(e) } }
    private fun add(e: PtzEvent) {
        received++
        PtzLog.event(e)
        // запити пульт повторює постійно — один рядок на кожен, щоб не витісняли команди
        val i = if (e.ask) events.indexOfFirst { it.ask && it.tag == e.tag && it.text == e.text } else -1
        if (i >= 0) { events[i] = events[i].copy(at = e.at, hex = e.hex, n = events[i].n + 1); return }
        val f = events.firstOrNull()
        if (f != null && f.tag == e.tag && f.text == e.text && e.at - f.at < 3000) events[0] = f.copy(at = e.at, hex = e.hex, n = f.n + 1)
        else { events.add(0, e); while (events.size > 40) events.removeAt(events.size - 1) }
    }
    private fun note(text: String, ok: Boolean = false) = add(PtzEvent(System.currentTimeMillis(), "PTZ", "", "", text, ok))

    /** Знімок для екрана: умовні дані, щоб показати журнал без пульта (desktop/Shot.kt). */
    fun demo() {
        val now = System.currentTimeMillis()
        opened = listOf("UDP 52381", "UDP 1259", "UDP 5678", "TCP 5678", "TCP 1259"); failed = emptyList(); ips = listOf("192.168.1.20")
        on = true; received = 214
        onvifOn = true; videoOn = true; onvifOpened = listOf("HTTP 8899", "HTTP 80", "UDP 3702"); onvifFailed = emptyList()
        val fresh = prefs.get("ptzDemo") == "2"                 // "2" — пульт ще не під’єднаний: видно інструкцію
        rtspPort = RtspHost.PORT; rtspViewers = if (fresh) 0 else 1; rtspEncoder = "hw"; rtspError = ""; ctrlAt = if (fresh) 0L else now; ctrlFrom = if (fresh) "" else "192.168.1.60"
        events.clear()
        events += listOf(
            PtzEvent(now, "UDP 52381", "192.168.1.60:60214", "01 00 00 09 00 00 00 5A 81 01 06 01 0A 08 02 01 FF", PtzCmd.Drive(0.42f, 0.4f).text(), true, n = 37),
            PtzEvent(now - 900, "UDP 52381", "192.168.1.60:60214", "01 00 00 06 00 00 00 59 81 01 04 07 25 FF", PtzCmd.Zoom(0.75f).text(), true),
            PtzEvent(now - 4200, "UDP 52381", "192.168.1.60:60214", "01 10 00 05 00 00 00 58 81 09 06 12 FF", tr(T("запит: положення голови", "asks: head position", "запрос: положение головы")), true, true, 12),
            PtzEvent(now - 7000, "UDP 52381", "192.168.1.60:60214", "01 00 00 09 00 00 00 57 81 01 06 02 18 14 00 00 00 00 00 00 FF", tr(T("абсолютне наведення голови", "absolute head position", "абсолютное наведение головы")) + " → " + s("ptz_unsupported"), false),
            PtzEvent(now - 9000, "UDP 52381", "192.168.1.60:60214", "01 00 00 07 00 00 00 56 81 01 04 3F 02 02 FF", PtzCmd.PresetRecall(2).text(), true),
        )
    }

    // ---- те, що вміє PtzSink
    private var drove = false
    private var lastPan = 0f; private var lastTilt = 0f; private var lastZoom = 0f
    private var focusV = 0f
    private var nearing = false                      // «ближче» їде до ближньої межі командою «у положення»
    @Volatile private var focusLimit = 0f            // ближня межа фокуса, задана пультом (до перезапуску програми)
    private var lastPreset = 0
    private var irisAt = 0L

    override fun info(): PtzInfo = PtzInfo(
        panDeg = st.head.panNow, tiltDeg = st.head.tiltNow,
        // крутить блок FZ-1 — положення його кілець (частка між межами), крутить камера — що повідомляє вона
        zoom = (if (st.lens.zoomByUnit) st.head.fzPos("zoom") else null) ?: (b.num(0, 8) ?: 0.0).toFloat(),
        focus = (if (st.lens.focusByFz) st.head.fzPos("focus") else null) ?: (b.num(0, 0) ?: 0.0).toFloat(), lastPreset = lastPreset,
        gain = knobPos(CamKnob.GAIN), shutter = knobPos(CamKnob.SHUTTER), iris = b.num(0, 3)?.let { ((1.0 - it.coerceIn(0.0, 1.0)) * IRIS_MAX).roundToInt() } ?: 0,
        rGain = knobPos(CamKnob.RGAIN), bGain = knobPos(CamKnob.BGAIN), sharp = knobPos(CamKnob.SHARP),
        zoomTo = if (st.lens.zoomByUnit) st.head.fzPos("zoom") != null else st.lens.camCanZoom == true,
        zoomKnown = if (st.lens.zoomByUnit) st.head.fzPos("zoom") != null else b.num(0, 8) != null,
        focusKnown = if (st.lens.focusByFz) st.head.fzPos("focus") != null else b.num(0, 0) != null,
        headMoving = lastPan != 0f || lastTilt != 0f || st.head.running, zoomMoving = st.lens.turning("zoom"), focusMoving = st.lens.turning("focus"), focusLimit = focusLimit,
        irisPart = b.num(0, 3)?.let { (1.0 - it.coerceIn(0.0, 1.0)).toFloat() } ?: 0.5f,
        gainPart = knobScale(CamKnob.GAIN).lastIndex.let { top -> if (top > 0 && knobValue(CamKnob.GAIN) != null) knobPos(CamKnob.GAIN) / top.toFloat() else 0.5f },
    )

    // ---- ручки пульта: щаблі ручки у значеннях камери, у напрямі «більше» — підсилення (ISO чи dB), витримка від довгої
    // до короткої, «червоне» — тепліше (K вгору), «синє» — холодніше (K вниз), різкість 0–3
    private fun knobScale(k: CamKnob): List<Double> = when (k) {
        CamKnob.GAIN -> b.camModel.let { m -> m.iso.ifEmpty { m.gain }.map { it.toDouble() } }
        CamKnob.SHUTTER -> if (b.angleMode()) angleList(b).sortedDescending() else speedList(b).map { it.toDouble() }
        CamKnob.RGAIN -> kelvinList(b).map { it.toDouble() }
        CamKnob.BGAIN -> kelvinList(b).map { it.toDouble() }.reversed()
        CamKnob.SHARP -> listOf(0.0, 1.0, 2.0, 3.0)
    }
    /** Що зараз у камери на цій ручці; null — камера ще не повідомила. */
    private fun knobValue(k: CamKnob): Double? = when (k) {
        CamKnob.GAIN -> if (b.camModel.iso.isNotEmpty()) b.num(1, 14) else b.num(1, 13)
        CamKnob.SHUTTER -> if (b.angleMode()) b.num(1, 11)?.div(100) else b.num(1, 12)
        CamKnob.RGAIN, CamKnob.BGAIN -> b.num(1, 2, 0)
        CamKnob.SHARP -> b.num(1, 8)
    }
    private fun knobPos(k: CamKnob): Int {
        val v = knobValue(k) ?: return 0
        val l = knobScale(k)
        return l.indices.minByOrNull { abs(l[it] - v) } ?: 0
    }
    private fun knobWrite(k: CamKnob, v: Double) {
        when (k) {
            CamKnob.GAIN -> if (b.camModel.iso.isNotEmpty()) b.set(1, 14, v) else b.set(1, 13, v)
            CamKnob.SHUTTER -> if (b.angleMode()) b.set(1, 11, (v * 100).roundToInt().toDouble()) else b.set(1, 12, v)
            CamKnob.RGAIN, CamKnob.BGAIN -> b.setField(1, 2, 0, v)
            CamKnob.SHARP -> b.set(1, 8, v)
        }
    }
    private fun knobStep(k: CamKnob, dir: Int) {
        val l = knobScale(k); val cur = knobValue(k)
        if (cur == null || l.isEmpty()) { note(s("ptz_value_unknown", k.title)); return }        // крок від невідомого збив би камеру
        val up = if (l.last() >= l.first()) 1.0 else -1.0                                       // куди ростуть значення вздовж ручки
        val j = if (dir > 0) l.indexOfFirst { (it - cur) * up > 1e-6 } else l.indexOfLast { (it - cur) * up < -1e-6 }
        knobWrite(k, l[if (j >= 0) j else if (dir > 0) l.lastIndex else 0])
    }

    /** Відмова пресетові — пультові (він її не показує) і на екран: інакше незрозуміло, чому голова стоїть чи програма не стерлася. */
    private fun refuse(c: PtzCmd, why: String): String { scope.launch { st.say(s("ptz_says", c.text() + " — " + why), true) }; return why }
    /** Викликають потоки сокетів: перевіряє, чи можна, і лишає виконання головному потокові. null — прийнято. */
    override fun apply(c: PtzCmd): String? {
        if (c is PtzCmd.Unsupported) return s("ptz_unsupported")
        if (c == PtzCmd.StopAll) { scope.launch { stopAll("") }; return null }
        if (c == PtzCmd.CancelMove) {
            if (!st.lens.going("zoom") && !st.lens.going("focus")) return s("ptz_nothing")
            scope.launch { st.lens.rest("zoom"); st.lens.rest("focus") }; return null
        }
        if (c is PtzCmd.FocusLimit) { focusLimit = c.pos.coerceIn(0f, 1f); return null }
        if (c is PtzCmd.ZoomTo) { if (st.lens.zoomByUnit) { if (st.head.fzPos("zoom") == null) return s("ptz_nolimits") } else if (st.lens.camCanZoom != true) return s("ptz_no_zoomto") }
        if (c is PtzCmd.FocusTo && st.lens.focusByFz && st.head.fzPos("focus") == null) return s("ptz_nolimits")
        val headCmd = c is PtzCmd.Drive || c is PtzCmd.PresetRecall || c is PtzCmd.PresetSet || c is PtzCmd.PresetReset ||
            (c is PtzCmd.Zoom || c is PtzCmd.ZoomTo) && st.lens.zoomByUnit || (c is PtzCmd.Focus || c is PtzCmd.FocusTo) && st.lens.focusByFz      // кільця крутить блок — камера не потрібна
        // «стоп» пускаємо завжди — навіть якщо міст пропав: інакше пульт не зупинить те, що вже їде
        val stopping = (c is PtzCmd.Drive && c.pan == 0f && c.tilt == 0f) || (c is PtzCmd.Zoom && c.v == 0f) || (c is PtzCmd.Focus && c.v == 0f)
        if (!stopping) {
            if (!b.online) return s("ptz_off_bridge")
            if (!headCmd && b.info.ble != "connected") return s("ptz_off_cam")
        }
        when (c) {
            is PtzCmd.PresetRecall, is PtzCmd.PresetSet, is PtzCmd.PresetReset -> {
                val i = (when (c) { is PtzCmd.PresetRecall -> c.n; is PtzCmd.PresetSet -> c.n; else -> (c as PtzCmd.PresetReset).n }) - presetBase
                if (c !is PtzCmd.PresetRecall && !allowStore) return refuse(c, s("ptz_store_off"))
                if (i !in 0 until HeadCtl.BANKS) return refuse(c, s("ptz_preset_range", presetBase, presetBase + HeadCtl.BANKS - 1))
                if (c is PtzCmd.PresetRecall && st.head.surelyEmpty(i)) return refuse(c, s("ptz_preset_empty", i + 1))      // порожню програму міст не пустить
            }
            else -> {}
        }
        scope.launch { run(c) }
        return null
    }

    private fun run(c: PtzCmd) {
        when (c) {
            is PtzCmd.Drive -> drive(c.pan, c.tilt)
            // крок пульта для блока FZ-1 — частка його швидкості з налаштувань; камері й пультам зі своєю шкалою — як прийшло
            is PtzCmd.Zoom -> { zoomPart = if (c.v == 0f) -1f else c.part; zoom(if (c.part >= 0f && st.lens.zoomByUnit) sign(c.v) * zoomPace.at(c.part) else c.v) }
            is PtzCmd.Focus -> { focusPart = if (c.v == 0f) -1f else c.part; focus(if (c.part >= 0f && st.lens.focusByFz) sign(c.v) * focusPace.at(c.part) else c.v) }
            is PtzCmd.FocusTo -> focusTo(c.pos)
            is PtzCmd.ZoomTo -> zoomTo(c)
            // автофокус у камери — лише «одним натиском»: і кнопка AUTO FOCUS пульта (режим «авто» чи перемикач) фокусує
            is PtzCmd.FocusMode -> if (c.auto != false) autofocus()
            PtzCmd.FocusOnePush -> autofocus()
            is PtzCmd.Iris -> { val now = System.currentTimeMillis(); if (now - irisAt >= 60) { irisAt = now; b.irisStep(-c.dir) } }   // dir +1 — відкрити = менше f
            PtzCmd.IrisAuto -> b.trigger(0, 5)
            is PtzCmd.IrisTo -> b.irisSetLevel(c.pos.coerceIn(0, IRIS_MAX) / IRIS_MAX.toDouble())
            is PtzCmd.Step -> knobStep(c.knob, c.dir)
            is PtzCmd.SetPos -> knobScale(c.knob).let { l -> if (l.isNotEmpty()) knobWrite(c.knob, l[c.pos.coerceIn(0, l.lastIndex)]) }
            PtzCmd.WbOnePush -> b.trigger(1, 3)
            is PtzCmd.WbKelvin -> b.set(1, 2, c.k.coerceIn(b.limits.kelvinMin, b.limits.kelvinMax).toDouble(), b.num(1, 2, 1) ?: 0.0)
            is PtzCmd.ExposureTo -> exposure(c)
            is PtzCmd.PresetRecall -> {
                rest = hypot(lastPan, lastTilt); called = System.nanoTime(); lastPan = 0f; lastTilt = 0f; calm()
                lastPreset = c.n; drove = true
                st.head.runBank(c.n - presetBase) { e ->                         // номер на пульті й банк — різні числа, якщо лік з нуля
                    if (e == null) note(s("ptz_ran", c.n, c.n - presetBase + 1), true) else s("ptz_ran_not", c.n, st.head.progError(e)).let { note(it); st.say(s("ptz_says", it), true) }
                }
            }
            is PtzCmd.PresetSet -> store(c.n - presetBase, false)
            is PtzCmd.PresetReset -> store(c.n - presetBase, true)
            PtzCmd.StopAll -> stopAll("")
            is PtzCmd.Unsupported, is PtzCmd.FocusLimit, PtzCmd.CancelMove -> {}      // їх виконує apply()
        }
    }

    /** Експозиція «вручну» від пульта NDI: діафрагма (світло), підсилення (ISO чи dB — за моделлю) й витримка (від найдовшої до найкоротшої). */
    private fun exposure(c: PtzCmd.ExposureTo) {
        fun put(k: CamKnob, part: Float) = knobScale(k).let { l -> if (l.isNotEmpty()) knobWrite(k, l[(part.coerceIn(0f, 1f) * l.lastIndex).roundToInt()]) }
        c.iris?.let { b.irisSetLevel(it.toDouble()) }
        c.gain?.let { put(CamKnob.GAIN, it) }
        c.shutter?.let { sh ->
            if (b.angleMode()) put(CamKnob.SHUTTER, sh)
            else {                                              // витримка в «1/x»: x від найдовшої до найкоротшої, плавно за логарифмом
                val lo = b.shutterMin().toDouble(); val hi = b.limits.shutterMax.toDouble()
                if (hi > lo) b.set(1, 12, (lo * (hi / lo).pow(sh.coerceIn(0f, 1f).toDouble())).roundToInt().toDouble())
            }
        }
    }

    // KC608, коли ручку відпустили, шле «стоп» чотири рази поспіль (що 0,12 с): повтори не мають обірвати пресет, натиснутий одразу
    // після ручки. Окремий «стоп» — чиясь кнопка «Стоп» (ONVIF, Companion, vMix): він зупиняє й програму голови. Пульт, що й у спокої
    // весь час шле «стоп», програм не обриває.
    private var letGo = System.nanoTime() - TAIL_NS; private var stopAt = letGo; private var idleStops = 0
    private fun lone(): Boolean {
        val now = System.nanoTime()
        if (now - letGo < TAIL_NS || now - called < 400_000_000L) return false      // хвіст ручки; «стоп», що пульт сам додає до пресета
        if (now - stopAt > 5_000_000_000L) idleStops = 0
        stopAt = now
        if (!st.head.engaged) { if (idleStops < 99) idleStops++; return false }
        return idleStops < 5
    }
    // Пресет натиснули, ще не докінця відпустивши ручку: решта її ходу до центра (швидкості спадають, далі «стоп») — не команда
    private var rest = 0f; private var called = System.nanoTime() - TAIL_NS
    private fun leftover(pan: Float, tilt: Float): Boolean {
        if (rest == 0f) return false
        val v = hypot(pan, tilt)
        if (v == 0f) { rest = 0f; letGo = System.nanoTime(); return true }
        if (v <= rest && System.nanoTime() - called < 1_000_000_000L) { rest = v; return true }
        rest = 0f; return false
    }
    private fun drive(pan: Float, tilt: Float) {
        val head = st.head
        drove = true
        if (leftover(pan, tilt)) return
        val same = pan == lastPan && tilt == lastTilt
        if (pan == 0f && tilt == 0f) {
            if (same) { if (lone()) { head.halt(); note(s("ptz_prog_stop"), true) }; return }
            letGo = System.nanoTime()
            lastPan = 0f; lastTilt = 0f
            head.x = 0f; head.y = 0f
            head.release()                                      // зум і фокус, якщо їх тримають, ідуть далі самі
            calm()
            return
        }
        if (same && head.moving) { armDog(); return }           // пульт повторює те саме
        lastPan = pan; lastTilt = tilt
        head.x = pan; head.y = -tilt
        head.begin(); armDog(); watchPulse()
    }

    // зум і фокус — тим, що вибрано в «Об’єктив» (Lens.kt): блоком FZ-1 чи камерою
    private var zoomSaid = ""
    private fun zoom(v: Float) {
        drove = true
        if (v == 0f && lastZoom == 0f) st.lens.rest("zoom")      // їхав у положення — «стоп» спиняє й це
        if (v == lastZoom && (v == 0f || st.lens.zooming)) { if (v != 0f) armDog(); return }   // зупинили тут — повтор пульта почне знову
        lastZoom = v
        if (v != 0f && !st.lens.zoomByUnit && st.lens.camCanZoom == false && zoomSaid != st.lens.name) { zoomSaid = st.lens.name.orEmpty(); note(s("ptz_no_powerzoom")) }
        st.lens.zoom(v)
        if (v == 0f) calm() else armDog()
    }

    private fun focus(v: Float) {
        if (v == 0f) { focusV = 0f; nearing = false; st.lens.stopFocus(); calm(); return }
        drove = true
        if (v == focusV && (st.lens.focusing || nearing)) { armDog(); return }       // пульт повторює те саме; рух зупинили — почати знову
        focusV = v
        // ближню межу задано — «ближче» їде командою «у положення»: там кільце стане саме
        nearing = v < 0f && focusLimit > 0f && st.lens.focusByFz && st.head.fzPos("focus") != null
        if (nearing) st.lens.goTo("focus", focusLimit, -v) else st.lens.focus(v, kick = true)                                   // ручка пульта шле «далі» й «стоп» майже разом
        armDog()
    }

    private var afAt = 0L
    private fun autofocus() {
        val now = System.currentTimeMillis()
        if (now - afAt < 400) return                                    // KC608 на кожен натиск шле команду двічі
        afAt = now
        if (focusV != 0f) { focusV = 0f; st.lens.stopFocus(); calm() }
        if (st.af.led) st.af.again()                                    // голова когось веде — навести на нього ж і тримати далі
        else when (st.af.phase) {
            "track", "lost" -> st.af.again()                            // програма веде предмет — навести на нього ж, а не кинути його заради AF камери
            "search" -> {}                                              // саме наводить
            else -> b.trigger(0, 1)
        }
    }

    /** Фокус «у положення» (0 — близько, 1 — далеко): блок FZ-1 з межами фокуса — його кільцем, інакше — камері. */
    private fun focusTo(pos: Float) {
        val p = pos.coerceIn(focusLimit, 1f)
        focusV = 0f; nearing = false; calm()
        if (st.lens.focusByFz) st.lens.goTo("focus", p, focusPace.hi / 100f) else b.set(0, 0, p.toDouble())
    }
    /** Зум «у положення» (0 — найширше, 1 — найближче): блок FZ-1 — своїм кільцем, моторний об’єктив — камерою. */
    private fun zoomTo(c: PtzCmd.ZoomTo) {
        val p = c.pos.coerceIn(0f, 1f)
        lastZoom = 0f; zoomPart = -1f; calm()
        val part = (if (c.sec > 0f) st.fz.partFor(0, abs(p - (st.head.fzPos("zoom") ?: p)), c.sec) else null) ?: if (c.part >= 0f) zoomPace.at(c.part) else zoomPace.hi / 100f
        if (st.lens.zoomByUnit) st.lens.goTo("zoom", p, part) else { st.lens.stopZoom(); b.set(0, 8, p.toDouble()) }
    }

    private fun store(i: Int, clearOnly: Boolean) {
        val done = st.head.storePlace(i, clearOnly)      // де голова стоїть — рахуємо зараз, хоч би скільки збереження чекало черги
        // чим скінчилось — і в журнал, і на екран: до 25.12.2026 стирання з пульта нічого не показувало, а номер був не той (пульт рахує з 1, ми — з 0)
        fun tell(text: String, ok: Boolean) { note(text, ok); st.say(s("ptz_says", text), !ok) }
        scope.launch {
            done.await().onSuccess { was -> tell(s(if (!clearOnly) { if (was > 1) "ptz_stored_over" else "ptz_stored" } else if (was == 0) "ptz_cleared0" else "ptz_cleared", i + presetBase, i + 1), true) }
                .onFailure { tell(s("ptz_ran_not", i + presetBase, st.head.progError(it)), false) }
        }
    }

    // ---- автостоп: відлік від останньої команди руху
    private var dog: Job? = null
    private fun moving() = lastPan != 0f || lastTilt != 0f || lastZoom != 0f || focusV != 0f
    private fun armDog() {
        dog?.cancel()
        if (dogSec <= 0) return
        dog = scope.launch { delay(dogSec * 1000L); stopAll(s("ptz_dog_stop")) }
    }
    /** Пульт, що весь час щось питає, замовк, поки голова їде, — його вимкнули або пропала мережа: зупиняємо одразу. Рахуємо
     *  свої кроки, а не годинник: якщо пригальмувала сама програма, це не тиша. Зум і фокус не чіпаємо — чи питає пульт,
     *  поки тримають їхні кнопки, невідомо (у журналі два довгі натиски фокуса — обидва без запитів). */
    private var pulseJob: Job? = null
    private fun watchPulse() {
        if (pulseJob?.isActive == true) return
        pulseJob = scope.launch {
            var was = pulse.beats; var quiet = 0
            while (lastPan != 0f || lastTilt != 0f) {
                delay(250)
                val now = pulse.beats
                if (now < 0 || now != was || lastZoom != 0f || focusV != 0f) { was = now; quiet = 0; continue }
                quiet += 250
                if (quiet >= PtzPulse.MUTE_MS) { stopAll(s("ptz_mute_stop")); break }
            }
        }
    }
    private fun calm() { if (!moving()) { dog?.cancel(); dog = null } }

    fun stopAll(why: String) {
        val lensMoving = lastZoom != 0f || focusV != 0f; val headMoving = lastPan != 0f || lastTilt != 0f
        lastPan = 0f; lastTilt = 0f; lastZoom = 0f; focusV = 0f
        dog?.cancel(); dog = null
        zoomPart = -1f; focusPart = -1f; nearing = false
        if (lensMoving) { st.lens.stopZoom(); st.lens.stopFocus() } else { st.lens.rest("zoom"); st.lens.rest("focus") }
        if (drove && (headMoving || !lensMoving)) st.head.halt()     // вели лише зум — програма голови йде далі; стеження головою, якщо воно ввімкнене, триває: замовк лише пульт
        if (why.isNotEmpty()) { note(why); st.say(s("dev_ptz") + ": " + why, true) }
    }

    private companion object {
        const val TAIL_NS = 700_000_000L                       // повтори «стоп» після ручки: у журналі KC608 — 0,36 с
        val BRIDGE_ON = T("міст: зв’язок відновлено", "bridge: the connection is back", "мост: связь восстановлена")
        val BRIDGE_OFF = T("міст: зв’язок пропав", "bridge: the connection is lost", "мост: связь пропала")
    }
}
