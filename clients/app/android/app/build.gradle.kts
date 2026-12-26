import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Ключ выпуска — вне проекта (создаётся один раз: ../../tools/make-release-key.sh). Телефон ставит обновление поверх
// только той же подписью, поэтому ключ один на всё время жизни приложения. Папка — переменная BMPCC_KEY_DIR,
// по умолчанию ~/Documents/bmpcc-control-key (key.properties: storeFile, storePassword, keyAlias, keyPassword).
val keyDir = System.getenv("BMPCC_KEY_DIR") ?: "${System.getProperty("user.home")}/Documents/bmpcc-control-key"
val keyProperties = Properties().apply {
    val file = File(keyDir, "key.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "ua.bmpcc.control"
    compileSdk = 36
    defaultConfig {
        applicationId = "ua.bmpcc.control"
        minSdk = 26
        targetSdk = 35
        versionCode = 17
        versionName = "2.2.12"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    sourceSets["main"].java.srcDirs("src/main/java", "../../shared/src")
    sourceSets["main"].resources.srcDirs("../../shared/res")        // мініатюри камер (/cams/<id>.png)
    signingConfigs {
        if (keyProperties.getProperty("storeFile") != null) {
            create("release") {
                storeFile = File(keyProperties.getProperty("storeFile"))
                storePassword = keyProperties.getProperty("storePassword")
                keyAlias = keyProperties.getProperty("keyAlias")
                keyPassword = keyProperties.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Только ключом выпуска. Без него APK получается неподписанным (не установится) — отладочным ключом
            // выпуск не подписывается никогда. build.sh проверяет наличие ключа заранее.
            signingConfig = signingConfigs.findByName("release")
        }
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

kotlin { jvmToolchain(17) }

dependencies {
    val bom = platform("androidx.compose:compose-bom:2025.06.00")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // USB-карти захоплення й веб-камери (UVC) — Apache 2.0; усередині libuvc/libusb/libyuv/libjpeg-turbo
    implementation("com.herohan:UVCAndroid:1.0.13")
}
