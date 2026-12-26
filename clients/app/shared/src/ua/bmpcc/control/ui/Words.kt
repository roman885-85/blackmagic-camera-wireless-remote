// Показання камери зрозумілими словами (побажання 23.12.2026: «S 1 T 61 — значения и назначения не понятны»):
// живлення, картка, відстань фокуса.
package ua.bmpcc.control.ui

import ua.bmpcc.control.core.Bridge
import ua.bmpcc.control.core.Lang
import ua.bmpcc.control.core.Nums
import java.util.Locale
import kotlin.math.roundToInt

/** Дробове число мовою програми: українською й російською — з комою. */
fun dec(v: Double, digits: Int = 1): String = "%.${digits}f".format(Locale.ROOT, v).let { if (Ui.lang == Lang.EN) it else it.replace('.', ',') }

private val MM = Regex("""^(\d+(?:[.,]\d+)?)\s*mm$""", RegexOption.IGNORE_CASE)

/** Відстань фокуса з 12.12 («1108mm», «Inf») → «1,11 м», «35 см», «∞». Чого не впізнали — показуємо, як є. */
fun focusDistance(raw: String?): String? {
    val t = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (t.startsWith("inf", ignoreCase = true)) return "∞"
    val mm = MM.find(t)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull() ?: return t
    return when {
        mm < 995 -> dec(mm / 10).removeSuffix(".0").removeSuffix(",0") + "\u00A0" + s("u_cm")
        mm < 9950 -> dec(mm / 1000, 2) + "\u00A0" + s("u_m")
        else -> "${(mm / 1000).roundToInt()}\u00A0" + s("u_m")
    }
}

/** 9.0 — [напруга мВ, заряд %, прапорці]; біт 1 прапорців — зовнішнє живлення (на справжній Pocket 4K це сходиться з «AC» на її екрані). */
class Power(val volts: Double, val percent: Int, val mains: Boolean)
fun Bridge.power(): Power? {
    val v = vals(9, 0) as? Nums ?: return null
    if (v.size < 2) return null
    return Power((v[0] ?: 0.0) / 1000, (v[1] ?: 0.0).toInt(), ((v[2] ?: 0.0).toInt() and 2) != 0)
}

/** 9.1 — стан кожного гнізда носія: 0 — порожнє, 1 — готове. Камера цього ще не повідомила — null. */
private fun Bridge.slots(): List<Int>? = (vals(9, 1) as? Nums)?.v?.map { it.toInt() }?.takeIf { it.isNotEmpty() }
fun Bridge.noCard(): Boolean = slots()?.all { it == 0 } == true
fun Bridge.cardReady(): Boolean = slots()?.any { it == 1 } == true
