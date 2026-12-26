// Пошук моста в мережі, від швидкого до повільного: збережена адреса, bmpcc.local, своя точка моста (192.168.4.1),
// служба mDNS _bmpcc._tcp (власний запит по UDP 5353 — не залежимо від того, чи вміє система *.local), і лише потім
// перебір своєї підмережі /24 (254 запити — тільки коли інакше не знайшли).
package ua.bmpcc.control.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException

data class Found(val base: String, val model: String, val name: String)

object Discovery {
    /** Обгортка для платформи: на Android на час mDNS треба тримати MulticastLock. */
    var multicastGuard: (block: () -> List<String>) -> List<String> = { it() }
    /** І весь час, поки програма вдає з себе ONVIF-камеру: інакше Android не пропустить запит пульта «хто тут?». */
    var multicastHold: (Boolean) -> Unit = {}

    /** Звичні адреси моста поза збереженою. Службові знімки (desktop/Shot.kt) їх прибирають, щоб не знайти справжній міст. */
    var usual = listOf("bmpcc.local", "192.168.4.1")

    fun probe(host: String, timeoutMs: Int = 1500): Found? {
        val b = normalizeBase(host)
        if (b.isEmpty()) return null
        return try {
            val r = httpJson("$b/api/state?since=4294967295&epoch=0", timeoutMs = timeoutMs, alone = true)
            val o = r.body.obj()
            if (r.status == 200 && o.containsKey("ble") && o.containsKey("epoch")) Found(b, o.str("model").ifEmpty { o.str("camera") }, o.str("name")) else null
        } catch (e: Exception) { null }
    }

    private val probes = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private fun numeric(h: String) = Regex("""(https?://)?[\d.]+(:\d+)?/?""").matches(h)

    suspend fun find(hints: List<String>, scan: Boolean, onStage: (String, Int, Int) -> Unit): Found? = coroutineScope {
        // Питаємо всіх разом, а відповідь беремо першу за чергою, спершу — від адрес цифрами: ім’я (bmpcc.local) система шукає
        // й по 5 с, і чекати його, коли міст уже відповів за адресою, нема чого (повільні запити доживають у probes).
        suspend fun tryAll(hosts: List<String>, stage: String): Found? {
            val list = hosts.filter { it.isNotBlank() }.distinct().sortedBy { if (numeric(it)) 0 else 1 }
            if (list.isEmpty()) return null
            onStage(stage, 0, 0)
            for (a in list.map { h -> probes.async { probe(h) } }) a.await()?.let { return it }
            return null
        }
        tryAll(hints + usual, "f_quick")?.let { return@coroutineScope it }
        onStage("f_mdns", 0, 0)
        val viaMdns = withContext(Dispatchers.IO) { multicastGuard { mdnsQuery(2500) } }
        tryAll(viaMdns, "f_check")?.let { return@coroutineScope it }
        if (!scan) return@coroutineScope null
        val prefixes = (localPrefixes() + hints.mapNotNull { Regex("""(\d+\.\d+\.\d+)\.\d+""").find(it)?.groupValues?.get(1)?.plus(".") }).distinct()
        val all = prefixes.flatMap { p -> (1..254).map { "$p$it" } }
        val sem = Semaphore(32)
        var done = 0
        var result: Found? = null
        all.map { h ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    if (result == null) { val r = probe(h, 900); if (r != null) result = r }
                    synchronized(this@Discovery) { done++; if (done % 16 == 0) onStage("f_scan", done, all.size) }
                }
            }
        }.awaitAll()
        result
    }

    fun localPrefixes(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
            .map { it.hostAddress.substringBeforeLast('.') + "." }.filter { !it.startsWith("169.254.") }.distinct()
    } catch (e: Exception) { emptyList() }

    // ---- mDNS: запит PTR _bmpcc._tcp.local і A bmpcc.local (з бітом «відповідь напряму»), збираємо IPv4 з відповідей
    private fun qname(name: String, out: ByteArrayOutputStream) {
        for (part in name.split('.')) { val b = part.toByteArray(); out.write(b.size); out.write(b) }
        out.write(0)
    }
    fun mdnsQuery(ms: Int): List<String> {
        val q = ByteArrayOutputStream()
        q.write(byteArrayOf(0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0))
        qname("_bmpcc._tcp.local", q); q.write(byteArrayOf(0, 12, 0x80.toByte(), 1))
        qname("bmpcc.local", q); q.write(byteArrayOf(0, 1, 0x80.toByte(), 1))
        val found = LinkedHashSet<String>()
        try {
            MulticastSocket().use { sock ->
                sock.soTimeout = 300
                val group = InetAddress.getByName("224.0.0.251")
                val pkt = q.toByteArray()
                val t0 = System.currentTimeMillis()
                var sentAt = 0L
                val buf = ByteArray(1500)
                while (System.currentTimeMillis() - t0 < ms) {
                    if (System.currentTimeMillis() - sentAt > 800) { sock.send(DatagramPacket(pkt, pkt.size, group, 5353)); sentAt = System.currentTimeMillis() }
                    try {
                        val dp = DatagramPacket(buf, buf.size)
                        sock.receive(dp)
                        found += parseA(buf.copyOf(dp.length))
                        if (found.isNotEmpty() && System.currentTimeMillis() - t0 > 600) break
                    } catch (e: SocketTimeoutException) { }
                }
            }
        } catch (e: Exception) { }
        return found.toList()
    }
    private fun parseA(b: ByteArray): List<String> {
        fun u16(i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
        fun skipName(i0: Int): Int {
            var i = i0
            while (i < b.size) {
                val l = b[i].toInt() and 0xFF
                if (l == 0) return i + 1
                if (l and 0xC0 == 0xC0) return i + 2
                i += l + 1
            }
            return i
        }
        val out = ArrayList<String>()
        if (b.size < 12) return out
        val qd = u16(4); val rr = u16(6) + u16(8) + u16(10)
        var i = 12
        repeat(qd) { i = skipName(i) + 4 }
        repeat(rr) {
            if (i >= b.size) return out
            i = skipName(i)
            if (i + 10 > b.size) return out
            val type = u16(i); val len = u16(i + 8)
            i += 10
            if (type == 1 && len == 4 && i + 4 <= b.size) out += (0 until 4).joinToString(".") { (b[i + it].toInt() and 0xFF).toString() }
            i += len
        }
        return out
    }
}
