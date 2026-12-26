// Живе відео на вкладці «Зйомка». Джерела — усе, куди може бути під’єднана камера: карти Blackmagic DeckLink (SDI/HDMI),
// USB-пристрої захоплення й веб-камери, віртуальні камери; на телефоні — камери самого телефона й USB-захоплення.
// Саме захоплення — своє на кожній системі (VideoHost.backend), тут спільне: вибір пристрою й режиму, стани, картинка.
// Пристрій відкривається лише коли його вибрали й лише поки відкрита вкладка (і ще кілька секунд після) — щоб не
// тримати карту, коли відео ніхто не дивиться: вона може бути потрібна іншій програмі. Виняток — програмний сплиттер
// («роздавати по NDI»): тоді пристрій тримаємо весь час роботи програми, а його сигнал беруть інші.
package ua.bmpcc.control.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.bmpcc.control.core.EyeShot
import ua.bmpcc.control.core.Prefs
import ua.bmpcc.control.core.Turn

/** Режим входу пристрою (формат). Порожній перелік — вибирати нічого. */
data class VideoMode(val id: String, val label: String)

/** Пристрій (чи його вхід), з якого можна брати зображення. */
data class VideoDevice(
    val id: String, val kind: String, val name: String, val port: String = "",
    val busy: Boolean = false,                  // захоплений іншою програмою
    val shared: Boolean = false,                // камеру тримає ще хтось (формат не міняємо)
    val modes: List<VideoMode> = emptyList(),
) {
    val title: String get() = if (port.isEmpty()) name else "$name · $port"
}

/** Рівні звуку джерела по каналах: дБ від повної шкали (0 — межа, −120 — тиша); приходять ~20 разів на секунду. [zero] — у сигналі
 *  рівно нуль уже кілька секунд: це не «тихо», а «звуку немає»; [first] — перший канал пари, що йде в ефір. */
class AudioLevels(val peak: FloatArray, val rms: FloatArray, val first: Int, val zero: Boolean, val error: String, val at: Long = System.nanoTime()) {
    val fresh: Boolean get() = System.nanoTime() - at < 600_000_000L
}
/** Звуковий вхід комп’ютера, який можна взяти замість звуку з відеосигналу. */
data class AudioInput(val id: String, val name: String)
/** Чим обробляються кадри (порожнє [gpu] — процесором) і скільки мілісекунд іде на кадр. */
data class VideoEngine(val gpu: String, val ms: Float)

/** Програмний сплиттер: сигнал відкритого пристрою йде далі джерелом NDI. */
data class VideoShare(val name: String = "", val receivers: Int = 0, val error: String = "")

/** Відкритий пристрій: стан і картинка. Усе, що змінюється, — стани Compose. */
interface VideoSession {
    val state: String                           // starting | permission | running | nosignal | error
    val error: String                           // код помилки: busy, denied, gone, mode, input, start, nocapture, ndilib
    val format: String                          // що реально приходить, напр. «1920×1080 · 25»
    val stats: String get() = ""                // «прийшло → показано» кадрів за секунду, напр. «25 → 24» (порожньо — не міряємо)
    val aspect: Float                           // ширина / висота кадру (0 — ще невідомо)
    @Composable fun Picture(modifier: Modifier, fill: Boolean)
    val share: VideoShare? get() = null         // не null — сеанс роздає сигнал по NDI
    fun preview(on: Boolean) {}                 // чи видно картинку (роздавання триває й без неї)
    val fitsWidth: Boolean get() = false         // сам просить картинку рівно такої ширини, як її показано (вибирати нічого)
    // Обробка картинки одна на всіх: вікно, ефір (NDI) і монітор пульта отримують той самий кадр — що видно, те й в ефірі
    val processes: Boolean get() = false
    fun process(denoise: Int, vibrance: Int) {}  // шумодав 0 — вимкнено, 1…3; барвистість −100…100
    fun compare(on: Boolean) {}                  // показати у вікні кадр без обробки (порівняти); ефіру не стосується
    val engine: VideoEngine? get() = null
    val levels: AudioLevels? get() = null        // звук джерела; null — ще не було (чи система не вміє)
    val hasSound: Boolean get() = false          // сеанс уміє звук: рівні, вибір джерела, прослуховування
    fun sound(source: String, first: Int, listen: Boolean, volume: Int) {}
    val canSee: Boolean get() = false            // дає дрібні кадри для «зору» голови (HeadSight.kt)
    fun eye(hz: Int, sink: ((EyeShot) -> Unit)?) {}      // скільки таких кадрів за секунду (0 — не треба); sink — у чужому потоці
    val assists: Boolean get() = false           // вміє підказки операторові поверх картинки (Assist.kt) — лише у вікні, не в ефірі
    fun assist(a: Assist) {}
    val analyzer: RoiAnalyzer? get() = null      // вимірює різкість зони й стежить за предметом — основа автофокуса по зоні (Af.kt); null — не вміє
    val follower: RoiAnalyzer? get() = null      // веде рамку об’єкта для стеження головою (HeadFollow.kt); свій, бо фокус може тримати інше; null — не вміє
    fun close()
}

interface VideoBackend {
    val canSee: Boolean get() = false            // сеанси вміють давати кадри для «зору» голови (VideoSession.eye)
    suspend fun devices(): List<VideoDevice>
    fun open(device: VideoDevice, mode: String, maxWidth: Int): VideoSession
    val hint: String get() = "v_pick_hint"       // підказка під «Оберіть пристрій»: що саме є в переліку на цій системі
    fun onListChanged(cb: () -> Unit) {}         // перелік чи режими змінилися самі (Android: режими USB; Mac: знайдено NDI)
    fun canShare(device: VideoDevice): Boolean = false                                       // є програмний сплиттер
    val canAssist: Boolean get() = false                                                      // малює зебру, підсвічування різкого й псевдоколір у вікні
    val canGrade: Boolean get() = false                                                       // можна міняти барвистість картинки
    fun audioInputs(): List<AudioInput> = emptyList()                                         // звукові входи комп’ютера (з останнього переліку)
    val canFaces: Boolean get() = false                                                       // вміє шукати обличчя (фокус на обличчя)
    val canFollow: Boolean get() = false                                                      // дає кадри для стеження головою (VideoSession.follower)
    fun openShared(device: VideoDevice, mode: String, maxWidth: Int): VideoSession = open(device, mode, maxWidth)
}

object VideoHost {
    var backend: VideoBackend? = null           // задає програма кожної системи під час запуску
    /** Перед виходом з програми: false — наш сигнал NDI хтось приймає, тож спершу питаємо (вийде за кнопкою — [exit]). */
    var mayExit: ((exit: () -> Unit) -> Boolean)? = null
}

/** Вибір джерела й режиму та життя сеансу захоплення; живе в AppState. */
class VideoCtl(private val prefs: Prefs, private val scope: CoroutineScope) {
    var devices by mutableStateOf<List<VideoDevice>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var listed by mutableStateOf(false); private set       // перелік уже отримано хоч раз
    var session by mutableStateOf<VideoSession?>(null); private set
    /** Чи поверталась голова між двома кадрами (HeadCtl.turn): рамки фокуса й стеження їдуть разом із картинкою. Задає AppState. */
    var turn: ((Long, Long) -> Turn?)? = null
    var deviceId by mutableStateOf(prefs.get("videoDev") ?: ""); private set      // порожньо — відео вимкнено
    var quality by mutableStateOf(prefs.get("videoQ")?.toIntOrNull() ?: 1280); private set
    var fill by mutableStateOf(prefs.get("videoFill") == "1"); private set
    var grid by mutableStateOf(prefs.get("videoGrid") != "0"); private set
    var denoise by mutableStateOf(prefs.get("videoNr")?.toIntOrNull()?.coerceIn(0, 3) ?: 0); private set   // шумодав: 0 — вимк.
    var vibrance by mutableStateOf(prefs.get("videoVib")?.toIntOrNull()?.coerceIn(-100, 100) ?: 0); private set   // барвистість: 0 — без змін
    var assist by mutableStateOf(Assist.load(prefs.get("assist"))); private set              // зебра, підсвічування різкого, псевдоколір — у вікні
    var compare by mutableStateOf(false); private set                                       // у вікні — кадр без обробки, щоб порівняти
    var audioInputs by mutableStateOf<List<AudioInput>>(emptyList()); private set
    var audioSource by mutableStateOf(prefs.get("audioSrc") ?: "embedded"); private set     // embedded | none | dev:<вхід>
    var audioFirst by mutableStateOf(prefs.get("audioPair")?.toIntOrNull()?.coerceIn(0, 14) ?: 0); private set   // перший канал пари, що йде в ефір
    var listen by mutableStateOf(false); private set                                        // слухати на цьому комп’ютері (щоразу вмикають наново)
    var volume by mutableStateOf(prefs.get("audioVol")?.toIntOrNull()?.coerceIn(0, 100) ?: 70); private set
    var share by mutableStateOf(prefs.get("videoShare") == "1"); private set               // роздавати по NDI (де можна)
    var feed by mutableStateOf(false); private set          // картинку просить пульт (RTSP): сеанс тримаємо й без вкладки «Зйомка»
    private var modeRev by mutableStateOf(0)
    private var again = false
    private var visible = false
    private var sounding = false                              // відкрита вкладка «Звук»: картинка не потрібна, а рівні — так
    private var seeing = false                                // відкрита програма руху голови: за картинкою програма знає, де голова
    private var focusing = false                              // слідкуючий фокус увімкнено: кадри потрібні йому на будь-якій вкладці
    private var following = false                             // голова веде об’єкт (HeadFollow.kt): кадри потрібні й тут
    private val needed: Boolean get() = visible || feed || sounding || seeing || focusing || following
    private val framed: Boolean get() = visible || focusing || following
    private var stopJob: Job? = null

    val device: VideoDevice? get() = devices.firstOrNull { it.id == deviceId }
    val canShare: Boolean get() = device?.let { VideoHost.backend?.canShare(it) } == true
    /** Скільки програм зараз приймають наш сигнал. */
    val receivers: Int get() = session?.share?.receivers ?: 0
    init { VideoHost.backend?.onListChanged { scope.launch { refresh() } } }
    fun mode(id: String): String { modeRev; return prefs.get("videoMode.$id") ?: "auto" }

    fun select(id: String) {
        stop(); deviceId = id; prefs.set("videoDev", id)
        if (id.isNotEmpty()) { if (device != null) apply() else refresh() }
    }
    fun setMode(id: String, mode: String) { prefs.set("videoMode.$id", mode); modeRev++; reopen() }
    fun changeQuality(w: Int) { quality = w; prefs.set("videoQ", "$w"); if (session?.fitsWidth != true) reopen() }
    fun changeShare(on: Boolean) { share = on; prefs.set("videoShare", if (on) "1" else "0"); if (canShare) reopen() }
    fun changeFill(v: Boolean) { fill = v; prefs.set("videoFill", if (v) "1" else "0") }
    fun changeGrid(v: Boolean) { grid = v; prefs.set("videoGrid", if (v) "1" else "0") }
    fun changeDenoise(level: Int) { denoise = level.coerceIn(0, 3); prefs.set("videoNr", "$denoise"); process() }
    fun changeVibrance(p: Int) { vibrance = p.coerceIn(-100, 100); prefs.set("videoVib", "$vibrance"); process() }
    private fun process() { if (compare) changeCompare(false); session?.process(denoise, vibrance) }
    fun changeAssist(a: Assist) { assist = a; prefs.set("assist", a.save()); session?.assist(a) }
    fun changeCompare(on: Boolean) { compare = on; session?.compare(on) }
    fun changeAudioSource(id: String) { audioSource = id; prefs.set("audioSrc", id); sound() }
    fun changeAudioFirst(c: Int) { audioFirst = c; prefs.set("audioPair", "$c"); sound() }
    fun changeListen(on: Boolean) { listen = on; sound() }
    fun changeVolume(v: Int) { volume = v.coerceIn(0, 100); prefs.set("audioVol", "$volume"); sound() }
    /** Звук береться із самого відеосигналу: обрано «Із відеосигналу» або звуковий вхід тієї ж карти, з якої йде відео (там той самий сигнал). */
    val audioEmbedded: Boolean get() = audioSource == "embedded" || sameCardInput(deviceId, audioSource)
    // Вхід тієї самої карти беремо як «embedded»: сигнал той самий, зате не потрібні ні дозвіл системи на мікрофон, ні друге відкриття карти
    private val audioWire: String get() = if (audioEmbedded) "embedded" else audioSource
    private fun sound() { session?.sound(audioWire, audioFirst, listen, volume) }

    fun refresh() {
        val be = VideoHost.backend ?: return
        if (loading) { again = true; return }                    // перелік змінився, поки читали, — прочитаємо ще раз
        loading = true
        scope.launch {
            do { again = false; devices = try { be.devices() } catch (e: Exception) { emptyList() } } while (again)
            loading = false; listed = true; audioInputs = be.audioInputs()
            apply()
        }
    }
    fun restart() { stop(); refresh() }
    /** Той самий пристрій з іншими налаштуваннями: перелік не перечитуємо — це були зайві секунди без картинки. */
    private fun reopen() { stop(); if (device != null) apply() else refresh() }
    /** Вкладка «Зйомка» на екрані. */
    fun enter() { visible = true; stopJob?.cancel(); session?.preview(true); refresh() }
    /** Пішли з вкладки: за кілька секунд відпускаємо пристрій (швидке перемикання не перезапускає захоплення);
     *  якщо сигнал роздається — тримаємо далі, лише без картинки. */
    fun leave() {
        visible = false; stopJob?.cancel(); session?.preview(framed)
        stopJob = scope.launch { delay(4000); if (session?.share == null && !needed) stop() }
    }
    /** Вкладка «Звук»: рівні йдуть із того самого сеансу захоплення, тож тримаємо його й тут. */
    fun soundTab(on: Boolean) {
        sounding = on
        if (on) { stopJob?.cancel(); if (session == null) refresh() } else if (!visible) leave()
    }
    /** Програмі руху голови потрібен «зір» (HeadSight.kt): тримаємо захоплення й без вкладки «Зйомка». */
    fun wantSight(on: Boolean) {
        if (seeing == on) return
        seeing = on
        if (on) { stopJob?.cancel(); if (session == null && deviceId.isNotEmpty()) refresh() } else if (!visible) leave()
    }
    /** Фокус тримає предмет (Af.kt) — і тоді, коли людина перейшла на «Управління» вести голову чи на «Картинку». */
    fun wantFocus(on: Boolean) {
        if (focusing == on) return
        focusing = on; session?.preview(framed)
        if (!on && !visible) leave()
    }
    /** Голова веде об’єкт (HeadFollow.kt) — так само на будь-якій вкладці. */
    fun wantFollow(on: Boolean) {
        if (following == on) return
        following = on; session?.preview(framed)
        if (on) stopJob?.cancel() else if (!visible) leave()
    }
    fun stop() { session?.close(); session = null }
    /** Пульт хоче бачити картинку (чи вже ні): тримати захоплення так само, як під час роздавання по NDI. */
    fun wantFeed(on: Boolean) {
        if (feed == on) return
        feed = on
        if (on) { if (deviceId.isNotEmpty() && session == null) refresh() }
        else if (!needed && session != null && session?.share == null) stop()
    }

    private fun apply() {
        if (deviceId.isEmpty() || session != null) return
        val d = device ?: return
        val be = VideoHost.backend ?: return
        val out = share && be.canShare(d)
        if (!out && !needed) return
        session = (if (out) be.openShared(d, mode(d.id), quality) else be.open(d, mode(d.id), quality))
            .also { it.analyzer?.turn = turn; it.follower?.turn = turn; it.preview(framed); it.process(denoise, vibrance); it.compare(compare); it.assist(assist); it.sound(audioWire, audioFirst, listen, volume) }
    }

    /** Пристрій від’єднали — чекаємо й підхоплюємо знову. «Зайнятий» самі не перехоплюємо: лише за кнопкою.
     *  Працює весь час програми: роздавання не залежить від того, яка вкладка відкрита, і вмикається після запуску. */
    suspend fun watch() {
        if ((share || feed) && deviceId.isNotEmpty()) refresh()
        while (true) {
            delay(4000)
            val wanted = needed || share && device?.let { VideoHost.backend?.canShare(it) } != false
            if (!wanted || deviceId.isEmpty()) continue
            val s = session
            if (s != null && s.state == "error" && s.error == "gone") restart()
            else if (s == null) refresh()
        }
    }
}

/** Ненав’язливо «дихаюча» крапка: щось іде просто зараз. */
@Composable
fun Pulse(color: Color, size: Dp = 9.dp) {
    val t = rememberInfiniteTransition(label = "pulse")
    val a by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "pulseA")
    Box(Modifier.size(size).alpha(a).clip(CircleShape).background(color))
}

/** Картинка з вибраного пристрою зі станом поверх. */
@Composable
fun VideoView(st: AppState, modifier: Modifier, badge: Boolean, quiet: Boolean = false, over: Board? = null) {   // quiet — тло під блоками на телефоні; over — блоки поверх картинки
    val v = st.video
    val s = v.session
    Box(modifier.clipToBounds().background(Color.Black)
        // захоплення фокуса на картинці: довге натискання, дотик — скасувати, обведення й коліщатко (Af.kt)
        .afGestures(st),
        contentAlignment = Alignment.Center) {
        s?.Picture(Modifier.fillMaxSize(), v.fill)
        if (v.grid) ThirdsGrid(Modifier.fillMaxSize(), if (v.fill) 0f else s?.aspect ?: 0f)
        if (s?.state == "running") { AfOverlay(st, Modifier.fillMaxSize()); FollowOverlay(st, Modifier.fillMaxSize(), badge, over) }
        if (badge && s?.state == "running" && s.follower != null) BoxWithConstraints(Modifier.fillMaxSize()) { FollowCorner(st, Modifier.align(Alignment.TopStart).padding(8.dp), short = maxWidth < 480.dp) }
        if (badge && s?.state == "running" && s.analyzer != null && !st.lens.focusByFz) AfShapeSwitch(st, Modifier.align(Alignment.TopEnd).padding(8.dp))
        when {
            VideoHost.backend == null -> VideoNote(s("v_no_backend"))
            // телефон, «поверх відео»: пояснення лягало під напівпрозорі блоки — запрошенням лишається список «Джерело відео»
            v.deviceId.isEmpty() -> if (!quiet) VideoNote(if (v.listed && v.devices.isEmpty()) s("v_none") else s("v_pick"), s(VideoHost.backend?.hint ?: "v_pick_hint"), icon = "video")
            s == null -> if (v.listed && v.device == null) VideoNote(s("v_missing"), v.deviceId.substringAfter(':'), busy = true) else VideoNote(s("v_starting"), busy = true)
            s.state == "starting" -> VideoNote(s("v_starting"), v.device?.title, busy = true)
            s.state == "permission" -> VideoNote(s("v_permission"), busy = true)
            s.state == "nosignal" -> {
                // вхід із режимом, заданим вручну: чужий формат тут і є «немає сигналу» (04.12 — стояв NTSC при 1080p30)
                val d = v.device?.takeIf { it.kind != "ndi" && it.modes.isNotEmpty() && v.mode(it.id) != "auto" }
                if (d != null) {
                    val mode = d.modes.firstOrNull { it.id == v.mode(d.id) }?.label ?: v.mode(d.id)
                    VideoNote(s("v_nosignal"), s("v_nosignal_mode", mode), busy = true, other = s("v_set_auto") to { v.setMode(d.id, "auto") })
                } else VideoNote(s("v_nosignal"), s(noSignalHint(v.device)), busy = true)
            }
            s.state == "error" -> {
                val taken = s.error == "busy" && v.device?.kind == "decklink"
                val ndi = if (taken) ndiInstead(v.devices) else null
                VideoNote(s("v_e_" + s.error.ifEmpty { "start" }), if (taken) s("v_e_busy_dl") else v.device?.title,
                    other = ndi?.let { d -> "NDI: " + ndiShort(d.name) to { v.select(d.id) } }) { v.restart() }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (badge && s?.state == "running" && s.assists && v.assist.any) AssistChips(v)      // «поверх відео» цей кут закривають блоки: пояснення — у підказці кнопки й у «Екран»
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (badge && s?.state == "running") VideoChip { Pulse(Pal.ok, 8.dp); Text(s.format + (if (s.stats.isEmpty()) "" else " · " + s.stats + " " + s("v_fps_unit")) + (if (v.denoise > 0 && s.processes) " · " + s("v_nr_chip", v.denoise) else ""), fontSize = 11.5.sp, color = Pal.text, fontFamily = FontFamily.Monospace) }
            if (badge && s?.state == "running" && soundWorth(v)) Box(Modifier.clickable { st.go("audio") }) { VideoChip { SoundChip(v) } }
            s?.share?.takeIf { badge }?.let { sh -> VideoChip { Ico("cast", if (sh.error.isEmpty()) Pal.accent else Pal.amber, 14.dp); Text(shareText(sh), fontSize = 11.5.sp, color = Pal.text, maxLines = 1) } }
        }
        }
    }
}

@Composable
internal fun VideoChip(content: @Composable RowScope.() -> Unit) = Row(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)

/** Хто обробляє кадри й скільки це триває — одним рядком. */
fun engineText(e: VideoEngine): String { val ms = "%.1f".format(e.ms); return if (e.gpu.isEmpty()) s("v_eng_cpu", ms) else s("v_eng_gpu", e.gpu, ms) }

/** Стан роздавання одним рядком. */
fun shareText(sh: VideoShare): String = when {
    sh.error == "ndilib" -> s("v_e_ndilib")
    sh.error.isNotEmpty() -> s("v_share_failed")
    sh.name.isEmpty() -> s("v_share")
    else -> s("v_share_state", sh.receivers)
}

/** «МАШИНА (Wirecast Live Output)» → «Wirecast Live Output». */
private fun ndiShort(name: String) = name.substringAfter('(', name).removeSuffix(")")

/** Карту тримає інша програма — чий вихід NDI запропонувати натомість (спершу Wirecast, OBS, vMix). */
private fun ndiInstead(list: List<VideoDevice>): VideoDevice? {
    val ndi = list.filter { it.kind == "ndi" }
    return ndi.firstOrNull { d -> listOf("Wirecast", "OBS", "vMix").any { d.name.contains(it, true) } } ?: ndi.singleOrNull()
}

private fun noSignalHint(d: VideoDevice?) = when {
    d?.kind == "ndi" -> "v_nosignal_ndi"
    d?.name?.contains("NDI Virtual", true) == true -> "v_nosignal_vcam"
    else -> "v_nosignal_hint"
}

@Composable
private fun VideoNote(title: String, detail: String? = null, icon: String? = null, busy: Boolean = false, other: Pair<String, () -> Unit>? = null, retry: (() -> Unit)? = null) {
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        // низьке поле (блок «Відео» на телефоні): без значка й пояснення, дрібніший кегль — інакше текст виходив за блок
        val small = maxHeight < 170.dp
        val roomy = maxHeight >= 110.dp
        Column(Modifier.padding(if (small) 6.dp else 16.dp).widthIn(max = 460.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (small) 4.dp else 8.dp)) {
            if (icon != null && !small) Ico(icon, Pal.faint, 34.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) Pulse(Pal.amber)
                Text(title, color = Pal.text, fontSize = if (small) 12.sp else 15.sp, lineHeight = if (small) 15.sp else 20.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (!detail.isNullOrEmpty() && roomy) Text(detail, color = Pal.dim, fontSize = if (small) 11.sp else 12.sp, lineHeight = if (small) 13.sp else 16.sp,
                textAlign = TextAlign.Center, maxLines = if (small) 2 else 8, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (other != null) PillButton(other.first, active = true) { other.second() }
            if (retry != null) PillButton(s("v_retry")) { retry() }
        }
    }
}

/** Ледь помітна сітка третин і рамка зони в центрі — по самому кадру ([aspect] > 0: кадр вписаний у поле). */
@Composable
fun ThirdsGrid(modifier: Modifier, aspect: Float) {
    Canvas(modifier) {
        var fw = size.width; var fh = size.height
        if (aspect > 0f) { if (fw / fh > aspect) fw = fh * aspect else fh = fw / aspect }
        val ox = (size.width - fw) / 2; val oy = (size.height - fh) / 2
        val c = Color.White.copy(alpha = 0.16f)
        for (k in 1..2) { drawLine(c, Offset(ox + fw * k / 3, oy), Offset(ox + fw * k / 3, oy + fh), 1f); drawLine(c, Offset(ox, oy + fh * k / 3), Offset(ox + fw, oy + fh * k / 3), 1f) }
        val l = 14.dp.toPx(); val w = Color.White.copy(alpha = 0.3f); val sw = 1.5.dp.toPx()
        val x0 = size.width / 2 - fw / 10; val x1 = size.width / 2 + fw / 10
        val y0 = size.height / 2 - fh / 10; val y1 = size.height / 2 + fh / 10
        fun corner(x: Float, y: Float, dx: Float, dy: Float) { drawLine(w, Offset(x, y), Offset(x + dx * l, y), sw); drawLine(w, Offset(x, y), Offset(x, y + dy * l), sw) }
        corner(x0, y0, 1f, 1f); corner(x1, y0, -1f, 1f); corner(x0, y1, 1f, -1f); corner(x1, y1, -1f, -1f)
    }
}

/** Випадний список із підписом другим рядком; onOpen — щоб оновити перелік під час відкриття. */
@Composable
fun DropList(current: String, items: List<Triple<String, String, String?>>, selected: String, modifier: Modifier = Modifier, icon: String? = null,
             onOpen: () -> Unit = {}, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier) {
        val slim = maxWidth < 130.dp                       // найвужчий телефон: без значка — назві пристрою більше місця
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xE60C0E12)).border(1.dp, Pal.line, RoundedCornerShape(10.dp))
            .clickable { open = true; onOpen() }.padding(horizontal = if (slim) 8.dp else 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null && !slim) { Ico(icon, Pal.dim, 18.dp); Spacer(Modifier.width(8.dp)) }
            FitText(current, 13.5.sp, Modifier.weight(1f), min = 10.sp, lines = 2, align = TextAlign.Start)
            Spacer(Modifier.width(6.dp))
            Text("▾", color = Pal.dim)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((id, label, note) in items) DropdownMenuItem(
                text = {
                    Column(Modifier.widthIn(max = 420.dp)) {
                        Text(label, color = if (id == selected) Pal.accent else Pal.text, fontSize = 14.sp)
                        if (!note.isNullOrEmpty()) Text(note, color = Pal.amber, fontSize = 11.5.sp)
                    }
                },
                onClick = { open = false; onPick(id) })
        }
    }
}

/** Список джерел відео вкладки. */
@Composable
fun SourceList(st: AppState, modifier: Modifier) {
    val v = st.video
    // входи однієї карти ділять її: «зайнята» через наш власний сеанс — не пишемо
    val mine = if (v.session != null) v.deviceId.substringBeforeLast(':') else null
    val items = listOf(Triple("", s("v_off"), null)) + v.devices.map {
        val ours = mine != null && it.id.substringBeforeLast(':') == mine
        Triple(it.id, it.title, if (it.busy && !ours) s("v_busy") else if (it.shared && !ours) s("v_shared") else null)
    }
    val cur = if (v.deviceId.isEmpty()) s("v_source") else v.device?.title ?: s("v_missing")
    DropList(cur, items, v.deviceId, modifier, icon = "video", onOpen = { v.refresh() }) { id ->
        // новий вибір не можна роздати («вимкнено», NDI), а наш сигнал хтось приймає — спершу спитати
        val keeps = v.devices.firstOrNull { it.id == id }?.let { VideoHost.backend?.canShare(it) } == true
        if (v.receivers > 0 && id != v.deviceId && !keeps) askStopShare(st, v.receivers) { v.select(id) } else v.select(id)
    }
}

/** Вимкнення роздавання, коли сигнал приймають, — лише після підтвердження. */
fun askStopShare(st: AppState, receivers: Int, stop: () -> Unit) {
    st.dialog = {
        AppDialog(st, s("v_share"), buttons = { TextButton({ st.dialog = null; stop() }) { Text(s("v_share_stop")) } }) { Text(s("v_share_stop_q", receivers)) }
    }
}

fun toggleShare(st: AppState) {
    val v = st.video
    val off = { v.changeShare(false); st.say(s("v_share_off")) }
    if (!v.share) { v.changeShare(true); st.say(s("v_share_on")) } else if (v.receivers > 0) askStopShare(st, v.receivers) { off() } else off()
}

/** Режими вибраного пристрою; немає з чого вибирати — нічого не показує. */
@Composable
fun ModeList(st: AppState, modifier: Modifier) {
    val v = st.video
    val d = v.device ?: return
    if (d.modes.isEmpty()) return
    val auto = s("v_mode") + ": " + s("v_auto")
    val items = listOf(Triple("auto", auto, null)) + d.modes.map { Triple(it.id, it.label, null) }
    val cur = v.mode(d.id)
    DropList(d.modes.firstOrNull { it.id == cur }?.label ?: auto, items, cur, modifier) { v.setMode(d.id, it) }
}
