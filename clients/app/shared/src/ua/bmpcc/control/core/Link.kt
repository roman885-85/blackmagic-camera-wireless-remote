// BMPCC Link — власний канал програми з мостом поверх UDP (порт 5006). Опис протоколу — src/link.h у прошивці.
// Без з’єднань: кожен пакет самодостатній; втрачений нічого не ламає (стан — «дай усе після since», рух — потік, команди
// камери — з номером і підтвердженням, повтор до підтвердження); після завади зв’язок відновлюється з першим пакетом.
package ua.bmpcc.control.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

class LinkItem(val cat: Int, val param: Int, val type: Int, val fresh: Boolean, val data: ByteArray)
class LinkState(
    val epoch: Long, val seq: Long, val part: Int, val last: Boolean,
    val ble: String, val model: String, val camera: String, val proto: String, val name: String, val ip: String, val error: String,
    val status: Int?, val rec: Boolean, val recMs: Long, val rx: Long, val items: List<LinkItem>,
)

class Link(private val onState: (LinkState) -> Unit) {
    companion object {
        const val PORT = 5006
        /** Відповідь [command]: надсилати вже нічого — є новіше значення. */
        const val GONE = 1000
        /** Стенди: порт імітатора моста (clients/tools/mock-bridge.mjs). */
        @Volatile var port = PORT
    }

    private val clientId = Random.nextInt()
    private val cmdSeq = AtomicInteger(Random.nextInt(1, 1_000_000))
    private val acks = ConcurrentHashMap<Int, CompletableDeferred<Int>>()
    @Volatile private var sock: DatagramSocket? = null
    @Volatile private var target: InetSocketAddress? = null
    @Volatile private var host = ""
    @Volatile var lastRx = 0L                       // коли востаннє щось прийшло від моста (мс)
        private set

    /** Коли востаннє прийшов стан, який ми зрозуміли: незрозумілі (інша прошивка) не мають вимикати запасної дороги — HTTP. */
    @Volatile private var stateAt = 0L
    val alive: Boolean get() = System.currentTimeMillis() - stateAt < 2500
    @Volatile private var askedAt = 0L
    @Volatile private var againAt = 0L              // «я тут» довелося повторити: на який із двох відповіли — невідомо
    @Volatile var rtt = 60f                         // скільки йде запит стану й відповідь, мс (згладжено)
        private set
    // Скільки відповіді справді доводиться чекати: без стелі й разом із загубленими запитами — на відміну від [rtt], що викиди згладжує
    private val trips = FloatArray(8) { 100f }; private var tripN = 0
    /** Довга дорога туди й назад, мс; відповіді ще немає — то не менше, ніж уже чекаємо. Щойно зв’язок сповільнився, вірна лише перша
     *  відповідь: наступні — ще на попередні «я тут», і здаються швидкими. Тому важить і найдовша — але не вся, бо могла бути й випадком. */
    val far: Float get() { val t = askedAt; val long = synchronized(trips) { trips.sortedArray().let { maxOf(it[6], it[7] * 0.7f) } }; return if (t == 0L) long else maxOf(long, (System.currentTimeMillis() - t).toFloat()) }
    /** «Я тут» пішло, а відповіді ще немає. */
    val waiting: Boolean get() = askedAt != 0L

    /** Адреса моста (з base програми: http://192.168.1.50 → 192.168.1.50). Ім’я розв’язується один раз; не вийшло (macOS
     *  знаходить *.local не з першого разу) — пробуємо ще, раз на 3 с: інакше канал мовчав би до перезапуску програми. */
    fun target(base: String) {
        val h = base.removePrefix("http://").removePrefix("https://").substringBefore('/').substringBefore(':')
        if (h.isEmpty() || h == host && (target != null || System.currentTimeMillis() - triedAt < 3000)) return
        if (h != host) { host = h; target = null; lastRx = 0; stateAt = 0 }
        target = runCatching { InetSocketAddress(InetAddress.getByName(h), port) }.getOrNull()
        triedAt = System.currentTimeMillis()
        open()
    }
    private var triedAt = 0L

    @Synchronized private fun open() {
        if (sock != null) return
        val s = Road.udp()
        s.soTimeout = 500
        sock = s
        Thread({ rxLoop(s) }, "bmpcc-link").apply { isDaemon = true }.start()
    }

    private fun rxLoop(s: DatagramSocket) {
        val buf = ByteArray(1500)
        while (!s.isClosed) {
            val p = DatagramPacket(buf, buf.size)
            try { s.receive(p) } catch (e: SocketTimeoutException) { continue } catch (e: Exception) { if (s.isClosed) return else continue }
            val n = p.length
            if (n < 8 || buf[0] != 'B'.code.toByte() || buf[1] != 'L'.code.toByte() || buf[2] != 1.toByte()) continue
            lastRx = System.currentTimeMillis()
            when (buf[3].toInt().toChar()) {
                'A' -> if (n >= 10) acks[i32(buf, 4)]?.complete(i16(buf, 8))
                'S' -> { timed(lastRx); runCatching { parseState(buf, n) }.getOrNull()?.let { stateAt = lastRx; onState(it) } }
            }
        }
    }

    private fun send(type: Char, body: ByteArray) {
        val t = target ?: return
        val s = sock ?: return
        val d = ByteArray(8 + body.size)
        d[0] = 'B'.code.toByte(); d[1] = 'L'.code.toByte(); d[2] = 1; d[3] = type.code.toByte()
        put32(d, 4, clientId)
        body.copyInto(d, 8)
        runCatching { s.send(DatagramPacket(d, d.size, t)) }
    }

    private fun timed(rx: Long) {
        val t = askedAt; if (t == 0L) return
        synchronized(trips) { trips[tripN++ % 8] = minOf((rx - t).toFloat(), 5000f) }
        askedAt = 0; val ms = if (againAt == 0L) (rx - t).toFloat() else maxOf((rx - againAt).toFloat(), rtt); againAt = 0
        val d = minOf(ms, 600f) - rtt; rtt += d * (if (d < 0f) 0.3f else 0.08f)
    }

    /** «Я тут, у мене все до since» — міст відповідає станом і змінами. */
    fun hello(epoch: Long, since: Long) {
        val now = System.currentTimeMillis()
        if (askedAt == 0L || now - askedAt > 3000) { askedAt = now; againAt = 0 } else againAt = now
        send('H', ByteArray(8).also { put32(it, 0, epoch.toInt()); put32(it, 4, since.toInt()) })
    }

    /** Рух голови: шлеться потоком (кожні ~40 мс), поки тягнуть; seq — мс за годинником (міст відкидає застарілі).
     *  focus — фокус блоком FZ-1 (−1…+1). Далі ті самі зум і фокус дрібнішим кроком (1/10 000) — щоб повільний хід не йшов сходинками;
     *  стара прошивка моста зайвих байтів не читає. */
    /** [who] — кого стосується: 1 голови, 2 зуму й фокуса, 3 усього (міст до 2.2.13 цього байта не читає). */
    fun move(pan: Double, tilt: Double, zoom: Double, seq: Int, focus: Double = 0.0, who: Int = 3) = send('M', ByteArray(17).also {
        put32(it, 0, seq); put16(it, 4, (pan * 1000).toInt()); put16(it, 6, (tilt * 1000).toInt()); put16(it, 8, (zoom * 1000).toInt())
        put16(it, 10, (focus * 1000).toInt()); put16(it, 12, (zoom * 10000).toInt()); put16(it, 14, (focus * 10000).toInt()); it[16] = who.toByte()
    })

    fun stop(seq: Int, who: Int = 3) = send('X', ByteArray(5).also { put32(it, 0, seq); it[4] = who.toByte() })

    /** Де голова насправді — за картинкою камери, [ageMs] мс тому (HeadSight.kt). Без підтвердження: за мить піде свіжіше. */
    fun see(pan: Float, tilt: Float, ageMs: Int, seq: Int) = send('E', ByteArray(14).also {
        put32(it, 0, seq); put32(it, 4, (pan * 1000).toInt()); put32(it, 8, (tilt * 1000).toInt()); put16(it, 12, ageMs.coerceIn(0, 65535))
    })

    /** Надійна команда: повтор до підтвердження, до 2,5–4 с. Губиться кожен шостий пакет, тож перший повтор — одразу, як мала б прийти
     *  відповідь (~0,1 с), далі дедалі рідше; зайвий повтор міст лише підтверджує. Результат як у /api/raw (>0 — гаразд) або null. */
    suspend fun command(type: Char, payload: ByteArray): Int? = command(type) { payload }
    /** Те саме, але [payload] питаємо перед кожною спробою: застаріле за цей час не повторюємо (нічого не лишилось — [GONE]). */
    suspend fun command(type: Char, payload: () -> ByteArray?): Int? {
        val seq = cmdSeq.incrementAndGet()
        val done = CompletableDeferred<Int>()
        acks[seq] = done
        return try {
            withTimeoutOrNull((rtt * 6).toLong().coerceIn(2500, 4000)) {
                var r: Int? = null; var gap = 95f
                while (r == null) { val p = payload() ?: return@withTimeoutOrNull GONE; send(type, ByteArray(4 + p.size).also { put32(it, 0, seq); p.copyInto(it, 4) }); r = withTimeoutOrNull(maxOf(gap, minOf(rtt * 1.3f, 700f)).toLong()) { done.await() }; gap = minOf(gap * 1.4f, 400f) }
                r
            }
        } finally { acks.remove(seq) }
    }

    // ---- двійковий розбір 'S' (див. src/link.cpp, replyState)
    private fun parseState(b: ByteArray, n: Int): LinkState {
        var u = 4
        val epoch = i32(b, u).toLong() and 0xFFFFFFFFL; u += 4
        val seq = i32(b, u).toLong() and 0xFFFFFFFFL; u += 4
        val part = b[u++].toInt() and 0xFF
        val last = b[u++].toInt() != 0
        fun str(): String { val l = b[u].toInt() and 0xFF; val s = String(b, u + 1, l, Charsets.UTF_8); u += 1 + l; return s }
        val ble = str(); val model = str(); val camera = str(); val proto = str(); val name = str(); val ip = str(); val error = str()
        val status = (b[u++].toInt() and 0xFF).let { if (it == 0xFF) null else it }
        val rec = b[u++].toInt() != 0
        val recMs = i32(b, u).toLong() and 0xFFFFFFFFL; u += 4
        val rx = i32(b, u).toLong() and 0xFFFFFFFFL; u += 4
        val count = (b[u].toInt() and 0xFF) or ((b[u + 1].toInt() and 0xFF) shl 8); u += 2
        val items = ArrayList<LinkItem>(count)
        repeat(count) {
            if (u + 5 > n) return@repeat
            val len = b[u + 4].toInt() and 0xFF
            if (u + 5 + len > n) return@repeat
            items += LinkItem(b[u].toInt() and 0xFF, b[u + 1].toInt() and 0xFF, b[u + 2].toInt() and 0xFF, b[u + 3].toInt() != 0, b.copyOfRange(u + 5, u + 5 + len))
            u += 5 + len
        }
        return LinkState(epoch, seq, part, last, ble, model, camera, proto, name, ip, error, status, rec, recMs, rx, items)
    }

    private fun i32(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
    private fun i16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)).toShort().toInt()
    private fun put32(b: ByteArray, o: Int, v: Int) { b[o] = v.toByte(); b[o + 1] = (v shr 8).toByte(); b[o + 2] = (v shr 16).toByte(); b[o + 3] = (v shr 24).toByte() }
    private fun put16(b: ByteArray, o: Int, v: Int) { b[o] = v.toByte(); b[o + 1] = (v shr 8).toByte() }
}
