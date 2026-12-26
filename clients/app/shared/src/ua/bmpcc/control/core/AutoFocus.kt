package ua.bmpcc.control.core

import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Різкість зони (медіана кількох кадрів; Sharpness.kt): [m] — для пошуку: дрібні, середні й великі деталі разом, тож росте й
 * далеко від фокуса; [e] — лише дрібні деталі; [r] — дрібні проти середніх: від розфокусу падає так само, а від того, ЩО в зоні
 * (людина повернула голову), майже не залежить. [still] — предмет на цих кадрах майже не рухався.
 * [smear1], [smear4] — наскільки рух змазав дрібні й середні деталі (поправку на це вже внесено; для журналу й стендів).
 * [from], [to] — коли прийшли перший і останній з цих кадрів (мс, як [AfPort.now]; 0 — невідомо), [last] — номер останнього.
 */
class Sharp(val m: Double, val e: Double, val r: Double, val still: Boolean = true, val smear1: Double = 0.0, val smear4: Double = 0.0,
            val from: Long = 0L, val to: Long = 0L, val last: Long = 0L)

/**
 * Автофокус по контрасту (06.12.2026; оцінка різкості, кроки за об’єктивом і стеження — 23.12.2026).
 *
 * Камера Pocket 4K по Bluetooth не вміє «сфокусуйся тут» (є лише миттєвий AF, 0.1, і об’єктив, що його може), тому фокусуємо
 * самі: крутимо кільце фокуса відносними командами (offset 0.0) і дивимось, як міняється різкість обраної зони у живому відео.
 *
 * Крок міряємо півшириною піка [width] — на скільки треба зрушити кільце, щоб дрібних деталей стало вдвічі менше: на ширококутному
 * фокусі це 0,03 ходу, на довгому — у кілька разів менше (виміряно на живій камері: 37 мм f/4.4 — 0,025–0,035). Сталий крок 0,04
 * на довгому фокусі перестрибував увесь пік.
 *
 * Усе зовнішнє — через [AfPort]: у програмі це камера й кадри відео, у стенді (AfSim.kt) — уявний об’єктив.
 */
interface AfPort {
    /** Почекати (мс): у програмі — delay, у стенді — уявний час. */
    suspend fun wait(ms: Long)
    /** Різкість за [frames] свіжими кадрами, що прийшли після виклику; null — кадрів немає (сигнал зник). */
    suspend fun sharpness(frames: Int): Sharp?
    /** Відносний крок кільця фокуса в частках ходу (+ далі, − ближче). */
    suspend fun move(delta: Double)
    /** Скільки чекати після кроку, поки об’єктив доїде й кадри «встигнуть» (затримка відео). */
    val settleMs: Long
    /** Мить, мс (у стенді — уявна). */
    fun now(): Long
}

class AfResult(val ok: Boolean, val reason: String, val moved: Double, val peak: Double, val gain: Double, val measures: Int) {
    override fun toString() = "AfResult(ok=$ok, $reason, moved=${"%.3f".format(moved)}, gain=${"%.2f".format(gain)}, measures=$measures)"
}

class AutoFocus(private val port: AfPort, var width: Double = WIDTH, private val limit: Double = 0.45, private val onStatus: (String) -> Unit = {}) {
    private var x = 0.0                                  // відносне положення (сума наказаних кроків) від початку пошуку
    private val pts = ArrayList<Pair<Double, Sharp>>()   // (положення, різкість) усіх вимірів
    private var measures = 0
    private var frames = 4
    /** Різкість у знайденій вершині. */
    var best: Sharp? = null; private set
    /** Журнал вимірів (для перевірок і файла журналу програми). */
    var log: ((String) -> Unit)? = null
    /** На якому вимірі останній пошук повірив, що в зоні є різке за будь-якого фокуса (0 — не повірив). */
    var floorAt = 0; private set
    /** Чим скінчилась страховка останнього пошуку: 0 — не знадобилась, 1 — стали у виміряне різкіше місце, 2 — сходили туди й повернулись. */
    var saved = 0; private set

    /** Шукати далі вже нема чого (true): пошук спиняється з «nosignal», кільце лишається, де стояло ([AfResult.moved]). */
    var stop: (() -> Boolean)? = null

    private suspend fun at(target: Double, status: String): Sharp? {
        coroutineContext.ensureActive()
        if (stop?.invoke() == true) return null
        val t = target.coerceIn(-limit, limit)
        val d = t - x
        if (abs(d) > 1e-6) {
            port.move(d); x = t; port.wait(port.settleMs)
            // Великий крок об’єктив може їхати довше: поки різкість ще міняється між двома вимірами, чекаємо
            if (abs(d) > 0.02) {
                var prev = port.sharpness(2) ?: return null
                for (i in 0 until 4) {
                    val cur = port.sharpness(2) ?: return null
                    if (abs(cur.m - prev.m) <= SETTLE_TOL * max(cur.m, prev.m)) break
                    prev = cur; port.wait(120)
                }
            }
        }
        onStatus(status)
        val s = port.sharpness(frames) ?: return null
        pts += x to s; measures++; seenE = max(seenE, s.e); seenR = max(seenR, s.r)
        log?.invoke("    %s %+.4f: разом %.5f, дрібне %.5f, частка %.3f%s".format(status, x, s.m, s.e, s.r, if (s.still) "" else ", їде"))
        return s
    }

    private fun result(ok: Boolean, why: String, s0: Double): AfResult {
        best = pts.lastOrNull()?.second
        return AfResult(ok, why, x, best?.m ?: 0.0, if (s0 > 1e-12) (best?.m ?: 0.0) / s0 else 0.0, measures)
    }

    /**
     * Повний пошук від поточного положення кільця. Окремому виміру не віримо: де вершина, кажуть усі разом ([Peak]). Закінчуємо, коли
     * місце певне, виміряне з обох боків і в ньому самому.
     */
    suspend fun search(): AfResult {
        x = 0.0; pts.clear(); measures = 0; frames = 4; seenE = 0.0; seenR = 0.0
        val a = at(0.0, "measure") ?: return result(false, "nosignal", 1.0)
        val b = at(0.0, "measure") ?: return result(false, "nosignal", 1.0)
        // Деталей обмаль: гладка стіна — чи предмет дуже далеко від фокуса (довгий фокус: 10–16 півширин)? Справжні деталі, хоч і
        // ледь помітні, обидва виміри бачать однаково, а шум — щоразу інший
        if (max(a.m, b.m) < MIN_DETAIL && (min(a.m, b.m) < FLOOR || abs(a.m - b.m) > 0.25 * max(a.m, b.m))) return result(false, "nodetail", a.m)
        val s0 = (a.m + b.m) / 2
        val noise = abs(a.m - b.m) / max(1e-12, s0)              // розбіжність двох вимірів того самого місця
        frames = if (noise > 0.08) 8 else if (noise > 0.04) 6 else 4

        val peak = Peak(width, -limit, limit)
        fun sec() = port.now() / 1000.0
        peak.add(0.0, sec() - 0.1, a); peak.add(0.0, sec(), b)
        var g: Peak.Guess; var done = false; var floor = false; floorAt = 0; saved = 0
        while (true) {
            // рахунок гіпотез — не на потоці вікна: на довгому фокусі їх десятки тисяч.
            // Про «стале» питаємо лише після кількох вимірів і віримо йому, лише коли воно майже певне: доти пошук іде достоту як раніше.
            // Повіривши — тримаємось, доки воно лишається ймовірнішим за «сталого немає»: жива людина посеред пошуку буває схожа на стале
            val deep = !plain && measures >= DEEP; val now = sec(); val from = x; val more = measures < MOST; val was = floor
            val (guess, next, stays) = withContext(Dispatchers.Default) {
                peak.weigh(now, deep)
                val f = deep && peak.stay > (if (was) DOUBT else LIKELY)
                val v = peak.best(f); Triple(v, if (v.sure < SURE && more) peak.ask(from, f) else 0.0, f)
            }
            if (stays && !floor) { floorAt = measures; log?.invoke("    у зоні є різке за будь-якого положення кільця (певність %.2f): рахуємо з ним".format(peak.stay)) }
            if (!stays && floor) log?.invoke("    ні, сталого таки немає (певність %.2f)".format(peak.stay))
            floor = stays
            g = guess
            // зі «сталим» далекі виміри про вершину нічого не кажуть (там лишилося саме стале) — «з обох боків» рахуємо лише ближні
            val near = if (floor) BESIDE * g.w else Double.MAX_VALUE
            val left = pts.any { it.first < g.p - 0.3 * g.w && it.first > g.p - near }; val right = pts.any { it.first > g.p + 0.3 * g.w && it.first < g.p + near }
            if (g.sure >= SURE && left && right && abs(x - g.p) < 0.2 * g.w) { done = true; break }
            if (measures >= MOST) break
            val (to, why) = if (g.sure < SURE) next to "probe" else if (!left) g.p - 0.8 * g.w to "side" else if (!right) g.p + 0.8 * g.w to "side" else g.p to "final"
            val s = at(to, why) ?: return result(false, "nosignal", s0)
            peak.add(x, sec(), s)
        }
        val hi = pts.maxOf { it.second.m }; val low = pts.minOf { it.second.m }
        if (hi < low * 1.12) return result(false, "flat", s0)
        if (!done && abs(x - g.p) > 0.2 * g.w) at(g.p, "final") ?: return result(false, "nosignal", s0)
        // Страховка (24.12.2026): крива могла схибити — у зоні два предмети на різних відстанях, щось різке за будь-якого фокуса.
        // Якщо деінде ми вже БАЧИЛИ явно різкіше, ніж там, де вона спинилась, — стаємо туди: виміряному віри більше, ніж кривій.
        // Раніше пошук лишався на місці, яке назвала крива, і казав «сфокусовано», хоча сам щойно міряв утричі різкіше місце.
        var seen: Sharp? = null
        val here = pts.last().second
        val better = if (done || plain) null else pts.filter { it.second.still && abs(it.first - x) > 0.5 * g.w }.maxByOrNull { it.second.e }
        if (better != null && here.still && better.second.e > here.e * CLEAR) {
            val back = x
            log?.invoke("    тут дрібного %.5f, а в %+.4f було %.5f: стаємо туди".format(here.e, better.first, better.second.e))
            val s = at(better.first, "final") ?: return result(false, "nosignal", s0)
            if (s.still && s.e > here.e * (1 + (CLEAR - 1) / 2)) { seen = s; saved = 1 }    // і тепер різкіше — лишаємось
            else { saved = 2; at(back, "final") ?: return result(false, "nosignal", s0) }   // ні: то предмет тоді сам був іншим
        }
        val top = if (seen != null) x else g.p
        if (abs(top) > limit - 0.5 * g.w) return result(false, "edge", s0)
        width = g.w.coerceIn(width / 2.2, width * 2.2).coerceIn(WIDTH_MIN, WIDTH_MAX)      // наступні кроки — вже за справжнім об’єктивом
        seenE = seen?.e ?: g.e; seenR = seen?.r ?: g.r
        log?.invoke("    вершина %+.4f, певність %.2f, півширина %.4f; у фокусі дрібне %.5f, частка %.3f%s".format(top, g.sure, g.w, seenE, seenR, if (seen != null) " (за виміром, не за кривою)" else if (!done) " (вимірів більше не було)" else ""))
        return result(true, "ok", s0)
    }

    /** Лише для стенда: шукати достоту як до 24.12.2026 — без «сталого» й без страховки (порівняти «було — стало» проба до проби). */
    var plain = false

    /** Яким предмет є у фокусі: за пошуком чи перевіркою — уся крива разом. */
    var seenE = 0.0; private set
    var seenR = 0.0; private set
    /** Остання перевірка довела, що вершина саме тут, а не просто нічого не зрозуміла. */
    var sure = false; private set
    /** Остання перевірка не вдалася лише тому, що предмет рухався. */
    var shaky = false; private set
    /** Предмет знову такий, як завжди: перевіряти було нічого, кільце не рушало. */
    var fine = false; private set
    /**
     * На скільки (у логарифмах) дрібні деталі та їх частка гуляють самі, без руху кільця, між двома вимірами. На нерухомій
     * сцені — кілька відсотків в обох; коли людина говорить чи крутить головою, — 15–20 % і 8–12 %.
     */
    var noiseE = NOISE_E; var noiseR = NOISE_R
    /** Наскільки предмет «живий»: 0,15 — річ, 1 — людина. */
    val live: Double get() = max(noiseE / 0.17, noiseR / 0.09).coerceIn(0.15, 1.6)

    /**
     * Перевірка під час стеження: предмет здається розмитим — чи справді кільце не на місці, і де це місце. Уже відомо, яким він
     * буває у фокусі ([e], [r]), наскільки гуляє сам ([live]) і яка в об’єктива півширина, тож досить одного-трьох коротких рухів.
     * [hint] — куди кличе зміна розміру (null — розмір той самий), [doubt] — як імовірно, що це справді розфокус.
     * [free] — змінили зум: яким предмет є у фокусі, вже невідомо, а не кожен об’єктив тримає фокус при зумуванні.
     * Повертає зсув кільця; 0 — воно точно там, де було; null — кадрів немає.
     */
    suspend fun verify(e: Double, r: Double, hint: Double?, doubt: Double, free: Boolean = false, lean: Int = 0): Double? {
        x = 0.0; pts.clear(); measures = 0; frames = 5; sure = false; shaky = false; fine = false; seenE = e; seenR = r
        val zero = at(0.0, "track") ?: return null
        best = zero
        if (!zero.still) { shaky = true; return 0.0 }             // іде — змазане рухом ні про що не говорить
        if (!free && off(zero, e, r) < CALM * CALM) { fine = true; sure = true; return 0.0 }
        val reach = REACH * width; val peak = Peak(width, -reach, reach, Peak.Known(e, r, live, doubt, hint, free, lean))
        fun sec() = port.now() / 1000.0
        peak.add(0.0, sec(), zero)
        var g: Peak.Guess; var last = zero
        while (true) {
            peak.weigh(sec()); g = peak.best()
            if (measures >= TRIES || g.sure >= ENOUGH && abs(x - g.p) < 0.25 * g.w && (measures > 1 || abs(x) > 1e-9)) break
            // розмір підказав, куди, і картинка згодна — одразу туди; інакше — коротка проба
            val go = abs(x - g.p) >= 0.25 * g.w && (g.sure >= ENOUGH || measures == 1 && hint != null && g.sure > 0.5 && g.p * hint > 0)
            val s = (if (go) at(g.p, "final") else at(peak.ask(x), "track")) ?: return null
            if (!s.still) { shaky = true; at(0.0, "back"); return 0.0 }
            peak.add(x, sec(), s); last = s
        }
        log?.invoke("    вершина %+.4f, певність %.2f; у фокусі дрібне %.5f, частка %.3f".format(g.p, g.sure, g.e, g.r))
        sure = g.sure >= 0.85
        if (!sure || abs(g.p) < 0.3 * g.w) { best = if (abs(x) > 1e-9) at(0.0, "back") ?: return null else last; if (sure) { seenE = g.e; seenR = g.r }; return 0.0 }
        if (abs(x - g.p) > 0.25 * g.w) last = at(g.p, "final") ?: return null
        best = last; seenE = g.e; seenR = g.r
        return x
    }

    /** Квадрат відстані до фокуса в півширинах — за обома ознаками; [top], [topR] — предмет у фокусі. */
    private fun off(s: Sharp, top: Double, topR: Double): Double {
        val ze = max(0.0, max(top, s.e) / max(s.e, 1e-12) - 1); val ve = (1 + ze) * noiseE
        val q = (s.r / max(topR, s.r)).coerceIn(LEAST_R + 0.05, 1.0); val zr = (1 - q) / (q - LEAST_R); val vr = (1 - LEAST_R) / ((q - LEAST_R) * (q - LEAST_R)) * q * noiseR
        return (ze / (ve * ve) + zr / (vr * vr)) / (1 / (ve * ve) + 1 / (vr * vr))
    }

    companion object {
        const val WIDTH = 0.03; const val WIDTH_MIN = 0.003; const val WIDTH_MAX = 0.09
        const val MIN_DETAIL = 0.0004       // нижче — деталей, мабуть, немає (небо, гладка стіна)
        const val FLOOR = 0.0001            // нижче — точно немає: шум живої камери (ISO 10000) дає до 0,00002
        const val SETTLE_TOL = 0.12         // два виміри поспіль розходяться більше — об’єктив ще їде
        const val SURE = 0.97               // стільки ваги має бути в одному місці, щоб пошук спинився
        const val MOST = 16                 // вимірів щонайбільше (≈0,8 с кожен)
        const val CLEAR = 1.3               // у стільки разів більше дрібного — це вже не «людина ворухнулась», а справді різкіше
        const val DEEP = 5                  // з якого виміру питаємо про «стале» (звичайний пошук до того часу здебільшого вже скінчився)
        const val LIKELY = 0.98             // і з якої певності йому віримо
        const val DOUBT = 0.5               // а повіривши — нижче якої передумуємо
        const val BESIDE = 3.0              // зі «сталим»: виміри далі стількох півширин від вершини її боків не підтверджують
        const val LEAST_R = 0.37            // до такої частки падають дрібні деталі проти середніх, коли зовсім розмито
        const val NOISE_E = 0.03; const val NOISE_R = 0.015      // розкид вимірів на нерухомій сцені (жива камера, 23.12.2026)
        const val ENOUGH = 0.93             // під час перевірки: помилку виправить наступна
        const val CALM = 0.45               // півширин: менше — предмет різкий, перевіряти нічого
        const val REACH = 5.0               // півширин: далі — вже не перевірка, а пошук
        const val TRIES = 7                 // вимірів щонайбільше за одну перевірку
    }
}

/**
 * Стежний фокус (23.12.2026): ТРИМАЄ різкість, а не шукає її весь час. Кільце стоїть, доки немає доказу, що предмет вийшов із
 * фокуса. Дивимось на дві речі.
 *
 * Розмір: підійшов — обличчя більше, і на скільки має зсунутися фокус, видно з оптики ([gain]).
 * Різкість: від розфокусу падає і кількість дрібних деталей, і їх частка серед середніх (1/(1+z²) і до 0,37; z — у півширинах піка).
 *
 * Та жива людина міняється й сама. Записи шести облич (по три-чотири хвилини, кільце стоїть): нахилилась, відвернулась, затулилась
 * рукою — і «розмита» на півтори півширини п’ять секунд, на пів півширини — по десять; рамка обличчя від пози міняється на 20–30 %.
 * Попереднє стеження вірило цьому за секунду й щоразу коливало фокусом. Тому:
 *  • розмір і різкість кажуть те саме (на стільки ближче — на стільки й розмито) — виправляємо швидко, за дві-чотири секунди;
 *  • лише розмір, а картинка різка, — то поза, а не відстань: кільце стоїть, хоч би на скільки змінилася рамка;
 *  • іде, і різкості вже не розібрати, — наздоганяємо за розміром, а стала — перевіряємо, чи влучили;
 *  • лише різкість, а розмір той самий, — відстань не змінилась, тож фокус збитися майже не міг: чекаємо довше (річ, що сама не
 *    міняється, — секунду-дві, людина — чотири-десять), і одна різка мить це скасовує;
 *  • перевірка ([AutoFocus.verify]) починається з виміру на місці: предмет знову звичайний — кільце навіть не рушить; дрібні, непомітні
 *    оку проби в обидва боки; нічого кращого — точно назад, а наступна перевірка дозволена щоразу вдвічі пізніше (до хвилини).
 *
 * [gain] — на скільки їде кільце, коли предмет стає в e разів більшим (від’ємне: ближче); [sizeSure] — розмір предмета справді
 * говорить про відстань (обличчя); інакше самому розміру віримо, лише коли власні підправлення це підтвердили.
 */
class FocusKeeper(private val port: AfPort, private val af: AutoFocus, private var gain: Double, private val sizeSure: Boolean, private val log: (String) -> Unit = {}, private val onFix: (Boolean) -> Unit = {}) {
    private var known = false                            // еталон є
    private var refE = 0.0                               // який предмет, коли він у фокусі (логарифми): дрібні деталі та їх частка
    private var refR = 0.0
    private var found = true                             // пошук щойно сказав, яким предмет має бути у фокусі
    private var size0 = 0.0; private var sizeN = 0       // розмір (логарифм) предмета, коли фокус востаннє підтверджено; за скількома тактами
    private var learned = false                          // зв’язок «розмір → кільце» уже перевірено ділом
    private val seen = ArrayDeque<Sharp>()
    private val raw = ArrayDeque<Sharp>()                // останні три такти, хай і змазані рухом: чіткішим, ніж є, рух предмет не зробить
    private val sizes = ArrayDeque<Double>()
    private var proof = 0.0                              // доказ розмиття, півширин·с: слабку ознаку чекаємо довше, сильну — менше
    private var lean = 0; private var leanAt = 0L        // куди й коли підправляли востаннє
    private var due = false                              // наздоганяли за розміром — коли стане, перевірити
    private var went = 0.0                               // скільки проїхали за самим розміром відтоді, як фокус підтверджено
    private var chase = 0L                               // до цієї миті предмет напевне йде: наздоганяємо малими кроками
    private var stirred = -100_000L                      // коли предмет востаннє помітно ворухнувся: без цього відстань не міняється
    private var movingFor = 0L
    private var bar = NOTICE                             // яке розмиття вже помічаємо: після хибної тривоги — вимогливіше
    private var failZ = 0.0                              // за якого розмиття остання перевірка нічого не дала: стало ще гірше — пауза не діє
    private var pause = PAUSE
    private var next = 0L                                // раніше цієї миті не перевіряємо
    private var blind = 0L                               // до цієї миті кільце ще їде: різкість не судимо
    private var per = 0.0                                // хід кільця на одиницю розміру: розмір обличчя і є «1/відстань», тож зв’язок прямий за будь-якої зміни
    private var fit = 1.0                                // поправка до розрахованого за оптикою — з власних підправлень
    private var zoomed = 0                               // змінили зум: скільки спроб лишилось перевірити фокус
    private val past = ArrayDeque<Triple<Long, Double, Double>>()        // (мить, ln e, ln r) — щоб знати, як вони гуляють самі
    private var lastAt = port.now()
    var corrections = 0; private set
    var checks = 0; private set

    init { if (sizeSure) { af.noiseE = max(af.noiseE, 0.12); af.noiseR = max(af.noiseR, 0.06) } }      // людина: доки не виміряли — вважаємо рухливою

    /** Скільки проїхати кільцю, якщо розмір став [sz] (логарифм) саме через відстань. */
    private fun want(sz: Double) = fit * per * (exp(sz) - exp(size0))

    /** Зона чи діафрагма змінилися — еталон узяти заново; [zoom] — змінили фокусну: ще й перевірити, чи об’єктив утримав фокус. */
    fun rebase(zoom: Boolean = false) {
        if (known) gain = per * exp(size0)               // відстань та сама, а розмір у кадрі буде інший
        known = false; found = false; failZ = 0.0; bar = NOTICE; due = false; went = 0.0; if (zoom) zoomed = 2; pause()
    }

    /** Предмета зараз не видно: лічильники — спочатку, еталон лишається. */
    fun pause() { seen.clear(); raw.clear(); sizes.clear(); past.clear(); proof = 0.0; movingFor = 0 }

    /** Скільки ознаки міняються за час однієї перевірки (0,6 с) без руху кільця — середнє за пів хвилини. */
    private fun learnNoise(now: Long, s: Sharp, dt: Double) {
        if (s.e <= 0 || s.r <= 0) return
        past.addLast(Triple(now, ln(s.e), ln(s.r)))
        while (past.size > 2 && now - past[1].first >= 600) past.removeFirst()
        val o = past.first(); if (now - o.first !in 500..1200) return
        val k = min(1.0, dt / 15)
        af.noiseE += (1.25 * abs(ln(s.e) - o.second) - af.noiseE) * k; af.noiseR += (1.25 * abs(ln(s.r) - o.third) - af.noiseR) * k
        af.noiseE = af.noiseE.coerceIn(AutoFocus.NOISE_E, 0.5); af.noiseR = af.noiseR.coerceIn(AutoFocus.NOISE_R, 0.15)
    }

    private fun mid(f: (Sharp) -> Double) = seen.map(f).sorted()[seen.size / 2]

    /** На скільки півширин піка предмет поза фокусом: за кількістю деталей і за їх часткою — менше з двох (міміка, світло, поворот міняють їх порізно). */
    private fun blur(e: Double, r: Double): Double {
        val byE = sqrt(max(0.0, exp(refE) / max(e, 1e-9) - 1)); val r0 = exp(refR)
        if (r < r0 * DEEP_R) return byE
        val q = (r / r0).coerceIn(LEAST_R + 0.03, 1.0)
        return min(byE, sqrt((1 - q) / (q - LEAST_R)))
    }

    /** Один такт (раз на ~0,15 с): [s] — свіжа різкість, [size] — розмір предмета. */
    suspend fun tick(s: Sharp, size: Double) {
        val now = port.now(); val dt = (now - lastAt).coerceIn(0, 1000) / 1000.0; lastAt = now
        sizes.addLast(ln(max(size, 1e-6))); while (sizes.size > 5) sizes.removeFirst()
        val sz = sizes.sorted()[sizes.size / 2]
        raw.addLast(s); while (raw.size > 3) raw.removeFirst()
        if (now < blind) { seen.clear(); raw.clear(); past.clear(); return }
        // рухається — змазане рухом, а не фокусом: такі кадри не судимо
        if (s.still) { seen.addLast(s); while (seen.size > 5) seen.removeFirst(); movingFor = 0; learnNoise(now, s, dt) }
        else { movingFor += (dt * 1000).toLong(); past.clear(); if (movingFor > 2000) seen.clear(); if (movingFor > STIR) stirred = now; proof *= exp(-dt / 6) }
        val ready = seen.size >= 5
        val e = if (ready) mid { it.e } else 0.0; val r = if (ready) mid { it.r } else 0.0
        if (!known) {
            if (!ready) return
            known = true; refE = ln(max(e, if (found) af.seenE else 0.0)); refR = ln(max(r, if (found) af.seenR else 0.0).coerceAtLeast(1e-4)); size0 = sz; sizeN = 1; per = gain / exp(sz)
        }
        // 1. Іде: різкості не видно, а розмір каже, що фокус уже відстав. Перший крок — лише коли розмір змінився помітніше, ніж від
        //    нахилу чи повороту голови; далі, доки йде, — малими кроками
        //    Різкому (хай і змазаному рухом) розмір не указ: отже, то поза, а не відстань
        val d = sz - size0; val want = want(sz); val zp = abs(want) / af.width
        val most = if (raw.size < 3) 0.0 else blur(raw.map { it.e }.sorted()[1], raw.map { it.r }.sorted()[1])       // розмито щонайбільше на стільки
        val agree = most > 0.5 * zp
        if (!s.still || !ready) {
            if ((sizeSure || learned) && agree && sizes.size >= 3 && (movingFor > WALK && abs(d) > POSE * 1.8 && zp > 0.7 || now < chase && movingFor > 150 && abs(d) > 0.05 && zp > 0.5 || abs(d) > SURELY && zp > 0.7)) follow(want, sz, most)
            return
        }
        // наздоганяли за розміром — тепер предмет стоїть: чи влучили?
        if ((sizeSure || learned) && agree && abs(d) > SURELY && zp > 0.7) { follow(want, sz, most); return }
        if (zoomed > 0) { if (now >= next) { zoomed--; check(null, sz, 0.0, "зум", free = true) }; return }
        val z = blur(e, r)
        if (due) { due = false; if (z > 0.25) { check(if (abs(went) > 0.7 * af.width) -went else want, sz, z, "після руху"); return } else went = 0.0 }      // або влучили, або то була поза — тоді назад
        if (sizeN < 30 && z < NOTICE) { sizeN++; size0 += d / sizeN }                              // розмір теж «дихає»: еталон — середнє за перші секунди
        // еталон — верхня третина того, яким предмет буває: угору звикає швидше, ніж униз, розмите за звичне не приймає
        val step = dt / REMEMBER; val se = max(0.06, 1.5 * af.noiseE); val sr = max(0.03, 1.5 * af.noiseR)
        val le = ln(max(e, 1e-9)); val lr = ln(max(r, 1e-4))
        refE += step * 3 * se * (if (le > refE) 0.7 else -0.3); refR += step * 3 * sr * (if (lr > refR) 0.7 else -0.3)
        if (z < 0.3 && zp > 0.5) size0 += d * (1 - 0.5 / zp) * min(1.0, dt / 1.5)                   // різкий при «чужому» розмірі — отже, це не відстань, а поза

        // 2. Різкість. Мить, коли предмет знову різкий, скасовує доказ швидко; розмите довго — додає його поволі. Скільки доказу треба:
        //    річ — мало, людина — багато; змінився й розмір, і саме на стільки, — теж мало
        bar -= (bar - NOTICE) * min(1.0, dt / 300)
        val more = z - bar
        proof = max(0.0, proof + (if (more > 0) min(more, 1.5) else 1.5 * max(more, -0.5)) * dt)
        val base = if (sizeSure) PROOF_ALIVE else PROOF + (PROOF_ALIVE - PROOF) * ((af.live - 0.35) / 0.5).coerceIn(0.0, 1.0)
        val fits = zp > 0.45 && z > 0.4 * zp
        var need = if (now - stirred < 8000) min(base, PROOF_MOVED) else base
        if (fits) need += (min(need, PROOF_SIZE) - need) * ((abs(d) - POSE) / (1.5 * POSE)).coerceIn(0.0, 1.0)
        if (proof < need) return
        if (now >= next || failZ > 0 && z > failZ + 0.5 && now >= next - pause + PAUSE) check(if (fits) want else null, sz, z, if (fits) "і розмір %+.2f".format(d) else "лише різкість")
    }

    /** Іде, а розмір каже, що фокус уже відстав: наздоганяємо, різкості не чекаючи. */
    private suspend fun follow(want: Double, size: Double, most: Double) {
        onFix(true)
        val d = size - size0; val go = (want * d * d / (d * d + POSE * POSE)).coerceIn(-(most + 0.3) * af.width, (most + 0.3) * af.width)      // частина зміни — поза, а не відстань
        port.move(go); went += go; corrections++
        log("іде: розмір %+.3f → кільце %+.4f".format(size - size0, go))
        size0 += (size - size0) * go / want; sizeN = 30; chase = port.now() + 2500; due = true
        after(); blind = port.now() + port.settleMs
    }

    private suspend fun check(hint: Double?, size: Double, z: Double, why: String, free: Boolean = false) {
        onFix(true); checks++
        log("розмито на %.2f півширини — %s (звично дрібне %.5f, частка %.3f)".format(z, why, exp(refE), exp(refR)))
        went = 0.0
        val x = if (z >= FAR && hint == null) far() else af.verify(exp(refE), exp(refR), hint, if (hint != null) 0.8 else 0.5, free, if (!free && port.now() - leanAt < 60_000) lean else 0)
        if (free && (af.sure || x != null && abs(x) > 1e-6)) zoomed = 0
        if (x == null) log("  кадрів немає")
        else if (abs(x) > 1e-6) {
            corrections++; lean = if (x > 0) 1 else -1; leanAt = port.now(); pause = PAUSE; next = port.now() + 400; failZ = 0.0; bar = max(NOTICE, bar - 0.15)
            // зміна розміру й потрібний хід збіглися — зв’язок між ними уточнюємо, але недалеко від розрахованого за оптикою
            val d = size - size0; val w = want(size); val far = if (sizeSure) 2.0 else 3.0
            if (!free && abs(d) > 0.08 && x * w > 0) { fit = (fit * (0.7 + 0.3 * x / w)).coerceIn(1 / far, far); learned = true }
            refE = max(refE - 0.3, ln(af.seenE)); refR = max(refR - 0.1, ln(af.seenR)); size0 = size; sizeN = 1
            log("  підправлено на %+.4f".format(x))
        } else if (af.fine) { next = port.now() + 1000; log("  знову різкий, кільце не рушало") }
        else if (af.shaky) { next = port.now() + 1500; log("  рухається — згодом ще раз") }
        else if (z >= FAR && hint == null || af.sure) {                                                             // фокус на місці — змінився сам предмет
            pause = min(pause * 2, PAUSE_MAX); next = port.now() + pause; failZ = z; bar = min(bar + 0.15, 0.8)
            af.best?.let { refE = ln(max(it.e, 1e-9)); refR = ln(max(it.r, 1e-4)) }; size0 = size; sizeN = 1
            log("  фокус на місці, далі — за ${pause / 1000} с")
        } else { next = port.now() + 3000; log("  не зрозуміло, кільце на місці") }
        after()
    }

    /** Розмито сильно: коротких проб замало — повний пошук; невдалий повертає кільце. */
    private suspend fun far(): Double? {
        val res = af.search()
        if (res.ok) return res.moved
        if (res.reason == "nosignal") return null
        if (abs(res.moved) > 1e-6) { port.move(-res.moved); port.wait(port.settleMs) }
        return 0.0
    }

    private fun after() { pause(); lastAt = port.now(); onFix(false) }

    private companion object {
        const val LEAST_R = AutoFocus.LEAST_R
        const val DEEP_R = 0.62                              // частка впала нижче — розмито сильно; далі вона вже не меншає, рахуємо за деталями
        const val NOTICE = 0.35                              // півширин: менше — око ще не бачить, та й вимір не певен
        const val FAR = 3.0                                  // дрібних деталей лишилась десята частина
        const val POSE = 0.08                                // на стільки (логарифм) розмір обличчя міняється сам: нахил, поворот
        const val PROOF = 0.4                                // річ, що сама не міняється: пів півширини треба бачити 5 с, півтори — 0,7 с
        const val PROOF_ALIVE = 5.0                          // людина: півтори — 4–5 с, одну — 8 с
        const val PROOF_MOVED = 4.0                          // вона щойно ворухнулась — могла й переступити
        const val PROOF_SIZE = 1.2                           // розмір змінився помітно, і саме на стільки, на скільки розмито
        const val STIR = 600L                                // мс руху поспіль
        const val SURELY = 0.3                               // так розмір від пози не міняється
        const val WALK = 1500L                               // так довго людина на місці не рухається — отже, йде
        const val REMEMBER = 20.0                            // с: як швидко еталон звикає до змін самого предмета
        const val PAUSE = 4000L; const val PAUSE_MAX = 60_000L
    }
}

/**
 * Скільки кільця — «півширина піка» й скільки — «предмет став більшим» для цього об’єктива. З вимірів 23.12.2026 на LUMIX 35-100
 * (37 мм f/4.4): півширина — 0,044–0,050 ходу, тобто 14 / (фокусна² / діафрагма); дрібні деталі падають удвічі, коли пляма
 * розфокусу ≈ 0,025 мм на матриці. Звідси весь хід кільця ≈ 1,8 дптр (просто за розміром плями на кадрах — 1,3–1,4, за відстанню до
 * людини й міткою «Inf» — 2,2–2,5). Відстані, яку показує камера («1117mm»), вірити не можна: насправді до людини було метрів шість-сім.
 * Для інших об’єктивів це лише початкова здогадка — точне число програма дізнається з пошуків і запам’ятовує ([k]).
 */
object LensFocus {
    const val K = 14.0
    const val SPOT = 0.025              // мм: пляма, від якої дрібних деталей удвічі менше
    /** Півширина піка для фокусної [mm] і діафрагми [f]. */
    fun width(mm: Double, f: Double, k: Double = K) = (k * f / (mm * mm)).coerceIn(AutoFocus.WIDTH_MIN, AutoFocus.WIDTH_MAX)
    fun k(width: Double, mm: Double, f: Double) = (width * mm * mm / f).coerceIn(K / 5, K * 5)
    /** Хід кільця на «у e разів більший» для предмета на відстані [m] метрів; [k] — множник цього об’єктива. */
    fun gain(m: Double, k: Double = K) = -k / (1000 * SPOT * m.coerceIn(0.5, 60.0))
    /** Скільки метрів до обличчя заввишки [h] (частка висоти кадру 10,7 мм; рамка обличчя ≈ 0,2 м). */
    fun faceMeters(h: Double, mm: Double) = mm * 0.2 / (h.coerceAtLeast(0.01) * 10.7)
}
