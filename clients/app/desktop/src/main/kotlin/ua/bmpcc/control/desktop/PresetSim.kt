// Пресети камери й підказки на її екрані проти імітатора моста (нічого справжнього не чіпає):
//   ./gradlew presetSim -Phost=127.0.0.1:8801            — міст із нинішньою прошивкою (пресет пам’ятає й те, про що камера мовчить)
//   ./gradlew presetSim -Phost=127.0.0.1:8802 -Pold=1    — імітатор із MOCK_OLD=1: ту частину пресета тримає сама програма
// Імітатор запускати окремий: node clients/tools/mock-bridge.mjs <порт>; Pocket 4K мовчить про 2.x, 4.x і 8.x — так і вмикаємо.
package ua.bmpcc.control.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.Nums
import ua.bmpcc.control.core.Prefs
import ua.bmpcc.control.ui.AppState
import ua.bmpcc.control.ui.lcdTools
import ua.bmpcc.control.ui.setLcdTools
import java.net.URL
import kotlin.math.abs
import kotlin.system.exitProcess

private var good = 0
private var bad = 0
private fun check(what: String, ok: Boolean, more: String = "") { if (ok) { good++; println("  ok   $what") } else { bad++; println("  FAIL $what — $more") } }

private class PresetPrefs : Prefs {
    private val m = HashMap<String, String>()
    override fun get(key: String) = m[key]
    override fun set(key: String, value: String) { m[key] = value }
}

fun main(args: Array<String>) {
    val host = args.firstOrNull() ?: "127.0.0.1:8801"
    val old = System.getProperty("bmpcc.old") == "1"
    fun get(path: String) = try { URL("http://$host$path").readText() } catch (e: Exception) { "" }
    if (!get("/api/mocklog").trim().startsWith("[")) { println("за адресою $host не імітатор моста"); exitProcess(2) }
    System.setProperty("java.awt.headless", "true")
    get("/api/mocksilent?cats=2,4,8")
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    fun client(prefs: Prefs = PresetPrefs()): Pair<Bridge, AppState> {
        val b = Bridge(scope, prefs); b.connect(host); b.start()
        var t = 0
        while (t++ < 100 && !(b.online && b.info.ble == "connected")) Thread.sleep(100)
        return b to AppState(b, prefs, scope, true)
    }
    /** Дані пакетів параметра, які «камера» отримала після t0. */
    fun sent(key: String, t0: Long): List<String> { val (c, p) = key.split('.')
        return Regex("\\{\"t\":(\\d+),\"cat\":$c,\"param\":$p,\"op\":\\d+,\"hex\":\"([0-9a-f]*)\"").findAll(get("/api/mocklog")).filter { it.groupValues[1].toLong() >= t0 }.map { it.groupValues[2] }.toList() }
    fun near(v: Any?, vararg w: Double) = v is Nums && v.v.size == w.size && v.v.zip(w.toList()).all { (a, b) -> abs(a - b) < 0.002 }

    println("— Пресет камери: колір, звук, екран (${if (old) "прошивка до 23.12.2026" else "нинішня прошивка"}) —")
    val (b, st) = client()
    check("імітатор на зв’язку", b.online && b.info.ble == "connected", "online=${b.online} ble=${b.info.ble}")
    fun setAll(sat: Double, contrast: Double, in1: Double, in2: Double, mic: Double, strength: Double) {
        b.set(8, 6, 0.0, sat); b.set(8, 4, 0.481, contrast); b.set(2, 5, in1, in2); b.set(2, 0, mic); b.set(4, 3, strength)
    }
    setAll(1.31, 1.136, 1.0, 0.8, 0.7, 0.9); Thread.sleep(1500)
    runBlocking { b.presetSave(3, 16 or 32 or 64) }
    check("пресет 4 збережено", get("/api/camx").contains("[5,112]"), get("/api/camx").take(200))
    setAll(1.0, 1.0, 0.2, 0.2, 0.1, 0.3); Thread.sleep(5000)                       // чекаємо довше за вікно очікування (4 с)
    check("перед поверненням на екрані — нові значення", near(b.vals(8, 6), 0.0, 1.0) && near(b.vals(2, 5), 0.2, 0.2), "${b.vals(8, 6)} ${b.vals(2, 5)}")
    var t0 = System.currentTimeMillis()
    runBlocking { b.presetLoad(3) }; Thread.sleep(1200)
    fun shown(x: Bridge) = near(x.vals(8, 6), 0.0, 1.31) && near(x.vals(8, 4), 0.481, 1.136) && near(x.vals(2, 5), 1.0, 0.8) && near(x.vals(2, 0), 0.7) && near(x.vals(4, 3), 0.9)
    check("після повернення програма показує значення пресета", shown(b), "${b.vals(8, 6)} ${b.vals(8, 4)} ${b.vals(2, 5)} ${b.vals(2, 0)} ${b.vals(4, 3)}")
    val n = listOf("8.6", "8.4", "2.5", "2.0", "4.3").count { sent(it, t0).isNotEmpty() }
    if (old) check("старий міст цього не вміє — команди шле програма", n == 5, "параметрів: $n")
    else check("команди шле сам міст, програма їх не повторює", n == 0, "параметрів: $n")
    Thread.sleep(4500)
    check("і через 5 с значення на місці", shown(b), "${b.vals(8, 6)} ${b.vals(2, 5)}")
    if (!old) {
        val (b2, _) = client()                                                     // інший комп’ютер чи телефон: сам цих значень не ставив
        runBlocking { b2.presetLoad(3) }; Thread.sleep(300)
        check("на іншому пристрої після повернення видно те саме", shown(b2), "${b2.vals(8, 6)} ${b2.vals(2, 5)}")
    }
    runBlocking { b.presetClear(3) }
    check("пресет стерто", !get("/api/camx").contains("[5,112]"), get("/api/camx").take(200))

    println("— Підказки на екрані камери —")
    t0 = System.currentTimeMillis()
    setLcdTools(st, 1); Thread.sleep(1500)
    check("зебра: спершу прибрати з HDMI/SDI/видошукача, тоді ввімкнути лише на екрані камери", sent("4.1", t0) == listOf("00001e00", "01000100"), sent("4.1", t0).toString())
    check("кнопка показує «увімкнено»", b.lcdTools() == 1, "${b.lcdTools()}")
    t0 = System.currentTimeMillis()
    setLcdTools(st, 0); Thread.sleep(900)
    check("вимкнути — скрізь", sent("4.1", t0) == listOf("00001f00") && b.lcdTools() == 0, "${sent("4.1", t0)} ${b.lcdTools()}")

    println("\nперевірок: ${good + bad}, помилок: $bad")
    exitProcess(if (bad == 0) 0 else 1)
}
