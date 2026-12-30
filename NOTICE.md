# Сторонній код і ліцензії · Third-party code and licenses

Код, моделі, малюнки й тексти цього проєкту, крім переліченого нижче: © 2026 Roman Barakov ([roman885-85](https://github.com/roman885-85/)). Ліцензії проєкту — [LICENSES](LICENSES/README.md): MIT, CERN-OHL-P-2.0, CC BY 4.0.
The code, models, drawings and texts of this project, except for what is listed below: © 2026 Roman Barakov ([roman885-85](https://github.com/roman885-85/)). The licenses of the project are in [LICENSES](LICENSES/README.md): MIT, CERN-OHL-P-2.0, CC BY 4.0.

Тексти LGPL-2.1, LGPL-3.0, GPL-3.0 і Apache-2.0 — у теці [LICENSES/third-party](LICENSES/third-party).
The texts of LGPL-2.1, LGPL-3.0, GPL-3.0 and Apache-2.0 are in the folder [LICENSES/third-party](LICENSES/third-party).

## У репозиторії · In the repository

| Компонент · Component | Де · Where | Ліцензія · License |
|---|---|---|
| [esptool-js 0.8.0](https://github.com/espressif/esptool-js), Espressif; з pako та esp-flasher-stub усередині · with pako and esp-flasher-stub inside | `tools/flash-wizard/esptool-js` | [Apache-2.0](tools/flash-wizard/esptool-js/LICENSE); pako — MIT |
| [Roboto 2.137](https://github.com/googlefonts/roboto-2), Google; шрифт екрана моста · font of the bridge screen | `tools/fonts`, `src/ui_fonts.h` | Apache-2.0 ([текст · text](tools/flash-wizard/esptool-js/LICENSE)) |
| Заголовки Blackmagic DeckLink SDK 11.6 · Blackmagic DeckLink SDK 11.6 headers | `clients/app/desktop/native/decklink-sdk` | ліцензія Blackmagic Design на початку кожного файла · the Blackmagic Design licence at the top of each file |
| Заголовки NDI SDK 6, Vizrt NDI AB · NDI SDK 6 headers | `clients/app/desktop/native/ndi-include` | MIT, текст у кожному файлі · MIT, text in each file |
| [YuNet](https://github.com/opencv/opencv_zoo/tree/main/models/face_detection_yunet), модель пошуку облич · face detection model | `clients/app/desktop/win-resources/yunet.onnx` | [MIT](clients/app/desktop/win-resources/yunet.LICENSE.txt) |
| [Gradle Wrapper](https://github.com/gradle/gradle) | `clients/app/desktop/gradlew`, `clients/app/android/gradlew`, `gradle/wrapper` | Apache-2.0 |
| Налаштування друку у файлах `.3mf` · print settings in the `.3mf` files (у випусках · in the releases) | архіви · archives `Bambu-Lab-*` | профілі [Bambu Studio](https://github.com/bambulab/BambuStudio), AGPL-3.0 · Bambu Studio profiles, AGPL-3.0 |
| 3D-моделі резисторів, конденсаторів і діода з бібліотеки [KiCad](https://www.kicad.org/libraries/license/) · 3D models of resistors, capacitors and a diode from the KiCad library | `*-populated.step`, `*-populated.glb` у випуску FZ-1 · in the FZ-1 release | CC-BY-SA 4.0 з винятком для готових проєктів · CC-BY-SA 4.0 with the exception for designs |
| `boot_app0.bin` з [Arduino core for ESP32](https://github.com/espressif/arduino-esp32) · from the Arduino core for ESP32 | `tools/flash-wizard/boot_app0.bin` | LGPL-2.1 |

## Завантажується під час збірки · Downloaded during the build

| Компонент · Component | Для чого · What for | Ліцензія · License |
|---|---|---|
| [Arduino core for ESP32](https://github.com/espressif/arduino-esp32), [ESP-IDF](https://github.com/espressif/esp-idf) | прошивка моста · bridge firmware | LGPL-2.1; Apache-2.0 |
| [NimBLE-Arduino](https://github.com/h2zero/NimBLE-Arduino) | Bluetooth моста · bridge Bluetooth | Apache-2.0 |
| [TFT_eSPI](https://github.com/Bodmer/TFT_eSPI) | екран моста · bridge display | MIT, BSD-2-Clause (FreeBSD) |
| [XPT2046_Touchscreen](https://github.com/PaulStoffregen/XPT2046_Touchscreen) | сенсор екрана · touch panel | MIT |
| [lgt8fx 3.2.2](https://github.com/dbuezas/lgt8fx) (ядро Arduino для LGT8F328P · Arduino core for the LGT8F328P) | прошивка FZ-1 · FZ-1 firmware | більшість файлів — LGPL-2.1 або новіша, частина — © LogicGreen · most files LGPL-2.1 or later, some © LogicGreen |
| [Kotlin](https://github.com/JetBrains/kotlin), [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform), [Skiko](https://github.com/JetBrains/skiko), [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines), AndroidX | програма · the app | Apache-2.0 |
| [Skia](https://skia.org) | малювання в програмі · drawing in the app | BSD-3-Clause |
| [Eclipse Temurin](https://adoptium.net), OpenJDK 17 і · and 21 | Java всередині програми · Java inside the app | GPL-2.0 with Classpath Exception |
| [openpnp-capture](https://github.com/openpnp/openpnp-capture), [openpnp-capture-java](https://github.com/openpnp/openpnp-capture-java) | захоплення відео у Windows · video capture on Windows | MIT |
| [JNA](https://github.com/java-native-access/jna) | виклик системних бібліотек · calls to system libraries | LGPL-2.1 або · or Apache-2.0 |
| [ONNX Runtime 1.23.2](https://github.com/microsoft/onnxruntime) | пошук облич у Windows · face detection on Windows | MIT |
| [FFmpeg 8.0.1](https://ffmpeg.org), збірка [JavaCPP Presets](https://github.com/bytedeco/javacpp-presets) 1.5.13 · build by JavaCPP Presets | картинка для PTZ-пульта у Windows · picture for a PTZ controller on Windows | LGPL-3.0 |
| [UVCAndroid 1.0.13](https://github.com/shiyinghan/UVCAndroid) з libuvc, libusb, libyuv, libjpeg-turbo усередині · with libuvc, libusb, libyuv, libjpeg-turbo inside | USB-камери на Android · USB cameras on Android | Apache-2.0; усередині · inside: BSD-3-Clause, LGPL-2.1, IJG |
| [esbuild 0.24.0](https://github.com/evanw/esbuild) | лише збірка вебсторінки · only builds the web page | MIT |

Готова програма для Windows містить FFmpeg окремими файлами в теці `ffmpeg`: їх можна замінити своїми. Бібліотеки NDI і драйвер DeckLink до програми не входять, їх встановлюють окремо.
The ready Windows app contains FFmpeg as separate files in the folder `ffmpeg`, so they can be replaced with your own. The NDI library and the DeckLink driver are not part of the app and are installed separately.

## Джерела знань · Sources of knowledge

- Протокол камери — «Blackmagic SDI and Bluetooth Camera Control Protocol» з посібників Blackmagic Design; межі моделей — з посібників до цих камер. The camera protocol comes from the “Blackmagic SDI and Bluetooth Camera Control Protocol” in the Blackmagic Design manuals, and the limits of the models from the manuals of those cameras.
- Команди голови Zifon — власний розбір ефіру; будову пакета спорідненої моделі описано в [zifon_pt5000](https://github.com/jdesbonnet/zifon_pt5000) (Apache-2.0). The commands of the Zifon head were worked out from the radio signal; the packet layout of a related model is described in zifon_pt5000.
- Малюнки камер у програмі, на вебсторінці й в інструкціях — власні схематичні. The camera drawings in the app, on the web page and in the instructions are our own schematic ones.
- Моделі камери, клітки, ручки, об'єктивів, голови, штатива й електронних модулів на знімках FZ-1 і моста — власні, зроблені за фотографіями та паспортами. Файлів виробників у репозиторії немає; для роботи з виробами ці моделі не призначені. The models of the camera, the cage, the handle, the lenses, the head, the tripod and the electronic modules in the pictures of FZ-1 and the bridge are our own, made from photographs and data sheets. There are no files of the manufacturers in the repository, and the models are for pictures only.
- Програми, якими зроблено моделі, плати й знімки, — OpenSCAD, Blender, KiCad, Bambu Studio — до репозиторію не входять. The programs used for the models, the boards and the pictures (OpenSCAD, Blender, KiCad, Bambu Studio) are not part of the repository.

## Торгові марки · Trademarks

Blackmagic Design, Pocket Cinema Camera, URSA, PYXIS і DeckLink, [NDI®](https://ndi.video) (Vizrt NDI AB), Zifon, Fomako, Tilta, Nikon, Lumix, Olympus, Wirecast, OBS і vMix — торгові марки відповідних компаній. Проєкт незалежний і не пов'язаний із цими компаніями.
Blackmagic Design, Pocket Cinema Camera, URSA, PYXIS and DeckLink, [NDI®](https://ndi.video) (Vizrt NDI AB), Zifon, Fomako, Tilta, Nikon, Lumix, Olympus, Wirecast, OBS and vMix are trademarks of their owners. This is an independent project, not affiliated with these companies.
