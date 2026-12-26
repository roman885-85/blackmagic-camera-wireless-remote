// За скільки задане значення опиняється в камері, коли зв’язок з мостом поганий (імітатор моста, нічого справжнього не чіпає):
//   ./gradlew paramSim -Phost=127.0.0.1:8803
// Повзунок (60 значень за 3 с — рахуємо від останнього) й окремі натискання (раз на 1,2 с) на різному зв’язку: добрий; далекий із втратами
// (Link); без Link, самим HTTP, коли частина відповідей спізнюється на 3 с або губиться. Кожне має бути в камері не пізніше, ніж за [most].
package ua.bmpcc.control.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.Nums
import ua.bmpcc.control.core.Prefs
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

private class ParamPrefs : Prefs {
    private val m = HashMap<String, String>()
    override fun get(key: String) = m[key]
    override fun set(key: String, value: String) { m[key] = value }
}

fun main(args: Array<String>) {
    val host = args.firstOrNull() ?: "127.0.0.1:8803"
    fun get(path: String): String { repeat(20) { try { return URL("http://$host$path").readText() } catch (e: Exception) { Thread.sleep(50) } }; return "" }
    if (!get("/api/mocklog").trim().startsWith("[")) { println("за адресою $host не імітатор моста"); exitProcess(2) }
    System.setProperty("java.awt.headless", "true")
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    ua.bmpcc.control.core.Link.port = host.substringAfter(':').toInt()
    val b = Bridge(scope, ParamPrefs()); b.connect(host); b.start()
    var w = 0; while (w++ < 100 && !(b.online && b.info.ble == "connected")) Thread.sleep(100)
    val focusTo = Bridge::class.java.methods.firstOrNull { it.name == "focusTo" }          // у попередній версії його немає: тоді — як робив її екран
    val posBusy = AtomicBoolean(false); var lastSend = 0L
    fun focus(x: Float, end: Boolean) {
        if (focusTo != null) { scope.launch { focusTo.invoke(b, x, { _: Throwable -> Unit }) }; return }
        fun send() = scope.launch { runCatching { b.camxOp(mapOf("focus" to "set", "v" to "%.3f".format(java.util.Locale.ROOT, x))) } }
        val now = System.currentTimeMillis()
        if (end) send() else if (!posBusy.get() && now - lastSend > 90) { lastSend = now; posBusy.set(true); send().invokeOnCompletion { posBusy.set(false) } }
    }
    /** Коли камера отримала це значення ISO; −1 — ще ні. */
    fun iso(v: Int): Long { val hex = "%02x%02x0000".format(v and 0xFF, v shr 8)
        return Regex("\"t\":(\\d+),\"cat\":1,\"param\":14,\"op\":0,\"hex\":\"$hex\"").find(get("/api/mocklog"))?.groupValues?.get(1)?.toLong() ?: -1 }
    fun waitFor(t0: Long, limit: Long, at: () -> Long): Long { while (System.currentTimeMillis() - t0 < limit) { val t = at(); if (t >= 0) return maxOf(0, t - t0); Thread.sleep(15) }; return limit }
    var bad = 0; var n = 1000
    fun run(name: String, fault: String, most: Long, link: Boolean) {
        get("/api/mockfault?delay=0&busy=0&drop=0&all=0&uloss=0&udmin=0&udmax=0&late=0&lost=0&latems=3000"); Thread.sleep(600)
        get("/api/mockfault?$fault"); Thread.sleep(if (link) 1500 else 3500)
        if (b.linkActive != link) { bad++; println("FAIL $name: канал Link ${if (link) "мовчить" else "живий"} — умови не ті"); return }
        val drags = (0 until 4).map { var t0 = 0L; repeat(60) { b.set(1, 14, (++n).toDouble()); t0 = System.currentTimeMillis(); Thread.sleep(50) }; val last = n; waitFor(t0 - 50, 15_000) { iso(last) }.also { Thread.sleep(400) } }
        val taps = (0 until 12).map { b.set(1, 14, (++n).toDouble()); val t0 = System.currentTimeMillis(); val last = n; val d = waitFor(t0, 15_000) { iso(last) }; Thread.sleep(maxOf(100, 1200 - d)); d }
        val foc = (0 until 3).map { k -> var t0 = 0L; val to = 0.3f + 0.1f * k
            repeat(30) { i -> focus(to * (i + 1) / 30f, false); Thread.sleep(50) }; focus(to, true); t0 = System.currentTimeMillis()
            waitFor(t0, 15_000) { val p = Regex("\"pos\":([0-9.]+)").find(get("/api/mockcamx"))?.groupValues?.get(1)?.toFloat() ?: -1f; if (kotlin.math.abs(p - to) < 0.0015f) System.currentTimeMillis() else -1 }.also { Thread.sleep(300) } }
        val worst = maxOf(drags.max(), taps.max(), foc.max()); if (worst > most) bad++
        println("${if (worst > most) "FAIL" else "ok  "} %-46s повзунок %s · натискання серед. %d, найдовше %d · фокус %s мс (межа %d)".format(name, drags.joinToString("/"), taps.sorted()[6], taps.max(), foc.joinToString("/"), most))
    }
    val quick = System.getProperty("bmpcc.quick") != null
    run("добрий зв’язок", "late=0", 400, true)
    run("Link: 150–300 мс в один бік, втрат 20 %", "udmin=150&udmax=300&uloss=0.2&delay=300&all=1", 2500, true)
    if (!quick) run("Link: 300–600 мс в один бік, втрат 35 %", "udmin=300&udmax=600&uloss=0.35&delay=600&all=1", 5000, true)
    run("без Link: відповідь за 0,2 с", "uloss=1&delay=200&all=1", 900, false)
    run("без Link: 40 % відповідей спізнюються на 3 с", "uloss=1&late=0.4", 2600, false)
    if (!quick) run("без Link: 25 % відповідей губиться", "uloss=1&lost=0.25", 2600, false)
    println(if (bad == 0) "усе вчасно" else "погано: $bad"); exitProcess(if (bad == 0) 0 else 1)
}
