// Пульт голови: джойстик, клавіатура, плавність — тут; рух за програмою (банки 1–10, точки, виконання) веде МІСТ
// (src/ptz.cpp, src/motion.*) — спільний для веба й програм, іде рівно без залежності від Wi-Fi. Голова не повідомляє, де
// вона: міст рахує положення за командами й виміряними швидкостями голови, а програма уточнює його за картинкою камери
// (HeadSight.kt). Пульт живе в AppState (не губиться при перемиканні екранів). Панель програми — Program.kt.
package ua.bmpcc.control.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.EyeShot
import ua.bmpcc.control.core.HeadPath
import ua.bmpcc.control.core.Prefs
import ua.bmpcc.control.core.Sight
import ua.bmpcc.control.core.Turn
import ua.bmpcc.control.core.arr
import ua.bmpcc.control.core.bool
import ua.bmpcc.control.core.num
import ua.bmpcc.control.core.obj
import ua.bmpcc.control.core.str
import kotlinx.coroutines.sync.withLock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin

/** Точка програми (з моста): куди (°), швидкість (% найбільшої), розгін/гальмування (с), плавність (0–100), пауза (с), час переїзду сюди (с; 0 — за швидкістю). */
data class MovePoint(val pan: Float, val tilt: Float, val speed: Float = 60f, val accel: Float = 1f, val smooth: Float = 70f, val hold: Float = 1f, val time: Float = 0f)

/** Звідки почнеться рух: де голова стояла, коли відкрили програму в порожньому банку, і що звідти видно. */
class StartPlace(val pan: Float, val tilt: Float, val shot: EyeShot?, val made: Long = System.nanoTime()) { val image by lazy { shot?.let { ImageCodec.decode(Sight.bmp(it)) } } }

class HeadCtl(private val b: Bridge, private val scope: CoroutineScope, private val prefs: Prefs) {
    var say: (String) -> Unit = {}                   // помилка
    var tell: (String) -> Unit = {}                  // звичайне повідомлення
    init { b.onAgain = { tell(s("prog_again")) } }
    var sight: HeadSight? = null
    var x by mutableFloatStateOf(0f)                 // джойстик −1..1, праворуч — плюс
    var y by mutableFloatStateOf(0f)                 // −1..1 екранний, вниз — плюс (нахил = −y)
    var speed by mutableFloatStateOf(prefs.get("ptzSpeed")?.toFloatOrNull() ?: 60f)

    // ---- стан моста (/api/ptz, опитує екран «Управління»): положення, швидкості, програма, банки
    var status by mutableStateOf<Map<String, Any?>>(emptyMap())
        private set
    private val prog get() = status["prog"].obj()
    private val motion get() = status["motion"].obj()
    private fun nums(k: String) = status[k].arr().mapNotNull { (it as? Double)?.toFloat() }
    /** Міст із точним рухом: справжні швидкості голови, час переїздів, уточнення за картинкою. Старіша прошивка — лише приблизно. */
    val precise: Boolean get() = (motion.num("v") ?: 0.0) >= 2
    /** Скільки разів швидкості голови уточнено за картинкою. */
    val taught: Int get() = (motion.num("taught") ?: 0.0).toInt()
    var speedTable: List<List<Float>> = emptyList(); private set       // °/с на ступенях 1…8 по осях
    /** Скільки голова проїхала за командами (пан, нахил), ° — без виправлень за картинкою; null — міст цього не каже. */
    val odo: Pair<Float, Float>? get() = motion["odo"].arr().mapNotNull { (it as? Double)?.toFloat() }.let { if (it.size == 2) it[0] to it[1] else null }
    var movePan = 0f; private set                    // що голова виконує зараз (−1..1) — за останнім станом моста
    var moveTilt = 0f; private set
    /** Коли голова востаннє рухалася (System.nanoTime). */
    @Volatile var movedAt = 0L; private set
    /** Коли голову востаннє рухали ми самі (коло, стрілки, пульт, стеження), а не програма моста чи хтось інший. */
    @Volatile var ownAt = 0L; private set
    val panDeg: Float get() = nums("pos").getOrElse(0) { 0f }
    val tiltDeg: Float get() = nums("pos").getOrElse(1) { 0f }
    val calPan: Float get() = nums("cal").getOrElse(0) { 30f }
    val calTilt: Float get() = nums("cal").getOrElse(1) { 15f }
    val runningBank: Int get() = (prog.num("bank") ?: -1.0).toInt()
    val running: Boolean get() = runningBank >= 0
    /** Що робить програма: move — їде, settle/align — звіряє кадр, hold — пауза. */
    val phase: String get() = prog.str("phase")
    val left: Float get() = (prog.num("left") ?: 0.0).toFloat()
    val loop: Boolean get() = prog.bool("loop")
    fun bankSize(i: Int): Int = (prog["banks"].arr().getOrNull(i) as? Double)?.toInt() ?: 0
    /** Крок програми, що йде, — якщо йде саме відкритий банк. */
    val runStep: Int get() = if (runningBank == bank) (prog.num("step") ?: -1.0).toInt() else -1
    val runStepAny: Int get() = (prog.num("step") ?: -1.0).toInt()
    val runN: Int get() = (prog.num("n") ?: 0.0).toInt()
    private var lastErr: String? = null
    private var alsoBank = -1                        // банк, що йде, поки на екрані відкрито інший
    /** Чи підтверджує голова команди — за останньою передачею; null — ще не рухали або підтвердження вимкнено. */
    var answers by mutableStateOf<Boolean?>(null); private set
    /** Підтвердження радіо ввімкнено: без них, чи чує нас голова, не дізнатись. */
    @Volatile var acks = false; private set
    /** Від цієї миті (System.nanoTime) голова напевно щось підтвердила: між двома запитами підтверджень побільшало, і перший пішов саме тоді. 0 — ще ні. */
    @Volatile var heardAt = 0L; private set
    /** Відтоді на всі пакети — жодного підтвердження; 0 — відповідає. */
    @Volatile var deafAt = 0L; private set
    /** Скільки радіопакетів голова підтвердила й скільки лишила без відповіді, відколи ввімкнено міст (за його останнім словом). */
    @Volatile var radio = 0L to 0L; private set
    private var statusNs = 0L; private var baseP = 0f; private var baseT = 0f
    /** Де голова зараз: останнє слово моста і скільки відтоді проїхали за нашими командами — міст питаємо зрідка ([pollGap]). */
    var panNow by mutableFloatStateOf(0f); private set
    var tiltNow by mutableFloatStateOf(0f); private set
    private fun show() { val (p, t) = whereNow(); panNow = p; tiltNow = t }
    /** Те саме на цю мить. Поки голову ведуть, міст поправляє картинка («зір»), тож це точніше, ніж просто складати послані команди. */
    /** Скільки проїхали за нашими командами до миті [at] (нс) і скільки було на мить останньої відповіді моста ([pathBase]). */
    fun pathAt(at: Long): Pair<Float, Float> = path.where(at / 1e9)
    val pathBase: Pair<Float, Float> get() = baseP to baseT
    fun whereNow(): Pair<Float, Float> = path.where(System.nanoTime() / 1e9).let { (p, t) -> panDeg + p - baseP to tiltDeg + t - baseT }
    /**
     * Скільки чекати до наступного запиту про голову, мс від минулої відповіді. Веб-відповідь моста — це 5–7 дрібних пакетів, і на
     * 0,2–0,3 с він «глухне» до всього іншого: губиться до 45 % пакетів, і джойстик смикається (виміряно 25.12.2026). Тож питаємо рівно
     * стільки, скільки треба: поки голову ведемо самі — зрідка, а щойно стала — ще раз, куди приїхала.
     */
    fun pollGap(): Long {
        val rest = System.nanoTime() - movedAt; val ours = moving || guided && (guideP != 0f || guideT != 0f)
        return when {
            running -> b.rest(600)
            ours -> b.rest(3000)
            movedAt != 0L && statusNs < movedAt + SETTLE_NS -> if (rest > SETTLE_NS) 0 else 3000
            movePan != 0f || moveTilt != 0f -> b.rest(1000)          // веде хтось інший
            else -> b.rest(if (b.calm) 5000 else 2500)
        }
    }
    private var okWas = -1L
    private var lostWas = -1L                        // на мить останнього підтвердження
    private var toldFrom = 0L                        // коли пішов запит, з якого ці числа
    /** Коли спитали міст і скільки на ту мить проїхали: поки відповідь у дорозі, голова могла поїхати далі. */
    private class Asked(val at: Long, val pan: Float, val tilt: Float)
    private fun asking(): Asked { val n = System.nanoTime(); val (p, t) = path.where(n / 1e9); return Asked(n, p, t) }
    /** Спитати міст і показати відповідь. [sets] — дія сама змінює лічбу положення (нуль, «голова тут»). */
    private suspend fun told(sets: Boolean = false, ask: suspend () -> Map<String, Any?>): Map<String, Any?> { val q = asking(); val r = ask(); noteStatus(r, q, sets); return r }
    fun noteStatus(r: Map<String, Any?>) = noteStatus(r, asking(), false)
    private fun noteStatus(r: Map<String, Any?>, q: Asked, sets: Boolean = false) {
        val now = System.nanoTime(); val (zp, zt) = path.where(now / 1e9 - 0.06)               // відповідь у дорозі ~60 мс
        // Відповідь, що йшла секунди, каже, де голова БУЛА. Якщо відтоді вона їхала, лишаємо попереднє слово моста й власний розрахунок
        // шляху: до 25.12.2026 точка, записана одразу після такої відповіді, ставала там, звідки голова вже поїхала (на 4° убік)
        val slow = now - q.at > SLOW_NS; val gone = slow && abs(zp - q.pan) + abs(zt - q.tilt) > 0.25f
        val old = gone && !sets && "pos" in status
        statusAt = System.currentTimeMillis(); statusNs = if (slow) q.at else now
        status = if (old) r + ("pos" to status["pos"]) else r
        if ("fz" in r) noteFz(r["fz"].obj())
        if (!old) { baseP = if (gone) q.pan else zp; baseT = if (gone) q.tilt else zt }; show()
        val mv = r["move"].obj()
        movePan = (mv.num("pan") ?: 0.0).toFloat(); moveTilt = (mv.num("tilt") ?: 0.0).toFloat()
        val tx = r["tx"].obj()
        val ok = (tx.num("ok") ?: 0.0).toLong(); val lost = ((tx.num("noack") ?: 0.0) + (tx.num("fail") ?: 0.0)).toLong()
        val heard = okWas in 0 until ok                  // від минулого стану голова щось підтвердила
        acks = r.bool("ready") && r["radio"].obj().bool("ack")
        if (!acks || ok < okWas || lost < lostWas) { answers = null; heardAt = 0L; deafAt = 0L; lostWas = lost }       // підтвердження вимкнено чи міст перезапустився
        else if (okWas < 0) lostWas = lost
        else if (heard) { answers = true; heardAt = toldFrom; deafAt = 0L; lostWas = lost }
        else if (lost > lostWas) { if (deafAt == 0L) deafAt = toldFrom; if (lost >= lostWas + 8) answers = false }
        okWas = ok; toldFrom = q.at; radio = ok to lost
        val speeds = motion["speed"].arr().map { a -> a.arr().mapNotNull { (it as? Double)?.toFloat() } }
        if (speeds != speedTable) { speedTable = speeds; path.teach(speeds) }
        if (movePan != 0f || moveTilt != 0f || running) { movedAt = System.nanoTime(); b.keen() }
        val e = prog.str("err")
        val again = goesOn(e, heard)
        if (e != lastErr && again != null) { if (lastErr != null && e.isNotEmpty() && !again) say(s(if (e == "no_head") "prog_err_head" else "prog_err_stuck")); lastErr = e }
        if (running && runningBank != bank && runningBank != alsoBank) { alsoBank = runningBank; learnAlso(alsoBank) }
        if (!old) sight?.note(this)
    }

    // ---- програма, яку пустили звідси: міст із прошивкою 2.2.8 сам обриває переїзд, довший за 3 с, — «голова не відповідає», хоча
    // вона відповідає (24.12.2026, на справжній голові; у наступній прошивці виправлено). Тоді пускаємо програму далі з того самого
    // кроку: голова на мить стає за крок до точки й доїжджає до неї. Справді вимкнена голова нічого не підтверджує — її не чіпаємо.
    // [went] — від минулого обриву голова поїхала далі. На повторі міст рве переїзд щокола в тому самому місці — це не «ні з місця».
    private class Mine(val bank: Int, val only: Boolean, var step: Int) { var at = System.nanoTime(); var pan = 0f; var tilt = 0f; var idle = 0; var went = true }
    private var mine: Mine? = null
    private var back: Job? = null
    // «Пуск» іде до моста через HTTP і може йти довше за «Стоп», натиснутий після нього. Тому кожна дія людини з головою — новий хід:
    // пуск, що належить старому ходу, далі не наполягає, а якщо все ж дійшов — програму зупиняємо (25.12.2026: їхала після «Стоп»)
    private var epoch = 0; private var starts = 0; private var onWay = -1
    private fun forget() { epoch++; mine = null; back = null }
    /** Програму пущено звідси чи з іншого пульта — або її пуск саме в дорозі. */
    val engaged: Boolean get() = running || mine != null || onWay == epoch
    /** true — обрив несправжній, програму продовжуємо; null — ще невідомо: цей стан міг спізнитися, він іще з-перед пуску. */
    private fun goesOn(err: String, heard: Boolean): Boolean? {
        val m = mine ?: return false
        val near = abs(panDeg - m.pan) + abs(tiltDeg - m.tilt) < 0.3f
        if (running) {
            if (runningBank != m.bank) { mine = null; return false }
            if (!near || runStepAny != m.step) m.went = true
            m.step = runStepAny; return false
        }
        if (back?.isActive == true || System.nanoTime() - m.at < 1_500_000_000L) return null
        m.idle = if (m.went || !near) 0 else m.idle + 1
        if (err != "no_head" || !heard || held || m.idle > 2) { mine = null; return false }
        followLog("програма ${m.bank + 1}: міст обірвав переїзд до точки ${m.step + 1} (%.2f · %.2f), голова відповідає — продовжую".format(panDeg, tiltDeg))
        m.pan = panDeg; m.tilt = tiltDeg; m.went = false
        back = launchRun(m.bank, m.step, m.only, m)
        return true
    }

    var bank by mutableStateOf((prefs.get("ptzBank")?.toIntOrNull() ?: 0).coerceIn(0, BANKS - 1))
        private set
    val program = mutableStateListOf<MovePoint>()    // точки відкритого банку (з моста)
    val eta = mutableStateListOf<Float>()            // скільки секунд їхати до точки від попередньої (до першої — від останньої)
    val pics = mutableStateListOf<HeadPic?>()        // що камера бачила з кожної точки
    var loaded by mutableStateOf(false); private set // банк прочитано: порожній він чи ні — вже відомо
    private var shelf: List<HeadPic> = emptyList()
    private val ops = kotlinx.coroutines.sync.Mutex()
    private val edits = HashMap<Int, Int>()          // точка → скільки її змін іще в черзі

    private fun points(r: Map<String, Any?>) = r["points"].arr().map { p -> val a = p.arr().mapNotNull { (it as? Double)?.toFloat() }
        MovePoint(a.getOrElse(0) { 0f }, a.getOrElse(1) { 0f }, a.getOrElse(2) { 60f }, a.getOrElse(3) { 1f }, a.getOrElse(4) { 70f }, a.getOrElse(5) { 1f }, a.getOrElse(6) { 0f }) }
    private fun parseBank(r: Map<String, Any?>) {
        if ((r.num("bank") ?: -1.0).toInt() != bank) return
        program.clear(); program.addAll(points(r))
        eta.clear(); eta.addAll(r["eta"].arr().mapNotNull { (it as? Double)?.toFloat() })
        match(); loaded = true
        if (program.isNotEmpty()) { startJob?.cancel(); origin = null } else if (panels > 0 && origin == null && startJob?.isActive != true) markStart()
    }
    private fun match() {
        val list = program.map { p -> shelf.lastOrNull { it.at(p.pan, p.tilt) } }
        if (list == pics.toList()) return
        pics.clear(); pics.addAll(list); sight?.learn(bank, list, setOf(bank, alsoBank))
    }
    private fun pic(p: MovePoint, shot: EyeShot, made: Long = System.nanoTime()) = HeadPic(p.pan, p.tilt, sight?.focal ?: 0f, shot, made, sight?.follows == true)
    private suspend fun shelve(k: Int, list: List<MovePoint>, i: Int, shot: EyeShot?, made: Long = System.nanoTime()) {
        val p = list.getOrNull(i) ?: return
        val new = if (shot != null) listOf(pic(p, shot, made)) else emptyList()
        if (k == bank) { shelf = shelf.filterNot { it.at(p.pan, p.tilt) } + new; match(); saveShelf(); return }
        withContext(Dispatchers.IO) { HeadPics.save(k, HeadPics.load(k).filter { h -> list.any { h.at(it.pan, it.tilt) } }.filterNot { it.at(p.pan, p.tilt) } + new) }      // відкрито вже інший банк
    }
    private fun unproven(since: Long) = shelf.filter { !it.proven && it.made != 0L && it.made - since >= 0 }
    /** Доведено, що картинка — з нашої голови: знімкам, зробленим з неї (після миті [since]), можна вірити. */
    fun vouch(since: Long) { val l = unproven(since); if (l.isNotEmpty()) { for (p in l) { p.proven = true; p.ref?.trust = true }; op { saveShelf() } } }
    /** Картинка виявилась чужою: знімки, зроблені з неї, — геть, точки лишаються. */
    fun disown(since: Long) {
        origin?.let { if (it.shot != null && it.made - since >= 0) origin = StartPlace(it.pan, it.tilt, null) }
        val l = unproven(since); if (l.isNotEmpty()) op { shelf = shelf - l.toSet(); match(); saveShelf() }
    }
    private suspend fun saveShelf() {
        shelf = shelf.filter { k -> program.any { k.at(it.pan, it.tilt) } }
        val i = bank; val l = shelf
        withContext(Dispatchers.IO) { HeadPics.save(i, l) }
    }
    private fun learnAlso(i: Int) = op {
        val pts = points(b.ptzDo("/bank", mapOf("bank" to i.toString()))); val got = withContext(Dispatchers.IO) { HeadPics.load(i) }
        sight?.learn(i, pts.map { p -> got.lastOrNull { it.at(p.pan, p.tilt) } }, setOf(bank, i))
    }
    // Пуск не стоїть у цій черзі: чекає лише на зміни СВОГО банку (−1 — спільні для всіх: відлік, калібрування). До 25.12.2026 пресет, який
    // викликали, поки інший ще зберігався на поганому зв’язку, рушав через 20 с — коли голови вже ніхто не чекав.
    private val writes = java.util.concurrent.CopyOnWriteArrayList<Pair<Int, Job>>()
    @Volatile private var wroteAt = 0L; @Volatile private var askedAt = 0L      // коли закінчили писати; коли спитали стан, що на екрані
    private fun writing(k: Int, j: Job) { writes.removeAll { !it.second.isActive }; writes += k to j; j.invokeOnCompletion { wroteAt = System.currentTimeMillis() } }
    /** Банк напевно порожній: стан спитали щойно, і після того його ніхто не писав. Інакше вирішує міст — до 25.12.2026 щойно збережений
     *  пресет програма могла назвати порожнім і не пустити. Кличуть і потоки пульта. */
    fun surelyEmpty(i: Int): Boolean = bankSize(i) == 0 && askedAt > wroteAt && System.currentTimeMillis() - askedAt < 1500 && writes.none { (k, j) -> (k == i || k < 0) && j.isActive }
    private fun op(on: Int? = null, block: suspend () -> Unit): Job = scope.launch {
        ops.withLock { runCatching { block() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; say(progError(it)) } }
    }.also { if (on != null) writing(on, it) }
    internal fun progError(e: Throwable): String = when (e.message) {
        "max 16 points" -> s("prog_err_max"); "no_module" -> s("prog_err_module"); "no_protocol" -> s("prog_err_module"); "empty" -> s("prog_err_empty"); else -> errText(e)
    }
    // Стан, який спитали ще до команди, а отримали після відповіді на неї, — уже минулий: щойно пущена програма на мить «зупинялася» б
    private var orders = 0
    /** Спитати міст про голову. Повертає відповідь як є; якщо вона застаріла — не показуємо. */
    suspend fun poll(): Map<String, Any?> { val n = orders; val q = asking(); val at = System.currentTimeMillis(); val r = b.ptz(); if (n == orders) { noteStatus(r, q); askedAt = at; hope?.let { if (q.at > it.at && runningBank == it.bank) it.seen.complete(Unit) } }; return r }
    /**
     * Голова не відповідає — гукнути її. У спокої міст пакетів не шле, тож чи вона знову чує, видно лише з відповіді на «стоп»: міст повторює його
     * до 1,5 с, а рухати він нічого не може. Спершу питаємо, чи не пустив хтось програму: її «стоп» зупинив би.
     */
    suspend fun hail() {
        poll(); if (answers != false || held || streaming || engaged || guideP != 0f || guideT != 0f) return
        b.ptzStop(who = onHead); delay(120); poll()
    }
    private suspend fun refresh() { poll() }
    /** Показати новий стан, щойно прийде: дію вже зроблено, і наступна (найчастіше — «Пуск») на це не чекає. */
    private fun refreshLater() { scope.launch { runCatching { refresh() } } }
    private suspend fun fetch(known: List<HeadPic>? = null) {
        val i = bank; val got = known ?: withContext(Dispatchers.IO) { HeadPics.load(i) }
        val r = b.ptzDo("/bank", mapOf("bank" to i.toString()))
        if (i == bank) { shelf = got; parseBank(r) }
    }
    fun loadBank() = op { fetch() }
    fun selectBank(i: Int) { if (i !in 0 until BANKS) return; open(i); loadBank() }
    private fun open(i: Int) { if (i == bank && loaded) return; bank = i; prefs.set("ptzBank", i.toString()); loaded = false; program.clear(); eta.clear(); pics.clear(); shelf = emptyList(); startJob?.cancel(); origin = null }
    /** Точки банку [k] на цю мить. Дія могла постояти в черзі, а людина — вже відкрити інший банк: тоді питаємо міст (до 25.12.2026 дія
     *  потрапляла в банк, відкритий на мить виконання, — точка записувалась чи зникала не там). */
    private suspend fun pointsOf(k: Int): List<MovePoint> = if (k == bank && loaded) program.toList() else points(b.ptzDo("/bank", mapOf("bank" to k.toString())))
    private suspend fun send(k: Int, was: List<MovePoint>, opName: String, i: Int? = null, extra: Map<String, String> = emptyMap(), show: () -> Boolean = { true }): List<MovePoint> {
        val q = mutableMapOf("bank" to k.toString(), "op" to opName); if (i != null) q["i"] = i.toString(); q.putAll(extra)
        if (lost?.bank == k) lost = null                       // у цей номер уже пишуть нове
        val r = putPoint(k, opName, q, was)
        if (r["ok"] == false) throw Exception(r.str("error"))
        if (show()) parseBank(r)
        return points(r)
    }
    /** Дія з точками банку [i], у якому було [was]: відповідь загубилась — перечитуємо банк і повторюємо, лише якщо нічого не змінилось. */
    private suspend fun putPoint(i: Int, opName: String, ask: Map<String, String>, was: List<MovePoint>): Map<String, Any?> {
        // номер натискання: повторений запит новий міст удруге не виконає (старому — перевірки нижче)
        val q = if (opName == "add") ask + ("id" to kotlin.random.Random.nextInt(1, Int.MAX_VALUE).toString()) else ask
        val done: ((List<MovePoint>) -> Boolean)? = when (opName) {
            "add" -> { { it.size == was.size + 1 } }
            "del" -> { { it.size == was.size - 1 } }
            "up", "down", "here" -> { { now -> now.map { it.pan to it.tilt } != was.map { it.pan to it.tilt } } }
            else -> null                                 // змінити, спорожнити — удруге те саме
        }
        // повтор за кілька секунд має записати місце, де голова була тоді, а не де вона вже тепер
        show(); val spot = if (precise && (opName == "add" || opName == "here") && "pan" !in q) at(panNow, tiltNow) else emptyMap()
        val place = if (opName == "here" && spot.isNotEmpty()) spot + ("op" to "set") else spot      // «here» міст розуміє лише як «де голова тепер»
        val check: (suspend () -> Map<String, Any?>?)? = if (done == null) null else suspend {
            b.ptz("/bank", mapOf("bank" to i.toString())).takeIf { r -> r["points"] != null && done(points(r)) }
        }
        var r = b.ptzDo("/point", q, place, done = check)
        // перший запит усе ж дійшов, уже після того, як міст сказав «ще ні»: тієї самої точки двічі не треба
        if (opName == "add") for (n in 0 until 3) {
            val now = points(r); val z = now.lastOrNull() ?: break; val y = now.getOrNull(now.size - 2) ?: break
            if (now.size <= was.size + 1 || abs(z.pan - y.pan) + abs(z.tilt - y.tilt) > 1f) break
            r = b.ptzDo("/point", mapOf("bank" to i.toString(), "op" to "del", "i" to (now.size - 1).toString())) { b.ptz("/bank", mapOf("bank" to i.toString())).takeIf { a -> a["points"] != null && points(a).size < now.size } }
        }
        return r
    }
    private fun point(opName: String, i: Int? = null) { val k = bank; op(k) { send(k, pointsOf(k), opName, i); if (k == bank) saveShelf(); refreshLater() } }

    // ---- початок програми: де голова стояла, коли відкрили порожній банк. Без нього «Пуск» не мав звідки рушати:
    // точку записують уже там, куди навели (зауваження 23.12.2026)
    var origin by mutableStateOf<StartPlace?>(null); private set
    /** Порожній банк: false — рух за точками, true — одне місце (пресет). */
    var onePlace by mutableStateOf(prefs.get("progKind") == "1"); private set
    fun kind(one: Boolean) { onePlace = one; prefs.set("progKind", if (one) "1" else "0") }
    private var panels = 0
    private var startJob: Job? = null
    /** Панель програми з’явилася / зникла (на різних вкладках вона своя — тому лічильник). */
    fun panel(on: Boolean) {
        panels += if (on) 1 else -1
        sight?.open = panels > 0
        if (on) loadBank() else if (panels == 0) { startJob?.cancel(); origin = null }
    }
    private val rests: Boolean get() = !streaming && !running && System.nanoTime() - movedAt > 600_000_000L
    /** Початок — тут, де голова зараз. */
    fun markStart() {
        startJob?.cancel()
        startJob = scope.launch {
            while (!rests) delay(100)
            val at = movedAt
            if (runCatching { refresh() }.isFailure || movedAt != at) return@launch
            origin = StartPlace(panDeg, tiltDeg, null)
            for (k in 0 until 25) {                  // картинка з’являється не одразу: захоплення щойно вмикається
                val shot = sight?.still()
                if (movedAt != at || !rests) return@launch
                if (shot != null) { runCatching { refresh() }; origin = StartPlace(panDeg, tiltDeg, shot); return@launch }
                delay(200)
            }
        }
    }
    private fun away(o: StartPlace, now: Spot) = now.place.let { (p, t) -> abs(p - o.pan) > 0.5f || abs(t - o.tilt) > 0.5f }
    private fun at(pan: Float, tilt: Float) = mapOf("pan" to String.format(java.util.Locale.ROOT, "%.3f", pan), "tilt" to String.format(java.util.Locale.ROOT, "%.3f", tilt))
    /** Де голова в мить натискання. Дія може постояти в черзі за повільним зв’язком, а ручку тим часом уже повели далі: записати треба
     *  місце, яке бачила людина. */
    private inner class Spot {
        private val t0 = System.nanoTime(); private val from = path.where(t0 / 1e9)
        /** Де голова була тієї миті — за найновішим словом моста. */
        val place: Pair<Float, Float> get() = panDeg + from.first - baseP to tiltDeg + from.second - baseT
        /** Порожньо — відтоді не їхали: голова й досі там, і міст знає її місце точніше. */
        fun say(): Map<String, String> {
            val n = System.nanoTime(); val (a, c) = path.where(n / 1e9); val went = abs(a - from.first) > 0.2f || abs(c - from.second) > 0.2f
            return if (precise && went && n - t0 > 250_000_000L) place.let { (p, t) -> at(p, t) } else emptyMap()
        }
    }
    fun addHere() {
        val look = scope.async { sight?.still() }    // вигляд — з миті натискання, поки голова ще тут
        val seen = Spot(); val k = bank; val o = origin; val one = onePlace
        op(k) {
            var list = pointsOf(k); var both = false
            val first = list.isEmpty() && precise && !one && o != null
            if (first) runCatching { told { b.ptzNow() } }
            if (first && away(o!!, seen)) { list = send(k, list, "add", extra = at(o.pan, o.tilt)); shelve(k, list, 0, o.shot, o.made); both = true }
            list = send(k, list, "add", extra = seen.say()); val i = list.lastIndex
            tell(if (both) s("prog_added2") else if (one && i == 0) s("prog_placed", k + 1) else if (i == 0) s("prog_added1") else s("prog_added", i + 1))
            shelve(k, list, i, look.await()); refreshLater()
        }
    }
    fun setHere(i: Int) {
        val look = scope.async { sight?.still() }; val seen = Spot(); val k = bank
        op(k) {
            val was = pointsOf(k); val at = seen.say(); val list = if (at.isEmpty()) send(k, was, "here", i) else send(k, was, "set", i, at)
            tell(s("prog_moved", i + 1)); shelve(k, list, i, look.await()); refreshLater()
        }
    }
    /** Голова вже стоїть у цій точці (без картинки розрахунок міг збитися): звідси й рахуємо далі. */
    fun hereIs(i: Int) {
        val p = program.getOrNull(i) ?: return; val look = scope.async { sight?.still() }; val k = bank; val list = program.toList()
        op(-1) { told(true) { b.ptzDo("/pos", at(p.pan, p.tilt)).also { sight?.here(p.pan, p.tilt) } }; tell(s("prog_synced", i + 1)); look.await()?.let { shelve(k, list, i, it) } }      // і новий знімок: старого вже не впізнати
    }
    fun remove(i: Int) { if (loaded && program.size == 1) wipeBank(bank) else point("del", i) }       // остання точка — це вже вся програма: таку можна й повернути
    fun move(i: Int, d: Int) = point(if (d < 0) "up" else "down", i)
    fun clearBank() = point("clear")
    /** Програма, якої щойно не стало: її можна повернути, поки в цей номер не записали нового й програму не закрили. [over] — на її місці
     *  уже щось є: пульт записав туди одне місце або повернення обірвалося. */
    class Lost(val bank: Int, val points: List<MovePoint>, val pics: List<HeadPic>, val over: Boolean)
    var lost by mutableStateOf<Lost?>(null); private set
    /** Видалити програму [i] цілком; чим скінчилося — на екрані. (Побажання 25.12.2026: «в программе головы нет кнопки для удаления программ».) */
    fun wipeBank(i: Int) { scope.launch { storePlace(i, true).await().onSuccess { tell(s("prog_wiped", i + 1)) }.onFailure { say(progError(it)) } } }
    /** Повернути щойно видалену: ті самі точки, їхні параметри й знімки. */
    fun restore() {
        val l = lost ?: return; val k = l.bank
        if (runningBank == k || mine?.bank == k) stop()
        op(k) {
            val q = mapOf("bank" to k.toString()); var now = emptyList<MovePoint>()
            lost = Lost(k, l.points, l.pics, true)                 // обірветься посередині — кнопка лишиться
            putPoint(k, "clear", q + ("op" to "clear"), now)
            for ((i, p) in l.points.withIndex()) {
                val r = putPoint(k, "add", q + ("op" to "add") + at(p.pan, p.tilt) + params(p), now)
                if (r["ok"] == false) throw Exception(r.str("error"))
                now = points(r)
                // давніша прошивка параметрів разом із точкою не бере — дописуємо
                if (now.getOrNull(i)?.let { params(it) } != params(p)) now = points(putPoint(k, "set", q + mapOf("op" to "set", "i" to i.toString()) + params(p), now))
            }
            withContext(Dispatchers.IO) { HeadPics.save(k, l.pics) }
            lost = null; if (bank == k) fetch(l.pics)
            refreshLater(); tell(s("prog_unwiped", k + 1))
        }
    }
    private fun params(n: MovePoint) = mapOf("speed" to n.speed.toInt().toString(), "accel" to num1(n.accel), "smooth" to n.smooth.toInt().toString(), "hold" to num1(n.hold), "time" to num1(n.time))
    /** Пресет пульта: банк [i] стає одним місцем — де голова стоїть у мить натискання; [wipe] — видалити все. Відповідь — скільки точок там було. */
    fun storePlace(i: Int, wipe: Boolean): kotlinx.coroutines.Deferred<Result<Int>> {
        val seen = Spot(); val look = if (wipe) null else scope.async { sight?.still() }
        if (runningBank == i || mine?.bank == i) stop()            // саме ця програма йде: голова стає одразу, а не «продовжує обірване»
        return scope.async { ops.withLock { runCatching { keepPlace(i, wipe, look?.await(), seen) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it } } }.also { writing(i, it) }
    }
    private suspend fun keepPlace(i: Int, wipe: Boolean, look: EyeShot?, seen: Spot): Int {
        val q = mapOf("bank" to i.toString())
        // що там було, питаємо в моста, а не згадуємо: точки могли додати з іншого пристрою, а повернути треба саме їх
        val was = runCatching { points(b.ptzDo("/bank", q)) }.getOrElse { if (it is kotlinx.coroutines.CancellationException || i != bank || !loaded) throw it; program.toList() }
        val old = if (was.isEmpty()) emptyList() else withContext(Dispatchers.IO) { HeadPics.load(i) }
        putPoint(i, "clear", q + ("op" to "clear"), emptyList())
        // стерте й замінене з пульта можна повернути; місце, записане поверх місця, — звичайна справа, його не пропонуємо
        if (was.isNotEmpty() && (wipe || was.size > 1)) lost = Lost(i, was, old, !wipe) else if (!wipe && lost?.bank == i) lost = null
        var pics: List<HeadPic> = emptyList()
        if (!wipe) {
            val r = putPoint(i, "add", q + ("op" to "add") + seen.say(), emptyList())
            if (r["ok"] == false) throw Exception(r.str("error"))
            val p = points(r).firstOrNull()
            if (p != null && look != null) pics = listOf(pic(p, look))
        }
        withContext(Dispatchers.IO) { HeadPics.save(i, pics) }
        if (bank == i) fetch(pics)
        refreshLater()
        return was.size
    }
    /** Змінити параметри точки: одразу на екрані, потім — мосту; відповіді на проміжні кроки екран не «відкочують». */
    fun edit(i: Int, f: (MovePoint) -> MovePoint) {
        val p = program.getOrNull(i) ?: return
        val n = f(p); program[i] = n; val k = bank; val key = k * 100 + i; edits[key] = (edits[key] ?: 0) + 1
        op(k) {
            val more = (edits[key] ?: 1) - 1; if (more > 0) edits[key] = more else edits.remove(key)      // цю саму точку вже змінили ще раз — піде найновіше
            if (more <= 0) send(k, emptyList(), "set", i, params(n)) { edits.isEmpty() }
        }
    }
    // пульт ще м’яко гальмував після відпускання — далі веде програма: останні команди ручки її б зупинили
    private fun handOff() {
        if (b.apart && !lensIdle()) told = told and Bridge.LENS else { job?.cancel(); job = null }      // зум чи фокус тримають — їхній потік іде далі
        hand = false; x = 0f; y = 0f; released = false; outPan = 0f; outTilt = 0f; linP = 0f; linT = 0f
    }
    private fun start(i: Int, from: Int, only: Boolean, told: ((Throwable?) -> Unit)? = null): Job {
        onTaken?.invoke(true); if (onWay >= 0 || sending?.isActive == true) b.dropRun()      // попередній пуск іще в дорозі — цей його заступає
        forget(); starts++; return launchRun(i, from, only, Mine(i, only, from), told)
    }
    private var toldAt = 0L                          // коли востаннє слали голові рух чи «стоп»
    private val runs = kotlinx.coroutines.sync.Mutex()
    /** [told] — чим скінчилось: null — міст прийняв, інакше помилка; якщо пуск заступила інша дія — не кличемо. */
    private fun launchRun(i: Int, from: Int, only: Boolean, m: Mine, told: ((Throwable?) -> Unit)? = null): Job {
        val my = epoch; val no = starts; onWay = my; val until = System.currentTimeMillis() + RUN_MS
        val first = writes.filter { (k, j) -> (k == i || k < 0) && j.isActive }.map { it.second }
        return scope.launch {
            try {
                if (first.isNotEmpty() && withTimeoutOrNull(RUN_MS) { first.joinAll() } == null) throw Exception("prog_err_run")
                runs.withLock { sendRun(i, from, only, m, my, no, maxOf(until, System.currentTimeMillis() + RUN_MS / 2)) }
                if (epoch == my) told?.invoke(null)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                if (epoch == my) { say(progError(e)); told?.invoke(e) }
            } finally { if (onWay == my) onWay = -1 }
        }
    }
    // Чим скінчився пуск, найраніше може сказати й звичайний стан голови: його спитали вже після пуску, а в ньому — наша програма. До
    // 25.12.2026 на довгій дорозі чекали лише відповіді на сам пуск, не дочікувались — і зупиняли програму, що давно йшла.
    private class Hope(val bank: Int) { val at = System.nanoTime(); val seen = kotlinx.coroutines.CompletableDeferred<Unit>() }
    private var hope: Hope? = null
    private var sending: Job? = null
    private suspend fun sendRun(i: Int, from: Int, only: Boolean, m: Mine, my: Int, no: Int, until: Long) {
        if (epoch != my) return                           // поки чекали черги, голову забрали
        handOff()
        val late = System.nanoTime() - toldAt < LATE_NS || b.stopping      // остання команда ще може бути в дорозі
        if (late) { for (k in 0 until 40) { if (!inFlight) break; delay(10) }; mark(0f, 0f); if (epoch != my) return }
        val q = mutableMapOf("bank" to i.toString(), "step" to from.toString(), "only" to if (only) "1" else "0")
        val eye = sight?.hopeful == true; if (eye) { sight?.wake(); q["eye"] = "1" }
        // відповідь загубилась, а програма вже їде — удруге не пускаємо: голова вернулася б на перший крок
        // «Стоп» міг випередити пуск, що ще в дорозі: повторюємо його, доки не дізнаємось, чим пуск скінчився
        val guard = scope.launch { while (true) { delay(350); if (epoch != my && starts == no && !moving) { mark(0f, 0f); b.ptzStop(who = onHead) } } }
        val asked = asking(); val h = if (runningBank == i) null else Hope(i); hope = h      // та сама програма вже йшла — стан нічого не доведе
        val act = scope.async { runCatching {
            val told = b.runsByLink; val want = { epoch == my && h?.seen?.isCompleted != true }
            b.ptzRunLink(i, from, only, eye, want) ?: b.ptzDo("/run", q, limit = maxOf(until - System.currentTimeMillis(), 1500), before = if (late) b.ptzHush() else null, sure = !told, wanted = want) { b.ptzRunning().takeIf { it["prog"].obj().num("bank")?.toInt() == i } }
        } }
        act.invokeOnCompletion { guard.cancel() }; sending = act
        val r = try { if (h == null) act.await().getOrThrow() else kotlinx.coroutines.selects.select<Map<String, Any?>> { act.onAwait { it.getOrThrow() }; h.seen.onAwait { emptyMap() } } }
            catch (e: kotlinx.coroutines.CancellationException) { act.cancel(); throw e }
            catch (e: Exception) {
                // міст мовчить: пуск, що дійде пізніше, зрушив би голову, коли на це вже ніхто не чекає
                if (epoch == my) { mark(0f, 0f); b.ptzStop(who = onHead); throw if (e is java.io.IOException) Exception("prog_err_run") else e }; emptyMap()
            } finally { if (hope === h) hope = null }
        if (epoch != my) {                                // «Стоп» чи ручка випередили цей пуск; новий пуск і ручка, яку ще тримають, перекриють його самі
            if (starts == no && !moving) { mark(0f, 0f); b.ptzStop(who = onHead) }
            return
        }
        if (r["ok"] == false) throw Exception(r.str("error"))
        m.at = System.nanoTime(); mine = m; orders++; if ("prog" in r) noteStatus(r, asked) else scope.launch { runCatching { refresh() } }; watch()
    }
    /** Поки йде наша програма, стан голови потрібен двічі на секунду — навіть коли екрана з головою не відкрито (пресет із пульта). */
    private var watcher: Job? = null
    private fun watch() {
        if (watcher?.isActive == true) return
        watcher = scope.launch { while (mine != null) { delay(250); b.keen(); if (System.currentTimeMillis() - statusAt > pollGap() + 150) runCatching { refresh() } } }
    }
    fun run(from: Int = 0, only: Boolean = false) = start(bank, from, only)
    fun runBank(i: Int, told: ((Throwable?) -> Unit)? = null) { if (i !in 0 until BANKS) return; open(i); start(i, 0, false, told); loadBank() }
    fun setLoop(on: Boolean) = op { told { b.ptzDo("/loop", mapOf("on" to if (on) "1" else "0")) } }
    fun zero() = op(-1) { told(true) { b.ptzDo("/zero", emptyMap()) } }
    fun setCal(pan: Float? = null, tilt: Float? = null) = op(-1) {
        told { b.ptzDo("/cal", mapOf("pan" to (pan ?: calPan).toString(), "tilt" to (tilt ?: calTilt).toString())) }
    }
    /** Швидкості голови — знову заводські (виміряні на такій самій голові): якщо уточнення за картинкою завело не туди. */
    fun resetSpeeds() = op(-1) { told { b.ptzDo("/cal", mapOf("reset" to "1")) } }

    // ---- плавне керування (побажання: «опцию плавного управления — с нарастанием скорости и затуханием, с настройкой
    // силы и уровня нарастания и затухания»): швидкість іде до заданої не стрибком, а за rampUp с (гальмування —
    // rampDown с), а «м’якість» (0–100 %) згладжує ще й початок і кінець (S-подібно). Відпустили джойстик — голова
    // м’яко зупиняється; кнопка «Стоп», Пробіл і Esc — зупиняють одразу.
    var smooth by mutableStateOf(prefs.get("ptzSmooth") == "1")
    var rampUp by mutableFloatStateOf(prefs.get("ptzRampUp")?.toFloatOrNull() ?: 0.8f)
    var rampDown by mutableFloatStateOf(prefs.get("ptzRampDown")?.toFloatOrNull() ?: 0.6f)
    var soft by mutableFloatStateOf(prefs.get("ptzSoft")?.toFloatOrNull() ?: 50f)
    var outPan by mutableFloatStateOf(0f)            // швидкість, що зараз іде на голову (для показу)
        private set
    var outTilt by mutableFloatStateOf(0f)
        private set
    var rampOpen by mutableStateOf(false)            // показано налаштування плавності (сховані, поки не треба)
    private var linP = 0f; private var linT = 0f
    private var released = false
    private var lastStep = 0L
    // Один потік команд і голові, і зуму з фокусом. Міст від 2.2.13 розрізняє, кому команда (b.apart): зум можна тримати й під час
    // програми голови, а відпущений зум програми не спиняє. Старий міст цього не вміє — йому все разом, як і раніше.
    private var job: Job? = null
    private var hand = false                          // голову тримають (коло, стрілки, пульт) — навіть коли ручка в центрі
    private var told = 0                              // кому йдуть команди цього потоку (Bridge.HEAD, LENS)
    private var inFlight = false
    private val onHead: Int get() = if (b.apart) Bridge.HEAD else Bridge.ALL
    /** Голову веде рука — або голова після неї ще м’яко гальмує. */
    val moving: Boolean get() = streaming && (!b.apart || hand || released)
    /** Ідуть команди голові, зуму чи фокусу: картинка змінюється. */
    val streaming: Boolean get() = job?.isActive == true
    fun switchSmooth(on: Boolean) { smooth = on; prefs.set("ptzSmooth", if (on) "1" else "0") }
    fun setRamp(up: Float? = null, down: Float? = null, softPct: Float? = null) {
        up?.let { rampUp = it.coerceIn(0.1f, 5f); prefs.set("ptzRampUp", rampUp.toString()) }
        down?.let { rampDown = it.coerceIn(0.1f, 5f); prefs.set("ptzRampDown", rampDown.toString()) }
        softPct?.let { soft = it.coerceIn(0f, 100f); prefs.set("ptzSoft", soft.toString()) }
    }
    /** Профіль швидкості для показу: тримають ручку rampUp+0,6 с, потім відпускають; ті самі формули, що й у русі. */
    fun profile(n: Int = 60): List<Float> {
        val hold = rampUp + 0.6f; val total = hold + rampDown + 0.6f + soft / 100f * 0.35f * maxOf(rampUp, rampDown) * 3
        val dt = total / n; var l = 0f; var o = 0f
        val tau = soft / 100f * 0.35f * maxOf(rampUp, rampDown)
        val a = if (tau < 0.01f) 1f else (1f - kotlin.math.exp(-dt / tau))
        return List(n) { k ->
            val tgt = if (k * dt < hold) 1f else 0f
            val rate = dt / (if (tgt > l) rampUp else rampDown).coerceAtLeast(0.05f)
            l += (tgt - l).coerceIn(-rate, rate); o += (l - o) * a; o
        }
    }
    // Швидкість осей об’єктива: блок від прошивки 3 має власну найбільшу швидкість на кожну вісь (картка «FZ-1»); старшому й модулю зуму v1
    // — частка «Швидкості» голови, як було
    private fun lensGain() = if ((fz.num("fw") ?: 0.0) >= 3) 1f else speed / 100f
    // зум — блоком FZ-1 (або модулем зуму v1) на об’єктиві (nRF24; міст шле йому пакети кожні 20 мс): −1..1 × швидкість,
    // поки тримають W/T; фокус — лише блоком FZ-1 (lensFocus: «ближче» — мінус, «далі» — плюс)
    var zoom by mutableFloatStateOf(0f)
        private set
    var lensFocus by mutableFloatStateOf(0f)
        private set
    fun zoomStart(dir: Int) { zoom = dir * lensGain(); lensBegin() }
    fun zoomStop() { zoom = 0f; lensEnd() }
    /** Зум із зовнішнього пульта (PtzLink): v −1..1 — частка «Швидкості»; 0 — зупинити. */
    fun zoomSet(v: Float) { if (v == 0f) zoomStop() else { zoom = v.coerceIn(-1f, 1f) * lensGain(); lensBegin() } }
    fun focusStart(dir: Int) { lensFocus = dir * lensGain(); lensBegin() }
    fun focusStop() { lensFocus = 0f; lensEnd() }
    /** Фокус блоком FZ-1 із зовнішнього пульта: v −1..1 — частка «Швидкості»; 0 — зупинити. */
    fun focusSet(v: Float) { if (v == 0f) focusStop() else { lensFocus = v.coerceIn(-1f, 1f) * lensGain(); lensBegin() } }
    private fun lensIdle() = zoom == 0f && lensFocus == 0f
    private fun lensBegin() { if (!b.apart) { begin(); hand = x != 0f || y != 0f } else if (job?.isActive != true) stream() }     // потік уже йде (ручка, стеження) — підхопить сам
    private fun lensEnd() {
        if (!b.apart) { idleCheck(); return }
        if (!lensIdle()) return
        if (job?.isActive == true) { if (moving) return; job?.cancel(); job = null }              // голову ще ведуть — «стоп» зумові пошле step()
        told = 0; if (guided && (guideP != 0f || guideT != 0f)) push(guideP, guideT)
        quit(Bridge.LENS)
    }
    // Старий міст. Відпустили кнопку об’єктива: голова теж стоїть — стоп; голова ще м’яко гальмує — потік закінчиться сам (step)
    private fun idleCheck() {
        if (x != 0f || y != 0f || !lensIdle()) return
        if (guided) { job?.cancel(); job = null; if (guideP != 0f || guideT != 0f) push(guideP, guideT) else quit(); return }     // голову далі веде стеження: зупиняємо лише об’єктив
        if (smooth && job?.isActive == true && (outPan != 0f || outTilt != 0f)) { released = true; return }
        halt()
    }

    // ---- блок FZ-1 (стан — у /api/ptz «fz», опитування — разом зі станом голови)
    /** Стан блока: з останнього опитування голови або коротшого власного запиту (Fz.kt) — що свіжіше. */
    var fz by mutableStateOf<Map<String, Any?>>(emptyMap()); private set
    var fzAt = 0L; private set
    var onFz: (() -> Unit)? = null
    fun noteFz(m: Map<String, Any?>) { fz = m; if (m.isNotEmpty()) b.apart = m.bool("apart"); fzAt = System.currentTimeMillis(); onFz?.invoke() }
    /** Чи веде блок цю вісь: режим «лише фокус» або «лише зум» другу вимикає. */
    fun fzAxis(axis: String): Boolean = fzPresent && "boot" !in fz && fz["axes"].arr().let { it.size != 2 || it[if (axis == "zoom") 0 else 1] == true }
    val fzPresent: Boolean get() = fz.bool("present")
    /** Положення кільця 0…1 між межами; null — межі на блоці не задані (або блок ще не відповів). */
    fun fzPos(axis: String): Float? = fz.num(axis)?.toFloat()
    /** Коли востаннє оновлено стан (мс): пульт KC608 підтягує його сам, якщо екрана «Управління» не відкрито. */
    var statusAt = 0L
        private set

    /** Попередня команда руху ще в дорозі (HTTP): нової зараз не послати. */
    val busy: Boolean get() = inFlight
    // ---- куди їде картинка: рамка на об’єкті (фокус, стеження) їде разом із нею
    private val path = HeadPath()
    private fun mark(p: Float, t: Float) { toldAt = System.nanoTime(); path.send(System.nanoTime() / 1e9, b.moveDelay, stepOf(p), stepOf(t)); show() }
    private fun quit(who: Int = Bridge.ALL) { if (who and Bridge.HEAD != 0) mark(0f, 0f); scope.launch { b.ptzStop(who = who) } }
    // «Стоп» програмі має подіяти, хоч би як губились пакети: прошивка 2.2.8 його не підтверджує, тож дивимось, чи програма справді стала.
    // До 25.12.2026 усі шість «стоп» (за 0,13 с) могли згинути разом у тиші каналу — і програма їхала далі.
    private fun quitProgram(who: Int) {
        mark(0f, 0f); val my = epoch
        scope.launch {
            for (i in 0 until 8) {
                b.ptzStop(long = true, who = who); if (epoch != my) return@launch
                val r = runCatching { poll() }.getOrNull(); if (epoch != my) return@launch
                if (r != null && (r["prog"].obj().num("bank") ?: -1.0) < 0) return@launch
                mark(0f, 0f)
            }
        }
    }
    /** Поворот голови між кадрами, що прийшли у [from] і [to] (System.nanoTime); null — стояла. Веде її програма моста чи інший пульт — кута не
     *  знаємо, але сцена може їхати: хай шукають за картинкою. */
    fun turn(from: Long, to: Long, focal: Float): Turn? = path.turn(from / 1e9, to / 1e9, focal)
        ?: if (running || movePan != 0f || moveTilt != 0f || to - movedAt < 700_000_000L) Turn(0f, 0f, ANY, ANY, focal) else null

    /** false — не пішло: попередня команда ще в дорозі. */
    private fun push(p: Float, t: Float, who: Int = onHead): Boolean {
        outPan = p; outTilt = t
        if (p != 0f || t != 0f) { movedAt = System.nanoTime(); ownAt = movedAt }
        if (inFlight) return false                   // HTTP: попередній ще в дорозі — не накопичуємо черги
        inFlight = true; if (who and Bridge.HEAD != 0) mark(p, t)
        sentP = p; sentT = t; sentZ = zoom; sentF = lensFocus; sentWho = who; sentAt = System.nanoTime()
        val z = zoom; val f = lensFocus
        scope.launch { runCatching { b.ptzMove(p.toDouble(), t.toDouble(), z.toDouble(), f.toDouble(), who) }; inFlight = false }
        return true
    }
    private fun tick() = if (!b.linkActive) 120L else if (b.slow) 80L else 40L
    private var sentP = 0f; private var sentT = 0f; private var sentZ = 0f; private var sentF = 0f; private var sentWho = 0; private var sentAt = 0L
    /** Те саме, що й щойно: повторюємо удвічі рідше — це лише «ще тримаю» (міст чекає 0,4 с), а дорога до моста тісна. */
    private fun same(p: Float, t: Float, who: Int) = who == sentWho && p == sentP && t == sentT && zoom == sentZ && lensFocus == sentF && System.nanoTime() - sentAt < STEADY
    /** Один крок потоку руху; false — потік скінчився: плавно доїхали до нуля після відпускання, нікого вже не тримають. */
    private fun step(): Boolean {
        val now = System.nanoTime()
        val dt = if (lastStep == 0L) 0f else ((now - lastStep) / 1e9).toFloat().coerceIn(0f, 0.3f)
        lastStep = now
        val lead = guided && x == 0f && y == 0f && !released                  // тримають зум чи фокус, а голову веде стеження
        val tp = if (lead) guideP else if (released) 0f else x * speed / 100
        val tt = if (lead) guideT else if (released) 0f else -y * speed / 100
        var op = tp; var ot = tt
        if (smooth && !lead) {
            fun lin(cur: Float, tgt: Float): Float {
                val up = abs(tgt) > abs(cur) && (cur == 0f || sign(cur) == sign(tgt))
                val rate = dt / (if (up) rampUp else rampDown).coerceAtLeast(0.05f)
                return cur + (tgt - cur).coerceIn(-rate, rate)
            }
            linP = lin(linP, tp); linT = lin(linT, tt)
            val tau = soft / 100f * 0.35f * maxOf(rampUp, rampDown)
            val a = if (tau < 0.01f) 1f else (1f - kotlin.math.exp(-dt / tau))
            op = outPan + (linP - outPan) * a; ot = outTilt + (linT - outTilt) * a
            if (released && linP == 0f && linT == 0f && abs(op) < 0.02f && abs(ot) < 0.02f) { op = 0f; ot = 0f }
        } else { linP = tp; linT = tt }
        val stood = released && op == 0f && ot == 0f                          // голова м’яко зупинилась
        if (!b.apart) {
            if (stood && lensIdle()) { outPan = 0f; outTilt = 0f; return false }
            if (lead || !same(op, ot, Bridge.ALL)) push(op, ot, Bridge.ALL)
            return true
        }
        if (stood) released = false
        val who = (if (hand || released || op != 0f || ot != 0f) Bridge.HEAD else 0) or (if (lensIdle()) 0 else Bridge.LENS)
        if (who == 0) { outPan = 0f; outTilt = 0f; return false }              // «стоп» тим, кого вели, — stream()
        val gone = told and who.inv(); told = who
        if (gone != 0) quit(gone)                                             // одне відпустили, а друге ще тримають
        if (!same(op, ot, who)) push(op, ot, who)
        return true
    }
    // ---- ручне керування (коло, повзунки, клавіатура) — перебиває програму моста
    fun begin() {
        released = false; hand = true; forget()
        if (job?.isActive != true) stream()              // уже йде (у т. ч. м’яке гальмування) — підхоплюємо
    }
    private fun stream() {
        lastStep = 0L; sentAt = 0L; told = 0; step()
        job = scope.launch {
            while (true) { delay(tick()); if (!step()) break }
            val who = if (b.apart) told else Bridge.ALL
            job = null; told = 0; if (who and Bridge.HEAD != 0) mark(0f, 0f); if (who != 0) b.ptzStop(who = who)        // м’яко зупинились
        }
    }
    /** Відпустили джойстик / стрілки: з плавністю — м’яке гальмування, без — одразу стоп. Зуму й фокуса не чіпає. */
    fun release() {
        if (b.apart && !hand) return                     // ручку вже забрали: «Стоп», програма — її «відпустили» нікого не спиняє
        x = 0f; y = 0f; hand = false
        if (!smooth || job?.isActive != true) {
            if (lensIdle() || job?.isActive != true) halt(onHead)
            else { linP = 0f; linT = 0f }                // зум чи фокус ще тримають: голова стає, потік для об’єктива йде далі
            return
        }
        released = true
    }
    /** «Стоп»: кнопка, Пробіл, Esc — зупиняє все, і стеження теж. */
    fun stop() { onTaken?.invoke(false); onStop?.invoke(); halt() }
    /** «Стоп» людини: кільця, що їдуть у положення, спиняє той, хто їх послав (Lens.kt) — старий міст сам цього не зробить. */
    var onStop: (() -> Unit)? = null
    /** Зупинити рух, не вимикаючи стеження: ручку відпустили чи замовк пульт. */
    internal fun halt(who: Int = Bridge.ALL) {
        val prog = running || mine != null || onWay >= 0
        forget(); job?.cancel(); job = null; told = 0; hand = false; x = 0f; y = 0f; zoom = 0f; lensFocus = 0f
        released = false; outPan = 0f; outTilt = 0f; linP = 0f; linT = 0f
        if (prog) quitProgram(who) else quit(who)        // зупиняє й програму моста
    }
    // ---- стеження головою (HeadFollow.kt) веде її цим самим потоком — поки ручку ніхто не тримає
    /** Голову забирають у стеження: програма чи пресет (true) або натиснули «Стоп» (false). */
    var onTaken: ((program: Boolean) -> Unit)? = null
    /** Стеження веде голову (в тому числі тримає її нерухомо). */
    var guided by mutableStateOf(false); private set
    private var guideP = 0f; private var guideT = 0f; private var guidedAt = 0L
    /** Голову веде людина (коло, стрілки, пульт) — або голова після цього ще м’яко гальмує. */
    val held: Boolean get() = x != 0f || y != 0f || released && moving
    /**
     * Швидкості на цю мить: −1…1, праворуч і вгору — плюс. Кличуть кожні ~40 мс. Рух повторюємо, поки він триває; став — один надійний
     * «стоп» і тиша: навіть нульова команда руху перебила б програму, яку щойно запустили з іншого пульта.
     */
    fun guide(p: Float, t: Float) {
        if (held) { guided = false; return }
        val went = guided && (guideP != 0f || guideT != 0f)
        val same = guided && p == guideP && t == guideT
        guideP = p; guideT = t; guided = true
        if (job?.isActive == true) return                // потік уже йде (зум, фокус): він візьме ці швидкості сам — step()
        if (p == 0f && t == 0f) { if (went) { outPan = 0f; outTilt = 0f; quit(onHead) }; return }
        val now = System.nanoTime()
        if (same && now - guidedAt < maxOf((tick() - 6) * 1_000_000L, STEADY)) return
        if (push(p, t)) guidedAt = now
    }
    /** Стеження скінчилося: голова стає. [stop] = false — її вже забирає програма: запізнілий «стоп» перебив би її старт. */
    fun guideEnd(stop: Boolean = true) {
        val went = guided && (guideP != 0f || guideT != 0f)
        guided = false; guideP = 0f; guideT = 0f
        if (!went) return
        if (job?.isActive != true) { outPan = 0f; outTilt = 0f; if (stop) quit(onHead) else mark(0f, 0f) }
        else if (b.apart && !stop) { told = told and Bridge.LENS; mark(0f, 0f) }      // потік зуму йде далі: «стоп» голові він не пошле
    }
    fun changeSpeed(v: Float) { speed = v; prefs.set("ptzSpeed", v.toInt().toString()) }

    // ---- калібрування: тримають кнопку, поки голова не пройде відомий кут на найбільшій швидкості
    private var calT0 = 0L
    fun calStart(pan: Boolean) {
        onTaken?.invoke(false); calT0 = System.nanoTime()
        job?.cancel(); job = scope.launch { while (true) { push(if (pan) 1f else 0f, if (pan) 0f else 1f); delay(tick()) } }
    }
    fun calEnd(pan: Boolean, deg: Float) {
        val sec = ((System.nanoTime() - calT0) / 1e9).toFloat()
        stop()
        if (sec < 0.3f) return
        val v = (deg / sec).coerceIn(1f, 360f)
        if (pan) setCal(pan = v) else setCal(tilt = v)
    }

    companion object {
        const val BANKS = 10
        private const val RUN_MS = 10_000L                 // за стільки пуск мусить дійти; пізніше голова рушила б зненацька
        private const val STEADY = 74_000_000L
        private const val LATE_NS = 3_000_000_000L       // стільки наша команда ще може блукати дорогою до моста
        private const val SLOW_NS = 400_000_000L         // відповідь ішла довше — на яку мить вона каже правду, вже невідомо
        private const val SETTLE_NS = 650_000_000L      // за стільки після останньої команди голова вже стоїть
        private const val ANY = 0.8f                     // за кадр голова повертається щонайбільше на стільки градусів (ступінь 8)
        /** Ступінь швидкості голови 1…8 зі знаком (0 — стоїть) — як у src/ptz.cpp. */
        fun stepOf(v: Float): Int = if (abs(v) <= 0.02f) 0 else ceil(abs(v) * 8 - 0.01f).toInt().coerceIn(1, 8) * (if (v < 0) -1 else 1)
    }
}

fun deg(v: Float) = (if (v > 0.05f) "+" else "") + (if (kotlin.math.abs(v) < 0.05f) dec(0.0) else dec(v.toDouble())) + "°"

internal fun num1(v: Float) = String.format(java.util.Locale.ROOT, "%.1f", v).removeSuffix(".0")

// Числове поле: редагується як текст, значення приймається, коли воно розбирається як число
@Composable
internal fun NumCell(v: Float, modifier: Modifier, onSet: (Float) -> Unit) {
    var txt by remember(v) { mutableStateOf("%.1f".format(v).replace(',', '.').removeSuffix(".0")) }
    BasicTextField(txt, { t -> txt = t.filter { it.isDigit() || it == '-' || it == '.' || it == ',' }.take(7); txt.replace(',', '.').toFloatOrNull()?.let { if (it != v) onSet(it) } },
        singleLine = true, textStyle = TextStyle(color = Pal.text, fontSize = 14.sp, textAlign = TextAlign.Center), cursorBrush = SolidColor(Pal.accent),
        modifier = modifier.height(34.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0C0E12)).border(1.dp, Pal.line, RoundedCornerShape(8.dp)).padding(top = 8.dp))
}

// Кнопка «тримати»: натиснули — onDown, відпустили — onUp (калібрування)
// onAbort — кнопку прибрали посеред утримання (за замовчуванням — як відпустили): рух не має лишитися
@Composable
internal fun HoldButton(label: String, modifier: Modifier, onDown: () -> Unit, onUp: () -> Unit, onAbort: () -> Unit = onUp) {
    var pressed by remember { mutableStateOf(false) }
    val down by androidx.compose.runtime.rememberUpdatedState(onDown)
    val up by androidx.compose.runtime.rememberUpdatedState(onUp)
    val abort by androidx.compose.runtime.rememberUpdatedState(onAbort)
    Box(modifier.height(40.dp).clip(RoundedCornerShape(10.dp)).background(if (pressed) Pal.accentDim else Pal.panel3).border(1.dp, Pal.line, RoundedCornerShape(10.dp))
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(); pressed = true; down()
                var done = false
                try { waitForUpOrCancellation(); done = true; up() } finally { pressed = false; if (!done) abort() }
            }
        },
        contentAlignment = Alignment.Center) { FitText(label, 13.sp, Modifier.fillMaxWidth().padding(horizontal = 4.dp), min = 8.5.sp, lines = 2) }
}
