package ua.bmpcc.control.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.Discovery
import ua.bmpcc.control.core.Json
import ua.bmpcc.control.core.Link
import ua.bmpcc.control.core.Nums
import ua.bmpcc.control.core.Prefs
import ua.bmpcc.control.core.arr
import ua.bmpcc.control.core.decodeValues
import ua.bmpcc.control.core.hexBytes
import ua.bmpcc.control.core.obj
import ua.bmpcc.control.core.str
import ua.bmpcc.control.ui.AppState
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlin.system.exitProcess

// Перезапуски моста й камери (29.12.2026, «камера не на зв’язку»): міст після кожного старту рахував сесії й зміни спочатку, і програма
// вважала його свіжі відповіді запізнілими — екран застигав на «підключається…», поки лічильник не дожене старого. Тут програма переживає
// перезапуски в різну мить, вимкнення камери, оновлення моста іншою програмою й пакети не по черзі. Проти імітатора моста:
//   ./gradlew bootSim -Phost=127.0.0.1:8830 [-Pway=link|http] [-Pfw=old|new] [-Pseed=1] [-Ppart=1…5]     old — прошивка моста до 2.2.15
private var checks = 0; private val bad = ArrayList<String>()
private fun check(name: String, ok: Boolean, detail: String = "") {
    checks++; val t = (if (ok) "  ok   " else "  FAIL ") + name + (if (detail.isNotEmpty()) "   [$detail]" else ""); if (!ok) bad += t; println(t)
}

fun main(args: Array<String>) {
    System.setProperty("java.awt.headless", "true")
    val host = args.getOrElse(0) { "127.0.0.1:8830" }; val http = args.getOrElse(1) { "link" } == "http"; val new = args.getOrElse(2) { "old" } == "new"
    val rnd = Random(args.getOrElse(3) { "1" }.toInt())
    Link.port = if (http) 9 else host.substringAfter(':').toInt(); Discovery.usual = emptyList(); Discovery.multicastGuard = { emptyList() }
    val prefs = object : Prefs { val m = ConcurrentHashMap<String, String>(); override fun get(key: String) = m[key]; override fun set(key: String, value: String) { m[key] = value } }
    prefs.set("lang", "uk")
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main); val b = Bridge(scope, prefs)
    fun get(p: String) = URL("http://$host$p").readText()
    fun until(ms: Long, f: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (f()) return true; Thread.sleep(25) }; return f() }
    b.connect(host); b.start(); val st = AppState(b, prefs, scope, true)
    scope.launch { while (true) { st.update.refresh(); delay(4000) } }

    /** Чого бракує програмі проти того, що є насправді: null — усе збігається. */
    fun wrong(): String? {
        val t = Json.parse(get("/api/mockseq")).obj()
        if (!b.online) return "немає зв’язку"
        if (b.info.ble != t.str("ble")) return "камера: міст каже «${t.str("ble")}», програма — «${b.info.ble}»"
        for (i in t["items"].arr()) { val a = i.arr(); val k = "${(a[0] as Double).toInt()}.${(a[1] as Double).toInt()}"
            val d = b.decoded[k] ?: return "немає значення $k"
            val v = decodeValues(d.type, hexBytes(a[2] as String))
            if (d.vals != v) return "$k: у камері ${(v as? Nums)?.v ?: v}, у програмі ${(d.vals as? Nums)?.v ?: d.vals}" }
        return null
    }
    var turn = 0
    /** Перезапуск і скільки після того, як усе насправді готове, програма цього ще не знає. */
    fun boot(name: String, down: Int, cam: Int, say: Int, extra: String = "", limit: Int = 3500) {
        val t0 = System.currentTimeMillis()
        get("/api/mockboot?down=$down&cam=$cam&say=$say&new=${if (new) 1 else 0}$extra")
        val ready = maxOf(down, cam + say + 700)
        Thread.sleep((ready - (System.currentTimeMillis() - t0)).coerceAtLeast(0))
        var w: String? = ""; val ok = until(limit.toLong()) { w = wrong(); w == null }; val late = System.currentTimeMillis() - t0 - ready
        check("$name (Wi-Fi за $down мс, камера за $cam + $say)", ok, if (ok) "ще за $late мс" else "за $limit мс не помітила: $w")
        // застигла програма показує старе — і воно може випадково збігатися: змінюємо щось на самій камері, вимикаємо й вмикаємо її
        if (ok) { val iso = listOf("90010000", "20030000", "40060000", "800c0000")[turn++ % 4]; get("/api/mockset?k=1.14&hex=$iso"); val live = until(2000) { wrong() == null }
            check("   і далі стан живий", live, wrong() ?: "") }
        if (!ok) { val more = until(6000) { wrong() == null }; println("         " + if (more) "помітила пізніше" else "і за 6 с більше теж: ${wrong()}"); get("/api/mockboot?down=3500&cam=5000&say=600&new=0"); Thread.sleep(6500); until(6000) { wrong() == null } }
    }
    println("— ${if (http) "HTTP" else "Link"}, прошивка моста ${if (new) "нова" else "до 2.2.15"}")
    check("імітатор на зв’язку, камера «під’єднана»", until(10000) { b.online && b.info.ble == "connected" && wrong() == null }, wrong() ?: "")
    get("/api/mockfault?tick=1000")

    val part = System.getProperty("bmpcc.part") ?: "12345"
    if ('1' in part) {
    get("/api/mockseq?v=4600"); Thread.sleep(2000)
    boot("камера під’єдналася раніше за Wi-Fi", 5000, 1000, 1500)
    get("/api/mockseq?v=4600"); Thread.sleep(2500)
    boot("програма застала «підключається»", 5200, 3000, 3500)
    get("/api/mockseq?v=4600"); Thread.sleep(2000)
    boot("програма застала кінець «підключається»", 6000, 3000, 3500)
    get("/api/mockseq?v=9000"); Thread.sleep(1500); get("/api/mockcam?on=0")
    check("камеру вимкнули — видно", until(4000) { b.info.ble == "scanning" }, b.info.ble)
    boot("камеру й міст увімкнули знову", 4000, 500, 800)
    }
    if ('2' in part) {
    get("/api/mockseq?v=4600"); Thread.sleep(1500)
    boot("поки міст мовчав, у камері змінили ISO", 4500, 1200, 900, "&set=1.14:20030000")
    get("/api/mockseq?v=4600"); Thread.sleep(1500)
    boot("короткий перезапуск", 900, 100, 200)
    get("/api/mockseq?v=60"); Thread.sleep(1500)
    boot("лічильник моста вже більший за старий", 4000, 300, 400, "&set=1.14:40060000")
    }
    if ('3' in part) {
    // камера вимкнулась і ввімкнулась, міст працював
    get("/api/mockcam?on=0"); check("камеру вимкнули — видно", until(4000) { b.info.ble == "scanning" }, b.info.ble)
    get("/api/mockcam?on=1"); Thread.sleep(2600); check("камера повернулась — видно", until(3000) { wrong() == null }, wrong() ?: "")
    // міст оновила інша програма: що в ньому тепер, програма має спитати сама
    get("/api/mockboot?v=&down=3000&cam=500&say=500&new=0"); until(9000) { st.update.none }
    check("прошивка моста до 2.2.13 — видно", st.update.none && st.update.bridgeOld, "none=${st.update.none}")
    get("/api/mockboot?v=9.9.9&down=3500&cam=1000&say=800&new=${if (new) 1 else 0}")
    check("міст оновила інша програма — старої версії вже не показуємо", until(14000) { st.update.bridge?.version == "9.9.9" && !st.update.none && !st.update.bridgeOld }, "${st.update.bridge?.version} none=${st.update.none} old=${st.update.bridgeOld}")
    Thread.sleep(1500); check("і камера на місці", until(4000) { wrong() == null }, wrong() ?: "")
    }
    // випадкова мить
    if ('4' in part) for (i in 1..(System.getProperty("bmpcc.many") ?: "6").toInt()) {
        get("/api/mockseq?v=${rnd.nextInt(30, 30000)}"); Thread.sleep(rnd.nextLong(700, 2500))
        boot("навмання $i", rnd.nextInt(800, 6000), rnd.nextInt(200, 6500), rnd.nextInt(200, 3000))
    }
    if ('5' in part) {
    // поганий канал: пакети губляться й приходять не по черзі — це не перезапуск
    get("/api/mockfault?uloss=0.17&uswap=0.3&tick=150"); var off = 0; var wob = 0; val end = System.currentTimeMillis() + 15000
    while (System.currentTimeMillis() < end) { if (!b.online) off++; if (b.info.ble != "connected") wob++; Thread.sleep(20) }
    check("пакети губляться й міняються місцями — зв’язок рівний", off == 0 && wob == 0, "без зв’язку $off, без камери $wob")
    boot("перезапуск на поганому каналі", 4000, 1500, 1200, limit = 6000)
    }
    println("\nперевірок: $checks, помилок: ${bad.size}"); bad.forEach { println(it) }
    exitProcess(if (bad.isEmpty()) 0 else 1)
}
