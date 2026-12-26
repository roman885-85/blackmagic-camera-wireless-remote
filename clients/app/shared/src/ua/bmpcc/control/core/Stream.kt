// Картинка для монітора PTZ-пульта: H.264 по RTSP. Віддає помічник захоплення на Mac (desktop/native/mac/rtsp.h); на інших
// системах реалізації немає — тоді пульт лише керує. Адресу потоку пульт дізнається через ONVIF (Onvif.kt) або її вводять
// у ньому вручну.
package ua.bmpcc.control.core

interface RtspListener {
    /** port 0 — не слухаємо; encoder: "hw" (апаратний) | "sw" | ""; error: "" | "bind" | "encoder" | "start". */
    fun state(port: Int, viewers: Int, encoder: String, error: String)
}

interface RtspBackend {
    val available: Boolean
    /** Віддавати потік на цьому порту (0 — припинити). */
    fun serve(port: Int, listener: RtspListener?)
}

object RtspHost {
    const val PORT = 8554
    var backend: RtspBackend? = null              // задає програма кожної системи під час запуску
    fun url(ip: String, port: Int = PORT) = "rtsp://$ip:$port/live"
}
