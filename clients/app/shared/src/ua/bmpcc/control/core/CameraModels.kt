// Бібліотека моделей камер: межі налаштувань кожної моделі — з ОФІЦІЙНИХ посібників Blackmagic Design (побажання:
// «все данные спецификаций совместимых камер бери из официальных документаций — при соединении камеры определяй ее
// модель и подставляй под нее все настройки и значения»). Модель — з того, що камера повідомляє (model); не впізнали —
// загальні межі протоколу (verified = false, у вікні «межі моделі не перевірено»).
// Межі об’єктива (діафрагма) — окремо: їх програма визначає при підключенні (Bridge.irisProbe) і пам’ятає для об’єктива.
// Витримка додатково обмежена кадровою частотою: довше за один кадр не буває (при 30p — не довше 1/30).
//
// Джерела (documents.blackmagicdesign.com/UserManuals/…, сторінки PDF; звірено з текстом посібників 01.12.2026):
//  [P] BlackmagicPocketCinemaCameraManual.pdf, березень 2025 — Pocket 4K / 6K G2 / 6K Pro: ISO 100–25 600 кроком 1/3
//      (с. 36, 54–56; рідні 400 і 3200), кут 5–360° (с. 52), баланс крок 50 K (с. 57), відтінок −50…+50 (с. 57),
//      Bluetooth (с. 89), назви моделі «Pocket Cinema Camera 4K / 6K» (с. 157), межі протоколу (с. 162).
//  [C] BlackmagicCinemaCameraManual.pdf, липень 2026 — Cinema Camera 6K: ISO 100–25 600 (с. 43, 66), кут 5–360° (с. 63).
//  [X] BlackmagicPYXISManual.pdf, серпень 2026 — PYXIS 6K: як Pocket (с. 45, 68, 71); PYXIS 12K: рідне 800, у графіках
//      125–3200 (с. 25).
//  [M] BlackmagicURSAMiniManual.pdf, березень 2025 — URSA Mini Pro 12K: ISO 125–3200; 4.6K G2: 200–3200 (с. 36, 66);
//      кут 11,25–360° (с. 87).
//  [B] BlackmagicURSABroadcastG2Manual.pdf, листопад 2025 — підсилення −12…+36 dB кроком 1/3 ступеня (с. 62, 86; ISO
//      не вказано), кут 11,25–360° (с. 83), назва «URSA Broadcast G2» (с. 418).
//  [U] BlackmagicURSACineManual.pdf, вересень 2026 — URSA Cine 12K LF / 17K 65: ISO 200–3200 (с. 70, 98), кут 11,2–360°.
//  Межі протоколу (усі посібники, група 1): баланс 2500–10000 K, відтінок −50…+50, витримка від частоти кадрів до
//  1/5000. Кадрові частоти проєкту в усіх: 23,98 / 24 / 25 / 29,97 / 30 / 50 / 59,94 / 60.
//  ND (вбудований): Pocket 6K Pro — прозорий, 2, 4, 6 ступенів ([P] с. 61; у 4K і 6K G2 немає — назва моделі в них
//  спільна з 6K Pro, тож рядок ND показуємо, лише коли камера сама повідомляє 1.16); URSA Broadcast G2 — 1/4…1/64
//  (= 2/4/6); URSA Mini Pro і URSA Cine — 0,6…1,8 (= 2/4/6); Cinema Camera 6K і PYXIS — без вбудованого ND.
//  Найбільша частота сенсора: Pocket 4K/6K, Cinema 6K, PYXIS 6K — 120; PYXIS 12K — 112; URSA Cine 17K — 170,
//  12K LF — 240 (кроп B4); URSA Broadcast G2 — 150 (HD); URSA Mini Pro — у витягу немає (240 протоколу).
//  Чого в посібниках НЕМАЄ: меж балансу в меню (лише протокол 2500–10000), діапазону витримки для Pocket/PYXIS/Cine.
// Межі підключеної камери — з моста (GET /api/limits; побажання: «данные об объективе считываются из камеры… при
// запуске, так же и пределы всех показаний, если это позволяет протокол, остальное берётся из собственной базы,
// сравнивая модель камеры с базой»). База моделей (офіційні посібники Blackmagic, джерела й сторінки) і визначення меж
// діафрагми об’єктива живуть у мості (src/camera_models.cpp) — одні на веб, програми й екран плати.
package ua.bmpcc.control.core

data class CamModel(
    val id: String = "p4k",
    val title: String = "Pocket Cinema Camera 4K",
    val iso: List<Int> = ISO_THIRDS,     // доступні ISO (порожньо — камера працює підсиленням, gain)
    val gain: List<Int> = emptyList(),   // підсилення, dB (URSA Broadcast G2)
    val kelvinMin: Int = 2500, val kelvinMax: Int = 10000, val kelvinStep: Int = 50,
    val tintMin: Int = -50, val tintMax: Int = 50,
    val shutterMin: Int = 24,            // найдовша витримка 1/x = кадрова частота (довше кадру не буває)
    val shutterMax: Int = 5000,
    val angleMin: Double = 5.0, val angleMax: Double = 360.0,
    val fps: List<Int> = listOf(24, 25, 30, 50, 60),
    val sensorFpsMax: Int = 240,
    val nd: List<Double> = emptyList(),
    val verified: Boolean = true,        // з офіційного посібника (false — невідома модель, межі протоколу)
    // об’єктив (з камери): назва, фокусна, межі AV (відкрита/закрита), визначено чи ні, визначається зараз
    val lensName: String = "", val focal: Int = 0,
    val avLo: Double = 3.0, val avHi: Double = 8.92,
    val lensKnown: Boolean = false, val lensProbing: Boolean = false,
    val rev: Long = 0,
) {
    companion object {
        val ISO_THIRDS = listOf(100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000,
            6400, 8000, 10000, 12800, 16000, 20000, 25600)
        /** Відповідь моста /api/limits → межі. */
        fun fromJson(b: Map<String, Any?>): CamModel {
            fun ints(k: String) = b[k].arr().mapNotNull { (it as? Double)?.toInt() }
            val kel = ints("kelvin"); val tint = ints("tint"); val sh = ints("shutter")
            val ang = b["angle"].arr().mapNotNull { it as? Double }
            val lens = b["lens"].obj(); val av = lens["av"].arr().mapNotNull { it as? Double }
            return CamModel(
                id = b.str("id"), title = b.str("title"), iso = ints("iso"), gain = ints("gain"),
                kelvinMin = kel.getOrElse(0) { 2500 }, kelvinMax = kel.getOrElse(1) { 10000 }, kelvinStep = kel.getOrElse(2) { 50 },
                tintMin = tint.getOrElse(0) { -50 }, tintMax = tint.getOrElse(1) { 50 },
                shutterMin = sh.getOrElse(0) { 24 }, shutterMax = sh.getOrElse(1) { 5000 },
                angleMin = ang.getOrElse(0) { 5.0 }, angleMax = ang.getOrElse(1) { 360.0 },
                fps = ints("fps").ifEmpty { listOf(24, 25, 30, 50, 60) }, sensorFpsMax = (b.num("sensorFpsMax") ?: 240.0).toInt(),
                nd = b["nd"].arr().mapNotNull { it as? Double }, verified = b.bool("verified"),
                lensName = lens.str("name"), focal = (lens.num("focal") ?: 0.0).toInt(),
                avLo = av.getOrElse(0) { 3.0 }, avHi = av.getOrElse(1) { 8.92 },
                lensKnown = lens.bool("known"), lensProbing = lens.bool("probing"), rev = (b.num("rev") ?: 0.0).toLong(),
            )
        }
    }
}

/** Межі поля параметра для ЦІЄЇ камери: модель (офіційні посібники) поверх меж протоколу — для всіх редакторів
 *  (швидкі налаштування, «Зйомка», «Експерт»). Повертає поле з min/max/step в одиницях поля для людини (як у F) і,
 *  якщо відомо, перелік допустимих значень (у тих самих одиницях). */
fun Bridge.fieldFor(p: P, i: Int): Pair<F, List<Double>?> {
    val f = p.fields.getOrNull(i) ?: return (p.fields.firstOrNull() ?: F(K.INT, T("?"))) to null
    val m = camModel
    fun lim(min: Number, max: Number, step: Number? = f.step) = f.copy(min = min.toDouble(), max = max.toDouble(), step = step?.toDouble())
    return when ("${p.cat}.${p.param}:$i") {
        "1.14:0" -> if (m.iso.isNotEmpty()) lim(m.iso.first(), m.iso.last()) to m.iso.map { it.toDouble() } else f to null
        "1.13:0" -> if (m.gain.isNotEmpty()) lim(m.gain.first(), m.gain.last(), 2) to m.gain.map { it.toDouble() } else f to null
        "1.2:0" -> lim(m.kelvinMin, m.kelvinMax, m.kelvinStep) to null
        "1.2:1" -> lim(m.tintMin, m.tintMax, 1) to null
        "1.11:0" -> lim(m.angleMin, m.angleMax) to null
        "1.12:0" -> lim(shutterMin(), m.shutterMax, 1) to null
        "1.9:0" -> lim(m.fps.first(), m.fps.last()) to m.fps.map { it.toDouble() }
        "1.9:1" -> lim(f.min ?: 0.0, m.sensorFpsMax) to null
        "1.16:0" -> if (m.nd.isNotEmpty()) lim(m.nd.first(), m.nd.last()) to m.nd else f to null
        else -> f to null
    }
}
