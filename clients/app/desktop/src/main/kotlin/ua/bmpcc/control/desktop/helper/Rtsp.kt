// Картинка для монітора PTZ-пульта: H.264 по RTSP. Сервер — те саме, що desktop/native/mac/rtsp.h (OPTIONS, DESCRIBE, SETUP по
// UDP і TCP, PLAY, PAUSE, TEARDOWN; пакетизація RFC 6184). Кодер на Windows — ffmpeg.exe з ресурсів програми: сирі кадри йому у
// stdin, готовий H.264 він повертає пакетами RTP на 127.0.0.1, а сервер збирає з них кадри й роздає глядачам під своїми
// номерами. Кодує лише поки є глядач.
package ua.bmpcc.control.desktop.helper

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlin.random.Random

private fun u16(d: ByteArray, at: Int) = (d[at].toInt() and 255 shl 8) or (d[at + 1].toInt() and 255)

/** Пакети RTP (H.264) → кадри: список NAL; кадр готовий на пакеті з позначкою кінця. */
internal class RtpDepacketizer(private val onFrame: (List<ByteArray>) -> Unit) {
    private val nals = ArrayList<ByteArray>()
    private var fu: ByteArrayOutputStream? = null
    private var seq = -1
    private var source = 0

    private fun add(n: ByteArray) { val t = n[0].toInt() and 31; if (t != 9 && t != 12) nals.add(n) }

    fun packet(d: ByteArray, len: Int) {
        if (len < 13 || d[0].toInt() and 0xC0 != 0x80 || (d[1].toInt() and 0x7F) in 72..76) return          // 72…76 — RTCP
        val s = u16(d, 2); val src = (u16(d, 8) shl 16) or u16(d, 10)
        if (src != source) { fu = null; nals.clear() } else if (s != (seq + 1 and 0xFFFF)) fu = null
        source = src; seq = s
        var off = 12 + (d[0].toInt() and 15) * 4
        if (d[0].toInt() and 0x10 != 0 && off + 4 <= len) off += 4 + u16(d, off + 2) * 4
        val end = if (d[0].toInt() and 0x20 != 0) len - (d[len - 1].toInt() and 255) else len
        if (off >= end) return
        when (d[off].toInt() and 31) {
            in 1..23 -> add(d.copyOfRange(off, end))
            24 -> {                                                         // STAP-A: кілька NAL в одному пакеті
                var p = off + 1
                while (p + 2 <= end) { val n = u16(d, p); p += 2; if (n == 0 || p + n > end) break; add(d.copyOfRange(p, p + n)); p += n }
            }
            28 -> if (end - off > 2) {                                      // FU-A: NAL шматками
                val h = d[off + 1].toInt()
                if (h and 0x80 != 0) fu = ByteArrayOutputStream().apply { write((d[off].toInt() and 0xE0) or (h and 31)) }
                fu?.write(d, off + 2, end - off - 2)
                if (h and 0x40 != 0) { fu?.let { add(it.toByteArray()) }; fu = null }
            }
        }
        if (d[1].toInt() and 0x80 != 0 && nals.isNotEmpty()) { onFrame(nals.toList()); nals.clear() }
    }
}

internal interface H264Encoder {
    val kind: String                                    // «hw» / «sw»
    var onFrame: ((List<ByteArray>) -> Unit)?
    val sps: ByteArray?
    val pps: ByteArray?
    /** Прогрів: вибрати кодер і дістати з нього SPS/PPS (вони потрібні вже на DESCRIBE). */
    fun prepare(): Boolean
    /** Щільний кадр BGRA; готові кадри H.264 приходять в [onFrame]. */
    fun encode(px: ByteArray, w: Int, h: Int)
    fun idle()                                          // глядачів немає
    fun close()

    companion object {
        fun create(): H264Encoder? {
            System.getProperty("bmpcc.rtsp.pull")?.let { return ua.bmpcc.control.desktop.PullEncoder(it) }     // перевірка на Mac (HelperSim.kt)
            return FfmpegEncoder.find()?.let { FfmpegEncoder(it) }
        }
    }
}

internal class FfmpegEncoder(private val exe: File) : H264Encoder {
    class Choice(val codec: String, val hw: Boolean, val pix: String, vararg val extra: String)

    @Volatile override var onFrame: ((List<ByteArray>) -> Unit)? = null
    @Volatile override var sps: ByteArray? = null; private set
    @Volatile override var pps: ByteArray? = null; private set
    override val kind: String get() = chosen?.let { if (it.hw) "hw" else "sw" } ?: "—"
    val codec: String get() = chosen?.codec ?: ""

    @Volatile private var chosen: Choice? = null
    private val bad = HashSet<Choice>()
    @Volatile private var gaveUpAt = 0L                // коли перебрали всі кодери й жоден не запрацював
    private var rtp: DatagramSocket? = null
    private var rtcp: DatagramSocket? = null
    @Volatile private var proc: Process? = null
    private var width = 0
    private var height = 0
    private var startedAt = 0L
    @Volatile private var unanswered = 0L              // коли віддали перший кадр, на який кодер ще не відповів
    @Volatile private var closed = false

    private val depacketizer = RtpDepacketizer { nals ->
        for (n in nals) when (n[0].toInt() and 31) { 7 -> sps = n; 8 -> pps = n }
        unanswered = 0
        onFrame?.invoke(nals)
    }

    private fun open(): Boolean {
        if (rtp != null) return true
        val local = InetAddress.getByName("127.0.0.1")
        repeat(40) {
            val port = 20000 + Random.nextInt(20000) * 2
            var a: DatagramSocket? = null
            try {
                a = DatagramSocket(InetSocketAddress(local, port))
                rtcp = DatagramSocket(InetSocketAddress(local, port + 1))           // звіти ffmpeg: порт тримаємо, не читаємо
                a.receiveBufferSize = 4 shl 20
                rtp = a
                thread(isDaemon = true, name = "rtsp-ffmpeg-in") {
                    val buf = ByteArray(65536); val p = DatagramPacket(buf, buf.size)
                    while (!closed) { try { p.length = buf.size; a.receive(p); depacketizer.packet(buf, p.length) } catch (e: IOException) { break } }
                }
                thread(isDaemon = true, name = "rtsp-ffmpeg-watch") {
                    while (!closed) {
                        Thread.sleep(500)
                        val since = unanswered
                        if (since != 0L && nowMs() - since > 4000) {          // кадри віддаємо, відповіді нема — кодер завис
                            System.err.println("[rtsp] кодер $codec мовчить 4 с — міняємо")
                            chosen?.let { synchronized(bad) { bad.add(it) } }; chosen = null; unanswered = 0
                            proc?.destroyForcibly()
                        }
                    }
                }
                return true
            } catch (e: IOException) { a?.close() }
        }
        return false
    }

    fun command(c: Choice, w: Int, h: Int, port: Int): List<String> = listOf(exe.path, "-hide_banner", "-loglevel", "error", "-nostats",
        "-fflags", "nobuffer", "-probesize", "32", "-analyzeduration", "0",
        "-f", "rawvideo", "-pix_fmt", "bgra", "-video_size", "${w}x$h", "-framerate", "30", "-i", "pipe:0",
        // поля додаємо в yuv420p (pad його напевно вміє), а вже тоді — формат кодера
        "-vf", "scale=1280:720:force_original_aspect_ratio=decrease:force_divisible_by=2:out_color_matrix=bt709:out_range=tv,format=yuv420p,pad=1280:720:(ow-iw)/2:(oh-ih)/2" +
            (if (c.pix == "yuv420p") "" else ",format=${c.pix}"),
        "-an", "-c:v", c.codec) + c.extra + listOf("-b:v", "3M", "-maxrate", "3M", "-bufsize", "1500k", "-g", "30", "-bf", "0",
        "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv",
        "-bsf:v", "dump_extra=freq=keyframe", "-flush_packets", "1", "-f", "rtp", "-payload_type", "96", "rtp://127.0.0.1:$port?pkt_size=1400")

    private fun launch(c: Choice, w: Int, h: Int): Process? = runCatching {
        val pb = ProcessBuilder(command(c, w, h, rtp!!.localPort))
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.INHERIT)
        val env = pb.environment()
        val key = env.keys.firstOrNull { it.equals("PATH", true) } ?: "PATH"
        // msvcp140.dll та інші бібліотеки Visual C++ — поруч з нашою Java
        env[key] = listOf(exe.parent, File(System.getProperty("java.home"), "bin").path, env[key] ?: "").joinToString(File.pathSeparator)
        pb.start()
    }.onFailure { it.printStackTrace() }.getOrNull()

    /** Три чорні кадри крізь кодер: чи він тут є і чи віддає SPS/PPS. */
    fun test(c: Choice): Boolean {
        if (!open()) return false
        sps = null; pps = null
        val p = launch(c, 640, 360) ?: return false
        runCatching { val black = ByteArray(640 * 360 * 4); repeat(3) { p.outputStream.write(black) }; p.outputStream.close() }
        val ok = p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0
        if (!ok) p.destroyForcibly()
        val end = nowMs() + 500
        while (ok && (sps == null || pps == null) && nowMs() < end) Thread.sleep(20)
        return ok && sps != null && pps != null
    }

    override fun prepare(): Boolean {
        chosen = CHOICES.firstOrNull { c -> synchronized(bad) { c !in bad } && test(c) }
        // не запрацював жоден: знову пробуємо не раніше ніж за RETRY_MS і вже всі — може, драйвер відеокарти ожив
        gaveUpAt = if (chosen == null) nowMs() else 0L
        if (chosen == null) synchronized(bad) { bad.clear() }
        System.err.println(if (chosen == null) "[rtsp] жоден кодер H.264 не працює" else "[rtsp] кодер: $codec")
        return chosen != null
    }

    override fun encode(px: ByteArray, w: Int, h: Int) {
        if (closed) return
        val c = chosen ?: run {
            stop()
            if (gaveUpAt != 0L && nowMs() - gaveUpAt < RETRY_MS) return         // інакше на кожному кадрі — п’ять запусків ffmpeg
            if (!prepare()) return
            chosen!!
        }
        var p = proc
        if (p == null || !p.isAlive || w != width || h != height) {
            if (p != null && !p.isAlive && w == width && h == height && nowMs() - startedAt < 3000) {      // одразу падає — інший кодер
                synchronized(bad) { bad.add(c) }; chosen = null; proc = null; return
            }
            stop()
            p = launch(c, w, h) ?: return
            proc = p; width = w; height = h; startedAt = nowMs()
        }
        if (unanswered == 0L) unanswered = nowMs()
        try {
            p.outputStream.write(px, 0, w * 4 * h)
            p.outputStream.flush()
        } catch (e: IOException) { stop() }
    }

    private fun stop() {
        unanswered = 0
        val p = proc ?: return
        proc = null
        runCatching { p.outputStream.close() }
        if (!p.waitFor(800, TimeUnit.MILLISECONDS)) p.destroyForcibly()
    }

    override fun idle() = stop()
    override fun close() { closed = true; stop(); rtp?.close(); rtcp?.close(); rtp = null }

    companion object {
        private const val RETRY_MS = 15_000L
        fun find(): File? = listOfNotNull(System.getProperty("bmpcc.ffmpeg"), System.getProperty("compose.application.resources.dir")?.let { "$it/ffmpeg/ffmpeg.exe" })
            .map(::File).firstOrNull { it.isFile }?.absoluteFile      // у пакеті тека ресурсів задана відносно

        // апаратні (NVIDIA, Intel), потім програмні (Windows Media Foundation, OpenH264)
        val CHOICES = listOf(
            Choice("h264_nvenc", true, "nv12", "-preset", "p3", "-tune", "ll", "-rc", "cbr", "-zerolatency", "1", "-delay", "0", "-profile:v", "main"),
            Choice("h264_qsv", true, "nv12", "-preset", "veryfast", "-profile:v", "main", "-async_depth", "1"),
            Choice("h264_mf", false, "nv12", "-rate_control", "cbr", "-scenario", "video_conference"),
            Choice("libopenh264", false, "yuv420p"),
            Choice("h264_mf", false, "nv12"),
        )
    }
}

internal class RtspServer(private val encoder: H264Encoder, private val onState: (String) -> Unit) {
    @Volatile var running = false; private set
    var port = 0; private set
    private var server: ServerSocket? = null
    private val clients = CopyOnWriteArrayList<Client>()
    private val playing = AtomicInteger()
    val viewers: Int get() = playing.get()
    val encoderName: String get() = encoder.kind

    private val slotLock = Object()
    private var slot = ByteArray(0)
    private var slotW = 0
    private var slotH = 0
    private var hasSlot = false
    @Volatile private var nextSlot = 0L
    private var udp: DatagramSocket? = null
    private var udpRtcp: DatagramSocket? = null
    private val t0 = nowMs()
    @Volatile private var sps: ByteArray? = null
    @Volatile private var pps: ByteArray? = null

    /** "" — пішло; "encoder" чи "bind" — ні. */
    fun start(p: Int): String {
        if (!encoder.prepare()) { encoder.close(); return "encoder" }
        sps = encoder.sps; pps = encoder.pps
        val s = try {
            ServerSocket().apply {
                if (!System.getProperty("os.name").startsWith("Windows")) reuseAddress = true       // у Windows це дозволило б зайняти чужий порт
                bind(InetSocketAddress(p), 8)
            }
        } catch (e: IOException) { encoder.close(); return "bind" }
        server = s; port = p; running = true
        encoder.onFrame = ::deliver
        thread(isDaemon = true, name = "rtsp-accept") {
            while (running) {
                val socket = try { s.accept() } catch (e: IOException) { break }
                val c = Client(socket)
                clients.add(c)
                thread(isDaemon = true, name = "rtsp-write") { c.writer() }
                thread(isDaemon = true, name = "rtsp-client") { serve(c) }
            }
        }
        thread(isDaemon = true, name = "rtsp-encode") { encodeLoop() }
        thread(isDaemon = true, name = "rtsp-rtcp") {
            while (running) {
                Thread.sleep(300)
                val now = nowMs()
                for (c in clients) if (c.playing && !c.dead && c.packets > 0 && now - c.reportAt >= 2000) { c.reportAt = now; c.report(now) }
            }
        }
        return ""
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { server?.close() }
        clients.forEach { it.close() }
        encoder.onFrame = null
        synchronized(slotLock) { slotLock.notifyAll() }
        encoder.close()
        udp?.close(); udpRtcp?.close()
        playing.set(0)
    }

    /** Чи потрібен кадр: є глядач і настав час наступного (не частіше ≈30 за секунду). */
    fun wantsFrame() = running && playing.get() > 0 && nowMs() >= nextSlot

    fun feed(px: ByteArray, w: Int, h: Int, stride: Int) {
        if (!wantsFrame() || w < 2 || h < 2) return
        val now = nowMs()
        nextSlot = maxOf(now, nextSlot + if (w > 2500) 66 else 33)
        synchronized(slotLock) {
            val half = w > 2500                                            // 4K: удвічі менше ще до кодера — інакше канал не встигне
            val dw = if (half) w / 2 and 1.inv() else w
            val dh = if (half) h / 2 and 1.inv() else h
            if (slot.size != dw * dh * 4) slot = ByteArray(dw * dh * 4)
            if (half) Scale.bgra(px, w, h, stride, slot, 0, dw, dh)
            else for (y in 0 until h) System.arraycopy(px, y * stride, slot, y * w * 4, w * 4)
            slotW = dw; slotH = dh; hasSlot = true
            slotLock.notifyAll()
        }
    }

    private fun encodeLoop() {
        var buf = ByteArray(0)
        var active = false
        var idleSince = 0L
        while (running) {
            var w = 0; var h = 0
            synchronized(slotLock) {
                if (!hasSlot && running) slotLock.wait(200)
                if (hasSlot) { val t = buf; buf = slot; slot = t; w = slotW; h = slotH; hasSlot = false }
            }
            if (!running) break
            if (playing.get() > 0) {
                idleSince = 0
                if (w > 0) { encoder.encode(buf, w, h); active = true }
            } else if (active) {
                if (idleSince == 0L) idleSince = nowMs() else if (nowMs() - idleSince > 3000) { encoder.idle(); active = false }
            }
        }
    }

    /** Готовий кадр від кодера → усім глядачам. */
    private fun deliver(nals: List<ByteArray>) {
        var key = false; var own = false
        for (n in nals) when (n[0].toInt() and 31) { 5 -> key = true; 7 -> { sps = n; own = true }; 8 -> pps = n }
        if (nals.all { (it[0].toInt() and 31) in 7..8 }) return
        val frame = if (key && !own) listOfNotNull(sps, pps) + nals else nals          // SPS/PPS перед кожним ключовим кадром
        val ts = ((nowMs() - t0) * 90).toInt()
        for (c in clients) if (c.playing && !c.dead) c.send(frame, key, ts)
    }

    @Synchronized private fun ensureUdp(): Boolean {
        if (udp != null) return true
        for (p in 6970 until 7100 step 2) {
            var a: DatagramSocket? = null
            try { a = DatagramSocket(p); udpRtcp = DatagramSocket(p + 1); a.sendBufferSize = 1 shl 20; udp = a; return true }
            catch (e: IOException) { a?.close() }
        }
        return false
    }

    private inner class Client(private val socket: Socket) {
        private val queue = LinkedBlockingQueue<ByteArray>()
        private val queued = AtomicInteger()
        val address: InetAddress = socket.inetAddress
        var session = ""
        @Volatile var tcp = false
        var channel = 0
        var udpPort = 0
        @Volatile var playing = false
        @Volatile var needKey = true
        @Volatile var dead = false
        @Volatile var lastMs = nowMs()
        val ssrc = Random.nextInt()
        @Volatile var seq = Random.nextInt(65536)
        @Volatile var packets = 0
        private var octets = 0
        private var lastTs = 0
        private var lastWall = 0L
        var reportAt = 0L

        fun write(data: ByteArray) {                     // відповіді RTSP і перемежені пакети — одним потоком запису
            if (dead) return
            if (queued.addAndGet(data.size) > 4 shl 20) { close(); return }          // клієнт не встигає — відключаємо
            queue.put(data)
        }
        fun writer() {
            try {
                val out = socket.getOutputStream()
                while (!dead || queue.isNotEmpty()) {
                    val d = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                    queued.addAndGet(-d.size)
                    out.write(d); out.flush()
                }
            } catch (e: IOException) { /* клієнт пішов */ }
            close()
        }
        fun close() { dead = true; runCatching { socket.close() } }
        fun finish() { val end = nowMs() + 500; while (!dead && queue.isNotEmpty() && nowMs() < end) Thread.sleep(10); close() }

        fun timeout(ms: Int) { socket.soTimeout = ms }
        fun input() = socket.getInputStream()

        private fun interleaved(ch: Int, p: ByteArray): ByteArray {
            val b = ByteArray(4 + p.size)
            b[0] = '$'.code.toByte(); b[1] = ch.toByte(); b[2] = (p.size shr 8).toByte(); b[3] = p.size.toByte()
            p.copyInto(b, 4)
            return b
        }

        fun send(au: List<ByteArray>, key: Boolean, ts: Int) {
            if (needKey) { if (!key) return; needKey = false }                     // глядач починає з ключового кадру
            lastTs = ts; lastWall = nowMs()
            val mtu = 1400
            var burst = 0
            fun packet(marker: Boolean, ind: Int, fu: Int, data: ByteArray, from: Int, n: Int) {
                val extra = if (ind >= 0) 2 else 0
                val p = ByteArray(12 + extra + n)
                ByteBuffer.wrap(p).put(0x80.toByte()).put(((if (marker) 0x80 else 0) or 96).toByte()).putShort(seq.toShort()).putInt(ts).putInt(ssrc)
                seq = (seq + 1) and 0xFFFF
                if (ind >= 0) { p[12] = ind.toByte(); p[13] = fu.toByte() }
                System.arraycopy(data, from, p, 12 + extra, n)
                if (tcp) write(interleaved(channel, p))
                else udp?.let { s ->
                    runCatching { s.send(DatagramPacket(p, p.size, address, udpPort)) }
                    if (++burst % 8 == 0) LockSupport.parkNanos(400_000)           // ключовий кадр — не однією «пачкою»
                }
                packets++; octets += p.size - 12
            }
            for ((i, nal) in au.withIndex()) {
                val last = i == au.size - 1
                if (nal.size <= mtu - 12) { packet(last, -1, 0, nal, 0, nal.size); continue }
                val ind = (nal[0].toInt() and 0xE0) or 28; val type = nal[0].toInt() and 31
                var off = 1; var first = true
                while (off < nal.size) {
                    val n = minOf(nal.size - off, mtu - 14); val end = off + n == nal.size
                    packet(last && end, ind, (if (first) 0x80 else 0) or (if (end) 0x40 else 0) or type, nal, off, n)
                    off += n; first = false
                }
            }
        }

        /** Звіт відправника RTCP: зв’язує час RTP з годинником — частина клієнтів без нього не синхронізується. */
        fun report(now: Long) {
            val wall = System.currentTimeMillis()
            val b = ByteBuffer.allocate(28)
            b.put(0x80.toByte()).put(200.toByte()).putShort(6).putInt(ssrc).putInt((wall / 1000 + 2208988800L).toInt()).putInt((((wall % 1000) shl 32) / 1000).toInt())
                .putInt(lastTs + ((now - lastWall) * 90).toInt()).putInt(packets).putInt(octets)
            if (tcp) write(interleaved(channel + 1, b.array()))
            else udpRtcp?.let { s -> runCatching { s.send(DatagramPacket(b.array(), 28, address, udpPort + 1)) } }
        }
    }

    private fun header(head: String, name: String): String? =
        head.split("\r\n").drop(1).firstOrNull { it.startsWith("$name:", true) }?.substring(name.length + 1)?.trim()

    private fun sdp(host: String): String {
        val s = sps ?: return ""; val p = pps ?: return ""
        val profile = if (s.size > 3) String.format("%02X%02X%02X", s[1].toInt() and 255, s[2].toInt() and 255, s[3].toInt() and 255) else "4D001F"
        val b = Base64.getEncoder()
        return "v=0\r\no=- 0 0 IN IP4 $host\r\ns=BMPCC Control\r\nc=IN IP4 0.0.0.0\r\nt=0 0\r\na=control:*\r\na=range:npt=now-\r\n" +
            "m=video 0 RTP/AVP 96\r\na=rtpmap:96 H264/90000\r\na=fmtp:96 packetization-mode=1;profile-level-id=$profile;sprop-parameter-sets=" +
            "${b.encodeToString(s)},${b.encodeToString(p)}\r\na=control:trackID=0\r\n"
    }

    private fun serve(c: Client) {
        var buf = ByteArray(0)
        val tmp = ByteArray(4096)
        var wasPlaying = false
        try {
            c.timeout(1000)
            val input = c.input()
            loop@ while (running && !c.dead) {
                val n = try { input.read(tmp) } catch (e: SocketTimeoutException) {
                    if (!c.tcp && c.playing && nowMs() - c.lastMs > 75000) break          // UDP-глядач мовчить — пішов без TEARDOWN
                    continue
                }
                if (n < 0) break
                buf += tmp.copyOf(n); c.lastMs = nowMs()
                while (buf.isNotEmpty()) {
                    if (buf[0] == '$'.code.toByte()) {                                    // перемежений RTCP від клієнта
                        if (buf.size < 4 || buf.size < 4 + u16(buf, 2)) break
                        buf = buf.copyOfRange(4 + u16(buf, 2), buf.size); continue
                    }
                    val end = String(buf, Charsets.ISO_8859_1).indexOf("\r\n\r\n")
                    if (end < 0) { if (buf.size > 16384) break@loop; break }
                    val head = String(buf, 0, end, Charsets.ISO_8859_1)
                    val body = maxOf(0, header(head, "Content-Length")?.toIntOrNull() ?: 0)
                    if (buf.size < end + 4 + body) break
                    buf = buf.copyOfRange(end + 4 + body, buf.size)
                    val keep = handle(c, head)
                    if (c.playing != wasPlaying) { wasPlaying = c.playing; playing.addAndGet(if (wasPlaying) 1 else -1); onState("") }
                    if (!keep) break@loop
                }
            }
        } catch (e: IOException) { /* з’єднання обірвалось */ }
        c.playing = false
        c.finish()
        if (wasPlaying && running) playing.decrementAndGet()
        clients.remove(c)
        if (running) onState("")
    }

    /** Один запит RTSP; false — закрити з’єднання. */
    private fun handle(c: Client, head: String): Boolean {
        val first = head.substringBefore("\r\n").split(' ')
        if (first.size < 3) return false
        val method = first[0]; val url = first[1]
        val cseq = header(head, "CSeq") ?: "0"
        fun reply(code: Int, text: String, extra: String = "", type: String = "", body: String = ""): Boolean {
            val bytes = body.toByteArray(Charsets.UTF_8)
            var r = "RTSP/1.0 $code $text\r\nCSeq: $cseq\r\nServer: BMPCC-Control\r\n$extra"
            if (bytes.isNotEmpty()) r += "Content-Type: $type\r\nContent-Length: ${bytes.size}\r\n"
            c.write((r + "\r\n").toByteArray(Charsets.ISO_8859_1) + bytes)
            return true
        }
        val session = if (c.session.isEmpty()) "" else "Session: ${c.session};timeout=60\r\n"
        val base = if (url.endsWith("/")) url else "$url/"
        when (method) {
            "OPTIONS" -> return reply(200, "OK", "Public: OPTIONS, DESCRIBE, SETUP, PLAY, PAUSE, TEARDOWN, GET_PARAMETER, SET_PARAMETER\r\n")
            "DESCRIBE" -> {
                val host = url.substringAfter("://").takeWhile { it != ':' && it != '/' }
                val text = sdp(host)
                if (text.isEmpty()) return reply(503, "Service Unavailable")
                var cb = url.substringBefore("trackID=")
                if (!cb.endsWith("/")) cb += "/"
                return reply(200, "OK", "Content-Base: $cb\r\n", "application/sdp", text)
            }
            "SETUP" -> {
                var tcp = false; var udpPort = 0; var channel = 0
                for (variant in (header(head, "Transport") ?: "").lowercase().split(',')) {
                    if ("multicast" in variant) continue
                    if ("rtp/avp/tcp" in variant || "interleaved=" in variant) {
                        tcp = true; channel = variant.substringAfter("interleaved=", "0").takeWhile { it.isDigit() }.toIntOrNull() ?: 0
                    } else if ("rtp/avp" in variant) udpPort = variant.substringAfter("client_port=", "").takeWhile { it.isDigit() }.toIntOrNull() ?: 0
                    if (tcp || udpPort > 0) break
                }
                if (!tcp && udpPort <= 0) return reply(461, "Unsupported Transport")
                if (c.session.isEmpty()) c.session = String.format("%08X", Random.nextInt())
                val ssrc = String.format("%08X", c.ssrc)
                val transport = if (tcp) {
                    c.tcp = true; c.channel = channel
                    "RTP/AVP/TCP;unicast;interleaved=$channel-${channel + 1};ssrc=$ssrc"
                } else {
                    if (!ensureUdp()) return reply(500, "Internal Server Error")
                    c.tcp = false; c.udpPort = udpPort
                    val p = udp!!.localPort
                    "RTP/AVP;unicast;client_port=$udpPort-${udpPort + 1};server_port=$p-${p + 1};ssrc=$ssrc"
                }
                return reply(200, "OK", "Transport: $transport\r\nSession: ${c.session};timeout=60\r\n")
            }
            "PLAY" -> {
                if (c.session.isEmpty()) return reply(454, "Session Not Found")
                reply(200, "OK", "Range: npt=0.000-\r\nRTP-Info: url=${base}trackID=0;seq=${c.seq}\r\n$session")
                c.needKey = true; c.playing = true
                return true
            }
            "PAUSE" -> { c.playing = false; return reply(200, "OK", session) }
            "GET_PARAMETER", "SET_PARAMETER" -> return reply(200, "OK", session)
            "TEARDOWN" -> { reply(200, "OK", session); c.playing = false; return false }
            else -> return reply(501, "Not Implemented")
        }
    }
}
