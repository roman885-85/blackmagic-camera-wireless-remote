// Служебно (лише для знімків): уявна карта DeckLink — стани, які без заліза й чужих програм не отримати: «немає сигналу»
// з режимом, заданим вручну, і сплиттер, сигнал якого вже приймають. Справжніх пристроїв не торкається.
package ua.bmpcc.control.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ua.bmpcc.control.ui.VideoBackend
import ua.bmpcc.control.ui.VideoDevice
import ua.bmpcc.control.ui.VideoMode
import ua.bmpcc.control.ui.VideoSession
import ua.bmpcc.control.ui.VideoShare

class FakeVideo(private val shot: String) : VideoBackend {
    override val canAssist: Boolean get() = true
    override suspend fun devices() = listOf(VideoDevice("dl:fake:1", "decklink", "DeckLink SDI 4K", "SDI",
        modes = listOf(VideoMode("1853125475", "NTSC"), VideoMode("1214854200", "1080p30"))))
    override fun canShare(device: VideoDevice) = true
    override fun open(device: VideoDevice, mode: String, maxWidth: Int): VideoSession = session(false)
    override fun openShared(device: VideoDevice, mode: String, maxWidth: Int): VideoSession = session(true)

    private fun session(shared: Boolean) = object : VideoSession {
        override val state = if ("nosig" in shot) "nosignal" else "running"
        override val error = ""
        override val format = "1920×1080 · 30"
        override val aspect = 16f / 9f
        override val share = if (shared) VideoShare("STUDIO-MAC.LOCAL (BMPCC Control)", if ("rcv" in shot) 2 else 0) else null
        @Composable override fun Picture(modifier: Modifier, fill: Boolean) { Box(modifier.background(Color(0xFF1C2A38))) }
        override fun close() {}
    }
}

/** Для знімків автофокуса (-af): уявна карта, що віддає справжні кадри зі сцени з текстурою через DesktopSession, тож є й аналізатор різкості. */
internal class FakeLiveVideo(private val photo: java.io.File? = null, private val zero: Boolean = false, private val full: Boolean = false, private val cut: Boolean = false) : VideoBackend {      // full — усе, що вміє справжній помічник (вікно ⚙)
    override val canGrade: Boolean get() = true
    override val canAssist: Boolean get() = true
    override val canFaces: Boolean get() = photo != null || full            // знімки режиму «обличчя»: -Pphoto=портрет.jpg
    override val canFollow: Boolean get() = true
    override fun canShare(device: VideoDevice) = full
    override suspend fun devices() = listOf(VideoDevice("dl:fake:1", "decklink", "DeckLink SDI 4K", "SDI", modes = if (full) listOf(VideoMode("1215312688", "1080p30")) else emptyList()))
    override fun open(device: VideoDevice, mode: String, maxWidth: Int): VideoSession = LiveSession(photo, zero, cut)
    override fun audioInputs() = listOf(ua.bmpcc.control.ui.AudioInput("dev:usb", "USB Digital Audio"), ua.bmpcc.control.ui.AudioInput("dev:mic", "Behringer X-USB"),
        ua.bmpcc.control.ui.AudioInput("dev:71:fake:00000000:Audio", "Blackmagic DeckLink SDI 4K"))          // звуковий вхід тієї самої карти, що дає відео

    private class LiveSession(photo: java.io.File?, private val zero: Boolean, private val cut: Boolean) : DesktopSession() {      // cut — через 2 с рівні перестають надходити
        private val born = System.nanoTime()
        private var last: ua.bmpcc.control.ui.AudioLevels? = null
        // як у сеансі помічника: одна обробка для вікна й ефіру, звук із рівнями
        override val fitsWidth: Boolean get() = true
        override val processes: Boolean get() = true
        override val engine get() = ua.bmpcc.control.ui.VideoEngine("AMD Radeon RX 570", 3.8f)
        override val hasSound: Boolean get() = true
        override val levels: ua.bmpcc.control.ui.AudioLevels? get() {
            if (cut && System.nanoTime() - born > 2_000_000_000L) return last
            val t = System.nanoTime() / 1e9
            val a = FloatArray(16) { c -> if (c < 2 && !zero) (-18 + 9 * kotlin.math.sin(t * 2.3 + c)).toFloat() else -120f }
            return ua.bmpcc.control.ui.AudioLevels(a, FloatArray(16) { a[it] - 9f }, 0, zero, "").also { last = it }
        }
        private var frame: ByteArray
        private var w = FW; private var h = FH
        init {
            val base = Scene(7).level(0)
            frame = ByteArray(FW * FH * 4)
            var o = 0
            for (y in 0 until FH) for (x in 0 until FW) { val c = base[(90 + y) * BW + 160 + x]; frame[o] = (c * 0.80f).toInt().coerceIn(0, 255).toByte(); frame[o + 1] = (c * 0.95f).toInt().coerceIn(0, 255).toByte(); frame[o + 2] = (c * 1.05f + 8f).toInt().coerceIn(0, 255).toByte(); frame[o + 3] = -1; o += 4 }
            // «людина» у кадрі (костюм і обличчя) — щоб на знімку було що обводити режимом «об’єкт»
            for (y in 0 until FH) for (x in 0 until FW) {
                val face = ((x - 480f) / 48f).let { a -> val b = (y - 200f) / 60f; a * a + b * b <= 1f }
                val suit = x in 396..564 && y >= 262
                if (!face && !suit) continue
                val i = (y * FW + x) * 4
                val k = (base[(90 + y) * BW + 160 + x] - 128f) * 0.22f
                val (r, g, b) = if (face) Triple(206f, 158f, 128f) else Triple(44f, 52f, 96f)
                frame[i] = (b + k).toInt().coerceIn(0, 255).toByte(); frame[i + 1] = (g + k).toInt().coerceIn(0, 255).toByte(); frame[i + 2] = (r + k).toInt().coerceIn(0, 255).toByte()
            }
            if (photo != null) {                                              // замість намальованої «людини» — двоє зі знімка
                val img = org.jetbrains.skia.Image.makeFromEncoded(photo.readBytes())
                val bmp = org.jetbrains.skia.Bitmap().apply { allocPixels(org.jetbrains.skia.ImageInfo(FW, FH, org.jetbrains.skia.ColorType.BGRA_8888, org.jetbrains.skia.ColorAlphaType.OPAQUE)) }
                bmp.installPixels(frame)
                val c = org.jetbrains.skia.Canvas(bmp)
                val all = org.jetbrains.skia.Rect.makeWH(img.width.toFloat(), img.height.toFloat())
                c.drawImageRect(img, all, org.jetbrains.skia.Rect.makeXYWH(40f, 150f, 600f, 337.5f), org.jetbrains.skia.SamplingMode.MITCHELL, null, true)
                c.drawImageRect(img, all, org.jetbrains.skia.Rect.makeXYWH(620f, 90f, 300f, 169f), org.jetbrains.skia.SamplingMode.MITCHELL, null, true)
                bmp.readPixels()!!.copyInto(frame)
                analyzer?.finder = HelperFaces { CaptureHelper.get() }; follower?.finder = HelperFaces { CaptureHelper.get() }
            }
            System.getProperty("frame")?.let { file ->                        // -Pframe=кадр.png: увесь кадр — справжній знімок (підказки операторові, обробка)
                val img = org.jetbrains.skia.Image.makeFromEncoded(java.io.File(file).readBytes()); w = img.width; h = img.height
                val bmp = org.jetbrains.skia.Bitmap().apply { allocPixels(org.jetbrains.skia.ImageInfo(w, h, org.jetbrains.skia.ColorType.BGRA_8888, org.jetbrains.skia.ColorAlphaType.OPAQUE)) }
                img.readPixels(bmp, 0, 0); frame = bmp.readPixels()!!
            }
            state = "running"; format = "$w×$h · 30"
            val r = java.util.Random(1)
            Thread { while (!closed) { val f = frame.copyOf(); var i = r.nextInt(64); while (i < f.size - 4) { if (i and 3 != 3) f[i] = (f[i] + 1).toByte(); i += 37 }; push(w, h, w * 4, f); Thread.sleep(33) } }.apply { isDaemon = true }.start()
        }
        override fun stopCapture() {}
    }
}
