// Оновлення пристроїв комплексу з програми (28.12.2026, побажання: «единая инфраструктура для обновлений — все прошивается через
// программу: мост через wifi, fz-1 через nrf24 через мост»). Образи лежать у самій програмі (shared/res/fw: manifest.json, міст —
// *.bin, блок — *.fz1), беруться з файла або з мережі (updates.json у сховищі проєкту). Міст: POST /update, далі він перезапускається.
// Блок: POST /api/fz/update — міст зберігає образ і сам передає його по радіо, хід — у GET /api/fz «upd».
package ua.bmpcc.control.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/** «2.2.13» і «2.2.9»: рахуємо числа, а не літери; хвіст після «-» не важить. */
fun compareVersions(a: String, b: String): Int {
    fun n(s: String) = s.substringBefore('-').split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    val x = n(a); val y = n(b)
    for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 }); if (d != 0) return d }
    return 0
}

/** Для чого образ: міст чи блок FZ-1. */
enum class Target(val id: String) { BRIDGE("bridge"), FZ("fz1") }

class Firmware(val target: Target, val version: String, val name: String, val bytes: ByteArray) {
    val sha: String by lazy { sha256(bytes) }
}

fun sha256(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

class BadImage(code: String) : Exception(code)

object Images {
    private const val APP_SLOT = 0x1E0000          // розділ програми моста (partitions: min_spiffs)
    private val MARK = "@BMPCC-BRIDGE:".toByteArray()          // мітка у прошивці моста: @BMPCC-BRIDGE:2.2.13:esp32-32e@ (src/version.h)

    /** Файл: який це пристрій і яка версія; чужий чи обрізаний — [BadImage]. */
    fun read(name: String, b: ByteArray): Firmware {
        if (b.size > 32 && b[0] == 'F'.code.toByte() && b[1] == 'Z'.code.toByte() && b[2] == '1'.code.toByte() && b[3] == 'A'.code.toByte()) return unit(name, b)
        if (b.size > 0x10000 && b[0] == 0xE9.toByte()) return bridge(name, b)
        throw BadImage("img_alien")
    }

    // заголовок .fz1 — focus-zoom-module/firmware/…/common/fz1.h, Hdr: «FZ1A», crc16, розмір, …, ver[12] з 12-го байта
    private fun unit(name: String, b: ByteArray): Firmware {
        val size = (b[6].toInt() and 255) or ((b[7].toInt() and 255) shl 8)
        if (size != b.size) throw BadImage("img_cut")
        if (crc(b, 6, size) != ((b[4].toInt() and 255) or ((b[5].toInt() and 255) shl 8))) throw BadImage("img_broken")
        if (b[9].toInt() != 1) throw BadImage("img_board")
        return Firmware(Target.FZ, text(b, 12, 12), name, b)
    }
    fun crc(b: ByteArray, from: Int, to: Int): Int {
        var c = 0xFFFF
        for (i in from until to) { c = c xor (b[i].toInt() and 255); repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0x8408 else c ushr 1 } }
        return c
    }

    // образ ESP32: E9, кількість сегментів, …; у кінці — SHA-256 усього попереднього (байт 23 = 1)
    private fun bridge(name: String, b: ByteArray): Firmware {
        if (b.size > APP_SLOT) throw BadImage("img_big")
        if ((b[12].toInt() and 255) or ((b[13].toInt() and 255) shl 8) != 0) throw BadImage("img_board")          // 0 — ESP32
        if (b[23].toInt() == 1) {
            var at = 24
            repeat(b[1].toInt() and 255) { if (at + 8 > b.size) throw BadImage("img_cut"); at += 8 + le32(b, at + 4); if (at < 0 || at > b.size) throw BadImage("img_cut") }
            at = (at / 16 + 1) * 16                                              // байт контрольної суми — останній у доповненні до 16
            if (at + 32 > b.size) throw BadImage("img_cut")
            if (!MessageDigest.getInstance("SHA-256").digest(b.copyOf(at)).contentEquals(b.copyOfRange(at, at + 32))) throw BadImage("img_broken")
        }
        val i = find(b, MARK)
        if (i < 0) { if (find(b, "BMPCC Link on UDP".toByteArray()) < 0) throw BadImage("img_alien"); return Firmware(Target.BRIDGE, "", name, b) }   // до 2.2.13 мітки не було
        val t = text(b, i + MARK.size, 40).substringBefore('@').split(':')
        if (t.getOrNull(1) != "esp32-32e") throw BadImage("img_board")
        return Firmware(Target.BRIDGE, t[0], name, b)
    }
    private fun le32(b: ByteArray, o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or ((b[o + 2].toInt() and 255) shl 16) or ((b[o + 3].toInt() and 255) shl 24)
    private fun text(b: ByteArray, from: Int, n: Int): String { var e = from; while (e < minOf(from + n, b.size) && b[e].toInt() != 0) e++; return String(b, from, e - from, Charsets.US_ASCII) }
    private fun find(b: ByteArray, what: ByteArray): Int {
        outer@ for (i in 0..b.size - what.size) { for (k in what.indices) if (b[i + k] != what[k]) continue@outer; return i }
        return -1
    }

    /** Образ, що їде разом із програмою; null — у цій збірці його немає. */
    fun bundled(t: Target): Firmware? = pack.getOrPut(t) {
        runCatching {
            val list = Json.parse(res("manifest.json")!!.toString(Charsets.UTF_8)).obj()
            val e = list[t.id].obj(); val b = res(e.str("file"))!!
            if (sha256(b) != e.str("sha256")) throw BadImage("img_broken")
            read(e.str("file"), b).takeIf { it.target == t }
        }.getOrNull()
    }
    private val pack = HashMap<Target, Firmware?>()
    private fun res(name: String): ByteArray? = Images::class.java.getResourceAsStream("/fw/$name")?.use { it.readBytes() }
}

/** Що каже міст про себе (GET /api/version); null — прошивка до 2.2.13: такого запиту вона не знає. */
class BridgeVersion(val version: String, val defaultKey: Boolean, val uptime: Long, val trial: Boolean, val fzImage: String?)

object Flash {
    /** Ключ за замовчуванням у загальній прошивці: свій ставлять тут же — міст пам’ятає його сам. */
    const val DEFAULT_KEY = "bmpcc-bridge"
    const val NEWS = "https://raw.githubusercontent.com/roman885-85/blackmagic-camera-wireless-remote/main/updates.json"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    suspend fun version(base: String): BridgeVersion? {
        val r = withContext(Dispatchers.IO) { httpJson("$base/api/version", timeoutMs = 3000, alone = true) }
        if (r.status == 404) return null
        val m = r.body.obj(); if (m.str("version").isEmpty()) throw IOException("version")
        return BridgeVersion(m.str("version"), m.bool("defaultKey"), (m.num("uptime") ?: 0.0).toLong(), m.bool("trial"), m["fzImage"] as? String)
    }
    suspend fun unit(base: String): Map<String, Any?> = withContext(Dispatchers.IO) { httpJson("$base/api/fz", timeoutMs = 3000, alone = true).body.obj() }

    suspend fun setKey(base: String, old: String, new: String): Boolean = withContext(Dispatchers.IO) {
        val r = post("$base/api/key", ("old=" + enc(old) + "&new=" + enc(new)).toByteArray(), "application/x-www-form-urlencoded") {}
        r.status == 200
    }

    /** Надіслати файл цілим тілом; [step] — частка 0…1. Помилка моста — BridgeError(код). */
    suspend fun send(base: String, fw: Firmware, key: String, step: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val path = if (fw.target == Target.BRIDGE) "/update" else "/api/fz/update"
        val r = post("$base$path?key=" + enc(key), fw.bytes, "application/octet-stream", step)
        if (r.status == 200 && r.body.obj().bool("ok")) return@withContext
        throw BridgeError(when { r.status == 403 -> "key"; r.status == 404 -> "old_bridge"; else -> r.body.obj().str("error").ifEmpty { "http ${r.status}" } })
    }

    private fun post(url: String, body: ByteArray, type: String, step: (Float) -> Unit): Http {
        val c = URL(url).openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
        // Wi-Fi моста може «завмерти» на кілька секунд — це не обрив; а от 25 с без жодного байта — обрив
        val moved = java.util.concurrent.atomic.AtomicLong(System.nanoTime())
        val guard = Thread { try { while (true) { Thread.sleep(500); if (System.nanoTime() - moved.get() > 25_000_000_000L) { c.disconnect(); return@Thread } } } catch (_: InterruptedException) { } }.apply { isDaemon = true; start() }
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 5000; c.readTimeout = 25000
            c.setRequestProperty("Content-Type", type); c.setRequestProperty("Connection", "close")
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { o ->
                var at = 0
                while (at < body.size) { val n = minOf(4096, body.size - at); o.write(body, at, n); at += n; moved.set(System.nanoTime()); step(at / body.size.toFloat()) }
            }
            val code = c.responseCode
            val text = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            return Http(code, runCatching { Json.parse(text) }.getOrNull())
        } finally { guard.interrupt(); c.disconnect() }
    }

    /** Чекаємо, поки міст перезапуститься: він відповів, а працює менше, ніж минуло від надсилання. [none] — прошивка без /api/version. */
    suspend fun reborn(base: String, sentAt: Long, limitMs: Long = 90_000): BridgeVersion? {
        delay(2500)
        while (System.currentTimeMillis() - sentAt < limitMs) {
            try {
                val v = version(base) ?: return null
                if (v.uptime * 1000 < System.currentTimeMillis() - sentAt + 1500) return v
            } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            delay(1000)
        }
        throw BridgeError("upd_silent")
    }

    /** Що нового в мережі: updates.json сховища проєкту. Сховище ще закрите — «upd_closed». */
    class News(val app: String, val page: String, val files: Map<Target, Triple<String, String, String>>)
    suspend fun news(url: String = NEWS): News = withContext(Dispatchers.IO) {
        val m = Json.parse(get(url).toString(Charsets.UTF_8)).obj()
        News(m["app"].obj().str("version"), m["app"].obj().str("page"),
            Target.entries.mapNotNull { t -> val e = m[t.id].obj(); if (e.str("version").isEmpty()) null else t to Triple(e.str("version"), e.str("url"), e.str("sha256")) }.toMap())
    }
    suspend fun fetch(t: Target, f: Triple<String, String, String>): Firmware = withContext(Dispatchers.IO) {
        val b = get(f.second)
        if (sha256(b) != f.third.lowercase()) throw BadImage("img_broken")
        Images.read(f.second.substringAfterLast('/'), b).also { if (it.target != t) throw BadImage("img_alien") }
    }
    private fun get(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 20000
        try {
            if (c.responseCode == 404) throw BridgeError("upd_closed")
            if (c.responseCode != 200) throw IOException("http ${c.responseCode}")
            return c.inputStream.use { i -> val o = java.io.ByteArrayOutputStream(); val b = ByteArray(16384); while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); if (o.size() > 8_000_000) throw IOException("too big") }; o.toByteArray() }
        } finally { c.disconnect() }
    }
}
