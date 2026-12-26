package ua.bmpcc.control.ui

/**
 * Шумодав картинки у вікні програми (06.12.2026, «додати шумодав для зображення»).
 *
 * У камери Pocket 4K (по Bluetooth) шумодава немає, у картах захоплення — теж, тож він програмний, на процесорі (без
 * відеокарти). Рекурсивний у часі й такий, що враховує рух: кожен піксель змішується з уже очищеним попереднім кадром, а
 * вага залежить від різниці між кадрами. Шум (малі різниці від кадру до кадру) усереднюється, рух і краї (великі
 * різниці) беруться з нового кадру як є — без «шлейфів». Вага рахується для всього пікселя (найбільша різниця за каналами
 * B, G, R), тож на краях рухомого предмета колір не розходиться.
 *
 * Поріг руху не фіксований, а від самого шуму: з нижньої чверті різниць рідких пікселів кожного кадру оцінюється, яка різниця
 * ще «шум» (у темряві на великому ISO вона більша, на чистій картинці — менша), і поріг = кілька таких одиниць. Сильніший рівень
 * — більший поріг і більша частка попереднього кадру. Якщо майже вся картинка змінилася (поворот голови, зміна сцени) —
 * кадр іде як є.
 *
 * Працює лише на показі у вікні. Сигнал, що роздається по NDI (сплітер), не змінюється: це чесна «чиста» картинка
 * для ефіру. Кадр — BGRA, рядки щільно (rowBytes = ширина·4), правиться на місці.
 */
class TemporalDenoise {
    private var prev = ByteArray(0)
    private var w = 0
    private var h = 0
    private var lvl = 0
    private var sigma = -1.0                          // оцінка «розкиду шумової різниці» (рівнів із 255), згладжена в часі
    private val hist = IntArray(256)
    private val lut = IntArray(256)                   // вага попереднього кадру (0…255) за різницею

    /** Скільки відсотків ваги попереднього кадру застосовано в середньому в останньому кадрі (для перевірки). */
    var lastSigma = 0.0; private set
    var lastThreshold = 0; private set

    fun reset() { prev = ByteArray(0); w = 0; h = 0; lvl = 0; sigma = -1.0 }

    /** level 0 — вимкнено (попередній кадр забувається); 1…3 — слабкий, середній, сильний. */
    fun apply(px: ByteArray, width: Int, height: Int, rowBytes: Int, level: Int) {
        if (level !in 1..3) { if (lvl != 0) reset(); return }
        val n = width * height * 4
        if (rowBytes != width * 4 || px.size < n) return
        val p = prev
        if (width != w || height != h || level != lvl || p.size != n) {      // початок, інший розмір чи рівень — спершу беремо кадр як є
            if (p.size != n) prev = ByteArray(n)
            System.arraycopy(px, 0, prev, 0, n)
            w = width; h = height; lvl = level; sigma = -1.0
            return
        }

        // 1. Скільки шуму: нижня чверть |різниці| зеленого каналу в рідких пікселях (p25 модуля нормального розподілу = 0,3186σ)
        java.util.Arrays.fill(hist, 0)
        var cnt = 0
        var s = 4 * 7
        while (s < n) { val d = (px[s + 1].toInt() and 255) - (p[s + 1].toInt() and 255); hist[if (d < 0) -d else d]++; cnt++; s += 4 * 61 }
        var acc = 0; var q = 0
        while (q < 255 && acc + hist[q] < cnt / 4) { acc += hist[q]; q++ }
        val est = (q + 0.5) / 0.3186
        if (est > MOTION) {                                                  // змінилась майже вся картинка — це рух, а не шум
            System.arraycopy(px, 0, p, 0, n)
            return
        }
        sigma = if (sigma < 0) est else sigma * 0.8 + est * 0.2
        val sg = sigma.coerceIn(1.2, 12.0)

        // 2. Поріг і вага: до t0 — повна частка попереднього кадру A, від t0 до t — спадає до нуля
        val t = (KT[level] * sg).toInt().coerceIn(4, 60)
        val t0 = t * 6 / 10
        val a = A[level]
        for (d in 0..255) lut[d] = if (d <= t0) a else if (d >= t) 0 else (t - d) * a / (t - t0)
        lastSigma = sg; lastThreshold = t

        val parts = PAR
        if (parts <= 1 || n < 1 shl 20) { run(px, p, 0, n, t); return }
        // кадр ділиться на рівні смуги: пікселі незалежні, тож різні потоки не заважають один одному
        val step = ((n / parts) + 3) and 3.inv()
        val jobs = ArrayList<java.util.concurrent.Future<*>>(parts)
        for (k in 1 until parts) { val from = k * step; if (from < n) jobs += POOL.submit { run(px, p, from, minOf(n, from + step), t) } }
        run(px, p, 0, minOf(n, step), t)
        for (j in jobs) j.get()
    }

    private fun run(px: ByteArray, p: ByteArray, from: Int, to: Int, t: Int) {
        val lut = lut
        var i = from
        while (i < to) {
            val cb = px[i].toInt() and 255
            val cg = px[i + 1].toInt() and 255
            val cr = px[i + 2].toInt() and 255
            val db = cb - (p[i].toInt() and 255)
            val dg = cg - (p[i + 1].toInt() and 255)
            val dr = cr - (p[i + 2].toInt() and 255)
            val d = maxOf(if (db < 0) -db else db, if (dg < 0) -dg else dg, if (dr < 0) -dr else dr)
            if (d >= t) {                                                   // рух чи край: беремо новий кадр
                p[i] = px[i]; p[i + 1] = px[i + 1]; p[i + 2] = px[i + 2]
            } else {                                                        // шум: підмішуємо попередній
                val wgt = lut[d]
                val ob = (cb - ((db * wgt + 128) shr 8)).toByte()
                val og = (cg - ((dg * wgt + 128) shr 8)).toByte()
                val or = (cr - ((dr * wgt + 128) shr 8)).toByte()
                px[i] = ob; px[i + 1] = og; px[i + 2] = or
                p[i] = ob; p[i + 1] = og; p[i + 2] = or
            }
            i += 4
        }
    }

    companion object {
        private const val MOTION = 18.0                           // оцінка вище — майже всі пікселі змінились: кадр без обробки
        private val PAR = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)      // потоків на кадр
        private val POOL by lazy {
            java.util.concurrent.Executors.newFixedThreadPool(PAR) { r -> Thread(r, "bmpcc-nr").apply { isDaemon = true } }
        }
        private val KT = doubleArrayOf(0.0, 2.8, 3.4, 4.0)        // поріг різниці в одиницях шуму: слабкий, середній, сильний
        private val A = intArrayOf(0, 128, 179, 217)              // найбільша частка попереднього кадру, у 1/256: 0,50 / 0,70 / 0,85
    }
}
