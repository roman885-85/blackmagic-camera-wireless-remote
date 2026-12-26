// NDI через бібліотеку, встановлену в системі (NDI Tools чи NDI Runtime; у програму її не вкладаємо): пошук, приймання,
// роздавання (сплиттер) і PTZ. Те саме, що Share / listNDI / runNDI у bmpcc-capture.mm. Структури — з NDI SDK 5/6; C-тип bool
// тут Byte (1 байт), а не Boolean (JNA віддає його 4 байтами).
package ua.bmpcc.control.desktop.helper

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.IntByReference
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.thread
import kotlin.concurrent.write

/** Де лежить бібліотека NDI (нею ж цікавиться й сама програма: чи показувати сплиттер). */
object NdiRuntime {
    fun library(): File? {
        val windows = System.getProperty("os.name").startsWith("Windows")
        val name = if (windows) "Processing.NDI.Lib.x64.dll" else "libndi.dylib"
        val set = listOfNotNull(System.getenv("NDI_RUNTIME_DIR_V6"), System.getenv("NDI_RUNTIME_DIR_V5"))
        val usual = if (!windows) listOf("/usr/local/lib") else (System.getenv("ProgramFiles") ?: "C:\\Program Files").let {
            listOf("$it\\NDI\\NDI 6 Runtime\\v6", "$it\\NDI\\NDI 6 Tools\\Runtime", "$it\\NDI\\NDI 5 Runtime\\v5")
        }
        return (set + usual).map { File(it, name) }.firstOrNull { it.isFile }
    }
}

@Structure.FieldOrder("showLocal", "groups", "extraIps")
internal class FindCreate : Structure() {
    @JvmField var showLocal: Byte = 1
    @JvmField var groups: Pointer? = null
    @JvmField var extraIps: Pointer? = null
}

@Structure.FieldOrder("name", "url")
internal open class Source : Structure() {
    @JvmField var name: Pointer? = null
    @JvmField var url: Pointer? = null
}

@Structure.FieldOrder("source", "colorFormat", "bandwidth", "fields", "recvName")
internal class RecvCreate : Structure() {
    @JvmField var source = Source()
    @JvmField var colorFormat = 0                 // BGRX_BGRA
    @JvmField var bandwidth = 100                 // найвища; 0 — «проксі»
    @JvmField var fields: Byte = 0                // черезрядкове — одразу в прогресивне
    @JvmField var recvName: Pointer? = null
}

@Structure.FieldOrder("xres", "yres", "fourCC", "fpsN", "fpsD", "aspect", "frameFormat", "timecode", "data", "stride", "metadata", "timestamp")
internal class VideoFrame : Structure() {
    @JvmField var xres = 0
    @JvmField var yres = 0
    @JvmField var fourCC = 0
    @JvmField var fpsN = 30
    @JvmField var fpsD = 1
    @JvmField var aspect = 0f
    @JvmField var frameFormat = 1                 // прогресивний
    @JvmField var timecode = Long.MAX_VALUE       // час ставить бібліотека
    @JvmField var data: Pointer? = null
    @JvmField var stride = 0
    @JvmField var metadata: Pointer? = null
    @JvmField var timestamp = 0L
}

@Structure.FieldOrder("sampleRate", "channels", "samples", "timecode", "fourCC", "data", "channelStride", "metadata", "timestamp")
internal class AudioFrame : Structure() {
    @JvmField var sampleRate = 48000
    @JvmField var channels = 2
    @JvmField var samples = 0
    @JvmField var timecode = Long.MAX_VALUE
    @JvmField var fourCC = Ndi.FLTP
    @JvmField var data: Pointer? = null
    @JvmField var channelStride = 0
    @JvmField var metadata: Pointer? = null
    @JvmField var timestamp = 0L
}

@Structure.FieldOrder("length", "timecode", "data")
internal class MetadataFrame : Structure() {
    @JvmField var length = 0
    @JvmField var timecode = 0L
    @JvmField var data: Pointer? = null
}

@Structure.FieldOrder("name", "groups", "clockVideo", "clockAudio")
internal class SendCreate : Structure() {
    @JvmField var name: Pointer? = null
    @JvmField var groups: Pointer? = null
    @JvmField var clockVideo: Byte = 0            // темп задає захоплення
    @JvmField var clockAudio: Byte = 0
}

@Suppress("FunctionName")
internal interface NdiApi : Library {
    fun NDIlib_initialize(): Byte
    fun NDIlib_version(): String?
    fun NDIlib_find_create_v2(settings: FindCreate): Pointer?
    fun NDIlib_find_destroy(find: Pointer)
    fun NDIlib_find_wait_for_sources(find: Pointer, timeoutMs: Int): Byte
    fun NDIlib_find_get_current_sources(find: Pointer, count: IntByReference): Pointer?
    fun NDIlib_recv_create_v3(settings: RecvCreate): Pointer?
    fun NDIlib_recv_destroy(recv: Pointer)
    fun NDIlib_recv_capture_v3(recv: Pointer, video: VideoFrame?, audio: AudioFrame?, metadata: Pointer?, timeoutMs: Int): Int
    fun NDIlib_recv_free_video_v2(recv: Pointer, video: VideoFrame)
    fun NDIlib_recv_free_audio_v3(recv: Pointer, audio: AudioFrame)
    fun NDIlib_recv_ptz_is_supported(recv: Pointer): Byte                       // для перевірок
    fun NDIlib_recv_ptz_pan_tilt_speed(recv: Pointer, pan: Float, tilt: Float): Byte
    fun NDIlib_send_create(settings: SendCreate): Pointer?
    fun NDIlib_send_destroy(send: Pointer)
    fun NDIlib_send_send_video_v2(send: Pointer, video: VideoFrame)
    fun NDIlib_send_send_audio_v3(send: Pointer, audio: AudioFrame)
    fun NDIlib_send_capture(send: Pointer, metadata: MetadataFrame, timeoutMs: Int): Int
    fun NDIlib_send_free_metadata(send: Pointer, metadata: MetadataFrame)
    fun NDIlib_send_get_no_connections(send: Pointer, timeoutMs: Int): Int
    fun NDIlib_send_clear_connection_metadata(send: Pointer)
    fun NDIlib_send_add_connection_metadata(send: Pointer, metadata: MetadataFrame)
    fun NDIlib_send_get_source_name(send: Pointer): Pointer?
}

internal fun cstr(s: String): Memory {
    val b = s.toByteArray(Charsets.UTF_8)
    return Memory(b.size + 1L).apply { write(0, b, 0, b.size); setByte(b.size.toLong(), 0) }
}

internal object Ndi {
    const val BGRA = 0x41524742
    const val BGRX = 0x58524742
    const val FLTP = 0x70544c46
    private const val FRAME_VIDEO = 1
    private const val FRAME_AUDIO = 2
    const val FRAME_METADATA = 3
    private val groups: String? = System.getenv("BMPCC_NDI_GROUPS")      // лише для перевірок: джерело інші програми не бачать

    val api: NdiApi? by lazy {
        val f = NdiRuntime.library() ?: return@lazy null
        runCatching { Native.load(f.absolutePath, NdiApi::class.java).takeIf { it.NDIlib_initialize() != 0.toByte() } }
            .onFailure { it.printStackTrace() }.getOrNull()
    }

    /** Джерела в мережі: назва → адреса. Чекаємо до maxMs, а коли джерела вже є й нових немає 800 мс — досить. */
    fun sources(api: NdiApi, maxMs: Int, until: String? = null): List<Pair<String, String?>> {
        val fc = FindCreate()
        val g = groups?.let { cstr(it) }
        fc.groups = g
        val find = api.NDIlib_find_create_v2(fc) ?: return emptyList()
        try {
            val count = IntByReference()
            val t0 = nowMs(); var changed = 0L
            fun read(): List<Pair<String, String?>> {
                val p = api.NDIlib_find_get_current_sources(find, count) ?: return emptyList()
                return (0 until count.value).mapNotNull { i ->
                    val name = p.getPointer(i * 16L)?.getString(0, "UTF-8") ?: return@mapNotNull null
                    name to p.getPointer(i * 16L + 8)?.getString(0, "UTF-8")
                }
            }
            while (nowMs() - t0 < maxMs) {
                if (api.NDIlib_find_wait_for_sources(find, 200) != 0.toByte()) changed = nowMs()
                val now = read()
                if (until != null && now.any { it.first == until }) return now
                if (until == null && now.isNotEmpty() && changed > 0 && nowMs() - changed > 800) break
            }
            return read()
        } finally { api.NDIlib_find_destroy(find) }
    }

    fun listJson(maxMs: Int): String {
        val a = api
        val names = if (a == null) emptyList() else sources(a, maxMs).map { it.first }.sorted()
        return "{\"ndi\":${a != null},\"devices\":[" + names.joinToString(",") {
            "{\"id\":\"ndi:${esc(it)}\",\"kind\":\"ndi\",\"name\":\"${esc(it)}\",\"port\":\"NDI\",\"busy\":false,\"modes\":[{\"id\":\"low\",\"label\":\"NDI proxy\",\"w\":0,\"h\":0,\"fps\":0}]}"
        } + "]}\n"
    }

    /** Приймання джерела: приймач сам знайде його за назвою й перепідключиться. */
    fun receive(run: Run, name: String, low: Boolean, sink: Sink, out: Output, audio: Audio) {
        val a = api ?: run.fail("ndilib")
        val rc = RecvCreate()
        val nameMem = cstr(name); val me = cstr("BMPCC Control")
        rc.source.name = nameMem
        val url = if (groups == null) null else sources(a, 4000, name).firstOrNull { it.first == name }?.second?.let { cstr(it) }
        rc.source.url = url
        rc.bandwidth = if (low) 0 else 100
        rc.recvName = me
        val recv = a.NDIlib_recv_create_v3(rc) ?: run.fail("start")
        val v = VideoFrame(); val sound = AudioFrame()
        var buf = ByteArray(0); var planar = FloatArray(0); var mixed = FloatArray(0)
        val t0 = nowMs(); var lastVideo = 0L; var silent = false; var mode = ""
        while (!run.stopping) {
            val got = a.NDIlib_recv_capture_v3(recv, v, sound, null, 500)
            if (got == FRAME_AUDIO) {
                val d = sound.data; val n = sound.samples; val ch = sound.channels; val step = sound.channelStride / 4
                if (d != null && sound.fourCC == FLTP && audio.embedded && n > 0 && ch > 0 && step >= n) {
                    if (planar.size < step) planar = FloatArray(step)
                    if (mixed.size < n * ch) mixed = FloatArray(n * ch)
                    for (c in 0 until ch) { d.read(c * sound.channelStride.toLong(), planar, 0, n); for (i in 0 until n) mixed[i * ch + c] = planar[i] }
                    audio.feed(mixed, n, ch, sound.sampleRate)
                }
                a.NDIlib_recv_free_audio_v3(recv, sound)
            }
            if (got == FRAME_VIDEO) {
                lastVideo = nowMs()
                val m = "${v.xres}×${v.yres} · NDI"
                if (silent || m != mode) { mode = m; silent = false; out.status("running", "", mode) }
                val data = v.data
                if (data != null && (v.fourCC == BGRA || v.fourCC == BGRX) && v.xres > 0 && v.yres > 0 && v.stride >= v.xres * 4 && sink.wants) {
                    val size = v.stride * v.yres
                    if (buf.size != size) buf = ByteArray(size)
                    data.read(0, buf, 0, size)
                    sink.video(buf, v.xres, v.yres, v.stride, v.fpsN, v.fpsD)
                }
                a.NDIlib_recv_free_video_v2(recv, v)
            }
            if (!silent && nowMs() - maxOf(lastVideo, t0) > 3000) { silent = true; out.status("nosignal") }
        }
        a.NDIlib_recv_destroy(recv)
        url?.close(); nameMem.close(); me.close()
    }
}

/**
 * Програмний сплиттер: повний кадр джерела (і звук) далі джерелом NDI — Wirecast, OBS, vMix беруть його одночасно з нашим
 * переглядом. Кадри приходять уже обробленими з потоку Sink — ті самі, що у вікні. З --ptz джерело оголошує себе PTZ-камерою й
 * віддає програмі команди пульта.
 */
internal class Share(private val out: Output) {
    @Volatile var wanted: String? = null
    @Volatile var live = false; private set
    @Volatile var ptz = false
    private var send: Pointer? = null
    private val life = ReentrantReadWriteLock()                 // надсилають спільно, закриває — сам один
    @Volatile var dropped = 0L
    private val frame by lazy { VideoFrame() }
    private var mem: Memory? = null
    private var full = ""
    // те саме, що в bmpcc-capture.mm: без ntk_ptz приймач NDI не дає керувати джерелом
    private val caps = "<ndi_capabilities ntk_ptz=\"true\" ntk_exposure_v2=\"true\"/>"
    private val capsMem by lazy { cstr(caps) }
    private val audioFrame by lazy { AudioFrame() }
    private var audioMem: Memory? = null

    private fun report(name: String, receivers: Int, error: String) =
        out.message('N', "{\"name\":\"${esc(name)}\",\"receivers\":$receivers,\"dropped\":$dropped,\"error\":\"$error\"}")

    /** Викликають, щойно пристрій справді наш: якщо він зайнятий, джерело в мережі не з’являється. */
    @Synchronized fun start() {
        val name = wanted ?: return
        if (live) return
        val api = Ndi.api ?: run { report("", 0, "ndilib"); return }
        val sc = SendCreate()
        val nameMem = cstr(name); val groupMem = System.getenv("BMPCC_NDI_GROUPS")?.let { cstr(it) }
        sc.name = nameMem; sc.groups = groupMem
        val s = api.NDIlib_send_create(sc) ?: run { report("", 0, "share"); return }
        send = s
        full = api.NDIlib_send_get_source_name(s)?.getPointer(0)?.getString(0, "UTF-8") ?: name
        live = true
        applyPtz()
        thread(isDaemon = true, name = "ndi-count") {
            var last = ""
            while (live) {
                val n = life.read { send?.let { api.NDIlib_send_get_no_connections(it, 0) } ?: 0 }
                val now = "$n/$dropped"
                if (now != last) { last = now; report(full, n, "") }
                Thread.sleep(1000)
            }
        }
        thread(isDaemon = true, name = "ndi-meta") {
            val md = MetadataFrame()
            while (live) {
                val text = life.read {
                    val s0 = send ?: return@read null
                    if (api.NDIlib_send_capture(s0, md, 300) != Ndi.FRAME_METADATA) return@read ""
                    val x = md.data?.getString(0, "UTF-8") ?: ""
                    api.NDIlib_send_free_metadata(s0, md)
                    x
                } ?: break
                if (ptz && text.length < 4096 && text.startsWith("<ntk_ptz")) out.message('P', text)
            }
        }
    }

    fun enablePtz(on: Boolean) { ptz = on; if (live) applyPtz() }
    private fun applyPtz() {
        val api = Ndi.api ?: return
        life.read {
            val s = send ?: return@read
            api.NDIlib_send_clear_connection_metadata(s)
            if (ptz) {
                val m = MetadataFrame()
                m.data = capsMem; m.length = caps.length + 1
                api.NDIlib_send_add_connection_metadata(s, m)
            }
        }
    }

    private var waits = 0

    /** Чи віддавати черговий кадр (питати рівно раз на кадр): приймачі є — кожен, нікого — два на секунду, щоб той, хто
     *  під’єднається, одразу мав картинку. */
    fun due(): Boolean {
        if (!live) return false
        val api = Ndi.api ?: return false
        val n = life.read { send?.let { api.NDIlib_send_get_no_connections(it, 0) } } ?: return false
        if (n > 0) { waits = 0; return true }
        return waits++ % 15 == 0
    }

    /** Готовий кадр (BGRA, рядки щільно) в ефір; викликає лише потік обробки. */
    fun video(px: ByteArray, w: Int, h: Int, fpsN: Int, fpsD: Int) {
        if (!live) return
        val api = Ndi.api ?: return
        val size = w * 4 * h
        var m = mem
        if (m == null || m.size() != size.toLong()) { m = Memory(size.toLong()); mem = m }
        m.write(0, px, 0, size)
        val v = frame
        v.xres = w; v.yres = h; v.fourCC = Ndi.BGRX; v.fpsN = fpsN; v.fpsD = fpsD; v.data = m; v.stride = w * 4
        life.read { send?.let { api.NDIlib_send_send_video_v2(it, v) } }
    }

    /** Звук: [planar] — спершу всі відліки лівого каналу, потім правого; повна шкала = 1.0. */
    fun audio(planar: FloatArray, samples: Int, channels: Int, rate: Int) {
        if (!live || samples <= 0) return
        val api = Ndi.api ?: return
        val bytes = samples * channels * 4L
        var m = audioMem
        if (m == null || m.size() < bytes) { m = Memory(bytes); audioMem = m }
        m.write(0, planar, 0, samples * channels)
        val a = audioFrame
        a.channels = channels; a.samples = samples; a.sampleRate = rate; a.data = m; a.channelStride = samples * 4
        life.read { send?.let { api.NDIlib_send_send_audio_v3(it, a) } }
    }

    fun stop() {
        if (!live) return
        live = false
        life.write { send?.let { Ndi.api?.NDIlib_send_destroy(it) }; send = null }
    }
}
