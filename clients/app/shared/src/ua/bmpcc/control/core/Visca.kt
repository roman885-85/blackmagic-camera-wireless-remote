// PTZ-пульт як «камера»: програма слухає команди пульта (VISCA — сирий і в обгортці Sony «VISCA over IP», Pelco-D) і
// відповідає, як відповіла б PTZ-камера. Тут — лише розбір байтів і відповіді, без сокетів і без керування голівою:
// розібрані дії віддаються в [PtzSink] (його виконує ui/PtzLink.kt). Так розбір перевіряється без мережі й без камери
// (desktop/PtzSim.kt).
//
// Керівництво пульта KC608 Pro прочитати не вдалося (сайт виробника не віддає), тому формат визначається по першому
// байту кожного пакета, а все, що прийшло, потрапляє в журнал «як є» (шістнадцяткові байти) — за ним видно, що саме
// шле пульт.
//   0x81…0x88  — сирий VISCA (UDP чи TCP; порти 1259, 5678)
//   0x01 / 0x02 — VISCA over IP від Sony: заголовок 8 байтів (тип, довжина, номер), далі VISCA (UDP 52381)
//   0xFF       — Pelco-D, 7 байтів
package ua.bmpcc.control.core

import kotlin.math.abs
import kotlin.math.roundToInt

/** Якою мовою писати, що прийшло від пульта (журнал бачить користувач): мову дає інтерфейс — ui/PtzLink.kt. */
object PtzText { @Volatile var lang: () -> Lang = { Lang.UK } }
internal fun w(uk: String, en: String, ru: String): String = T(uk, en, ru)(PtzText.lang())

/** Ручки пульта, що крутять налаштування камери: підсилення (ISO), витримка, «червоне» й «синє» (баланс білого), чіткість. */
enum class CamKnob(private val named: T) {
    GAIN(T("підсилення (ISO)", "gain (ISO)", "усиление (ISO)")), SHUTTER(T("витримка", "shutter", "выдержка")),
    RGAIN(T("червоне (баланс білого)", "red (white balance)", "красное (баланс белого)")), BGAIN(T("синє (баланс білого)", "blue (white balance)", "синее (баланс белого)")),
    SHARP(T("чіткість", "sharpness", "чёткость"));
    val title: String get() = named(PtzText.lang())
}

/** Найбільший щабель діафрагми у VISCA (0 — закрита, 17 — відкрита, як у камер Sony). */
const val IRIS_MAX = 17

/** Що просить пульт — однаково для будь-якого протоколу. Додатні напрями: вправо, вгору, tele (наближення), far (далі). */
sealed class PtzCmd {
    /** Ручка: −1..1 по осях (1 = найбільша швидкість пульта); 0,0 — стоп. */
    data class Drive(val pan: Float, val tilt: Float) : PtzCmd()
    /** Зум і фокус зі швидкістю v: −1..1, 0 — стоп. [part] — місце на шкалі самого пульта «повільно 0 … 1 швидко» (крок 0–7 чи
     *  точна швидкість; кнопка без кроку — 0,5), −1 — пульт шкали не має, діє [v]. Скільки це відсотків для блока FZ-1 —
     *  вирішують налаштування (ui/PtzLink.kt, [Pace]). */
    data class Zoom(val v: Float, val part: Float = -1f) : PtzCmd()
    data class Focus(val v: Float, val part: Float = -1f) : PtzCmd()
    /** Фокус у положення: 0 — близько, 1 — далеко (нескінченність). */
    data class FocusTo(val pos: Float) : PtzCmd()
    /** Зум у положення: 0 — найширше, 1 — найближче; [part] — швидкість на шкалі пульта (−1 — найбільша), [sec] — за скільки секунд доїхати (0 — не задано). */
    data class ZoomTo(val pos: Float, val part: Float = -1f, val sec: Float = 0f) : PtzCmd()
    /** Ближня межа фокуса: ближче за це положення фокус не їде; 0 — межі немає. */
    data class FocusLimit(val pos: Float) : PtzCmd()
    /** «Скасувати»: спинити зум і фокус, що їдуть у положення. */
    object CancelMove : PtzCmd()
    data class FocusMode(val auto: Boolean?) : PtzCmd()
    object FocusOnePush : PtzCmd()
    /** +1 — відкрити діафрагму, −1 — закрити. */
    data class Iris(val dir: Int) : PtzCmd()
    object IrisAuto : PtzCmd()
    /** Діафрагма напряму: 0 — закрита … [IRIS_MAX] — відкрита. */
    data class IrisTo(val pos: Int) : PtzCmd()
    /** Ручка на крок: +1 — більше (світліше, коротша витримка, тепліше для «червоного», холодніше для «синього»). */
    data class Step(val knob: CamKnob, val dir: Int) : PtzCmd()
    /** Значення ручки напряму: pos — щаблі, ті самі, що у відповідях на запити пульта ([PtzInfo]). */
    data class SetPos(val knob: CamKnob, val pos: Int) : PtzCmd()
    object WbOnePush : PtzCmd()
    /** Баланс білого за кольоровою температурою (NDI: «в приміщенні», «надворі», ручний R/B). */
    data class WbKelvin(val k: Int) : PtzCmd()
    /** Експозиція «вручну» від пульта NDI: діафрагма, підсилення (ISO), витримка — кожне 0..1 (0 — темно/повільно, 1 — світло/швидко); немає — не міняти. */
    data class ExposureTo(val iris: Float?, val gain: Float?, val shutter: Float?) : PtzCmd()
    data class PresetSet(val n: Int) : PtzCmd()
    data class PresetRecall(val n: Int) : PtzCmd()
    data class PresetReset(val n: Int) : PtzCmd()
    /** Усе зупинити (Pelco: порожня команда; обрив з’єднання). */
    object StopAll : PtzCmd()
    /** Команду розпізнано, але програма її не вміє (абсолютне наведення, «додому», витримка тощо). */
    data class Unsupported(val what: String) : PtzCmd()

    /** Те саме словами — для журналу пульта. */
    fun text(): String = when (this) {
        is Drive -> w("голова: ", "head: ", "голова: ") + if (pan == 0f && tilt == 0f) stop() else listOfNotNull(
            if (pan > 0f) w("вправо", "right", "вправо") + pc(pan) else if (pan < 0f) w("вліво", "left", "влево") + pc(pan) else null,
            if (tilt > 0f) w("вгору", "up", "вверх") + pc(tilt) else if (tilt < 0f) w("вниз", "down", "вниз") + pc(tilt) else null).joinToString(" · ")
        is Zoom -> w("зум: ", "zoom: ", "зум: ") + if (v == 0f) stop() else (if (v > 0) w("ближче", "in", "ближе") else w("ширше", "out", "шире")) + how(v, part)
        is Focus -> w("фокус: ", "focus: ", "фокус: ") + if (v == 0f) stop() else (if (v > 0) w("далі", "farther", "дальше") else w("ближче", "nearer", "ближе")) + how(v, part)
        is FocusTo -> w("фокус у положення", "focus to position", "фокус в положение") + pc(pos)
        is ZoomTo -> w("зум у положення", "zoom to position", "зум в положение") + pc(pos) + if (sec > 0f) w(" за %.1f с", " in %.1f s", " за %.1f с").format(sec) else if (part >= 0f) w(", швидкість", ", speed", ", скорость") + pc(part) else ""
        is FocusLimit -> w("ближня межа фокуса", "focus near limit", "ближняя граница фокуса") + if (pos <= 0f) w(": немає", ": none", ": нет") else pc(pos)
        CancelMove -> w("скасувати рух зуму й фокуса", "cancel the zoom and focus move", "отменить движение зума и фокуса")
        is FocusMode -> when (auto) {
            true -> w("автофокус (кнопка AF)", "autofocus (AF button)", "автофокус (кнопка AF)")
            false -> w("ручний фокус", "manual focus", "ручной фокус")
            null -> w("автофокус (перемикач AF / MF)", "autofocus (AF / MF toggle)", "автофокус (переключатель AF / MF)")
        }
        FocusOnePush -> w("автофокус одним натиском", "one-push autofocus", "автофокус одним нажатием")
        is Iris -> if (dir > 0) w("діафрагма: відкрити на крок", "iris: open one step", "диафрагма: открыть на шаг") else w("діафрагма: закрити на крок", "iris: close one step", "диафрагма: закрыть на шаг")
        IrisAuto -> w("діафрагма: авто", "iris: auto", "диафрагма: авто")
        is IrisTo -> w("діафрагма: щабель $pos з $IRIS_MAX", "iris: step $pos of $IRIS_MAX", "диафрагма: ступень $pos из $IRIS_MAX")
        is Step -> "${knob.title}: ${if (dir > 0) "+1" else "−1"}"
        is SetPos -> knob.title + w(": щабель $pos", ": step $pos", ": ступень $pos")
        WbOnePush -> w("баланс білого одним натиском", "one-push white balance", "баланс белого одним нажатием")
        is WbKelvin -> w("баланс білого: $k K", "white balance: $k K", "баланс белого: $k K")
        is ExposureTo -> w("експозиція: ", "exposure: ", "экспозиция: ") + listOfNotNull(iris?.let { w("діафрагма", "iris", "диафрагма") + pc(it) }, gain?.let { "ISO" + pc(it) }, shutter?.let { CamKnob.SHUTTER.title + pc(it) }).joinToString(" · ")
        is PresetSet -> w("пресет $n: зберегти", "preset $n: store", "пресет $n: сохранить")
        is PresetRecall -> w("пресет $n: викликати", "preset $n: recall", "пресет $n: вызвать")
        is PresetReset -> w("пресет $n: стерти", "preset $n: clear", "пресет $n: стереть")
        StopAll -> w("усе зупинити", "stop everything", "всё остановить")
        is Unsupported -> what
    }
    private fun stop() = w("стоп", "stop", "стоп")
    private fun pc(v: Float) = " ${(abs(v) * 100).roundToInt()} %"
    /** Швидкість так, як її назвав пульт: крок 0–7, «звичайна» (кнопка без кроку) або частка найбільшої. */
    private fun how(v: Float, part: Float): String {
        val step = part * 7
        return when {
            part < 0f -> pc(v)
            part == 0.5f -> w(", звичайна швидкість", ", standard speed", ", обычная скорость")
            abs(step - step.roundToInt()) < 1e-3f -> w(", крок %d з 7", ", step %d of 7", ", шаг %d из 7").format(step.roundToInt())
            else -> pc(part)
        }
    }
}

/** Що програма знає про голову й об’єктив — для відповідей на запити пульта. */
data class PtzInfo(
    val panDeg: Float = 0f, val tiltDeg: Float = 0f,
    val zoom: Float = 0f,                 // 0..1 (wide → tele); 0, якщо камера не повідомляє
    val focus: Float = 0f,                // 0..1 (near → far)
    val lastPreset: Int = 0,
    // щаблі ручок пульта (як у PtzCmd.SetPos / IrisTo) — пульт показує їх унизу свого екрана
    val gain: Int = 0, val shutter: Int = 0, val iris: Int = 0, val rGain: Int = 0, val bGain: Int = 0, val sharp: Int = 0,
    // ті самі діафрагма й підсилення часткою 0..1 (для ONVIF); 0,5 — камера ще не повідомила
    val irisPart: Float = 0.5f, val gainPart: Float = 0.5f,
    // чи вміє зум «у положення» (блок FZ-1 із заданими межами або моторний об’єктив), чи відомі положення і що зараз їде
    val zoomTo: Boolean = false, val zoomKnown: Boolean = false, val focusKnown: Boolean = false,
    val headMoving: Boolean = false, val zoomMoving: Boolean = false, val focusMoving: Boolean = false,
    val focusLimit: Float = 0f,           // ближня межа фокуса; 0 — немає
)

/** Те, що виконує команди пульта. [apply] викликають потоки сокетів: повертає null, якщо прийнято, інакше причину відмови. */
interface PtzSink {
    fun apply(c: PtzCmd): String?
    fun info(): PtzInfo
}

private fun ByteArray.u(i: Int) = this[i].toInt() and 0xFF
private fun hex(b: ByteArray, from: Int = 0, to: Int = b.size, max: Int = 28): String {
    val n = minOf(to - from, max)
    val s = (0 until n).joinToString(" ") { "%02X".format(b.u(from + it)) }
    return if (to - from > max) "$s …" else s
}

/** Розбір і відповіді; один екземпляр на програму, безпечний для кількох потоків (стан — лише в [Stream]).
 *  [log]: ask — це запит (пульт повторює їх постійно), а не команда. */
class PtzEngine(private val sink: PtzSink, private val log: (tag: String, from: String, hex: String, text: String, ok: Boolean, ask: Boolean) -> Unit) {
    private val serving = ThreadLocal<Stream?>()                       // з’єднання TCP, чиї байти зараз розбираємо
    private fun give(c: PtzCmd): String? = sink.apply(c).also { if (it == null) serving.get()?.note(c) }

    /** Один пакет UDP (чи один виділений шматок TCP). Повертає відповіді — кожна окремим пакетом, у тому ж оформленні. */
    fun packet(data: ByteArray, len: Int, tag: String, from: String): List<ByteArray> {
        if (len <= 0) return emptyList()
        val b0 = data.u(0)
        return when {
            b0 in 0x80..0x8F -> viscaRaw(data, 0, len, tag, from)
            (b0 == 0x01 || b0 == 0x02) && len >= 8 -> sony(data, len, tag, from)
            b0 == 0xFF -> pelcoD(data, len, tag, from)
            else -> { log(tag, from, hex(data, 0, len), w("невідомий формат (перший байт %02X)", "unknown format (first byte %02X)", "неизвестный формат (первый байт %02X)").format(b0), false, false); emptyList() }
        }
    }

    /** Потік TCP: накопичує байти й ріже на повідомлення (VISCA — до 0xFF, Pelco-D — по 7 байтів, Sony — за довжиною). */
    inner class Stream(private val tag: String, private val from: String) {
        private var buf = ByteArray(0)
        // що саме їде за командами цього з’єднання
        @Volatile private var head = false
        @Volatile private var zoom = false
        @Volatile private var focus = false
        internal fun note(c: PtzCmd) {
            when (c) {
                is PtzCmd.Drive -> head = c.pan != 0f || c.tilt != 0f
                is PtzCmd.Zoom -> zoom = c.v != 0f
                is PtzCmd.Focus -> focus = c.v != 0f
                PtzCmd.StopAll -> { head = false; zoom = false; focus = false }
                else -> {}
            }
        }
        /** З’єднання обірвалося: «стоп» від пульта вже не прийде — якщо щось їде, зупиняємо самі. */
        fun closed() {
            if (!head && !zoom && !focus) return
            note(PtzCmd.StopAll); sink.apply(PtzCmd.StopAll)
            log(tag, from, "", w("з’єднання обірвалося під час руху — зупинено", "the connection broke during a move — stopped", "соединение оборвалось во время движения — остановлено"), false, false)
        }
        fun push(data: ByteArray, len: Int): List<ByteArray> { serving.set(this); try { return take(data, len) } finally { serving.set(null) } }
        private fun take(data: ByteArray, len: Int): List<ByteArray> {
            buf += data.copyOf(len)
            val out = ArrayList<ByteArray>()
            while (buf.isNotEmpty()) {
                val b0 = buf.u(0)
                val n = when {
                    b0 in 0x80..0x8F -> buf.indexOf(0xFF.toByte()).let { if (it < 0) 0 else it + 1 }
                    b0 == 0x01 || b0 == 0x02 -> if (buf.size < 8) 0 else 8 + ((buf.u(2) shl 8) or buf.u(3))
                    b0 == 0xFF -> if (buf.size < 7) 0 else 7
                    else -> { log(tag, from, hex(buf, 0, buf.size), w("сміття в потоці — відкинуто", "garbage in the stream — dropped", "мусор в потоке — отброшен"), false, false); buf = ByteArray(0); 0 }
                }
                if (n <= 0 || n > buf.size) { if (buf.size > 4096) buf = ByteArray(0); break }
                out += packet(buf.copyOf(n), n, tag, from)
                buf = buf.copyOfRange(n, buf.size)
            }
            return out
        }
    }
    fun stream(tag: String, from: String) = Stream(tag, from)

    // ---------------------------------------------------------------- Sony «VISCA over IP»
    /** UDP губить пакети: пульт, що не дочекався відповіді, шле те саме з тим самим номером. Виконане вдруге не робимо (крок діафрагми,
     *  пуск програми) — повторюємо відповідь. Лише коли пульт номери справді веде: деякі завжди шлють один і той самий. */
    private class Seen {
        private class Item(val at: Long, val seq: ByteArray, val body: ByteArray, val out: List<ByteArray>)
        private val last = ArrayDeque<Item>(); private var first: ByteArray? = null; private var counts = false
        fun again(seq: ByteArray, body: ByteArray): List<ByteArray>? {
            val f = first; if (f == null) first = seq else if (!f.contentEquals(seq)) counts = true
            if (!counts) return null
            val now = System.nanoTime()
            return last.firstOrNull { now - it.at < 3_000_000_000L && it.seq.contentEquals(seq) && it.body.contentEquals(body) }?.out
        }
        /** Відмову не пам’ятаємо: повтор має спробувати ще раз. */
        fun keep(seq: ByteArray, body: ByteArray, out: List<ByteArray>) {
            if (out.isEmpty() || out.any { it.size > 9 && it[9].toInt() and 0xF0 == 0x60 }) return
            last.addLast(Item(System.nanoTime(), seq, body, out)); while (last.size > 8) last.removeFirst()
        }
    }
    private val seen = java.util.concurrent.ConcurrentHashMap<String, Seen>()
    private fun frame(type: Int, seq: ByteArray, payload: ByteArray): ByteArray {
        val h = ByteArray(8 + payload.size)
        h[0] = (type shr 8).toByte(); h[1] = type.toByte()
        h[2] = (payload.size shr 8).toByte(); h[3] = payload.size.toByte()
        System.arraycopy(seq, 0, h, 4, 4)
        System.arraycopy(payload, 0, h, 8, payload.size)
        return h
    }

    private fun sony(d: ByteArray, len: Int, tag: String, from: String): List<ByteArray> {
        val type = (d.u(0) shl 8) or d.u(1)
        val plen = (d.u(2) shl 8) or d.u(3)
        val seq = d.copyOfRange(4, 8)
        val end = minOf(len, 8 + plen)
        return when (type) {
            0x0100, 0x0110, 0x0120 -> {
                val body = d.copyOfRange(8, end); val s = seen.getOrPut(from) { if (seen.size > 32) seen.clear(); Seen() }
                val old = synchronized(s) { s.again(seq, body) }
                if (old != null) log(tag, from, hex(d, 0, len), w("повтор того самого повідомлення (відповідь не дійшла) — вдруге не виконуємо", "the same message again (the reply was lost) — not done twice", "повтор того же сообщения (ответ не дошёл) — второй раз не выполняем"), true, true)
                old ?: viscaRaw(d, 8, end, tag, from, hexAll = hex(d, 0, len)).map { frame(0x0111, seq, it) }.also { synchronized(s) { s.keep(seq, body, it) } }
            }
            0x0200 -> {                                                   // керування: 01 — скинути лічильник номерів
                val p = if (end > 8) d.u(8) else -1
                log(tag, from, hex(d, 0, len), if (p == 1) w("Sony: скидання лічильника номерів", "Sony: sequence number reset", "Sony: сброс счётчика номеров")
                    else w("Sony: службове повідомлення %02X", "Sony: control message %02X", "Sony: служебное сообщение %02X").format(p), p == 1, false)
                if (p == 1) listOf(frame(0x0201, seq, byteArrayOf(1))) else emptyList()
            }
            else -> { log(tag, from, hex(d, 0, len), w("Sony: невідомий тип %04X", "Sony: unknown type %04X", "Sony: неизвестный тип %04X").format(type), false, false); emptyList() }
        }
    }

    // ---------------------------------------------------------------- VISCA
    private fun rep(a: Int): Int = when (a and 0xF0) { 0x80 -> if ((a and 0x0F) in 1..7) (((a and 0x0F) + 8) shl 4) else 0x90; else -> 0x90 }
    private fun msg(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun nib4(m: ByteArray, i: Int) = ((m.u(i) and 15) shl 12) or ((m.u(i + 1) and 15) shl 8) or ((m.u(i + 2) and 15) shl 4) or (m.u(i + 3) and 15)
    private fun nibs(v: Int) = intArrayOf((v shr 12) and 15, (v shr 8) and 15, (v shr 4) and 15, v and 15)

    /** Усі повідомлення VISCA в діапазоні [from, to) (їх може бути кілька підряд, кожне закінчується 0xFF). */
    private fun viscaRaw(d: ByteArray, from: Int, to: Int, tag: String, fromAddr: String, hexAll: String? = null): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        var i = from
        while (i < to) {
            var j = i
            while (j < to && d.u(j) != 0xFF) j++
            if (j >= to) { log(tag, fromAddr, hexAll ?: hex(d, i, to), w("VISCA без кінця (0xFF)", "VISCA without an end (0xFF)", "VISCA без конца (0xFF)"), false, false); break }
            val m = d.copyOfRange(i, j + 1)
            val (replies, text, ok, ask) = visca(m)
            log(tag, fromAddr, hexAll ?: hex(m), text, ok, ask)
            out += replies
            i = j + 1
        }
        return out
    }

    private data class R(val replies: List<ByteArray>, val text: String, val ok: Boolean, val ask: Boolean = false)

    private fun visca(m: ByteArray): R {
        val a = m.u(0)
        val z = rep(a)
        fun syntax(t: String) = R(listOf(msg(z, 0x60, 0x02, 0xFF)), "VISCA: $t", false)
        if (m.size == 3 && m.u(1) shr 4 == 2) {                                      // 8x 2p FF — скасувати команду в гнізді p
            val none = give(PtzCmd.CancelMove)
            return R(listOf(msg(z, 0x60 or (m.u(1) and 15), if (none == null) 0x04 else 0x05, 0xFF)), PtzCmd.CancelMove.text() + (none?.let { ": $it" } ?: ""), true)
        }
        if (m.size < 4) return syntax(w("надто коротке повідомлення", "message is too short", "слишком короткое сообщение"))
        if (m.u(1) == 0x30) return R(listOf(msg(0x88, 0x30, 0x02, 0xFF)), w("VISCA: призначення адрес", "VISCA: address assignment", "VISCA: назначение адресов"), true)   // 88 30 01 FF → 88 30 02 FF
        val cls = m.u(1)
        return when (cls) {
            0x01 -> command(m, z)
            0x09 -> inquiry(m, z)
            else -> syntax(w("невідомий клас %02X", "unknown class %02X", "неизвестный класс %02X").format(cls))
        }
    }

    private fun accepted(z: Int, vararg cs: PtzCmd): R {
        val why = cs.map { it to give(it) }                                          // дві — зум і фокус разом: виконуємо, що можна
        val text = why.joinToString(" · ") { (c, no) -> c.text() + if (no == null) "" else refused(no) }
        return if (why.any { it.second == null }) R(listOf(msg(z, 0x41, 0xFF), msg(z, 0x51, 0xFF)), text, why.all { it.second == null })
        else R(listOf(msg(z, 0x61, 0x41, 0xFF)), text, false)
    }

    private fun refused(why: String) = w(" → не виконано: ", " → not done: ", " → не выполнено: ") + why
    private fun done(z: Int, text: String) = R(listOf(msg(z, 0x41, 0xFF), msg(z, 0x51, 0xFF)), text, true)
    /** У камери такої функції немає: пульту — «виконано» (щоб не сипав помилками), у журналі — червоним, що це було. */
    private fun absent(z: Int, what: String) = R(listOf(msg(z, 0x41, 0xFF), msg(z, 0x51, 0xFF)), what + w(" — у камери такої функції немає", " — the camera has no such function", " — у камеры такой функции нет"), false)
    /** Чого в Pocket 4K немає або чим по Bluetooth не керують: команду приймаємо мовчки, на запит — «вимкнено». */
    private fun lacking(op: Int): String? = when (op) {
        0x0E, 0x3E, 0x4E -> w("корекція експозиції", "exposure compensation", "коррекция экспозиции")
        0x33 -> w("компенсація заднього світла", "backlight compensation", "компенсация заднего света")
        0x61, 0x66 -> w("дзеркало / переворот картинки", "picture mirror / flip", "зеркало / переворот картинки")
        0x62, 0x63 -> w("стоп-кадр / ефект", "freeze / picture effect", "стоп-кадр / эффект")
        0x01, 0x51 -> w("інфрачервоний фільтр", "infrared filter", "инфракрасный фильтр")
        0x06 -> w("цифровий зум", "digital zoom", "цифровой зум")
        0x34 -> w("стабілізатор", "stabilizer", "стабилизатор")
        0x57, 0x58, 0x27 -> w("налаштування автофокуса", "autofocus settings", "настройки автофокуса")
        0x11 -> w("поправка фокуса на інфрачервоне світло", "focus correction for infrared light", "поправка фокуса на инфракрасный свет")
        else -> null
    }
    /** Значення «напряму»: 8x 01 04 .. 00 00 0p 0q FF. */
    private fun direct(m: ByteArray) = ((m.u(6) and 15) shl 4) or (m.u(7) and 15)

    /** Байт швидкості зуму й фокуса: 00 — стоп, 02/03 — звичайна, 2p/3p — крок p (0 — найповільніше, 7 — найшвидше). → швидкість і місце на шкалі. */
    private fun speedOf(code: Int): Pair<Float, Float>? = when {
        code == 0x00 -> 0f to -1f
        code == 0x02 -> 0.5f to 0.5f
        code == 0x03 -> -0.5f to 0.5f
        (code and 0xF0) == 0x20 -> ((code and 7) + 1) / 8f to (code and 7) / 7f
        (code and 0xF0) == 0x30 -> -((code and 7) + 1) / 8f to (code and 7) / 7f
        else -> null
    }

    // Положення фокуса — шкала Sony: 1000 — нескінченність, F000 — найближче; зум: 0000 — найширше, 4000 — найближче (далі — цифровий)
    private fun focusPos(v: Int) = ((0xF000 - v) / 57344f).coerceIn(0f, 1f)
    private fun focusCode(pos: Float) = 0xF000 - (pos.coerceIn(0f, 1f) * 0xE000).roundToInt()
    private fun zoomPos(v: Int) = (v / 16384f).coerceIn(0f, 1f)
    private fun zoomCode(pos: Float) = (pos.coerceIn(0f, 1f) * 0x4000).roundToInt()
    /** Налаштування автофокуса, яких у Pocket 4K немає: команду приймаємо й запам’ятовуємо, щоб на запит відповісти тим самим. */
    private val kept = java.util.concurrent.ConcurrentHashMap<Int, List<Int>>()
    private fun keep(m: ByteArray, op: Int, n: Int) { if (m.size >= 5 + n) kept[op] = (0 until n).map { m.u(4 + it) and 15 } }

    private fun command(m: ByteArray, z: Int): R {
        val cat = m.u(2)
        fun syntax(t: String) = R(listOf(msg(z, 0x60, 0x02, 0xFF)), "VISCA: $t", false)
        if (cat == 0x00 && m.u(3) == 0x01) return R(listOf(msg(z, 0x50, 0xFF)), "VISCA: IF clear", true)
        if (cat == 0x06) return when (m.u(3)) {                                      // голова
            0x01 -> if (m.size < 9) syntax(w("коротка команда руху голови", "short head move command", "короткая команда движения головы")) else {
                val vv = (m.u(4).coerceIn(1, 24)) / 24f
                val ww = (m.u(5).coerceIn(1, 20)) / 20f
                val pan = when (m.u(6)) { 1 -> -vv; 2 -> vv; else -> 0f }
                val tilt = when (m.u(7)) { 1 -> ww; 2 -> -ww; else -> 0f }
                accepted(z, PtzCmd.Drive(pan, tilt))
            }
            0x02 -> accepted(z, PtzCmd.Unsupported(w("абсолютне наведення голови", "absolute head position", "абсолютное наведение головы")))
            0x03 -> accepted(z, PtzCmd.Unsupported(w("відносне наведення голови", "relative head position", "относительное наведение головы")))
            0x04 -> accepted(z, PtzCmd.Unsupported(w("«додому» (Home): голова не повідомляє положення — користуйтеся пресетом", "Home: the head does not report its position — use a preset", "«домой» (Home): голова не сообщает положение — пользуйтесь пресетом")))
            0x05 -> accepted(z, PtzCmd.Unsupported(w("скидання голови", "head reset", "сброс головы")))
            0x06 -> absent(z, w("меню камери", "camera menu", "меню камеры"))
            else -> accepted(z, PtzCmd.Unsupported(w("команда голови %02X", "head command %02X", "команда головы %02X").format(m.u(3))))
        }
        if (cat == 0x7E && m.u(3) == 0x04 && m.size >= 6) when (m.u(4)) {
            0x17 -> {                                                                // точна швидкість зуму: 02 / 03, 0000…7FFE
                val dir = m.u(5)
                if (dir == 0) return accepted(z, PtzCmd.Zoom(0f))
                if (dir != 2 && dir != 3 || m.size < 11) return syntax(w("точна швидкість зуму", "high-resolution zoom speed", "точная скорость зума"))
                val part = (nib4(m, 6) / 32766f).coerceIn(0f, 1f); val v = part.coerceAtLeast(0.001f)
                return accepted(z, PtzCmd.Zoom(if (dir == 2) v else -v, part))
            }
            // зум у положення з точною швидкістю (0000…7FFE) або за заданий час (по 0,01 с)
            0x48 -> return if (m.size < 14) syntax(w("зум у положення зі швидкістю", "zoom to position with a speed", "зум в положение со скоростью"))
                else accepted(z, PtzCmd.ZoomTo(zoomPos(nib4(m, 9)), part = (nib4(m, 5) / 32766f).coerceIn(0f, 1f)))
            0x49 -> return if (m.size < 16) syntax(w("зум у положення за час", "zoom to position in a time", "зум в положение за время"))
                else accepted(z, PtzCmd.ZoomTo(zoomPos(nib4(m, 11)), sec = (0 until 6).fold(0) { a, k -> a * 16 + (m.u(5 + k) and 15) } / 100f))
            0x58 -> if (m.size >= 7) return if (m.u(5) and 15 == 1) accepted(z, PtzCmd.FocusOnePush) else done(z, w("автофокус: кнопку відпущено", "autofocus: the button is released", "автофокус: кнопка отпущена"))
        }
        if (cat == 0x7E) return absent(z, w("команда 7E (%s: меню, індикатор ефіру тощо)", "command 7E (%s: menu, tally etc.)", "команда 7E (%s: меню, индикатор эфира и т. п.)").format(hex(m, 3, m.size - 1, 8)))
        if (cat != 0x04) return syntax(w("категорія %02X", "category %02X", "категория %02X").format(cat))
        if (m.size < 6) return syntax(w("коротка команда камери", "short camera command", "короткая команда камеры"))
        val op = m.u(3)
        fun knob(k: CamKnob) = when (m.u(4)) {
            0x02 -> accepted(z, PtzCmd.Step(k, +1)); 0x03 -> accepted(z, PtzCmd.Step(k, -1))
            0x00 -> absent(z, k.title + w(": скидання", ": reset", ": сброс"))
            else -> syntax(k.title)
        }
        fun knobTo(k: CamKnob) = if (m.size < 9) syntax(k.title) else accepted(z, PtzCmd.SetPos(k, direct(m)))
        return when (op) {
            0x00 -> if (m.u(4) == 0x02) done(z, w("живлення: увімкнути (камера й так увімкнена)", "power on (the camera is on anyway)", "питание: включить (камера и так включена)")) else absent(z, w("вимкнення камери по Bluetooth", "switching the camera off over Bluetooth", "выключение камеры по Bluetooth"))
            0x07 -> speedOf(m.u(4))?.let { (v, part) -> accepted(z, PtzCmd.Zoom(v, part)) } ?: syntax(w("зум %02X", "zoom %02X", "зум %02X").format(m.u(4)))
            0x08 -> speedOf(m.u(4))?.let { (v, part) -> accepted(z, PtzCmd.Focus(v, part)) } ?: syntax(w("фокус %02X", "focus %02X", "фокус %02X").format(m.u(4)))
            0x38 -> when (m.u(4)) {
                0x02 -> accepted(z, PtzCmd.FocusMode(true)); 0x03 -> accepted(z, PtzCmd.FocusMode(false)); 0x10 -> accepted(z, PtzCmd.FocusMode(null))
                else -> syntax(w("режим фокуса", "focus mode", "режим фокуса"))
            }
            0x18 -> when (m.u(4)) { 0x01 -> accepted(z, PtzCmd.FocusOnePush); 0x02 -> accepted(z, PtzCmd.FocusTo(1f)); else -> accepted(z, PtzCmd.Unsupported(w("фокус: %02X", "focus: %02X", "фокус: %02X").format(m.u(4)))) }
            0x48 -> if (m.size < 8) syntax(w("фокус у положення", "focus to position", "фокус в положение")) else accepted(z, PtzCmd.FocusTo(focusPos(nib4(m, 4))))
            0x28 -> if (m.size < 9) syntax(w("ближня межа фокуса", "focus near limit", "ближняя граница фокуса")) else accepted(z, PtzCmd.FocusLimit(nib4(m, 4).let { if (it >= 0xF000) 0f else focusPos(it) }))
            0x57, 0x58, 0x11 -> { keep(m, op, 1); absent(z, lacking(op)!!) }
            0x27 -> { keep(m, op, 4); absent(z, lacking(op)!!) }
            0x0B -> when (m.u(4)) {
                0x02 -> accepted(z, PtzCmd.Iris(+1)); 0x03 -> accepted(z, PtzCmd.Iris(-1))
                0x00 -> absent(z, w("діафрагма: скидання", "iris: reset", "диафрагма: сброс"))
                else -> syntax(w("діафрагма", "iris", "диафрагма"))
            }
            0x39 -> when (m.u(4)) {
                0x00 -> accepted(z, PtzCmd.IrisAuto)
                0x03 -> done(z, w("експозиція: ручний режим", "exposure: manual mode", "экспозиция: ручной режим"))
                else -> absent(z, w("режим експозиції %02X", "exposure mode %02X", "режим экспозиции %02X").format(m.u(4)))
            }
            0x10 -> if (m.u(4) == 0x05) accepted(z, PtzCmd.WbOnePush) else accepted(z, PtzCmd.Unsupported(w("баланс білого: %02X", "white balance: %02X", "баланс белого: %02X").format(m.u(4))))
            0x35 -> when (m.u(4)) {
                0x00, 0x04 -> accepted(z, PtzCmd.WbOnePush)
                0x01 -> accepted(z, PtzCmd.WbKelvin(3200))                                  // «у приміщенні»
                0x02 -> accepted(z, PtzCmd.WbKelvin(5600))                                  // «надворі»
                0x03 -> done(z, w("баланс білого: одним натиском (чекає на кнопку)", "white balance: one push (waits for the button)", "баланс белого: одним нажатием (ждёт кнопку)"))
                0x05 -> done(z, w("баланс білого: ручний", "white balance: manual", "баланс белого: ручной"))
                else -> absent(z, w("режим балансу білого %02X", "white balance mode %02X", "режим баланса белого %02X").format(m.u(4)))
            }
            0x3F -> if (m.size < 7) syntax(w("пресет", "preset", "пресет")) else {
                val n = m.u(5)
                when (m.u(4)) {
                    0x00 -> accepted(z, PtzCmd.PresetReset(n)); 0x01 -> accepted(z, PtzCmd.PresetSet(n)); 0x02 -> accepted(z, PtzCmd.PresetRecall(n))
                    else -> syntax(w("пресет %02X", "preset %02X", "пресет %02X").format(m.u(4)))
                }
            }
            // зум у положення (4 півбайти) або зум і фокус разом (8 півбайтів)
            0x47 -> if (m.size < 9) syntax(w("зум у положення", "zoom to position", "зум в положение")) else if (m.size < 13) accepted(z, PtzCmd.ZoomTo(zoomPos(nib4(m, 4))))
                else accepted(z, PtzCmd.ZoomTo(zoomPos(nib4(m, 4))), PtzCmd.FocusTo(focusPos(nib4(m, 8))))
            0x4B -> if (m.size < 9) syntax(w("діафрагма", "iris", "диафрагма")) else accepted(z, PtzCmd.IrisTo(direct(m)))
            0x0C, 0x0D -> knob(CamKnob.GAIN)                                                // gain і «яскравість»
            0x4C, 0x4D -> knobTo(CamKnob.GAIN)
            0x0A -> knob(CamKnob.SHUTTER)
            0x4A -> knobTo(CamKnob.SHUTTER)
            0x03 -> knob(CamKnob.RGAIN)
            0x43 -> knobTo(CamKnob.RGAIN)
            0x04 -> knob(CamKnob.BGAIN)
            0x44 -> knobTo(CamKnob.BGAIN)
            0x02 -> knob(CamKnob.SHARP)
            0x42 -> knobTo(CamKnob.SHARP)
            else -> lacking(op)?.let { absent(z, it) } ?: accepted(z, PtzCmd.Unsupported(w("камера: %02X (%s)", "camera: %02X (%s)", "камера: %02X (%s)").format(op, hex(m, 3, m.size - 1, 8))))
        }
    }

    private fun inquiry(m: ByteArray, z: Int): R {
        val i = sink.info()
        fun ans(text: String, vararg v: Int) = R(listOf(msg(z, 0x50, *v, 0xFF)), w("запит: ", "asks: ", "запрос: ") + text, true, ask = true)
        fun step(text: String, v: Int) = ans(text, 0x00, 0x00, (v shr 4) and 15, v and 15)
        val cat = m.u(2); val op = m.u(3)
        return when {
            cat == 0x04 && op == 0x00 -> ans(w("живлення", "power", "питание"), 0x02)
            cat == 0x00 && op == 0x02 -> ans(w("версія", "version", "версия"), 0x00, 0x01, 0x04, 0x0F, 0x00, 0x01, 0x02)                  // Sony, модель умовна
            cat == 0x04 && op == 0x47 -> nibs(zoomCode(i.zoom)).let { ans(w("зум", "zoom", "зум"), *it) }
            // безперервних AF, AE й WB у камери немає — завжди «ручний»: тоді кнопки AUTO FOCUS / AE / AWB пульта щоразу
            // шлють «увімкнути», і кожне натискання діє
            cat == 0x04 && op == 0x38 -> ans(w("режим фокуса", "focus mode", "режим фокуса"), 0x03)
            cat == 0x04 && op == 0x48 -> nibs(focusCode(i.focus)).let { ans(w("фокус", "focus", "фокус"), *it) }
            cat == 0x04 && op == 0x28 -> nibs(focusCode(i.focusLimit)).let { ans(w("ближня межа фокуса", "focus near limit", "ближняя граница фокуса"), *it) }
            cat == 0x04 && op in AF_KEPT -> ans(lacking(op)!!, *(kept[op] ?: AF_KEPT.getValue(op)).toIntArray())
            cat == 0x7E && op == 0x7E && m.size >= 6 -> block(m.u(4), i, z)
            // стан приводу об’єктива: межі задано (3) чи ні (0), чи крутиться зараз зум
            cat == 0x7E && op == 0x04 && m.size >= 6 && m.u(4) == 0x4A -> ans(w("стан приводу зуму", "zoom drive state", "состояние привода зума"), if (i.zoomTo) 3 else 0, if (i.zoomMoving) 1 else 0, 0)
            cat == 0x04 && op == 0x4B -> step(w("діафрагма", "iris", "диафрагма"), i.iris)
            cat == 0x04 && (op == 0x4C || op == 0x4D) -> step(CamKnob.GAIN.title, i.gain)
            cat == 0x04 && op == 0x4A -> step(CamKnob.SHUTTER.title, i.shutter)
            cat == 0x04 && op == 0x43 -> step(CamKnob.RGAIN.title, i.rGain)
            cat == 0x04 && op == 0x44 -> step(CamKnob.BGAIN.title, i.bGain)
            cat == 0x04 && op == 0x42 -> step(CamKnob.SHARP.title, i.sharp)
            cat == 0x04 && op == 0x39 -> ans(w("режим експозиції", "exposure mode", "режим экспозиции"), 0x03)
            cat == 0x04 && op == 0x35 -> ans(w("режим балансу білого", "white balance mode", "режим баланса белого"), 0x05)
            cat == 0x04 && op == 0x4E -> ans(lacking(op)!!, 0x00, 0x00, 0x00, 0x07)
            cat == 0x04 && op == 0x63 -> ans(lacking(op)!!, 0x00)
            // «чи ввімкнено…» те, чого в камери немає: 01 06 33 34 3E 51 61 62 66 — KC608 питає про них по колу щосекунди
            cat == 0x04 && op in OFF -> ans("${lacking(op)} (%02X)".format(op) + w(" — вимкнено", " — off", " — выключено"), 0x03)
            cat == 0x06 && op == 0x06 -> ans(w("меню", "menu", "меню"), 0x03)
            cat == 0x06 && op == 0x10 -> ans(w("стан голови", "head status", "состояние головы"), 0x00, 0x00)
            cat == 0x06 && op == 0x11 -> ans(w("межі швидкості", "speed limits", "пределы скорости"), 0x18, 0x14)
            cat == 0x04 && op == 0x3F -> ans(w("останній пресет", "last preset", "последний пресет"), i.lastPreset and 0xFF)
            cat == 0x06 && op == 0x12 -> {
                val p = nibs(((i.panDeg * 16f).roundToInt()) and 0xFFFF); val t = nibs(((i.tiltDeg * 16f).roundToInt()) and 0xFFFF)
                ans(w("положення голови", "head position", "положение головы"), *p, *t)
            }
            else -> R(listOf(msg(z, 0x60, 0x02, 0xFF)), w("запит %02X %02X — невідомий", "asks %02X %02X — unknown", "запрос %02X %02X — неизвестный").format(cat, op), false, ask = true)
        }
    }

    // ---------------------------------------------------------------- Pelco-D (7 байтів: FF адреса кмд1 кмд2 дані1 дані2 сума)
    private fun pelcoD(d: ByteArray, len: Int, tag: String, from: String): List<ByteArray> {
        var i = 0
        while (i + 7 <= len) {
            if (d.u(i) != 0xFF) { i++; continue }
            val sum = (1..5).sumOf { d.u(i + it) } and 0xFF
            val h = hex(d, i, i + 7)
            if (sum != d.u(i + 6)) { log(tag, from, h, w("Pelco-D: неправильна контрольна сума", "Pelco-D: wrong checksum", "Pelco-D: неверная контрольная сумма"), false, false); i += 7; continue }
            val c1 = d.u(i + 2); val c2 = d.u(i + 3); val d1 = d.u(i + 4); val d2 = d.u(i + 5)
            val addr = d.u(i + 1)
            val cmds = ArrayList<PtzCmd>()
            if (c2 and 1 != 0) {                                                        // розширені команди
                when (c2) {
                    0x03 -> cmds += PtzCmd.PresetSet(d2)
                    0x05 -> cmds += PtzCmd.PresetReset(d2)
                    0x07 -> cmds += PtzCmd.PresetRecall(d2)
                    else -> cmds += PtzCmd.Unsupported(w("Pelco-D: розширена команда %02X", "Pelco-D: extended command %02X", "Pelco-D: расширенная команда %02X").format(c2))
                }
            } else {
                fun sp(v: Int) = minOf(v, 0x3F) / 63f
                val pan = (if (c2 and 0x02 != 0) 1 else if (c2 and 0x04 != 0) -1 else 0) * sp(d1)
                val tilt = (if (c2 and 0x08 != 0) 1 else if (c2 and 0x10 != 0) -1 else 0) * sp(d2)
                val zoom = if (c2 and 0x20 != 0) 0.5f else if (c2 and 0x40 != 0) -0.5f else 0f
                val focus = if (c2 and 0x80 != 0) 0.5f else if (c1 and 0x01 != 0) -0.5f else 0f
                fun mid(v: Float) = if (v == 0f) -1f else 0.5f                                  // кроку Pelco-D не передає — «звичайна» швидкість
                cmds += PtzCmd.Drive(pan, tilt); cmds += PtzCmd.Zoom(zoom, mid(zoom)); cmds += PtzCmd.Focus(focus, mid(focus))
                if (c1 and 0x02 != 0) cmds += PtzCmd.Iris(+1) else if (c1 and 0x04 != 0) cmds += PtzCmd.Iris(-1)
            }
            var ok = true; val why = StringBuilder()
            for (c in cmds) give(c)?.let { ok = false; why.append(" [").append(c.text()).append(": ").append(it).append(']') }
            log(tag, from, h, "Pelco-D №$addr: " + cmds.filter { !(it is PtzCmd.Zoom && it.v == 0f) && !(it is PtzCmd.Focus && it.v == 0f) }.joinToString(" · ") { it.text() } + why, ok, false)
            i += 7
        }
        return emptyList()                                                               // Pelco-D — односторонній
    }

    /** Блоковий запит 8x 09 7E 7E 0p: одна відповідь з усім одразу (розкладка байтів — «Block Inquiry Command» Sony). */
    private fun block(which: Int, i: PtzInfo, z: Int): R {
        val d = IntArray(13)                                                         // байти 2…14 відповіді
        when (which) {
            0x00 -> {
                nibs(zoomCode(i.zoom)).copyInto(d, 0); nibs(focusCode(i.focusLimit)).copyInto(d, 4, 0, 2); nibs(focusCode(i.focus)).copyInto(d, 6)
                val af = kept[0x57]?.first() ?: 0; val sens = kept[0x58]?.first() ?: 2
                d[11] = (af and 3 shl 3) or (if (sens == 3) 0 else 4)                // фокус — «ручний», як і в запиті 38
                d[12] = (if (i.headMoving) 4 else 0) or (if (i.focusMoving) 2 else 0) or (if (i.zoomMoving) 1 else 0)
            }
            0x01 -> {
                d[0] = i.rGain shr 4 and 15; d[1] = i.rGain and 15; d[2] = i.bGain shr 4 and 15; d[3] = i.bGain and 15
                d[4] = 0x05; d[5] = i.sharp and 15; d[6] = 0x03; d[8] = i.shutter and 31; d[9] = i.iris and 31; d[10] = i.gain and 31
            }
            0x02 -> d[0] = 0x01                                                      // живлення: увімкнено
            else -> return R(listOf(msg(z, 0x60, 0x02, 0xFF)), w("блоковий запит %02X — невідомий", "block inquiry %02X — unknown", "блочный запрос %02X — неизвестный").format(which), false, ask = true)
        }
        val what = when (which) { 0 -> w("об’єктив (одним пакетом)", "the lens (one packet)", "объектив (одним пакетом)"); 1 -> w("камера (одним пакетом)", "the camera (one packet)", "камера (одним пакетом)")
            else -> w("інше (одним пакетом)", "the rest (one packet)", "остальное (одним пакетом)") }
        return R(listOf(msg(z, 0x50, *d, 0xFF)), w("запит: ", "asks: ", "запрос: ") + what, true, ask = true)
    }

    private companion object {
        val OFF = setOf(0x01, 0x06, 0x33, 0x34, 0x3E, 0x51, 0x61, 0x62, 0x66)
        /** Налаштування автофокуса й те, що відповідає камера, поки пульт їх не змінював: режим, чутливість, проміжки, ІЧ-поправка. */
        val AF_KEPT = mapOf(0x57 to listOf(0), 0x58 to listOf(2), 0x27 to listOf(0, 5, 0, 5), 0x11 to listOf(0))
    }
}
