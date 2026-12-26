// Журнали програми у файлах: Mac — ~/Library/Logs/BMPCC Control/, Windows — %LOCALAPPDATA%\BMPCC Control\.
//   ptz.log   — що шле PTZ-пульт (ui/PtzLink.kt → PtzLog);
//   focus.log — чому стежний фокус рушив кільце чи, навпаки, лишив на місці (ui/Af.kt → afLog).
// Пишеться окремим потоком; понад 2 МБ — файл стає *.log.1 (один старий).
package ua.bmpcc.control.desktop

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class FileLog(private val name: String) {
    fun write(line: String) {
        io.execute {
            runCatching {
                dir.mkdirs()
                val f = File(dir, name)
                if (f.length() > 2_000_000) { val old = File(dir, "$name.1"); old.delete(); f.renameTo(old) }
                f.appendText(line + "\n")
            }
        }
    }

    /** Те саме з датою й часом на початку рядка. */
    fun stamped(line: String) { val at = Date(); write(synchronized(time) { time.format(at) } + " " + line) }

    companion object {
        /** Тека журналів. bmpcc.log.dir — лише для перевірок: щоб їхні журнали не лягали поруч із журналами програми. */
        internal val dir: File by lazy {
            val home = System.getProperty("user.home")
            System.getProperty("bmpcc.log.dir")?.let(::File) ?: when {
                System.getProperty("os.name").startsWith("Mac") -> File(home, "Library/Logs/BMPCC Control")
                else -> File(System.getenv("LOCALAPPDATA") ?: home, "BMPCC Control")
            }
        }
        private val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
        private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "file-log").apply { isDaemon = true } }
        val ptz = FileLog("ptz.log")
        val focus = FileLog("focus.log")
    }
}
