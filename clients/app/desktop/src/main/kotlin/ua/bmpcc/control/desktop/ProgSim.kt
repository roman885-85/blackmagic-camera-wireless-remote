// Програми голови на поганому зв’язку з мостом (імітатор моста, нічого справжнього не чіпає):
//   ./gradlew progSim -Phost=127.0.0.1:8805 [-Ponly=коло]
// Людина веде голову пультом, записує точки кнопкою «Точка тут» одразу, як відпустила ручку, і тут же натискає «Пуск». Кожна точка мусить
// записатися рівно раз, програма — рушити й дійти до останньої точки, хоч би як спізнювалися чи губилися відповіді. «Коло» — програма з
// повтором на прошивці 2.2.8, яка обриває довгі переїзди (cut=1): вона мусить ходити й після п’ятого кола.
package ua.bmpcc.control.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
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
import kotlin.math.hypot
import kotlin.system.exitProcess

private class ProgPrefs : Prefs {
    private val m = HashMap<String, String>()
    override fun get(key: String) = m[key]
    override fun set(key: String, value: String) { m[key] = value }
}

fun main(args: Array<String>) {
    val host = args.firstOrNull() ?: "127.0.0.1:8805"
    require(host.startsWith("127.0.0.1:")) { "лише імітатор на цьому комп’ютері" }
    val only = System.getProperty("bmpcc.only").orEmpty()
    fun get(path: String): String { repeat(40) { try { return URL("http://$host$path").readText() } catch (e: Exception) { Thread.sleep(50) } }; return "" }
    if (!get("/api/mocklog").trim().startsWith("[")) { println("за адресою $host не імітатор моста"); exitProcess(2) }
    System.setProperty("java.awt.headless", "true")
    Link.port = host.substringAfter(':').toInt(); Discovery.usual = emptyList(); Discovery.multicastGuard = { emptyList() }
    HeadPics.dir = File(System.getProperty("java.io.tmpdir"), "prog-sim-${ProcessHandle.current().pid()}")
    val ui = Executors.newSingleThreadExecutor { Thread(it, "ui").apply { isDaemon = true } }.asCoroutineDispatcher()
    val scope = CoroutineScope(SupervisorJob() + ui)
    val prefs = ProgPrefs().also { it.set("ptzSpeed", "60") }
    val b = Bridge(scope, prefs); b.connect(host); b.start()
    val st = AppState(b, prefs, scope, true); val said = ArrayList<String>(); st.head.say = { synchronized(said) { said += it } }
    var w = 0; while (w++ < 100 && !(b.online && b.info.ble == "connected")) Thread.sleep(100)
    fun <T> onUi(f: () -> T): T = runBlocking { withContext(ui) { f() } }
    /** Де голова насправді (модель), номер банку, що йде, і скільки точок у банку 9 — напряму в імітатора, без перешкод. */
    fun truth(): Pair<Double, Double> { val p = Regex("-?[0-9.]+").findAll(get("/api/mocktrue")).map { it.value.toDouble() }.toList(); return p[0] to p[1] }
    fun runs(): Int = Regex("\"bank\":(-?\\d+)").find(get("/api/mockprog"))?.groupValues?.get(1)?.toInt() ?: -9
    /** Скільки разів міст уже пускав програму (коротку легко проґавити: голова вже на місці). */
    fun began(): Int = Regex("\"runs\":(\\d+)").find(get("/api/mockprog"))?.groupValues?.get(1)?.toInt() ?: -9
    /** Людина тисне, коли бачить, що голова стала. */
    fun rest() { val t = System.currentTimeMillis(); var was = truth(); var n = 0; while (n < 6 && System.currentTimeMillis() - t < 9000) { Thread.sleep(100); val p = truth(); n = if (hypot(p.first - was.first, p.second - was.second) < 0.01) n + 1 else 0; was = p } }
    fun kept(): Int = Regex("\"n\":(\\d+)").find(get("/api/mockprog"))?.groupValues?.get(1)?.toInt() ?: -9
    var bad = 0; var good = 0
    fun check(ok: Boolean, what: String, note: String) { if (ok) good++ else bad++; println("${if (ok) "  ok  " else "  FAIL"} $what — $note") }
    fun calm() { get("/api/mockfault?delay=0&busy=0&drop=0&all=0&uloss=0&udmin=0&udmax=0&late=0&lost=0&latems=3000&cut=0&road=0"); Thread.sleep(500) }
    fun stick(pan: Float, tilt: Float, ms: Long) { onUi { st.head.x = pan; st.head.y = tilt; st.head.begin() }; Thread.sleep(ms); onUi { st.head.release() } }

    fun record(name: String, fault: String, link: Boolean) {
        if (only.isNotEmpty() && only !in name) return
        println(name); calm()
        onUi { st.head.stop(); st.head.selectBank(9) }; Thread.sleep(600); onUi { st.head.clearBank() }; get("/api/ptz/loop?on=0"); Thread.sleep(700)
        get("/api/mockfault?$fault"); Thread.sleep(if (link) 1200 else 3500)
        if (b.linkActive != link) { check(false, "умови", "канал Link ${if (link) "мовчить" else "живий"}"); return }
        repeat(3) { k ->
            synchronized(said) { said.clear() }
            var n0 = kept()
            onUi { st.head.addHere() }; val t0 = System.currentTimeMillis(); while (kept() != n0 + 1 && System.currentTimeMillis() - t0 < 14_000) Thread.sleep(40); val first = System.currentTimeMillis() - t0
            val a = truth()
            stick(if (k % 2 == 0) 0.7f else -0.7f, 0.3f, 1400); if ("road" in fault) { Thread.sleep(1500); rest() } else Thread.sleep(500)
            n0 = kept()
            onUi { st.head.addHere() }; Thread.sleep(150); val z = truth()
            val t1 = System.currentTimeMillis(); while (kept() != n0 + 1 && System.currentTimeMillis() - t1 < 14_000) Thread.sleep(40); val second = System.currentTimeMillis() - t1
            stick(-0.5f, 0f, 500)                                      // ручку відпустили — і одразу «Пуск»
            onUi { st.head.run() }; val t2 = System.currentTimeMillis(); while (runs() != 9 && System.currentTimeMillis() - t2 < 14_000) Thread.sleep(30); val began = System.currentTimeMillis() - t2
            var nearA = 99.0; var stopped = 0; val t3 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t3 < 40_000 && stopped < 12) { val p = truth(); nearA = minOf(nearA, hypot(p.first - a.first, p.second - a.second)); stopped = if (runs() < 0) stopped + 1 else 0; Thread.sleep(100) }
            val e = truth(); val off = hypot(e.first - z.first, e.second - z.second); val pts = kept()
            check(pts == 2 && nearA < 1.2 && off < 1.2 && first < 6000 && second < 6000 && began < 6000, "запис і пуск ${k + 1}",
                "точок $pts, записано за $first і $second мс, пуск за $began мс, від початку %.2f°, від кінця %.2f°%s".format(nearA, off, synchronized(said) { if (said.isEmpty()) "" else " · " + said.joinToString(" · ") }))
            onUi { st.head.clearBank() }; Thread.sleep(900); val t4 = System.currentTimeMillis(); while (kept() != 0 && System.currentTimeMillis() - t4 < 14_000) Thread.sleep(50)
        }
    }
    record("добрий зв’язок", "late=0", true)
    record("Link: 100–300 мс в один бік, втрат 20 %; HTTP: +0,3 с", "udmin=100&udmax=300&uloss=0.2&delay=300", true)
    record("Link добрий, 40 % відповідей HTTP спізнюються на 3 с", "late=0.4", true)
    record("без Link, 35 % відповідей спізнюються на 3 с", "uloss=1&late=0.35", false)
    record("без Link, 20 % відповідей губиться", "uloss=1&lost=0.2", false)
    record("далекий міст: дорога 0,6 с в один бік, інколи ще +1 с", "road=600&udmin=400&udmax=700&uloss=0.25", true)
    record("далекий міст без Link", "road=600&uloss=1", false)

    /** Точки банку 9 так, як їх зберіг міст. */
    fun saved(): List<Pair<Double, Double>> = Regex("\\[(-?[0-9.]+),(-?[0-9.]+),").findAll(get("/api/ptz/bank?bank=9").substringAfter("\"points\":")).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList()
    fun spot(): Pair<Double, Double> = Regex("\"pos\":\\[(-?[0-9.]+),(-?[0-9.]+)\\]").find(get("/api/ptz"))!!.groupValues.let { it[1].toDouble() to it[2].toDouble() }
    fun far(a: Pair<Double, Double>, c: Pair<Double, Double>) = hypot(a.first - c.first, a.second - c.second)

    if (only.isEmpty() || only in "одразу далі") {
        println("одразу далі: точку записали й тут-таки повели ручку, а зв’язок гальмує"); calm()
        val few = System.getProperty("bmpcc.faults")?.split("|")                 // лише ці перешкоди й лише «дві точки» — щоб швидко набрати статистику
        for ((k, fault) in (few ?: listOf("uloss=1&late=0.6", "uloss=1&lost=0.4", "uloss=1&late=0.6", "uloss=1&lost=0.4", "delay=700&uloss=1", "late=0.7")).withIndex()) {
            onUi { st.head.stop(); st.head.selectBank(9) }; Thread.sleep(700); onUi { st.head.clearBank() }; Thread.sleep(900); onUi { st.head.loadBank() }; Thread.sleep(1500)
            // дві точки: кожну натиснули на місці — й за мить поїхали. Де голова була (за рахунком моста) — питаємо до перешкод і після них
            val a = spot(); get("/api/mockfault?$fault"); Thread.sleep(if ("uloss" in fault) 3500 else 800)
            val ta = truth(); onUi { st.head.addHere() }; Thread.sleep(80); stick(if (k % 2 == 0) 0.8f else -0.8f, 0.3f, 1000); Thread.sleep(if ("delay" in fault) 2200 else 500)       // запит у дорозі 0,7 с — голова спиняється пізніше
            val tb = truth(); val press = System.currentTimeMillis(); onUi { st.head.addHere() }; Thread.sleep(80); stick(if (k % 2 == 0) -0.6f else 0.6f, -0.2f, 900); Thread.sleep(400)
            val t = System.currentTimeMillis(); while (kept() != 2 && System.currentTimeMillis() - t < 20_000) Thread.sleep(50); Thread.sleep(2500)
            get("/api/mockfault?delay=0&late=0&lost=0"); Thread.sleep(3500); val two = saved()
            val b1 = a.first + tb.first - ta.first to a.second + tb.second - ta.second
            check(two.size == 2 && far(two[0], a) < 0.8 && far(two[1], b1) < 1.2, "дві точки ${k + 1} ($fault)", "точок ${two.size}" + if (two.size == 2) ", похибка %.2f° і %.2f° (між точками %.1f°)".format(far(two[0], a), far(two[1], b1), far(a, b1)) else "")
            if (few != null) { println("       натиснуто $press"); calm(); continue }
            if (two.size != 2) { calm(); continue }
            // «записати сюди»: другу точку переставили — і знову одразу поїхали
            calm(); Thread.sleep(1500); val c = spot(); get("/api/mockfault?$fault"); Thread.sleep(if ("uloss" in fault) 3500 else 800)
            onUi { st.head.setHere(1) }; Thread.sleep(80); stick(if (k % 2 == 0) 0.7f else -0.7f, 0.2f, 900)
            val t5 = System.currentTimeMillis(); Thread.sleep(6500); get("/api/mockfault?delay=0&late=0&lost=0"); Thread.sleep(3500); val now = saved()
            check(now.size == 2 && far(now[1], c) < 0.8, "переставити ${k + 1}", if (now.size == 2) "похибка %.2f° (голова тепер за %.1f°)".format(far(now[1], c), far(spot(), c)) else "точок ${now.size}")
            calm()
        }
        onUi { st.head.clearBank() }; Thread.sleep(700)
    }
    if (only.isEmpty() || only in "стоп у дорозі") {
        println("стоп у дорозі: «Пуск» — і тут-таки «Стоп» чи ручка, а запит іще йде до моста"); calm()
        onUi { st.head.stop(); st.head.selectBank(9) }; Thread.sleep(600); onUi { st.head.clearBank() }; get("/api/ptz/loop?on=0"); Thread.sleep(900)
        val (p0, q0) = spot()
        for ((i, q) in listOf(p0 to q0, p0 + 24 to q0 + 2).withIndex()) { get("/api/ptz/point?bank=9&op=add&pan=${q.first}&tilt=${q.second}"); get("/api/ptz/point?bank=9&op=set&i=$i&speed=40&accel=0.8&smooth=60&hold=0.5") }
        onUi { st.head.loadBank() }; Thread.sleep(800)
        /** Скільки з півтори секунди (від третьої після [t]) програма йшла. */
        fun going(t: Long): Int { while (System.currentTimeMillis() - t < 4000) Thread.sleep(50); var n = 0; repeat(15) { if (runs() >= 0) n++; Thread.sleep(100) }; return n }
        for ((fault, link) in listOf("late=0" to true, "delay=700" to true, "late=0.7" to true, "delay=700&uloss=1" to false, "uloss=1&late=0.6" to false, "uloss=1&lost=0.4" to false)) {
            for (gap in longArrayOf(60, 350, 900)) {
                calm(); Thread.sleep(3200); get("/api/mockfault?$fault"); Thread.sleep(if (link) 300 else 3500)      // остання команда ручки давно дійшла — «Пуск» іде сам
                onUi { st.head.run() }; Thread.sleep(gap); onUi { st.head.stop() }; val n = going(System.currentTimeMillis())
                check(n == 0, "«Пуск», за $gap мс «Стоп» ($fault)", if (n == 0) "стоїть" else "програма йшла $n з 15"); onUi { st.head.stop() }
            }
            calm(); Thread.sleep(3200); get("/api/mockfault?$fault"); Thread.sleep(if (link) 300 else 3500)
            onUi { st.head.run() }; Thread.sleep(150); stick(0.5f, 0f, 200); val n = going(System.currentTimeMillis())
            check(n == 0, "«Пуск», за мить торкнули ручку ($fault)", if (n == 0) "стоїть" else "програма йшла $n з 15"); onUi { st.head.stop() }
            calm(); Thread.sleep(3200); get("/api/mockfault?$fault"); Thread.sleep(if (link) 300 else 3500)
            onUi { st.head.run() }; Thread.sleep(200); onUi { st.head.stop() }; Thread.sleep(250); onUi { st.head.run() }; val t = System.currentTimeMillis()
            var since = -1L; while (System.currentTimeMillis() - t < 9000) { val now = System.currentTimeMillis(); if (runs() != 9) since = -1L else if (since < 0) since = now; if (since > 0 && now - since > 2500) break; Thread.sleep(50) }
            check(since > 0 && since - t < 5000, "«Пуск», «Стоп» і знову «Пуск» ($fault)", if (since > 0) "за ${since - t} мс пішла й не спиняється" else "не йде"); onUi { st.head.stop() }; Thread.sleep(900)
        }
        calm(); onUi { st.head.stop() }; Thread.sleep(600); onUi { st.head.clearBank() }; Thread.sleep(700)
    }
    if (only.isEmpty() || only in "давня відповідь") {
        println("давня відповідь: стан голови, який спитали до руху, приходить після нього — і одразу «Точка тут»")
        for (k in 1..4) {
            calm(); onUi { st.head.stop(); st.head.selectBank(9) }; Thread.sleep(600); onUi { st.head.clearBank() }; Thread.sleep(900); runBlocking { withContext(ui) { runCatching { st.head.poll() } } }
            get("/api/mockfault?late=1&latems=1230"); onUi { st.head.addHere() }; val t0 = System.currentTimeMillis(); while (kept() != 1 && System.currentTimeMillis() - t0 < 6000) Thread.sleep(15)
            val t = System.currentTimeMillis(); val s0 = truth(); fun until(ms: Long) = Thread.sleep(maxOf(0, ms - (System.currentTimeMillis() - t)))
            get("/api/mockfault?late=1&latems=830"); onUi { scope.launch { runCatching { st.head.poll() } } }; Thread.sleep(40); get("/api/mockfault?late=0&latems=3000")
            stick(if (k % 2 == 0) -0.9f else 0.9f, 0.2f, 560); until(900); onUi { st.head.addHere() }; val z = truth(); val t1 = System.currentTimeMillis()
            Thread.sleep(60); onUi { scope.launch { runCatching { st.head.poll() } } }                   // свіжа відповідь — поки дія ще стоїть у черзі за першою
            while (kept() != 2 && System.currentTimeMillis() - t1 < 8000) Thread.sleep(20); Thread.sleep(300)
            val p = Regex("\\[(-?[0-9.]+),(-?[0-9.]+),").findAll(get("/api/ptz/bank?bank=9")).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList()
            val pos = Regex("\"pos\":\\[(-?[0-9.]+),(-?[0-9.]+)").find(get("/api/ptz"))?.groupValues?.drop(1)?.map { it.toDouble() } ?: listOf(99.0, 99.0); val now = truth()
            // голова відтоді стоїть: записана точка має бути там само, де її лічба зараз
            val off = p.getOrNull(1)?.let { hypot(it.first - pos[0], it.second - pos[1]) } ?: 99.0; val went = hypot(z.first - s0.first, z.second - s0.second)
            check(p.size == 2 && off < 0.5 && hypot(now.first - z.first, now.second - z.second) < 0.5, "точка після давньої відповіді $k", "точок ${p.size}, голова проїхала %.1f°, друга точка від голови на %.2f°".format(went, off))
        }
        calm(); onUi { st.head.stop() }; Thread.sleep(600); onUi { st.head.clearBank() }; Thread.sleep(700)
    }
    if (only.isEmpty() || only in "глухий канал") {
        println("глухий канал: BMPCC Link що 1,5 с мовчить 0,6 с, і «Стоп» програмі припадає саме на тишу"); calm()
        onUi { st.head.stop(); st.head.selectBank(9) }; Thread.sleep(600); onUi { st.head.clearBank() }; get("/api/ptz/loop?on=0"); Thread.sleep(900)
        val (p0, q0) = spot()
        for ((i, q) in listOf(p0 to q0, p0 + 24 to q0 + 2).withIndex()) { get("/api/ptz/point?bank=9&op=add&pan=${q.first}&tilt=${q.second}"); get("/api/ptz/point?bank=9&op=set&i=$i&speed=40&accel=0.8&smooth=60&hold=0.5") }
        onUi { st.head.loadBank() }; Thread.sleep(800)
        for (k in 1..4) {
            calm(); Thread.sleep(3200); onUi { st.head.run() }; val t0 = System.currentTimeMillis(); while (runs() != 9 && System.currentTimeMillis() - t0 < 6000) Thread.sleep(40)
            Thread.sleep(1500); get("/api/mockfault?umute=600&uevery=1500&uback=1"); Thread.sleep(1700); while (System.currentTimeMillis() % 1500 !in 5L..40L) Thread.sleep(4)
            val t = System.currentTimeMillis(); val was = runs(); onUi { st.head.stop() }; var z = -1L; while (System.currentTimeMillis() - t < 7000) { if (runs() < 0) { z = System.currentTimeMillis() - t; break }; Thread.sleep(30) }
            check(was == 9 && z in 0..1500, "«Стоп» програмі в тиші каналу $k", if (was != 9) "програма не йшла" else if (z >= 0) "стала через $z мс" else "за 7 с не стала")
        }
        calm(); onUi { st.head.stop() }; Thread.sleep(600); onUi { st.head.clearBank() }; Thread.sleep(700)
    }
    if (only.isEmpty() || only in "черга дій") {
        println("черга дій: зберігають один пресет, викликають інший, а відповіді моста не доходять"); calm()
        onUi { st.head.stop(); st.head.selectBank(9) }; Thread.sleep(600); onUi { st.head.clearBank() }; get("/api/ptz/loop?on=0"); Thread.sleep(900)
        val (p0, q0) = spot(); get("/api/ptz/point?bank=9&op=add&pan=${p0 + 9}&tilt=$q0"); get("/api/ptz/point?bank=8&op=clear"); onUi { st.head.loadBank() }; Thread.sleep(800)
        for ((fault, most) in listOf("late=0" to 700, "road=600&udmin=400&udmax=700&uloss=0.25" to 5000, "road=900&udmin=600&udmax=1100&uloss=0.35" to 8000)) {
            calm(); Thread.sleep(3500); synchronized(said) { said.clear() }
            get("/api/mockfault?$fault"); Thread.sleep(6000)                                                // за цей час програма вже бачить, який зв’язок
            var n0 = began(); onUi { st.head.runBank(9) }; val t = System.currentTimeMillis(); while (began() == n0 && System.currentTimeMillis() - t < 25_000) Thread.sleep(30); val took = System.currentTimeMillis() - t
            check(took < most, "викликати пресет ($fault)", "рушила за $took мс" + synchronized(said) { if (said.isEmpty()) "" else " · " + said.joinToString(" / ") })
            calm(); onUi { st.head.stop() }; Thread.sleep(3500)
            // відповіді не доходять зовсім — зберігають пресет 9; за секунду викликають пресет 10, і зв’язок вертається
            get("/api/mockfault?$fault&lost=1&latems=20000"); Thread.sleep(300)
            val save = onUi { st.head.storePlace(8, false) }; Thread.sleep(1000)
            n0 = began(); onUi { st.head.runBank(9) }; Thread.sleep(1500); get("/api/mockfault?lost=0"); val t1 = System.currentTimeMillis(); while (began() == n0 && System.currentTimeMillis() - t1 < 25_000) Thread.sleep(30); val after = System.currentTimeMillis() - t1
            check(after < most, "викликати інший, поки перший ще зберігається ($fault)", "рушила за $after мс, відколи зв’язок вернувся"); runBlocking { kotlinx.coroutines.withTimeoutOrNull(25_000) { save.await() } }
            Thread.sleep(3000); val n = Regex("\"n\":(\\d+)").find(get("/api/mockprog?bank=8"))!!.groupValues[1].toInt(); check(n == 1, "   а перший збережено", "точок $n")
            calm(); onUi { st.head.stop() }; Thread.sleep(500); get("/api/ptz/point?bank=8&op=clear")
        }
        onUi { st.head.clearBank() }; Thread.sleep(700)
    }
    if (only.isEmpty() || only in "видалити й повернути") {
        println("видалити й повернути: програма зникає цілком — і цілком повертається"); calm()
        onUi { st.head.stop(); st.head.selectBank(9) }; Thread.sleep(600); get("/api/ptz/loop?on=0")
        fun all(bank: Int) = Regex("\\[(-?[0-9.]+(?:,-?[0-9.]+){5,})\\]").findAll(get("/api/ptz/bank?bank=$bank").substringAfter("\"points\":")).map { m -> m.groupValues[1].split(',').map(String::toDouble) }.toList()
        fun count(bank: Int) = Regex("\"n\":(\\d+)").find(get("/api/mockprog?bank=$bank"))!!.groupValues[1].toInt()
        fun until(ms: Long, ok: () -> Boolean): Long { val t = System.currentTimeMillis(); while (!ok() && System.currentTimeMillis() - t < ms) Thread.sleep(40); return System.currentTimeMillis() - t }
        fun words() = synchronized(said) { said.joinToString(" · ").also { said.clear() } }
        val (p0, q0) = spot()
        /** Програма з [k] точок з різними параметрами — записана з іншого пристрою — і знімки до них. */
        fun fill(bank: Int, k: Int = 3) {
            get("/api/ptz/point?bank=$bank&op=clear")
            for (i in 0 until k) get("/api/ptz/point?bank=$bank&op=add&pan=${"%.2f".format(java.util.Locale.ROOT, p0 + 14 * i)}&tilt=${"%.2f".format(java.util.Locale.ROOT, q0 - 1.5 * i)}&speed=${40 + 10 * i}&accel=${0.5 + 0.5 * i}&smooth=${30 + 20 * i}&hold=${1.5 * i}&time=${if (i == 1) 4.5 else 0.0}")
            HeadPics.save(bank, all(bank).mapIndexed { i, q -> ua.bmpcc.control.ui.HeadPic(q[0].toFloat(), q[1].toFloat(), 36f, ua.bmpcc.control.core.EyeShot(256, 128, 1920, 1080, ByteArray(256 * 128 * 3) { j -> (j * 7 + i * 31 + j / 256 * 13).toByte() }), 0L, true) })
        }
        fun open() { onUi { st.head.loadBank() }; Thread.sleep(700) }
        for (fault in listOf("late=0", "late=0.4", "uloss=1&lost=0.2", "road=600&udmin=400&udmax=700&uloss=0.25")) {
            calm(); fill(9); open(); val was = all(9); words(); get("/api/mockfault?$fault"); Thread.sleep(if ("uloss=1" in fault) 3500 else 800)
            onUi { st.head.wipeBank(9) }; var t = until(20_000) { count(9) == 0 && st.head.lost != null }; val gone = st.head.lost
            check(count(9) == 0 && gone?.points?.size == 3 && !gone.over && gone.pics.size == 3 && HeadPics.load(9).isEmpty(), "видалено ($fault)", "за $t мс, у мосту ${count(9)}, можна повернути ${gone?.points?.size} точок і ${gone?.pics?.size} знімків · ${words()}")
            onUi { st.head.restore() }; t = until(40_000) { st.head.lost == null && count(9) == 3 }; val back = all(9)
            check(was.size == 3 && back == was && st.head.lost == null && HeadPics.load(9).size == 3, "  повернуто те саме", "за $t мс · ${words()}" + if (back == was) "" else " · було $was, стало $back")
            calm(); val shown = until(6000) { st.head.program.size == 3 }; check(st.head.program.size == 3 && st.head.program[1].time == 4.5f, "  і на екрані", "за $shown мс, точок ${st.head.program.size}")
        }
        // саме ця програма їде: голова стає, програма зникає й сама не продовжується
        calm(); fill(9); open(); onUi { st.head.run() }; until(6000) { runs() == 9 }; Thread.sleep(1200); val moved = runs() == 9
        onUi { st.head.wipeBank(9) }; val halt = until(6000) { runs() < 0 }; Thread.sleep(700); val a = truth(); Thread.sleep(3500); val c = truth()
        check(moved && runs() < 0 && count(9) == 0 && hypot(a.first - c.first, a.second - c.second) < 0.05, "видалили ту, що їде: голова стала й стоїть", "рушила $moved, стала за $halt мс, за 3,5 с зсунулась на %.2f°, точок ${count(9)}".format(hypot(a.first - c.first, a.second - c.second)))
        onUi { st.head.restore() }; until(8000) { count(9) == 3 }; check(count(9) == 3 && runs() < 0, "  повернули — стоїть, не їде", "точок ${count(9)}, банк ${runs()}")
        // записали нове — повертати вже нічого
        onUi { st.head.wipeBank(9) }; until(8000) { count(9) == 0 && st.head.lost != null }; Thread.sleep(400); onUi { st.head.addHere() }; until(8000) { count(9) >= 1 }; Thread.sleep(300)
        check(st.head.lost == null, "у порожню записали нове — «Повернути» зникає", "точок ${count(9)}, повернути можна: ${st.head.lost?.points?.size}")
        // остання точка, прибрана хрестиком, — це вся програма
        fill(9, 1); open(); onUi { st.head.remove(0) }; until(8000) { count(9) == 0 && st.head.lost != null }; val one = st.head.lost?.points?.size
        onUi { st.head.restore() }; until(8000) { count(9) == 1 }; check(one == 1 && count(9) == 1, "останню точку прибрали хрестиком — теж вертається", "можна було повернути $one, тепер точок ${count(9)}")
        // пульт записав одне місце поверх програми з трьох точок
        fill(9); open(); val three = all(9); runBlocking { st.head.storePlace(9, false).await() }; val over = st.head.lost
        onUi { st.head.restore() }; until(8000) { count(9) == 3 && st.head.lost == null }; check(over?.over == true && over.points.size == 3 && all(9) == three, "пульт записав місце поверх програми — попередня вертається", "була ${over?.points?.size}, тепер ${count(9)}")
        // видалили не ту, що відкрита: відкрита ціла
        fill(8, 2); val two = all(8); onUi { st.head.wipeBank(8) }; until(8000) { count(8) == 0 && st.head.lost != null }; val kept9 = count(9); Thread.sleep(500)
        onUi { st.head.restore() }; until(8000) { count(8) == 2 && st.head.lost == null }; check(kept9 == 3 && st.head.program.size == 3 && all(8) == two && HeadPics.load(8).size == 2, "видалили й повернули іншу — відкрита ціла", "відкрита $kept9, інша ${count(8)}")
        get("/api/ptz/point?bank=8&op=clear"); HeadPics.save(8, emptyList()); onUi { st.head.clearBank() }; Thread.sleep(700)
    }
    if (only.isEmpty() || only in "коло") {
        println("коло: повтор на прошивці, що обриває довгі переїзди"); calm()
        onUi { st.head.stop(); st.head.selectBank(9) }; Thread.sleep(600); onUi { st.head.clearBank() }; Thread.sleep(700)
        val (p0, q0) = Regex("\"pos\":\\[(-?[0-9.]+),(-?[0-9.]+)\\]").find(get("/api/ptz"))!!.groupValues.let { it[1].toDouble() to it[2].toDouble() }
        val pts = listOf(p0 to q0, p0 + 22 to q0 + 2)
        for ((i, q) in pts.withIndex()) { get("/api/ptz/point?bank=9&op=add&pan=${q.first}&tilt=${q.second}"); get("/api/ptz/point?bank=9&op=set&i=$i&speed=70&accel=0.8&smooth=60&hold=0.5") }
        get("/api/ptz/loop?on=1"); onUi { st.head.loadBank() }; Thread.sleep(800); get("/api/mockhead?clear=1"); get("/api/mockfault?cut=1"); synchronized(said) { said.clear() }
        onUi { st.head.run() }
        var laps = 0; var at = 0; val t = System.currentTimeMillis(); var last = truth(); var dead = 0
        while (laps < 9 && System.currentTimeMillis() - t < 170_000 && dead < 40) {
            Thread.sleep(100); val pos = Regex("\"pos\":\\[(-?[0-9.]+),(-?[0-9.]+)\\]").find(get("/api/ptz"))!!.groupValues.let { it[1].toDouble() to it[2].toDouble() }
            val still = hypot(pos.first - last.first, pos.second - last.second) < 0.01; last = pos
            if (still && hypot(pos.first - pts[at].first, pos.second - pts[at].second) < 0.35) { at = 1 - at; if (at == 0) laps++ }
            dead = if (runs() < 0) dead + 1 else 0
        }
        val cuts = Regex("\"type\":\"cut\"").findAll(get("/api/mockhead")).count()
        check(laps >= 9 && cuts >= 6, "повтор не зупинився", "кіл $laps за ${(System.currentTimeMillis() - t) / 1000} с, обривів моста $cuts" + synchronized(said) { if (said.isEmpty()) "" else " · " + said.joinToString(" · ") })
        onUi { st.head.stop() }; Thread.sleep(3500); check(runs() < 0, "«Стоп» — кінець", "банк ${runs()}")
        get("/api/ptz/loop?on=0"); calm(); onUi { st.head.clearBank() }; Thread.sleep(600)
    }
    println(if (bad == 0) "усе добре: $good" else "добре $good, погано $bad"); exitProcess(if (bad == 0) 0 else 1)
}
