// Звук помічника для Windows — те саме, що native/mac/audio.h: рівні каналів ідуть у програму (повідомлення 'A', ~20/с), вибрана
// пара каналів — у роздавання NDI і, якщо ввімкнули, у динаміки чи навушники цього комп’ютера (за замовчуванням вимкнено).
// Джерело: «embedded» — звук самого відеосигналу (карта Blackmagic, джерело NDI), «dev:<назва>» — звуковий вхід системи, «none».
package ua.bmpcc.control.desktop.helper

import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.Mixer
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

object SoundInputs {
    val format get() = AudioFormat(48000f, 16, 2, true, false)
    private val line get() = DataLine.Info(TargetDataLine::class.java, format)
    /** Входи системи, з яких можна брати стерео 48 кГц. */
    fun list(): List<Mixer.Info> = runCatching { AudioSystem.getMixerInfo().filter { runCatching { AudioSystem.getMixer(it).isLineSupported(line) }.getOrDefault(false) } }.getOrDefault(emptyList())
    /** Читати вхід, доки [go]; [each] — відліки −1…1, канали чергуються. */
    internal fun read(info: Mixer.Info, go: () -> Boolean, each: (FloatArray, Int) -> Unit) {
        val l = AudioSystem.getMixer(info).getLine(line) as TargetDataLine
        l.open(format, 960 * 4 * 8); l.start()
        try {
            val buf = ByteArray(960 * 4); val x = FloatArray(960 * 2); val s = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            while (go()) {
                val n = l.read(buf, 0, buf.size) / 4
                if (n <= 0) { Thread.sleep(5); continue }
                for (i in 0 until n * 2) x[i] = s.get(i) / 32768f
                each(x, n)
            }
        } finally { l.close() }
    }
}

internal class Audio(private val out: Output, private val share: Share) {
    @Volatile private var src = "embedded"
    @Volatile private var pair = 0
    @Volatile private var listening = false
    @Volatile private var volume = 0.49f
    private var peak = FloatArray(0); private var sq = DoubleArray(0); private var acc = 0; private var rate = 0; private var zeros = 0L
    private var stereo = FloatArray(0); private var planar = FloatArray(0); private var speaker: SourceDataLine? = null
    val embedded: Boolean get() = src == "embedded"

    private fun db(v: Double) = if (v > 1e-6) 20 * log10(v) else -120.0
    private fun list(v: DoubleArray) = v.joinToString(",") { String.format(java.util.Locale.ROOT, "%.1f", it) }
    private fun error(e: String) = out.often('A', "{\"src\":\"${esc(src)}\",\"rate\":0,\"pair\":0,\"zero\":false,\"error\":\"$e\",\"peak\":[],\"rms\":[]}")

    /** [x] — канали чергуються, −1…1. */
    @Synchronized fun feed(x: FloatArray, n: Int, ch: Int, r: Int) {
        if (n <= 0 || ch <= 0 || r <= 0) return
        if (peak.size != ch || rate != r) { peak = FloatArray(ch); sq = DoubleArray(ch); acc = 0; rate = r; zeros = 0 }
        var any = false
        for (c in 0 until ch) { var p = peak[c]; var s = sq[c]; var i = c; repeat(n) { val v = x[i]; val a = abs(v); if (a > p) p = a; s += v * v; i += ch }; if (p > 0) any = true; peak[c] = p; sq[c] = s }
        acc += n; zeros = if (any) 0 else zeros + n
        val first = if (pair < ch) pair else 0; val second = if (first + 1 < ch) first + 1 else first           // моно — в обидва вуха
        if (acc >= r / 20) {
            out.often('A', "{\"src\":\"${esc(src)}\",\"rate\":$r,\"pair\":$first,\"zero\":${zeros > 2L * r},\"error\":\"\",\"peak\":[${list(DoubleArray(ch) { db(peak[it].toDouble()) })}],\"rms\":[${list(DoubleArray(ch) { db(sqrt(sq[it] / acc)) })}]}")
            peak.fill(0f); sq.fill(0.0); acc = 0
        }
        if (planar.size < n * 2) { planar = FloatArray(n * 2); stereo = FloatArray(n * 2) }
        for (i in 0 until n) { val a = x[i * ch + first]; val b = x[i * ch + second]; planar[i] = a; planar[n + i] = b; stereo[2 * i] = a; stereo[2 * i + 1] = b }
        share.audio(planar, n, 2, r)
        play(n, r)
    }

    /** Слухати на цьому комп’ютері: пишемо лише стільки, скільки влазить, — захоплення не чекає. */
    private fun play(n: Int, r: Int) {
        if (!listening) { speaker?.let { it.stop(); it.close() }; speaker = null; return }
        val l = speaker?.takeIf { it.format.sampleRate.toInt() == r } ?: runCatching {
            speaker?.close()
            val f = AudioFormat(r.toFloat(), 16, 2, true, false); (AudioSystem.getLine(DataLine.Info(SourceDataLine::class.java, f)) as SourceDataLine).also { it.open(f, r / 5 * 4); it.start() }
        }.getOrNull().also { speaker = it } ?: run { listening = false; return }
        val bytes = ByteArray(n * 4); val s = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        for (i in 0 until n * 2) s.put(i, (stereo[i] * volume * 32767f).toInt().coerceIn(-32768, 32767).toShort())
        val room = l.available() / 4 * 4
        if (room > 0) l.write(bytes, 0, minOf(room, bytes.size))
    }

    fun command(key: String, value: String): Boolean {
        when (key) {
            "audio" -> source(value)
            "pair" -> pair = maxOf(0, value.toIntOrNull() ?: 0)
            "listen" -> listening = value == "1"
            "volume" -> value.toIntOrNull()?.let { val v = it.coerceIn(0, 100) / 100f; volume = v * v }
            else -> return false
        }
        return true
    }

    private fun source(what: String) {
        src = what
        synchronized(this) { peak = FloatArray(0); zeros = 0 }
        if (!what.startsWith("dev:")) return
        thread(isDaemon = true, name = "audio-in") {
            val info = SoundInputs.list().firstOrNull { "dev:" + it.name == what } ?: run { error("gone"); return@thread }
            runCatching { SoundInputs.read(info, { src == what }) { x, n -> feed(x, n, 2, 48000) } }.onFailure { if (src == what) error("busy") }
        }
    }
}
