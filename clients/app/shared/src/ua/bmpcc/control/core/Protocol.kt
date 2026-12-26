// Blackmagic Camera Control Protocol (той самий формат, що SDI Camera Control v1.6.2; ним же камера говорить по
// Bluetooth через міст). Пакет: [dest][len][0][0] [cat][param][type][op][data…] + добивка нулями до 4 байт.
package ua.bmpcc.control.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// ---- Текст трьома мовами (uk — основна)
enum class Lang(val code: String, val short: String) { UK("uk", "UA"), RU("ru", "RU"), EN("en", "EN") }

data class T(val uk: String, val en: String = uk, val ru: String = uk) {
    operator fun invoke(l: Lang): String = when (l) { Lang.UK -> uk; Lang.EN -> en; Lang.RU -> ru }
}

// ---- Опис параметрів
enum class K { RANGE, ENUM, BOOL, FLAGS, INT, TEXT }

data class F(
    val k: K, val name: T,
    val min: Double? = null, val max: Double? = null, val step: Double? = null,
    val unit: String? = null, val dec: Int? = null, val def: Double? = null, val scale: Double? = null,
    val fnumber: Boolean = false, val spring: Boolean = false, val hidden: Boolean = false,
    val options: List<Pair<Int, T>> = emptyList(), val bits: List<Pair<Int, T>> = emptyList(),
)

data class P(
    val cat: Int, val param: Int, val name: T, val type: Int, val d: T,
    val action: Boolean = false, val danger: Boolean = false, val readonly: Boolean = false,
    val inferred: Boolean = false, val boolVoid: Boolean = false, val special: String? = null,
    val fields: List<F> = emptyList(),
) { val key get() = "$cat.$param" }

data class Compat(val name: String, val re: Regex, val status: String, val note: T)
data class Group(val name: T, val keys: List<String>, val grid: Boolean = false)
data class Section(val id: String, val name: T, val groups: List<Group>)

object Ty { const val VOID = 0; const val I8 = 1; const val I16 = 2; const val I32 = 3; const val I64 = 4; const val STR = 5; const val FIX = 128 }

val PARAM_BY_KEY: Map<String, P> by lazy { PARAMS.associateBy { it.key } }
fun compatFor(model: String): Compat? = COMPAT.firstOrNull { it.re.containsMatchIn(model) }

// ---- Значення: числа (Double) або рядок
sealed interface Vals { val size: Int }
data class Nums(val v: List<Double>) : Vals { override val size get() = v.size; operator fun get(i: Int) = v.getOrNull(i) }
data class Str(val s: String) : Vals { override val size get() = 1 }

private fun elem(type: Int) = when (type) { Ty.I8 -> 1; Ty.I16, Ty.FIX -> 2; Ty.I32 -> 4; Ty.I64 -> 8; else -> 0 }

fun encodeValues(type: Int, values: Vals): ByteArray {
    // порожній рядок камера не помічає — поле стирає лише нульовий байт (жива Pocket 4K, 25.12.2026)
    if (type == Ty.STR) return ((values as? Str)?.s ?: "").ifEmpty { "\u0000" }.toByteArray(Charsets.UTF_8)
    val v = (values as? Nums)?.v ?: emptyList()
    if (type == Ty.VOID) return if (v.isNotEmpty()) byteArrayOf(if (v[0] != 0.0) 1 else 0) else ByteArray(0)
    val size = elem(type)
    val bb = ByteBuffer.allocate(size * v.size).order(ByteOrder.LITTLE_ENDIAN)
    for (x in v) when (type) {
        Ty.I8 -> bb.put(x.roundToInt().coerceIn(-128, 127).toByte())
        Ty.I16 -> { var r = x.roundToInt(); if (r > 32767) r -= 65536; bb.putShort(r.coerceIn(-32768, 32767).toShort()) }
        Ty.I32 -> bb.putInt(x.roundToLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt())
        Ty.I64 -> bb.putLong(x.roundToLong())
        Ty.FIX -> bb.putShort((x * 2048).roundToInt().coerceIn(-32768, 32767).toShort())
    }
    return bb.array()
}

fun decodeValues(type: Int, b: ByteArray): Vals {
    if (type == Ty.STR) return Str(b.toString(Charsets.UTF_8).trimEnd('\u0000'))
    if (type == Ty.VOID) return Nums(if (b.isNotEmpty()) listOf(if (b[0] != 0.toByte()) 1.0 else 0.0) else emptyList())
    val size = elem(type)
    if (size == 0) return Nums(b.map { (it.toInt() and 0xFF).toDouble() })
    val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
    return Nums(List(b.size / size) {
        when (type) {
            Ty.I8 -> bb.get().toDouble()
            Ty.I16 -> bb.short.toDouble()
            Ty.I32 -> bb.int.toDouble()
            Ty.I64 -> bb.long.toDouble()
            else -> bb.short / 2048.0
        }
    })
}

fun encodePacket(cat: Int, param: Int, type: Int, op: Int = 0, data: ByteArray = ByteArray(0), dest: Int = 255): ByteArray {
    require(data.size <= 56) { "payload too long" }
    val cmdLen = 4 + data.size
    var total = 4 + cmdLen
    while (total % 4 != 0) total++
    val out = ByteArray(total)
    out[0] = dest.toByte(); out[1] = cmdLen.toByte(); out[4] = cat.toByte(); out[5] = param.toByte(); out[6] = type.toByte(); out[7] = op.toByte()
    data.copyInto(out, 8)
    return out
}

data class Cmd(val cat: Int, val param: Int, val type: Int, val op: Int, val data: ByteArray)

fun parseStream(b: ByteArray): List<Cmd> {
    val out = ArrayList<Cmd>()
    var pos = 0
    while (pos + 4 <= b.size) {
        val len = b[pos + 1].toInt() and 0xFF
        if (pos + 4 + len > b.size) break
        if (b[pos + 2].toInt() == 0 && len >= 4) {
            out += Cmd(b[pos + 4].toInt() and 0xFF, b[pos + 5].toInt() and 0xFF, b[pos + 6].toInt() and 0xFF, b[pos + 7].toInt() and 0xFF, b.copyOfRange(pos + 8, pos + 4 + len))
        }
        var total = 4 + len
        while (total % 4 != 0) total++
        pos += total
    }
    return out
}

fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
fun hexBytes(s: String): ByteArray {
    val c = s.filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
    return ByteArray(c.length / 2) { c.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

// ---- Перетворення
fun fnumberFromAV(av: Double) = 2.0.pow(av / 2)
fun avFromFnumber(f: Double) = 2 * ln(f) / ln(2.0)
fun fieldToUi(f: F, raw: Double) = if (f.fnumber) fnumberFromAV(raw) else if (f.scale != null) raw / f.scale else raw
fun fieldFromUi(f: F, ui: Double) = if (f.fnumber) avFromFnumber(ui) else if (f.scale != null) (ui * f.scale).roundToInt().toDouble() else ui

fun bcdToString(n: Long, groups: Int = 4): String = "%0${groups * 2}x".format(n and 0xFFFFFFFFL).chunked(2).joinToString(":")
fun toBcd(digits: String): Long = digits.toLong(16)

// Таймкод (4 байти BCD); порядок байтів не задокументований — беремо правдоподібний. Pocket 4K шле ff0800ff = «немає».
fun decodeTimecode(hex: String?): String? {
    if (hex == null || hex.length < 8) return null
    val b = hexBytes(hex).take(4).map { it.toInt() and 0xFF }
    for (c in listOf(listOf(b[3], b[2], b[1], b[0]), b)) {
        val v = c.map { (it shr 4) * 10 + (it and 15) }
        if ((c[0] shr 4) < 10 && (c[0] and 15) < 10 && v[0] < 24 && v[1] < 60 && v[2] < 60) return c.joinToString(":") { "%02x".format(it) }
    }
    return null
}
