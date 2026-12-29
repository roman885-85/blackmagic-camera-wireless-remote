// Програма BMPCC Control для Android: власний інтерфейс на Compose (спільний код ../shared/src).
package ua.bmpcc.control

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ua.bmpcc.control.core.Discovery
import ua.bmpcc.control.core.Prefs
import ua.bmpcc.control.ui.App

/** Найбільший кегль системи, який пульт приймає: з дуже збільшеним шрифтом щільний пульт не вміщається в екран. */
private const val MAX_FONT = 1.15f

class MainActivity : ComponentActivity() {
    // «Оновлення» → «З файла…»: системний вибір файла (реєструвати можна лише до старту екрана)
    private var onFile: ((String, ByteArray) -> Unit)? = null
    private val pickFile = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val done = onFile ?: return@registerForActivityResult; onFile = null
        if (uri == null) return@registerForActivityResult
        val name = runCatching { contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: uri.lastPathSegment ?: "?"
        val data = runCatching { contentResolver.openInputStream(uri)?.use { i -> val o = java.io.ByteArrayOutputStream(); val b = ByteArray(16384); while (o.size() <= 8_000_000) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n) }; o.toByteArray() } }.getOrNull()
        done(name, data?.takeIf { it.size <= 8_000_000 } ?: ByteArray(0))
    }
    private var cb: ConnectivityManager.NetworkCallback? = null

    // обмежуємо кегль на рівні контексту — так його бачать і меню (окремі вікна); решта налаштувань системи — без змін
    override fun attachBaseContext(newBase: Context) {
        if (newBase.resources.configuration.fontScale <= MAX_FONT) return super.attachBaseContext(newBase)
        super.attachBaseContext(newBase.createConfigurationContext(android.content.res.Configuration().apply { fontScale = MAX_FONT }))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val sp = getSharedPreferences("bmpcc", Context.MODE_PRIVATE)
        val prefs = object : Prefs {
            override fun get(key: String): String? = sp.getString(key, null)
            override fun set(key: String, value: String) { sp.edit().putString(key, value).apply() }
        }
        // Адреса моста з параметра запуску (ярлик / adb: --es host 192.168.1.50)
        intent?.getStringExtra("host")?.let { prefs.set("host", if (it.startsWith("http")) it else "http://$it") }
        // mDNS на Android приймає мультикаст лише з MulticastLock
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        Discovery.multicastGuard = { block ->
            val lock = wm.createMulticastLock("bmpcc").apply { setReferenceCounted(false); acquire() }
            try { block() } finally { lock.release() }
        }
        // PTZ-пульт (ONVIF): поки увімкнено, приймаємо його мультикаст «хто тут?»
        val ptzLock = wm.createMulticastLock("bmpcc-ptz").apply { setReferenceCounted(false) }
        Discovery.multicastHold = { on -> runCatching { if (on) ptzLock.acquire() else if (ptzLock.isHeld) ptzLock.release() } }
        ua.bmpcc.control.ui.HardKeys.supported = true
        ua.bmpcc.control.ui.FilePick.open = { done -> onFile = done; pickFile.launch(arrayOf("*/*")) }
        bindToWifi()
        ua.bmpcc.control.ui.ImageCodec.decode = { b -> android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }
        ua.bmpcc.control.ui.HeadPics.dir = java.io.File(filesDir, "head-programs")      // що камера бачила з точок програм голови
        ua.bmpcc.control.ui.VideoHost.backend = AndroidVideo(this)            // живе відео: камери пристрою й USB-захоплення
        setContent {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                App(prefs, wide = maxWidth > 840.dp)
            }
        }
    }

    // Кнопки гучності — запис / стоп (якщо ввімкнено в «Пристрій»); утримання не повторює
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if ((keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (event.repeatCount > 0 && ua.bmpcc.control.ui.HardKeys.onVolume != null && getSharedPreferences("bmpcc", Context.MODE_PRIVATE).getString("volRec", null) == "1") return true
            if (event.repeatCount == 0 && ua.bmpcc.control.ui.HardKeys.onVolume?.invoke() == true) return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // Весь трафік — через Wi-Fi: мережа моста без інтернету не повинна «провалюватися» на мобільні дані
    private fun bindToWifi() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { cm.bindProcessToNetwork(network) }
            override fun onLost(network: Network) { cm.bindProcessToNetwork(null) }
        }
        // без прив’язки програма теж працює (через мережу за замовчуванням) — тож збій тут не повинен її зупиняти
        runCatching { cm.requestNetwork(req, cb!!) }.onFailure { cb = null }
    }

    override fun onDestroy() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cb?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        runCatching { cm.bindProcessToNetwork(null) }
        super.onDestroy()
    }
}
