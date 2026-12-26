// Служебно, без вікна: скільки кадрів за секунду доходить від помічника захоплення до програми (канал, читання, створення
// картинки). Джерело — тестова таблиця помічника (розмір і частота — BMPCC_TEST_W/H/FPS):
//   BMPCC_TEST_W=1920 BMPCC_TEST_H=1080 BMPCC_TEST_FPS=60 ./gradlew videoBench -Pmaxw=1920 -Pvstats=/шлях/файл.txt
package ua.bmpcc.control.desktop

import ua.bmpcc.control.ui.VideoDevice

fun main(args: Array<String>) {
    val maxW = args.getOrNull(0)?.toIntOrNull() ?: 1280
    val seconds = args.getOrNull(1)?.toIntOrNull() ?: 10
    val s = HelperCapture.Session(VideoDevice("test:bars", "test", "Test pattern"), "auto", maxW, null)
    Thread.sleep(seconds * 1000L)
    println("останній рядок: ${s.stats} · ${s.format} · буферів кадру взято: ${s.frameBuffers}")
    s.close()
    Thread.sleep(500)
    System.exit(0)
}
