// Захоплення відео на комп’ютері — окремим процесом-помічником: кадри BGRA, джерела NDI в мережі, програмний сплиттер (сигнал
// пристрою джерелом NDI), джерело для PTZ-пульта й картинка пульту по RTSP. Помічник живе лише поки відео відкрите (чи сигнал
// роздається), а його збій не зачіпає програму.
// Mac: програма bmpcc-capture (DeckLink і камери macOS), desktop/native/mac/bmpcc-capture.mm.
// Windows: той самий протокол на Kotlin тією ж Java (пакет helper): openpnp-capture (DirectShow: USB-карти захоплення,
// веб-камери, віртуальні камери, Blackmagic WDM Capture), NDI, ffmpeg для RTSP, YuNet для облич.
package ua.bmpcc.control.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.impl.BufferUtil
import org.openpnp.capture.CaptureStream
import org.openpnp.capture.OpenPnpCapture
import ua.bmpcc.control.core.Json
import ua.bmpcc.control.core.NdiPtzBackend
import ua.bmpcc.control.core.NdiPtzListener
import ua.bmpcc.control.core.RtspBackend
import ua.bmpcc.control.core.RtspListener
import ua.bmpcc.control.core.arr
import ua.bmpcc.control.core.bool
import ua.bmpcc.control.core.num
import ua.bmpcc.control.core.obj
import ua.bmpcc.control.core.str
import ua.bmpcc.control.desktop.helper.FacesServer
import ua.bmpcc.control.desktop.helper.FfmpegEncoder
import ua.bmpcc.control.desktop.helper.NdiRuntime
import ua.bmpcc.control.desktop.helper.SoundInputs
import ua.bmpcc.control.desktop.helper.Sources
import ua.bmpcc.control.ui.AudioInput
import ua.bmpcc.control.ui.AudioLevels
import ua.bmpcc.control.ui.VideoBackend
import ua.bmpcc.control.ui.VideoDevice
import ua.bmpcc.control.ui.VideoEngine
import ua.bmpcc.control.ui.VideoMode
import ua.bmpcc.control.ui.VideoSession
import ua.bmpcc.control.ui.VideoShare
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

// Скільки просимо з каналу помічника за раз. JDK на кожне читання понад 8 КБ бере й звільняє буфер такого самого розміру;
// блоки від 32 КБ на Mac із 32+ ГБ пам’яті йдуть у «середню» зону malloc, яка на кожне звільнення викликає madvise
// (при 64 КБ це було ~1700 пар на секунду й до 15 % ядра системного часу в потоці читання — 24.12.2026). 28 КБ — «мала» зона.
private val PIPE_CHUNK = System.getProperty("bmpcc.pipechunk")?.toIntOrNull()?.coerceIn(4096, 1 shl 20) ?: (28 * 1024)      // властивість — лише для стендів
private val FRAME_COPY = System.getProperty("bmpcc.framecopy") != null     // стенд: кадр по-старому, копією на кожен кадр
private const val MIN_VIEW = 640                          // вужчої картинки не просимо: стеженню за предметом потрібні пікселі
private const val FACE_VIEW = 1280                        // а пошуку облич — удвічі більше: у вужчій далеких людей не видно
private const val SHARE_NAME = "BMPCC Control"          // назва нашого джерела NDI: «МАШИНА (BMPCC Control)»

private val windows = System.getProperty("os.name").startsWith("Windows")

/** Запущений помічник і звідки читати його повідомлення (Mac — канал stdout, Windows — з’єднання на 127.0.0.1). */
internal class HelperProcess(val process: Process, val messages: InputStream, private val socket: Socket?) {
    fun close() { runCatching { socket?.close() } }
}

/**
 * Як запустити помічника: на Mac — програма bmpcc-capture з ресурсів, на Windows — клас helper.HelperKt тією ж Java.
 * Для перевірок на Mac: -Dbmpcc.helper=/шлях/bmpcc-capture чи -Dbmpcc.helper=kotlin.
 */
internal class CaptureHelper private constructor(private val prefix: List<String>, val kotlin: Boolean, private val dir: File?) {
    /** Чи вміє віддавати картинку пульту (RTSP): на Windows для цього потрібен ffmpeg з ресурсів. */
    val video: Boolean get() = !kotlin || FfmpegEncoder.find() != null || System.getProperty("bmpcc.rtsp.pull") != null
    val faces: Boolean get() = !kotlin || FacesServer.available()

    /** Процес помічника; на Kotlin значення передаються в URL-кодуванні (назви джерел кирилицею). */
    fun builder(args: List<String>): ProcessBuilder {
        // «*» теж кодуємо: java.exe у Windows сама розгортає її в аргументах
        val pb = ProcessBuilder(prefix + if (kotlin) listOf("-u") + args.map { URLEncoder.encode(it, "UTF-8").replace("*", "%2A") } else args)
        dir?.let { pb.directory(it) }
        return pb.redirectError(if (kotlin) ProcessBuilder.Redirect.appendTo(log()) else ProcessBuilder.Redirect.DISCARD)
    }

    private fun log(): File = File(FileLog.dir.also { it.mkdirs() }, "helper.log").also { if (it.length() > 1_000_000) it.delete() }

    /** Команда `run`. null — помічник на Kotlin не під’єднався. */
    fun run(args: List<String>): HelperProcess? {
        if (!kotlin) return builder(args).start().let { HelperProcess(it, it.inputStream, null) }
        ServerSocket().use { server ->
            server.receiveBufferSize = 4 shl 20
            server.bind(java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 1)
            server.soTimeout = 200
            val p = builder(args + listOf("--frames", server.localPort.toString())).redirectOutput(ProcessBuilder.Redirect.appendTo(log())).start()
            val end = System.currentTimeMillis() + 20_000
            while (p.isAlive && System.currentTimeMillis() < end) {
                val socket = try { server.accept() } catch (e: SocketTimeoutException) { continue }
                return HelperProcess(p, socket.getInputStream(), socket)
            }
            p.destroyForcibly()
            return null
        }
    }

    companion object {
        fun get(): CaptureHelper? {
            val set = System.getProperty("bmpcc.helper")
            if (set == "kotlin" || set == null && windows) return kotlinHelper
            val file = listOfNotNull(set, System.getProperty("compose.application.resources.dir")?.let { "$it/bmpcc-capture" }).map(::File).firstOrNull { it.isFile } ?: return null
            if (!file.canExecute()) file.setExecutable(true)
            return CaptureHelper(listOf(file.path), false, null)
        }

        private val kotlinHelper: CaptureHelper? by lazy {
            val java = File(System.getProperty("java.home"), "bin/" + if (windows) "javaw.exe" else "java")
            if (!java.isFile) return@lazy null
            // У зібраній програмі всі бібліотеки — в теці app: запускаємо звідти з відносними шляхами (ім’я користувача
            // кирилицею в рядку запуску Java могла б зіпсувати).
            val jar = runCatching { File(CaptureHelper::class.java.protectionDomain.codeSource.location.toURI()) }.getOrNull()
            val packaged = jar != null && jar.isFile && jar.parentFile.name == "app"
            val props = mutableListOf("-Xms32m", "-Xmx768m", "-XX:+UseSerialGC", "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8", "-Djna.encoding=UTF-8")
            for (k in listOf("compose.application.resources.dir", "bmpcc.yunet", "bmpcc.ffmpeg", "bmpcc.rtsp.pull")) System.getProperty(k)?.let { v ->
                props += "-D$k=" + if (packaged && k == "compose.application.resources.dir") "resources" else v
            }
            val cp = if (packaged) "*" else System.getProperty("java.class.path")
            CaptureHelper(listOf(java.path) + props + listOf("-cp", cp, "ua.bmpcc.control.desktop.helper.HelperKt"), true, if (packaged) jar!!.parentFile else null)
        }
    }
}

object DesktopVideo : VideoBackend {
    override val hint: String get() = "v_pick_hint_mac"      // у переліку на комп’ютері є й джерела NDI
    override val canSee: Boolean get() = true
    override val canAssist: Boolean get() = true
    override val canGrade: Boolean get() = true          // барвистість (Simple.kt) робить помічник — однаково для вікна й ефіру
    override fun audioInputs(): List<AudioInput> = if (windows) SoundInputs.list().map { AudioInput("dev:" + it.name, it.name) } else HelperCapture.audio
    override val canFollow: Boolean get() = true
    override val canFaces: Boolean get() = CaptureHelper.get()?.faces == true            // обличчя шукає помічник (FacesDesktop.kt)
    override suspend fun devices(): List<VideoDevice> = withContext(Dispatchers.IO) { (if (windows) WinCapture.devices() else HelperCapture.devices()) + NdiSources.list() }
    override fun open(device: VideoDevice, mode: String, maxWidth: Int): VideoSession =
        if (windows && CaptureHelper.get() == null) WinCapture.Session(device, mode) else HelperCapture.Session(device, mode, maxWidth, null)
    override fun onListChanged(cb: () -> Unit) { NdiSources.changed = cb }
    // NDI далі не роздаємо (його й так приймають усі)
    override fun canShare(device: VideoDevice) = CaptureHelper.get() != null && device.kind != "ndi" && NdiSources.runtime
    override fun openShared(device: VideoDevice, mode: String, maxWidth: Int): VideoSession =
        if (canShare(device)) HelperCapture.Session(device, mode, maxWidth, SHARE_NAME) else open(device, mode, maxWidth)
}

private fun fpsText(f: Double) = if (abs(f - f.roundToInt()) < 0.01) "${f.roundToInt()}" else String.format(java.util.Locale.ROOT, "%.2f", f)

/** Кадр помітно більший за місце на екрані — з проміжними розмірами (mipmap): інакше дрібні деталі мерехтять. */
private val SMALLER = FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)

/** Стенди (SightSim, частина live): кожен кадр вікна — ще й сюди. Масив — чужий: копіювати одразу. */
@Volatile internal var frameFix: ((ByteArray, Int) -> Unit)? = null            // лише для стендів: змінити кадр до розбору (байтів у кадрі)
@Volatile internal var eyeFix: ((ByteArray, Int) -> Unit)? = null              // те саме для дрібних знімків «зору» (байтів яскравості)
@Volatile internal var frameTap: ((ByteArray, Int, Int) -> Unit)? = null

/**
 * Пам’ять кадрів для Skia. Раніше кожен кадр — нове виділення 4–8 МБ (копія в Image.makeRaster) і повернення його системі:
 * дві пари malloc/free «середньої» зони на кадр, кожна з madvise і новими сторінками. Тепер кілька постійних буферів ходять
 * по колу, а картинка Skia лише посилається на буфер. Буфер переписуємо не раніше, ніж закрито ще REST пізніших кадрів:
 * доти його ще може дочитувати запис попереднього кадру в потоці малювання (найгірше, що дала б помилка тут, — змішаний кадр).
 */
internal class FramePool {
    class Buf(val data: Data, val bytes: ByteBuffer, val size: Int)
    private val free = ArrayDeque<Buf>()
    private var size = 0
    private var dead = false
    @Volatile var made = 0; private set                       // скільки буферів узято в системи (стенд: має зупинитися)

    /** Буфер на n байтів або null — тоді кадр піде по-старому, копією. */
    fun take(n: Int): Buf? = synchronized(free) {
        if (dead || n <= 0) return null
        if (n != size) { free.forEach { it.data.close() }; free.clear(); size = n }
        val rest = if (n > (12 shl 20)) 2 else 3              // великі кадри (4K): на один буфер менше
        if (free.size > rest) free.removeFirst()
        else runCatching { Data.makeUninitialized(n).let { Buf(it, BufferUtil.getByteBufferFromPointer(it.writableData(), n), n) } }.getOrNull()?.also { made++ }
    }
    fun back(b: Buf) = synchronized(free) { if (dead || b.size != size) b.data.close() else free.addLast(b) }
    fun close() = synchronized(free) { dead = true; free.forEach { it.data.close() }; free.clear() }
}

/** Кадр на шляху до екрана: картинка Skia і буфер, на який вона посилається (null — картинка має власну копію). */
private class Shot(val image: Image, val buf: FramePool.Buf?)

/** Спільне для обох систем: стани для екрана й показ кадрів (кадр BGRA → картинка Skia). */
internal abstract class DesktopSession : VideoSession {
    override var state by mutableStateOf("starting"); protected set
    override var error by mutableStateOf(""); protected set
    override var format by mutableStateOf(""); protected set
    override var aspect by mutableFloatStateOf(0f); protected set
    private val pending = AtomicReference<Shot?>(null)          // свіжий кадр, ще не намальований
    private var shown: Shot? = null                              // намальований (міняє й закриває лише потік інтерфейсу)
    private val pool = FramePool()
    private fun Shot.drop() { image.close(); buf?.let(pool::back) }
    /** Для стендів: скільки буферів кадру взято в системи за весь сеанс. */
    internal val frameBuffers: Int get() = pool.made
    private var tick by mutableLongStateOf(0L)                   // новий кадр — перемалювати (без перескладання вікна)
    @Volatile protected var closed = false

    // Лічильники плавності: скільки кадрів прийшло, скільки намальовано (нових) і скільки пропущено, скільки мілісекунд
    // забрало створення картинки й малювання. Раз на секунду — рядок [stats] (на екрані поруч із режимом) і, якщо задано
    // -Dbmpcc.vstats=файл, дописується в файл. Додано 06.12.2026: «на екрані 5–10 кадрів».
    private val stIn = AtomicInteger(); private val stShown = AtomicInteger(); private val stLost = AtomicInteger(); private val stDraws = AtomicInteger()
    private val stPushNs = AtomicLong(); private val stDrawNs = AtomicLong(); private val stDrawMaxNs = AtomicLong()
    @Volatile private var stAt = System.nanoTime()
    override var stats by mutableStateOf(""); protected set

    private fun statsTick() {
        val now = System.nanoTime()
        if (now - stAt < 1_000_000_000L) return
        val sec = (now - stAt) / 1e9; stAt = now
        val fin = stIn.getAndSet(0); val shown = stShown.getAndSet(0); val lost = stLost.getAndSet(0); val draws = stDraws.getAndSet(0)
        val pushMs = stPushNs.getAndSet(0) / 1e6 / maxOf(1, fin); val drawMs = stDrawNs.getAndSet(0) / 1e6 / maxOf(1, draws); val drawMax = stDrawMaxNs.getAndSet(0) / 1e6
        stats = "${(fin / sec).roundToInt()} → ${(shown / sec).roundToInt()}"
        System.getProperty("bmpcc.vstats")?.let { f ->
            runCatching { File(f).appendText(String.format(java.util.Locale.ROOT, "in=%.1f shown=%.1f lost=%d draws=%.1f push_ms=%.2f draw_ms=%.2f draw_max_ms=%.1f\n", fin / sec, shown / sec, lost, draws / sec, pushMs, drawMs, drawMax)) }
        }
    }

    // Вимірювач різкості зони для автофокуса по зоні (Af.kt): працює лише поки зону задано
    override val analyzer: ua.bmpcc.control.ui.RoiAnalyzer? = ua.bmpcc.control.ui.RoiAnalyzer()
    // Стеження головою (HeadFollow.kt): лише місце предмета, без різкості; свій — фокус може тримати щось інше
    override val follower: ua.bmpcc.control.ui.RoiAnalyzer? = ua.bmpcc.control.ui.RoiAnalyzer(sharp = false)

    /** Кадр уже оброблений (шумодав і барвистість робить помічник): тут його лише показуємо. */
    protected fun push(w: Int, h: Int, rowBytes: Int, bgra: ByteArray, no: Long = 0) {
        val t0 = System.nanoTime()
        frameFix?.invoke(bgra, rowBytes * h)
        follower?.onFrame(bgra, w, h, rowBytes, no); analyzer?.onFrame(bgra, w, h, rowBytes, no); frameTap?.invoke(bgra, w, h)      // спершу стеження головою: фокус бере місце в нього
        val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        val n = rowBytes * h
        var buf = if (bgra.size >= n && !FRAME_COPY) pool.take(n) else null
        val img = buf?.let { b ->
            runCatching { b.bytes.clear(); b.bytes.put(bgra, 0, n); Image.makeRaster(info, b.data, rowBytes) }.getOrElse { pool.back(b); buf = null; null }
        } ?: Image.makeRaster(info, bgra, rowBytes)
        val shot = Shot(img, buf)
        if (closed) { shot.drop(); return }
        aspect = w.toFloat() / h
        if (pending.getAndSet(shot)?.also { it.drop() } != null) stLost.incrementAndGet()    // попередній не встигли показати — пропускаємо
        tick++
        stIn.incrementAndGet(); stPushNs.addAndGet(System.nanoTime() - t0)
        statsTick()
    }
    protected fun fail(code: String) { if (!closed) { error = code; state = "error" } }

    // Картинку просимо рівно такої ширини, як її показано: чіткіше (піксель у піксель) і не ганяємо зайвого
    private var needW = 0; private var askedW = 0; private var needAt = 0L
    protected open fun view(width: Int) {}
    private fun viewed(w: Int) {
        val now = System.currentTimeMillis()
        if (abs(w - needW) > 1) { needW = w; needAt = now }
        if (needW != askedW && (askedW == 0 || now - needAt > 250)) { askedW = needW; view(needW) }
    }

    override val assists: Boolean get() = true
    private var assist by mutableStateOf(ua.bmpcc.control.ui.Assist())
    override fun assist(a: ua.bmpcc.control.ui.Assist) { assist = a }

    @Composable override fun Picture(modifier: Modifier, fill: Boolean) {
        Canvas(modifier.clipToBounds()) {
            tick
            val t0 = System.nanoTime()
            pending.getAndSet(null)?.let { shown?.drop(); shown = it; stShown.incrementAndGet() }
            val img = shown?.image ?: return@Canvas
            val k = if (fill) maxOf(size.width / img.width, size.height / img.height) else minOf(size.width / img.width, size.height / img.height)
            var w = img.width * k; var h = img.height * k
            val a = assist
            viewed(maxOf(w.roundToInt(), if (a.focus || analyzer?.seeksFaces == true || follower?.seeksFaces == true) FACE_VIEW else MIN_VIEW))      // різкі краї у здрібненій картинці — усюди
            val exact = abs(w - img.width) < 2.5f                    // розмір уже той самий — без перерахунку пікселів
            if (exact) { w = img.width.toFloat(); h = img.height.toFloat() }
            val x = floor((size.width - w) / 2); val y = floor((size.height - h) / 2)
            drawIntoCanvas { c ->
                c.nativeCanvas.drawImageRect(img, Rect.makeWH(img.width.toFloat(), img.height.toFloat()), Rect.makeXYWH(x, y, w, h), if (exact) SamplingMode.DEFAULT else if (img.width > w * 1.5f) SMALLER else SamplingMode.LINEAR, null, true)
                if (a.any) AssistShader.draw(c.nativeCanvas, img, x, y, w, h, a, density)
            }
            val dt = System.nanoTime() - t0
            stDraws.incrementAndGet(); stDrawNs.addAndGet(dt)
            while (true) { val m = stDrawMaxNs.get(); if (dt <= m || stDrawMaxNs.compareAndSet(m, dt)) break }
        }
    }

    override fun close() {
        closed = true; stopCapture()
        pending.getAndSet(null)?.drop(); shown?.drop(); shown = null
        pool.close()
        tick++
    }
    protected abstract fun stopCapture()
}

// ------------------------------------------------------------------------------------------------ сеанс через помічника
internal object HelperCapture {
    @Volatile var audio: List<AudioInput> = emptyList(); private set     // звукові входи Mac з останнього `list`
    /** Перелік від помічника (команда `list` чи `list-ndi`); не відповів за 12 с — порожньо. */
    fun ask(vararg args: String): List<VideoDevice> {
        val h = CaptureHelper.get() ?: return emptyList()
        val p = runCatching { h.builder(args.toList()).start() }.getOrNull() ?: return emptyList()
        val read = CompletableFuture.supplyAsync { p.inputStream.readBytes() }
        val bytes = try { read.get(12, TimeUnit.SECONDS) } catch (e: Exception) { p.destroyForcibly(); return emptyList() }
        val all = runCatching { Json.parse(String(bytes, Charsets.UTF_8)).obj() }.getOrNull() ?: return emptyList()
        if ("audio" in all) audio = runCatching { all["audio"].arr().map { it.obj() }.map { AudioInput(it.str("id"), it.str("name")) } }.getOrDefault(emptyList())
        return runCatching { all["devices"].arr().map { it.obj() }.map { d ->
            VideoDevice(d.str("id"), d.str("kind"), d.str("name"), d.str("port"), d.bool("busy"), d.bool("shared"),
                d["modes"].arr().map { it.obj() }.map { VideoMode(it.str("id"), it.str("label")) })
        } }.getOrDefault(emptyList())
    }

    fun devices(): List<VideoDevice> = ask(*listOfNotNull("list", "--test".takeIf { System.getProperty("video") != null }).toTypedArray())

    @Volatile internal var stopping: Process? = null              // попередній помічник, що саме звільняє пристрій (чи назву джерела NDI)

    class Session(dev: VideoDevice, mode: String, maxWidth: Int, shareName: String?) : DesktopSession() {
        override var share by mutableStateOf(if (shareName != null) VideoShare() else null); private set
        @Volatile private var proc: Process? = null
        override var engine by mutableStateOf<VideoEngine?>(null); private set
        override var levels by mutableStateOf<AudioLevels?>(null); private set
        override val processes: Boolean get() = true
        override val hasSound: Boolean get() = true
        override val fitsWidth: Boolean get() = true
        // Останнє значення кожної команди: задане, поки помічник запускається, дійде до нього після запуску
        private val want = LinkedHashMap<String, String>()
        private fun tell(key: String, value: String) = synchronized(want) { if (want.put(key, value) != value) send("$key $value") }
        override fun process(denoise: Int, vibrance: Int) { tell("denoise", "$denoise"); tell("vib", "$vibrance") }
        override fun compare(on: Boolean) = tell("raw", if (on) "1" else "0")
        override fun sound(source: String, first: Int, listen: Boolean, volume: Int) {
            tell("volume", "$volume"); tell("pair", "$first"); tell("audio", source); tell("listen", if (listen) "1" else "0")
        }
        override fun view(width: Int) = tell("width", "${width.coerceIn(MIN_VIEW, 4096)}")
        override val canSee: Boolean get() = true
        @Volatile private var eyes: ((ua.bmpcc.control.core.EyeShot) -> Unit)? = null
        override fun eye(hz: Int, sink: ((ua.bmpcc.control.core.EyeShot) -> Unit)?) { eyes = sink; tell("eye", "$hz") }
        /** Живий сеанс сам віддає картинку пульту (RTSP), а якщо роздає NDI — ще й слугує джерелом NDI для нього. */
        val alive: Boolean get() = !closed && state != "error"
        val sharing: Boolean get() = share != null
        fun setPtz(on: Boolean) = send("ptz " + if (on) 1 else 0)
        // оголошені до init: attach() там же їх читає
        @Volatile private var rtspSent = 0
        @Volatile private var rtspUp = 0                 // порт, який помічник справді слухає (з повідомлення 'R')
        /** Повторюється щокілька секунд: не відкрився порт (ще зайнятий попереднім помічником) — спробуємо знову. */
        fun setRtsp(port: Int) {
            if (port == rtspSent && rtspUp == port) return
            rtspSent = port
            send("rtsp $port")
        }
        init {
            analyzer?.finder = HelperFaces { CaptureHelper.get() }      // запуститься лише з першим кадром, коли обличчя комусь потрібні
            follower?.finder = HelperFaces { CaptureHelper.get() }
            analyzer?.zoneWanted = { z -> tell("luma", z?.joinToString(" ") { String.format(java.util.Locale.ROOT, "%.4f", it) } ?: "0") }
            DesktopNdiPtz.attach(this)
            val h = CaptureHelper.get()
            if (h == null) fail("nocapture")
            else thread(isDaemon = true, name = "bmpcc-video") {
                stopping?.waitFor(2500, TimeUnit.MILLISECONDS)      // інакше карта ще «зайнята» нами ж
                if (closed) return@thread
                val started = try {
                    h.run(listOf("run", "--device", dev.id, "--mode", mode, "--maxw", "1280") +
                        (shareName?.let { listOf("--share", it) } ?: emptyList()) +
                        (if (shareName != null && DesktopNdiPtz.on) listOf("--ptz") else emptyList()))
                } catch (e: Exception) { null }
                if (started == null) { fail("start"); return@thread }
                synchronized(want) { proc = started.process; want.forEach { (k, v) -> send("$k $v") } }
                if (shareName != null) setPtz(DesktopNdiPtz.on)             // стан міг змінитись, поки запускався помічник
                if (DesktopNdiPtz.rtsp != 0) setRtsp(DesktopNdiPtz.rtsp)
                if (closed) stopCapture() else read(started.messages)
                started.close()
            }
        }

        // Повідомлення помічника: "BMV1", тип, прапорці, 2 байти, довжина (LE); 'S' — стан (JSON), 'F' — кадр.
        // Кадр (і всяке інше повідомлення) читаємо шматками PIPE_CHUNK просто в масив. Один readFully на весь кадр (4–33 МБ)
        // змушував JDK на кожному читанні з каналу (а їх ≤ 64 КБ) виділяти й звільняти буфер розміром з увесь залишок — мільйони
        // сторінок пам’яті за секунду: 1080p доходив лише 20 к/с, 4K — 13 (стенд 06.12.2026), хоча сам помічник видає 60 і 17.
        private fun DataInputStream.readChunked(dst: ByteArray, len: Int) {
            var off = 0
            while (off < len) {
                val n = read(dst, off, minOf(PIPE_CHUNK, len - off))
                if (n < 0) throw java.io.EOFException()
                off += n
            }
        }

        private fun read(messages: InputStream) {
            val inp = DataInputStream(messages)
            val head = ByteArray(12); val fh = ByteArray(32)
            var px = ByteArray(0)
            try {
                while (!closed) {
                    inp.readFully(head)
                    if (String(head, 0, 4, Charsets.US_ASCII) != "BMV1") break
                    val n = ByteBuffer.wrap(head, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    if (n < 0 || n > 80 shl 20) break
                    if (head[4].toInt().toChar() == 'F' && n > 32) {
                        inp.readFully(fh)
                        val b = ByteBuffer.wrap(fh).order(ByteOrder.LITTLE_ENDIAN)
                        val w = b.getInt(0); val h = b.getInt(4); val row = b.getInt(8)
                        if (px.size != n - 32) px = ByteArray(n - 32)
                        inp.readChunked(px, px.size)
                        if (w <= 0 || h <= 0 || row < w * 4 || row.toLong() * h > px.size) continue
                        push(w, h, row, px, b.getLong(24))
                        format = "${b.getInt(12)}×${b.getInt(16)} · ${fpsText(b.getFloat(20).toDouble())}"
                        if (state != "running" && !closed) state = "running"
                    } else {
                        val body = ByteArray(n); inp.readChunked(body, n)
                        val kind = head[4].toInt().toChar()
                        if (kind == 'S') {
                            val j = Json.parse(String(body, Charsets.UTF_8)).obj()
                            if (!closed) { error = j.str("error"); state = j.str("state") }
                        } else if (kind == 'N') {
                            val j = Json.parse(String(body, Charsets.UTF_8)).obj()
                            val name = j.str("name")
                            if (name.isNotEmpty()) NdiSources.own = name
                            if (!closed) share = VideoShare(name, (j.num("receivers") ?: 0.0).toInt(), j.str("error"))
                            DesktopNdiPtz.handle('N', body)
                        } else if (kind == 'P') DesktopNdiPtz.handle('P', body)
                        else if (kind == 'R') rtspUp = DesktopNdiPtz.rtspReport(this, body)
                        else if (kind == 'L' && n > 40) {
                            val b = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
                            val w = b.getInt(0); val h = b.getInt(4)
                            if (w > 0 && h > 0 && w * h <= n - 40) analyzer?.onLuma(body, 40, w, h, b.getInt(8), b.getInt(12), b.getInt(16), b.getInt(20), b.getInt(24), b.getLong(32))
                        } else if (kind == 'E' && n > 24) {
                            val b = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
                            val w = b.getInt(0); val h = b.getInt(4)
                            if (w > 0 && h > 0 && w * h * 3 == n - 24) eyes?.invoke(ua.bmpcc.control.core.EyeShot(w, h, b.getInt(8), b.getInt(12), body.copyOfRange(24, n).also { eyeFix?.invoke(it, w * h) }))
                        } else if (kind == 'A') {
                            val j = Json.parse(String(body, Charsets.UTF_8)).obj()
                            fun db(k: String) = j[k].arr().map { (it as? Number)?.toFloat() ?: -120f }.toFloatArray()
                            if (!closed) levels = AudioLevels(db("peak"), db("rms"), (j.num("pair") ?: 0.0).toInt(), j.bool("zero"), j.str("error"))
                        } else if (kind == 'G') {
                            val j = Json.parse(String(body, Charsets.UTF_8)).obj()
                            if (!closed) engine = VideoEngine(j.str("gpu"), (j.num("ms") ?: 0.0).toFloat())
                        }
                    }
                }
            } catch (_: Exception) {}
            if (!closed && state != "error") fail("gone")
        }

        /** Команда помічникові (рядок у stdin). */
        private fun send(line: String) {
            val p = proc ?: return
            synchronized(this) { runCatching { p.outputStream.write("$line\n".toByteArray()); p.outputStream.flush() } }
        }
        override fun preview(on: Boolean) = tell("preview", if (on) "1" else "0")

        override fun stopCapture() {
            analyzer?.finder?.close(); follower?.finder?.close()
            val p = proc; proc = null
            if (p != null) {
                stopping = p
                runCatching { p.outputStream.close() }                // кінець вводу — помічник зупиняє захоплення й виходить
                thread(isDaemon = true) { if (!p.waitFor(1500, TimeUnit.MILLISECONDS)) p.destroyForcibly() }
            }
            DesktopNdiPtz.detach(this)                               // після stopping: заставка зачекає, поки порт і назва звільняться
        }
    }
}

/**
 * Те, що пульт отримує від комп’ютера: джерело NDI з PTZ-можливостями («NDI PTZ») і картинка H.264 по RTSP (для монітора пульта).
 * Хто це віддає: відкритий сеанс захоплення — сам (NDI лише коли він роздає сигнал, RTSP завжди); чого він не несе, віддає
 * окремий маленький помічник із заставкою (`--device ptz:slate`) під тими самими назвою й портом — пульт перепідключається
 * до нього сам.
 */
internal object DesktopNdiPtz : NdiPtzBackend {
    override val available: Boolean get() = NdiSources.runtime && CaptureHelper.get() != null
    @Volatile var listener: NdiPtzListener? = null; private set
    @Volatile var on = false; private set
    @Volatile var rtsp = 0; private set                       // порт RTSP (0 — не віддавати)
    @Volatile private var rtspListener: RtspListener? = null
    private var session: HelperCapture.Session? = null
    private var slate: Process? = null
    private var slateArgs: List<String> = emptyList()
    private var slateRtspUp = 0
    private var slateSaid = 0                                 // коли заставці востаннє нагадували про порт
    private var starting = false
    private var watch: Thread? = null

    @Synchronized override fun configure(on: Boolean, listener: NdiPtzListener?) {
        this.on = on && available; this.listener = listener
        changed()
    }
    @Synchronized fun serve(port: Int, listener: RtspListener?) {
        rtsp = if (CaptureHelper.get()?.video == true) port else 0
        rtspListener = listener
        changed()
        if (rtsp == 0) listener?.state(0, 0, "", "")
    }
    private fun changed() {
        if ((on || rtsp != 0) && watch == null) watch = thread(isDaemon = true, name = "bmpcc-ptz-watch") { while (true) { Thread.sleep(3000); reconcile() } }
        reconcile()
    }
    @Synchronized fun attach(s: HelperCapture.Session) { session = s; reconcile() }
    @Synchronized fun detach(s: HelperCapture.Session) { if (session === s) { session = null; reconcile() } }

    /** Які помічник-заставка має бути ключі (порожньо — заставка не потрібна). */
    private fun wantSlate(): List<String> {
        val s = session?.takeIf { it.alive }
        val ndi = on && s?.sharing != true
        val video = rtsp != 0 && s == null
        return (if (ndi) listOf("--share", SHARE_NAME, "--ptz") else emptyList()) + (if (video) listOf("--rtsp", rtsp.toString()) else emptyList())
    }

    /** Привести все до потрібного. Викликається після кожної зміни й раз на 3 с. */
    @Synchronized private fun reconcile() {
        val s = session
        if (s != null) {
            if (s.alive) { if (s.sharing) s.setPtz(on); s.setRtsp(rtsp) } else s.setRtsp(0)
        }
        val args = wantSlate()
        if (slate != null && slateArgs != args) stopSlate()
        if (args.isEmpty()) stopSlate() else startSlate()
        // порт ще зайнятий попереднім помічником — нагадуємо заставці
        val p = slate
        if (p != null && "--rtsp" in slateArgs && slateRtspUp != rtsp && ++slateSaid % 2 == 0) say(p, "rtsp $rtsp")
        if (!on) listener?.state("", 0, "")
    }

    private fun say(p: Process, line: String) { runCatching { p.outputStream.write("$line\n".toByteArray()); p.outputStream.flush() } }

    private fun startSlate() {
        if (starting || slate?.isAlive == true) return
        val h = CaptureHelper.get() ?: return
        starting = true
        thread(isDaemon = true, name = "bmpcc-ptz-slate") {
            Thread.sleep(600)                                          // під час перезапуску відео сеанс повертається сам
            HelperCapture.stopping?.waitFor(2500, TimeUnit.MILLISECONDS)            // та сама назва й порт: дати попередньому помічнику вийти
            val args = synchronized(this) { wantSlate().also { if (it.isEmpty()) starting = false } }
            if (args.isEmpty()) return@thread
            val started = try { h.run(listOf("run", "--device", "ptz:slate", "--maxw", "160") + args) } catch (e: Exception) { null }
            val p = started?.process
            val proc = synchronized(this) {
                starting = false
                if (p == null) { if (on) listener?.state("", 0, "start"); rtspListener?.state(0, 0, "", "start"); null }
                else if (wantSlate() != args) { HelperCapture.stopping = p; runCatching { p.outputStream.close() }; null }   // поки запускався, усе змінилось
                else { slate = p; slateArgs = args; slateRtspUp = 0; slateSaid = 0; p }
            } ?: return@thread
            say(proc, "preview 0")
            read(proc, started!!.messages)
            started.close()
            synchronized(this) { if (slate === proc) slate = null }
        }
    }
    private fun stopSlate() {
        val p = slate ?: return; slate = null
        HelperCapture.stopping = p
        runCatching { p.outputStream.close() }                                   // кінець вводу — помічник виходить
        thread(isDaemon = true) { if (!p.waitFor(1500, TimeUnit.MILLISECONDS)) p.destroyForcibly() }
    }

    /** Повідомлення помічника-заставки: 'N' (назва джерела, приймачі), 'P' (команди пульта), 'R' (стан RTSP); кадри пропускаємо. */
    private fun read(p: Process, messages: InputStream) {
        val inp = DataInputStream(messages); val head = ByteArray(12)
        try {
            while (true) {
                inp.readFully(head)
                if (String(head, 0, 4, Charsets.US_ASCII) != "BMV1") break
                val n = ByteBuffer.wrap(head, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (n < 0 || n > 80 shl 20) break
                val kind = head[4].toInt().toChar()
                if (kind != 'N' && kind != 'P' && kind != 'R') { inp.skipNBytes(n.toLong()); continue }
                val body = ByteArray(n); inp.readFully(body)
                if (kind == 'R') rtspReport(p, body) else handle(kind, body)
            }
        } catch (_: Exception) {}
    }

    /** 'P' — XML команди пульта; 'N' — стан джерела (JSON). Викликають і сеанс сплиттера. */
    fun handle(kind: Char, body: ByteArray) {
        val l = listener ?: return
        when (kind) {
            'P' -> l.command(String(body, Charsets.UTF_8))
            'N' -> runCatching { val j = Json.parse(String(body, Charsets.UTF_8)).obj(); l.state(j.str("name"), (j.num("receivers") ?: 0.0).toInt(), j.str("error")) }
        }
    }

    /** 'R' від помічника [from] (сеанс чи заставка): на екран — лише від того, хто віддає зараз. Повертає порт, який він слухає. */
    @Synchronized fun rtspReport(from: Any, body: ByteArray): Int {
        val j = runCatching { Json.parse(String(body, Charsets.UTF_8)).obj() }.getOrNull() ?: return 0
        val port = (j.num("port") ?: 0.0).toInt()
        val current: Any? = session?.takeIf { it.alive } ?: slate
        if (from === slate) slateRtspUp = port
        if (from === current && rtsp != 0) rtspListener?.state(port, (j.num("viewers") ?: 0.0).toInt(), j.str("encoder").takeIf { it == "hw" || it == "sw" } ?: "", j.str("error"))
        return port
    }
}

/** Те саме, але як «віддавач картинки» для спільного коду (працює й без NDI). */
internal object DesktopRtsp : RtspBackend {
    override val available: Boolean get() = CaptureHelper.get()?.video == true
    override fun serve(port: Int, listener: RtspListener?) = DesktopNdiPtz.serve(port, listener)
}

/** Джерела NDI в мережі: пошук триває до 3 с, тож окремо й у фоні; зниклі тримаємо в переліку ще хвилину. */
internal object NdiSources {
    val runtime: Boolean by lazy { NdiRuntime.library() != null }
    @Volatile var changed: (() -> Unit)? = null
    @Volatile var own = ""                                      // наше джерело (сплиттер) — у перелік не ставимо
    private val seen = HashMap<String, Pair<VideoDevice, Long>>()
    private var searching = false
    private var at = 0L

    /** Відоме зараз; заодно, не частіше ніж раз на 8 с, шукає знову (про зміни скаже [changed]). */
    fun list(): List<VideoDevice> {
        search()
        return synchronized(seen) { seen.values.map { it.first }.filter { it.name != own }.sortedBy { it.name } }
    }

    private fun search() {
        synchronized(seen) { if (searching || System.currentTimeMillis() - at < 8000) return; searching = true }
        thread(isDaemon = true, name = "bmpcc-ndi") {
            var dirty = false
            try {
                val found = HelperCapture.ask("list-ndi")
                val now = System.currentTimeMillis()
                synchronized(seen) {
                    val before = seen.keys.toSet()
                    for (d in found) seen[d.id] = d to now
                    seen.values.removeAll { now - it.second > 60000 }
                    dirty = seen.keys != before
                }
            } finally { synchronized(seen) { at = System.currentTimeMillis(); searching = false } }
            if (dirty) changed?.invoke()
        }
    }
}

// ------------------------------------------------------------------------------------------------------------ Windows
internal object WinCapture {
    private fun id(uid: String) = "win:$uid"

    fun devices(): List<VideoDevice> {
        val ctx = try { OpenPnpCapture() } catch (e: Throwable) { return emptyList() }
        try {
            val list = ctx.devices.map { d ->
                val modes = d.formats.filter { it.formatInfo.width in 320..4096 }
                    .sortedByDescending { it.formatInfo.width.toLong() * it.formatInfo.height * 1000 + it.formatInfo.fps }
                    .map { f -> val i = f.formatInfo; VideoMode(f.formatId.toString(), "${i.width}×${i.height} · ${i.fps}") }
                    .distinctBy { it.label }
                VideoDevice(id(d.uniqueId), if (Sources.isBlackmagic(d.name)) "decklink" else "camera", d.name, modes = modes)
            }
            return list + listOfNotNull(VideoDevice("test:bars", "test", "Test pattern").takeIf { System.getProperty("video") != null })
        } finally { ctx.close() }
    }

    class Session(private val dev: VideoDevice, private val mode: String) : DesktopSession() {
        @Volatile private var nrLevel = 0
        @Volatile private var vibLevel = 0
        @Volatile private var asIs = false
        override val processes: Boolean get() = true
        override val fitsWidth: Boolean get() = true
        override fun process(denoise: Int, vibrance: Int) { nrLevel = denoise; vibLevel = vibrance }
        override fun compare(on: Boolean) { asIs = on }
        override val canSee: Boolean get() = true
        @Volatile private var eyes: ((ua.bmpcc.control.core.EyeShot) -> Unit)? = null
        @Volatile private var eyeHz = 0
        private var eyeAt = 0L
        override fun eye(hz: Int, sink: ((ua.bmpcc.control.core.EyeShot) -> Unit)?) { eyes = sink; eyeHz = hz }
        init { thread(isDaemon = true, name = "bmpcc-video") { run() } }
        private fun run() {
            var ctx: OpenPnpCapture? = null; var stream: CaptureStream? = null
            try {
                val c = OpenPnpCapture(); ctx = c
                val d = c.devices.firstOrNull { id(it.uniqueId) == dev.id } ?: return fail("gone")
                // «Авто»: найбільший кадр до 1920 з частотою від 24
                val pick = d.formats.firstOrNull { it.formatId.toString() == mode }
                    ?: d.formats.filter { it.formatInfo.width <= 1920 && it.formatInfo.fps >= 24 }.maxByOrNull { it.formatInfo.width.toLong() * it.formatInfo.height * 1000 + it.formatInfo.fps }
                    ?: d.formats.firstOrNull() ?: return fail("mode")
                val s = d.openStream(pick); stream = s
                var argb = IntArray(0); var bytes = ByteArray(0)
                val nr = ua.bmpcc.control.ui.TemporalDenoise(); val color = ua.bmpcc.control.ui.Vibrance()
                var last = System.currentTimeMillis()
                while (!closed) {
                    if (!s.hasNewFrame()) {
                        Thread.sleep(4)
                        if (System.currentTimeMillis() - last > 2500) state = "nosignal"
                        continue
                    }
                    val img = s.capture(); val w = img.width; val h = img.height
                    if (argb.size != w * h) { argb = IntArray(w * h); bytes = ByteArray(w * h * 4) }
                    img.getRGB(0, 0, w, h, argb, 0, w)
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(argb)       // 0xAARRGGBB → B G R A
                    val now = System.currentTimeMillis()
                    if (eyeHz > 0 && now - eyeAt >= 1000 / eyeHz - 8) { eyeAt = now; ua.bmpcc.control.core.Sight.shrink(bytes, w, h, w * 4)?.let { eyes?.invoke(it) } }
                    if (!asIs) { nr.apply(bytes, w, h, w * 4, nrLevel); color.apply(bytes, w, h, w * 4, vibLevel) }
                    push(w, h, w * 4, bytes)
                    last = System.currentTimeMillis()
                    format = "$w×$h · ${pick.formatInfo.fps}"
                    state = "running"
                }
            } catch (e: Throwable) {
                fail("start")              // openpnp не розрізняє «зайнятий» і «не запустився»
            } finally {
                runCatching { stream?.close() }; runCatching { ctx?.close() }
            }
        }
        override fun stopCapture() {}                              // потік сам помітить closed і закриє пристрій
    }
}
