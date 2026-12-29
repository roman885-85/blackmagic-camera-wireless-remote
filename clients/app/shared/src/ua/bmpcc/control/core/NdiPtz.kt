// NDI PTZ: PTZ-пульт (Fomako KC608 Pro та інші, що вміють NDI) знаходить джерело NDI нашої програми, бачить його картинку й
// керує ним як PTZ-камерою — без VISCA і без RTSP. Команди пульт шле самим джерелом NDI (у бібліотеці NDI це recv_ptz_*): XML
// «<ntk_ptz_… />» у метаданих. Помічник Mac (native/mac/bmpcc-capture.mm) оголошує джерело PTZ-камерою (<ndi_capabilities
// ntk_ptz="true"/>) і віддає програмі кожну команду як є; тут — розбір у ті самі [PtzCmd], що й для VISCA (їх виконує
// ui/PtzLink.kt). Формат перевірено на бібліотеці NDI 6.1.1 (петля «відправник ↔ приймач», 06.12.2026) і за документацією
// https://docs.ndi.video/all/developing-with-ndi/ndi-metadata/ptz-and-control-messages
//
//   ntk_ptz_pan_tilt_speed pan_speed tilt_speed   −1…1; pan: −1 праворуч, +1 ЛІВОРУЧ (так у NDI, навпаки до «pan» нижче); tilt: +1 вгору
//   ntk_ptz_zoom_speed zoom_speed                 −1 віддалити, +1 наблизити
//   ntk_ptz_focus mode="auto"                     автофокус; mode="manual" distance 0…1 (0 — нескінченність, 1 — найближче)
//   ntk_ptz_focus_speed mode="manual" distance    швидкість (поле зветься distance): +1 — ближче, −1 — далі
//   ntk_ptz_store_preset index / ntk_ptz_recall_preset index [speed]   пам’ять 0…99 (у голови 10 банків)
//   ntk_ptz_white_balance mode=auto|indoor|outdoor|one_shot|manual [red blue]
//   ntk_ptz_exposure mode=auto|manual [value (діафрагма) gain shutter]  0…1
//   ntk_ptz_zoom zoom                             зум у положення 0…1 (0 — найближче, 1 — найширше) — коли зум крутить FZ-1 і межі задано
//   ntk_ptz_pan_tilt pan tilt                     абсолютне положення голови — не робимо
// Зворотного каналу (положення, стан) у NDI PTZ немає: пульт лише посилає команди; картинку він бере з самого відео NDI.
package ua.bmpcc.control.core

import kotlin.math.roundToInt

/** Слухач помічника NDI: команди пульта (XML як прийшов) і стан нашого джерела. Викликається з потоків читання. */
interface NdiPtzListener {
    fun command(xml: String)
    /** name — повна назва джерела в мережі («МАШИНА (BMPCC Control)»), receivers — скільки приймачів підключено, error — код помилки чи порожньо. */
    fun state(name: String, receivers: Int, error: String)
}

/** Що вміє система щодо NDI PTZ (Mac: помічник bmpcc-capture; на Windows і Android — нічого). */
interface NdiPtzBackend {
    val available: Boolean
    /** Увімкнути (on) чи вимкнути джерело NDI для пульта; слухач отримує команди й стан. */
    fun configure(on: Boolean, listener: NdiPtzListener?)
}

object NdiPtzHost { @Volatile var backend: NdiPtzBackend? = null }

object NdiPtz {
    /** flipPan / flipTilt — пульт чи камера NDI вважають напрям навпаки до документації: переверніть. */
    data class Opts(val flipPan: Boolean = false, val flipTilt: Boolean = false)

    private val element = Regex("""<\s*(ntk_ptz\w*)((?:\s+\w+\s*=\s*"[^"]*")*)\s*/?>""")
    private val attribute = Regex("""(\w+)\s*=\s*"([^"]*)"""")

    /** Усе, що в повідомленні: зазвичай один елемент, але розбираємо й кілька підряд. */
    fun parse(xml: String, o: Opts = Opts()): List<PtzCmd> = element.findAll(xml).map { m ->
        map(m.groupValues[1], attribute.findAll(m.groupValues[2]).associate { it.groupValues[1] to it.groupValues[2] }, o)
    }.toList()

    private fun num(a: Map<String, String>, k: String): Float? = a[k]?.toFloatOrNull()?.takeIf { it.isFinite() }

    /** Червоний і синій підсилювачі «вручну» (0…1) → колірна температура: більше червоного — тепліше (вища K на камері). Наближено. */
    fun kelvinFromRb(red: Float, blue: Float): Int {
        val t = (red - blue).coerceIn(-1f, 1f)
        val k = if (t >= 0) 5600f + t * 4400f else 5600f + t * 3100f
        return (k / 50f).roundToInt() * 50
    }

    private fun map(name: String, a: Map<String, String>, o: Opts): PtzCmd {
        fun bad() = PtzCmd.Unsupported(w("NDI: не розібрано «$name»", "NDI: cannot read “$name”", "NDI: не разобрано «$name»"))
        return when (name) {
            "ntk_ptz_pan_tilt_speed" -> {
                val p = num(a, "pan_speed"); val t = num(a, "tilt_speed")
                if (p == null || t == null) bad()
                else PtzCmd.Drive((if (o.flipPan) p else -p).coerceIn(-1f, 1f), (if (o.flipTilt) -t else t).coerceIn(-1f, 1f))
            }
            "ntk_ptz_zoom_speed" -> num(a, "zoom_speed")?.let { PtzCmd.Zoom(it.coerceIn(-1f, 1f)) } ?: bad()
            "ntk_ptz_focus" -> when (a["mode"]) {
                "auto" -> PtzCmd.FocusOnePush
                "manual" -> num(a, "distance")?.let { PtzCmd.FocusTo(1f - it.coerceIn(0f, 1f)) } ?: bad()
                else -> bad()
            }
            "ntk_ptz_focus_speed" -> num(a, "distance")?.let { PtzCmd.Focus(-it.coerceIn(-1f, 1f)) } ?: bad()
            "ntk_ptz_store_preset" -> a["index"]?.toIntOrNull()?.let { PtzCmd.PresetSet(it) } ?: bad()
            "ntk_ptz_recall_preset" -> a["index"]?.toIntOrNull()?.let { PtzCmd.PresetRecall(it) } ?: bad()
            "ntk_ptz_white_balance" -> when (a["mode"]) {
                "auto", "one_shot" -> PtzCmd.WbOnePush
                "indoor" -> PtzCmd.WbKelvin(3200)
                "outdoor" -> PtzCmd.WbKelvin(5600)
                "manual" -> { val r = num(a, "red"); val b = num(a, "blue"); if (r == null || b == null) bad() else PtzCmd.WbKelvin(kelvinFromRb(r, b)) }
                else -> bad()
            }
            "ntk_ptz_exposure" -> when (a["mode"]) {
                "auto" -> PtzCmd.IrisAuto
                "manual" -> { val v = num(a, "value"); val g = num(a, "gain"); val s = num(a, "shutter")
                    if (v == null && g == null && s == null) bad() else PtzCmd.ExposureTo(v?.coerceIn(0f, 1f), g?.coerceIn(0f, 1f), s?.coerceIn(0f, 1f)) }
                else -> bad()
            }
            "ntk_ptz_pan_tilt" -> PtzCmd.Unsupported(w("NDI: абсолютне наведення голови", "NDI: absolute head position", "NDI: абсолютное наведение головы") + " (pan ${a["pan"] ?: "?"}, tilt ${a["tilt"] ?: "?"})")
            // 0 — найближче, 1 — найширше (Processing.NDI.Recv.ex.h)
            "ntk_ptz_zoom" -> num(a, "zoom")?.let { PtzCmd.ZoomTo(1f - it.coerceIn(0f, 1f)) } ?: bad()
            else -> PtzCmd.Unsupported(w("NDI: невідома команда $name", "NDI: unknown command $name", "NDI: неизвестная команда $name"))
        }
    }
}
