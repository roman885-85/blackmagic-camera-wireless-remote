// Голова й об’єктив (блок FZ-1) одночасно: зум і фокус не мають спиняти ні програми голови, ні ручки, ні стеження — і навпаки.
// Команди мають іти без перерв, поки тримають. Усе — з імітатором моста, нічого справжнього не чіпає.
//   ./gradlew lensSim -Phost=127.0.0.1:8806 [-Pway=link|http|old]     link — канал Link, http — без нього, old — міст до 2.2.13
package ua.bmpcc.control.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.Discovery
import ua.bmpcc.control.core.Link
import ua.bmpcc.control.core.Prefs
import ua.bmpcc.control.ui.AppState
import ua.bmpcc.control.ui.HeadPics
import java.io.File
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.system.exitProcess

private class LensPrefs : Prefs {
    private val m = HashMap<String, String>()
    override fun get(key: String) = m[key]
    override fun set(key: String, value: String) { m[key] = value }
}
private class Ev(val t: Long, val type: String, val pan: Double, val tilt: Double, val zoom: Double, val focus: Double, val who: Int)

fun main(args: Array<String>) {
    val host = args.firstOrNull() ?: "127.0.0.1:8806"; val way = args.getOrNull(1) ?: "link"
    require(host.startsWith("127.0.0.1:")) { "лише імітатор на цьому комп’ютері" }
    fun get(path: String): String { repeat(40) { try { return URL("http://$host$path").readText() } catch (e: Exception) { Thread.sleep(50) } }; return "" }
    if (!get("/api/mocklog").trim().startsWith("[")) { println("за адресою $host не імітатор моста"); exitProcess(2) }
    val old = way == "old"; val http = way == "http"
    get("/api/mockfault?uloss=${if (http) 1 else 0}&oldlink=${if (old) 1 else 0}"); get("/api/mockfz?on=1&fw=3&ver=3.0.0&mode=0")
    System.setProperty("java.awt.headless", "true")
    Link.port = host.substringAfter(':').toInt(); Discovery.usual = emptyList(); Discovery.multicastGuard = { emptyList() }
    HeadPics.dir = File(System.getProperty("java.io.tmpdir"), "lens-sim-${ProcessHandle.current().pid()}")
    val ui = Executors.newSingleThreadExecutor { Thread(it, "ui").apply { isDaemon = true } }.asCoroutineDispatcher()
    val scope = CoroutineScope(SupervisorJob() + ui)
    val b = Bridge(scope, LensPrefs().also { it.set("ptzSpeed", "60") }); b.connect(host); b.start()
    val st = AppState(b, LensPrefs().also { it.set("ptzSpeed", "60") }, scope, true); val h = st.head
    // у вікні програми стан блока й голови питають самі екрани; тут вікна немає
    scope.launch { st.fz.loop() }; scope.launch { while (true) { runCatching { h.poll() }; delay(900) } }
    fun <T> onUi(f: () -> T): T = runBlocking { withContext(ui) { f() } }
    fun until(ms: Long, ok: () -> Boolean): Boolean { val e = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < e) { if (ok()) return true; Thread.sleep(40) }; return ok() }
    var bad = 0; var good = 0
    fun check(ok: Boolean, what: String, note: String = "") { if (ok) good++ else bad++; println("${if (ok) "  ok  " else "  FAIL"} $what" + (if (ok || note.isEmpty()) "" else " — $note")) }
    fun num(o: String, k: String) = Regex("\"$k\":(-?[0-9.]+)").find(o)?.groupValues?.get(1)?.toDoubleOrNull()
    fun evs(): List<Ev> = Regex("\\{[^{}]*\\}").findAll(get("/api/mockhead")).map { it.value }.filter { "\"type\":\"move\"" in it || "\"type\":\"stop\"" in it || "\"type\":\"deadman\"" in it }
        .map { Ev(num(it, "t")!!.toLong(), it.substringAfter("\"type\":\"").substringBefore('"'), num(it, "pan") ?: 0.0, num(it, "tilt") ?: 0.0, num(it, "zoom") ?: 0.0, num(it, "focus") ?: 0.0, num(it, "who")?.toInt() ?: 3) }.toList()
    fun clear() { get("/api/mockhead?clear=1") }
    fun runs(): Int = num(get("/api/mockprog"), "bank")?.toInt() ?: -9
    fun began(): Int = num(get("/api/mockprog"), "runs")?.toInt() ?: -9
    fun truth(): Double = Regex("-?[0-9.]+").find(get("/api/mocktrue"))?.value?.toDouble() ?: 0.0
    /** Найдовша тиша між командами руху об’єктива, поки його тримають. */
    fun gap(l: List<Ev>) = l.zipWithNext { x, y -> y.t - x.t }.maxOrNull() ?: 0
    fun lens(l: List<Ev>) = l.filter { it.type == "move" && it.who and 2 != 0 && (it.zoom != 0.0 || it.focus != 0.0) }
    fun hand(l: List<Ev>) = l.filter { it.type == "move" && it.who and 1 != 0 && (it.pan != 0.0 || it.tilt != 0.0) }
    fun show(l: List<Ev>) = l.takeLast(12).joinToString(" ") { "${it.type.first()}${it.who}:${it.pan},${it.zoom},${it.focus}" }
    val most = if (http) 420L else 170L                       // команда має йти щонайменше так часто (міст чекає 0,8–1 с)
    fun rest() { onUi { h.guideEnd(); h.stop() }; until(4000) { runs() < 0 }; Thread.sleep(700); clear() }
    fun bank() { get("/api/ptz/point?bank=8&op=clear"); val p = truth(); for (q in listOf(p, p + 40)) get("/api/ptz/point?bank=8&op=add&pan=$q&tilt=0&speed=30&accel=1&smooth=50&hold=0"); get("/api/ptz/loop?on=1") }

    check(until(12_000) { b.online && h.fzPresent && b.linkActive == !http }, "міст-імітатор на зв’язку (${if (http) "лише HTTP" else "канал Link"}), блок FZ-1 є", "online=${b.online} link=${b.linkActive} fz=${h.fzPresent}")
    check(b.apart == !old, if (old) "старий міст: голова й об’єктив не розділені" else "міст розрізняє, кому команда")
    bank()

    // 1. програму пустили з іншого пульта, а тут тримають зум і фокус
    println("1. Програма голови йде (пустили з іншого пульта), тут — зум і фокус разом"); clear()
    get("/api/ptz/run?bank=8"); check(until(6000) { h.running }, "програма бачить, що голова їде"); Thread.sleep(600); clear(); val n1 = began(); val p1 = truth()
    onUi { h.zoomSet(1f) }; Thread.sleep(900); onUi { h.focusSet(-0.5f) }; Thread.sleep(700); onUi { h.zoomSet(0f) }; Thread.sleep(600); onUi { h.focusSet(0f) }; Thread.sleep(if (http) 1100 else 600)
    var l = evs(); var z = lens(l)
    check(z.any { it.zoom == 1.0 && it.focus == 0.0 } && z.any { it.zoom == 1.0 && it.focus == -0.5 } && z.any { it.zoom == 0.0 && it.focus == -0.5 }, "обидві осі йшли разом і відпускались нарізно", show(l))
    check(gap(z) <= most, "команди об’єктиву без перерв (найдовша ${gap(z)} мс)", "понад $most")
    check(l.lastOrNull { it.type == "stop" } != null && l.none { it.type == "deadman" }, "відпустили — «стоп», а не «мертва рука»", show(l))
    if (old) check(runs() < 0, "старий міст: рука перебиває програму, як і раніше", "банк ${runs()}")
    else {
        check(l.all { it.who == 2 }, "голові не пішло нічого", show(l.filter { it.who != 2 }))
        check(runs() == 8 && began() == n1 && abs(truth() - p1) > 3, "програма голови не зупинялась", "банк ${runs()}, пусків ${began() - n1}, проїхала ${abs(truth() - p1)}°")
    }
    rest()

    if (!old) {
        println("2. Програму пустили звідси; зум; «Стоп»"); clear()
        onUi { h.runBank(8) }; check(until(6000) { runs() == 8 && h.running }, "програма пішла"); Thread.sleep(500); val n2 = began()
        onUi { h.zoomSet(-1f) }; Thread.sleep(1000); onUi { h.zoomSet(0f) }; Thread.sleep(2500)
        check(runs() == 8 && began() == n2 && h.running, "зум програми не зупинив", "банк ${runs()}")
        onUi { h.zoomSet(1f) }; Thread.sleep(400); val t2 = System.currentTimeMillis(); onUi { h.stop() }
        check(until(1500) { runs() < 0 }, "«Стоп» зупиняє все (${System.currentTimeMillis() - t2} мс)"); Thread.sleep(300); clear(); Thread.sleep(700)
        l = evs(); check(l.none { it.type == "move" }, "після «Стоп» рухів немає", show(l)); rest()

        println("3. Зум тримають — і пускають програму"); clear()
        onUi { h.zoomSet(1f) }; Thread.sleep(500); onUi { h.runBank(8) }; check(until(6000) { runs() == 8 }, "програма пішла"); Thread.sleep(1500)
        z = lens(evs()); check(z.size > 8 && gap(z) <= most * 2 && evs().none { it.type == "deadman" }, "зум при цьому не переривався (найдовша тиша ${gap(z)} мс)", show(evs()))
        onUi { h.zoomSet(0f) }; Thread.sleep(700); check(runs() == 8, "зум відпустили — програма йде далі", "банк ${runs()}")
        check(until(1500) { Regex("\"v\":\\[-?0(?:\\.0+)?,-?0(?:\\.0+)?\\]").containsMatchIn(get("/api/ptz")) }, "кільце стоїть"); rest()
    }

    for (soft in listOf(false, true)) {
        onUi { h.switchSmooth(soft); h.setRamp(0.4f, 0.4f, 30f) }
        println("4. Ручка голови й зум разом${if (soft) ", з плавністю" else ""}"); clear()
        onUi { h.x = 0.7f; h.y = 0f; h.begin() }; Thread.sleep(700); onUi { h.zoomSet(1f) }; Thread.sleep(700); val t4 = System.currentTimeMillis(); onUi { h.release() }
        Thread.sleep(1200); val a = truth(); Thread.sleep(700); val q = truth(); l = evs(); z = lens(l)
        check(abs(q - a) < 0.15, "ручку відпустили — голова стоїть", "їде: %.2f° за 0,7 с".format(q - a))
        check(z.last().t - t4 > 1600 && gap(z) <= most, "зум при цьому йде далі без перерв (найдовша ${gap(z)} мс)", show(l))
        onUi { h.zoomSet(0f) }; Thread.sleep(700); clear(); Thread.sleep(500); check(evs().none { it.type == "move" }, "відпустили й зум — тиша", show(evs()))

        clear(); onUi { h.focusSet(1f) }; Thread.sleep(300); onUi { h.x = -0.7f; h.begin() }; Thread.sleep(700); val t5 = System.currentTimeMillis(); onUi { h.focusSet(0f) }; Thread.sleep(900)
        l = evs(); val go = hand(l); check(go.last().t - t5 > 600 && gap(go) <= most, "фокус відпустили — голова їде далі без перерв (найдовша ${gap(go)} мс)", show(l))
        check(l.none { it.t > t5 + 500 && it.focus != 0.0 }, "а кільце стоїть", show(l))
        onUi { h.release() }; val s = until(2500) { val w = truth(); Thread.sleep(250); abs(truth() - w) < 0.05 }; check(s, "ручку відпустили — голова стоїть"); rest()
    }
    onUi { h.switchSmooth(false) }

    println("5. Голову веде стеження, а зум тримають"); clear()
    val end = System.currentTimeMillis() + 2600; val on = System.currentTimeMillis(); var zoomed = 0
    while (System.currentTimeMillis() < end) {
        val t = System.currentTimeMillis() - on; onUi { h.guide(0.3f, 0f) }
        if (zoomed == 0 && t > 700) { zoomed = 1; onUi { h.zoomSet(1f) } }; if (zoomed == 1 && t > 1600) { zoomed = 2; onUi { h.zoomSet(0f) } }
        Thread.sleep(40)
    }
    l = evs(); val g = hand(l); z = lens(l)
    check(z.isNotEmpty() && g.last().t - z.last().t > 500, "зум був і скінчився, голова їде далі", show(l))
    check(gap(g) <= most, "голова йшла без перерв (найдовша ${gap(g)} мс)", show(l)); check(old || l.none { it.type == "stop" && it.who and 1 != 0 }, "голові «стоп» не слали", show(l))
    onUi { h.guideEnd() }; check(until(1500) { !get("/api/ptz").contains("\"active\":true") }, "стеження скінчилось — голова стоїть"); rest()

    println("\nперевірок: ${good + bad}, помилок: $bad"); exitProcess(if (bad == 0) 0 else 1)
}
