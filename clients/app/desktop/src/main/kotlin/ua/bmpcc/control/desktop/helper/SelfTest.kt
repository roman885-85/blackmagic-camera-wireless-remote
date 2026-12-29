// Самоперевірка на Windows (її запускає «Перевірка відео — Video check.bat» з теки програми): чи є NDI, які пристрої захоплення, чи
// працює кодер H.264 для пульта й пошук облич. Нічого не захоплює з пристроїв і нічого не надсилає — лише звіт у файл.
package ua.bmpcc.control.desktop.helper

import org.openpnp.capture.OpenPnpCapture
import java.awt.image.BufferedImage
import java.io.PrintStream

internal object SelfTest {
    fun run(out: PrintStream) {
        fun part(title: String, body: () -> Unit) {
            out.println()
            out.println("== $title")
            try { body() } catch (e: Throwable) { out.println("ОШИБКА: $e"); e.cause?.let { out.println("  причина: $it") } }
        }
        out.println("BMPCC Control — проверка видео (отправьте этот файл разработчику)")
        out.println("${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")}, Java ${System.getProperty("java.version")}, " +
            "процессоров ${Runtime.getRuntime().availableProcessors()}")
        part("NDI") {
            val file = NdiRuntime.library()
            if (file == null) { out.println("библиотека не найдена — установите NDI Tools или NDI Runtime (ndi.video) и запустите проверку снова"); return@part }
            out.println("библиотека: $file")
            val api = Ndi.api ?: run { out.println("не загрузилась"); return@part }
            out.println("версия: ${api.NDIlib_version()}")
            val found = Ndi.sources(api, 3000)
            out.println("источников в сети: ${found.size}")
            found.forEach { out.println("  ${it.first}") }
        }
        part("Устройства захвата (DirectShow)") {
            // на Mac (перевірки) не питаємо: openpnp-capture там може викликати вікно доступу до камери
            if (!System.getProperty("os.name").startsWith("Windows")) { out.println("только в Windows"); return@part }
            val ctx = OpenPnpCapture()
            try {
                val devices = ctx.devices
                out.println("устройств: ${devices.size}")
                for (d in devices) {
                    out.println("  ${d.name}" + (if (Sources.isBlackmagic(d.name)) "  [Blackmagic]" else "") + " — форматов ${d.formats.size}")
                    d.formats.map { it.formatInfo }.sortedByDescending { it.width.toLong() * it.height * 1000 + it.fps }.map { "${it.width}×${it.height}·${it.fps}" }
                        .distinct().take(14).let { out.println("    " + it.joinToString(", ")) }
                }
            } finally { ctx.close() }
        }
        part("Звук карты Blackmagic (для сплиттера)") {
            val mixers = Sources.cardMixers()
            out.println(if (mixers.isEmpty()) "входов не найдено (без карты это нормально)" else mixers.joinToString("\n") { "  ${it.name}" })
        }
        part("Кодер H.264 для экрана пульта (ffmpeg)") {
            val exe = FfmpegEncoder.find() ?: run { out.println("ffmpeg.exe не найден в папке программы"); return@part }
            out.println("ffmpeg: $exe")
            val encoder = FfmpegEncoder(exe)
            try {
                for (c in FfmpegEncoder.CHOICES) {
                    val t0 = nowMs()
                    val ok = encoder.test(c)
                    out.println("  ${c.codec} ${c.extra.joinToString(" ")}: ${if (ok) "работает" else "нет"} (${nowMs() - t0} мс)")
                }
            } finally { encoder.close() }
        }
        part("Поиск лиц (ONNX Runtime, YuNet)") {
            val model = FacesServer.modelFile() ?: run { out.println("модель не найдена"); return@part }
            val search = Searcher(YuNet(model.readBytes()))
            val frame = ByteArray(1280 * 720 * 4) { 128.toByte() }
            search.run(frame, 1280, 720, 1280 * 4, 0f, 0f, 0f)
            val t0 = nowMs()
            repeat(5) { search.run(frame, 1280, 720, 1280 * 4, 0f, 0f, 0f) }
            out.println("работает; пустой кадр 1280×720 — ${(nowMs() - t0) / 5} мс на проход")
        }
        part("Заставка для пульта (шрифт)") {
            val img = BufferedImage(640, 360, BufferedImage.TYPE_INT_RGB)
            Sources.slateFrame(img, ndi = false, blink = true)
            out.println("нарисована")
        }
        out.println()
        out.println("Готово.")
        out.flush()
    }
}
