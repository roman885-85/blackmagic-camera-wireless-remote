package ua.bmpcc.control.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.NdiPtz
import ua.bmpcc.control.core.NdiPtzBackend
import ua.bmpcc.control.core.NdiPtzHost
import ua.bmpcc.control.core.NdiPtzListener
import ua.bmpcc.control.core.OnvifHost
import ua.bmpcc.control.core.OnvifServer
import ua.bmpcc.control.core.MiniXml
import ua.bmpcc.control.core.Prefs
import ua.bmpcc.control.core.PtzCmd
import ua.bmpcc.control.core.PtzEngine
import ua.bmpcc.control.core.CamKnob
import ua.bmpcc.control.core.Lang
import ua.bmpcc.control.core.PtzInfo
import ua.bmpcc.control.core.PtzPulse
import ua.bmpcc.control.core.PtzServer
import ua.bmpcc.control.core.PtzSink
import ua.bmpcc.control.core.PtzText
import ua.bmpcc.control.core.RtspBackend
import ua.bmpcc.control.core.RtspHost
import ua.bmpcc.control.core.RtspListener
import ua.bmpcc.control.ui.AppState
import ua.bmpcc.control.ui.s
import ua.bmpcc.control.ui.PtzLink
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.hypot
import kotlin.system.exitProcess

// Перевірка PTZ-пульта без пульта, без голови й без камери.
//   А. Розбір і відповіді: «пульт» (цей файл) шле байти VISCA / Sony VISCA over IP / Pelco-D справжніми сокетами на
//      127.0.0.1 у PtzServer із записувальним PtzSink — звіряємо відповіді байт у байт і розібрані дії.
//   Б. Повний ланцюг: ті самі пакети → PtzLink → HeadCtl / Bridge → ІМІТАТОР моста (clients/tools/mock-bridge.mjs, 127.0.0.1:8799).
//      Справжнього моста сюди не пускаємо: перед початком перевіряється, що за адресою відповідає саме імітатор.
//   В. NDI PTZ: розбір XML, який шле пульт через джерело NDI (core/NdiPtz.kt), і той самий ланцюг до імітатора моста
//      (підставний помічник замість bmpcc-capture; справжня бібліотека NDI перевіряється окремо — native/mac/test).
//   Г. ONVIF: «пульт» шле SOAP-запити (пошук камер, профілі, адреса потоку, рухи, пресети, фокус) у core/Onvif.kt —
//      без оголошення в мережі, на 127.0.0.1; повний ланцюг — у частині Б.
//   ./gradlew ptzSim
private var failures = 0
private var checks = 0
private fun check(name: String, ok: Boolean, detail: String = "") {
    checks++; if (!ok) failures++
    println((if (ok) "  ok   " else "  FAIL ") + name + (if (detail.isNotEmpty() && !ok) "   [$detail]" else ""))
}

private fun hx(s: String): ByteArray = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()
private fun hx(b: ByteArray, n: Int = b.size) = (0 until n).joinToString(" ") { "%02X".format(b[it].toInt() and 0xFF) }

private class Rec : PtzSink {
    val got = CopyOnWriteArrayList<PtzCmd>()
    @Volatile var reject: String? = null
    @Volatile var inf = PtzInfo(panDeg = 12.5f, tiltDeg = -3.25f, zoom = 0.5f, focus = 0.25f, lastPreset = 3, gain = 15, shutter = 7, iris = 17, rGain = 13, bGain = 137, sharp = 2)
    override fun apply(c: PtzCmd): String? { got += c; return if (c is PtzCmd.Unsupported) "unsupported" else reject }
    override fun info() = inf
    fun last() = got.lastOrNull()
}

private fun udp(port: Int, bytes: ByteArray, expect: Int, waitMs: Int = 500, at: String = "127.0.0.1"): List<String> {
    DatagramSocket(0, InetAddress.getByName(at)).use { s ->
        s.soTimeout = waitMs
        s.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(at), port))
        val out = ArrayList<String>()
        val buf = ByteArray(512)
        try {
            while (out.size < expect || expect < 0) {
                val p = DatagramPacket(buf, buf.size); s.receive(p); out += hx(buf, p.length)
            }
        } catch (e: SocketTimeoutException) { }
        return out
    }
}

private fun near(a: Float, b: Float, e: Float = 0.01f) = kotlin.math.abs(a - b) <= e

private fun partA() {
    println("— А. Розбір і відповіді (сокети на 127.0.0.1, записувальний приймач) —")
    val rec = Rec()
    val logs = CopyOnWriteArrayList<String>()
    val eng = PtzEngine(rec) { tag, _, hex, text, ok, ask -> logs += "$tag|$hex|$text|$ok|" + if (ask) "запит" else "команда" }
    val srv = PtzServer(eng)
    val U1 = 45381; val U2 = 45259; val U3 = 45678; val T1 = 45679; val T2 = 45260
    srv.start(listOf(U1, U2, U3), listOf(T1, T2))
    check("порти відкрито: ${srv.opened}", srv.opened.size == 5 && srv.failed.isEmpty(), srv.failed.toString())

    // Sony: рух ручкою вправо-вгору, швидкості 0A / 08
    var r = udp(U1, hx("01 00 00 09 00 00 00 05 81 01 06 01 0A 08 02 01 FF"), 2)
    check("Sony: ACK і завершення з тим самим номером", r == listOf("01 11 00 03 00 00 00 05 90 41 FF", "01 11 00 03 00 00 00 05 90 51 FF"), r.toString())
    val d = rec.last() as? PtzCmd.Drive
    check("Sony: розібрано pan +0.417, tilt +0.40", d != null && near(d.pan, 10 / 24f) && near(d.tilt, 0.4f), rec.last().toString())

    // зупинка ручки
    r = udp(U1, hx("01 00 00 09 00 00 00 06 81 01 06 01 05 05 03 03 FF"), 2)
    check("Sony: стоп ручки → Drive(0,0)", (rec.last() as? PtzCmd.Drive)?.let { it.pan == 0f && it.tilt == 0f } == true && r.size == 2, r.toString())

    // вліво-вниз, швидкість більша за межу (клампиться до 1)
    udp(U1, hx("01 00 00 09 00 00 00 07 81 01 06 01 30 30 01 02 FF"), 2)
    val dd = rec.last() as? PtzCmd.Drive
    check("Sony: вліво-вниз, швидкість обмежена → (−1, −1)", dd != null && near(dd.pan, -1f) && near(dd.tilt, -1f), rec.last().toString())

    // запит положення голови: 12.5° → 0x00C8, −3.25° → 0xFFCC
    r = udp(U1, hx("01 10 00 05 00 00 00 08 81 09 06 12 FF"), 1)
    check("Sony: запит положення голови", r == listOf("01 11 00 0B 00 00 00 08 90 50 00 00 0C 08 0F 0F 0C 0C FF"), r.toString())

    // скидання лічильника номерів
    r = udp(U1, hx("02 00 00 01 00 00 00 00 01"), 1)
    check("Sony: скидання номерів → 0201", r == listOf("02 01 00 01 00 00 00 00 01"), r.toString())

    // сирий VISCA по UDP (1259): зум tele, швидкість 5 → 0.75
    r = udp(U2, hx("81 01 04 07 25 FF"), 2)
    check("сирий UDP: ACK + завершення", r == listOf("90 41 FF", "90 51 FF"), r.toString())
    check("сирий UDP: зум tele 0.75", (rec.last() as? PtzCmd.Zoom)?.let { near(it.v, 0.75f) } == true, rec.last().toString())
    udp(U2, hx("81 01 04 07 3F FF"), 2)
    check("зум wide, швидкість 15 → −1.0", (rec.last() as? PtzCmd.Zoom)?.let { near(it.v, -1f) } == true, rec.last().toString())

    // абсолютне наведення — не вміємо: «не виконується»
    r = udp(U2, hx("81 01 06 02 18 14 00 00 00 00 00 00 00 00 FF"), 1)
    check("абсолютне наведення → 90 61 41 FF", r == listOf("90 61 41 FF"), r.toString())

    // два повідомлення в одному пакеті: фокус near, стоп
    val n0 = rec.got.size
    r = udp(U3, hx("81 01 04 08 03 FF 81 01 04 08 00 FF"), 4)
    check("два повідомлення в одному пакеті → чотири відповіді", r.size == 4 && r[0] == "90 41 FF" && r[3] == "90 51 FF", r.toString())
    check("фокус near −0.5, потім стоп", rec.got.size == n0 + 2 && (rec.got[n0] as? PtzCmd.Focus)?.v == -0.5f && (rec.got[n0 + 1] as? PtzCmd.Focus)?.v == 0f, rec.got.drop(n0).toString())

    // адреса камери 2 → відповідь від A0
    r = udp(U3, hx("82 01 04 07 00 FF"), 2)
    check("камера №2: відповідь від A0", r == listOf("A0 41 FF", "A0 51 FF"), r.toString())

    // призначення адрес
    r = udp(U3, hx("88 30 01 FF"), 1)
    check("призначення адрес 88 30 01 FF → 88 30 02 FF", r == listOf("88 30 02 FF"), r.toString())

    // пресети
    r = udp(U3, hx("81 01 04 3F 02 03 FF"), 2)
    check("пресет 3: виклик", (rec.last() as? PtzCmd.PresetRecall)?.n == 3 && r.size == 2, rec.last().toString())
    rec.reject = "збереження вимкнено"
    r = udp(U3, hx("81 01 04 3F 01 04 FF"), 1)
    check("пресет 4: збереження відхилено → 90 61 41 FF", (rec.last() as? PtzCmd.PresetSet)?.n == 4 && r == listOf("90 61 41 FF"), r.toString())
    rec.reject = null

    // решта запитів
    r = udp(U3, hx("81 09 04 47 FF"), 1)
    check("запит зуму → 0x2000", r == listOf("90 50 02 00 00 00 FF"), r.toString())
    r = udp(U3, hx("81 09 04 38 FF"), 1)
    check("запит режиму фокуса → ручний 03", r == listOf("90 50 03 FF"), r.toString())
    // шкала Sony: фокус 1000 — нескінченність, F000 — найближче; 0,25 (близько) → B800
    r = udp(U3, hx("81 09 04 48 FF"), 1); check("запит фокуса 0,25 → B800", r == listOf("90 50 0B 08 00 00 FF"), r.toString())
    fun cmd(h: String, n: Int = 2): PtzCmd? { r = udp(U3, hx(h), n); return rec.last() }
    var c0 = cmd("81 01 04 48 01 00 00 00 FF"); check("фокус у положення 1000 → нескінченність (1,0)", (c0 as? PtzCmd.FocusTo)?.pos == 1f && r.size == 2, "$c0 $r")
    c0 = cmd("81 01 04 48 0F 00 00 00 FF"); check("фокус у положення F000 → найближче (0,0)", (c0 as? PtzCmd.FocusTo)?.pos == 0f, "$c0")
    c0 = cmd("81 01 04 48 00 00 00 00 FF"); check("фокус у положення 0000 (FR7: далеко) → 1,0", (c0 as? PtzCmd.FocusTo)?.pos == 1f, "$c0")
    c0 = cmd("81 01 04 47 02 00 00 00 FF"); check("зум у положення 2000 → 0,5", (c0 as? PtzCmd.ZoomTo)?.pos == 0.5f && r.size == 2, "$c0 $r")
    c0 = cmd("81 01 04 47 07 0A 0C 00 FF"); check("зум 7AC0 (цифровий діапазон) → найближче 1,0", (c0 as? PtzCmd.ZoomTo)?.pos == 1f, "$c0")
    val nz = rec.got.size; r = udp(U3, hx("81 01 04 47 01 00 00 00 0F 00 00 00 FF"), 2)
    check("зум і фокус разом (47, вісім півбайтів) → обидва, одна відповідь", rec.got.drop(nz) == listOf(PtzCmd.ZoomTo(0.25f), PtzCmd.FocusTo(0f)) && r == listOf("90 41 FF", "90 51 FF"), "${rec.got.drop(nz)} $r")
    c0 = cmd("81 01 04 07 20 FF"); check("зум tele, крок 0 → найповільніше, але їде", (c0 as? PtzCmd.Zoom)?.let { it.v > 0f && it.part == 0f } == true, "$c0")
    check("  … у журналі — «крок 0 з 7»", logs.last().contains("крок 0 з 7"), logs.last())
    c0 = cmd("81 01 04 07 37 FF"); check("зум wide, крок 7 → найшвидше", c0 == PtzCmd.Zoom(-1f, 1f), "$c0")
    c0 = cmd("81 01 04 07 02 FF"); check("зум tele без кроку → звичайна швидкість", c0 == PtzCmd.Zoom(0.5f, 0.5f), "$c0")
    c0 = cmd("81 01 04 08 33 FF"); check("фокус near, крок 3", (c0 as? PtzCmd.Focus)?.let { it.v == -0.5f && near(it.part, 3 / 7f) } == true, "$c0")
    c0 = cmd("81 01 7E 04 17 02 00 00 00 00 FF"); check("точна швидкість 0000 → найповільніше, але їде", (c0 as? PtzCmd.Zoom)?.let { it.v > 0f && it.part == 0f } == true && r.size == 2, "$c0 $r")
    c0 = cmd("81 01 7E 04 17 03 07 0F 0F 0E FF"); check("точна швидкість 7FFE wide → найшвидше", c0 == PtzCmd.Zoom(-1f, 1f), "$c0")
    c0 = cmd("81 01 7E 04 17 02 04 00 00 00 FF"); check("точна швидкість 4000 → половина шкали", (c0 as? PtzCmd.Zoom)?.let { near(it.part, 0.5f, 0.001f) } == true, "$c0")
    c0 = cmd("81 01 7E 04 17 00 00 00 00 00 FF"); check("точна швидкість: стоп", c0 == PtzCmd.Zoom(0f), "$c0")
    c0 = cmd("81 01 7E 04 48 04 00 00 00 03 00 00 00 FF"); check("зум у положення 3000 з точною швидкістю 4000", (c0 as? PtzCmd.ZoomTo)?.let { it.pos == 0.75f && near(it.part, 0.5f, 0.001f) } == true && r.size == 2, "$c0 $r")
    c0 = cmd("81 01 7E 04 49 00 00 00 01 0F 04 01 00 00 00 FF"); check("зум у положення 1000 за 5,00 с", c0 == PtzCmd.ZoomTo(0.25f, sec = 5f) && r.size == 2, "$c0 $r")
    c0 = cmd("81 01 7E 04 58 01 FF"); check("кнопка AF (7E 04 58): натиснуто → AF", c0 == PtzCmd.FocusOnePush, "$c0")
    val np = rec.got.size; r = udp(U3, hx("81 01 7E 04 58 00 FF"), 2); check("  … відпущено → «виконано», камері нічого", r == listOf("90 41 FF", "90 51 FF") && rec.got.size == np, "$r")
    c0 = cmd("81 01 04 28 0A 00 00 00 FF"); check("ближня межа фокуса A000 → 0,357", (c0 as? PtzCmd.FocusLimit)?.let { near(it.pos, 0.357f, 0.001f) } == true && r.size == 2, "$c0 $r")
    c0 = cmd("81 01 04 28 0F 00 00 00 FF"); check("ближня межа F000 → межі немає", c0 == PtzCmd.FocusLimit(0f), "$c0")
    r = udp(U3, hx("81 09 04 28 FF"), 1); check("запит ближньої межі → F000", r == listOf("90 50 0F 00 00 00 FF"), "$r")
    for ((ask, set, was, now) in listOf(listOf("57", "57 01", "00", "01"), listOf("58", "58 03", "02", "03"), listOf("11", "11 01", "00", "01"), listOf("27", "27 01 02 03 04", "00 05 00 05", "01 02 03 04"))) {
        val q0 = udp(U3, hx("81 09 04 $ask FF"), 1); r = udp(U3, hx("81 01 04 $set FF"), 2); val q1 = udp(U3, hx("81 09 04 $ask FF"), 1)
        check("налаштування AF 04 $ask: прийнято, запит відповідає тим самим", q0 == listOf("90 50 $was FF") && r == listOf("90 41 FF", "90 51 FF") && q1 == listOf("90 50 $now FF"), "$q0 $r $q1")
    }
    val inf0 = rec.inf; rec.inf = inf0.copy(zoomTo = true, zoomKnown = true, focusKnown = true, headMoving = true, zoomMoving = true)
    r = udp(U3, hx("81 09 7E 7E 00 FF"), 1)
    check("блоковий запит об’єктива: зум 2000, межа F0, фокус B800, їдуть голова й зум", r == listOf("90 50 02 00 00 00 0F 00 0B 08 00 00 00 08 05 FF"), "$r")
    r = udp(U3, hx("81 09 7E 04 4A FF"), 1); check("стан приводу зуму: готовий, крутиться", r == listOf("90 50 03 01 00 FF"), "$r")
    rec.inf = inf0
    r = udp(U3, hx("81 09 7E 7E 01 FF"), 1); check("блоковий запит камери: 16 байтів, баланс, витримка, діафрагма, підсилення", r.size == 1 && r[0].split(" ").let { it.size == 16 && it.subList(2, 6) == listOf("00", "0D", "08", "09") && it[10] == "07" && it[11] == "11" && it[12] == "0F" }, "$r")
    r = udp(U3, hx("81 09 7E 7E 02 FF"), 1); check("блоковий запит «решта»: 16 байтів, живлення ввімкнено", r.size == 1 && r[0].split(" ").let { it.size == 16 && it[2] == "01" }, "$r")
    r = udp(U3, hx("81 21 FF"), 1); check("скасувати команду в гнізді 1 → 90 61 04", r == listOf("90 61 04 FF") && rec.last() == PtzCmd.CancelMove, "$r ${rec.last()}")
    rec.reject = "нічого не їде"; r = udp(U3, hx("81 22 FF"), 1); check("скасувати, коли нічого не їде → 90 62 05", r == listOf("90 62 05 FF"), "$r"); rec.reject = null
    // UDP загубив нашу відповідь: пульт повторює той самий номер — крок не робимо вдруге, відповідаємо тим самим
    DatagramSocket(0, InetAddress.getByName("127.0.0.1")).use { so ->
        so.soTimeout = 500; val me = InetAddress.getByName("127.0.0.1")
        fun send(h: String): List<String> { val p = hx(h); so.send(DatagramPacket(p, p.size, me, U1)); val o = ArrayList<String>(); val bf = ByteArray(64); try { while (o.size < 2) { val q = DatagramPacket(bf, bf.size); so.receive(q); o += hx(bf, q.length) } } catch (e: SocketTimeoutException) { }; return o }
        val g0 = rec.got.size
        send("01 00 00 06 00 00 01 00 81 01 04 0C 02 FF"); val a1 = send("01 00 00 06 00 00 01 01 81 01 04 0C 02 FF"); val a2 = send("01 00 00 06 00 00 01 01 81 01 04 0C 02 FF")
        check("повтор номера: крок gain — двічі, а не тричі; відповідь та сама", rec.got.size - g0 == 2 && a1.size == 2 && a1 == a2, "${rec.got.size - g0} $a1 $a2")
        send("01 00 00 06 00 00 01 02 81 01 04 0C 02 FF"); check("новий номер — новий крок", rec.got.size - g0 == 3, "${rec.got.size - g0}")
        rec.reject = "зараз не можна"; send("01 00 00 06 00 00 01 03 81 01 04 0C 02 FF"); rec.reject = null; val g1 = rec.got.size
        val a3 = send("01 00 00 06 00 00 01 03 81 01 04 0C 02 FF"); check("повтор відхиленого — пробуємо ще раз", rec.got.size == g1 + 1 && a3.size == 2, "$a3")
    }
    DatagramSocket(0, InetAddress.getByName("127.0.0.1")).use { so ->
        so.soTimeout = 500; val me = InetAddress.getByName("127.0.0.1"); val g0 = rec.got.size; val bf = ByteArray(64)
        repeat(3) { val p = hx("01 00 00 06 00 00 00 00 81 01 04 0C 02 FF"); so.send(DatagramPacket(p, p.size, me, U1)); repeat(2) { val q = DatagramPacket(bf, bf.size); so.receive(q) } }
        check("пульт, що номерів не веде (завжди 0), — кожен натиск діє", rec.got.size - g0 == 3, "${rec.got.size - g0}")
    }
    r = udp(U3, hx("81 09 04 3F FF"), 1)
    check("запит пам’яті → 03", r == listOf("90 50 03 FF"), r.toString())
    r = udp(U3, hx("81 09 00 02 FF"), 1)
    check("запит версії відповідає (10 байтів)", r.size == 1 && r[0].split(" ").size == 10, r.toString())
    r = udp(U3, hx("81 09 7E 7E 99 FF"), 1)
    check("невідомий запит → помилка синтаксису", r == listOf("90 60 02 FF"), r.toString())
    // чого KC608 питає по колу весь час: ІЧ-фільтр, цифровий зум, стабілізатор, автофільтр, стоп-кадр — «вимкнено», а не помилка
    for (op in listOf("01", "06", "34", "51", "62", "33", "61", "66")) {
        r = udp(U3, hx("81 09 04 $op FF"), 1)
        check("запит 04 $op → «вимкнено», у журналі — запит", r == listOf("90 50 03 FF") && logs.last().endsWith("вимкнено|true|запит"), "$r ${logs.last()}")
    }

    // ручки пульта (KC608: iris/shutter/gain, red/blue), їхні запити й те, чого в камери немає
    r = udp(U3, hx("81 09 04 4C FF"), 1); check("запит gain → щабель 15", r == listOf("90 50 00 00 00 0F FF"), r.toString())
    r = udp(U3, hx("81 09 04 44 FF"), 1); check("запит blue gain → щабель 137", r == listOf("90 50 00 00 08 09 FF"), r.toString())
    r = udp(U3, hx("81 09 04 4B FF"), 1); check("запит iris → щабель 17 (відкрита)", r == listOf("90 50 00 00 01 01 FF"), r.toString())
    r = udp(U3, hx("81 09 04 4A FF"), 1); check("запит витримки → щабель 7", r == listOf("90 50 00 00 00 07 FF"), r.toString())
    udp(U3, hx("81 01 04 0C 02 FF"), 2); check("gain + → крок підсилення вгору", rec.last() == PtzCmd.Step(CamKnob.GAIN, 1), rec.last().toString())
    udp(U3, hx("81 01 04 0A 03 FF"), 2); check("shutter − → крок витримки", rec.last() == PtzCmd.Step(CamKnob.SHUTTER, -1), rec.last().toString())
    udp(U3, hx("81 01 04 03 02 FF"), 2); check("red +", rec.last() == PtzCmd.Step(CamKnob.RGAIN, 1), rec.last().toString())
    udp(U3, hx("81 01 04 04 03 FF"), 2); check("blue −", rec.last() == PtzCmd.Step(CamKnob.BGAIN, -1), rec.last().toString())
    udp(U3, hx("81 01 04 4C 00 00 01 04 FF"), 2); check("gain напряму 20", rec.last() == PtzCmd.SetPos(CamKnob.GAIN, 20), rec.last().toString())
    udp(U3, hx("81 01 04 4B 00 00 00 09 FF"), 2); check("iris напряму 9", rec.last() == PtzCmd.IrisTo(9), rec.last().toString())
    udp(U3, hx("81 01 04 35 02 FF"), 2); check("WB «надворі» → 5600 K", rec.last() == PtzCmd.WbKelvin(5600), rec.last().toString())
    r = udp(U3, hx("81 01 06 06 02 FF"), 2)
    check("меню камери: пульту «виконано», камері нічого", r == listOf("90 41 FF", "90 51 FF") && rec.last() == PtzCmd.WbKelvin(5600), "$r ${rec.last()}")
    r = udp(U3, hx("81 01 7E 01 0A 00 02 FF"), 2); check("команда 7E (tally) → «виконано»", r == listOf("90 41 FF", "90 51 FF"), r.toString())
    val was = rec.got.size
    r = udp(U3, hx("81 01 04 51 02 FF"), 2); check("автофільтр ІЧ, стабілізатор: «виконано», камері нічого", r == listOf("90 41 FF", "90 51 FF") && udp(U3, hx("81 01 04 34 02 FF"), 2) == r && rec.got.size == was, "$r ${logs.last()}")
    udp(U3, hx("81 01 04 38 02 FF"), 2); check("AUTO FOCUS → режим «авто»", rec.last() == PtzCmd.FocusMode(true), rec.last().toString())

    // фокус: far змінною швидкістю, автофокус, діафрагма, баланс білого
    udp(U3, hx("81 01 04 08 2F FF"), 2)
    check("фокус far, швидкість 15 → 1.0", (rec.last() as? PtzCmd.Focus)?.v == 1f, rec.last().toString())
    udp(U3, hx("81 01 04 18 01 FF"), 2); check("одним натиском AF", rec.last() == PtzCmd.FocusOnePush)
    udp(U3, hx("81 01 04 0B 02 FF"), 2); check("діафрагма up → відкрити", (rec.last() as? PtzCmd.Iris)?.dir == 1, rec.last().toString())
    udp(U3, hx("81 01 04 0B 03 FF"), 2); check("діафрагма down → закрити", (rec.last() as? PtzCmd.Iris)?.dir == -1, rec.last().toString())
    udp(U3, hx("81 01 04 10 05 FF"), 2); check("WB: один натиск", rec.last() == PtzCmd.WbOnePush)
    udp(U3, hx("81 01 04 39 00 FF"), 2); check("AE full auto → авто-діафрагма", rec.last() == PtzCmd.IrisAuto)

    // Pelco-D
    val n1 = rec.got.size
    r = udp(U3, hx("FF 01 00 02 20 00 23"), 1, 200)
    val p1 = rec.got.drop(n1)
    check("Pelco-D: ручка вправо, швидкість 0x20; без відповіді", r.isEmpty() && (p1.firstOrNull() as? PtzCmd.Drive)?.let { near(it.pan, 32 / 63f) && it.tilt == 0f } == true, p1.toString())
    val n2 = rec.got.size
    udp(U3, hx("FF 01 00 02 20 00 24"), 1, 200)
    check("Pelco-D: неправильна сума — не виконується", rec.got.size == n2 && logs.last().contains("контрольна сума"), logs.last())
    val n3 = rec.got.size
    udp(U3, hx("FF 01 00 A8 00 20 C9"), 1, 200)
    val p3 = rec.got.drop(n3)
    check("Pelco-D: вгору + tele + far", p3.size == 3 && (p3[0] as? PtzCmd.Drive)?.let { near(it.tilt, 32 / 63f) } == true && (p3[1] as? PtzCmd.Zoom)?.v == 0.5f && (p3[2] as? PtzCmd.Focus)?.v == 0.5f, p3.toString())
    udp(U3, hx("FF 01 00 07 00 03 0B"), 1, 200)
    check("Pelco-D: виклик пресета 3", (rec.last() as? PtzCmd.PresetRecall)?.n == 3, rec.last().toString())

    // сміття
    val nl = logs.size
    r = udp(U3, hx("AA BB CC"), 1, 200)
    check("сміття: без відповіді, у журналі", r.isEmpty() && logs.size == nl + 1 && logs.last().contains("невідомий формат"), logs.last())

    // TCP: повідомлення розрізане на два записи; далі Sony-обгортка й Pelco по одному з’єднанню
    Socket("127.0.0.1", T1).use { s ->
        s.soTimeout = 600
        val o = s.getOutputStream(); val i = s.getInputStream()
        o.write(hx("81 01 06 01 05 05 03")); o.flush(); Thread.sleep(80); o.write(hx("03 FF")); o.flush()
        val b = ByteArray(64); var got = 0
        try { while (got < 6) { val n = i.read(b, got, b.size - got); if (n < 0) break; got += n } } catch (e: SocketTimeoutException) { }
        check("TCP: команда з двох шматків → ACK + завершення", hx(b, got) == "90 41 FF 90 51 FF", hx(b, got))
        o.write(hx("01 00 00 06 00 00 00 11 81 01 04 07 02 FF")); o.flush()
        got = 0
        try { while (got < 22) { val n = i.read(b, got, b.size - got); if (n < 0) break; got += n } } catch (e: SocketTimeoutException) { }
        check("TCP: Sony-обгортка по потоку", hx(b, got) == "01 11 00 03 00 00 00 11 90 41 FF 01 11 00 03 00 00 00 11 90 51 FF", hx(b, got))
        check("TCP: зум tele стандарт 0.5", (rec.last() as? PtzCmd.Zoom)?.v == 0.5f, rec.last().toString())
    }
    check("журнал заповнено, словами: вправо 42 %, вгору 40 %", logs.size > 25 && logs.any { it.contains("вправо 42 % · вгору 40 %") }, logs.takeLast(2).toString())
    // журнал — мовою інтерфейсу
    val said = LinkedHashMap<Lang, String>()
    for (l in Lang.entries) { PtzText.lang = { l }; udp(U3, hx("81 01 06 01 0A 08 02 01 FF"), 2); said[l] = logs.last().split("|")[2] }
    PtzText.lang = { Lang.UK }
    check("журнал трьома мовами", said[Lang.UK] == "голова: вправо 42 % · вгору 40 %" && said[Lang.RU] == "голова: вправо 42 % · вверх 40 %" && said[Lang.EN] == "head: right 42 % · up 40 %", said.toString())
    udp(U3, hx("81 01 06 01 05 05 03 03 FF"), 2)

    // TCP: пульт вимкнули з розетки — старі з’єднання висять, а новому не відмовляємо
    fun reply(s: Socket, cmd: String, n: Int): String {
        s.soTimeout = 600
        val b = ByteArray(64); var got = 0
        try { s.getOutputStream().write(hx(cmd)); while (got < n) { val k = s.getInputStream().read(b, got, b.size - got); if (k < 0) break; got += k } } catch (e: Exception) { }
        return hx(b, got)
    }
    val hung = List(8) { Socket("127.0.0.1", T2).also { Thread.sleep(30) } }
    for (i in 1..7) reply(hung[i], "81 09 04 00 FF", 4)                              // мовчить лише найперше
    Socket("127.0.0.1", T2).use { s ->
        check("TCP: дев’яте з’єднання працює, хоча вісім висять", reply(s, "81 09 04 00 FF", 4) == "90 50 02 FF")
        check("TCP: закрито найдавніше з мовчазних, решта живі", runCatching { hung[0].soTimeout = 600; hung[0].getInputStream().read() }.getOrNull() == -1 && reply(hung[7], "81 09 04 00 FF", 4) == "90 50 02 FF")
    }
    hung.forEach { runCatching { it.close() } }
    // TCP обірвався посеред руху — «стоп» уже не прийде; чемне коротке з’єднання на одну команду нічого не зупиняє
    Thread.sleep(200)
    Socket("127.0.0.1", T2).use { s -> reply(s, "81 01 06 01 0A 08 02 01 FF", 6) }; Thread.sleep(300)
    check("TCP: коротке з’єднання «одна команда» — рух триває", (rec.last() as? PtzCmd.Drive)?.let { it.pan > 0f } == true, rec.last().toString())
    Socket("127.0.0.1", T2).also { s -> reply(s, "81 01 06 01 0A 08 02 01 FF", 6); s.setSoLinger(true, 0); s.close() }; Thread.sleep(300)
    check("TCP: обрив посеред руху → усе зупинено, у журналі причина", rec.last() == PtzCmd.StopAll && logs.last().contains("обірвалося"), "${rec.last()} ${logs.last()}")
    Socket("127.0.0.1", T2).use { s -> reply(s, "81 01 04 07 25 FF", 6); Thread.sleep(2100) }; Thread.sleep(300)
    check("TCP: постійне з’єднання закрили, а зум ще їхав → зупинено", rec.last() == PtzCmd.StopAll, rec.last().toString())
    val calm = rec.got.size
    Socket("127.0.0.1", T2).use { s -> reply(s, "81 01 06 01 0A 08 02 01 FF", 6); reply(s, "81 01 06 01 05 05 03 03 FF", 6); Thread.sleep(2100) }; Thread.sleep(300)
    check("TCP: зупинили самі й закрили — зайвого «стоп» немає", rec.got.size == calm + 2, rec.got.drop(calm).toString())

    // пульт, що постійно питає (KC608), і той, що мовчить
    var now = 1_000_000L
    val pulse = PtzPulse { now }
    pulse.packet("192.168.1.60", false)
    check("пульс: пульт лише командує — не судимо", pulse.beats == -1L)
    repeat(20) { pulse.packet("192.168.1.60", true); now += 254 }
    val beat = pulse.beats
    check("пульс: питає щочверть секунди — видно", beat >= 20, "$beat")
    now += 3000; check("пульс: замовк — лічильник стоїть", pulse.beats == beat)
    pulse.packet("192.168.1.9", true); check("пульс: чужі запити не рахуються", pulse.beats == beat)
    pulse.packet("192.168.1.9", false); check("пульс: веде інший пульт, що не питає, — не судимо", pulse.beats == -1L)

    srv.stop()
    r = udp(U1, hx("81 01 04 07 00 FF"), 1, 200)
    check("після зупинки порти закриті", r.isEmpty())
}

// ------------------------------------------------------------------------------------------------ В. NDI PTZ: розбір XML
private fun partNdi() {
    println("— В. NDI PTZ: розбір команд пульта —")
    fun one(xml: String, o: NdiPtz.Opts = NdiPtz.Opts()): PtzCmd? = NdiPtz.parse(xml, o).singleOrNull()
    // рядки — ті, що справді шле бібліотека NDI 6.1.1 (взято з петлі на ній, 06.12.2026)
    var c = one("""<ntk_ptz_pan_tilt_speed pan_speed="0.300000" tilt_speed="-0.200000"/>""")
    check("pan_speed +0.3 (ліворуч) → Drive(−0.3, −0.2)", (c as? PtzCmd.Drive)?.let { near(it.pan, -0.3f) && near(it.tilt, -0.2f) } == true, c.toString())
    c = one("""<ntk_ptz_pan_tilt_speed pan_speed="-1.000000" tilt_speed="1.000000"/>""")
    check("pan_speed −1 (праворуч), tilt +1 (вгору) → Drive(1, 1)", (c as? PtzCmd.Drive)?.let { near(it.pan, 1f) && near(it.tilt, 1f) } == true, c.toString())
    c = one("""<ntk_ptz_pan_tilt_speed pan_speed="0.500000" tilt_speed="0.500000"/>""", NdiPtz.Opts(flipPan = true, flipTilt = true))
    check("переворот напрямів: pan +0.5 → вправо, tilt +0.5 → вниз", (c as? PtzCmd.Drive)?.let { near(it.pan, 0.5f) && near(it.tilt, -0.5f) } == true, c.toString())
    c = one("""<ntk_ptz_pan_tilt_speed pan_speed="0.000000" tilt_speed="0.000000"/>""")
    check("нулі → стоп ручки", (c as? PtzCmd.Drive)?.let { it.pan == 0f && it.tilt == 0f } == true, c.toString())
    check("швидкість понад 1 обмежується", (one("""<ntk_ptz_pan_tilt_speed pan_speed="-3.0" tilt_speed="0"/>""") as? PtzCmd.Drive)?.pan == 1f)
    c = one("""<ntk_ptz_zoom_speed zoom_speed="0.500000"/>""")
    check("zoom_speed +0.5 (наближення) → Zoom tele 0.5", (c as? PtzCmd.Zoom)?.v == 0.5f, c.toString())
    check("zoom_speed −1 → wide", (one("""<ntk_ptz_zoom_speed zoom_speed="-1.000000"/>""") as? PtzCmd.Zoom)?.v == -1f)
    check("focus auto → AF одним натиском", one("""<ntk_ptz_focus mode="auto"/>""") == PtzCmd.FocusOnePush)
    c = one("""<ntk_ptz_focus mode="manual" distance="0.300000"/>""")
    check("focus manual 0.3 (0 — нескінченність) → положення 0.7 (0 — близько)", (c as? PtzCmd.FocusTo)?.let { near(it.pos, 0.7f) } == true, c.toString())
    c = one("""<ntk_ptz_focus_speed mode="manual" distance="-0.200000"/>""")
    check("focus_speed −0.2 (назовні) → Focus far 0.2", (c as? PtzCmd.Focus)?.let { near(it.v, 0.2f) } == true, c.toString())
    check("focus_speed +0.6 (досередини) → near", (one("""<ntk_ptz_focus_speed mode="manual" distance="0.600000"/>""") as? PtzCmd.Focus)?.let { near(it.v, -0.6f) } == true)
    check("preset store 3", one("""<ntk_ptz_store_preset index="3"/>""") == PtzCmd.PresetSet(3))
    check("preset recall 7 (швидкість не береться до уваги)", one("""<ntk_ptz_recall_preset index="7" speed="0.500000"/>""") == PtzCmd.PresetRecall(7))
    check("WB auto → один натиск", one("""<ntk_ptz_white_balance mode="auto"/>""") == PtzCmd.WbOnePush)
    check("WB one_shot → один натиск", one("""<ntk_ptz_white_balance mode="one_shot"/>""") == PtzCmd.WbOnePush)
    check("WB indoor → 3200 K, outdoor → 5600 K", one("""<ntk_ptz_white_balance mode="indoor"/>""") == PtzCmd.WbKelvin(3200) && one("""<ntk_ptz_white_balance mode="outdoor"/>""") == PtzCmd.WbKelvin(5600))
    c = one("""<ntk_ptz_white_balance mode="manual" red="0.900000" blue="0.100000"/>""")
    check("WB manual: багато червоного → тепліше (висока K, крок 50)", (c as? PtzCmd.WbKelvin)?.let { it.k in 8000..10000 && it.k % 50 == 0 } == true, c.toString())
    c = one("""<ntk_ptz_white_balance mode="manual" red="0.100000" blue="0.900000"/>""")
    check("WB manual: багато синього → холодніше (низька K)", (c as? PtzCmd.WbKelvin)?.let { it.k in 2500..4000 } == true, c.toString())
    check("exposure auto → авто-діафрагма", one("""<ntk_ptz_exposure mode="auto"/>""") == PtzCmd.IrisAuto)
    c = one("""<ntk_ptz_exposure mode="manual" value="0.500000"/>""")
    check("exposure manual value → лише діафрагма", (c as? PtzCmd.ExposureTo)?.let { it.iris == 0.5f && it.gain == null && it.shutter == null } == true, c.toString())
    c = one("""<ntk_ptz_exposure mode="manual" value="0.500000" gain="0.250000" shutter="0.750000"/>""")
    check("exposure manual v2 → діафрагма, підсилення, витримка", (c as? PtzCmd.ExposureTo)?.let { it.iris == 0.5f && it.gain == 0.25f && it.shutter == 0.75f } == true, c.toString())
    check("абсолютний pan/tilt — «не вміє»", one("""<ntk_ptz_pan_tilt pan="0.100000" tilt="0.200000"/>""") is PtzCmd.Unsupported)
    check("зум у положення 0,4 (0 — найближче) → 0,6", (one("""<ntk_ptz_zoom zoom="0.400000"/>""") as? PtzCmd.ZoomTo)?.let { near(it.pos, 0.6f) } == true)
    check("зіпсований елемент (немає tilt_speed) → не розібрано", one("""<ntk_ptz_pan_tilt_speed pan_speed="0.3"/>""") is PtzCmd.Unsupported)
    check("число не число → не розібрано", one("""<ntk_ptz_zoom_speed zoom_speed="abc"/>""") is PtzCmd.Unsupported)
    check("невідомий елемент ntk_ptz_… → «невідома команда»", (one("""<ntk_ptz_dance beat="3"/>""") as? PtzCmd.Unsupported)?.what?.contains("невідома") == true)
    check("чужі метадані (тally) не стають командами", NdiPtz.parse("""<ndi_tally_echo on_program="true" on_preview="false"/>""").isEmpty())
    check("порожній рядок — нічого", NdiPtz.parse("").isEmpty())
    val two = NdiPtz.parse("""<ntk_ptz_zoom_speed zoom_speed="0.1"/><ntk_ptz_focus mode="auto"/>""")
    check("два елементи в одному повідомленні → дві команди", two.size == 2 && two[0] is PtzCmd.Zoom && two[1] == PtzCmd.FocusOnePush, two.toString())
    check("зайві пробіли й лапки не заважають", (one("""<ntk_ptz_pan_tilt_speed  pan_speed = "0.25"   tilt_speed="0" />""") as? PtzCmd.Drive)?.pan == -0.25f)
}

// ------------------------------------------------------------------------------------------------ Г. ONVIF
private const val NS_DEV = "http://www.onvif.org/ver10/device/wsdl"
private const val NS_MED = "http://www.onvif.org/ver10/media/wsdl"
private const val NS_PTZ = "http://www.onvif.org/ver20/ptz/wsdl"
private const val NS_IMG = "http://www.onvif.org/ver20/imaging/wsdl"
private fun soap(ns: String, body: String) = """<?xml version="1.0" encoding="UTF-8"?><s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope" xmlns:x="$ns" xmlns:tt="http://www.onvif.org/ver10/schema">""" +
    """<s:Header><Security s:mustUnderstand="1"><UsernameToken><Username>admin</Username><Password Type="x">any</Password></UsernameToken></Security></s:Header><s:Body>$body</s:Body></s:Envelope>"""
private fun post(port: Int, path: String, xml: String, expect100: Boolean = false): Pair<Int, String> {
    Socket("127.0.0.1", port).use { s ->
        s.soTimeout = 3000
        val body = xml.toByteArray(Charsets.UTF_8)
        val o = s.getOutputStream(); val i = s.getInputStream()
        o.write(("POST $path HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/soap+xml; charset=utf-8\r\n" + (if (expect100) "Expect: 100-continue\r\n" else "") + "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray()); o.flush()
        if (expect100) Thread.sleep(50)
        o.write(body); o.flush()
        val all = String(i.readBytes(), Charsets.UTF_8)
        var rest = all
        if (rest.startsWith("HTTP/1.1 100")) rest = rest.substringAfter("\r\n\r\n")
        val code = rest.substringAfter(' ').substringBefore(' ').toIntOrNull() ?: 0
        return code to rest.substringAfter("\r\n\r\n")
    }
}

private class OnvifRec : OnvifHost {
    var base = 0; var fp = false; var ft = false
    val lines = CopyOnWriteArrayList<String>()
    val from = CopyOnWriteArrayList<String>()
    override val uuid = "5f0b2c1e-0000-4000-8000-0123456789ab"
    override val appVersion = "t"
    override fun streamUrl(ip: String) = RtspHost.url(ip)
    override fun presetBase() = base
    override fun flipPan() = fp
    override fun flipTilt() = ft
    override fun alive(from: String) { this.from += from }
    override fun log(from: String, text: String, ok: Boolean, ask: Boolean) { lines += "$text|$ok" }
}

private fun partOnvif() {
    println("— Г. ONVIF: пошук камер і SOAP-запити пульта (127.0.0.1, без оголошення в мережі) —")
    val rec = Rec(); val h = OnvifRec()
    val srv = OnvifServer(rec, h)
    srv.start(listOf(48899, 48880), false)
    check("ONVIF слухає ${srv.opened}", srv.opened == listOf("HTTP 48899", "HTTP 48880") && srv.failed.isEmpty() && srv.httpPort == 48899, srv.failed.toString())

    // пошук камер (WS-Discovery): те, що шлють пульти й NVR
    val probe = """<?xml version="1.0" encoding="UTF-8"?><e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope" xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing" xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery" xmlns:dn="http://www.onvif.org/ver10/network/wsdl">""" +
        """<e:Header><w:MessageID>uuid:11112222-3333-4444-5555-666677778888</w:MessageID><w:To e:mustUnderstand="true">urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To><w:Action e:mustUnderstand="true">http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action></e:Header>""" +
        """<e:Body><d:Probe><d:Types>dn:NetworkVideoTransmitter</d:Types></d:Probe></e:Body></e:Envelope>"""
    val pm = srv.probeReply(probe, "192.168.1.50")
    check("Probe камер → ProbeMatches з нашою адресою й тим самим номером запиту", pm != null && pm.contains("ProbeMatches") && pm.contains("http://192.168.1.50:48899/onvif/device_service") &&
        pm.contains("uuid:11112222-3333-4444-5555-666677778888") && pm.contains("onvif://www.onvif.org/name/BMPCC_Control") && MiniXml.parse(pm) != null, pm?.take(200) ?: "null")
    check("Probe без типів (шукають усе) → відповідаємо", srv.probeReply(probe.replace("<d:Types>dn:NetworkVideoTransmitter</d:Types>", ""), "192.168.1.50") != null)
    check("Probe принтерів / Windows → мовчимо", srv.probeReply(probe.replace("dn:NetworkVideoTransmitter", "wsdp:Device").replace("http://www.onvif.org/ver10/network/wsdl", "http://schemas.xmlsoap.org/ws/2006/02/devprof"), "192.168.1.50") == null)
    check("сміття замість XML → мовчимо", srv.probeReply("Probe <<<<", "192.168.1.50") == null)

    var r = post(48899, "/onvif/device_service", soap(NS_DEV, "<x:GetSystemDateAndTime/>"))
    check("GetSystemDateAndTime → 200, дата UTC", r.first == 200 && r.second.contains("<tt:UTCDateTime>"), r.second.take(120))
    r = post(48899, "/onvif/device_service", soap(NS_DEV, "<x:GetCapabilities><x:Category>All</x:Category></x:GetCapabilities>"), expect100 = true)
    check("GetCapabilities (з Expect: 100-continue) → адреси служб на тій же адресі й порту", r.first == 200 && r.second.contains("http://127.0.0.1:48899/onvif/media_service") && r.second.contains("http://127.0.0.1:48899/onvif/ptz_service"), r.second.take(200))
    r = post(48880, "/onvif/device_service", soap(NS_DEV, "<x:GetDeviceInformation/>"))
    check("GetDeviceInformation (другий порт)", r.first == 200 && r.second.contains("BMPCC Control"), r.second.take(200))
    for (op in listOf("GetServices", "GetScopes", "GetNetworkInterfaces", "GetHostname", "GetUsers", "GetNetworkProtocols")) {
        r = post(48899, "/onvif/device_service", soap(NS_DEV, "<x:$op/>"))
        check("$op → 200 і правильний XML", r.first == 200 && r.second.contains("${op}Response") && MiniXml.parse(r.second) != null, r.second.take(160))
    }
    r = post(48899, "/onvif/media_service", soap(NS_MED, "<x:GetProfiles/>"))
    check("GetProfiles → два профілі з PTZ", r.first == 200 && r.second.contains("token=\"main\"") && r.second.contains("token=\"sub\"") && r.second.contains("PTZConfiguration") && MiniXml.parse(r.second) != null, r.second.take(200))
    r = post(48899, "/onvif/media_service", soap(NS_MED, "<x:GetStreamUri><x:ProfileToken>main</x:ProfileToken></x:GetStreamUri>"))
    check("GetStreamUri → rtsp://127.0.0.1:8554/live", r.first == 200 && r.second.contains("<tt:Uri>rtsp://127.0.0.1:8554/live</tt:Uri>"), r.second.take(300))
    for (op in listOf("GetVideoSources", "GetVideoSourceConfigurations", "GetVideoEncoderConfigurations", "GetVideoEncoderConfigurationOptions")) {
        r = post(48899, "/onvif/media_service", soap(NS_MED, "<x:$op/>"))
        check("$op → 200", r.first == 200 && r.second.contains("${op}Response") && MiniXml.parse(r.second) != null, r.second.take(160))
    }
    for (op in listOf("GetNodes", "GetConfigurations", "GetConfigurationOptions")) {
        r = post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:$op/>"))
        check("PTZ $op → 200", r.first == 200 && r.second.contains("${op}Response") && MiniXml.parse(r.second) != null, r.second.take(160))
    }

    // рух ручкою: ліворуч-вгору на половину, зум tele
    var n0 = rec.got.size
    r = post(48899, "/onvif/ptz_service", soap(NS_PTZ, """<x:ContinuousMove><x:ProfileToken>main</x:ProfileToken><x:Velocity><tt:PanTilt x="-0.5" y="0.25"/><tt:Zoom x="0.7"/></x:Velocity></x:ContinuousMove>"""))
    val mv = rec.got.drop(n0)
    check("ContinuousMove → Drive(−0.5, 0.25) + Zoom 0.7", r.first == 200 && mv.size == 2 && (mv[0] as? PtzCmd.Drive)?.let { near(it.pan, -0.5f) && near(it.tilt, 0.25f) } == true && (mv[1] as? PtzCmd.Zoom)?.let { near(it.v, 0.7f) } == true, mv.toString())
    n0 = rec.got.size
    post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:Stop><x:ProfileToken>main</x:ProfileToken><x:PanTilt>true</x:PanTilt><x:Zoom>false</x:Zoom></x:Stop>"))
    check("Stop лише PanTilt → Drive(0,0), зум не чіпаємо", rec.got.drop(n0).let { it.size == 1 && (it[0] as? PtzCmd.Drive)?.let { d -> d.pan == 0f && d.tilt == 0f } == true }, rec.got.drop(n0).toString())
    n0 = rec.got.size
    post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:Stop><x:ProfileToken>main</x:ProfileToken></x:Stop>"))
    check("Stop без полів → і голова, і зум", rec.got.drop(n0).let { it.size == 2 && it[0] is PtzCmd.Drive && it[1] is PtzCmd.Zoom }, rec.got.drop(n0).toString())
    h.fp = true; n0 = rec.got.size
    post(48899, "/onvif/ptz_service", soap(NS_PTZ, """<x:ContinuousMove><x:ProfileToken>main</x:ProfileToken><x:Velocity><tt:PanTilt x="0.5" y="0"/></x:Velocity></x:ContinuousMove>"""))
    check("«навпаки» панорама: x=+0.5 → pan −0.5; без Zoom — зум не чіпаємо", rec.got.drop(n0).let { it.size == 1 && (it[0] as? PtzCmd.Drive)?.let { d -> near(d.pan, -0.5f) } == true }, rec.got.drop(n0).toString())
    h.fp = false
    n0 = rec.got.size
    post(48899, "/onvif/ptz_service", soap(NS_PTZ, """<x:ContinuousMove><x:ProfileToken>main</x:ProfileToken><x:Velocity><tt:PanTilt x="1" y="0"/></x:Velocity><x:Timeout>PT0.4S</x:Timeout></x:ContinuousMove>"""))
    Thread.sleep(900)
    post(48899, "/onvif/ptz_service", soap(NS_PTZ, """<x:ContinuousMove><x:ProfileToken>main</x:ProfileToken><x:Velocity><tt:PanTilt x="1" y="0"/></x:Velocity><x:Timeout>PT0.6S</x:Timeout></x:ContinuousMove>"""))
    post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:GotoPreset><x:ProfileToken>main</x:ProfileToken><x:PresetToken>3</x:PresetToken></x:GotoPreset>")); Thread.sleep(1000)
    val lateStop = rec.last() != PtzCmd.PresetRecall(3); val tail0 = rec.got.takeLast(3).toString()
    n0 = rec.got.size; post(48899, "/onvif/ptz_service", soap(NS_PTZ, """<x:ContinuousMove><x:ProfileToken>main</x:ProfileToken><x:Velocity><tt:PanTilt x="1" y="0"/></x:Velocity><x:Timeout>PT0.4S</x:Timeout></x:ContinuousMove>""")); Thread.sleep(800)
    check("пресет викликали, поки Timeout руху не минув, — «стоп» від нього пресета вже не обриває", !lateStop, tail0)
    check("ContinuousMove з Timeout → сам зупиняється", rec.got.drop(n0).let { it.size == 3 && (it[1] as? PtzCmd.Drive)?.pan == 0f && it[2] is PtzCmd.Zoom }, rec.got.drop(n0).toString())

    // пресети: перелік за нумерацією, виклик, збереження, відмова
    r = post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:GetPresets><x:ProfileToken>main</x:ProfileToken></x:GetPresets>"))
    check("GetPresets: 10 пресетів з 0", r.second.split("<tptz:Preset ").size == 11 && r.second.contains("token=\"0\"") && r.second.contains("token=\"9\""), r.second.take(300))
    h.base = 1
    r = post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:GetPresets><x:ProfileToken>main</x:ProfileToken></x:GetPresets>"))
    check("нумерація з 1: токени 1…10", r.second.contains("token=\"10\"") && !r.second.contains("token=\"0\""), r.second.take(300))
    h.base = 0
    post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:GotoPreset><x:ProfileToken>main</x:ProfileToken><x:PresetToken>3</x:PresetToken></x:GotoPreset>"))
    check("GotoPreset 3 → виклик", rec.last() == PtzCmd.PresetRecall(3), rec.last().toString())
    r = post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:SetPreset><x:ProfileToken>main</x:ProfileToken><x:PresetName>Preset 4</x:PresetName></x:SetPreset>"))
    check("SetPreset без токена, номер у назві → зберегти 4", r.first == 200 && rec.last() == PtzCmd.PresetSet(4) && r.second.contains("<tptz:PresetToken>4</tptz:PresetToken>"), r.second.take(300))
    rec.reject = "збереження вимкнено"
    r = post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:SetPreset><x:ProfileToken>main</x:ProfileToken><x:PresetToken>5</x:PresetToken></x:SetPreset>"))
    check("SetPreset відхилено → SOAP Fault з причиною", r.first == 500 && r.second.contains("Fault") && r.second.contains("збереження вимкнено"), "${r.first} ${r.second.take(300)}")
    rec.reject = null
    post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:RemovePreset><x:ProfileToken>main</x:ProfileToken><x:PresetToken>5</x:PresetToken></x:RemovePreset>"))
    check("RemovePreset → скинути 5", rec.last() == PtzCmd.PresetReset(5), rec.last().toString())
    r = post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:GetStatus><x:ProfileToken>main</x:ProfileToken></x:GetStatus>"))
    check("GetStatus: положення голови (12.5° → 0.069) і зум 0.5", r.first == 200 && r.second.contains("x=\"0.069\"") && r.second.contains("<tt:Zoom x=\"0.500\""), r.second.take(300))
    r = post(48899, "/onvif/ptz_service", soap(NS_PTZ, """<x:AbsoluteMove><x:ProfileToken>main</x:ProfileToken><x:Position><tt:PanTilt x="0" y="0"/></x:Position></x:AbsoluteMove>"""))
    check("AbsoluteMove → чесна відмова", r.first == 500 && r.second.contains("ActionNotSupported"), r.second.take(300))
    fun zoomAbs(op: String, tag: String, x: String) = post(48899, "/onvif/ptz_service", soap(NS_PTZ, """<x:$op><x:ProfileToken>main</x:ProfileToken><x:$tag><tt:Zoom x="$x"/></x:$tag></x:$op>"""))
    fun spaces() = post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:GetNodes/>")).second
    check("зум у положення не вміємо → не оголошуємо й чесно відмовляємо", zoomAbs("AbsoluteMove", "Position", "0.7").first == 500 && !spaces().contains("AbsoluteZoomPositionSpace"))
    val inf1 = rec.inf; rec.inf = inf1.copy(zoomTo = true, zoomKnown = true, focusKnown = true, zoomMoving = true, focusMoving = true)
    r = zoomAbs("AbsoluteMove", "Position", "0.7"); check("AbsoluteMove із зумом 0,7 → зум у положення", r.first == 200 && (rec.last() as? PtzCmd.ZoomTo)?.let { near(it.pos, 0.7f) } == true, "${r.first} ${rec.last()}")
    r = zoomAbs("RelativeMove", "Translation", "-0.2"); check("RelativeMove із зумом −0,2 від 0,5 → 0,3", r.first == 200 && (rec.last() as? PtzCmd.ZoomTo)?.let { near(it.pos, 0.3f) } == true, "${r.first} ${rec.last()}")
    check("можливості: зум у положення й на стільки оголошено", spaces().let { it.contains("AbsoluteZoomPositionSpace") && it.contains("RelativeZoomTranslationSpace") })
    r = post(48899, "/onvif/ptz_service", soap(NS_PTZ, "<x:GetStatus><x:ProfileToken>main</x:ProfileToken></x:GetStatus>"))
    check("GetStatus: зум їде, голова стоїть", r.second.contains("<tt:PanTilt>IDLE</tt:PanTilt><tt:Zoom>MOVING</tt:Zoom>"), r.second.takeLast(400))
    post(48899, "/onvif/imaging_service", soap(NS_IMG, "<x:Move><x:VideoSourceToken>vs0</x:VideoSourceToken><x:Focus><tt:Relative><tt:Distance>0.3</tt:Distance></tt:Relative></x:Focus></x:Move>"))
    check("imaging Move Relative +0,3 від 0,25 → фокус у положення 0,55", (rec.last() as? PtzCmd.FocusTo)?.let { near(it.pos, 0.55f) } == true, rec.last().toString())
    r = post(48899, "/onvif/imaging_service", soap(NS_IMG, "<x:GetStatus><x:VideoSourceToken>vs0</x:VideoSourceToken></x:GetStatus>")); check("imaging GetStatus: фокус їде", r.second.contains("<tt:MoveStatus>MOVING</tt:MoveStatus>"), r.second.takeLast(300))
    rec.inf = inf1

    // фокус, діафрагма (imaging)
    post(48899, "/onvif/imaging_service", soap(NS_IMG, "<x:Move><x:VideoSourceToken>vs0</x:VideoSourceToken><x:Focus><tt:Continuous><tt:Speed>-0.6</tt:Speed></tt:Continuous></x:Focus></x:Move>"))
    check("imaging Move Continuous → фокус near 0.6", (rec.last() as? PtzCmd.Focus)?.let { near(it.v, -0.6f) } == true, rec.last().toString())
    post(48899, "/onvif/imaging_service", soap(NS_IMG, "<x:Stop><x:VideoSourceToken>vs0</x:VideoSourceToken></x:Stop>"))
    check("imaging Stop → фокус стоп", rec.last() == PtzCmd.Focus(0f), rec.last().toString())
    post(48899, "/onvif/imaging_service", soap(NS_IMG, "<x:Move><x:VideoSourceToken>vs0</x:VideoSourceToken><x:Focus><tt:Absolute><tt:Position>0.8</tt:Position></tt:Absolute></x:Focus></x:Move>"))
    check("imaging Move Absolute → фокус у положення 0.8", (rec.last() as? PtzCmd.FocusTo)?.let { near(it.pos, 0.8f) } == true, rec.last().toString())
    r = post(48899, "/onvif/imaging_service", soap(NS_IMG, "<x:GetImagingSettings><x:VideoSourceToken>vs0</x:VideoSourceToken></x:GetImagingSettings>"))
    check("GetImagingSettings → 200", r.first == 200 && r.second.contains("<tt:Iris>0.500</tt:Iris>"), r.second.take(300))
    rec.inf = rec.inf.copy(irisPart = 0.8f, gainPart = 0.25f)
    r = post(48899, "/onvif/imaging_service", soap(NS_IMG, "<x:GetImagingSettings><x:VideoSourceToken>vs0</x:VideoSourceToken></x:GetImagingSettings>"))
    check("GetImagingSettings: справжні діафрагма й підсилення камери", r.second.contains("<tt:Iris>0.800</tt:Iris>") && r.second.contains("<tt:Gain>0.250</tt:Gain>"), r.second.take(300))
    rec.inf = rec.inf.copy(irisPart = 0.5f, gainPart = 0.5f)
    post(48899, "/onvif/imaging_service", soap(NS_IMG, "<x:GetImagingSettings><x:VideoSourceToken>vs0</x:VideoSourceToken></x:GetImagingSettings>"))
    n0 = rec.got.size
    post(48899, "/onvif/imaging_service", soap(NS_IMG, "<x:SetImagingSettings><x:VideoSourceToken>vs0</x:VideoSourceToken><x:ImagingSettings><tt:Exposure><tt:Mode>MANUAL</tt:Mode><tt:Iris>0.5</tt:Iris><tt:Gain>0.5</tt:Gain></tt:Exposure></x:ImagingSettings></x:SetImagingSettings>"))
    check("записали назад те, що прочитали → камеру не чіпаємо", rec.got.size == n0, rec.got.drop(n0).toString())
    post(48899, "/onvif/imaging_service", soap(NS_IMG, "<x:SetImagingSettings><x:VideoSourceToken>vs0</x:VideoSourceToken><x:ImagingSettings><tt:Exposure><tt:Mode>MANUAL</tt:Mode><tt:Iris>0.7</tt:Iris><tt:Gain>0.5</tt:Gain></tt:Exposure></x:ImagingSettings></x:SetImagingSettings>"))
    check("нова діафрагма → лише діафрагма", (rec.last() as? PtzCmd.ExposureTo)?.let { near(it.iris ?: -1f, 0.7f) && it.gain == null } == true, rec.last().toString())
    post(48899, "/onvif/imaging_service", soap(NS_IMG, "<x:SetImagingSettings><x:VideoSourceToken>vs0</x:VideoSourceToken><x:ImagingSettings><tt:Focus><tt:AutoFocusMode>AUTO</tt:AutoFocusMode></tt:Focus></x:ImagingSettings></x:SetImagingSettings>"))
    check("AutoFocusMode AUTO → AF одним натиском", rec.last() == PtzCmd.FocusOnePush, rec.last().toString())

    r = post(48899, "/onvif/device_service", "not xml at all")
    check("не XML → 400, без падіння", r.first == 400, "${r.first}")
    r = post(48899, "/onvif/events_service", soap("http://www.onvif.org/ver10/events/wsdl", "<x:CreatePullPointSubscription/>"))
    check("події (не вміємо) → чесна відмова", r.first == 500 && r.second.contains("Fault"), "${r.first}")
    check("журнал і адреса пульта записані", h.lines.any { it.contains("ONVIF GetProfiles") } && h.lines.any { it.contains("вліво 50 %") } && h.from.contains("127.0.0.1"), h.lines.take(6).toString())

    srv.stop()
    val dead = try { post(48899, "/onvif/device_service", soap(NS_DEV, "<x:GetHostname/>")); false } catch (e: Exception) { true }
    check("після зупинки порт закритий", dead)
}

// ------------------------------------------------------------------------------------------------ Б. повний ланцюг з імітатором моста
private val MOCK = System.getProperty("bmpcc.mock") ?: "127.0.0.1:8799"
private fun get(path: String): String = try { URL("http://$MOCK$path").readText() } catch (e: Exception) { "" }
private fun mockHead(): String = get("/api/mockhead")
private fun num(json: String, key: String): Double? = Regex("\"$key\":\\s*(-?[0-9.]+)").find(json)?.groupValues?.get(1)?.toDoubleOrNull()

private class MemPrefs : Prefs {
    private val m = HashMap<String, String>()
    override fun get(key: String) = m[key]
    override fun set(key: String, value: String) { m[key] = value }
}

private val fileLog = CopyOnWriteArrayList<String>()
private fun partB() {
    println("— Б. Повний ланцюг: пульт → PtzLink → HeadCtl/Bridge → імітатор моста —")
    val log = mockHead()
    if (!log.trim().startsWith("[")) { println("  імітатор моста на $MOCK не відповідає — частину Б пропущено (запуск: node clients/tools/mock-bridge.mjs)"); return }
    val mocklog0 = get("/api/mocklog")
    if (!mocklog0.trim().startsWith("[")) { println("  за адресою $MOCK не імітатор (немає /api/mocklog) — частину Б пропущено"); return }

    System.setProperty("java.awt.headless", "true")
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val prefs = MemPrefs()
    val b = Bridge(scope, prefs)
    b.connect(MOCK)
    b.start()
    val st = AppState(b, prefs, scope, true)
    var t = 0
    while (t < 100 && !(b.online && b.info.ble == "connected")) { Thread.sleep(100); t++ }
    check("міст-імітатор на зв’язку, камера «підключена»", b.online && b.info.ble == "connected", "online=${b.online} ble=${b.info.ble}")
    if (!b.online) return

    ua.bmpcc.control.ui.PtzLog.sink = { fileLog.add(it) }
    val link = st.ptz
    // частину Б можна пускати шматками водночас (-Dbmpcc.sec=cam|fz|pre|dog|ndi): кожен зі своїм імітатором і своїми портами
    val only = System.getProperty("bmpcc.sec"); val o = MOCK.substringAfter(':').toInt() % 100 * 3; fun want(n: String) = only == null || n == only
    val P = 45481 + o
    link.udpPorts = listOf(P, 45359 + o); link.tcpPorts = listOf(46779 + o)
    link.switchOn(true)
    Thread.sleep(300)
    check("PtzLink слухає ${link.opened}", link.opened.size == 3 && link.failed.isEmpty(), link.failed.toString())
    link.setDog(0)
    var r1b: List<String>

    var t0 = System.currentTimeMillis()
    fun since(cat: Int, param: Int): Int = Regex("\\{\"t\":(\\d+),\"cat\":$cat,\"param\":$param,").findAll(get("/api/mocklog")).count { (it.groupValues[1].toLongOrNull() ?: 0L) >= t0 }
    /** Останнє значення, яке камера отримала після t0 (fixed16, як зум 0.9). */
    fun lastCam(cat: Int, param: Int): Double? = Regex("\\{\"t\":(\\d+),\"cat\":$cat,\"param\":$param,\"op\":\\d+,\"hex\":\"([0-9a-f]{4})\"").findAll(get("/api/mocklog"))
        .filter { (it.groupValues[1].toLongOrNull() ?: 0L) >= t0 }.lastOrNull()?.groupValues?.get(2)?.let { h -> ((h.substring(2).toInt(16) shl 8) or h.substring(0, 2).toInt(16)).toShort() / 2048.0 }
    fun waitFor(ms: Long, ok: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(100) }; return ok() }
    val idle = { get("/api/ptz").contains("\"active\":false") }
    fun focusN() = since(0, 0)
    fun cnt(cat: Int, param: Int) = since(cat, param)
    fun focusAsk(): Double? = udp(P, hx("81 09 04 48 FF"), 1).firstOrNull()?.split(" ")?.let { b ->
        if (b.size == 7 && b[0] == "90" && b[1] == "50") (b.subList(2, 6).fold(0) { a, x -> a * 16 + (x.toInt(16) and 15) }).let { v -> (0xF000 - v) / 57344.0 } else null }
    fun ptzV(k: Int): Double? = Regex("\"v\":\\[(-?[0-9.]+),(-?[0-9.]+)").find(get("/api/ptz"))?.groupValues?.get(1 + k)?.toDoubleOrNull()
    fun lensLog() = Regex("\\{[^{}]*\"type\":\"lens\"[^{}]*").findAll(mockHead()).map { it.value }.toList()
    fun pos(ax: String) = Regex("\"fz\":\\{.*?\"$ax\":(-?[0-9.]+)").find(get("/api/ptz"))?.groupValues?.get(1)?.toDoubleOrNull()
    fun lastMv(k: String) = Regex("\"type\":\"move\"[^}]*\"$k\":(-?[0-9.]+)").findAll(mockHead()).lastOrNull()?.groupValues?.get(1)?.toDoubleOrNull()
    if (want("cam")) run {
    // 1. ручка вправо-вгору на повну: у відповіді — ACK/завершення, на імітаторі — рух
    get("/api/mockhead?clear=1")
    val r1 = udp(P, hx("01 00 00 09 00 00 00 01 81 01 06 01 18 14 02 01 FF"), 2)
    check("рух: пульт отримав ACK і завершення", r1.size == 2, r1.toString())
    Thread.sleep(700)
    val mv = mockHead()
    check("рух: імітатор моста отримує pan>0 і tilt>0", Regex("\"type\":\"move\",\"pan\":0\\.\\d+,\"tilt\":0\\.\\d+").containsMatchIn(mv), mv.takeLast(160))
    val pan = Regex("\"type\":\"move\",\"pan\":(-?[0-9.]+)").findAll(mv).lastOrNull()?.groupValues?.get(1)?.toDoubleOrNull()
    check("рух: швидкість = ручка 100 % × «Швидкість» (60 %) → 0.6", pan != null && Math.abs(pan - 0.6) < 0.02, "pan=$pan")
    check("рух: голова йде", get("/api/ptz").contains("\"active\":true"), get("/api/ptz").take(200))

    // 2. стоп
    udp(P, hx("01 00 00 09 00 00 00 02 81 01 06 01 05 05 03 03 FF"), 2)
    Thread.sleep(500)
    check("стоп: імітатор бачить «stop», голова стоїть", mockHead().contains("\"type\":\"stop\"") && get("/api/ptz").contains("\"active\":false"), get("/api/ptz").take(160))

    // 3. зум: блока FZ-1 немає → крутить камера (0.9, швидкість — частка «Швидкості»). Назва об’єктива — з меж моста: у цього
    // LUMIX моторного зуму за назвою немає, про це один раз пишемо в журнал.
    check("назва об’єктива відома (з меж моста)", waitFor(7000) { st.lens.name?.startsWith("LUMIX") == true }, "${st.lens.name}")
    udp(P, hx("81 01 04 07 27 FF"), 2); Thread.sleep(500)
    val zCam = lastCam(0, 9)
    check("зум tele 7 без FZ-1 → камера 0.9 ≈ +0.6, мосту zoom не йде", zCam != null && Math.abs(zCam - 0.6) < 0.01 && idle(), "0.9=$zCam ${get("/api/ptz").take(160)}")
    check("у журналі — «за назвою в об’єктива немає моторного зуму»", link.events.any { it.text.contains(s("ptz_no_powerzoom")) }, link.events.take(3).toString())
    udp(P, hx("81 01 04 07 00 FF"), 2); Thread.sleep(500)
    check("зум: стоп → камера 0.9 = 0", lastCam(0, 9) == 0.0, "${lastCam(0, 9)}")

    // 4. ручка + зум разом, ручку відпустили — зум триває
    t0 = System.currentTimeMillis()
    udp(P, hx("81 01 04 07 25 FF"), 2); udp(P, hx("81 01 06 01 0C 0A 02 03 FF"), 2); Thread.sleep(350)
    udp(P, hx("81 01 06 01 05 05 03 03 FF"), 2); Thread.sleep(500)
    check("зум триває після відпускання ручки (камері не йшов 0), голова стоїть", lastCam(0, 9)?.let { it > 0.1 } == true && idle(), "0.9=${lastCam(0, 9)} ${get("/api/ptz").take(160)}")
    udp(P, hx("81 01 04 07 00 FF"), 2); Thread.sleep(400)
    check("усе стоїть", lastCam(0, 9) == 0.0 && idle(), "0.9=${lastCam(0, 9)} ${get("/api/ptz").take(160)}")

    // 5. фокус far (змінна швидкість 7) — відносні кроки камері, поки тримають; стоп — і кроки припиняються
    val f0 = focusN()
    udp(P, hx("81 01 04 08 27 FF"), 2); Thread.sleep(650)
    udp(P, hx("81 01 04 08 00 FF"), 2); Thread.sleep(300)
    val f1 = focusN()
    check("фокус far: камера отримала кроки (≥3)", f1 - f0 >= 3, "було $f0 стало $f1")
    Thread.sleep(500)
    check("фокус: після «стоп» кроків більше немає", focusN() == f1, "${focusN()} vs $f1")

    // 6. діафрагма, AF, баланс білого
    t0 = System.currentTimeMillis()
    val i0 = 0; val a0 = 0; val w0 = 0; val ai0 = 0
    udp(P, hx("81 01 04 0B 02 FF"), 2); Thread.sleep(400)
    udp(P, hx("81 01 04 18 01 FF"), 2); udp(P, hx("81 01 04 10 05 FF"), 2); udp(P, hx("81 01 04 39 00 FF"), 2); Thread.sleep(500)
    check("діафрагма up → команда 0.3 камері", cnt(0, 3) > i0, "${cnt(0, 3)} vs $i0")
    check("AF одним натиском → 0.1", cnt(0, 1) > a0)
    check("WB одним натиском → 1.3", cnt(1, 3) > w0)
    check("AE auto → авто-діафрагма 0.5", cnt(0, 5) > ai0)

    // 6а. кнопка AUTO FOCUS пульта: «авто» і перемикач фокусують камеру, «ручний» — ні
    t0 = System.currentTimeMillis(); udp(P, hx("81 01 04 38 02 FF"), 2); Thread.sleep(400)
    check("AUTO FOCUS (38 02) → камері AF 0.1", since(0, 1) == 1, "${since(0, 1)}")
    t0 = System.currentTimeMillis(); udp(P, hx("81 01 04 38 03 FF"), 2); Thread.sleep(400)
    check("ручний фокус (38 03) → AF не запускається", since(0, 1) == 0, "${since(0, 1)}")
    t0 = System.currentTimeMillis(); udp(P, hx("81 01 04 38 10 FF"), 2); Thread.sleep(400)
    check("перемикач AF/MF (38 10) → AF", since(0, 1) == 1, "${since(0, 1)}")
    // швидкий щелчок ручки фокуса: «далі» й «стоп» одним пакетом — крок камері все одно йде
    t0 = System.currentTimeMillis(); udp(P, hx("81 01 04 08 02 FF 81 01 04 08 00 FF"), 4); Thread.sleep(500)
    check("щелчок фокуса (far+stop разом) → камера отримала крок", since(0, 0) == 1, "${since(0, 0)}")
    // ручки експозиції й балансу білого (імітатор тримає стан між запусками — спершу виставляємо ISO щаблем 15 = 3200)
    waitFor(5000) { b.num(1, 14) != null && b.num(1, 12) != null && b.num(1, 2, 0) != null }
    udp(P, hx("81 01 04 4C 00 00 00 0F FF"), 2); Thread.sleep(400)
    check("gain напряму 15 → ISO 3200", b.num(1, 14) == 3200.0, "${b.num(1, 14)}")
    udp(P, hx("81 01 04 0C 02 FF"), 2); Thread.sleep(400)
    check("gain + → ISO 3200 → 4000", b.num(1, 14) == 4000.0, "${b.num(1, 14)}")
    udp(P, hx("81 01 04 0C 03 FF"), 2); Thread.sleep(400)
    check("gain − → ISO назад 3200", b.num(1, 14) == 3200.0, "${b.num(1, 14)}")
    udp(P, hx("81 01 04 4C 00 00 00 09 FF"), 2); Thread.sleep(400)
    check("gain напряму 9 → ISO 800", b.num(1, 14) == 800.0, "${b.num(1, 14)}")
    check("запит gain тепер 9", udp(P, hx("81 09 04 4C FF"), 1) == listOf("90 50 00 00 00 09 FF"))
    val sh0 = b.num(1, 12) ?: 0.0
    udp(P, hx("81 01 04 0A 02 FF"), 2); Thread.sleep(400)
    val sh1 = b.num(1, 12)
    check("shutter + → коротша витримка", sh1 != null && sh1 > sh0, "$sh0 → $sh1")
    udp(P, hx("81 01 04 0A 03 FF"), 2); Thread.sleep(400)
    check("shutter − → назад", b.num(1, 12) == sh0, "$sh0 → ${b.num(1, 12)}")
    val k0 = b.num(1, 2, 0) ?: 0.0                                     // імітатор тримає стан між запусками
    udp(P, hx("81 01 04 03 02 FF"), 2); Thread.sleep(400)
    check("red + → тепліше на крок (+50 K)", b.num(1, 2, 0) == k0 + 50, "$k0 → ${b.num(1, 2, 0)}")
    udp(P, hx("81 01 04 04 02 FF"), 2); Thread.sleep(400)
    check("blue + → холодніше на крок (−50 K)", b.num(1, 2, 0) == k0, "${b.num(1, 2, 0)}")
    check("відтінок при цьому не змінився", b.num(1, 2, 1) == 0.0, "${b.num(1, 2, 1)}")
    t0 = System.currentTimeMillis(); udp(P, hx("81 01 04 4B 00 00 00 09 FF"), 2); Thread.sleep(400)
    check("iris напряму → команда 0.3 камері", since(0, 3) >= 1, "${since(0, 3)}")

    }
    if (want("fz")) run {
    // 6б. блок FZ-1 на об’єктиві: фокус пульта — йому (рух моста з focus), камера кроків не отримує; «фокус у положення» —
    // /api/ptz/lens; запит фокуса — положення кільця блока. Екрана «Управління» немає: стан PtzLink підтягує сам.
    get("/api/mockfz?on=1&fw=3&ver=3.0.0&mode=0")
    check("FZ-1: PtzLink сам дізнався про блок (стан підтягнуто без екрана)", waitFor(7000) { st.head.fzPresent }, st.head.fz.toString())
    get("/api/mockhead?clear=1"); t0 = System.currentTimeMillis()
    udp(P, hx("81 01 04 08 27 FF"), 2); Thread.sleep(650)
    val fzMv = Regex("\"type\":\"move\"[^}]*\"focus\":(-?[0-9.]+)").findAll(mockHead()).lastOrNull()?.groupValues?.get(1)?.toDoubleOrNull()
    check("FZ-1: фокус far 7 → міст отримує рух із focus = +1 (швидкість обмежує сам блок)", fzMv != null && Math.abs(fzMv - 1.0) < 0.03, mockHead().takeLast(220))
    check("FZ-1: камера кроків фокуса не отримала", since(0, 0) == 0, "${since(0, 0)}")
    udp(P, hx("81 01 04 08 00 FF"), 2); Thread.sleep(500)
    check("FZ-1: фокус стоп → усе стоїть", get("/api/ptz").contains("\"active\":false"), get("/api/ptz").take(200))
    udp(P, hx("81 01 04 08 37 FF"), 2); udp(P, hx("81 01 04 07 27 FF"), 2); Thread.sleep(400)
    udp(P, hx("81 01 04 07 00 FF"), 2); Thread.sleep(400)
    val st6 = get("/api/ptz")
    check("FZ-1: фокус near + зум, зум відпустили — фокус іде далі", st6.contains("\"active\":true") && Regex("\"v\":\\[0(?:\\.0+)?,-(?:0\\.\\d|1)").containsMatchIn(st6), st6.takeLast(320))
    udp(P, hx("81 01 04 08 00 FF"), 2); Thread.sleep(500)
    check("FZ-1: відпустили й фокус — усе стоїть", get("/api/ptz").contains("\"active\":false"), get("/api/ptz").take(160))
    get("/api/mockhead?clear=1")
    udp(P, hx("81 01 04 48 0A 00 00 00 FF"), 2); Thread.sleep(400)
    check("FZ-1: фокус у положення (VISCA 48, A000) → блоку /lens focus 0.357", Regex("\"type\":\"lens\",\"axis\":\"focus\",\"pos\":0\\.357").containsMatchIn(mockHead()), mockHead().takeLast(200))
    check("FZ-1: запит фокуса — положення кільця блока ≈ 0.357", waitFor(9000) { focusAsk()?.let { Math.abs(it - 0.357) < 0.01 } == true }, "${focusAsk()}")
    // 6в. швидкості кроків, точна швидкість, зум у положення, скасування, ближня межа
    for ((h, want) in listOf("20" to 0.03, "23" to link.zoomPace.at(3 / 7f).toDouble(), "02" to 0.35, "27" to 1.0, "30" to -0.03)) {
        udp(P, hx("81 01 04 07 $h FF"), 2); Thread.sleep(350); val v = ptzV(0)
        check("зум $h → блоку ${"%.3f".format(want)} (типові швидкості кроків)", v != null && Math.abs(v - want) < 0.004, "$v")
    }
    udp(P, hx("81 01 04 07 00 FF"), 2); Thread.sleep(300)
    link.setPace(true, ua.bmpcc.control.ui.Pace(1f, 10f, 50f)); link.setPace(false, ua.bmpcc.control.ui.Pace(2f, 20f, 60f))
    for ((h, want) in listOf("07 20" to 0.01, "07 02" to 0.10, "07 27" to 0.50)) { udp(P, hx("81 01 04 $h FF"), 2); Thread.sleep(350); val v = ptzV(0); check("свої швидкості: зум $h → $want", v != null && Math.abs(v - want) < 0.004, "$v") }
    udp(P, hx("81 01 7E 04 17 03 04 00 00 00 FF"), 2); Thread.sleep(350); check("точна швидкість, половина шкали → 0.10 wide", ptzV(0)?.let { Math.abs(it + 0.10) < 0.004 } == true, "${ptzV(0)}")
    udp(P, hx("81 01 04 08 20 FF"), 2); Thread.sleep(350); check("фокус крок 0 разом із зумом → 0.02, зум не змінився", ptzV(1)?.let { Math.abs(it - 0.02) < 0.004 } == true && ptzV(0)?.let { Math.abs(it + 0.10) < 0.004 } == true, "${ptzV(0)} ${ptzV(1)}")
    check("у картці видно кроки, які тримає пульт", near(link.zoomPart, 0.5f, 0.001f) && link.focusPart == 0f, "${link.zoomPart} ${link.focusPart}")
    udp(P, hx("81 01 7E 04 17 00 00 00 00 00 FF"), 2); udp(P, hx("81 01 04 08 00 FF"), 2); Thread.sleep(400); check("відпустили — кроків немає, кільця стоять", link.zoomPart < 0f && link.focusPart < 0f && ptzV(0) == 0.0 && ptzV(1) == 0.0, "${ptzV(0)} ${ptzV(1)}")
    check("свої швидкості збережено", ua.bmpcc.control.ui.Pace.read(prefs.get("ptzPaceZoom")) == ua.bmpcc.control.ui.Pace(1f, 10f, 50f) && ua.bmpcc.control.ui.Pace.read(prefs.get("ptzPaceFocus")) == ua.bmpcc.control.ui.Pace(2f, 20f, 60f))
    link.setPace(true, ua.bmpcc.control.ui.Pace()); link.setPace(false, ua.bmpcc.control.ui.Pace())
    get("/api/ptz/lens?axis=zoom&pos=0.05&speed=100"); check("(зум на початку ходу)", waitFor(12000) { pos("zoom")?.let { it < 0.06 } == true }, "${pos("zoom")}")
    waitFor(3000) { st.head.fzPos("zoom")?.let { it < 0.06f } == true }; get("/api/mockhead?clear=1")
    udp(P, hx("81 01 04 47 04 00 00 00 FF"), 2); Thread.sleep(400)
    check("зум у положення 4000 → блоку /lens zoom 1.0", lensLog().any { it.contains("\"axis\":\"zoom\"") && it.contains("\"pos\":1") }, lensLog().toString().take(300))
    var blk = udp(P, hx("81 09 7E 7E 00 FF"), 1).firstOrNull()?.split(" ")
    check("блоковий запит: зум їде", blk?.size == 16 && blk[14].toInt(16) and 1 == 1, "$blk")
    udp(P, hx("81 01 04 08 23 FF"), 2); Thread.sleep(300); val zf = pos("zoom"); udp(P, hx("81 01 04 08 00 FF"), 2); Thread.sleep(400)
    check("фокус повели рукою й відпустили — зум їде далі", pos("zoom")?.let { it > (zf ?: 9.0) + 0.02 } == true, "$zf → ${pos("zoom")}")
    r1b = udp(P, hx("81 21 FF"), 1); Thread.sleep(700); val zs = pos("zoom"); Thread.sleep(500)
    check("скасування → 90 61 04, кільце стало на півдорозі", r1b == listOf("90 61 04 FF") && zs != null && zs < 0.97 && pos("zoom") == zs, "$r1b $zs ${pos("zoom")}")
    check("  … міст отримав плавну зупинку саме зуму", lensLog().any { it.contains("\"stop\":true") && it.contains("\"axis\":\"zoom\"") }, lensLog().toString().takeLast(300))
    check("скасувати нічого → 90 61 05", waitFor(4000) { udp(P, hx("81 21 FF"), 1) == listOf("90 61 05 FF") })
    udp(P, hx("81 01 04 47 04 00 00 00 FF"), 2); Thread.sleep(300); udp(P, hx("81 01 04 07 00 FF"), 2); Thread.sleep(700); val zq = pos("zoom"); Thread.sleep(400)
    check("звичайний «стоп» зуму спиняє й рух у положення", zq != null && zq < 0.97 && pos("zoom") == zq, "$zq ${pos("zoom")}")
    udp(P, hx("81 01 04 28 0A 00 00 00 FF"), 2); get("/api/ptz/lens?axis=focus&pos=0.8&speed=100"); waitFor(9000) { st.head.fzPos("focus")?.let { it > 0.79f } == true }
    get("/api/mockhead?clear=1"); udp(P, hx("81 01 04 08 37 FF"), 2)
    check("ближня межа A000: «ближче» стає на 0.357, далі не їде", waitFor(9000) { pos("focus")?.let { it < 0.36 } == true } && run { Thread.sleep(900); pos("focus")?.let { Math.abs(it - 0.357) < 0.004 } == true }, "${pos("focus")}")
    udp(P, hx("81 01 04 08 00 FF"), 2); udp(P, hx("81 01 04 48 0F 00 00 00 FF"), 2); Thread.sleep(1200); check("  … і команда «у положення» ближче за межу не їде", pos("focus")?.let { Math.abs(it - 0.357) < 0.004 } == true, "${pos("focus")}")
    check("запит межі → A000", udp(P, hx("81 09 04 28 FF"), 1) == listOf("90 50 0A 00 00 00 FF"))
    udp(P, hx("81 01 04 28 0F 00 00 00 FF"), 2)
    get("/api/mockfz?on=1&fw=3&limits=0"); if (waitFor(5000) { st.head.fzPos("zoom") == null }) {
        r1b = udp(P, hx("81 01 04 47 02 00 00 00 FF"), 1); check("межі не задано → чесна відмова 90 61 41", r1b == listOf("90 61 41 FF"), "$r1b")
        get("/api/mockfz?limits=1"); waitFor(5000) { st.head.fzPos("zoom") != null }
    } else println("  (імітатор не вміє «без меж» — пропущено)")
    t0 = System.currentTimeMillis()
    udp(P, hx("81 01 04 07 27 FF"), 2); Thread.sleep(500)
    val zFz = Regex("\"zoom\":(-?[0-9.]+),\"active\":true").find(get("/api/ptz"))?.groupValues?.get(1)?.toDoubleOrNull()
    check("FZ-1: зум tele 7 → блоку zoom = 1, камері 0.9 не йде", zFz != null && Math.abs(zFz - 1.0) < 0.02 && since(0, 9) == 0, "zoom=$zFz 0.9=${since(0, 9)}")
    udp(P, hx("81 01 04 07 00 FF"), 2); Thread.sleep(500)
    // старий блок (прошивка 1–2) власної швидкості від моста не знає: як і раніше, діє «Швидкість» програми, 60 %
    get("/api/mockfz?fw=2&ver="); check("FZ-1 із прошивкою 2: програма бачить стару прошивку", waitFor(7000) { st.fz.fw == 2 }, st.head.fz.toString().take(200))
    get("/api/mockhead?clear=1"); t0 = System.currentTimeMillis()
    udp(P, hx("81 01 04 08 27 FF"), 2); udp(P, hx("81 01 04 07 27 FF"), 2); Thread.sleep(650)
    val oF = lastMv("focus"); val oZ = lastMv("zoom")
    check("FZ-1 із прошивкою 2: фокус і зум — 100 % × «Швидкість» 60 % = 0.6", oF != null && oZ != null && Math.abs(oF - 0.6) < 0.03 && Math.abs(oZ - 0.6) < 0.03, "focus=$oF zoom=$oZ")
    udp(P, hx("81 01 04 08 00 FF"), 2); udp(P, hx("81 01 04 07 00 FF"), 2); Thread.sleep(500)
    get("/api/mockfz?fw=3&ver=3.0.0"); check("FZ-1: блок знову з прошивкою 3", waitFor(7000) { st.fz.fw == 3 })

    // перемикачі «з камери»: фокус — є (в об’єктива є електроніка), зум — лише з моторним зумом (тут вказано вручну)
    check("є вибір фокуса; вибору зуму немає — за назвою об’єктив без моторного зуму", st.lens.focusChoice && !st.lens.zoomChoice && st.lens.focusByFz && st.lens.zoomByUnit)
    st.lens.choosePowerZoom("yes"); st.lens.chooseZoom("cam"); st.lens.chooseFocus("cam")
    check("«моторний зум: є» → є вибір і зуму; обрано «камера»", st.lens.zoomChoice && !st.lens.zoomByUnit && !st.lens.focusByFz)
    get("/api/mockhead?clear=1"); t0 = System.currentTimeMillis()
    udp(P, hx("81 01 04 07 27 FF"), 2); udp(P, hx("81 01 04 08 27 FF"), 2); Thread.sleep(650)
    check("обрано «камера» (блок на місці): зум → 0.9 ≈ 0.6, фокус → кроки камері, блоку нічого", lastCam(0, 9)?.let { Math.abs(it - 0.6) < 0.01 } == true && since(0, 0) >= 3 && idle(), "0.9=${lastCam(0, 9)} 0.0=${since(0, 0)} ${get("/api/ptz").take(200)}")
    udp(P, hx("81 01 04 07 00 FF"), 2); udp(P, hx("81 01 04 08 00 FF"), 2); Thread.sleep(400)
    val fn = since(0, 0); Thread.sleep(400)
    check("«камера»: стоп → 0.9 = 0, кроків фокуса більше немає", lastCam(0, 9) == 0.0 && since(0, 0) == fn, "0.9=${lastCam(0, 9)} ${since(0, 0)} vs $fn")
    st.lens.chooseZoom("fz"); st.lens.chooseFocus("fz"); st.lens.choosePowerZoom("auto")
    check("назад на «FZ-1»", st.lens.zoomByUnit && st.lens.focusByFz)
    get("/api/mockfz?on=0")
    check("FZ-1: блок зник — фокус пульта знову камері", waitFor(7000) { !st.head.fzPresent })
    t0 = System.currentTimeMillis()
    udp(P, hx("81 01 04 08 27 FF"), 2); Thread.sleep(500); udp(P, hx("81 01 04 08 00 FF"), 2); Thread.sleep(300)
    check("FZ-1 немає: фокус far → кроки камері", since(0, 0) >= 2, "${since(0, 0)}")

    }
    if (want("pre")) run {
    // 7. пресети: виклик — завжди; збереження — лише за вимикачем
    val ev0 = link.events.size
    check("лік за замовчуванням з 1: пресет N — програма N", link.presetBase == 1)
    link.setBase(0); st.toast = null
    var rr = udp(P, hx("81 01 04 3F 01 02 FF"), 1)
    check("пресет: збереження вимкнено → помилка", rr == listOf("90 61 41 FF"), rr.toString()); Thread.sleep(200)
    check("  … і на екрані сказано чому", st.toast?.let { it.second && it.first.contains(s("ptz_store_off")) } == true, "${st.toast}")
    link.setStore(true)
    rr = udp(P, hx("81 01 04 3F 01 02 FF"), 2); Thread.sleep(600)
    check("пресет 2: збережено → у банку 3 — одна точка", Regex("\"banks\":\\[[0-9,]*\\]").find(get("/api/ptz"))?.value?.let { it.split(",").getOrNull(2) == "1" } == true, get("/api/ptz").takeLast(120))
    rr = udp(P, hx("81 01 04 3F 02 02 FF"), 2); Thread.sleep(300)
    check("пресет 2: виклик → ACK, у журналі «викликати»", rr.size == 2 && link.events.any { it.text.contains("пресет 2: викликати") && it.ok }, link.events.take(3).toString())
    rr = udp(P, hx("81 01 04 3F 02 0F FF"), 1)
    check("пресет 15: поза банками → помилка", rr == listOf("90 61 41 FF"), rr.toString())
    rr = udp(P, hx("81 01 04 3F 00 02 FF"), 2); Thread.sleep(600)
    check("пресет 2: скинуто → банк порожній", Regex("\"banks\":\\[[0-9,]*\\]").find(get("/api/ptz"))?.value?.let { it.split(",").getOrNull(2) == "0" } == true, get("/api/ptz").takeLast(120))
    waitFor(6000) { st.head.surelyEmpty(2) }                    // програма має вже знати, що порожньо (інакше відмовить міст — теж з причиною, але пізніше)
    rr = udp(P, hx("81 01 04 3F 02 02 FF"), 1); Thread.sleep(200)
    check("пресет 2: банк порожній → відмова з причиною, і на екрані теж", rr == listOf("90 61 41 FF") && link.events.any { !it.ok && it.text.contains(s("ptz_preset_empty", 3)) } && st.toast?.first?.contains(s("ptz_preset_empty", 3)) == true, "$rr ${st.toast} ${link.events.take(2)}")
    // щойно збережений пресет — не порожній, хоч стан на екрані ще старий: на повільному зв’язку його викликають одразу за збереженням
    get("/api/mockfault?delay=500"); Thread.sleep(700); link.events.clear()
    rr = udp(P, hx("81 01 04 3F 01 02 FF"), 2); Thread.sleep(120)
    rr = udp(P, hx("81 01 04 3F 02 02 FF"), 2); Thread.sleep(3200)
    check("пресет 2: збережено й одразу викликано на повільному зв’язку → іде, а не «порожній»", rr.size == 2 && link.events.none { it.text.contains(s("ptz_preset_empty", 3)) } && link.events.any { it.text == s("ptz_ran", 2, 3) }, "$rr ${link.events.take(5).map { it.text }}")
    get("/api/mockfault?delay=0"); Thread.sleep(700)
    rr = udp(P, hx("81 01 04 3F 00 02 FF"), 2); Thread.sleep(600)
    link.setBase(1); link.setStore(false)
    rr = udp(P, hx("81 01 04 3F 02 00 FF"), 1)
    check("нумерація з 1: пресет 0 → помилка діапазону", rr == listOf("90 61 41 FF"), rr.toString())
    // видалення з пульта — як на справжньому пульті: KC608 рахує з 1, CLEAR і номер → 04 3F 00 pp
    run {
        fun sizes() = Regex("\"banks\":\\[([0-9,]*)\\]").find(get("/api/ptz"))!!.groupValues[1].split(",").map(String::toInt)
        fun said(key: String, vararg a: Any) = st.toast?.first == s("ptz_says", s(key, *a))
        link.setStore(true); st.toast = null; Thread.sleep(300)
        var q = udp(P, hx("81 01 04 3F 01 03 FF"), 2); Thread.sleep(700)
        check("лік з 1: пресет 3 записано в програму 3, і це видно на екрані", q.size == 2 && sizes()[2] == 1 && said("ptz_stored", 3, 3), "${sizes()} ${st.toast}")
        for (k in 0..2) get("/api/ptz/point?bank=2&op=add&pan=${10 + k * 5}&tilt=1"); Thread.sleep(1500); st.toast = null
        q = udp(P, hx("81 01 04 3F 01 03 FF"), 2); Thread.sleep(900)
        check("  … поверх програми з точок — сказано, що попередню можна повернути", sizes()[2] == 1 && said("ptz_stored_over", 3, 3) && st.head.lost?.let { it.bank == 2 && it.points.size == 4 && it.over } == true, "${sizes()} ${st.toast} ${st.head.lost?.points?.size}")
        st.toast = null; q = udp(P, hx("81 01 04 3F 00 03 FF"), 2); Thread.sleep(700)
        check("CLEAR 3: програму 3 видалено, сказано на екрані, можна повернути", q.size == 2 && sizes()[2] == 0 && said("ptz_cleared", 3, 3) && st.head.lost?.bank == 2, "${sizes()} ${st.toast}")
        st.toast = null; q = udp(P, hx("81 01 04 3F 00 03 FF"), 2); Thread.sleep(700)
        check("CLEAR 3 ще раз: «і так порожня»", q.size == 2 && said("ptz_cleared0", 3, 3), "${st.toast}")
        st.head.restore(); Thread.sleep(1200); check("  повернули на екрані — програма 3 на місці", sizes()[2] == 1 && st.head.lost == null, "${sizes()}")
        // зв’язок із мостом поганий: видалення однаково доходить, а не «міст не відповідає» (так було в журналі 24.12, 19:40)
        get("/api/mockfault?late=0.5"); st.toast = null; q = udp(P, hx("81 01 04 3F 00 03 FF"), 2); val gone = waitFor(15_000) { sizes()[2] == 0 && said("ptz_cleared", 3, 3) }; get("/api/mockfault?late=0"); Thread.sleep(300)      // «зв’язок слабкий — повторюю…» — ще не підсумок
        check("CLEAR 3 на поганому зв’язку — видалено, і про це сказано", gone, "${sizes()} ${st.toast}")
        link.setStore(false); st.toast = null; Thread.sleep(500)
    }
    link.setBase(0)

    // 7б. пресет — ціла програма з довгими переїздами. Прошивка моста 2.2.8 такий переїзд обриває словами «голова не відповідає»
    // (cut=1): програма має сама довести голову до кожної точки. «Стоп» людини і справді вимкнена голова — кінець, без продовжень.
    run {
        fun now(): Triple<Double, Double, Int> { val j = get("/api/ptz"); val p = Regex("\"pos\":\\[(-?[0-9.]+),(-?[0-9.]+)\\]").find(j)!!.groupValues; return Triple(p[1].toDouble(), p[2].toDouble(), Regex("\"prog\":\\{\"bank\":(-?\\d+)").find(j)!!.groupValues[1].toInt()) }
        val (p0, q0, _) = now(); val pts = listOf(p0 to q0, p0 + 21 to q0 + 3, p0 + 5 to q0 - 2)
        get("/api/ptz/loop?on=0"); for ((i, q) in pts.withIndex()) { get("/api/ptz/point?bank=5&op=add&pan=${q.first}&tilt=${q.second}"); get("/api/ptz/point?bank=5&op=set&i=$i&speed=60&accel=1.0&smooth=70&hold=1.0") }
        check("точки, записані з іншого пристрою, програма побачила", waitFor(8000) { st.head.bankSize(5) == 3 }, "${st.head.bankSize(5)}")
        /** Пустити пресет 5 з пульта й дочекатися кінця: чи побувала голова (стоячи) в кожній точці по черзі, і скільки разів міст обривав. */
        fun play(limit: Int): Pair<Int, Int> {
            val cut0 = Regex("\"type\":\"cut\"").findAll(get("/api/mockhead")).count()
            udp(P, hx("81 01 04 3F 02 05 FF"), 2); var next = 0; var idle = 0; var last = now(); val t = System.currentTimeMillis()
            while (System.currentTimeMillis() - t < limit && idle < 25) {
                Thread.sleep(100); val n = now(); val still = hypot(n.first - last.first, n.second - last.second) < 0.01; last = n
                if (still && next < pts.size && hypot(n.first - pts[next].first, n.second - pts[next].second) < 0.3) next++
                idle = if (n.third < 0) idle + 1 else 0
            }
            return next to Regex("\"type\":\"cut\"").findAll(get("/api/mockhead")).count() - cut0
        }
        var r = play(60000); check("пресет-програма: голова побувала в усіх 3 точках", r == 3 to 0, "$r")
        get("/api/mockfault?cut=1"); st.toast = null
        r = play(60000); check("прошивка 2.2.8 обриває довгі переїзди — програма все одно дійшла до всіх 3 точок", r.first == 3 && r.second >= 2, "точок ${r.first}, обривів ${r.second}")
        check("  … і про «голова не відповідає» людині не сказано", st.toast?.first?.contains(s("prog_err_head")) != true, "${st.toast}")
        udp(P, hx("81 01 04 3F 02 05 FF"), 2); Thread.sleep(2000); val a = now(); st.head.stop(); Thread.sleep(4500); val b2 = now()
        check("  … «Стоп» посеред неї — справжній кінець", a.third == 5 && b2.third < 0, "$a → $b2")
        udp(P, hx("81 01 04 3F 02 05 FF"), 2); val onWay = waitFor(15000) { now().first > p0 + 9 }
        st.head.x = 0.5f; st.head.begin(); Thread.sleep(700); st.head.release(); Thread.sleep(4500)
        check("  … взяли ручку посеред неї — теж кінець", onWay && now().third < 0, "${now()}")
        get("/api/mockfault?cut=0&head=1"); st.toast = null; udp(P, hx("81 01 04 3F 02 05 FF"), 2)
        val said = waitFor(9000) { st.toast?.first?.contains(s("prog_err_head")) == true }; Thread.sleep(2500)
        check("голова справді вимкнена: програму зупинено, сказано, продовжень немає", said && now().third < 0, "сказано $said, ${now()}")
        get("/api/mockfault?head=0"); get("/api/ptz/point?bank=5&op=clear"); Thread.sleep(300); st.toast = null
    }

    // 7в. «стоп» пульта й програма. KC608, коли ручку відпустили, шле «стоп» чотири рази поспіль, що 0,12 с (242 рази з 242 у журналі
    // справжнього пульта): пресет, натиснутий одразу після ручки, це не обриває. А окремий «стоп» — чиясь кнопка: програма стає.
    run {
        fun bank(): Int = Regex("\"prog\":\\{\"bank\":(-?\\d+)").find(get("/api/ptz"))!!.groupValues[1].toInt()
        val spot = Regex("\"pos\":\\[(-?[0-9.]+),(-?[0-9.]+)\\]").find(get("/api/ptz"))!!.groupValues; val x0 = spot[1].toDouble(); val y0 = spot[2].toDouble()
        for ((i, p) in listOf(x0, x0 + 40).withIndex()) { get("/api/ptz/point?bank=6&op=add&pan=$p&tilt=$y0"); get("/api/ptz/point?bank=6&op=set&i=$i&speed=30&accel=1.0&smooth=60&hold=0.5") }
        get("/api/ptz/loop?on=1"); waitFor(8000) { st.head.bankSize(6) == 2 }
        val go = hx("81 01 06 01 0A 01 02 03 FF"); val less = hx("81 01 06 01 05 01 02 03 FF"); val last = hx("81 01 06 01 01 01 02 03 FF"); val off = hx("81 01 06 01 01 01 03 03 FF"); val call = hx("81 01 04 3F 02 06 FF")
        fun quit() { st.head.stop(); waitFor(4000) { bank() < 0 }; Thread.sleep(900) }
        udp(P, go, 0); Thread.sleep(400); udp(P, off, 0); Thread.sleep(50); udp(P, call, 0); repeat(3) { Thread.sleep(120); udp(P, off, 0) }; Thread.sleep(3000)
        check("пресет натиснули між чотирма «стоп» пульта — програма йде", bank() == 6, "банк ${bank()}")
        val n = link.events.size; udp(P, off, 0); val ended = waitFor(2500) { bank() < 0 && idle() }
        check("окремий «стоп» пульта — програма стала, у журналі сказано", ended && link.events.any { it.text.contains(s("ptz_prog_stop")) }, "банк ${bank()}, ${link.events.take(2)}"); quit()
        udp(P, go, 0); Thread.sleep(400); udp(P, call, 0); Thread.sleep(90); udp(P, less, 0); Thread.sleep(90); udp(P, last, 0); Thread.sleep(90); repeat(4) { udp(P, off, 0); Thread.sleep(120) }; Thread.sleep(3000)
        check("пресет натиснули, ще не докінця відпустивши ручку, — програма йде", bank() == 6, "банк ${bank()}")
        udp(P, go, 0); Thread.sleep(700); repeat(4) { udp(P, off, 0); Thread.sleep(120) }; Thread.sleep(1200)
        check("узяли ручку посеред програми — вона скінчилась", bank() < 0 && idle(), "банк ${bank()}"); quit()
        repeat(8) { udp(P, off, 0); Thread.sleep(1000) }; udp(P, call, 0); repeat(14) { Thread.sleep(1000); udp(P, off, 0) }; Thread.sleep(500)
        check("пульт, що й у спокої щосекунди шле «стоп», програми не обриває й за 14 с", bank() == 6, "банк ${bank()}"); quit()
        udp(P, call, 0); udp(P, off, 0); Thread.sleep(3000)
        check("пульт сам додає «стоп» до пресета — програма йде", bank() == 6, "банк ${bank()}"); quit()
        Thread.sleep(5500); repeat(3) { udp(P, off, 0); Thread.sleep(900) }; udp(P, call, 0); Thread.sleep(2500); val went = bank() == 6; udp(P, off, 0)
        check("«стоп» без діла, пресет — і знову «стоп»: діє", went && waitFor(2500) { bank() < 0 && idle() }, "йшла $went, банк ${bank()}")
        quit(); get("/api/ptz/loop?on=0"); get("/api/ptz/point?bank=6&op=clear"); Thread.sleep(300); st.toast = null
    }

    }
    if (want("dog")) run {
    // 8. автостоп: пульт замовк — голова зупиняється через заданий час; повтор команди цей час не скорочує (08.12.2026:
    // пульт повторив команду, тримав ручку — а рух обривався за 2 с)
    link.setDog(1)
    udp(P, hx("81 01 06 01 10 10 02 03 FF"), 2); Thread.sleep(500)
    check("автостоп: голова їде", get("/api/ptz").contains("\"active\":true"))
    Thread.sleep(1300)
    check("автостоп: через 1 с без команд голова стоїть", get("/api/ptz").contains("\"active\":false"), get("/api/ptz").take(160))
    check("автостоп: записано в журнал", link.events.any { it.text.contains("автостоп") }, link.events.take(3).toString())
    // …тепер — з іншої адреси цього ж комп’ютера: «пульт», який нічого не питає (з 127.0.0.1 вище питали багато)
    val quiet = PtzServer.localIps().firstOrNull() ?: "127.0.0.1"
    link.setDog(4)
    for (k in 0 until 3) { udp(P, hx("81 01 06 01 10 10 02 03 FF"), 2, at = quiet); Thread.sleep(200) }
    Thread.sleep(2800)
    check("пульт повторив команду й тримає ручку — через 3 с голова ще їде", get("/api/ptz").contains("\"active\":true"), get("/api/ptz").take(160))
    Thread.sleep(1700)
    check("…а після 4 с без команд — стоп", get("/api/ptz").contains("\"active\":false"), get("/api/ptz").take(160))
    check("журнал у файл: рух пульта й автостоп записані", fileLog.any { it.contains("голова: вправо") } && fileLog.any { it.contains("автостоп") }, fileLog.takeLast(3).toString())

    // 8а. KC608 питає щочверть секунди й тоді, коли ручку тримають: поки питає — голова їде, замовк — стає за 3 с, не
    // чекаючи автостопу (60 с)
    link.setDog(60)
    fun talk(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { udp(P, hx("81 09 04 47 FF"), 1, 200); Thread.sleep(240) } }
    talk(2500)
    udp(P, hx("81 01 06 01 10 10 02 03 FF"), 2); talk(5000)
    check("KC608 тримає ручку 5 с і питає — голова їде", get("/api/ptz").contains("\"active\":true"), get("/api/ptz").take(160))
    val mute = System.currentTimeMillis()
    check("KC608 замовк посеред руху → голова стала", waitFor(6000) { idle() }, get("/api/ptz").take(160))
    val took = System.currentTimeMillis() - mute
    check("…за 3 с (${"%.1f".format(took / 1000f)} с), у журналі й на екрані — чому", took in 2300..4000 && link.events.any { it.text.contains(s("ptz_mute_stop")) } && st.toast?.first?.contains(s("ptz_mute_stop")) == true, "$took ${link.events.take(2)} ${st.toast}")
    udp(P, hx("81 01 04 07 25 FF"), 2); Thread.sleep(4200)
    check("зум без руху голови тиша не зупиняє (чи питає пульт під час зуму — невідомо)", lastCam(0, 9)?.let { it > 0.1 } == true, "${lastCam(0, 9)}")
    udp(P, hx("81 01 04 07 00 FF"), 2); Thread.sleep(300)

    // 9. команда під час обриву зв’язку з мостом не їде, а «стоп» — проходить
    // (імітатор не вимикаємо: це перевірено окремо у вигляді «міст не в мережі» в PtzLink.apply)

    }
    if (want("ndi")) run {
    // 9б. NDI PTZ: пульт шле XML через джерело NDI (тут — підставний помічник): рух, зум, фокус, діафрагма, баланс, пресети
    val fake = object : NdiPtzBackend {
        @Volatile var l: NdiPtzListener? = null; @Volatile var on = false
        override val available = true
        override fun configure(on: Boolean, listener: NdiPtzListener?) { this.on = on; l = listener }
    }
    NdiPtzHost.backend = fake
    link.setDog(0); link.setBase(0)
    link.switchNdi(true)
    check("NDI: PtzLink просить джерело для пульта", fake.on && fake.l != null)
    val NL = fake.l ?: return
    get("/api/mockhead?clear=1")
    NL.command("""<ntk_ptz_pan_tilt_speed pan_speed="-0.500000" tilt_speed="0.400000"/>""")       // NDI: pan − = праворуч, tilt + = вгору
    Thread.sleep(700)
    val mvN = Regex("\"type\":\"move\",\"pan\":(-?[0-9.]+),\"tilt\":(-?[0-9.]+)").findAll(mockHead()).lastOrNull()
    check("NDI: pan −0.5 → голова вправо (0.5 × 60 % = 0.3), tilt +0.4 → вгору (0.24)", mvN != null && Math.abs(mvN.groupValues[1].toDouble() - 0.3) < 0.03 && Math.abs(mvN.groupValues[2].toDouble() - 0.24) < 0.03, mockHead().takeLast(200))
    NL.command("""<ntk_ptz_pan_tilt_speed pan_speed="0.000000" tilt_speed="0.000000"/>"""); Thread.sleep(500)
    check("NDI: нулі → голова стоїть", get("/api/ptz").contains("\"active\":false"), get("/api/ptz").take(160))
    link.setNdiFlip(pan = true)
    get("/api/mockhead?clear=1")
    NL.command("""<ntk_ptz_pan_tilt_speed pan_speed="0.500000" tilt_speed="0.000000"/>"""); Thread.sleep(600)
    val mvF = Regex("\"type\":\"move\",\"pan\":(-?[0-9.]+)").findAll(mockHead()).lastOrNull()
    check("NDI: після «навпаки» pan +0.5 → голова вправо", mvF != null && mvF.groupValues[1].toDouble() > 0.2, mockHead().takeLast(160))
    NL.command("""<ntk_ptz_pan_tilt_speed pan_speed="0" tilt_speed="0"/>"""); Thread.sleep(400)
    link.setNdiFlip(pan = false)
    t0 = System.currentTimeMillis()
    NL.command("""<ntk_ptz_zoom_speed zoom_speed="0.500000"/>"""); Thread.sleep(500)
    check("NDI: zoom_speed +0.5 (без FZ-1) → камера 0.9 ≈ 0.3", lastCam(0, 9)?.let { Math.abs(it - 0.3) < 0.01 } == true, "0.9=${lastCam(0, 9)}")
    NL.command("""<ntk_ptz_zoom_speed zoom_speed="0.000000"/>"""); Thread.sleep(500)
    check("NDI: зум стоп → 0.9 = 0", lastCam(0, 9) == 0.0, "${lastCam(0, 9)}")
    t0 = System.currentTimeMillis()
    val nf0 = since(0, 0)
    NL.command("""<ntk_ptz_focus_speed mode="manual" distance="-0.700000"/>"""); Thread.sleep(650)
    NL.command("""<ntk_ptz_focus_speed mode="manual" distance="0.000000"/>"""); Thread.sleep(300)
    val nf1 = since(0, 0)
    check("NDI: focus_speed → камера отримала кроки (≥3), далі нових немає", nf1 - nf0 >= 3, "було $nf0 стало $nf1")
    Thread.sleep(400); check("NDI: після нуля кроків більше немає", since(0, 0) == nf1)
    t0 = System.currentTimeMillis()
    NL.command("""<ntk_ptz_focus mode="auto"/>""")
    NL.command("""<ntk_ptz_focus mode="manual" distance="0.250000"/>""")
    NL.command("""<ntk_ptz_exposure mode="manual" value="0.700000"/>""")
    NL.command("""<ntk_ptz_white_balance mode="one_shot"/>""")
    NL.command("""<ntk_ptz_white_balance mode="indoor"/>""")
    NL.command("""<ntk_ptz_exposure mode="auto"/>""")
    Thread.sleep(800)
    check("NDI: focus auto → AF 0.1", since(0, 1) >= 1, "${since(0, 1)}")
    check("NDI: focus manual 0.25 → абсолютне положення 0.0 (0.75)", Regex("\\{\"t\":(\\d+),\"cat\":0,\"param\":0,[^}]*\\}").findAll(get("/api/mocklog")).any { (it.groupValues[1].toLongOrNull() ?: 0L) >= t0 })
    check("NDI: exposure value 0.7 → діафрагма 0.3", since(0, 3) >= 1, "${since(0, 3)}")
    check("NDI: one_shot → 1.3, indoor → 1.2", since(1, 3) >= 1 && since(1, 2) >= 1, "1.3=${since(1, 3)} 1.2=${since(1, 2)}")
    check("NDI: exposure auto → 0.5", since(0, 5) >= 1, "${since(0, 5)}")
    // експозиція v2 з витримкою: камера рахує витримку в градусах — 0 найдовша (найбільший кут), 1 найкоротша
    b.set(1, 11, 18000.0); Thread.sleep(300)
    val angles = ua.bmpcc.control.ui.angleList(b).sortedDescending()
    NL.command("""<ntk_ptz_exposure mode="manual" value="0.700000" gain="0.000000" shutter="1.000000"/>"""); Thread.sleep(500)
    check("NDI: витримка 1 у режимі кута → найменший кут ${angles.last()}°, підсилення 0 → найменше ISO", b.num(1, 11) == angles.last() * 100 && b.num(1, 14) == b.camModel.iso.first().toDouble(), "${b.num(1, 11)} ${b.num(1, 14)}")
    b.set(1, 12, 50.0); Thread.sleep(300)
    // пресети й чого не вміємо
    val e0 = link.ndiReceived
    link.setStore(true); NL.command("""<ntk_ptz_store_preset index="2"/>"""); Thread.sleep(700); link.setStore(false)
    NL.command("""<ntk_ptz_recall_preset index="2" speed="0.500000"/>"""); Thread.sleep(300)
    check("NDI: recall 2 → у журналі «викликати» з тегом NDI", link.events.any { it.tag == "NDI" && it.text.contains("пресет 2: викликати") && it.ok }, link.events.take(3).toString())
    NL.command("""<ntk_ptz_store_preset index="2"/>"""); Thread.sleep(200)
    check("NDI: store без дозволу — відхилено, у журналі причина", link.events.any { it.tag == "NDI" && it.text.contains("пресет 2: зберегти") && !it.ok && it.text.contains("→") }, link.events.take(3).toString())
    link.setStore(true); udp(P, hx("81 01 04 3F 00 02 FF"), 2); Thread.sleep(500); link.setStore(false)
    NL.command("""<ntk_ptz_recall_preset index="42"/>"""); Thread.sleep(200)
    check("NDI: пресет 42 поза банками — відхилено", link.events.any { it.tag == "NDI" && it.text.contains("пресет 42") && !it.ok }, link.events.take(3).toString())
    NL.command("""<ntk_ptz_pan_tilt pan="0.100000" tilt="0.200000"/>"""); Thread.sleep(200)
    check("NDI: абсолютний pan/tilt — відхилено з поясненням", link.events.any { it.tag == "NDI" && it.text.contains("абсолютне наведення") && !it.ok }, link.events.take(3).toString())
    check("NDI: лічильник команд зріс (≥ 4)", link.ndiReceived - e0 >= 4, "${link.ndiReceived} - $e0")
    NL.state("STUDIO-MAC.LOCAL (BMPCC Control)", 2, ""); Thread.sleep(200)
    check("NDI: стан джерела (назва, приймачі) доходить до картки", link.ndiName == "STUDIO-MAC.LOCAL (BMPCC Control)" && link.ndiReceivers == 2, "${link.ndiName} ${link.ndiReceivers}")
    link.switchNdi(false)
    check("NDI: вимкнено — джерело не потрібне, слухача немає", !fake.on && fake.l == null && link.ndiName.isEmpty())
    NdiPtzHost.backend = null
    link.setDog(30)

    // 9в. ONVIF через PtzLink: той самий ланцюг; картинка — підставний «віддавач» замість помічника
    val feed = object : RtspBackend {
        @Volatile var port = 0; @Volatile var l: RtspListener? = null
        override val available = true
        override fun serve(port: Int, listener: RtspListener?) { this.port = port; l = listener }
    }
    RtspHost.backend = feed
    link.onvifPorts = listOf(48891); link.onvifAnnounce = false
    link.switchOnvif(true)
    check("ONVIF: увімкнено — слухає порт, просить картинку на 8554 (за замовчуванням)", link.onvifOpened == listOf("HTTP 48891") && link.videoOn && feed.port == 8554 && st.video.feed, "${link.onvifOpened} ${feed.port}")
    feed.l?.state(8554, 1, "hw", ""); Thread.sleep(200)
    check("ONVIF: стан потоку доходить до картки", link.rtspPort == 8554 && link.rtspViewers == 1 && link.rtspEncoder == "hw", "${link.rtspPort} ${link.rtspViewers} ${link.rtspEncoder}")
    get("/api/mockhead?clear=1")
    var o = post(48891, "/onvif/ptz_service", soap(NS_PTZ, """<x:ContinuousMove><x:ProfileToken>main</x:ProfileToken><x:Velocity><tt:PanTilt x="0.5" y="0.5"/></x:Velocity></x:ContinuousMove>"""))
    Thread.sleep(600)
    val mvO = Regex("\"type\":\"move\",\"pan\":(-?[0-9.]+),\"tilt\":(-?[0-9.]+)").findAll(mockHead()).lastOrNull()
    check("ONVIF: рух x=0.5 y=0.5 → голова вправо-вгору (0.5 × 60 % = 0.3)", o.first == 200 && mvO != null && Math.abs(mvO.groupValues[1].toDouble() - 0.3) < 0.03 && Math.abs(mvO.groupValues[2].toDouble() - 0.3) < 0.03, mockHead().takeLast(200))
    post(48891, "/onvif/ptz_service", soap(NS_PTZ, "<x:Stop><x:ProfileToken>main</x:ProfileToken></x:Stop>")); Thread.sleep(500)
    check("ONVIF: Stop → голова стоїть", get("/api/ptz").contains("\"active\":false"), get("/api/ptz").take(160))
    check("ONVIF: адресу пульта й час видно в картці", link.ctrlFrom == "127.0.0.1" && link.ctrlAt > 0, "${link.ctrlFrom} ${link.ctrlAt}")
    check("ONVIF: у журналі команди з тегом ONVIF", link.events.any { it.tag == "ONVIF" }, link.events.take(4).toString())
    link.switchVideo(false)
    check("картинку вимкнено → віддавач не потрібен, відео не тримаємо", feed.port == 0 && !st.video.feed && link.rtspPort == 0)
    link.switchVideo(true)
    link.switchOnvif(false)
    check("ONVIF вимкнено (VISCA ще ввімкнена) → картинку тримаємо для VISCA, порт ONVIF закритий", link.onvifOpened.isEmpty() && feed.port == 8554)

    // 10. вимкнули — порти закриті, голова стоїть
    udp(P, hx("81 01 06 01 10 10 02 03 FF"), 2); Thread.sleep(300)
    link.switchOn(false); Thread.sleep(500)
    val gone = udp(P, hx("81 01 04 07 00 FF"), 1, 250)
    check("вимкнено: порти закриті", gone.isEmpty())
    check("усе вимкнено — картинку пульту не віддаємо", feed.port == 0 && !st.video.feed)
    RtspHost.backend = null
    check("вимкнено: голова зупинена", get("/api/ptz").contains("\"active\":false"), get("/api/ptz").take(160))
    println("  у журналі PtzLink рядків: ${link.events.size}; приймач: ${link.received}")
    }
    if (link.opened.isNotEmpty()) link.switchOn(false)
}

// ------------------------------------------------------------------------------------------------ Д. картинка пульту через помічника
/** Лише з -Pcarrier=1: програма (DesktopRtsp) запускає помічника із заставкою — без карт захоплення й NDI — і той віддає
 *  H.264 по RTSP; тут же перевіряємо потік, як його бачить пульт. */
private fun partCarrier() {
    if (System.getProperty("bmpcc.helper") == null) return
    println("— Д. Картинка пульту: DesktopRtsp → помічник із заставкою → RTSP —")
    val port = 48554
    val seen = java.util.concurrent.LinkedBlockingQueue<Triple<Int, String, String>>()
    DesktopRtsp.serve(port, object : RtspListener {
        override fun state(port: Int, viewers: Int, encoder: String, error: String) { seen.add(Triple(port, encoder, error)) }
    })
    var last: Triple<Int, String, String>? = null
    val end = System.currentTimeMillis() + 12_000
    while (System.currentTimeMillis() < end) { val x = seen.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue; last = x; if (x.first == port && x.second.isNotEmpty()) break }
    check("помічник слухає $port, кодер апаратний", last?.first == port && last.second == "hw", "$last")
    runCatching {
        java.net.Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 5000
            val inp = java.io.DataInputStream(s.getInputStream()); val out = s.getOutputStream()
            var seq = 0
            fun line(): String { val b = StringBuilder(); while (true) { val c = inp.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) b.append(c.toChar()) }; return b.toString() }
            fun ask(method: String, url: String, extra: String = ""): Pair<String, String> {
                out.write("$method $url RTSP/1.0\r\nCSeq: ${++seq}\r\n$extra\r\n".toByteArray()); out.flush()
                val head = StringBuilder(); while (true) { val l = line(); if (l.isEmpty()) break; head.appendLine(l) }
                val n = Regex("Content-Length: *(\\d+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)?.toInt() ?: 0
                val body = ByteArray(n); inp.readFully(body)
                return head.toString() to String(body)
            }
            val url = "rtsp://127.0.0.1:$port/live"
            val d = ask("DESCRIBE", url, "Accept: application/sdp\r\n")
            check("DESCRIBE: SDP з H.264", d.first.startsWith("RTSP/1.0 200") && d.second.contains("H264/90000") && d.second.contains("sprop-parameter-sets="), d.first + d.second.take(300))
            val st = ask("SETUP", "$url/trackID=0", "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n")
            val session = Regex("Session: *([^;\r\n]+)").find(st.first)?.groupValues?.get(1)?.trim().orEmpty()
            check("SETUP по TCP", st.first.startsWith("RTSP/1.0 200") && session.isNotEmpty(), st.first)
            check("PLAY", ask("PLAY", url, "Session: $session\r\n").first.startsWith("RTSP/1.0 200"))
            var packets = 0; var bytes = 0; var key = false
            val till = System.currentTimeMillis() + 2000
            while (System.currentTimeMillis() < till) {
                if (inp.read() != '$'.code) continue
                val ch = inp.read(); val n = inp.readUnsignedShort(); val p = ByteArray(n); inp.readFully(p)
                if (ch != 0 || n < 14) continue
                packets++; bytes += n
                val t = p[12].toInt() and 31
                if (t == 5 || t == 7 || (t == 28 && (p[13].toInt() and 31) == 5)) key = true
            }
            check("за 2 с прийшли пакети RTP з ключовим кадром", packets >= 10 && key, "пакетів $packets, байт $bytes, ключовий $key")
        }
    }.onFailure { check("RTSP-клієнт", false, it.toString()) }
    DesktopRtsp.serve(0, null)
    Thread.sleep(2500)
    check("вимкнено: порт закрито, помічник вийшов", runCatching { java.net.Socket("127.0.0.1", port).close() }.isFailure)
}

fun main() {
    val part = System.getProperty("bmpcc.part") ?: "abc"                 // a — розбір без моста, b — ланцюг до імітатора, c — справжній помічник захвату
    if ("a" in part) { partA(); partNdi(); partOnvif() }
    if ("b" in part) partB()
    if ("c" in part) partCarrier()
    println("\nперевірок: $checks, помилок: $failures")
    exitProcess(if (failures == 0) 0 else 1)
}
