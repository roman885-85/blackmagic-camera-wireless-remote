#!/usr/bin/env python3
# Збирає архів Windows на Mac, без Windows: запускач .exe і Java — з готового архіву (зібраного jpackage у Windows),
# програма й бібліотеки — з build/win/input, ресурси та msvcp140_1.dll — з build/win/extra (обидві теки робить
# `./gradlew winInput -Ptarget=windows`). Нічого з вмісту не запускає. Наявний файл не перезаписує.
#
#   python3 -I win-zip.py <версія> <тека build/win> <вихід.zip> <базовий.zip>
#
# Перед новою версією перечитати текст README нижче: у ньому названо, що вміє програма і що ще не перевірено
# (востаннє звірено з helper/*.kt для 2.2.19, 29.12.2026).
import pathlib, re, sys, time, zipfile

if len(sys.argv) != 5:
    sys.exit("python3 -I win-zip.py <версія> <тека build/win> <вихід.zip> <базовий.zip>")
VER = sys.argv[1]
WIN = pathlib.Path(sys.argv[2])
OUT = pathlib.Path(sys.argv[3])
BASE = pathlib.Path(sys.argv[4])
INPUT = WIN / "input"
EXTRA = WIN / "extra"
ROOT = "BMPCC Control/"
MAIN = "bmpcc-control-desktop.jar"

jars = [MAIN] + sorted(p.name for p in INPUT.glob("*.jar") if p.name != MAIN)
if not (INPUT / MAIN).is_file() or len(jars) < 50:
    sys.exit(f"у {INPUT} немає програми або бібліотек (jar: {len(jars)})")
for need in (EXTRA / "resources", EXTRA / "runtime-bin/msvcp140_1.dll", BASE):
    if not need.exists():
        sys.exit(f"немає {need}")
if OUT.exists():
    sys.exit(f"{OUT} уже є — не перезаписую")

def crlf(text):
    return text.replace("\r\n", "\n").replace("\n", "\r\n").encode("utf-8")

cfg = "[Application]\n" + f"app.classpath=$APPDIR\\{MAIN}\n" + "app.mainclass=ua.bmpcc.control.desktop.MainKt\n"
cfg += "".join(f"app.classpath=$APPDIR\\{j}\n" for j in jars[1:])
cfg += ("\n[JavaOptions]\n" f"java-options=-Djpackage.app-version={VER}\n" "java-options=-Dfile.encoding=UTF-8\n"
        "java-options=-Dcompose.application.resources.dir=$APPDIR\\resources\n")

bat = r'''@echo off
rem BMPCC Control: video self-test. Writes report.txt next to this file and opens it in Notepad.
cd /d "%~dp0app"
echo Checking video: NDI, capture devices, H.264 encoder, face search. This takes up to a minute...
"%~dp0runtime\bin\java.exe" -Dfile.encoding=UTF-8 -Djna.encoding=UTF-8 -Djava.awt.headless=true -Dcompose.application.resources.dir=resources -cp "*" ua.bmpcc.control.desktop.helper.HelperKt selftest > "%~dp0report.txt" 2>&1
notepad "%~dp0report.txt"
'''

with zipfile.ZipFile(BASE) as z:
    found = re.search(rb"<app-version>([^<]+)</app-version>", z.read(ROOT + "app/.jpackage.xml"))
if not found:
    sys.exit(f"у {BASE} не знайдено версію")
OLD = found.group(1).decode()

readme = f'''BMPCC Control {VER} для Windows 10 / 11 (64 біти)
English version: below / англійською — нижче

У Windows цю версію ще не запускали: усе, що можна, перевірено на Mac.
Тому спершу запустіть «Перевірка відео — Video check.bat» і збережіть звіт.

Що поставити один раз
1. NDI Tools (безкоштовно, ndi.video): без нього немає приймання NDI, спліттера й пульта через NDI.
2. Для карти Blackmagic (DeckLink, UltraStudio) — Blackmagic Desktop Video. USB-карти працюють без драйверів.

Як запустити
1. Розпакуйте архів у звичайну теку (наприклад C:\\BMPCC), не в Program Files.
2. Запустіть «Перевірка відео — Video check.bat»: звіт відкриється в Блокноті (файл report.txt).
3. Запустіть «BMPCC Control.exe».
   • Програма без цифрового підпису: якщо Windows покаже попередження SmartScreen — «Докладніше» → «Виконати в будь-якому
     разі».
   • Брандмауер спитає про доступ до мережі для «BMPCC Control» і для Java (це помічник відео): дозвольте у приватній
     мережі. Без цього не буде NDI, пульта й картинки на ньому.

Що вміє (те саме, що версія {VER} для Mac)
• камера й голова через міст, програми руху, сцени, фокус A/B/C, стеження голови за людиною чи предметом;
• блок FZ-1: стан і режим, зум і фокус важелями, швидкість, плавність і прискорення кожної осі;
• оновлення моста й блока FZ-1 із програми: «Пристрій» → «Оновлення»;
• відео з карти, USB-карти, камери або NDI; програмний спліттер NDI; шумодав і «Барвистість» для вікна й ефіру;
• зебра, фокус-асист і псевдоколір — лише у вікні програми; рівні звуку, вибір джерела, прослуховування;
• фокус по точці, об’єкту, зоні й обличчю, слідкувальний фокус;
• PTZ-пульт через NDI, VISCA й ONVIF і картинка на його екрані (rtsp://адреса-цього-ПК:8554/live).

Відмінності від Mac
• Шумодав і «Барвистість» рахує процесор (на Mac — відеокарта). Якщо ПК не встигає — шумодав «слабкий» або вимкніть його.
• Обличчя шукає інша модель (YuNet): на живій сцені її треба перевірити.
• Картинку для екрана пульта кодує вкладений ffmpeg: на відеокарті NVIDIA або Intel, якщо її немає — процесором.
• Карта Blackmagic: режим «Авто» перебирає 1080p і 720p, доки не піде сигнал (кілька секунд). Інший формат виберіть самі.
• Звук «із відеосигналу» є в карти Blackmagic (лише канали 1–2) і в джерела NDI. Для USB-карти виберіть у блоці «Звук»
  її звуковий вхід.

Важливо
• Якщо одночасно працює програма на Mac, пульту й камері відповідають обидві. «PTZ-пульт» вмикайте лише на одній.
• Адреса цього ПК для пульта має бути постійною (закріпіть її на роутері).
• У властивостях .exe лишається версія {OLD}: запускач попередній, програма всередині нова ({VER}).
• Журнали: %LOCALAPPDATA%\\BMPCC Control\\ (ptz.log — команди пульта, helper.log — відео).


BMPCC Control {VER} for Windows 10 / 11 (64-bit)

This version has not been started on Windows yet: everything that can be checked was checked on a Mac.
So run “Перевірка відео — Video check.bat” first and keep the report.

Install once
1. NDI Tools (free, ndi.video): without it there is no NDI input, no splitter and no controller over NDI.
2. For a Blackmagic card (DeckLink, UltraStudio): Blackmagic Desktop Video. USB cards work without drivers.

How to start
1. Unpack the archive into an ordinary folder (for example C:\\BMPCC), not into Program Files.
2. Run “Перевірка відео — Video check.bat”: the report opens in Notepad (the file report.txt).
3. Run “BMPCC Control.exe”.
   • The app has no digital signature: if Windows shows a SmartScreen warning, choose “More info” → “Run anyway”.
   • The firewall asks about network access for “BMPCC Control” and for Java (the video helper): allow it on private
     networks. Without it there is no NDI, no controller and no picture on it.

What it can do (the same as version {VER} for Mac)
• the camera and the head through the bridge, motion programs, scenes, focus A/B/C, the head following a person or an object;
• the FZ-1 unit: state and mode, zoom and focus levers, speed, smoothness and acceleration of each axis;
• updates of the bridge and the FZ-1 unit from the app: “Device” → “Updates”;
• video from a capture card, a USB card, a camera or NDI; the NDI splitter; noise reduction and “Vibrance” for the window
  and for air;
• zebra, focus assist and false colour in the app window only; sound levels, choice of the source, monitoring;
• focus by point, object, zone and face, follow focus;
• a PTZ controller over NDI, VISCA and ONVIF and the picture on its screen (rtsp://address-of-this-PC:8554/live).

Differences from the Mac
• Noise reduction and “Vibrance” run on the processor (on a Mac: on the graphics card). If the PC cannot keep up, set the
  noise reduction to “low” or switch it off.
• Faces are found by another model (YuNet): it has to be checked on a live scene.
• The picture for the controller screen is encoded by the ffmpeg inside: on an NVIDIA or Intel graphics card, otherwise on
  the processor.
• Blackmagic card: “Auto” tries 1080p and 720p until a signal comes (a few seconds). Choose any other format by hand.
• Sound “from the video signal” exists for a Blackmagic card (channels 1–2 only) and for an NDI source. For a USB card
  choose its sound input in the “Sound” block.

Important
• If the app is running on a Mac at the same time, both answer the controller and the camera. Switch “PTZ controller” on in
  one of them only.
• This PC needs a permanent address for the controller (fix it on the router).
• The properties of the .exe still show version {OLD}: the launcher is the previous one, the app inside is new ({VER}).
• Logs: %LOCALAPPDATA%\\BMPCC Control\\ (ptz.log: controller commands, helper.log: video).
'''

stamp = time.localtime()[:6]

def info(name):
    i = zipfile.ZipInfo(name, stamp)
    i.compress_type = zipfile.ZIP_DEFLATED
    i.external_attr = 0o644 << 16
    return i

with zipfile.ZipFile(BASE) as z, zipfile.ZipFile(OUT, "x", zipfile.ZIP_DEFLATED, compresslevel=9) as o:
    for e in z.infolist():
        n = e.filename
        if n.startswith(ROOT + "app/") and n.endswith(".jar"):
            continue
        data = z.read(e)
        if n == ROOT + "app/BMPCC Control.cfg":
            data = crlf(cfg)
        elif n == ROOT + "app/.jpackage.xml":
            data = data.replace(f"<app-version>{OLD}</app-version>".encode(), f"<app-version>{VER}</app-version>".encode())
        o.writestr(e, data, compress_type=zipfile.ZIP_DEFLATED)
    for j in jars:
        o.write(INPUT / j, ROOT + "app/" + j)
    for f in sorted((EXTRA / "resources").rglob("*")):
        if f.is_file():
            o.write(f, ROOT + "app/resources/" + f.relative_to(EXTRA / "resources").as_posix())
    o.write(EXTRA / "runtime-bin/msvcp140_1.dll", ROOT + "runtime/bin/msvcp140_1.dll")
    o.writestr(info(ROOT + "Перевірка відео — Video check.bat"), crlf(bat))
    o.writestr(info(ROOT + "ПРОЧИТАЙТЕ — README.txt"), "\ufeff".encode("utf-8") + crlf(readme))
print(OUT, OUT.stat().st_size, f"jar: {len(jars)}, запускач версії {OLD}")
