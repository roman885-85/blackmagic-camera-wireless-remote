import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.3.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.20"
    id("org.jetbrains.compose") version "1.10.0"
}

kotlin {
    jvmToolchain(17)
    sourceSets["main"].kotlin.srcDir("../shared/src")
}
sourceSets["main"].resources.srcDir("../shared/res")          // мініатюри камер (/cams/<id>.png)

// Для збірки під Windows на Mac: -Ptarget=windows підставляє рушій Skia для Windows замість поточної системи
val target = (findProperty("target") as String?) ?: ""
dependencies {
    implementation(if (target == "windows") compose.desktop.windows_x64 else compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("org.openpnp:openpnp-capture-java:0.0.28-0")          // захоплення відео у Windows (DirectShow)
    compileOnly("com.microsoft.onnxruntime:onnxruntime:1.23.2")          // пошук облич у Windows (helper/Faces.kt)
}

// Лише для Windows-пакета й перевірок помічника на Mac: бібліотека пошуку облич і ffmpeg (кодер H.264 для пульта).
val winOnly: Configuration by configurations.creating
val helperTest: Configuration by configurations.creating
dependencies {
    winOnly("com.microsoft.onnxruntime:onnxruntime:1.23.2")
    winOnly("org.bytedeco:ffmpeg:8.0.1-1.5.13:windows-x86_64") { isTransitive = false }
    winOnly("org.bytedeco:javacpp:1.5.13:windows-x86_64") { isTransitive = false }          // звідси лише msvcp140_1.dll
    helperTest("com.microsoft.onnxruntime:onnxruntime:1.23.2")
}

// Универсальная программа для Mac (Intel + Apple Silicon): -Puniversal=1 добавляет движок Skia для arm64 (обычные запуски и тесты не
// затрагиваются). Исполняемые файлы и среду Java для arm64 к собранному приложению добавляет app/tools/mac-universal.sh.
if ((findProperty("universal") as String?) == "1") dependencies { runtimeOnly(compose.desktop.macos_arm64) }

compose.desktop {
    application {
        mainClass = "ua.bmpcc.control.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Exe)
            modules("java.logging", "java.prefs", "jdk.unsupported")
            appResourcesRootDir.set(layout.buildDirectory.dir("native/resources"))   // помічник захоплення відео (Mac)
            packageName = "BMPCC Control"
            packageVersion = "2.2.19"
            description = "Керування камерою Blackmagic через міст BMPCC Bridge"
            vendor = "BMPCC Bridge"
            macOS {
                bundleID = "ua.bmpcc.control"
                iconFile.set(project.file("icons/icon.icns"))
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSCameraUsageDescription</key>
                        <string>BMPCC Control показує живе відео з камери чи карти захоплення.</string>
                        <key>NSMicrophoneUsageDescription</key>
                        <string>BMPCC Control показує рівень звуку камери й додає його до ефіру (NDI).</string>
                        <key>NSLocalNetworkUsageDescription</key>
                        <string>BMPCC Control шукає міст камери та джерела відео NDI у вашій мережі.</string>
                        <key>NSBonjourServices</key>
                        <array><string>_bmpcc._tcp</string><string>_http._tcp</string><string>_ndi._tcp</string></array>
                    """.trimIndent()
                }
            }
            windows {
                iconFile.set(project.file("icons/icon.ico"))
                menuGroup = "BMPCC Control"
                upgradeUuid = "6f1d1b8e-3c55-4a8e-9a43-2d3c6f0b7a10"
                shortcut = true
            }
        }
    }
}

// Помічник захоплення відео для Mac (карти Blackmagic DeckLink і камери macOS) — окрема програма, яку збирає clang
// і кладе в ресурси; заголовки DeckLink SDK — у native/decklink-sdk, NDI — у native/ndi-include. Для Windows не збирається.
val captureHelper = tasks.register<Exec>("captureHelper") {
    onlyIf { target != "windows" && System.getProperty("os.name").startsWith("Mac") }
    val out = layout.buildDirectory.file("native/resources/macos/bmpcc-capture").get().asFile
    inputs.files(fileTree("native/mac"), fileTree("native/decklink-sdk"), fileTree("native/ndi-include"))
    outputs.file(out)
    doFirst { out.parentFile.mkdirs() }
    commandLine("clang++", "-std=c++17", "-ObjC++", "-fobjc-arc", "-O2", "-arch", "x86_64", "-arch", "arm64", "-mmacosx-version-min=11.0",
        "-Wall", "-Wno-unused-parameter", "-I", "native/decklink-sdk", "-I", "native/ndi-include", "native/mac/bmpcc-capture.mm", "native/decklink-sdk/DeckLinkAPIDispatch.cpp",
        "-framework", "Foundation", "-framework", "AVFoundation", "-framework", "CoreMedia", "-framework", "CoreVideo",
        "-framework", "Accelerate", "-framework", "CoreFoundation", "-framework", "CoreGraphics", "-framework", "CoreText", "-framework", "VideoToolbox", "-framework", "Vision",
        "-framework", "Metal", "-framework", "AudioToolbox", "-o", out.absolutePath)
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(captureHelper) }

// Образ для Mac: програма з підписом «ad-hoc». Без жодного підпису macOS 26 не пускає її в локальну мережу
// (міст «не знайдено»), а дозвіл на камеру не з’являється.
tasks.register("macDmg") {
    dependsOn("createDistributable")
    val app = layout.buildDirectory.dir("compose/binaries/main/app/BMPCC Control.app").get().asFile
    val stage = layout.buildDirectory.dir("dmg-stage").get().asFile
    val dmg = layout.buildDirectory.file("compose/binaries/main/dmg/BMPCC Control-2.2.19.dmg").get().asFile
    doLast {
        fun sh(vararg c: String) { check(ProcessBuilder(*c).inheritIO().start().waitFor() == 0) { c.joinToString(" ") } }
        // Помічник захоплення (він же сплиттер NDI і джерело для PTZ-пульта) — окремий виконуваний файл у ресурсах. Підписуємо його
        // ОКРЕМО й ДО програми, зі стійким ідентифікатором: тоді підпис програми запечатує вже підписаний файл, а macOS (локальна
        // мережа, камера) бачить в нього справжній підпис, а не лише тимчасовий підпис компонувальника.
        val helper = File(app, "Contents/app/resources/bmpcc-capture")
        helper.setExecutable(true, false)
        sh("codesign", "--force", "--sign", "-", "--identifier", "ua.bmpcc.control.capture", helper.absolutePath)
        sh("codesign", "--verify", "--strict", helper.absolutePath)
        sh("codesign", "--force", "--deep", "--sign", "-", app.absolutePath)
        sh("codesign", "--verify", "--deep", "--strict", app.absolutePath)
        // УВАГА: File.deleteRecursively() ПЕРЕХОДИТЬ за символічними посиланнями. 04.12.2026 у теці образу лежало посилання
        // на /Applications — і «прибирання» пішло по всьому диску, видаляючи чужі програми. Тому тут: жодних посилань назовні
        // (ярлика «Applications» в образі немає) і прибирання лише через rm -rf, який за посиланнями не ходить.
        sh("rm", "-rf", stage.absolutePath); stage.mkdirs(); dmg.parentFile.mkdirs()
        sh("cp", "-R", app.absolutePath, stage.absolutePath)
        sh("hdiutil", "create", "-quiet", "-volname", "BMPCC Control", "-srcfolder", stage.absolutePath, "-ov", "-format", "UDZO", dmg.absolutePath)
        sh("rm", "-rf", stage.absolutePath)
    }
}

// Знімки екранів без вікна: ./gradlew shot -Phost=127.0.0.1:8799 -Pout=/шлях
tasks.register<JavaExec>("shot") {
    mainClass.set("ua.bmpcc.control.desktop.ShotKt")
    classpath = sourceSets["main"].runtimeClasspath
    args((findProperty("host") as String?) ?: "127.0.0.1:8799", (findProperty("out") as String?) ?: "shots")
    systemProperty("lang", (findProperty("lang") as String?) ?: "uk")
    dependsOn(captureHelper)
    systemProperty("bmpcc.helper", layout.buildDirectory.file("native/resources/macos/bmpcc-capture").get().asFile.absolutePath)
    for (k in listOf("video", "videoDev", "drag", "font", "w", "h", "wait", "af", "afwait", "afshape", "afdrag", "afwheel", "photo", "hover", "topic", "prefs", "frame", "file")) (findProperty(k) as String?)?.let { systemProperty(k, it) }
    (findProperty("only") as String?)?.let { systemProperty("only", it) }
}

// Випробувальне вікно з живим інтерфейсом (власні налаштування, без пошуку справжнього моста):
//   ./gradlew window -Phost=127.0.0.1:8799 -Pvideo=1 -Pvstats=/шлях/файл.txt
tasks.register<JavaExec>("window") {
    mainClass.set("ua.bmpcc.control.desktop.MainKt")
    classpath = sourceSets["main"].runtimeClasspath
    args("--host=" + ((findProperty("host") as String?) ?: "127.0.0.1:8799"))
    systemProperty("bmpcc.prefsNode", "ua/bmpcc/control-test")
    systemProperty("bmpcc.nodiscovery", "1")
    systemProperty("bmpcc.data.dir", layout.buildDirectory.dir("window-data").get().asFile.absolutePath)
    systemProperty("bmpcc.log.dir", layout.buildDirectory.dir("window-log").get().asFile.absolutePath)      // не в журнали програми, якою працюють
    systemProperty("lang", (findProperty("lang") as String?) ?: "uk")
    dependsOn(captureHelper)
    systemProperty("bmpcc.helper", layout.buildDirectory.file("native/resources/macos/bmpcc-capture").get().asFile.absolutePath)
    for (k in listOf("video", "videoDev", "vstats", "font", "w", "h")) (findProperty(k) as String?)?.let { systemProperty(if (k == "vstats") "bmpcc.vstats" else k, it) }
    for ((k, v) in project.properties) if (k.startsWith("pref.") && v != null) systemProperty("bmpcc.$k", v.toString())      // -Ppref.mode=shoot -Ppref.videoDev=test:bars …
    for (k in listOf("BMPCC_TEST_W", "BMPCC_TEST_H", "BMPCC_TEST_FPS")) System.getenv(k)?.let { environment(k, it) }
}

// Скільки кадрів за секунду доходить від помічника до програми (без вікна): див. VideoBench.kt
tasks.register<JavaExec>("videoBench") {
    mainClass.set("ua.bmpcc.control.desktop.VideoBenchKt")
    classpath = sourceSets["main"].runtimeClasspath
    args((findProperty("maxw") as String?) ?: "1280", (findProperty("seconds") as String?) ?: "10")
    dependsOn(captureHelper)
    systemProperty("bmpcc.helper", layout.buildDirectory.file("native/resources/macos/bmpcc-capture").get().asFile.absolutePath)
    (findProperty("vstats") as String?)?.let { systemProperty("bmpcc.vstats", it) }
    for (k in listOf("BMPCC_TEST_W", "BMPCC_TEST_H", "BMPCC_TEST_FPS")) System.getenv(k)?.let { environment(k, it) }
}

// Шумодав картинки на синтетичних кадрах (шум, рух, швидкість): див. DenoiseBench.kt
tasks.register<JavaExec>("denoiseBench") {
    mainClass.set("ua.bmpcc.control.desktop.DenoiseBenchKt")
    classpath = sourceSets["main"].runtimeClasspath
}

// Стенди беруть свої перемикачі так: -Pключ=значення → системна властивість bmpcc.ключ (що вони означають — у шапці кожного файла).
// trace=1 у всіх друкує, що міряли й чому рушили.
fun JavaExec.pass(vararg keys: String) { for (k in keys) (findProperty(k) as String?)?.let { systemProperty("bmpcc.$k", it) } }

// Автофокус на уявному об’єктиві (затримки, швидкість, шум): див. AfSim.kt
//   ./gradlew afSim [-Ponly="частина назви" [-Prun=0]] [-Pruns=8] [-Ptapes=тека із записами живих облич]
tasks.register<JavaExec>("afSim") {
    mainClass.set("ua.bmpcc.control.desktop.AfSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    pass("only", "runs", "run", "tapes")
}

// Повний ланцюг автофокуса без камери (синтетичні кадри → аналізатор → рушій → «Слід», реальний час): див. AfChain.kt
//   ./gradlew afChain [-Ppart=search|track|gone] [-Ptrace=1]
tasks.register<JavaExec>("afChain") {
    mainClass.set("ua.bmpcc.control.desktop.AfChainKt")
    classpath = sourceSets["main"].runtimeClasspath
    pass("part", "trace")
}

// Стеження за зоною на справжніх кадрах камери: див. TrackSim.kt
//   ./gradlew trackSim -Pframes=кадри-1280x720.bgra [-Ppart=still|move|near|gone|hide] [-Ptrace=1]
tasks.register<JavaExec>("trackSim") {
    mainClass.set("ua.bmpcc.control.desktop.TrackSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    maxHeapSize = "3g"
    pass("frames", "part", "trace")
}

// Програми голови цілком (пульт, «зір», двигун моста) на моделі голови й уявній камері: див. SightSim.kt (потрібен імітатор моста)
tasks.register<JavaExec>("sightSim") {
    mainClass.set("ua.bmpcc.control.desktop.SightSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    args((findProperty("host") as String?) ?: "127.0.0.1:8799")
    dependsOn(captureHelper)
    systemProperty("bmpcc.helper", layout.buildDirectory.file("native/resources/macos/bmpcc-capture").get().asFile.absolutePath)
    pass("photo", "part", "out", "loops", "short", "trace", "dev", "mode")
}

// Стеження головою за об’єктом: лише розрахунок руху проти моделі голови Zifon (без картинки й мосту): FollowSim.kt
//   ./gradlew followSim [-Ponly=слово] [-Ptrace=/папка для CSV]
tasks.register<JavaExec>("followSim") {
    mainClass.set("ua.bmpcc.control.desktop.FollowSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    pass("only", "trace")
}

// Шлях класів для стендів, що запускають java напряму : ./gradlew -q runCp
tasks.register("runCp") { val cp = sourceSets["main"].runtimeClasspath; doLast { println(cp.asPath) } }

// Те саме весь ланцюг: намальована зала з людиною → RoiAnalyzer → HeadFollow → HeadCtl → ІМІТАТОР моста (з рушієм справжньої прошивки): FollowChain.kt
//   ./gradlew followChain -Pphoto=/зала.png -Pface=/портрет.jpg [-Pout=/папка] [-Ponly=слово] [-Phost=127.0.0.1:8799]
tasks.register<JavaExec>("followChain") {
    mainClass.set("ua.bmpcc.control.desktop.FollowChainKt")
    classpath = sourceSets["main"].runtimeClasspath
    args((findProperty("host") as String?) ?: "127.0.0.1:8799")
    dependsOn(captureHelper)
    systemProperty("bmpcc.helper", layout.buildDirectory.file("native/resources/macos/bmpcc-capture").get().asFile.absolutePath)
    pass("photo", "face", "out", "only", "trace")
}

// Автофокус і «Слід» на СПРАВЖНІХ камері й об’єктиві (рухає кільце фокуса, наприкінці повертає): див. AfLive.kt
//   ./gradlew afLive -Phost=192.168.1.50 -Pout=/шлях/папка [-Ppart=zones|hold|watch|curve] [-Pzones="x,y;x,y"] [-Psec=60]
//   [-Pshape=face] [-Pknock=0.07] [-Pkeep=1] [-Pspan=0.12 -Pstep=0.01] [-Ptrace=1]
tasks.register<JavaExec>("afLive") {
    mainClass.set("ua.bmpcc.control.desktop.AfLiveKt")
    classpath = sourceSets["main"].runtimeClasspath
    dependsOn(captureHelper)
    systemProperty("bmpcc.helper", layout.buildDirectory.file("native/resources/macos/bmpcc-capture").get().asFile.absolutePath)
    (findProperty("host") as String?)?.let { args(it) }
    maxHeapSize = "3g"
    pass("out", "part", "zones", "zone", "sec", "shape", "knock", "dev", "mode", "nr", "keep", "span", "step", "trace")
}

// Режими захоплення фокуса (точка / об’єкт / зона), розмір зони, скасування й стеження — на синтетичних кадрах: див. RoiSim.kt
//   ./gradlew roiSim [-Ppart=sharp|finder|track|control] [-Pframes=кадри-1280x720.bgra] [-Psway=кадри під час руху голови]
tasks.register<JavaExec>("roiSim") {
    mainClass.set("ua.bmpcc.control.desktop.RoiSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    pass("part", "frames", "sway", "trace")
}

// Фокус на обличчя: справжній пошук облич у помічнику й уявний об’єктив, на знімку з обличчям: див. FaceSim.kt
//   ./gradlew faceSim -Pphoto=/шлях/портрет.jpg
tasks.register<JavaExec>("faceSim") {
    mainClass.set("ua.bmpcc.control.desktop.FaceSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    dependsOn(captureHelper)
    systemProperty("bmpcc.helper", layout.buildDirectory.file("native/resources/macos/bmpcc-capture").get().asFile.absolutePath)
    pass("photo", "facebox", "part", "trace")
    if (findProperty("kotlin") != null) {                  // -Pkotlin=1: пошук облич помічником Windows (YuNet)
        classpath += helperTest
        systemProperty("bmpcc.helper", "kotlin")
        systemProperty("bmpcc.yunet", file("win-resources/yunet.onnx").absolutePath)
        systemProperty("bmpcc.log.dir", layout.buildDirectory.dir("helper-log").get().asFile.absolutePath)
    }
}

// Помічник Windows, перевірений на Mac: NDI (у закритій групі «bmpcc-test», інші програми її не бачать), сервер RTSP, звук,
// заставка: див. HelperSim.kt
tasks.register<JavaExec>("helperSim") {
    mainClass.set("ua.bmpcc.control.desktop.HelperSimKt")
    classpath = sourceSets["main"].runtimeClasspath + helperTest
    dependsOn(captureHelper)
    systemProperty("bmpcc.native", layout.buildDirectory.file("native/resources/macos/bmpcc-capture").get().asFile.absolutePath)
    environment("BMPCC_NDI_GROUPS", "bmpcc-test")
    environment("BMPCC_TEST_TONE", "1")                    // у тестової таблиці є звук: 1 кГц, канал 1 — −20 дБ, канал 2 — −30 дБ
    systemProperty("bmpcc.log.dir", layout.buildDirectory.dir("helper-log").get().asFile.absolutePath)
    (findProperty("out") as String?)?.let { systemProperty("bmpcc.out.dir", it) }
    (findProperty("part") as String?)?.let { systemProperty("bmpcc.part", it) }
    if (findProperty("selftest") != null) {                 // -Pselftest=1: лише звіт самоперевірки, як на Windows
        mainClass.set("ua.bmpcc.control.desktop.helper.HelperKt")
        args("selftest")
        systemProperty("bmpcc.yunet", file("win-resources/yunet.onnx").absolutePath)
    }
}

// PTZ-пульт без пульта: розбір VISCA / Sony VISCA over IP / Pelco-D на справжніх сокетах (127.0.0.1) і повний ланцюг до
// ІМІТАТОРА моста (clients/tools/mock-bridge.mjs, 127.0.0.1:8799; справжній міст сюди не пускається): див. PtzSim.kt
//   ./gradlew ptzSim
tasks.register<JavaExec>("ptzSim") {
    mainClass.set("ua.bmpcc.control.desktop.PtzSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    if (findProperty("carrier") != null) {                 // -Pcarrier=1: ще й картинка пульту через справжнього помічника (заставка)
        dependsOn(captureHelper)
        systemProperty("bmpcc.helper", layout.buildDirectory.file("native/resources/macos/bmpcc-capture").get().asFile.absolutePath)
    }
}

// Пресети камери (колір, звук, екран) і підказки на її екрані — проти імітатора моста: ./gradlew presetSim -Phost=127.0.0.1:8801 [-Pold=1]
tasks.register<JavaExec>("presetSim") {
    mainClass.set("ua.bmpcc.control.desktop.PresetSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    args((findProperty("host") ?: "127.0.0.1:8801").toString())
    findProperty("old")?.let { systemProperty("bmpcc.old", it) }
}

// Перезапуски моста й камери: програма бачить їх сама — проти імітатора моста: ./gradlew bootSim -Phost=127.0.0.1:8830 [-Pway=link|http] [-Pfw=old|new] [-Pseed=1]
tasks.register<JavaExec>("bootSim") {
    mainClass.set("ua.bmpcc.control.desktop.BootSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    args((findProperty("host") ?: "127.0.0.1:8830").toString(), (findProperty("way") ?: "link").toString(), (findProperty("fw") ?: "old").toString(), (findProperty("seed") ?: "1").toString())
    findProperty("part")?.let { systemProperty("bmpcc.part", it) }
}

// Оновлення моста й блока FZ-1, режим, швидкість і плавність блока — проти імітаторів, які піднімає сам: ./gradlew updSim [-Ponly=міст|старий міст|блок|мережа|files]
tasks.register<JavaExec>("updSim") {
    mainClass.set("ua.bmpcc.control.desktop.UpdSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(file("../../tools/mock-bridge.mjs").absolutePath)
    systemProperty("bmpcc.nodiscovery", "1")
    findProperty("only")?.let { systemProperty("only", it) }
}

// За скільки задане значення доходить до камери на поганому зв’язку — проти імітатора моста: ./gradlew paramSim -Phost=127.0.0.1:8803
tasks.register<JavaExec>("paramSim") {
    mainClass.set("ua.bmpcc.control.desktop.ParamSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    args((findProperty("host") ?: "127.0.0.1:8803").toString())
}

// Голова й об’єктив (FZ-1) одночасно — проти імітатора: ./gradlew lensSim -Phost=127.0.0.1:8806 [-Pway=link|http|old]
tasks.register<JavaExec>("lensSim") {
    mainClass.set("ua.bmpcc.control.desktop.LensSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    args((findProperty("host") ?: "127.0.0.1:8806").toString(), (findProperty("way") ?: "link").toString())
}

// Програми голови на поганому зв’язку: запис точок, «Пуск» одразу після ручки, повтор — проти імітатора: ./gradlew progSim -Phost=127.0.0.1:8805 [-Ponly=коло]
tasks.register<JavaExec>("progSim") {
    mainClass.set("ua.bmpcc.control.desktop.ProgSimKt")
    classpath = sourceSets["main"].runtimeClasspath
    args((findProperty("host") ?: "127.0.0.1:8805").toString())
    findProperty("only")?.let { systemProperty("bmpcc.only", it) }
}

// Windows-пакет збирається у віртуальній Windows (jpackage працює лише на своїй системі): на Mac
// ./gradlew winInput -Ptarget=windows кладе програму й бібліотеки (зі Skia для Windows) у build/win/input,
// далі tools/win-package.ps1 у Windows робить теку з BMPCC Control.exe і власним Java.
// Імена файлів бібліотек тут — з групою: у Compose 1.10 є однакові імена з різних груп (напр. runtime-desktop-1.10.0.jar від
// org.jetbrains.compose — порожня «переадресація», від androidx.compose — справжня); без групи одна затирала іншу.
// Те, що потрібне лише Windows: ONNX Runtime з бібліотекою тільки для win-x64, ffmpeg і модель облич (ресурси програми),
// msvcp140_1.dll (її немає в середовищі Java, а без неї пошук облич міг би не запуститися).
fun winArtifact(name: String) = winOnly.resolvedConfiguration.resolvedArtifacts.first { it.name == name }.file
val winOrt = tasks.register<Jar>("winOrt") {
    archiveFileName.set("com.microsoft.onnxruntime-onnxruntime-1.23.2.jar")
    destinationDirectory.set(layout.buildDirectory.dir("win/lib"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({ zipTree(winArtifact("onnxruntime")) }) { exclude("ai/onnxruntime/native/linux*/**", "ai/onnxruntime/native/osx*/**", "**/*.pdb") }
}
val winResources = tasks.register<Sync>("winResources") {
    into(layout.buildDirectory.dir("win/extra"))
    from("win-resources") { into("resources") }
    from({ zipTree(winArtifact("ffmpeg")) }) {
        include("org/bytedeco/ffmpeg/windows-x86_64/*.dll", "org/bytedeco/ffmpeg/windows-x86_64/ffmpeg.exe")
        exclude("**/jni*.dll")
        eachFile { path = "resources/ffmpeg/$name" }
        includeEmptyDirs = false
    }
    from({ zipTree(winArtifact("javacpp")) }) {
        include("org/bytedeco/javacpp/windows-x86_64/msvcp140_1.dll")
        eachFile { path = "runtime-bin/$name" }
        includeEmptyDirs = false
    }
}

tasks.register("winInput") {
    dependsOn(tasks.named("jar"), winOrt, winResources)
    val dir = layout.buildDirectory.dir("win/input").get().asFile
    val mainJar = tasks.named<Jar>("jar").get().archiveFile.get().asFile
    val cp = configurations.getByName("runtimeClasspath")
    doLast {
        check(ProcessBuilder("rm", "-rf", dir.absolutePath).inheritIO().start().waitFor() == 0); dir.mkdirs()    // не deleteRecursively: див. macDmg
        mainJar.copyTo(File(dir, mainJar.name))
        cp.resolvedConfiguration.resolvedArtifacts.forEach { a ->
            a.file.copyTo(File(dir, "${a.moduleVersion.id.group}-${a.file.name}"), overwrite = true)
        }
        winOrt.get().archiveFile.get().asFile.let { it.copyTo(File(dir, it.name), overwrite = true) }
    }
}
