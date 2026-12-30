# Збірка й перевірка

**Українська** · [English](build.en.md)

Усе збирається на своєму комп'ютері, без хмари й облікових записів. Готові файли — у [релізах](https://github.com/roman885-85/blackmagic-camera-wireless-remote/releases); збирати потрібно, лише якщо хочете щось змінити.
Як усе влаштовано — [«Як це працює»](how-it-works.uk.md).

| Що | Де | Чим збирається | Де можна збирати |
|---|---|---|---|
| Прошивка моста | `src`, `platformio.ini` | PlatformIO; Node.js — щоб упакувати вебсторінку | Mac, Windows, Linux |
| Програма для Mac | `clients/app` | JDK 17, Node.js 18+, Xcode Command Line Tools | Mac |
| Програма для Windows | `clients/app` | JDK 17, Node.js 18+; пакет — у Windows | Mac + Windows |
| Програма для Android | `clients/app` | JDK 17, Node.js 18+, Android SDK 36 | Mac, Linux |
| Прошивка FZ-1 | `focus-zoom-module/firmware` | avr-gcc з пакета «Arduino AVR Boards» | Mac, Linux |
| Деталі FZ-1 | `focus-zoom-module/cad` | OpenSCAD 2026.10 | будь-де |
| Деталі корпуса моста | `bridge-case/cad` | OpenSCAD 2026.10 | Mac, Linux |
| Деталі кейса | `storage-case/cad` | OpenSCAD 2026.10 | Mac, Linux |
| Заводські плати FZ-1 | `focus-zoom-module/pcb` | KiCad 10, OpenSCAD, Python із numpy | Mac |
| Файли для Bambu Lab | `tools/bambu` | Bambu Studio 2.9.2, Python 3.9+ | Mac |
| Знімки й 3D-моделі | `focus-zoom-module/cad/render`, `bridge-case/render` | Blender 4.5 LTS, clang++ | Mac |
| Майстер прошивання | `tools/flash-wizard` | Python 3.9+ | будь-де |
| Інструкції PDF | `docs`, `focus-zoom-module/docs` | Python 3.9+, Google Chrome | Mac (шрифти PT Sans і PT Mono) |

## Прошивка моста

```
(cd tools/web-bundle && npm install)     # один раз: esbuild, щоб вебсторінка стала одним файлом
pio run                                  # → .pio/build/esp32-32e/firmware.bin
pio run -t upload                        # записати кабелем USB
tools/ota.sh bmpcc.local                 # або записати по Wi-Fi в міст, який уже працює
```

Без `npm install` прошивка теж збереться, але сторінка роздаватиметься кількома файлами й відкриватиметься повільніше.

Перед збіркою змініть пароль точки доступу — `AP_PASSWORD` у [`src/config.h`](../src/config.h). У готовій прошивці й у коді він однаковий для всіх: `bmpcc-bridge`. Цей самий пароль — ключ запису прошивки по Wi-Fi.

Прошивки, які програма носить у собі, готує `clients/tools/fw-pack.sh`: міст зі стандартним ключем і останній випуск блока FZ-1. Свій ключ міст зберігає окремо й після оновлення не втрачає.

Плата інша? Виводи — у `src/config.h`, екран — у `build_flags` файла `platformio.ini`.

## Програма BMPCC Control

```
clients/build.sh test        # тільки перевірки
clients/build.sh mac         # два образи: Intel і універсальний (Intel + Apple Silicon)
clients/build.sh windows     # файли для Windows, далі — win-package.ps1
clients/build.sh android     # підписаний APK
```

Результат — у `clients/dist`. Версію вказано в чотирьох місцях: `App.kt` (`APP_VERSION`), `desktop/build.gradle.kts`, `android/app/build.gradle.kts` і `tools/win-package.ps1`. Версія моста — у `src/version.h`.

**Mac.** Універсальний образ збирається на Mac з процесором Intel: `app/tools/mac-universal.sh` бере зібрану програму й додає другу архітектуру. Під час першої збірки він завантажує JDK Temurin 17 для Apple Silicon і звіряє контрольну суму. Підпис — ad-hoc, без Apple Developer ID.

**Windows.** На Mac готуються бібліотеки й помічники, а сам `BMPCC Control.exe` збирає jpackage у Windows:

1. Завантажте JDK 21 (Eclipse Temurin, Windows x64, zip) у `clients/app/desktop/build/win/jdk.zip`.
2. `clients/build.sh windows`.
3. У Windows запустіть `clients\app\tools\win-package.ps1`. Віртуальну машину Parallels скрипт використає сам, якщо задано `BMPCC_WIN_VM` і `BMPCC_WIN_PS1`.

Якщо змінився лише код програми, Windows не потрібна: `python3 -I clients/app/tools/win-zip.py <версія> <build/win> <новий.zip> <попередній.zip>` замінює файли в готовому архіві.

**Android.** Один раз створіть ключ підпису: `clients/tools/make-release-key.sh`. Він зберігається поза проєктом, у `~/Documents/bmpcc-control-key` (або в теці з `BMPCC_KEY_DIR`). Для проб досить `./gradlew assembleDebug` у `clients/app/android`.

Мова програми — Kotlin 2.3 і Compose 1.10; спільний код — у `clients/app/shared`. Таблицю параметрів камери (`ParamTable.kt`) створює `app/tools/gen-params.mjs` з `clients/web/protocol.js`, руками її не міняють.

## Прошивка FZ-1

```
cd focus-zoom-module/firmware
./build.sh                               # → build/FZ1.hex (кабелем USB) і build/FZ1.fz1 (по радіо, через міст)
./upload.sh /dev/cu.usbserial-XXXX       # перший запис — кабелем USB; пробує обидві швидкості завантажувача
sim/build.sh                             # імітатор блока: справжні мікрокоманди, радіо, драйвери, екран
sim/boot_all.sh                          # завантажувач: 225 сценаріїв оновлення з обривами й втратами
sim/run_app.sh "goto 0" "both 1"         # програма блока: окремі сценарії
```

Потрібен лише avr-gcc: встановіть «Arduino AVR Boards» в Arduino IDE або вкажіть теку в `AVR_GCC_BIN`. Прошивку написано під LGT8F328P, на звичайному ATmega328P вона не працює. Попередня прошивка, 2, — у `old/fw2`.

Прошивку 3 уперше записують кабелем, далі — з програми BMPCC Control: `.fz1` іде в міст, а з моста — в блок.

У моста й блока FZ-1 однаковий чіп USB (CH340). Перед записом перевірте, що під'єднано саме блок: відкриття порту моста перезавантажує міст.

## Деталі FZ-1

Моделі — `focus-zoom-module/cad/*.scad`, розміри — параметрами вгорі файлів. Готові STL лежать у `cad/stl`. Одна деталь із командного рядка:

```
cd focus-zoom-module/cad
openscad --backend=manifold -D 'part="lid"' -o box-lid.stl control_box.scad
```

Перелік деталей і перевірок — у коментарі вгорі кожного файла. Картинки для інструкцій рахує Blender: [`cad/render/ЧИТАЙ.md`](../focus-zoom-module/cad/render/ЧИТАЙ.md).

Чи витримає деталь, рахує `cad/tools/voxfem.cpp`: сили й закріплення задає текстовий файл, приклад — у коментарі вгорі.

## Корпус моста

```
bridge-case/cad/build.sh                 # усі STL
bridge-case/cad/build.sh check           # перевірки перетинів: має бути «порожньо»
```

Номери й назви деталей — у `bridge-case/parts.py`. Докладніше — [`bridge-case`](../bridge-case/README.md).

## Кейс для зберігання

```
storage-case/cad/build.sh                # усі STL
```

Гнізда лотків розраховано на деталі FZ-1 і корпус моста; розміри — на початку `storage_case.scad`. Номери й назви — у `storage-case/parts.py`. Докладніше — [`storage-case`](../storage-case/README.md).

## Заводські плати FZ-1

```
focus-zoom-module/pcb/build.sh           # плати, перевірки, файли для фабрики, креслення, інструкція 8: ≈ 12 хвилин
focus-zoom-module/pcb/build.sh doc       # лише інструкція 8
```

Схему й розведення задають скрипти в `pcb/tools`, а не файли KiCad: їх збірка перезаписує. З'єднання звіряються з макетною платою та `config.h`. Докладніше — [`pcb`](../focus-zoom-module/pcb/ЧИТАЙ.md).

## Файли для Bambu Lab

```
python3 -B tools/bambu/make.py out                 # .3mf для всіх принтерів; один: … out P1S
python3 -B tools/bambu/make.py out P1S --plastic ABS   # під інший пластик: ABS, ASA, PLA
python3 -B tools/bambu/check.py out work           # нарізати в Bambu Studio й перевірити
```

Розкладка по столах, кольори, стінки й заповнення — у `tools/bambu/plan.py`. Докладніше — [`tools/bambu`](../tools/bambu/README.md).

## Майстер прошивання

```
python3 tools/flash-wizard/src/build.py tools/flash-wizard/wizard.json flashing-wizard.html
tools/flash-wizard/test/all.sh flashing-wizard.html
```

Спершу зберіть прошивку моста: майстер бере її з `.pio/build`. Результат — один файл HTML, який працює без інтернету. Докладніше — [`tools/flash-wizard`](../tools/flash-wizard/README.md).

## Інструкції

```
python3 docs/bridge/mdpdf.py out         # інструкція моста
python3 docs/app/mdpdf.py out            # інструкція програми
python3 docs/bambu/mdpdf.py out          # друк на Bambu Lab
python3 docs/keis/mdpdf.py out           # кейс для зберігання
python3 focus-zoom-module/docs/instruktsii/mdpdf.py out parts print device flash
FZ_LANG=uk python3 focus-zoom-module/docs/sborka/build.py out/FZ-1.pdf      # або FZ_LANG=en
```

Тексти — у теках `md`, номери й назви деталей FZ-1 — лише у `focus-zoom-module/docs/sborka/parts.py`, корпуса моста — у `bridge-case/parts.py`. Картинки екрана моста робить `tools/screens/make.sh`, вебсторінки — `tools/screens/webshots.py`, програми — `docs/app/shots/make.py`.

## Перевірки без заліза

Справжні міст і камера для них не потрібні.

| Команда | Що перевіряє |
|---|---|
| `clients/build.sh test` | пакети камери, усі параметри й переклади, пам'ять значень, черга команд, діафрагма, рух голови |
| `tools/hosttest/run.sh` | веб-сервер моста, канал програми й зв'язок із камерою по Bluetooth, зібрані на комп'ютері; камера — модель, яка замовкає, зникає й рве зв'язок (`ble`, навмання — `MANY=2000`) |
| `focus-zoom-module/firmware/sim/boot_all.sh` | завантажувач FZ-1: оновлення по радіо і кабелем, обриви живлення, втрати пакетів |
| `focus-zoom-module/firmware/sim/run_app.sh "<сценарій>" …` | програма FZ-1: рух, межі, плавність, меню, радіо разом із головою |
| `tools/flash-wizard/test/all.sh <файл>` | майстер із імітаторами обох плат: запис, обриви, чужа плата |
| `tools/screens/make.sh <тека>` | екран моста: малює справжній код прошивки |

Двигун програм голови на моделі голови:

```
c++ -std=c++11 -O2 -o motion-sim tools/motion/sim.cpp src/motion.cpp && ./motion-sim
c++ -std=c++17 -O2 -I tools/motion/stub -I src -o bridge-test tools/motion/bridge_test.cpp src/motion.cpp src/ptz_protocol.cpp src/fz.cpp && ./bridge-test
```

### Імітатор моста

```
node clients/tools/mock-bridge.mjs 8788
```

Відповідає як справжній міст із камерою, головою і FZ-1, по HTTP і по UDP. Вебсторінка з ним: `http://127.0.0.1:8788/?host=127.0.0.1:8788`; програма — з адресою `--host=127.0.0.1:8788`.

- Адресу імітатора вказуйте завжди: без неї сторінка й програма шукають у мережі справжній міст і можуть керувати справжньою камерою.
- Перешкоди вмикає `/api/mockfault` (`delay`, `busy`, `drop`, `uloss` та інші), блок FZ-1 — `/api/mockfz?on=1`. Що надійшло камері — `/api/mocklog`, голові — `/api/mockhead`.

### Програма

Команди — у `clients/app/desktop`. Вікно не відкривається, крім `window`.

| Команда | Що робить |
|---|---|
| `./gradlew shot -Phost=127.0.0.1:8788 -Pout=<тека>` | знімки всіх екранів; `-Plang=en`, `-Ponly=shoot` |
| `./gradlew window` | програма зі своїми, окремими налаштуваннями |
| `./gradlew ptzSim` | команди PTZ-пульта: VISCA, ONVIF, Pelco-D, NDI; потрібен імітатор на порту 8799 |
| `./gradlew updSim`, `bootSim`, `lensSim`, `progSim`, `presetSim`, `paramSim` | оновлення моста й блока, перезапуск моста під час роботи програми, зум і фокус разом із головою, програми голови, пресети, параметри камери; той самий імітатор, порт — `-Phost=` |
| `./gradlew afSim`, `afChain`, `roiSim` | автофокус за картинкою на модельному об'єктиві |
| `./gradlew followSim`, `sightSim`, `followChain` | стеження головою |
| `./gradlew helperSim` | помічник захоплення: NDI, шумозаглушення, RTSP |

`afLive` працює зі **справжньою** камерою і крутить кільце фокуса — запускайте його свідомо.

## Випуск нової версії

1. Змініть версію в чотирьох місцях і допишіть [`CHANGELOG.md`](../CHANGELOG.md).
2. Запустіть перевірки, зберіть пакети й порахуйте `shasum -a 256`.
3. Позначте версію міткою і додайте файли до релізу: `app-vX.Y.Z`, `bridge-vX.Y.Z`, `fz1-РРРР-ММ-ДД`.
