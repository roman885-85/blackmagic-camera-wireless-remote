// Програма BMPCC Control для Mac і Windows (Compose Desktop): вікно з власним значком; вузьке вікно — вигляд як на телефоні.
// Параметр запуску --host=адреса задає міст (напр. --host=192.168.1.50).
package ua.bmpcc.control.desktop

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import ua.bmpcc.control.core.Prefs
import ua.bmpcc.control.ui.App
import java.awt.Dimension
import java.util.prefs.Preferences

private object DesktopPrefs : Prefs {
    // випробувальне вікно (./gradlew window) живе у власному вузлі: налаштування встановленої програми не чіпає
    private val p = Preferences.userRoot().node(System.getProperty("bmpcc.prefsNode") ?: "ua/bmpcc/control")
    override fun get(key: String): String? = System.getProperty("bmpcc.pref.$key") ?: p.get(key, null)      // -Dbmpcc.pref.ключ=значення — лише для випробувань
    override fun set(key: String, value: String) { p.put(key, value); p.flush() }
}

/** Тека даних програми; bmpcc.data.dir — лише для перевірок, щоб не чіпати справжніх даних. */
internal val dataDir: java.io.File by lazy {
    val home = System.getProperty("user.home")
    System.getProperty("bmpcc.data.dir")?.let { java.io.File(it) } ?: when {
        System.getProperty("os.name").startsWith("Mac") -> java.io.File(home, "Library/Application Support/BMPCC Control")
        else -> java.io.File(System.getenv("LOCALAPPDATA") ?: home, "BMPCC Control")
    }
}

/** Файл прошивки з диска: системне вікно вибору; більші за 8 МБ — точно не прошивка. */
private fun pickFirmware(onFile: (String, ByteArray) -> Unit) = javax.swing.SwingUtilities.invokeLater {
    val d = java.awt.FileDialog(java.awt.Frame.getFrames().firstOrNull { it.isActive }, ua.bmpcc.control.ui.s("upd_title"), java.awt.FileDialog.LOAD)
    d.setFilenameFilter { _, name -> name.endsWith(".bin", true) || name.endsWith(".fz1", true) }
    if (!System.getProperty("os.name").startsWith("Mac")) d.file = "*.bin;*.fz1"
    d.isVisible = true
    val f = d.files.firstOrNull() ?: return@invokeLater
    onFile(f.name, if (f.length() in 1..8_000_000) f.readBytes() else ByteArray(0))
}

fun main(args: Array<String>) {
    args.firstOrNull { it.startsWith("--host=") }?.substringAfter('=')?.takeIf { it.isNotBlank() }?.let {
        DesktopPrefs.set("host", if (it.startsWith("http")) it else "http://$it")
    }
    // Службове: самоперевірка каналу BMPCC Link без вікна (запуск через open — програма має дозвіл на локальну мережу):
    //   open -a "BMPCC Control" --args --linktest=/шлях/звіт.txt [--host=192.168.1.50]
    args.firstOrNull { it.startsWith("--linktest=") }?.substringAfter('=')?.let { linkTest(it, DesktopPrefs.get("host") ?: "http://bmpcc.local"); return }
    ua.bmpcc.control.ui.ImageCodec.decode = { b -> runCatching { org.jetbrains.skia.Image.makeFromEncoded(b).toComposeImageBitmap() }.getOrNull() }
    ua.bmpcc.control.ui.VideoHost.backend = DesktopVideo
    ua.bmpcc.control.core.NdiPtzHost.backend = DesktopNdiPtz               // пульт через NDI
    ua.bmpcc.control.core.RtspHost.backend = DesktopRtsp                   // картинка на монітор пульта по RTSP
    ua.bmpcc.control.ui.PtzLog.sink = FileLog.ptz::write                   // що шле PTZ-пульт — у файл журналу
    ua.bmpcc.control.ui.afLog = FileLog.focus::stamped                     // чому стежний фокус рушив кільце
    ua.bmpcc.control.ui.followLog = { FileLog.focus.stamped("стеження головою: " + it) }
    ua.bmpcc.control.ui.HeadPics.dir = java.io.File(dataDir, "head-programs")                 // що камера бачила з точок програм голови
    ua.bmpcc.control.ui.FilePick.open = ::pickFirmware                     // «Оновлення» → «З файла…»
    if (System.getProperty("bmpcc.nodiscovery") == "1") {          // випробування проти імітатора: справжній міст у мережі не шукати
        ua.bmpcc.control.core.Discovery.usual = emptyList()
        ua.bmpcc.control.core.Discovery.multicastGuard = { emptyList() }
    }
    application {
        val state = rememberWindowState(size = DpSize(1240.dp, 820.dp))
        val icon = remember {
            DesktopPrefs.javaClass.getResourceAsStream("/icon.png")?.use { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(it.readAllBytes()).toComposeImageBitmap()) }
        }
        // вихід, коли наш сигнал NDI хтось приймає, — лише після запитання (і кнопкою вікна, і ⌘Q); інакше не заважаємо
        // (зокрема вимкненню комп’ютера)
        val free = { ua.bmpcc.control.ui.VideoHost.mayExit?.invoke(::exitApplication) != false }
        runCatching { java.awt.Desktop.getDesktop().setQuitHandler { _, response -> if (free()) response.performQuit() else response.cancelQuit() } }
        Window(onCloseRequest = { if (free()) exitApplication() }, state = state, title = "BMPCC Control", icon = icon) {
            window.minimumSize = Dimension(380, 560)
            BoxWithConstraints(Modifier.fillMaxSize()) { App(DesktopPrefs, wide = maxWidth > 840.dp) }
        }
    }
}

// 30 с: «я тут» 10/с, лічимо відповіді, затримку (від запиту до наступної відповіді), частини, записи; одна надійна
// команда «оновити значення» (камера перешле все — безпечно). Звіт — у файл, потім вихід.
private fun linkTest(out: String, base: String) {
    val f = java.io.File(out)
    val replies = java.util.concurrent.atomic.AtomicInteger()
    val items = java.util.concurrent.atomic.AtomicInteger()
    val lastSentA = java.util.concurrent.atomic.AtomicLong(0)
    val lat = java.util.Collections.synchronizedList(ArrayList<Long>())
    var epoch = 0L; var seq = 0L; var model = ""; var ble = ""
    val link = ua.bmpcc.control.core.Link { st ->
        replies.incrementAndGet(); items.addAndGet(st.items.size)
        val ls = lastSentA.getAndSet(0); if (ls > 0) lat += System.currentTimeMillis() - ls
        if (st.last) { epoch = st.epoch; seq = st.seq }
        model = st.model; ble = st.ble
    }
    link.target(base)
    val t0 = System.currentTimeMillis()
    var sent = 0
    var cmd: Int? = null
    var cmdMs = 0L
    val dur = if (java.io.File(out + ".short").exists()) 5000 else 30000
    while (System.currentTimeMillis() - t0 < dur) {
        lastSentA.set(System.currentTimeMillis()); link.hello(epoch, seq); sent++
        if (sent == 50) { val c0 = System.currentTimeMillis(); cmd = kotlinx.coroutines.runBlocking { link.command('K', byteArrayOf(1)) }; cmdMs = System.currentTimeMillis() - c0 }
        Thread.sleep(100)
    }
    // голова: 1,5 с руху вправо на малій швидкості потоком кожні 40 мс, потім «стоп» ×6 (лише з --linkptz)
    var ptzSent = 0
    if (System.getProperty("linkptz") == "1" || java.io.File(out + ".ptz").exists()) {
        val p0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - p0 < 1500) { link.move(0.12, 0.0, 0.0, (System.currentTimeMillis() % 1_000_000_000L).toInt()); ptzSent++; Thread.sleep(40) }
        repeat(6) { link.stop((System.currentTimeMillis() % 1_000_000_000L).toInt()); Thread.sleep(25) }
    }
    val l = synchronized(lat) { lat.sorted() }
    fun pct(p: Double) = if (l.isEmpty()) -1 else l[((l.size - 1) * p).toInt()]
    f.writeText(buildString {
        appendLine("base=$base  camera='$model' ble=$ble")
        appendLine("hello sent=$sent replies=${replies.get()} (${replies.get() * 100 / maxOf(1, sent)}%)  items=${items.get()}  epoch=$epoch seq=$seq")
        appendLine("latency ms: min=${l.firstOrNull() ?: -1} p50=${pct(0.5)} p90=${pct(0.9)} p99=${pct(0.99)} max=${l.lastOrNull() ?: -1}")
        appendLine("command K(resync): result=$cmd in ${cmdMs} ms")
        appendLine("ptz moves sent: $ptzSent")
    })
    kotlin.system.exitProcess(0)
}
