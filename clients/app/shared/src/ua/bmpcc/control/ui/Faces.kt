package ua.bmpcc.control.ui

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

// Обличчя для фокуса (08.12.2026). Тут спільне: що таке знайдене обличчя, як вибрати те, на яке натиснули, і як не
// переплутати його з сусіднім на наступному пошуку. Шукає саме обличчя система (Mac: Vision у помічнику захоплення);
// програма лише знає, ДЕ обличчя в кадрі, — хто це, вона не визначає.

/** Обличчя на кадрі: центр — у частках кадру, [w] і [h] — у частках ВИСОТИ кадру (як у [Roi]). */
data class Face(val cx: Float, val cy: Float, val w: Float, val h: Float)

/**
 * Один пошук облич. [n] росте з кожним результатом, [at] — коли він прийшов (System.nanoTime); [forX], [forY] — де було
 * обличчя, за яким стежили, коли кадр віддали на пошук (NaN — ні за ким): результат трохи запізнюється, людина тим часом
 * відходить. [asked] — коли той кадр віддали.
 */
class Faces(val list: List<Face>, val n: Long, val at: Long, val forX: Float = Float.NaN, val forY: Float = Float.NaN, val asked: Long = at) {
    fun fresh(ms: Long): Boolean = System.nanoTime() - at < ms * 1_000_000L
}

/**
 * Пошук облич. Відео його ніколи не чекає: [offer] бере кадр (копіює собі) лише коли пошук вільний і минуло досить часу.
 * [x], [y], [size] — обличчя, за яким стежать (size = 0 — ні за ким): навколо нього шукають пильніше.
 */
interface FaceFinder {
    fun offer(bgra: ByteArray, w: Int, h: Int, rowBytes: Int, x: Float, y: Float, size: Float)
    val latest: Faces?
    fun close()
}

object FacePick {
    private const val NEAR = 0.08f                    // «поруч із натисканням» — у частках висоти кадру

    private fun dist(f: Face, x: Float, y: Float, aspect: Float) = hypot((f.cx - x) * aspect, f.cy - y)

    /** Обличчя під точкою ([x], [y] — частки кадру) чи зовсім поруч; null — тут обличчя немає. [aspect] — ширина / висота кадру. */
    fun at(list: List<Face>, x: Float, y: Float, aspect: Float): Face? {
        val under = list.filter { abs(x - it.cx) * aspect <= it.w * 0.75f && abs(y - it.cy) <= it.h * 0.75f }
        return under.ifEmpty { list.filter { dist(it, x, y, aspect) <= max(NEAR, it.h * 1.5f) } }.minByOrNull { dist(it, x, y, aspect) }
    }

    /** Те саме обличчя на новому кадрі: найближче до місця, де воно було (не далі за [reach]), і схожого розміру. */
    fun same(list: List<Face>, x: Float, y: Float, size: Float, aspect: Float, reach: Float): Face? =
        list.filter { it.h >= size / 1.8f && it.h <= size * 1.8f && dist(it, x, y, aspect) <= reach }.minByOrNull { dist(it, x, y, aspect) }

    /** Де в рамці обличчя міряти різкість: очі, ніс, рот — без волосся й тла по краях (клітини [ObjectFinder.MASK]²). */
    val MASK: BooleanArray = BooleanArray(ObjectFinder.MASK * ObjectFinder.MASK) { i ->
        val u = (i % ObjectFinder.MASK + 0.5f) / ObjectFinder.MASK
        val v = (i / ObjectFinder.MASK + 0.5f) / ObjectFinder.MASK
        u > 0.15f && u < 0.85f && v > 0.15f && v < 0.8f
    }
}
