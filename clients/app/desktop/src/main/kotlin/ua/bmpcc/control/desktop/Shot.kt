// Служебно: знімки екранів програми без вікна (ImageComposeScene) — для перевірки вигляду.
// ./gradlew run -PmainClass=… не потрібен: запуск — ./gradlew shot -Phost=127.0.0.1:8799 -Pout=/tmp/shots
package ua.bmpcc.control.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ua.bmpcc.control.core.Prefs
import ua.bmpcc.control.ui.App
import ua.bmpcc.control.ui.AppTheme
import ua.bmpcc.control.ui.Pal
import ua.bmpcc.control.ui.WiringFigure
import java.io.File

/** Корутини знімка — лише на головному потоці, між кадрами. Типовий для сцени без вікна Unconfined продовжує їх на потоках
 *  мережі паралельно з малюванням, і знімки час від часу лишалися «без зв’язку», хоча міст відповідав. */
private class FrameDispatcher : kotlinx.coroutines.CoroutineDispatcher() {
    private val q = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
    override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { q.add(block) }
    fun flush() { repeat(10_000) { (q.poll() ?: return).run() } }
}

// «Налаштування», що переживають «перезапуск» між знімками одного запуску (пам’ять заданих значень — Bridge.memo*)
private val persisted = mutableMapOf<String, String>()

/** Натиснути клавіші так, як їх шле AWT: літери й цифри — «набрано», Enter, Esc і Backspace — натискання. */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
private fun type(scene: ImageComposeScene, text: String) {
    val from = object : java.awt.Component() {}
    fun awt(id: Int, code: Int, ch: Char) = java.awt.event.KeyEvent(from, id, System.currentTimeMillis(), 0, code, ch)
    val special = when (text) { "^enter" -> androidx.compose.ui.input.key.Key.Enter to java.awt.event.KeyEvent.VK_ENTER; "^esc" -> androidx.compose.ui.input.key.Key.Escape to java.awt.event.KeyEvent.VK_ESCAPE
        "^back" -> androidx.compose.ui.input.key.Key.Backspace to java.awt.event.KeyEvent.VK_BACK_SPACE; else -> null }
    if (special != null) {
        val u = java.awt.event.KeyEvent.CHAR_UNDEFINED
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(special.first, androidx.compose.ui.input.key.KeyEventType.KeyDown, nativeEvent = awt(java.awt.event.KeyEvent.KEY_PRESSED, special.second, u)))
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(special.first, androidx.compose.ui.input.key.KeyEventType.KeyUp, nativeEvent = awt(java.awt.event.KeyEvent.KEY_RELEASED, special.second, u)))
    } else for (ch in text) scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key.Unknown, androidx.compose.ui.input.key.KeyEventType.Unknown, ch.code,
        nativeEvent = awt(java.awt.event.KeyEvent.KEY_TYPED, java.awt.event.KeyEvent.VK_UNDEFINED, ch)))
}

fun main(args: Array<String>) {
    ua.bmpcc.control.ui.ImageCodec.decode = { b -> runCatching { org.jetbrains.skia.Image.makeFromEncoded(b).toComposeImageBitmap() }.getOrNull() }
    ua.bmpcc.control.ui.VideoHost.backend = DesktopVideo
    // знімки — лише проти вказаного моста (імітатора): пошук справжнього в мережі вимкнено, щоб клацання не пішли йому
    ua.bmpcc.control.core.Discovery.usual = emptyList()
    ua.bmpcc.control.core.Discovery.multicastGuard = { emptyList() }
    val host = args.getOrElse(0) { "127.0.0.1:8799" }
    val out = File(args.getOrElse(1) { "shots" }).apply { mkdirs() }
    val only = System.getProperty("only")?.split(',')
    // телефони бувають вузькі й зі збільшеним шрифтом: -Pw=360 -Ph=780 -Pfont=1.3 (для всіх вибраних знімків)
    val font = System.getProperty("font")?.toFloatOrNull() ?: 1f
    val wAll = System.getProperty("w")?.toIntOrNull()
    val hAll = System.getProperty("h")?.toIntOrNull()
    val shots = listOf("shoot", "look", "audio", "slate", "head", "device").map { Triple(it, 1280, 820) } +
        listOf("shoot", "look", "audio", "slate", "head", "device").map { Triple("$it-phone", 412, 900) } +
        listOf(Triple("shoot-video", 1240, 820), Triple("shoot-video-af", 1240, 820), Triple("shoot-video-simple", 1240, 820), Triple("shoot-video-simple-phone", 412, 900), Triple("shoot-video-split", 1240, 820), Triple("shoot-video-mid", 980, 720), Triple("shoot-video-phone", 412, 900),
            Triple("shoot-video-split-phone", 412, 900), Triple("shoot-video-land", 860, 420), Triple("shoot-video-drag", 1240, 820)) +
        // блоки «картинка» і «звук»: спершу натискаються їхні кнопки вгорі (кроки -Pdrag)
        listOf(Triple("shoot-video-av-drag", 1240, 820), Triple("shoot-video-av-split-drag", 1240, 820), Triple("shoot-video-av-wide-drag", 1440, 900),
            Triple("shoot-video-av-land-drag", 860, 420), Triple("shoot-video-av-split-land-drag", 860, 420),
            Triple("shoot-video-av-phone-drag", 412, 900), Triple("shoot-video-av-split-phone-drag", 412, 900), Triple("shoot-video-av-narrow-drag", 360, 780)) +
        // програмний сплиттер і NDI: «share» — роздавання увімкнене; «busy», «ndi» — з -PvideoDev (зайнята карта, джерело NDI)
        listOf(Triple("shoot-video-share-drag", 1240, 820), Triple("shoot-video-share-split-drag", 980, 720), Triple("shoot-video-share-narrow-drag", 400, 780),
            Triple("shoot-video-busy", 1240, 820), Triple("shoot-video-ndi", 1240, 820)) +
        // уявна карта (ShotFake.kt): сплиттер, який приймають, і «немає сигналу» з режимом, заданим вручну
        listOf(Triple("shoot-video-fake-rcv", 1240, 820), Triple("shoot-video-fake-rcv-split", 980, 720), Triple("shoot-video-fake-rcv-narrow", 400, 780),
            Triple("shoot-video-fake-nosig-split", 1240, 820), Triple("shoot-video-fake-nosig-rcv", 980, 720)) +
        listOf(Triple("device-ptz", 1280, 2100), Triple("device-ptz-phone", 412, 3400), Triple("device-lens", 1280, 1500), Triple("device-lens-phone", 412, 2600), Triple("head-pz", 1280, 820), Triple("shoot-pz", 1280, 820), Triple("shoot-pz-phone", 412, 900), Triple("shoot-video-vset", 1240, 900), Triple("shoot-video-vset-phone", 412, 900)) +
        listOf(Triple("help", 1280, 820), Triple("help-phone", 412, 900), Triple("shoot-mid", 980, 720),
            Triple("wiring", 800, 470), Triple("wiring-phone", 412, 330), Triple("head-small", 1000, 680), Triple("head-phone-cam", 412, 900), Triple("head-prog", 1280, 820))
    // знімок не з переліку (названий у -Ponly) — телефонний: напр. «head-phone-tab2», «device-phone-x-drag» (кроки — -Pdrag)
    val extra = only.orEmpty().filter { n -> shots.none { it.first == n } }.map { Triple(it, 360, 780) }
    for ((name, w0, h0) in (shots + extra).filter { only == null || it.first in only }) {
        val w = wAll ?: w0; val h = hAll ?: h0
        if (name.startsWith("wiring")) {           // схема з довідки окремо (у довідці вона внизу, за прокруткою)
            val scene = ImageComposeScene(w, h, Density(1f, font)) {
                AppTheme { Surface(color = Pal.panel, modifier = Modifier.fillMaxSize()) { Column(Modifier.padding(16.dp)) { WiringFigure() } } }
            }
            File(out, "$name.png").writeBytes(scene.render(0).encodeToData()!!.bytes)
            scene.close(); println("shot $name"); continue
        }
        val screen = name.substringBefore("-")
        val prefs = object : Prefs {
            val m = mutableMapOf("host" to "http://$host", "mode" to screen, "lang" to (System.getProperty("lang") ?: "uk"), "open" to (if (screen == "help") "help:" + (System.getProperty("topic") ?: "") else screen),        // -Ptopic=signs — розгорнута тема довідки
               
                "headTab" to if (name.endsWith("-cam") || "-cam-" in name) "1" else if ("-tab2" in name) "2" else "0")
            init { if ("video" in name) { m["videoDev"] = System.getProperty("videoDev") ?: "test:bars"; m["shootView"] = if ("split" in name) "split" else "over"; m["shootLock"] = if ("drag" in name) "0" else "1" } }
            init { if ("share" in name) m["videoShare"] = "1" }
            init { System.getProperty("afshape")?.let { m["afShape"] = it } }
            init { if ("-pz" in name) m["lensPowerZoom"] = "yes" }                  // об’єктив «з моторним зумом»: є вибір і зуму
            init { if ("-ptz" in name) { m["ptzDemo"] = if (name.endsWith("-phone")) "2" else "1"; if (!name.endsWith("-phone")) m["videoDev"] = "av:demo" } }    // телефон — пульт ще не під’єднаний, відео не вибране
            init { if ("-vset" in name) { m["open"] = "vset"; m["videoNr"] = "2"; m["videoVib"] = "40"; m["videoDev"] = "dl:fake:1" } }
            init { if (name.endsWith("-af") || "-simple" in name || "-snd" in name) m["videoDev"] = "dl:fake:1" }       // -snd — живі рівні звуку, -snd-zero — цифрова тиша
            init { if ("-simple" in name) { m["videoVib"] = "70"; m["board.over.land"] = "simple=0.30,0.12,0.30,0.46,1,0"; m["board.over.port"] = "simple=0.0,0.30,1.0,0.40,1,0" } }
            init { if ("-snd" in name) { m["shootView"] = if ("split" in name) "split" else "over"; m["board.over.land"] = "sound=0.30,0.12,0.31,0.42,1,0"; m["board.over.port"] = "sound=0.0,0.30,1.0,0.36,1,0" } }
            init { if ("-hf" in name) { m["videoDev"] = "dl:fake:1"; m["shootLock"] = "1" } }      // стеження головою (-Pphoto=портрет.jpg; кнопка й вибір людини — кроки -Pdrag, назва знімка — з «-drag»)
            init { if ("fake" in name) { m["videoDev"] = "dl:fake:1"; if ("rcv" in name) m["videoShare"] = "1"; if ("nosig" in name) m["videoMode.dl:fake:1"] = "1853125475" } }
            init { if (name.endsWith("-prog")) { m["open"] = "prog"; m["ptzProg"] = "0,0,60,1,70,2;45,-10,80,1.5,100,3;-30,5,40,0.5,0,1"; m["ptzProg3"] = "10,0,50,1,50,1;20,0,50,1,50,1" } }
            init { System.getProperty("prefs")?.split('|')?.forEach { m[it.substringBefore('=')] = it.substringAfter('=') } }      // -Pprefs=ключ=значення|… — будь-які налаштування
            override fun get(key: String) = if (key.startsWith("as.")) persisted[key] else m[key]
            override fun set(key: String, value: String) { if (key.startsWith("as.")) persisted[key] = value else m[key] = value }
        }
        if ("-ptz" in name) { ua.bmpcc.control.core.RtspHost.backend = DesktopRtsp; ua.bmpcc.control.core.NdiPtzHost.backend = DesktopNdiPtz }    // демо: нічого не відкривають
        // «Оновлення» → «З файла…»: -Pfile=/шлях — що «вибрано» у вікні файлів
        ua.bmpcc.control.ui.FilePick.open = { done -> System.getProperty("file")?.let { File(it) }?.let { done(it.name, it.readBytes()) } }
        ua.bmpcc.control.ui.VideoHost.backend = if ("fake" in name) FakeVideo(name) else if ("-hf" in name) FakeLiveVideo(full = true, photo = System.getProperty("photo")?.let { File(it) }) else if (name.endsWith("-af") || "-simple" in name || "-vset" in name || "-snd" in name) FakeLiveVideo(zero = "zero" in name, cut = "-cut" in name, full = "-vset" in name, photo = System.getProperty("photo")?.takeIf { System.getProperty("afshape") == "face" }?.let { File(it) }) else DesktopVideo
        val disp = FrameDispatcher()
        val scene = ImageComposeScene(w, h, Density(1f, font), disp) { App(prefs, wide = w > 840) }
        var t = 0L
        fun frame() = run { disp.flush(); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); disp.flush(); scene.render(t) }
        repeat(if ("share" in name) 120 else 40) { frame(); t += 100_000_000L; Thread.sleep(100) }     // ~4 с: опитування моста, анімації (роздавання — 12 с)
        val ready = frame(); File(out, "$name.png").writeBytes(ready.encodeToData()!!.bytes); cards(ready, out, name)
        if (name.endsWith("-drag")) {                     // перевірка перетягування й зміни розміру мишею
            fun px(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x, y)
            fun run(n: Int = 8) { repeat(n) { frame(); t += 16_000_000L } }
            fun drag(from: androidx.compose.ui.geometry.Offset, to: androidx.compose.ui.geometry.Offset) {
                scene.sendPointerEvent(PointerEventType.Move, from, timeMillis = t / 1_000_000); run(2)
                scene.sendPointerEvent(PointerEventType.Press, from, timeMillis = t / 1_000_000, button = PointerButton.Primary); run(2)
                for (k in 1..12) { scene.sendPointerEvent(PointerEventType.Move, from + (to - from) * (k / 12f), timeMillis = t / 1_000_000, buttons = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = true)); run(1) }
                scene.sendPointerEvent(PointerEventType.Release, to, timeMillis = t / 1_000_000, button = PointerButton.Primary); run(10)
            }
            fun spot(id: String) = prefs.m["board.over.land"]?.split(';')?.firstOrNull { it.startsWith("$id=") } ?: "$id=?"
            val xy = (System.getProperty("drag") ?: "").split(';').filter { it.isNotBlank() }
                .filter { '|' !in it || it.substringBefore('|') == name }.map { it.substringAfter('|') }       // "назва|крок" — лише для цього знімка
            for ((k, step) in xy.withIndex()) {            // "x1,y1,x2,y2,блок"; "~n" — почекати n × 0,1 с; "!назва" — знімок посеред кроків
                if (step[0] == '~') { repeat(step.drop(1).toInt()) { frame(); t += 100_000_000L; Thread.sleep(100) }; continue }
                if (step[0] == '=') { type(scene, step.drop(1)); run(3); continue }        // "=77" — написати в поле, де курсор; "=^enter", "=^esc", "=^back"
                if (step[0] == '@' || step[0] == '%') {                                    // "@x,y" — довге натискання; "%x,y" — права кнопка
                    val at = step.drop(1).split(',').let { px(it[0].toFloat(), it[1].toFloat()) }; val b = if (step[0] == '%') PointerButton.Secondary else PointerButton.Primary
                    scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = t / 1_000_000); run(2)
                    scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = t / 1_000_000, button = b, buttons = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = step[0] == '@', isSecondaryPressed = step[0] == '%'))
                    if (step[0] == '@') repeat(9) { frame(); t += 100_000_000L; Thread.sleep(100) } else run(2)
                    scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = t / 1_000_000, button = b); run(10); continue
                }
                if (step[0] == '!') { File(out, "$name-${step.drop(1).ifEmpty { "$k" }}.png").writeBytes(frame().encodeToData()!!.bytes); continue }
                val v = step.split(','); drag(px(v[0].toFloat(), v[1].toFloat()), px(v[2].toFloat(), v[3].toFloat()))
                println("drag $step -> ${spot(v[4])}")
            }
            System.getProperty("hover")?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 2 }?.let {      // -Phover=x,y — миша стоїть над елементом: видно підказку
                scene.sendPointerEvent(PointerEventType.Move, px(it[0], it[1]), timeMillis = t / 1_000_000); run(2)
            }
            repeat(12 + 10 * (System.getProperty("wait")?.toIntOrNull() ?: 0)) { frame(); t += 100_000_000L; Thread.sleep(100) }       // команди камері встигають піти (-Pwait=с — ще чекати)
            File(out, "$name-after.png").writeBytes(frame().encodeToData()!!.bytes)
        }
        if ("-af" in name) {                              // довге натискання на картинці: знімки під час пошуку фокуса й після нього (-Paf=x,y — де; -Pafwait=с — скільки чекати)
            val at = (System.getProperty("af") ?: "").split(',').mapNotNull { it.toFloatOrNull() }.let { if (it.size == 2) androidx.compose.ui.geometry.Offset(it[0], it[1]) else androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.4f) }
            val box = (System.getProperty("afdrag") ?: "").split(',').mapNotNull { it.toFloatOrNull() }     // -Pafdrag=x0,y0,x1,y1 — обвести мишею
            val wheel = System.getProperty("afwheel")?.toIntOrNull() ?: 0                                   // -Pafwheel=n — n клацань коліщатка (мінус — угору)
            scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = t / 1_000_000); repeat(8) { frame(); t += 100_000_000L; Thread.sleep(100) }
            repeat(kotlin.math.abs(wheel)) { scene.sendPointerEvent(PointerEventType.Scroll, at, scrollDelta = androidx.compose.ui.geometry.Offset(0f, if (wheel < 0) -1f else 1f), timeMillis = t / 1_000_000); frame(); t += 50_000_000L }
            if (wheel != 0) File(out, "$name-wheel.png").writeBytes(frame().encodeToData()!!.bytes)
            if (box.size == 4) {
                val from = androidx.compose.ui.geometry.Offset(box[0], box[1]); val to = androidx.compose.ui.geometry.Offset(box[2], box[3])
                val held = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = true)
                scene.sendPointerEvent(PointerEventType.Move, from, timeMillis = t / 1_000_000); frame(); t += 16_000_000L
                scene.sendPointerEvent(PointerEventType.Press, from, timeMillis = t / 1_000_000, button = PointerButton.Primary); frame(); t += 16_000_000L
                for (k in 1..10) { scene.sendPointerEvent(PointerEventType.Move, from + (to - from) * (k / 10f), timeMillis = t / 1_000_000, buttons = held); frame(); t += 16_000_000L }
                File(out, "$name-drawing.png").writeBytes(frame().encodeToData()!!.bytes)
                scene.sendPointerEvent(PointerEventType.Release, to, timeMillis = t / 1_000_000, button = PointerButton.Primary)
            } else {
                scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = t / 1_000_000, button = PointerButton.Primary)
                repeat(9) { frame(); t += 100_000_000L; Thread.sleep(100) }          // довше за 0,5 с — довге натискання
                scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = t / 1_000_000, button = PointerButton.Primary)
            }
            repeat(15) { frame(); t += 100_000_000L; Thread.sleep(100) }
            File(out, "$name-search.png").writeBytes(frame().encodeToData()!!.bytes)
            val wait = System.getProperty("afwait")?.toIntOrNull() ?: 20
            repeat(wait * 10) { k -> frame(); t += 100_000_000L; Thread.sleep(100); if (k % 50 == 49) File(out, "$name-t${(k + 1) / 10}.png").writeBytes(frame().encodeToData()!!.bytes) }
            File(out, "$name-end.png").writeBytes(frame().encodeToData()!!.bytes)
        }
        scene.close(); disp.flush()
        // помічник захоплення попереднього знімка відпускає пристрій (вікна тут немає — відкладене зупинення не спрацює)
        ProcessHandle.current().descendants().filter { it.info().command().orElse("").endsWith("bmpcc-capture") }.forEach { it.destroy() }
        Thread.sleep(500)
        println("shot $name  (міст ${prefs.get("host")})")
    }
    System.exit(0)
}

/** -Dcut=назва:x,y,ширина,висота|… — окремі картки з готового знімка (для інструкцій): <знімок>-<назва>.png. */
private fun cards(img: org.jetbrains.skia.Image, out: File, name: String) {
    for (c in System.getProperty("cut").orEmpty().split('|').filter { ':' in it }) {
        val (n, r) = c.split(':'); val (x, y, w, h) = r.split(',').map { it.trim().toInt() }
        val part = org.jetbrains.skia.Surface.makeRasterN32Premul(w, h)
        part.canvas.drawImage(img, -x.toFloat(), -y.toFloat())
        File(out, "$name-$n.png").writeBytes(part.makeImageSnapshot().encodeToData()!!.bytes)
    }
}
