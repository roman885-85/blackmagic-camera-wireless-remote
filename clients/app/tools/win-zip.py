#!/usr/bin/env python3
# Збирає архів Windows на Mac, без Windows: запускач .exe і Java — з готового архіву (зібраного jpackage у Windows),
# програма й бібліотеки — з build/win/input, ресурси та msvcp140_1.dll — з build/win/extra (обидві теки робить
# `./gradlew winInput -Ptarget=windows`). Нічого з вмісту не запускає. Наявний файл не перезаписує.
#
#   python3 -I win-zip.py <версія> <тека build/win> <вихід.zip> <базовий.zip>
#
# Перед новою версією перечитати текст ЧИТАЙ.txt нижче: у ньому названі версія Mac і що ще не перевірено
# (востаннє звірено з helper/*.kt для 2.2.12, 25.12.2026).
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

readme = f'''BMPCC Control {VER} для Windows 10 / 11 (64-бит)

В Windows эта версия ещё ни разу не запускалась: Windows у меня нет. Всё, что можно, проверено на Mac.
Поэтому сначала запустите «Проверка видео.bat» и пришлите отчёт.

Что нужно поставить один раз
1. NDI Tools (бесплатно, ndi.video) — без него нет приёма NDI, сплиттера и пульта по NDI.
2. Для карты Blackmagic (DeckLink, UltraStudio) — Blackmagic Desktop Video. USB-карты работают без драйверов.

Как запустить
1. Распакуйте архив в обычную папку (например C:\\BMPCC), не в Program Files.
2. Запустите «Проверка видео.bat» — отчёт откроется в Блокноте (файл report.txt). Пришлите его.
3. Запустите «BMPCC Control.exe».
   • Программа не подписана: если Windows покажет предупреждение SmartScreen — «Подробнее» → «Выполнить в любом случае».
   • Брандмауэр спросит про доступ к сети для «BMPCC Control» и для Java (это помощник видео) — разрешите в частной сети.
     Без этого не будет NDI, пульта и картинки на нём.

Что умеет (как Mac-версия 2.2.12)
• камера и голова через мост, программы движения, сцены, фокус A/B/C;
• слежение головой: нажмите на человека или предмет на картинке — голова держит его в кадре;
• видео с карты, USB-карты, камеры или NDI; программный сплиттер NDI;
• шумодав и «Красочность» — одна обработка для окна и для эфира (NDI): что видно в программе, то и уходит;
• зебра, фокус-ассист и псевдоцвет — только в окне программы, в эфир не попадают;
• звук: уровни каналов в реальном времени, выбор источника звука, прослушивание на этом ПК;
• фокус по точке, объекту, зоне и лицу, следящий фокус;
• PTZ-пульт по NDI, VISCA и ONVIF и картинка на его экране (rtsp://адрес-этого-ПК:8554/live).

Отличия от Mac
• Шумодав и «Красочность» в Windows считает процессор (на Mac — видеокарта). Если ПК не успевает — шумодав «слабый»
  или «выкл.».
• Лица ищет другая модель (YuNet) — на живой сцене её надо проверить.
• Картинку для экрана пульта кодирует вложенный ffmpeg: на видеокарте NVIDIA или Intel, если нет — процессором.
• Карта Blackmagic: режим «Авто» перебирает 1080p и 720p, пока не пойдёт сигнал (несколько секунд). Если у камеры другой
  формат, выберите режим вручную.
• Звук «из видеосигнала» есть у карты Blackmagic (только каналы 1–2) и у источника NDI. У USB-карты выберите в блоке
  «Звук» её звуковой вход.

Важно
• Если одновременно работает программа на Mac, пульту и камере отвечают обе. Включайте «PTZ-пульт» только на одной.
• Адрес этого ПК пульту нужен постоянный (закрепите его на роутере).
• В свойствах .exe остаётся версия {OLD}: запускатель прежний, программа внутри новая ({VER}).
• Журналы: %LOCALAPPDATA%\\BMPCC Control\\ (ptz.log — команды пульта, helper.log — видео).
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
    o.writestr(info(ROOT + "Проверка видео.bat"), crlf(bat))
    o.writestr(info(ROOT + "ЧИТАЙ.txt"), "\ufeff".encode("utf-8") + crlf(readme))
print(OUT, OUT.stat().st_size, f"jar: {len(jars)}, запускач версії {OLD}")
