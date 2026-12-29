package ua.bmpcc.control.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import ua.bmpcc.control.core.BadImage
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.Images
import ua.bmpcc.control.core.Prefs
import ua.bmpcc.control.core.Target
import ua.bmpcc.control.core.compareVersions
import ua.bmpcc.control.core.sha256
import ua.bmpcc.control.ui.AppState
import java.io.File
import java.net.InetSocketAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.system.exitProcess

// Оновлення моста й блока FZ-1 та налаштування блока — увесь шлях програми проти імітаторів моста (clients/tools/mock-bridge.mjs;
// піднімає їх сам на 8871–8874, справжнього моста не торкається): ./gradlew updSim
//   • який файл що таке: міст, блок, чужий, обрізаний, пошкоджений, для іншої плати;
//   • ключ, запис, відкат, «міст не повернувся», стара прошивка моста, «оновити все» (спершу міст), повернення свого ключа;
//   • блок: стара прошивка (лише USB), завантажувач без програми, збої передачі;
//   • швидкість, плавність, режим: що показуємо, що й як часто шлемо, що лишилося в блоці; поява й зникнення блока;
//   • новини з мережі: нова версія, зіпсований файл, закрите сховище.
private val failures = AtomicInteger(); private val checks = AtomicInteger()
private val lines = CopyOnWriteArrayList<String>()
private fun check(part: String, name: String, ok: Boolean, detail: String = "") {
    checks.incrementAndGet(); if (!ok) failures.incrementAndGet()
    val t = (if (ok) "  ok   " else "  FAIL ") + part + ": " + name + (if (detail.isNotEmpty() && !ok) "   [$detail]" else "")
    lines += t; println(t)
}
private class UpdPrefs : Prefs {
    val m = ConcurrentHashMap<String, String>()
    override fun get(key: String) = m[key]
    override fun set(key: String, value: String) { m[key] = value }
}

/** Один клієнт зі своїм імітатором. */
private class Desk(val port: Int, val part: String) {
    val host = "127.0.0.1:$port"
    val prefs = UpdPrefs().also { it.set("lang", "uk") }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val b = Bridge(scope, prefs)
    lateinit var st: AppState
    val said = CopyOnWriteArrayList<String>()
    fun get(p: String): String = try { URL("http://$host$p").readText() } catch (e: Exception) { "" }
    fun ui(f: () -> Unit) = javax.swing.SwingUtilities.invokeAndWait(f)
    fun start(): Boolean {
        b.connect(host); b.start(); st = AppState(b, prefs, scope, true)
        scope.launch { st.fz.loop() }
        thread(isDaemon = true) { var last: Any? = null; while (true) { val t = st.toast; if (t !== last) { last = t; t?.let { said += it.first } }; Thread.sleep(20) } }
        return until(10000) { b.online }.also { check(part, "імітатор на зв’язку", it) }
    }
    fun until(ms: Long, f: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (f()) return true; Thread.sleep(50) }; return f() }
    fun version() = Regex("\"version\":\"([^\"]*)\"").find(get("/api/version"))?.groupValues?.get(1) ?: ""
    fun unitVer() = Regex("\"info\":\\{\"ver\":\"([^\"]*)\"").find(get("/api/mockfz"))?.groupValues?.get(1) ?: ""
    fun refresh() = ui { scope.launch { st.update.refresh(true) } }
    /** Дія й чекання, поки скінчиться. Повертає підсумок (текст, помилка). */
    fun act(limit: Long = 60000, f: () -> Unit): Pair<String, Boolean> { ui(f); until(3000) { st.update.busy }; until(limit) { !st.update.busy }; Thread.sleep(150); return st.update.result ?: ("—" to true) }
    fun s(k: String, vararg a: Any) = ua.bmpcc.control.ui.s(k, *a)
}

private fun files(fw: ByteArray, fz: ByteArray) {
    val p = "файли"
    fun read(d: ByteArray, n: String = "x"): String = try { Images.read(n, d).let { "${it.target.id} ${it.version}" } } catch (e: BadImage) { e.message ?: "?" }
    val fwVer = Images.bundled(Target.BRIDGE)!!.version; val fzVer = Images.bundled(Target.FZ)!!.version
    check(p, "образ моста впізнано, версія з мітки", read(fw) == "bridge $fwVer", read(fw))
    check(p, "образ блока впізнано", read(fz) == "fz1 $fzVer", read(fz))
    check(p, "порожній файл — не прошивка", read(ByteArray(0)) == "img_alien", read(ByteArray(0)))
    check(p, "текст (.hex) — не прошивка", read(":100000000C94".repeat(200).toByteArray()) == "img_alien")
    check(p, "обрізаний образ моста", read(fw.copyOf(fw.size - 5000)) in setOf("img_cut", "img_broken"), read(fw.copyOf(fw.size - 5000)))
    check(p, "пошкоджений образ моста", read(fw.copyOf().also { it[500_000] = (it[500_000] + 1).toByte() }) == "img_broken")
    check(p, "образ для іншого чипа", read(fw.copyOf().also { it[12] = 9 }) == "img_board", read(fw.copyOf().also { it[12] = 9 }))
    check(p, "обрізаний образ блока", read(fz.copyOf(fz.size - 100)) in setOf("img_cut", "img_broken"), read(fz.copyOf(fz.size - 100)))
    check(p, "пошкоджений образ блока", read(fz.copyOf().also { it[9000] = (it[9000] + 1).toByte() }) == "img_broken")
    check(p, "порівняння версій", compareVersions("2.2.9", "2.2.13") < 0 && compareVersions("3.0", "3.0.0") == 0 && compareVersions("10.0", "9.9.9") > 0)
}

private fun bridgePart(d: Desk) = with(d) {
    if (!start()) return
    get("/api/mockver?v=2.2.12&key=own-key-9"); get("/api/mockfz?on=1&ver=2.9.0")
    refresh()
    check(part, "видно, що міст старий, а блок — теж", until(6000) { st.update.bridgeOld && st.update.unitOld }, "${st.update.bridgeOld} ${st.update.unitOld} ${st.fz.version}")
    var r = act { st.update.all() }
    check(part, "без ключа — просить ключ, нічого не шле", r.second && r.first == s("upd_e_nokey") && st.update.askKey && version() == "2.2.12", r.first)
    ui { st.update.key = "wrong-key-1" }
    r = act { st.update.all() }
    check(part, "чужий ключ — міст не прийняв, нічого не змінилося", r.second && r.first == s("upd_e_key") && version() == "2.2.12", r.first)
    check(part, "чужого ключа не запам’ятали", prefs.get("bridgeKey") == null)
    ui { st.update.key = "own-key-9" }
    get("/api/mockver?rec=1")
    r = act { st.update.all() }
    check(part, "камера пише — оновлення не починається", r.second && r.first == s("upd_e_recording") && version() == "2.2.12", r.first)
    get("/api/mockver?rec=0")
    val t0 = System.currentTimeMillis(); val seen = CopyOnWriteArrayList<String>()
    val w = thread(isDaemon = true) { while (true) { st.update.stage?.let { g -> val t = "${g.target?.id} ${g.text}"; if (seen.lastOrNull() != t) seen += t }; Thread.sleep(15) } }
    r = act { st.update.all() }
    val nb = st.update.newBridge!!.version; val nf = st.update.newUnit!!.version
    check(part, "«Оновити все»: міст $nb і блок $nf", !r.second && version() == nb && unitVer() == nf, "${r.first} · міст ${version()} · блок ${unitVer()}")
    check(part, "спершу міст, потім блок", seen.indexOfFirst { it.startsWith("fz1") } > seen.indexOfLast { it.startsWith("bridge") }, seen.toString())
    println("       етапи за ${(System.currentTimeMillis() - t0) / 1000} с: " + seen.joinToString(" → "))
    check(part, "ключ моста — той самий, що був (не стандартний)", get("/api/mockver").contains("\"key\":\"own-key-9\""), get("/api/mockver").take(80))
    check(part, "ключ запам’ятали", prefs.get("bridgeKey") == "own-key-9")
    check(part, "після оновлення нічого не пропонує", !st.update.bridgeOld && !st.update.unitOld)
    // нова прошивка не запрацювала: міст повернув попередню
    get("/api/mockver?v=2.2.12&next=rollback"); refresh(); until(4000) { st.update.bridgeOld }
    r = act { st.update.go() }
    check(part, "відкат: кажемо, що лишилася попередня", r.second && r.first == s("upd_e_rolled_back") && version() == "2.2.12", r.first)
    // міст не повернувся
    get("/api/mockver?next=silent"); st.update.limitMs = 8000
    r = act { st.update.go() }
    check(part, "не повернувся: пояснюємо, що робити", r.second && r.first == s("upd_e_upd_silent"), r.first)
    get("/api/mockver?up=1&next=ok&v=2.2.12"); st.update.limitMs = 90000
    check(part, "зв’язок відновлюється сам", until(20000) { b.online })
    w.interrupt()
}

private fun oldBridgePart(d: Desk) = with(d) {
    if (!start()) return
    // прошивка до 2.2.13: /api/version, /api/fz — 404; блок теж старий (fw 2)
    get("/api/mockver?old=1&v=2.2.8&key=own-key-9"); get("/api/mockfz?on=1&fw=2")
    refresh()
    check(part, "стара прошивка моста: пропонуємо нову", until(6000) { st.update.none && st.update.bridgeOld }, "none=${st.update.none} old=${st.update.bridgeOld}")
    check(part, "блок fw2 видно й через стару прошивку моста", until(12000) { st.fz.present && st.fz.fw == 2 }, "present=${st.fz.present} fw=${st.fz.fw}")
    check(part, "блок fw2: по радіо не пропонуємо, лише USB", !st.update.unitOld && st.update.unitUsb)
    ui { st.update.key = "own-key-9" }
    var r = act { st.update.go() }
    check(part, "міст оновлено зі старої прошивки", !r.second && version() == st.update.newBridge!!.version, r.first + " · " + version())
    check(part, "ключ моста повернуто", get("/api/mockver").contains("\"key\":\"own-key-9\""))
    check(part, "після оновлення питаємо блок уже напряму", until(8000) { st.fz.present && st.fz.fw == 2 })
    // файл блока на блок fw2
    val fz = Images.bundled(Target.FZ)!!
    r = act { st.update.one(fz) }
    check(part, "файл блока для fw2 — пояснення про USB", r.second && r.first == s("upd_e_old_fw"), r.first)
    // прошили по USB: блок із завантажувачем, але без програми
    get("/api/mockfz?loader=1&fresh=1")
    check(part, "блок у завантажувачі: видно, пропонуємо прошивку", until(6000) { st.fz.loader && st.update.unitOld }, "loader=${st.fz.loader}")
    r = act { st.update.go() }
    check(part, "блок із завантажувача ожив", !r.second && unitVer() == fz.version, r.first + " · " + unitVer())
    // збої передачі
    for ((f, code) in listOf("radio" to "fz_radio", "flash" to "fz_flash", "no_start" to "fz_no_start")) {
        get("/api/mockfz?fail=$f"); r = act { st.update.one(fz) }
        check(part, "збій «$f» — своїми словами", r.second && r.first == s("upd_e_$code"), r.first)
    }
    get("/api/mockfz?fail=")
    r = act { st.update.one(fz) }
    check(part, "повтор після збою — успішно", !r.second && unitVer() == fz.version && !st.fz.loader, r.first)
    get("/api/mockfz?on=0"); r = act { st.update.one(fz) }
    check(part, "блока немає — так і кажемо", r.second && r.first == s("upd_e_no_unit"), r.first)
}

private fun unitPart(d: Desk) = with(d) {
    if (!start()) return
    get("/api/mockfz?on=0"); check(part, "блока немає", until(6000) { !st.fz.present }); Thread.sleep(2600)
    said.clear()
    get("/api/mockfz?on=1"); val t0 = System.currentTimeMillis()
    check(part, "блок з’явився — повідомлення й режим", until(6000) { said.any { it == s("fz_said", s("fz_mode_0")) } }, said.toString())
    println("       повідомлення через ${System.currentTimeMillis() - t0} мс")
    get("/api/mockfz?mode=1"); check(part, "режим змінили на самому блоці — видно", until(6000) { st.fz.mode == 1 && said.lastOrNull() == s("fz_said", s("fz_mode_1")) }, said.toString())
    check(part, "лише фокус: зум блоком не крутимо", !st.head.fzAxis("zoom") && st.head.fzAxis("focus"))
    ui { st.fz.set("mode", 0) }
    check(part, "режим із програми: одразу на екрані", st.fz.value("mode") == 0)
    check(part, "режим із програми: дійшов до блока", until(4000) { get("/api/mockfz").contains("\"axes\":[true,true]") })
    // повзунок: 60 значень за секунду — у блок не частіше ніж кожні 200 мс, останнє — точно
    get("/api/mockhead?clear=1"); ui { st.fz.watching++ }
    for (i in 1..60) { ui { st.fz.set("speedZoom", 100 + i * 20) }; Thread.sleep(17) }
    check(part, "повзунок: на екрані — те, що задали", st.fz.value("speedZoom") == 1300, "${st.fz.value("speedZoom")}")
    check(part, "останнє значення — у блоці", until(4000) { get("/api/mockfz").contains("\"vmax\":[1300,") }, get("/api/mockfz").substringAfter("vmax").take(20))
    val sent = Regex("\"key\":\"speedZoom\"").findAll(get("/api/mockhead")).count()
    check(part, "за секунду руху — не більше 8 команд", sent in 2..8, "$sent")
    for (q in listOf("smoothZoom" to 7, "smoothFocus" to 0, "speedFocus" to 250, "accel" to 3000)) ui { st.fz.set(q.first, q.second) }
    check(part, "плавність, швидкість фокуса, прискорення — усе в блоці", until(4000) { get("/api/mockfz").let { "\"smooth\":[7,0]" in it && "\"vmax\":[1300,250]" in it && "\"accel\":3000" in it } }, get("/api/mockfz").substringAfter("smooth").take(60))
    check(part, "після підтвердження програма показує те саме, що блок", until(8000) { st.fz.value("smoothZoom") == 7 && st.fz.value("speedFocus") == 250 })
    // реверс: кожен мотор окремо; кільце стоїть, відсотки дзеркальні; блок, що його не вміє, — перемикача немає
    get("/api/mockfz?turn=1"); check(part, "блок уміє реверс — видно", until(5000) { st.fz.canTurn && st.fz.value("reverseZoom") == 0 && st.fz.value("reverseFocus") == 0 })
    val z0 = Regex("\"zoom\":([\\d.]+)").find(get("/api/mockfz"))!!.groupValues[1].toDouble()
    ui { st.fz.set("reverseZoom", 1) }; check(part, "реверс зуму: одразу на екрані", st.fz.value("reverseZoom") == 1 && st.fz.value("reverseFocus") == 0)
    check(part, "реверс зуму — у блоці, фокус без змін", until(4000) { get("/api/mockfz").contains("\"reverse\":[true,false]") }, get("/api/mockfz").substringAfter("reverse").take(16))
    check(part, "відсотки зуму — дзеркальні", Regex("\"zoom\":([\\d.]+)").find(get("/api/mockfz"))!!.groupValues[1].toDouble().let { kotlin.math.abs(it - (1 - z0)) < 0.002 })
    ui { st.fz.set("reverseFocus", 1); st.fz.set("reverseZoom", 0) }
    check(part, "фокус — увімкнено, зум — вимкнено", until(4000) { get("/api/mockfz").contains("\"reverse\":[false,true]") })
    check(part, "після підтвердження — те саме, що в блоці", until(8000) { "reverse=[false, true]" in st.fz.data["info"].toString() && st.fz.value("reverseFocus") == 1 && st.fz.value("reverseZoom") == 0 })
    get("/api/mockfz?turn=0"); check(part, "прошивка без реверсу — перемикача немає", until(5000) { !st.fz.canTurn })
    said.clear(); ui { st.fz.set("reverseFocus", 1) }; check(part, "і команда не проходить мовчки", until(4000) { said.lastOrNull() == s("fze_old_fw") }, said.toString())
    get("/api/mockfz?turn=1"); ui { st.fz.set("reverseFocus", 0) }; until(4000) { get("/api/mockfz").contains("\"reverse\":[false,false]") }
    // значення змінили на блоці — програма показує нове
    ui { st.fz.set("mode", 2) }; until(3000) { get("/api/mockfz").contains("\"axes\":[true,false]") }
    check(part, "лише зум: кільце фокуса — не наше", until(4000) { st.head.fzAxis("zoom") && !st.head.fzAxis("focus") })
    ui { st.fz.set("mode", 0) }; until(3000) { st.fz.mode == 0 && st.head.fzAxis("focus") }
    // обидві осі разом, поки тримають; відпустили — стоп
    get("/api/mockhead?clear=1")
    ui { st.lens.zoomTrack(1f); st.lens.focusTrack(-0.6f) }; Thread.sleep(1200)
    val mid = get("/api/ptz"); val v = Regex("\"v\":\\[(-?[\\d.]+),(-?[\\d.]+)]").find(mid)?.groupValues
    check(part, "качельки: зум і фокус ідуть одночасно", v != null && v[1].toDouble() > 0.9 && v[2].toDouble() < -0.1, v.toString())
    val n = Regex("\"type\":\"move\"").findAll(get("/api/mockhead")).count()
    check(part, "поки тримають — команди йдуть без перерви", n >= 8, "$n")
    ui { st.lens.zoomTrack(0f) }; Thread.sleep(500)
    val z = Regex("\"v\":\\[(-?[\\d.]+),(-?[\\d.]+)]").find(get("/api/ptz"))?.groupValues
    check(part, "відпустили зум — фокус їде далі", z != null && z[1].toDouble() == 0.0 && z[2].toDouble() < -0.1, z.toString())
    ui { st.lens.focusTrack(0f) }
    check(part, "відпустили все — стоять", until(2000) { get("/api/ptz").contains("\"v\":[0,0]") }, get("/api/ptz").substringAfter("\"v\"").take(20))
    said.clear(); get("/api/mockfz?on=0")
    check(part, "блок зник — повідомлення", until(8000) { said.lastOrNull() == s("fz_lost") }, said.toString())
    get("/api/mockfz?on=1&vin=0.3"); check(part, "немає 12 В — видно причину", until(6000) { st.fz.trouble == s("fz_novin") }, "${st.fz.trouble}")
    get("/api/mockfz?vin=12"); ui { st.fz.watching-- }
}

private fun netPart(d: Desk, fw: ByteArray) = with(d) {
    if (!start()) return
    val srv = com.sun.net.httpserver.HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val web = "http://127.0.0.1:${srv.address.port}"
    // та сама прошивка з «новішою» версією в мітці й перерахованою сумою в хвості
    val cur = Images.bundled(Target.BRIDGE)!!.version; val next = cur.dropLast(2) + "99".takeLast(2)
    val mark = "@BMPCC-BRIDGE:$cur:"; val at = String(fw, Charsets.ISO_8859_1).indexOf(mark)
    val newer = fw.copyOf().also { b -> "@BMPCC-BRIDGE:$next:".toByteArray().forEachIndexed { i, c -> b[at + i] = c }
        java.security.MessageDigest.getInstance("SHA-256").digest(b.copyOf(b.size - 32)).copyInto(b, b.size - 32) }
    var list = ""; var code = 200
    srv.createContext("/") { x -> val b = if (x.requestURI.path == "/n.bin") newer else list.toByteArray(); x.sendResponseHeaders(code, b.size.toLong()); x.responseBody.use { it.write(b) } }
    srv.start(); prefs.set("updUrl", "$web/updates.json")
    get("/api/mockver?v=$cur"); refresh(); until(5000) { st.update.bridge != null }
    list = """{"app":{"version":"${ua.bmpcc.control.ui.APP_VERSION}","page":""},"bridge":{"version":"$next","url":"$web/n.bin","sha256":"${"0".repeat(64)}"}}"""
    var r = act { st.update.online() }
    check(part, "чужа сума файла — не беремо", r.second && r.first == s("img_broken") && st.update.newBridge!!.version == cur, r.first)
    list = list.replace("0".repeat(64), sha256(newer))
    r = act { st.update.online() }
    check(part, "новіша прошивка моста знайдена й перевірена", !r.second && r.first == s("upd_news") && st.update.newBridge!!.version == next && st.update.bridgeOld, r.first + " " + st.update.newBridge!!.version)
    code = 404; r = act { st.update.online() }
    check(part, "сховище закрите — так і кажемо", r.second && r.first == s("upd_e_upd_closed"), r.first)
    srv.stop(0)
    r = act { st.update.online() }
    check(part, "мережі немає — слова, а не код", r.second && r.first == s("upd_net"), r.first)
}

fun main(args: Array<String>) {
    System.setProperty("java.awt.headless", "true")
    ua.bmpcc.control.ui.Ui.lang = ua.bmpcc.control.core.Lang.UK
    val fw = Images.bundled(Target.BRIDGE)?.bytes; val fz = Images.bundled(Target.FZ)?.bytes
    if (fw == null || fz == null) { println("у програмі немає прошивок: clients/tools/fw-pack.sh"); exitProcess(1) }
    val only = System.getProperty("only")
    val node = listOf(System.getProperty("user.home") + "/.local/node/bin/node", "/usr/local/bin/node", "/opt/homebrew/bin/node").firstOrNull { File(it).canExecute() } ?: "node"
    val mock = File(args.getOrElse(0) { "../../tools/mock-bridge.mjs" }).absolutePath
    val run = ArrayList<Process>()
    fun up(port: Int): Desk? {
        run += ProcessBuilder(node, mock, "$port").redirectErrorStream(true).redirectOutput(File.createTempFile("updsim", ".log")).start()
        for (i in 0 until 100) { try { URL("http://127.0.0.1:$port/api/mocklog").readText(); return Desk(port, "") } catch (_: Exception) { Thread.sleep(200) } }
        println("  FAIL імітатор на $port не піднявся"); failures.incrementAndGet(); return null
    }
    try {
        if (only == null || only == "files") files(fw, fz)
        val parts = listOf<Pair<String, (Desk) -> Unit>>("міст" to { bridgePart(it) }, "старий міст" to { oldBridgePart(it) }, "блок" to { unitPart(it) }, "мережа" to { netPart(it, fw) })
        parts.withIndex().filter { only == null || only == it.value.first }.mapNotNull { (i, p) -> up(8871 + i)?.let { p to Desk(8871 + i, p.first) } }
            .map { (p, desk) -> thread { try { p.second(desk) } catch (e: Throwable) { check(p.first, "без винятків", false, e.toString()); e.printStackTrace() } } }.forEach { it.join() }
    } finally { run.forEach { it.destroy() } }
    println("\nперевірок: ${checks.get()}, помилок: ${failures.get()}"); lines.filter { "FAIL" in it }.forEach { println(it) }
    exitProcess(if (failures.get() == 0) 0 else 1)
}
