// Мережа для PTZ-пульта: слухає UDP- і TCP-порти, віддає пакети в [PtzEngine] і шле його відповіді назад тому, хто питав.
// Один порт — один потік (блокуючі сокети з java.net: однаково працюють на комп’ютері й на Android). Зупинка закриває
// сокети, потоки завершуються самі.
package ua.bmpcc.control.core

import java.io.Closeable
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

class PtzServer(private val engine: PtzEngine) {
    /** З’єднання TCP і коли ним востаннє щось прийшло. */
    private class Conn(val sock: Socket) { val born = System.nanoTime(); @Volatile var at = born }
    @Volatile private var running = false
    private val socks = ArrayList<Closeable>()
    private val conns = ArrayList<Conn>()

    /** Що вдалося відкрити («UDP 52381») і що ні («UDP 5678: Address already in use»). */
    @Volatile var opened: List<String> = emptyList(); private set
    @Volatile var failed: List<String> = emptyList(); private set

    @Synchronized fun start(udp: List<Int>, tcp: List<Int>) {
        if (running) return
        running = true
        val ok = ArrayList<String>(); val bad = ArrayList<String>()
        for (p in udp) try {
            val s = DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(p)) }
            socks += s; ok += "UDP $p"
            thread("ptz-udp-$p") { udpLoop(p, s) }
        } catch (e: Exception) { bad += "UDP $p: ${e.message ?: e.javaClass.simpleName}" }
        for (p in tcp) try {
            val s = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(p), 8) }
            socks += s; ok += "TCP $p"
            thread("ptz-tcp-$p") { tcpLoop(p, s) }
        } catch (e: Exception) { bad += "TCP $p: ${e.message ?: e.javaClass.simpleName}" }
        opened = ok; failed = bad
        if (ok.isEmpty()) running = false
    }

    @Synchronized fun stop() {
        running = false
        for (s in socks) runCatching { s.close() }
        for (c in conns) runCatching { c.sock.close() }
        socks.clear(); conns.clear()
        opened = emptyList()
    }

    val isRunning: Boolean get() = running

    private fun thread(name: String, body: () -> Unit) = Thread(body, name).apply { isDaemon = true }.start()

    private fun udpLoop(port: Int, sock: DatagramSocket) {
        val tag = "UDP $port"
        val buf = ByteArray(2048)
        while (running) {
            val p = DatagramPacket(buf, buf.size)
            // помилка приймання (мережа зникла й повернулася) — ще не кінець: виходимо, лише коли порт закрили ми самі
            try { sock.receive(p) } catch (e: IOException) { if (!running || sock.isClosed) break; Thread.sleep(100); continue }
            val from = "${p.address.hostAddress}:${p.port}"
            val data = p.data.copyOf(p.length)
            val replies = try { engine.packet(data, data.size, tag, from) } catch (e: Exception) { emptyList() }
            for (r in replies) try { sock.send(DatagramPacket(r, r.size, p.socketAddress)) } catch (e: IOException) { }
        }
    }

    private fun tcpLoop(port: Int, ss: ServerSocket) {
        val tag = "TCP $port"
        while (running) {
            val c = try { ss.accept() } catch (e: IOException) { if (!running || ss.isClosed) break; Thread.sleep(100); continue }
            val n = Conn(c)
            // пульту вистачає одного-двох з’єднань; якщо їх назбиралося (пульт вимикали з розетки — старі так і висять),
            // закриваємо те, що мовчить найдовше, а новому не відмовляємо
            val old = synchronized(this) { (if (conns.size >= MAX_CONNS) conns.minByOrNull { it.at } else null)?.also { conns.remove(it) }.also { conns += n } }
            old?.let { runCatching { it.sock.close() } }
            thread("ptz-tcp-conn") { serve(n, tag) }
        }
    }

    private fun serve(conn: Conn, tag: String) {
        val c = conn.sock
        val from = (c.remoteSocketAddress as? InetSocketAddress)?.let { "${it.address.hostAddress}:${it.port}" } ?: "?"
        val st = engine.stream(tag, from)
        var broken = true
        try {
            c.tcpNoDelay = true; c.keepAlive = true
            val inp = c.getInputStream(); val out = c.getOutputStream()
            val buf = ByteArray(1024)
            while (running) {
                val n = inp.read(buf)
                if (n < 0) { broken = false; break }
                conn.at = System.nanoTime()
                for (r in st.push(buf, n)) out.write(r)
                out.flush()
            }
        } catch (e: IOException) {
        } finally {
            runCatching { c.close() }
            synchronized(this) { conns.remove(conn) }
            // обірвалося посеред руху — «стоп» уже не прийде. Але пульт, що на кожну команду відкриває нове коротке
            // з’єднання й одразу чемно його закриває, нічого не обриває: рух має тривати далі
            if (running && (broken || System.nanoTime() - conn.born > SHORT_NS)) st.closed()
        }
    }

    companion object {
        /** Порти за замовчуванням: UDP 52381 — Sony VISCA over IP; 1259 і 5678 — сирий VISCA (UDP і TCP), як у більшості камер. */
        val UDP = listOf(52381, 1259, 5678)
        val TCP = listOf(5678, 1259)
        private const val MAX_CONNS = 8
        private const val SHORT_NS = 2_000_000_000L

        /** IPv4-адреси цього комп’ютера в локальних мережах — те, що вписують у пульт як адресу «камери». */
        fun localIps(): List<String> = try {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .flatMap { n -> n.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { it.hostAddress } }
        } catch (e: Exception) { emptyList() }
    }
}

/** Чи на місці пульт, який зараз веде голову. KC608 щось питає кожні ¼ с — і поки ручку тримають теж (за журналом
 *  грудня 2026: 2047 утримань, найдовша тиша — 1 с). Тож коли такий пульт замовк, його вимкнули або пропала мережа, і
 *  «стоп» від нього вже не прийде. Пульт, що постійно не питає, так не перевіриш — для нього лишається автостоп. */
class PtzPulse(private val now: () -> Long = System::currentTimeMillis) {
    private class Src { var packets = 0L; val asks = LongArray(8); var i = 0; var talkedAt = 0L }
    private val all = HashMap<String, Src>()
    private var driver: Src? = null

    /** Прийшов пакет з адреси [ip]: [ask] — запит, інакше — команда. */
    @Synchronized fun packet(ip: String, ask: Boolean) {
        if (all.size > 32) all.clear()
        val s = all.getOrPut(ip) { Src() }
        s.packets++
        if (!ask) { driver = s; return }
        val t = now()
        s.asks[s.i] = t; s.i = (s.i + 1) % s.asks.size
        if (t - s.asks[s.i] < TALK_MS) s.talkedAt = t                 // 8 запитів менш як за 4 с — питає постійно
    }

    /** Скільки пакетів прийшло від пульта, що дав останню команду; −1 — він не з тих, хто постійно питає. */
    @get:Synchronized val beats: Long get() = driver?.let { if (it.talkedAt != 0L && now() - it.talkedAt < REMEMBER_MS) it.packets else -1L } ?: -1L

    companion object {
        /** Стільки тиші від пульта, що постійно питає, — і голова стає, мс. */
        const val MUTE_MS = 3000
        private const val TALK_MS = 4000L
        private const val REMEMBER_MS = 300_000L
    }
}
