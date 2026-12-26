// Дорога до моста: сокети зі «швидкою» чергою Wi-Fi і дрібний HTTP поверх постійного з’єднання (25.12.2026).
//
// Заміряно на справжньому мосту: звичайні пакети стоять по дорозі до нього 0,2–0,7 с (роутер склеює їх у пачки й доповторює загублені
// строго по черзі), а позначені як «голос» (DSCP CS6) у ті самі секунди проходять за 0,06–0,1 с. Тому все, що програма шле мосту,
// позначено як «голос». Windows без окремого дозволу системи цієї позначки не ставить — там усе, як було.
package ua.bmpcc.control.core

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProtocolFamily
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.StandardProtocolFamily
import java.net.StandardSocketOptions
import java.net.URL
import java.nio.channels.DatagramChannel
import java.nio.channels.SocketChannel

internal object Road {
    private const val VOICE = 0xC0
    private val android = System.getProperty("java.vendor").orEmpty().contains("Android")
    /** Лише для перевірок: без позначки, як до 25.12.2026. */
    private val plain = System.getProperty("bmpcc.road") == "plain"

    // Звичайний сокет Java на Mac — подвійний (IPv6 разом з IPv4), і позначка до пакетів IPv4 з нього не доходить: потрібен саме IPv4
    fun udp(): DatagramSocket {
        if (!plain && !android) runCatching {
            val c = DatagramChannel.open(StandardProtocolFamily.INET)
            try { c.setOption(StandardSocketOptions.IP_TOS, VOICE); c.bind(null); return c.socket() } catch (e: Exception) { c.close(); throw e }
        }
        return DatagramSocket().also { if (!plain) runCatching { it.trafficClass = VOICE } }
    }

    fun tcp(host: String, port: Int, timeoutMs: Int, made: (Socket) -> Unit = {}): Socket {
        val ip = InetAddress.getByName(host)
        val s = (if (plain || android || ip !is Inet4Address) null else runCatching {
            // SocketChannel.open(сімейство) є в Java 15+, а в Android — лише в найновіших: тому через ім’я методу
            (SocketChannel::class.java.getMethod("open", ProtocolFamily::class.java).invoke(null, StandardProtocolFamily.INET) as SocketChannel).also { it.setOption(StandardSocketOptions.IP_TOS, VOICE) }.socket()
        }.getOrNull()) ?: Socket().also { if (!plain) runCatching { it.trafficClass = VOICE } }
        made(s)
        try { s.tcpNoDelay = true; s.connect(InetSocketAddress(ip, port), timeoutMs) } catch (e: Exception) { runCatching { s.close() }; throw e }
        return s
    }
}

/** Одне постійне з’єднання з мостом: запит, відповідь — і далі тим самим з’єднанням (нове коштує ще однієї дороги туди й назад). */
internal class Wire {
    private var sock: Socket? = null
    private var peer = ""
    private var usedAt = 0L

    /** [drop] — відповіді вже не чекаємо: разом із з’єднанням скидаємо й те, що ще не дійшло, — інакше система досилала б старий запит і після нового. */
    fun close(drop: Boolean = false) { if (drop) runCatching { sock?.setSoLinger(true, 0) }; runCatching { sock?.close() }; sock = null }

    // Кинути чекати можна й з іншого потоку ([abort]): відповідь уже нікому не потрібна
    @Volatile private var live: Socket? = null
    @Volatile private var dropped = false
    /** Останній запит відкривав нове з’єднання: на нього пішло дві дороги туди й назад, а не одна. */
    var fresh = false; private set
    fun abort() { dropped = true; live?.let { s -> runCatching { s.setSoLinger(true, 0) }; runCatching { s.close() } } }

    /** [more] — скільки ще додати, коли з’єднання доведеться відкривати: це зайва дорога туди й назад. */
    fun ask(u: URL, method: String, body: String?, timeoutMs: Int, more: Int = 0, before: String? = null): Http {
        dropped = false; fresh = false
        if (u.protocol != "http") { if (before != null) secure(URL(u, before), "GET", null, timeoutMs); return secure(u, method, body, timeoutMs) }
        val port = if (u.port > 0) u.port else 80; val to = if (port == 80) u.host else "${u.host}:$port"
        if (to != peer || System.currentTimeMillis() - usedAt > IDLE || !open()) close()
        val old = sock != null; fresh = !old; val until = System.nanoTime() + timeoutMs * 1_000_000L; val late = until + more * 1_000_000L      // на все разом: з’єднання, запит, відповідь
        try { return once(u, port, to, method, body, if (old) until else late, before) } catch (e: IOException) {
            close(true)
            if (!old || dropped || e is SocketTimeoutException) throw e     // з’єднання, що простояло, міст міг закрити саме тепер — тоді ще раз новим
        }
        fresh = true
        try { return once(u, port, to, method, body, late, before) } catch (e: IOException) { close(true); throw e }
    }

    /** Чи не закрив міст з’єднання, поки воно стояло (і чи не лежить у ньому запізніла відповідь). */
    private fun open(): Boolean {
        val s = sock ?: return false
        return try { s.soTimeout = 1; s.getInputStream().read(); false } catch (e: SocketTimeoutException) { true } catch (e: IOException) { false }
    }

    // [before] — ще один запит (шлях) тим самим пакетом, попереду: міст виконує їх по черзі, а дорога туди й назад — одна на обидва
    private fun once(u: URL, port: Int, to: String, method: String, body: String?, until: Long, before: String?): Http {
        val s = sock ?: Road.tcp(u.host, port, left(until)) { live = it; if (dropped) it.close() }.also { sock = it; peer = to }
        val data = body?.toByteArray() ?: ByteArray(0)
        val head = StringBuilder().append(method).append(' ').append(u.file.ifEmpty { "/" }).append(" HTTP/1.1\r\nHost: ").append(to).append("\r\n")
        if (body != null) head.append("Content-Type: text/plain\r\nContent-Length: ").append(data.size).append("\r\n")
        val lead = if (before == null) "" else "GET $before HTTP/1.1\r\nHost: $to\r\n\r\n"
        s.getOutputStream().write((lead + head.append("\r\n")).toByteArray() + data)      // одним пакетом
        val r = Answer(s, until)
        if (before != null && !read(r).second) throw EOFException("міст закрив з’єднання")
        val (got, keep) = read(r)
        if (keep) usedAt = System.currentTimeMillis() else close()
        return got
    }
    /** Одна відповідь; друге — чи лишається з’єднання відкритим. */
    private fun read(r: Answer): Pair<Http, Boolean> {
        val code = r.line().split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("не HTTP")
        var len = -1; var chunks = false; var keep = true
        while (true) {
            val h = r.line(); if (h.isEmpty()) break
            val v = h.substringAfter(':').trim().lowercase()
            when (h.substringBefore(':').trim().lowercase()) { "content-length" -> len = v.toIntOrNull() ?: -1; "transfer-encoding" -> chunks = "chunked" in v; "connection" -> keep = v != "close" }
        }
        val out = when { code == 204 || code == 304 -> ByteArray(0); chunks -> r.chunks(); len >= 0 -> r.take(len); else -> { keep = false; r.rest() } }
        return Http(code, try { Json.parse(out.toString(Charsets.UTF_8)) } catch (e: Exception) { null }) to keep
    }

    private class Answer(private val s: Socket, private val until: Long) {
        private val ins: InputStream = s.getInputStream()
        private val buf = ByteArray(2048); private var n = 0; private var o = 0
        private fun more(): Boolean {
            s.soTimeout = left(until); n = ins.read(buf); o = 0; return n > 0
        }
        private fun next(): Int { if (o >= n && !more()) return -1; return buf[o++].toInt() and 0xFF }
        fun line(): String { val l = StringBuilder(); while (true) { val c = next(); if (c < 0) throw EOFException("міст закрив з’єднання"); if (c == '\n'.code) return l.toString().trimEnd('\r'); l.append(c.toChar()); if (l.length > 4096) throw IOException("не HTTP") } }
        fun take(len: Int): ByteArray { if (len > MOST) throw IOException("завелика відповідь"); val a = ByteArray(len); var i = 0; while (i < len) { if (o >= n && !more()) throw EOFException("міст закрив з’єднання"); val k = minOf(len - i, n - o); buf.copyInto(a, i, o, o + k); o += k; i += k }; return a }
        fun chunks(): ByteArray { val all = java.io.ByteArrayOutputStream(); while (true) { val k = line().substringBefore(';').trim().toIntOrNull(16) ?: throw IOException("не HTTP"); if (k == 0) { while (line().isNotEmpty()) { }; return all.toByteArray() }; all.write(take(k)); line(); if (all.size() > MOST) throw IOException("завелика відповідь") } }
        fun rest(): ByteArray { val all = java.io.ByteArrayOutputStream(); while (true) { val c = next(); if (c < 0) return all.toByteArray(); all.write(c); if (all.size() > MOST) throw IOException("завелика відповідь") } }
    }

    /** Міст за https-посередником: рідкість, тут швидкість не важить. */
    private fun secure(u: URL, method: String, body: String?, timeoutMs: Int): Http {
        val c = u.openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs; c.requestMethod = method; c.useCaches = false
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "text/plain"); c.outputStream.use { it.write(body.toByteArray()) } }
        val code = c.responseCode
        val text = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        return Http(code, try { Json.parse(text) } catch (e: Exception) { null })
    }

    private companion object {
        const val IDLE = 25_000L; const val MOST = 4_000_000
        /** Скільки ще можна чекати, мс. */
        fun left(until: Long): Int { val ms = (until - System.nanoTime()) / 1_000_000; if (ms <= 0) throw SocketTimeoutException("міст не відповів вчасно"); return ms.toInt() }
    }
}
