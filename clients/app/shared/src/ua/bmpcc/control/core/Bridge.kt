// Зв’язок із мостом (ESP32) по HTTP і модель камери. Міст прозорий: віддає сирі пакети протоколу (/api/state),
// приймає пакети (/api/raw); знання протоколу — тут, у програмі.
package ua.bmpcc.control.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URL
import java.net.URLEncoder
import kotlin.math.max

interface Prefs {
    fun get(key: String): String?
    fun set(key: String, value: String)
}

data class Info(
    val ble: String = "", val camera: String = "", val model: String = "", val proto: String = "", val status: Int? = null,
    val tc: String? = null, val ip: String = "", val name: String = "", val rec: Boolean? = null, val recMs: Long = 0, val error: String = "",
)

data class Decoded(val type: Int, val vals: Vals, val fresh: Boolean)

class BridgeError(val code: String) : Exception(code)

fun normalizeBase(input: String): String {
    var s = input.trim()
    if (s.isEmpty()) return ""
    if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
    return try { val u = URL(s); "${u.protocol}://${u.host}${if (u.port > 0) ":${u.port}" else ""}" } catch (e: Exception) { "" }
}

class Http(val status: Int, val body: Any?)

// ---- Дисципліна запитів до моста (01.12.2026). Раніше кожен запит ішов окремою паралельною корутиною: опитування
// стану 4/с, голови 1/с, рух кожні 120 мс, команди камери. Щойно міст відповідав повільніше (модемний сон Wi-Fi —
// ~0,1–0,3 с на запит), запити накопичувалися й відкривали НОВІ з’єднання (у журналі моста 3306 запитів — 833
// з’єднання), міст на 4 сокетах закривав старі — запити обривалися («обриви зв’язку»), а «стоп» стояв у черзі за
// старими «рух» («залипання»). Тепер: три смуги — голова (рух і стоп), команди камери й опитування; у кожній строго по
// одному запиту, тож програма тримає щонайбільше 3 постійні з’єднання (keep-alive). 05.12.2026 голову відділено від
// команд камери: «стоп» чекав за повільною командою камери (до 4 с). «Стоп» голови — взагалі поза чергами: загублений
// «рух» тримав чергу до 1,5 с; «рух», що прийде пізніше за «стоп», міст відкидає за номером.
private class Lane { val lock = java.util.concurrent.locks.ReentrantLock(true); val wire = Wire() }
private val laneHead = Lane()
private val laneControl = Lane()
private val lanePoll = Lane()
/** Пуск програми й пресета: не стоїть за збереженням чи читанням, відповідь на яке саме губиться. */
private val laneRun = Lane()
// Усе, що робить людина (точки й пуск програм, фокус A/B/C, пресети, межі об’єктива, радіо), — у смузі команд: на поганому зв’язку
// опитування тримає свою смугу по кілька секунд, і дія чекала за ним — «зміни вступають у силу через 5–10 с» (24.12.2026)
private val ACTIONS = listOf("point", "bank", "run", "loop", "pos", "zero", "cal", "lens", "config").map { "/api/ptz/$it" } + listOf("/api/raw", "/api/power", "/api/resync", "/api/cmd", "/api/camx?", "probe=1", "now=1")
private fun laneOf(url: String): Lane? = when {
    "/api/ptz/run" in url || "for=run" in url -> laneRun
    "/api/ptz/stop" in url -> null
    "/api/ptz/move" in url || "/api/camx?focus=set" in url -> laneHead       // потоки положень: важить лише найновіше
    ACTIONS.any { it in url } -> laneControl
    else -> lanePoll
}

/**
 * Скільки чекати відповіді моста, мс. На доброму зв’язку — [least]; коли пакети губляться чи стоять у черзі роутера — стільки, скільки
 * дорога справді забирає. 25.12.2026 о 05:33 відповідь ішла 2,6–3,7 с, а програма щоразу кидала чекати за 1,3–2 с і починала з нового
 * з’єднання (ще дві дороги), — тож не доходило нічого, і пресет рушив через 20 с.
 */
internal object Patience {
    @Volatile var link: Link? = null
    private val took = FloatArray(6) { 100f }; private var n = 0
    /** Стільки йшла відповідь по HTTP (або стільки її марно чекали); [fresh] — разом зі встановленням з’єднання, тобто двома дорогами. */
    fun note(ms: Long, fresh: Boolean = false) = synchronized(took) { took[n++ % 6] = minOf(if (fresh) ms / 2 else ms, 5000L).toFloat() }
    private fun web(k: Int) = synchronized(took) { took.sortedArray()[k] }
    // Link першим каже, що дорога стала довгою, але занижує її: відповідь на попереднє «я тут» приходить невдовзі після наступного. Веб-запит
    // міряє чесно. Дві запізнілі відповіді з шести — випадок (загубився пакет), три — вже дорога.
    private val udp: Float? get() = link?.takeIf { it.alive }?.far
    private val far: Float get() = udp?.let { maxOf(it, web(3)) } ?: web(4)
    /** [again] — котрий це повтор: щоразу чекаємо довше. */
    fun wait(least: Int, again: Int = 0): Int { var t = maxOf(least.toFloat(), (udp?.let { maxOf(it * 2f, web(3) * 1.5f) } ?: (web(4) * 2f)) + 500f); repeat(again) { t *= 1.6f }; return minOf(t, 6000f).toInt() }
    /** Нове з’єднання — ще одна дорога туди й назад. */
    val more: Int get() = (far - 150f).toInt().coerceIn(0, 2500)
}

// Журнал запитів для діагностики: змінна оточення BMPCC_HTTP_LOG=<файл> (рядок на запит: час, мс, код/помилка, шлях).
private val httpLog: java.io.PrintWriter? = System.getenv("BMPCC_HTTP_LOG")?.let { runCatching { java.io.PrintWriter(java.io.FileWriter(it, true), true) }.getOrNull() }

/** [alone] — поза чергами, своїм з’єднанням: пошук моста питає десятки адрес разом (через одну чергу він їх майже всі пропускав). */
fun httpJson(url: String, method: String = "GET", body: String? = null, timeoutMs: Int = 4000, alone: Boolean = false, before: String? = null): Http {
    val lane = if (alone) null else laneOf(url)
    var t0 = System.currentTimeMillis()
    if (lane != null && !lane.lock.tryLock(timeoutMs.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)) {
        httpLog?.println("${t0 % 1_000_000} ${System.currentTimeMillis() - t0} BUSY ${url.substringAfter("/api")}")
        throw java.io.IOException("lane busy")
    }
    t0 = System.currentTimeMillis()                  // черга до смуги — не дорога
    try {
        val r = if (lane != null) lane.wire.ask(URL(url), method, body, timeoutMs, if (lane === laneHead) 0 else Patience.more, before)
                else Wire().let { w -> try { w.ask(URL(url), method, body, timeoutMs) } finally { w.close() } }
        if (lane != null) Patience.note(System.currentTimeMillis() - t0, lane.wire.fresh)
        httpLog?.println("${t0 % 1_000_000} ${System.currentTimeMillis() - t0} ${r.status} ${url.substringAfter("/api")}")
        return r
    } catch (e: Exception) {
        if (lane != null && e is java.net.SocketTimeoutException) Patience.note(System.currentTimeMillis() - t0, lane.wire.fresh)
        httpLog?.println("${t0 % 1_000_000} ${System.currentTimeMillis() - t0} ERR:${e.javaClass.simpleName}:${e.message} ${url.substringAfter("/api")}")
        throw e
    } finally {
        lane?.lock?.unlock()
    }
}

/** Від чого залежать межі камери й об’єктива: формат запису, об’єктив, фокусна відстань, модель. */
private val LIMIT_KEYS = setOf("1.9", "12.9", "0.7", "12.10")
/** Живлення камера повідомляє щосекунди сама: це не «щось змінили», і частіше питати міст через це не треба (до 25.12.2026 програма
 *  через них ніколи не вважала, що настав спокій, — 10 запитів стану на секунду без упину). */
private const val POWER = "9."
private const val BUSY_TRIES = 8             // «міст зайнятий»: стільки спроб по ~0,15 с
private const val IRIS_LAG = 7000L          // нове f-число камера повідомляє за 1–4 с; довше надісланого не показуємо
private const val IRIS_REPLY = 3600L        // не повідомила за стільки (буває й за 3,4 с) — об’єктив не рушив
private const val IRIS_NEAR = 0.15          // ближче, ніж на стільки ступенів, щабля немає (щабель — чверть ступеня)
private const val IRIS_LEAST = 0.062        // найменша відстань, на яку об’єктив рушає
private const val OFFSET_MAX = 0.15          // найбільше, скільки відносних команд складаємо, поки попередня в дорозі

/** Запит із повтором, коли міст на мить «зайнятий» (503 — мало пам’яті): це не відмова й не обрив. */
private suspend fun ask(url: String, method: String = "GET", body: String? = null, timeout: Int = 4000, before: String? = null): Http {
    var r = withContext(Dispatchers.IO) { httpJson(url, method, body, timeout, before = before) }
    var n = 0
    while (r.status == 503 && n++ < 3) { delay(200); r = withContext(Dispatchers.IO) { httpJson(url, method, body, timeout, before = before) } }
    return r
}

/** Читання: коли губиться один пакет відповіді, міст дошле його лише за 1,5–9 с (так влаштований його TCP). Не чекаємо, а питаємо ще раз. */
private suspend fun askAgain(url: String): Http {
    val end = System.currentTimeMillis() + 9000
    for (n in 0 until 4) try { return ask(url, timeout = Patience.wait(900, n)) } catch (e: java.io.IOException) { if (System.currentTimeMillis() > end) throw e }
    return ask(url, timeout = Patience.wait(2500, 1))
}

/** Чого Pocket 4K не повідомляє — за групами пресета камери (маски — як у мості, camera_extras.cpp): картинка, звук, екран. */
val PRESET_SILENT = listOf(16 to (0..6).map { "8.$it" }, 32 to (0..6).map { "2.$it" }, 64 to listOf("4.0", "4.1", "4.2", "4.3", "4.5"))

class Bridge(private val scope: CoroutineScope, private val prefs: Prefs) {
    /** Кого стосується «рух» чи «стоп»: голови, зуму й фокуса на об’єктиві — чи всього разом. */
    companion object { const val HEAD = 1; const val LENS = 2; const val ALL = HEAD or LENS }
    var base by mutableStateOf("")
        private set
    var online by mutableStateOf(false)
        private set
    var info by mutableStateOf(Info())
        private set
    var failures by mutableStateOf(0)
        private set
    var finding by mutableStateOf<String?>(null)          // код етапу пошуку моста або null

    val decoded = mutableStateMapOf<String, Decoded>()
    var rev by mutableStateOf(0)                            // лічильник локальних змін (очікувані значення)
        private set
    private val pending = HashMap<String, Pair<Vals, Long>>()
    private var epoch = 0L
    private var seq = 0L
    private var lastOk = 0L
    private var activeAt = 0L
    private var pollJob: Job? = null
    @Volatile private var wake = false

    // BMPCC Link — свій UDP-канал (core/Link.kt). Поки міст відповідає по ньому — живемо на ньому; мовчить (стара
    // прошивка, UDP закрито) — працює колишнє опитування HTTP.
    private val link = Link { st -> scope.launch { applyLink(st) } }
    init { Patience.link = link }
    val linkActive: Boolean get() = link.alive
    /** Скільки йде запит до моста й відповідь, мс (згладжено). */
    val linkRtt: Float get() = link.rtt
    /** Зв’язок із мостом зараз повільний: пакети стоять у черзі — усе, що може зачекати, шлемо рідше. */
    val slow: Boolean get() = link.alive && link.rtt > 260f
    /** Голову давно ніхто не рухав. */
    val calm: Boolean get() = System.currentTimeMillis() - keenAt > 10_000
    /** Пауза між опитуваннями: на повільному зв’язку — удвічі довша. */
    fun rest(ms: Long): Long = if (slow) ms * 2 else ms
    /** Чекати до наступного опитування. Скільки — питаємо щоразу заново: рух чи дія людини не мають ждати кінця довгої паузи. */
    suspend fun pause(ms: () -> Long) { val t = System.currentTimeMillis(); while (true) { val left = ms() - (System.currentTimeMillis() - t); if (left <= 0) return; delay(minOf(left, 100L)) } }
    @Volatile private var keenAt = 0L
    /** Голова їде, йде програма чи стеження: стан моста потрібен часто. Кличуть, поки це триває. */
    fun keen() { keenAt = System.currentTimeMillis() }
    /** Скільки мс від моста нічого не чути (Link — відповідає 4–10 разів на секунду; HTTP — на кожне опитування й кожну команду голові). */
    val silentMs: Long get() = System.currentTimeMillis() - maxOf(link.lastRx, lastOk, moveOk)
    @Volatile private var moveOk = 0L
    /** Скільки йде команда руху до голови, с: по Link — половина дороги й радіо, по HTTP — майже весь запит. */
    val moveDelay: Double get() = if (link.alive) (link.rtt / 2000.0 + 0.05).coerceIn(0.06, 0.4) else (httpMove * 0.0007 + 0.05).coerceIn(0.1, 0.8)
    @Volatile private var httpMove = 130f
    private var linkPartsSeq = -1L
    private val linkParts = HashSet<Int>()

    // Перезапуск моста (29.12.2026, «камера не на зв’язку»). До прошивки 2.2.15 міст після кожного старту рахував сесії й зміни спочатку.
    // Камера під’єдналась раніше, ніж озвався Wi-Fi, — сесія «та сама», лічильник менший, і програма вважала свіжі відповіді
    // запізнілими, доки лічильник не дожене старого (хоч і годину), а на екрані стояло останнє, що встигла: «підключається…». Новий міст
    // чисел не повторює, але старих ще багато, тож перезапуск розпізнаємо самі.
    /** Скільки разів міст починав спочатку: що він уміє, яка в ньому прошивка й межі — треба питати ще раз. */
    var boots by mutableStateOf(0); private set
    private var top = 0L                                    // найбільший лічильник змін, що його ми бачили в цій сесії
    private var epochWas = -1L                              // попередня сесія: її пакет міг просто запізнитися
    private var backAt = 0L; private var backN = 0          // стани «з минулого» поспіль: відколи й скільки
    private var wantAll = false                             // лічильник пішов назад: чекаємо відповіді саме на «дай усе»
    @Volatile private var allTill = 0L                      // доти просимо все: в дорозі ще можуть бути відповіді на давніші питання
    /** Почалася нова сесія моста чи камери — усе, що знали, перечитуємо. */
    private fun session(ep: Long, sq: Long) {
        // камера під’єдналась знову — номер сесії більший на одиницю, а лічильник змін росте далі; інакше — міст стартував
        if (epoch != 0L && (sq < top || ep !in epoch..epoch + 50)) { boots++; limitsAt = 0L }
        wantAll = ep == epoch
        if (wantAll) allTill = System.currentTimeMillis() + (link.rtt * 4).toLong().coerceIn(1000, 4000)
        epochWas = epoch; epoch = ep; seq = 0; top = 0; backN = 0
        decoded.clear(); linkParts.clear(); linkPartsSeq = -1
    }
    /** Стан «з минулого»: пакет, що запізнився, за мить обженуть свіжі; якщо ж ідуть лише такі — міст рахує спочатку. */
    private fun again(now: Long): Boolean {
        if (backN == 0 || now - backAt > 4000) { backAt = now; backN = 0 }
        return ++backN >= 3 && now - backAt >= 600
    }

    // Запис: Pocket 4K не повідомляє зупинку — стан веде міст (rec/recMs), а ми — коротко після своєї команди
    var recording by mutableStateOf(false)
        private set
    var recStartedAt by mutableStateOf(0L)
        private set
    private var recHoldUntil = 0L
    var shutterKind by mutableStateOf<String?>(null)
        private set
    var tick by mutableStateOf(0)                           // змінюється раз на секунду (таймер запису)
        private set

    fun connect(host: String) {
        val b = normalizeBase(host)
        if (b == base) return
        base = b
        epoch = 0; seq = 0; top = 0; epochWas = -1; backN = 0; wantAll = false
        decoded.clear(); pending.clear()
        online = false
        if (b.isNotEmpty()) prefs.set("host", b)
        limits = CamModel()                                      // інший міст — межі заново
        startLimits(); startCamx()
        poke()
    }

    fun touch() { activeAt = System.currentTimeMillis() }
    private fun poke() { wake = true }

    fun start() {
        if (pollJob != null) return
        pollJob = scope.launch {
            launch { while (true) { delay(1000); tick++ } }
            // «Я тут» по Link: наступне — коли прийшла відповідь на попереднє (або час вийшов), і не частіше ніж 10 разів на секунду,
            // у спокої — 4. До 24.12.2026 слали 10/с наосліп: щойно радіозв’язок слабшав, пакети ставали в чергу до моста (заміряно на
            // справжньому: 0,8 с і більше половини втрачено), і разом із ними запізнювались команди голові. Міст мовчить — раз на 0,4 с.
            launch(Dispatchers.IO) {
                while (true) {
                    val b = base
                    val t = System.currentTimeMillis()
                    // мовчав довше, ніж триває перешкода, — може, перезапускався: просимо все, хоч би який був лічильник
                    if (!link.alive) allTill = t + 1000
                    if (b.isNotEmpty()) { link.target(b); link.hello(epoch, if (t < allTill) 0 else seq) }
                    val gap = if (!link.alive) 400L else if (t - activeAt < 3000) 100L else if (t - keenAt < 1500) 200L else 250L
                    val most = if (link.alive) (link.rtt * 2.5f).toLong().coerceIn(250, 1000) else 400L
                    do { delay(20); val past = System.currentTimeMillis() - t } while (past < gap || link.waiting && past < most)
                }
            }
            while (true) {
                if (link.alive) {                                    // стан приходить сам (applyLink) — лише ознака «повільно»
                    online = true
                    failures = if (System.currentTimeMillis() - link.lastRx > 900) 1 else 0
                    delay(200)
                    continue
                }
                val next = poll()
                var waited = 0L
                wake = false
                while (waited < next && !wake) { delay(50); waited += 50 }
            }
        }
    }

    // Опитування: 4/с лише 3 с після дії чи зміни; у спокої — раз на 0,8 с. «Немає зв’язку» — після 3 невдач і 6 с.
    private suspend fun poll(): Long {
        if (base.isEmpty()) return 1000
        return try {
            val knew = top; val askedEp = epoch
            val from = if (failures > 0) 0L else seq        // після перерви — усе: міст міг перезапуститися
            val r = askAgain("$base/api/state?since=$from&epoch=$askedEp")
            val b = r.body.obj()
            if (r.status != 200 || b["items"] == null) throw BridgeError("bad")
            failures = 0
            lastOk = System.currentTimeMillis()
            online = true
            val ep = (b.num("epoch") ?: 0.0).toLong(); val sq = (b.num("seq") ?: 0.0).toLong()
            if (epoch != askedEp || ep == epoch && sq in knew until top) return 100      // поки чекали, Link розповів новіше
            // відповідь свіжіша за питання, а лічильник менший, ніж ми вже бачили, — міст перезапустився
            val back = ep == epoch && sq < knew; val all = ep != epoch || from == 0L
            if (ep != epoch || back) session(ep, sq)
            top = sq; if (all || !back) { seq = sq; wantAll = false }
            info = Info(
                ble = b.str("ble"), camera = b.str("camera"), model = b.str("model"), proto = b.str("proto"),
                status = b.num("status")?.toInt(), tc = b["tc"] as? String, ip = b.str("ip"), name = b.str("name"),
                rec = b["rec"] as? Boolean, recMs = (b.num("recMs") ?: 0.0).toLong(), error = b.str("error"),
            )
            onInfo()
            preferIp()
            var changed = false
            for (it in b["items"].arr()) {
                val a = it.arr()
                if (a.size < 4) continue
                val key = "${(a[0] as Double).toInt()}.${(a[1] as Double).toInt()}"
                val type = (a[2] as Double).toInt()
                val vals = decodeValues(type, hexBytes(a[3] as String))
                val fresh = a.getOrNull(4) != 0.0
                decoded[key] = Decoded(type, vals, fresh)
                memoReport(key, vals, fresh)
                confirmPending(key, vals)
                if (key == "0.2") irisLearn((vals as? Nums)?.get(0))
                if (key == "1.11") shutterKind = "angle"
                if (key == "1.12") shutterKind = "speed"
                if (key == "10.1" && fresh && vals is Nums) setRec(vals[0] == 2.0)
                if (!key.startsWith(POWER)) changed = true
            }
            if (changed) activeAt = System.currentTimeMillis()
            if (back && !all) 50 else if (System.currentTimeMillis() - activeAt < 3000) 250 else 800        // значень тут немає — одразу питаємо все
        } catch (e: Exception) {
            failures++
            if (failures >= 3 && System.currentTimeMillis() - lastOk > 6000) online = false
            if (failures < 3) 300 else 1000
        }
    }

    // Стан по Link: те саме, що й з /api/state, але двійково й без опитування. Пізні пакети (UDP міняє порядок) зі
    // старішим seq не застосовуються — інакше старе значення перекрило б нове.
    private fun applyLink(st: LinkState) {
        val now = System.currentTimeMillis()
        val old = if (st.epoch == epoch) st.seq < top else st.epoch == epochWas
        if (old && !again(now)) return
        if (old || st.epoch != epoch) session(st.epoch, st.seq)
        backN = 0; top = st.seq
        lastOk = now; failures = 0; online = true
        info = Info(ble = st.ble, camera = st.camera, model = st.model, proto = st.proto, status = st.status, tc = null,
            ip = st.ip, name = st.name, rec = st.rec, recMs = st.recMs, error = st.error)
        onInfo()
        var changed = false
        for (it in st.items) {
            val key = "${it.cat}.${it.param}"
            val vals = decodeValues(it.type, it.data)
            decoded[key] = Decoded(it.type, vals, it.fresh)
            memoReport(key, vals, it.fresh)
            confirmPending(key, vals)
            if (key == "0.2") irisLearn((vals as? Nums)?.get(0))
            if (key == "1.11") shutterKind = "angle"
            if (key == "1.12") shutterKind = "speed"
            if (key == "10.1" && it.fresh && vals is Nums) setRec(vals[0] == 2.0)
            if (key in LIMIT_KEYS) limitsAt = 0L               // інший об’єктив, фокусна чи формат — межі вже інші
            if (it.cat != 9) changed = true
        }
        if (changed) activeAt = now
        // Доки просимо все, числа не просуваємо: у відповідях на давніші питання є лише частина значень (чи й жодного)
        if (now < allTill || wantAll && st.items.isEmpty()) return
        wantAll = false
        // since просуваємо лише коли прийшли всі частини відповіді (зазвичай вона одна)
        if (st.seq != linkPartsSeq) { linkPartsSeq = st.seq; linkParts.clear() }
        linkParts += st.part
        if (st.last && linkParts.size == st.part + 1) seq = st.seq
        if (ipTried.isEmpty()) scope.launch { preferIp() }
    }

    // Міст знайдено за ім’ям (bmpcc.local) — далі говоримо з ним за IP, який він сам повідомляє: macOS шукає *.local
    // повільно й не завжди (01.12: curl не дочекався імені за 5 с, а за IP міст відповідав за 0,3 с) — програма
    // губила зв’язок. Ім’я лишається запасним: пошук пробує bmpcc.local, якщо IP зміниться.
    private var ipTried = ""
    private suspend fun preferIp() {
        val host = base.removePrefix("http://").substringBefore('/').substringBefore(':')
        val ip = info.ip
        if (host.isEmpty() || host.first().isDigit() || ip == ipTried || ip == "0.0.0.0" ||
            !Regex("""\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}""").matches(ip)) return
        ipTried = ip
        val nb = "http://$ip"
        if (withContext(Dispatchers.IO) { Discovery.probe(nb, 1200) } != null) { base = nb; prefs.set("host", nb) }
    }

    private fun onInfo() {
        val rec = info.rec ?: return
        if (System.currentTimeMillis() < recHoldUntil) return
        val since = System.currentTimeMillis() - info.recMs
        if (rec != recording) { recording = rec; recStartedAt = since }
        else if (rec && kotlin.math.abs(since - recStartedAt) > 1500) recStartedAt = since
    }
    private fun setRec(on: Boolean) {
        if (on && !recording) recStartedAt = System.currentTimeMillis()
        recording = on
    }
    val recordingSeconds: Long get() { tick; return if (recording) max(0, (System.currentTimeMillis() - recStartedAt) / 1000) else 0 }

    // Очікуване значення (щойно надіслане) тримаємо, доки камера не повідомить саме його, але не довше 4 с. Раніше
    // перший же звіт камери (часто запізнілий, зі старим значенням) скидав його — цифра відкочувалась назад і знову
    // вперед, і здавалося, що налаштування «не доходить» до краю (побажання: «замечено во всех настройках»).
    private fun confirmPending(key: String, v: Vals) {
        val p = pending[key] ?: return
        if (unsent(key)) return                       // новіше значення ще в черзі чи в дорозі
        if (p.second < System.currentTimeMillis() || sameVals(p.first, v)) pending.remove(key)
    }
    private fun sameVals(a: Vals, b: Vals): Boolean = when {
        a is Nums && b is Nums -> a.v.size <= b.v.size && a.v.indices.all { i -> kotlin.math.abs(a.v[i] - b.v[i]) <= maxOf(0.6, kotlin.math.abs(a.v[i]) * 0.01) }
        a is Str && b is Str -> a.s == b.s
        else -> false
    }

    // ---- Діафрагма. Частина об’єктивів f-число (0.2) ігнорує — працює лише нормована 0…1 (0.3): 0 — відкрита,
    // 1 — закрита, f-число лінійне в «стопах» (AV = AVвідкр + x·(AVзакр − AVвідкр)); перевірено 01.12.2026 на Pocket 4K
    // (0 → f/4.4, 0,5 → f/9.5, 1 → f/21). Межі об’єктива визначає міст (limits.avLo/avHi).
    // Нове f-число камера повідомляє лише через 3–4 с після команди (мотор об’єктива; заміряно 01.12.2026, одразу кінцеве
    // значення, без проміжних; ISO і баланс — до 1 с), тож до того показуємо надіслане, а не старе.
    private var irisWant = Double.NaN                            // f-число (AV), якого просять: його й показуємо, поки об’єктив їде
    private var irisSentAt = 0L
    private var irisAvAt = 0L                                    // коли камера востаннє повідомила ІНШЕ f-число
    private var irisAvLast = Double.NaN
    private var irisJob: Job? = null
    private var irisOwn = false
    private val irisLo get() = limits.avLo                      // AV повністю відкритої (з моста; типово f/2.8)
    private val irisHi get() = limits.avHi                      // AV закритої (типово f/22)
    private fun irisWaiting() = !irisWant.isNaN() && irisSentAt > irisAvAt && System.currentTimeMillis() - irisSentAt < IRIS_LAG
    private fun irisLearn(av: Double?) {                         // камера повідомила ІНШЕ f — надіслане вже не показуємо
        if (av != null && (irisAvLast.isNaN() || kotlin.math.abs(av - irisAvLast) > 0.01)) { irisAvLast = av; irisAvAt = System.currentTimeMillis() }
    }
    /** f-число об’єктива зараз (з 0.2) і межі діапазону (f відкритої, f закритої) — для показу. */
    fun irisRange(): Pair<Double, Double> = fnumberFromAV(irisLo) to fnumberFromAV(irisHi)
    /** f-число для показу: те, що просили, поки об’єктив їде, або з камери. */
    fun irisF(): Double? {
        rev
        if (irisWaiting()) return fnumberFromAV(irisWant)
        return num(0, 2)?.let { fnumberFromAV(it) }
    }
    // Як ходить об’єктив (LUMIX 35-100, жива камера, 25.12.2026): щаблями по ~0,051 шкали (чверть ступеня). Команду, ближчу за щабель
    // (≈0,055), камера мовчки пропускає; дальшу — округлює до цілого числа щаблів. Тому на шкалі «Зйомки» мала зміна не діяла зовсім:
    // програма 7 с показувала задане й верталась до старого. Тепер задане доводимо: камера повідомила нове f (за 1–2,5 с) чи промовчала —
    // звіряємо, і якщо до заданого ще ближчий щабель є, досилаємо команду, якої об’єктив послухає.
    private fun irisAv(): Double? = (decoded["0.2"]?.vals as? Nums)?.get(0)
    private fun irisPos(): Double? = (decoded["0.3"]?.vals as? Nums)?.get(0)?.coerceIn(0.0, 1.0)
    // Ступенів на всю шкалу — від нинішнього положення до закритої: біля відкритої об’єктив повідомляє одне й те саме f на різних щаблях
    private fun irisSpan(x: Double, av: Double) = if (x < 0.8) ((irisHi - av) / (1 - x)).coerceIn(2.0, 9.0) else irisHi - irisLo
    private fun irisPart(av: Double): Double {
        val x = irisPos(); val a = irisAv()
        return if (av <= irisLo + 0.02) 0.0 else if (av >= irisHi - 0.02) 1.0 else if (x == null || a == null) ((av - irisLo) / (irisHi - irisLo)).coerceIn(0.0, 1.0)
            else (x + (av - a) / irisSpan(x, a)).coerceIn(0.0, 1.0)
    }
    private fun irisOf(part: Double): Double { val x = irisPos(); val a = irisAv(); return if (x == null || a == null) irisLo + part * (irisHi - irisLo) else (a + (part - x) * irisSpan(x, a)).coerceIn(irisLo, irisHi) }
    /** Крок діафрагми: dir +1 — закрити (більше f), −1 — відкрити; крок — третина ступеня (один щабель об’єктива). */
    fun irisStep(dir: Int) {
        val now = (if (irisWaiting()) irisWant else irisAv() ?: irisPos()?.let { irisLo + it * (irisHi - irisLo) }) ?: return
        irisTo((now + dir / 3.0).coerceIn(irisLo, irisHi))
    }
    /** Поставити f-число (шкала «Зйомки»): через нормовану — працює й з об’єктивами, що ігнорують 0.2. */
    fun irisSetF(f: Double) = irisTo(avFromFnumber(f).coerceIn(irisLo, irisHi))
    /** Діафрагма за рівнем «світла» (пульти NDI): 0 — темно (закрита), 1 — світло (відкрита). */
    fun irisSetLevel(level: Double) = (1.0 - level).coerceIn(0.0, 1.0).let { irisTo(irisOf(it), it) }
    private fun irisTo(av: Double, part: Double = irisPart(av)) {
        val x0 = irisPos(); val a0 = irisAv(); val d0 = part - (x0 ?: part)
        // Менше за щабель — одразу просимо стільки, щоб об’єктив рушив: інакше перша команда марна, і друга піде аж за дві з половиною секунди
        val far = if (x0 != null && a0 != null && kotlin.math.abs(av - a0) > IRIS_NEAR && kotlin.math.abs(d0) < IRIS_LEAST) (x0 + (if (av < a0) -IRIS_LEAST else IRIS_LEAST)).coerceIn(0.0, 1.0) else part
        irisJob?.cancel(); irisWant = av; irisPut(far)
        irisJob = scope.launch {
            var still = 0; var from = x0                         // скільки команд поспіль положення не змінили — тоді просимо трохи далі
            repeat(3) { n ->
                val sent = irisSentAt
                while (irisAvAt < sent && System.currentTimeMillis() - sent < IRIS_REPLY) delay(50)
                delay(150)                                       // f і положення камера повідомляє окремо
                val a = irisAv(); val x = irisPos()
                if (a == null || x == null || irisProbing || kotlin.math.abs(av - a) < IRIS_NEAR) return@launch irisForget()
                still = if (from != null && kotlin.math.abs(x - from) < 0.01) still + 1 else 0; from = x
                val d = (av - a) / irisSpan(x, a); val to = (x + (if (d < 0) -1 else 1) * maxOf(kotlin.math.abs(d), IRIS_LEAST + 0.02 * still)).coerceIn(0.0, 1.0)
                if (n == 2 || kotlin.math.abs(to - x) < 0.01) return@launch irisForget()       // далі нікуди: показуємо те, що є
                irisPut(to)
            }
        }
    }
    private fun irisPut(x: Double) { irisSentAt = System.currentTimeMillis(); rev++; irisOwn = true; try { set(0, 3, x) } finally { irisOwn = false } }
    /** Діафрагму веде вже щось інше (автодіафрагма, пресет, «Експерт») або все зроблено: показуємо те, що повідомляє камера. */
    private fun irisForget() { irisWant = Double.NaN; rev++; irisJob?.cancel() }

    // ---- фокус A/B/C, сцени, блокування під час запису — у мості (/api/camx), спільне для веба й програм
    var camx by mutableStateOf<Map<String, Any?>>(emptyMap())
        private set
    suspend fun camxOp(q: Map<String, String> = emptyMap()): Map<String, Any?> {
        if (base.isEmpty()) throw BridgeError("e_nobase")
        val qs = if (q.isEmpty()) "" else "?" + q.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        val url = "$base/api/camx$qs"
        val r = when { q.isEmpty() -> askAgain(url); q["focus"] == "set" -> ask(url, timeout = 700); else -> try { ask(url, timeout = Patience.wait(1500)) } catch (e: java.io.IOException) { ask(url, timeout = Patience.wait(4000)) } }
        val b = r.body.obj()
        if (r.status != 200) throw BridgeError(b.str("error").let { if (it == "locked") "e_locked" else if (it == "no camera") "e_cam" else if (it == "focus unknown") "e_focus_unknown" else "e_rej" })
        camx = b
        return b
    }

    // Положення фокуса повзунком: за раз летить одне значення, наступним — завжди найновіше; без відповіді 0,7 с — ще раз. До 25.12.2026
    // повзунок увесь цей час (до 4 с, а останнє значення за ним у черзі — і 8) не діяв.
    private var focusWant: Float? = null
    private var focusJob: Job? = null
    fun focusTo(x: Float, fail: (Throwable) -> Unit) {
        userFocus(); focusWant = x
        if (focusJob?.isActive == true) return
        focusJob = scope.launch {
            var ok = System.currentTimeMillis()
            while (true) {
                val v = focusWant ?: break; focusWant = null
                try { camxOp(mapOf("focus" to "set", "v" to num3(v.toDouble()))); ok = System.currentTimeMillis() }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { if (e is BridgeError || System.currentTimeMillis() - ok > 6000) { focusWant = null; fail(e); break }; if (focusWant == null) focusWant = v }
                delay(60)
            }
        }
    }

    // ---- Пресети камери (сцени 1–10 у мості). Міст зберігає те, що камера повідомляє, а колір, звук і свій екран Pocket 4K не
    // повідомляє — до 23.12.2026 вони мовчки випадали з пресета. Тепер програма додає їх зі своєї пам’яті заданих значень
    // (extra: [кат, парам, тип, довжина, дані…]), а після повернення пресета показує саме їх. Стара прошивка моста цього не
    // вміє — тоді ця частина лежить у програмі, і команди шле вона сама.
    private fun presetExtra(groups: Int): String = PRESET_SILENT.filter { it.first and groups != 0 }.flatMap { it.second }.mapNotNull { k ->
        val p = PARAM_BY_KEY[k] ?: return@mapNotNull null
        val v = vals(p.cat, p.param) as? Nums
        if (v == null || !assumed(p.cat, p.param)) null
        else { val d = encodeValues(p.type, toCam(k, v)); (byteArrayOf(p.cat.toByte(), p.param.toByte(), p.type.toByte(), d.size.toByte()) + d).hex() }
    }.joinToString("")
    suspend fun presetSave(i: Int, groups: Int) {
        val extra = presetExtra(groups)
        val r = camxOp(mapOf("scene" to "save", "i" to "$i", "groups" to "$groups") + (if (extra.isEmpty()) emptyMap() else mapOf("extra" to extra)))
        prefs.set("preset.$i", if (r.bool("extra")) "" else extra)
    }
    suspend fun presetLoad(i: Int) {
        irisForget()
        val r = camxOp(mapOf("scene" to "load", "i" to "$i"))
        val sent = r["loaded"] != null                       // міст уже надіслав камері все сам — лише показати
        val b = hexBytes(if (sent) r.str("loaded") else prefs.get("preset.$i").orEmpty())
        var o = 0
        while (o + 4 <= b.size) {
            val n = b[o + 3].toInt() and 0xFF
            if (o + 4 + n > b.size) break
            val c = b[o].toInt(); val p = b[o + 1].toInt()
            (decodeValues(b[o + 2].toInt() and 0xFF, b.copyOfRange(o + 4, o + 4 + n)) as? Nums)?.let { val k = "$c.$p"; if (sent && (k != "8.3" || it[3] == 0.0)) memoAssume(k, fromCam(k, it)) else set(c, p, fromCam(k, it)) }
            o += 4 + n
        }
    }
    suspend fun presetClear(i: Int) { camxOp(mapOf("scene" to "clear", "i" to "$i")); prefs.set("preset.$i", "") }

    private var camxJob: Job? = null
    private fun startCamx() {
        camxJob?.cancel()
        camxJob = scope.launch { while (true) { if (online) runCatching { camxOp() }
            // Крутили фокус після останнього читання — перечитати за мить (де він тепер); інакше зрідка. До 25.12.2026 перечитували
            // після КОЖНОЇ зміни будь-якого параметра: відповідь моста — кілька пакетів поспіль, і поруч губилися самі команди
            val t = System.currentTimeMillis(); val n = boots
            pause { if (boots != n) 0 else if (camx["focus"].obj().bool("moving")) 800 else rest(if (focusUserAt > t) 1500 else if (!online) 1000 else 10_000) } } }
    }

    // ---- межі камери й об’єктива — з моста (/api/limits): при підключенні, при зміні об’єктива чи формату, далі раз на хвилину
    var limits by mutableStateOf(CamModel())
        private set
    val camModel: CamModel get() = limits
    fun shutterMin(): Int = limits.shutterMin
    val irisProbing: Boolean get() = limits.lensProbing
    val irisKnown: Boolean get() = limits.lensKnown
    private suspend fun fetchLimits(probe: Boolean = false) {
        if (base.isEmpty()) return
        val r = if (probe) ask("$base/api/limits?probe=1", timeout = 3000) else askAgain("$base/api/limits")
        if (r.status == 200 && r.body.obj()["iso"] != null) limits = CamModel.fromJson(r.body.obj())
    }
    /** «Визначити» — міст відкриє й закриє діафрагму й запам’ятає межі об’єктива. */
    fun lensProbe() { scope.launch { runCatching { fetchLimits(probe = true) } } }
    private var limitsJob: Job? = null
    @Volatile private var limitsAt = 0L
    private fun startLimits() {
        limitsJob?.cancel()
        limitsJob = scope.launch { while (true) {
            if (online) { limitsAt = System.currentTimeMillis(); runCatching { fetchLimits() } }
            delay(if (!online) 500 else 1000)
            while (online && !limits.lensProbing && System.currentTimeMillis() - limitsAt < (if (limits.lensKnown) 60_000 else 5000)) delay(250)
        } }   // щойно з’явився зв’язок — одразу (назва об’єктива, межі)
    }

    // ---- значення
    fun vals(cat: Int, param: Int): Vals? {
        rev
        val k = "$cat.$param"
        pending[k]?.let { (v, until) -> if (until > System.currentTimeMillis() || unsent(k)) return v }
        val d = decoded[k]?.vals
        return remembered(k, d) ?: d
    }

    // ---- Пам’ять заданих значень (06.12.2026). Камера не повідомляє частину параметрів узагалі (корекція кольору 8.x, звук
    // 2.x, екран 4.x…) — «наосліп» (30 параметрів зі 88 за даними живої камери). Задане значення ми тримали лише 4 с
    // (confirmPending, 01.12), потім повзунок падав до типового, хоча на камері лишалось задане: «кожного разу значення
    // повзунків за замовчуванням, а реальні налаштування інші». Тепер останнє ЗАДАНЕ з програми пам’ятаємо — і в межах
    // сеансу, і в налаштуваннях (окремо для моделі камери) — та показуємо, поки камера не повідомить іншого.
    // Пам’ять — лише для параметрів, яких камера в цьому підключенні не повідомляє (немає запису чи він «з минулого
    // підключення»): повідомлені камерою параметри (ISO, баланс, витримка…) камера підтверджує сама, її слову віримо.
    // База — що камера повідомляла в мить, коли ми задавали: повідомила потім інше (нове підключення, зміна на самій
    // камері чи в іншій програмі) — пам’ять забуваємо. «Скинути корекцію» (8.7) очищує пам’ять корекції кольору.
    private class Memo(val v: Nums, val base: Nums?, val epoch: Long)
    private val memo = HashMap<String, Memo>()
    private val memoDirty = HashSet<String>()
    private val undo = HashMap<String, Memo?>()
    private var memoFor: String? = null
    @Volatile private var memoSaving = false
    private fun memoId() = "as." + info.model.ifEmpty { "-" }.hashCode().toUInt().toString(16)
    private fun memoEnc(m: Memo) = "${m.epoch};${m.v.v.joinToString(",")};${m.base?.v?.joinToString(",") ?: "-"}"
    private fun memoDec(s: String): Memo? = try {
        val p = s.split(';')
        if (p.size != 3) null
        else Memo(Nums(p[1].split(',').map { it.toDouble() }), if (p[2] == "-") null else Nums(p[2].split(',').map { it.toDouble() }), p[0].toLong())
    } catch (e: Exception) { null }

    private fun ensureMemo() {
        val id = memoId()
        if (memoFor == id) return
        val loaded = HashMap<String, Memo>()
        for (k in PARAM_BY_KEY.keys) prefs.get("$id.$k")?.let { memoDec(it) }?.let { loaded[k] = it }
        // До 2.2.10 яскравість Offset до камери не діяла (toCam): число запам’яталось, а картинка лишилась незмінною — забути його один раз
        val stale = prefs.get("$id.offsetY") == null && loaded["8.3"]?.v?.get(3)?.let { it != 0.0 } == true
        if (stale) loaded["8.3"]!!.let { loaded["8.3"] = Memo(Nums(it.v.v.take(3) + 0.0), it.base, it.epoch) }
        synchronized(memo) { memo.clear(); memo.putAll(loaded); memoDirty.clear() }
        memoFor = id
        prefs.set("$id.offsetY", "1"); if (stale) memoSave("8.3")
    }
    /** Показати запам’ятане (не відкинуте: камера досі повідомляє те саме, що при заданні). */
    private fun remembered(k: String, d: Vals?): Vals? {
        ensureMemo()
        val m = synchronized(memo) { memo[k] } ?: return null
        return if (m.base == d as? Nums) m.v else null
    }
    /** Значення, що зараз показується, — не від камери, а задане з програми (камера його не повідомляє). */
    fun assumed(cat: Int, param: Int): Boolean { rev; val k = "$cat.$param"; return remembered(k, decoded[k]?.vals) != null }

    private fun memoSave(k: String) {
        synchronized(memo) { memoDirty += k }
        if (!memoSaving) { memoSaving = true; scope.launch { delay(700); memoFlush() } }       // повзунок шле значення часто — пишемо рідко
    }
    private fun memoFlush() {
        val id = memoId()
        memoSaving = false
        val rows = synchronized(memo) { memoDirty.map { it to memo[it] }.also { memoDirty.clear() } }
        for ((k, m) in rows) prefs.set("$id.$k", if (m != null) memoEnc(m) else "")
    }
    private fun memoRemember(cat: Int, k: String, v: Vals) {
        if (v !is Nums || cat !in 1..8) return
        ensureMemo()
        val d = decoded[k]
        val old = synchronized(memo) { memo[k] }
        if (old == null && d != null && d.fresh) return                 // камера сама повідомляє цей параметр — вона й підтвердить
        if (!unsent(k)) undo[k] = old                                   // не дійде до камери — повернемо попереднє (23.12.2026)
        synchronized(memo) { memo[k] = Memo(v, if (old != null) old.base else d?.vals as? Nums, epoch) }
        memoSave(k)
    }
    /** Значення поставив міст (пресет) — показати й запам’ятати, нічого не надсилаючи. */
    private fun memoAssume(k: String, v: Nums) {
        ensureMemo()
        synchronized(memo) { memo[k] = Memo(v, decoded[k]?.vals as? Nums, epoch) }
        memoSave(k); rev++
    }
    /** Прийшов запис від камери (чи міста): інше, ніж було при заданні, — або нове підключення — камері віримо. */
    private fun memoReport(k: String, v: Vals, fresh: Boolean) {
        ensureMemo()
        val m = synchronized(memo) { memo[k] } ?: return
        if (m.base == v as? Nums && !(fresh && epoch != m.epoch)) return
        synchronized(memo) { memo.remove(k) }
        memoSave(k)
    }
    private fun memoForget(prefix: String) {
        ensureMemo()
        val ks = synchronized(memo) { memo.keys.filter { it.startsWith(prefix) }.also { l -> l.forEach { memo.remove(it) } } }
        ks.forEach { memoSave(it) }
        rev++
    }
    fun num(cat: Int, param: Int, i: Int = 0): Double? = (vals(cat, param) as? Nums)?.get(i)
    fun text(cat: Int, param: Int): String? = (vals(cat, param) as? Str)?.s
    fun known(cat: Int, param: Int) = decoded.containsKey("$cat.$param")
    fun stale(cat: Int, param: Int) = decoded["$cat.$param"]?.fresh == false

    private fun def(p: P): List<Double> = p.fields.map { it.def ?: it.min ?: it.options.firstOrNull()?.first?.toDouble() ?: 0.0 }

    // ---- команди
    fun set(cat: Int, param: Int, v: Vals) {
        val p = PARAM_BY_KEY["$cat.$param"]
        val type = p?.type ?: Ty.I8
        val k = "$cat.$param"
        if ((k == "0.2" || k == "0.3") && !irisOwn) irisForget()
        if (k == "1.11") shutterKind = "angle"
        if (k == "1.12") shutterKind = "speed"
        if (k == "0.0") userFocus()                  // абсолютний фокус — це руки, автофокус по зоні відступає
        val vv = if (v is Nums && p != null && p.fields.isNotEmpty()) Nums(v.v.take(p.fields.size)) else v
        memoRemember(cat, k, vv)
        pending[k] = vv to System.currentTimeMillis() + 4000
        decoded[k]?.let { decoded[k] = it.copy(fresh = true) }
        touch()
        rev++                                        // показати нове значення одразу (до відповіді камери)
        queue(k, encodePacket(cat, param, type, 0, encodeValues(type, toCam(k, vv))))
    }
    // Offset (8.3): четверте число, «яскравість», Pocket 4K не слухає — від −2 до 1 картинка не змінюється, а R, G і B слухає
    // (жива камера, 25.12.2026). Через це «Яскравість» у простих налаштуваннях не робила нічого. Тож додаємо її до кожного кольору.
    private fun toCam(k: String, v: Vals): Vals = if (k != "8.3" || v !is Nums || v.v.size < 4 || v.v[3] == 0.0) v else Nums(List(3) { v.v[it] + v.v[3] } + 0.0)
    /** Навпаки — для значень, що повернулися з пресета: спільна частина трьох кольорів — це яскравість. */
    private fun fromCam(k: String, v: Nums): Nums = if (k != "8.3" || v.v.size < 4 || v.v[3] != 0.0) v else { val m = v.v.take(3).average(); Nums(List(3) { v.v[it] - m } + m) }
    fun set(cat: Int, param: Int, vararg x: Double) = set(cat, param, Nums(x.toList()))
    /** Готові байти значення (64-бітні цілі, як координати 7.3, не вміщаються в Double без втрат). */
    fun setBytes(cat: Int, param: Int, type: Int, data: ByteArray) { touch(); queue("$cat.$param", encodePacket(cat, param, type, 0, data)) }

    fun setField(cat: Int, param: Int, idx: Int, value: Double) {
        val p = PARAM_BY_KEY["$cat.$param"] ?: return
        val base = ((vals(cat, param) as? Nums)?.v ?: def(p)).toMutableList()
        val d = def(p)
        while (base.size < d.size) base += d[base.size]
        if (idx < base.size) base[idx] = value
        set(cat, param, Nums(base))
    }

    fun trigger(cat: Int, param: Int) { if (cat == 8 && param == 7) memoForget("8."); if (cat == 0 && param == 1) userFocus(); if (cat == 0 && param == 5) irisForget(); sendAsync(encodePacket(cat, param, Ty.VOID)) }      // 8.7 — скинути корекцію

    // Відносні команди (фокус): поки попередня ще в дорозі, наступні не стають у чергу, а складаються в одну. Інакше за
    // затримки Wi-Fi їх накопичувалися десятки — фокус «їхав» ще довго після відпускання, переповнювалась черга моста, а
    // повтори Link старих команд міг виконати вдруге (міст пам’ятає лише 8 останніх номерів). 05.12.2026.
    private val offAcc = HashMap<String, DoubleArray>()
    private val offBusy = HashSet<String>()
    // Користувач сам крутить фокус (кнопки, повзунок, A/B/C, AF камери) — автофокус по зоні тоді скасовується (Af.kt).
    @Volatile var focusUserAt = 0L
        private set
    fun userFocus() { focusUserAt = System.currentTimeMillis() }
    fun offset(cat: Int, param: Int, vararg x: Double) { if (cat == 0 && param == 0) userFocus(); offsetSend(cat, param, *x) }
    /** Те саме відносне переміщення, але від автофокуса: ручним керуванням не вважається. */
    fun offsetAuto(cat: Int, param: Int, vararg x: Double) = offsetSend(cat, param, *x)
    private fun offsetSend(cat: Int, param: Int, vararg x: Double) {
        val p = PARAM_BY_KEY["$cat.$param"] ?: return
        val k = "$cat.$param"
        val was = offAcc[k]
        offAcc[k] = DoubleArray(x.size) { ((was?.getOrNull(it) ?: 0.0) + x[it]).coerceIn(-OFFSET_MAX, OFFSET_MAX) }
        if (!offBusy.add(k)) return
        scope.launch {
            try {
                while (true) {
                    val v = offAcc.remove(k) ?: break
                    runCatching { sendRaw(encodePacket(cat, param, p.type, 1, encodeValues(p.type, Nums(v.toList())))) }
                        .onFailure { failed(it); offAcc.remove(k) }       // не дійшло — не доганяємо стрибком
                }
            } finally { offBusy.remove(k) }
        }
    }

    fun record(on: Boolean, onDone: (Throwable?) -> Unit = {}) {
        val cur = (decoded["10.1"]?.vals as? Nums)
        val flags = cur?.get(2) ?: 0.0
        val s1 = cur?.get(3) ?: 0.0
        val s2 = cur?.get(4) ?: 0.0
        val pkt = encodePacket(10, 1, Ty.I8, 0, encodeValues(Ty.I8, Nums(listOf(if (on) 2.0 else 0.0, 0.0, if (on) flags else 0.0, s1, s2))))
        scope.launch {
            val e = runCatching { sendRaw(pkt) }.exceptionOrNull()
            if (e == null) { setRec(on); recHoldUntil = System.currentTimeMillis() + 1500 }
            onDone(e)
        }
    }

    // Пакети одного параметра склеюються: піде лише останній (повзунки шлють часто)
    private val outbox = LinkedHashMap<String, ByteArray>()
    /** Лише для перевірок: команду з цим параметром міст прийняв (true) чи вона не дійшла. */
    @Volatile var onSettled: ((String, Boolean) -> Unit)? = null
    private val inAir = HashMap<String, Long>()       // параметр → номер найновішої пачки з ним, що зараз у дорозі (під замком outbox)
    private fun unsent(k: String) = synchronized(outbox) { k in outbox || k in inAir }
    private var flushing = false
    private var batchNo = 0L
    private var flying = 0
    private fun queue(key: String, pkt: ByteArray) {
        if (synchronized(outbox) { outbox[key] = pkt; flushing.also { flushing = true } }) return
        scope.launch { delay(40); flush() }
    }
    // Найновіше значення не чекає, поки міст підтвердить попереднє. До 25.12.2026 у дорозі була лише одна пачка: губилося підтвердження —
    // і останнє положення повзунка їхало до камери аж після всіх повторів старого, на поганому зв’язку — за секунди. Тепер у дорозі до
    // трьох, а повторюємо лише те, новішого за що ще не надіслали. Без Link (HTTP) — по одній, але на відповідь, що спізнюється, чекаємо
    // не довше секунди: команду міст уже виконав.
    private suspend fun flush() {
        while (true) {
            var n = 0L
            val batch = synchronized(outbox) {
                if (outbox.isEmpty()) { flushing = false; return }
                n = ++batchNo; flying++
                outbox.keys.take(6).map { k -> inAir[k] = n; k to outbox.remove(k)!! }
            }
            val job = scope.launch { deliver(n, batch) }
            if (!link.alive) { withTimeoutOrNull(1000) { job.join() }; while (synchronized(outbox) { flying } >= 3) delay(15); continue }
            delay((link.rtt * 0.6f).toLong().coerceIn(60, 200))
            while (synchronized(outbox) { flying } >= 3) delay(15)
        }
    }
    private suspend fun deliver(n: Long, batch: List<Pair<String, ByteArray>>) {
        fun fresh() = synchronized(outbox) { batch.filter { inAir[it.first] == n } }
        fun pack(): ByteArray? = synchronized(outbox) { fresh().filter { it.first !in outbox } }.let { l -> if (l.isEmpty()) null else l.fold(ByteArray(0)) { a, b -> a + b.second } }
        try {
            val ok = runCatching { sendRaw(true) { pack() } }
                .onFailure { if (fresh().isNotEmpty()) failed(it) }.isSuccess
            val keys = fresh().map { it.first }
            synchronized(outbox) { keys.forEach { inAir.remove(it) } }
            settle(keys, ok)
        } finally { synchronized(outbox) { flying--; batch.forEach { if (inAir[it.first] == n) inAir.remove(it.first) } } }
    }
    // Задане значення тримаємо, поки команда не доставлена: на поганому зв’язку воно поверталося до старого й «стрибало»
    // назад, коли команда доходила (05.12.2026). Доставлена — ще 4 с чекаємо на звіт камери; не дійшла — показуємо те, що в камері.
    private fun settle(keys: List<String>, ok: Boolean) {
        onSettled?.let { f -> keys.forEach { k -> f(k, ok) } }
        var back = false
        for (k in keys) {
            val p = pending[k] ?: continue
            if (unsent(k)) continue
            if (ok) pending[k] = p.first to System.currentTimeMillis() + 4000
            else {
                if (k == "0.3") irisForget()
                pending.remove(k); back = true
                if (k in undo) { val was = undo.remove(k); synchronized(memo) { if (was != null) memo[k] = was else memo.remove(k) }; memoSave(k) }
            }
        }
        if (back) rev++
    }
    /** Надіслати камері ще раз усе, що програма пам’ятає як задане в категорії [prefix] («2.» — звук): камера цих значень не
     *  повідомляє, тож після зміни на ній самій чи перезапуску вони могли розійтися. Повертає, скільки надіслано. */
    fun resend(prefix: String): Int {
        ensureMemo()
        val all = synchronized(memo) { memo.filterKeys { it.startsWith(prefix) }.map { it.key to it.value.v } }
        for ((k, v) in all) { val (c, p) = k.split('.').map(String::toInt); set(c, p, v) }
        return all.size
    }
    /** Скільки команд не дійшло: змінилося — показати [lastError] (раніше невдача проходила мовчки). */
    var errors by mutableStateOf(0)
        private set
    var lastError by mutableStateOf<String?>(null)

    private fun failed(e: Throwable) { if (e is kotlinx.coroutines.CancellationException) return; lastError = e.message; errors++ }
    private fun sendAsync(pkt: ByteArray) { scope.launch { runCatching { sendRaw(pkt) }.onFailure { failed(it) } } }

    // Сетевий збій — один повтор через 0,3 с; «камера не підключена» (409) не повторюємо. «Міст зайнятий» (черга на
    // камеру повна чи мало пам’яті) — не обрив: чекаємо й повторюємо до ~1,5 с, користувач цього не помічає.
    suspend fun sendRaw(pkt: ByteArray) = sendRaw(false) { pkt }
    /** [pkt] питаємо перед кожною спробою: null — надсилати вже нічого (є новіше значення). [same] — удруге те саме не шкодить (не «додати»). */
    private suspend fun sendRaw(same: Boolean, pkt: () -> ByteArray?) {
        if (base.isEmpty()) throw BridgeError("e_nobase")
        repeat(BUSY_TRIES) {
            if (sendRawOnce(same, pkt)) return
            delay(150)
        }
        throw BridgeError("e_busy")
    }

    /** true — міст прийняв; false — міст зайнятий (варто повторити); інші відмови — виняток. */
    private suspend fun sendRawOnce(same: Boolean, pkt: () -> ByteArray?): Boolean {
        // стара прошивка на повну чергу відповідає тим самим, що й «камера не підключена», — тоді вирішує стан Bluetooth
        val camUp = info.ble == "connected"
        if (link.alive) {                                            // Link: з номером і підтвердженням, повтор до 2,5 с
            val r = link.command('C') { pkt()?.let { p -> ByteArray(2 + p.size).also { it[0] = p.size.toByte(); it[1] = (p.size shr 8).toByte(); p.copyInto(it, 2) } } }
            if (r == Link.GONE) return true
            if (r != null) {
                if (r > 0) { touch(); return true }
                if (r == -4 || r == -2 && camUp) return false
                throw BridgeError(if (r == -1) "e_rej" else if (r == -3) "e_locked" else "e_cam")
            }                                                         // без підтвердження — спробуємо ще й HTTP
        }
        val r = withContext(Dispatchers.IO) {
            suspend fun post(t: Int) = pkt()?.let { httpJson("$base/api/raw", "POST", it.hex(), t) }
            // відповідь спізнюється частіше, ніж губиться сама команда: не тримаємо чергу, а питаємо ще раз — поки не прийде новіше значення
            if (same) for (t in intArrayOf(900, 1000, 1200, 1500)) try { return@withContext post(t) } catch (e: java.io.IOException) { delay(80) }
            try { post(if (same) 2000 else 4000) } catch (e: Exception) { if (same) throw e; delay(300); post(4000) }
        } ?: return true
        // налаштування заблоковано під час запису (прошивка до 24.12.2026 писала це в тілі, а код давала 500)
        if (r.status == 423 || r.body.obj()["error"] == "locked") throw BridgeError("e_locked")
        if (r.status == 503 || r.status == 409 && camUp) return false
        if (r.status == 409) throw BridgeError("e_cam")
        if (r.status != 200 || r.body.obj()["ok"] != true) throw BridgeError("e_rej")
        touch(); poke()
        return true
    }

    suspend fun resync() {
        if (link.alive) link.command('K', byteArrayOf(1))?.let { if (it > 0) { poke(); return } else throw BridgeError("e_cam") }
        val r = ask("$base/api/resync"); if (r.status != 200) throw BridgeError("e_cam"); poke()
    }
    /** PIN-код, який камера показала на своєму екрані: те саме, що ввести його на екрані моста. */
    suspend fun submitPin(pin: String) {
        val r = ask("$base/api/cmd?a=pin&v=${pin.filter { it.isDigit() }}"); if (r.status != 200) throw BridgeError("e_pin"); poke()
    }
    suspend fun power(on: Boolean) {
        if (link.alive) link.command('K', byteArrayOf(if (on) 3 else 2))?.let { if (it > 0) return else throw BridgeError("e_cam") }
        val r = ask("$base/api/power?on=${if (on) 1 else 0}"); if (r.status != 200) throw BridgeError("e_cam")
    }

    // ---- рух голови: по Link — потоком (кожні ~40 мс, втрати не страшні), стоп — пачкою; без Link — HTTP.
    // Новий рух скасовує ще не відправлені повтори попереднього «стоп» (вони мають новіші номери й переривали б щойно почату дію) —
    // але лише свої: рух зуму не скасовує «стоп» голови, і навпаки.
    @Volatile private var headGen = 0
    @Volatile private var lensGen = 0
    private fun started(who: Int) { val w = if (apart) who else ALL; if (w and HEAD != 0) headGen++; if (w and LENS != 0) lensGen++ }
    /** Міст (від 2.2.13) розрізняє, кого стосується команда. Старий на будь-який «стоп» спиняє все — йому шлемо все разом. */
    @Volatile var apart = false
    // номер завжди більший за попередній: «стоп», надісланий тієї ж мілісекунди, що й «рух», не можна переплутати
    private var seqLast = 0
    @Synchronized private fun ptzSeq(): Int {
        val n = (System.currentTimeMillis() % 1_000_000_000L).toInt()
        seqLast = if (n > seqLast || seqLast - n > 600_000) n else seqLast + 1
        return seqLast
    }
    /** focus — фокус блоком FZ-1 на об’єктиві (−1…+1, «ближче/далі»); без блока міст його не чіпає. */
    suspend fun ptzMove(pan: Double, tilt: Double, zoom: Double = 0.0, focus: Double = 0.0, who: Int = ALL) {
        started(who); keen()
        if (link.alive) { withContext(Dispatchers.IO) { link.move(pan, tilt, zoom, ptzSeq(), focus, who) }; return }
        val q = mutableMapOf("pan" to num3(pan), "tilt" to num3(tilt), "zoom" to num4(zoom), "seq" to ptzSeq().toString())
        if (focus != 0.0) q["focus"] = num4(focus)
        if (who != ALL) q["who"] = if (who == LENS) "lens" else "head"
        val t = System.currentTimeMillis()
        // на відповідь, що спізнюється, не чекаємо: цей рух міст уже виконав, а наступний мусить прийти раніше за «мертву руку» (1 с)
        try { ptz("/move", q, timeout = (httpMove * 2 + 200).toInt().coerceIn(450, 1500)) } catch (e: java.io.IOException) { httpMove = minOf(httpMove * 1.3f + 30f, 1000f); throw e }
        moveOk = System.currentTimeMillis(); httpMove += (minOf(moveOk - t, 1500L) - httpMove) * 0.3f
    }
    private fun num4(v: Double) = "%.4f".format(v).replace(',', '.')
    private fun num3(v: Double) = "%.3f".format(v).replace(',', '.')

    @Volatile private var seeBusy = false
    @Volatile private var sawAt = 0L
    /** Голова була в [pan]/[tilt] [ageMs] мс тому — це видно з картинки (HeadSight.kt); міст виправляє за цим рух програми. */
    suspend fun ptzSee(pan: Float, tilt: Float, ageMs: Int) {
        if (link.alive) {
            val now = System.currentTimeMillis(); if (slow && now - sawAt < 330) return; sawAt = now
            withContext(Dispatchers.IO) { link.see(pan, tilt, ageMs + (link.rtt * 0.6f).toInt(), ptzSeq()) }; return
        }
        if (seeBusy) return                          // HTTP: попередній ще в дорозі — застарілий замір нікому не потрібен
        seeBusy = true
        try { runCatching { ptz("/see", mapOf("pan" to num3(pan.toDouble()), "tilt" to num3(tilt.toDouble()), "age" to (ageMs + 60).toString()), timeout = 700) } } finally { seeBusy = false }
    }

    /** Блок FZ-1: кільце в положення (axis "zoom"/"focus", pos 0…1 між межами, speed % найбільшої) або стоп (axis = null). */
    suspend fun ptzLens(axis: String?, pos: Double = 0.0, speed: Double = 60.0): Map<String, Any?> =
        if (axis == null) ptz("/lens", mapOf("stop" to "1"), timeout = 1500)
        else ptz("/lens", mapOf("axis" to axis, "pos" to num4(pos.coerceIn(0.0, 1.0)), "speed" to num3(speed.coerceIn(0.01, 100.0))), timeout = 1500)
    /** Плавно спинити одне кільце, навіть якщо воно їде в положення; друге їде далі (мости до 2.2.13 спинять обидва). */
    suspend fun ptzLensRest(axis: String): Map<String, Any?> = ptz("/lens", mapOf("axis" to axis, "stop" to "1"), timeout = 1500)
    /** Блок FZ-1: стан ([q] порожнє) або зміна налаштувань — mode, speedZoom, speedFocus, smoothZoom, smoothFocus, accel, lang (зберігає сам блок).
     *  Прошивка моста до 2.2.13 такого запиту не знає — «old_bridge». */
    suspend fun fz(q: Map<String, String> = emptyMap()): Map<String, Any?> {
        if (base.isEmpty()) throw BridgeError("e_nobase")
        val r = ask("$base/api/fz" + if (q.isEmpty()) "" else "?" + q.entries.joinToString("&") { "${it.key}=${it.value}" }, timeout = 3000)
        if (r.status == 404) throw BridgeError("old_bridge")
        if (r.body !is Map<*, *>) throw BridgeError("e_net")
        val m = r.body.obj(); if (m["ok"] == false) throw BridgeError(m.str("error"))
        return m
    }
    /** [long] — «стоп» програмі голови: її не зупинить «мертва рука», тож повторюємо довше за найдовшу тишу каналу. */
    suspend fun ptzStop(long: Boolean = false, who: Int = ALL) {
        val h0 = headGen; val l0 = lensGen
        // кого ще треба спинити: рушило знову — його «стоп» уже не потрібен, решті — так
        fun left() = when { !apart -> if (headGen == h0 && lensGen == l0) who else 0; else -> (if (headGen == h0) who and HEAD else 0) or (if (lensGen == l0) who and LENS else 0) }
        if (link.alive) {
            // номер беремо ДО перевірки: пуск, натиснутий цієї ж миті, має більший — і запізнілий «стоп» його не скасує
            for (i in 0 until 6) {
                if (i > 0) delay(25); val q = ptzSeq(); val w = left(); if (w == 0) return
                withContext(Dispatchers.IO) { link.stop(q, w) }
            }
            // без підтвердження могли загубитись усі шість; нова прошивка підтверджує «стоп» — повторюємо, доки не почуємо
            if (linkRun) { val n = ptzSeq(); link.command('K') { val w = left(); if (w != 0) byteArrayOf(5) + le32(n) + w.toByte() else null } }
            else if (long) {
                stopsOut.incrementAndGet()
                scope.launch { try { for (i in 0 until 8) { delay(120); val q = ptzSeq(); val w = left(); if (w == 0) break; withContext(Dispatchers.IO) { link.stop(q, w) } } } finally { stopsOut.decrementAndGet() } }
            }
            return
        }
        // Без Link: відповіді нема за 0,85 с — шлемо ще один, але й попереднього не кидаємо: на довгій дорозі саме з’єднання триває
        // довше, і кинутий «стоп» не дійшов би ніколи (до 25.12.2026 усі чотири спроби кидали за 0,7 с). Зайвий нічому не шкодить.
        val heard = kotlinx.coroutines.CompletableDeferred<Unit>()
        for (i in 0 until 4) {
            val w = if (i == 0) who else left(); if (w == 0) return
            stopsOut.incrementAndGet()
            val q = mutableMapOf("seq" to ptzSeq().toString()); if (w != ALL) q["who"] = if (w == LENS) "lens" else "head"
            scope.launch {
                try { ptz("/stop", q, timeout = Patience.wait(700) + Patience.more); heard.complete(Unit) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { } finally { stopsOut.decrementAndGet() }
            }
            if (kotlinx.coroutines.withTimeoutOrNull(850) { heard.await() } != null) return
        }
    }
    private val stopsOut = java.util.concurrent.atomic.AtomicInteger()
    /** «Стоп» іще в дорозі до моста. */
    val stopping: Boolean get() = stopsOut.get() > 0

    /** Перед пуском програми: усе, що ми слали голові досі й що ще в дорозі, більше не діє — міст відкидає менші номери. Інакше
     *  запізнілий «рух» чи «стоп» він узяв би вже під час програми за ручне керування й мовчки її кинув. */
    fun ptzHush(): String { started(HEAD); return "/api/ptz/stop?seq=${ptzSeq()}&who=head" }       // шлемо його тим самим пакетом, що й пуск, попереду
    private fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
    /** Пуск піде каналом Link (якщо ні — його ще не слали, і питати міст, чи він стався, нема чого). */
    val runsByLink: Boolean get() = link.alive && linkRun
    /** Міст приймає пуск програми і «стоп» каналом Link — з номером і підтвердженням (прошивка від 25.12.2026). */
    @Volatile var linkRun = false; private set
    /**
     * Пуск каналом Link: повторюємо, доки міст не підтвердить, — на поганому зв’язку це одна дорога туди й назад, а веб-з’єднання встановлюється
     * секундами. Відповідь — як у /api/ptz/run; порожня — людина передумала; null — так не вийшло (стара прошивка, немає підтвердження).
     */
    suspend fun ptzRunLink(bank: Int, step: Int, only: Boolean, eye: Boolean, wanted: () -> Boolean): Map<String, Any?>? {
        if (!runsByLink) return null
        started(HEAD)
        val p = byteArrayOf(4, bank.toByte(), step.toByte(), ((if (only) 1 else 0) or (if (eye) 2 else 0)).toByte()) + le32(ptzSeq())
        val r = link.command('K') { if (wanted()) p else null } ?: return null
        return when { !wanted() -> emptyMap(); r > 0 -> mapOf("ok" to true); r <= -11 -> mapOf("ok" to false, "error" to when (r) { -11 -> "no_module"; -12 -> "no_protocol"; -14 -> "empty"; else -> "bank" }); else -> null }
    }
    /** Пуск, що саме в дорозі, вже не потрібен — його місце забирає новий. */
    fun dropRun() = laneRun.wire.abort()

    /** Повторюємо запит, що не дійшов: показати людині (один раз на дію). */
    var onAgain: () -> Unit = {}
    /**
     * Дія, що має статися рівно один раз: записати точку, пустити програму. На поганому зв’язку губиться то запит, то відповідь на нього —
     * тоді дія вже сталась. Тому після невдачі [done] питає міст, чи вона зроблена (повертає його відповідь; null — ні), і лише тоді
     * повторюємо. Без [done] — дія, яку можна виконати й двічі. [again] — чим доповнити повторний запит. [wanted] — чи дія ще
     * потрібна: людина могла вже передумати — тоді не повторюємо (порожня відповідь). [limit] — за скільки мс кинути наполягати. [before] — запит,
     * який має виконатись перед цим (іде тим самим пакетом). [sure] = false — дію вже слали іншою дорогою: спершу питаємо, чи вона сталась.
     */
    suspend fun ptzDo(path: String, q: Map<String, String>, again: Map<String, String> = emptyMap(), limit: Long = 20_000, before: String? = null, sure: Boolean = true, wanted: () -> Boolean = { true }, done: (suspend () -> Map<String, Any?>?)? = null): Map<String, Any?> {
        var fail: Exception; var n = 0; var known = sure         // known — точно відомо, що дія ще не сталась
        val end = System.currentTimeMillis() + if (online) limit else minOf(limit, 3000)
        while (true) {
            try {
                val left = (end - System.currentTimeMillis()).toInt()
                if (known || done == null) return ptz(path, if (n == 0) q else q + again, timeout = minOf(Patience.wait(1300, n), maxOf(left, 1300)), before = before)
                val r = done()
                if (r != null) return r
                known = true; continue
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                if (e.message == "e_nobase" || e.message == "e_ptz_fw") throw e
                fail = e; known = false
            }
            if (!wanted()) return emptyMap()
            if (++n == 1) onAgain()
            if (System.currentTimeMillis() > end) throw fail
            delay(minOf(200L * n, 800L))
            if (!wanted()) return emptyMap()
        }
    }

    // ---- поворотна голова (nRF24 на мосту)
    /** Стан голови, потрібний зараз для дії людини, — поза чергою опитувань. */
    suspend fun ptzNow() = ptz("", mapOf("now" to "1"))
    /** Те саме для пуску: один запит його власною смугою. */
    suspend fun ptzRunning() = ptz("", mapOf("for" to "run"), timeout = Patience.wait(1000), once = true)
    suspend fun ptz(path: String = "", q: Map<String, String> = emptyMap(), post: String? = null, timeout: Int = 3000, once: Boolean = false, before: String? = null): Map<String, Any?> {
        if (base.isEmpty()) throw BridgeError("e_nobase")
        val qs = if (q.isEmpty()) "" else "?" + q.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        val url = "$base/api/ptz$path$qs"
        val r = if (!once && post == null && (path.isEmpty() || path == "/bank")) askAgain(url) else ask(url, if (post != null) "POST" else "GET", post, timeout, before)
        if (r.status == 404 && r.body == null) throw BridgeError("e_ptz_fw")
        // «busy» чи обірвана відповідь — не стан голови: раніше вона ставала порожнім станом і пульт «гас»
        if (r.body !is Map<*, *>) throw BridgeError("e_net")
        (r.body["prog"] as? Map<*, *>)?.let { linkRun = it["link"] == 1.0 }
        return r.body.obj()
    }
}
