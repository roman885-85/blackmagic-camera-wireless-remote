#!/usr/bin/env bash
# Универсальная (Intel + Apple Silicon) программа для Mac.
#
# Compose/jpackage собирает приложение только под ту архитектуру, на которой работает Gradle (здесь — Intel). Скрипт берёт такое
# приложение, собранное с -Puniversal=1 (в нём лежат оба движка Skia), и добавляет вторую архитектуру:
#   * среда Java: arm64-вариант делается jlink-ом из JDK Temurin ТОЙ ЖЕ версии для arm64 (его jmods) с теми же модулями и
#     ключами, что у jpackage; все файлы Mach-O склеиваются lipo с x64-версиями. lib/modules остаётся x64-ным: образ модулей
#     от платформы не зависит (отличаются только строка платформы «macos-amd64/aarch64» и хеши в module-info) — проверено:
#     x64-JVM спокойно запускается с образом, собранным под arm64;
#   * launcher «BMPCC Control» — jpackageapplauncher из jdk.jpackage.jmod того же arm64-JDK, склеен с x64-вариантом;
#   * libskiko-macos-arm64.dylib берётся из jar движка Skia и кладётся в app/ (Skiko грузит библиотеку по skiko.library.path
#     из .cfg по ИМЕНИ с архитектурой — без файла программа на Apple Silicon не запустится);
#   * помощник захвата bmpcc-capture уже универсальный (собирается clang -arch x86_64 -arch arm64 в captureHelper);
#   * затем КАЖДЫЙ файл Mach-O подписывается ad-hoc (на Apple Silicon код arm64 без подписи не запускается), потом само
#     приложение; в конце — проверки структуры и подписей и образ диска.
# Запустить arm64-часть на Intel-машине нельзя: проверяются структура (lipo, otool, codesign), а x64-срезы — побайтно с исходными.
#
# Использование: mac-universal.sh <«BMPCC Control.app» из createDistributable -Puniversal=1> <выходной.dmg> [архив JDK arm64 .tar.gz]
# Нужны: JDK 17 (x64) той же версии, что JDK_VER (JAVA_HOME или /usr/libexec/java_home -v 17), lipo, codesign, hdiutil, otool.
# Без третьего аргумента архив JDK скачивается (проверяется SHA-256). Ничего рекурсивно не удаляется: рабочая тека (WORK) —
# своя, во временной папке; её путь печатается в конце.
set -euo pipefail

JDK_VER="17.0.21.1+2"
JDK_FILE="OpenJDK17U-jdk_aarch64_mac_hotspot_17.0.21.1_2.tar.gz"
JDK_URL="https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/$JDK_FILE"
JDK_SHA256="2a88ccb044a8fb00957be93245da6357c11b55717511509d147cbcc5d93b2109"

APP_IN="${1:?нужен путь к BMPCC Control.app}"
OUT_DMG="${2:?нужен путь к выходному .dmg}"
JDK_TGZ="${3:-}"

fail() { printf '\nОШИБКА: %s\n' "$*" >&2; exit 1; }
step() { printf '\n==> %s\n' "$*"; }

[ "$(uname -s)" = Darwin ] || fail "только на macOS"
[ -d "$APP_IN/Contents/runtime/Contents/Home" ] || fail "не похоже на приложение jpackage: $APP_IN"
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17)}"
HOST_VER="$(sed -n 's/^JAVA_RUNTIME_VERSION="\(.*\)"/\1/p' "$JAVA_HOME/release")"
[ "$HOST_VER" = "$JDK_VER" ] || fail "JDK этой машины $HOST_VER, а arm64-JDK в скрипте $JDK_VER: jlink требует одну версию — поправьте JDK_* вверху скрипта"
[ "$(lipo -archs "$JAVA_HOME/lib/libjava.dylib")" = x86_64 ] || fail "JAVA_HOME должен быть x64-JDK (хост — Intel)"

WORK="$(mktemp -d "${TMPDIR:-/tmp}/bmpcc-univ.XXXXXX")"
APP="$WORK/BMPCC Control.app"
printf 'рабочая тека: %s\n' "$WORK"

# ---------------------------------------------------------------------------------------------------------- JDK arm64
step "JDK Temurin $JDK_VER для arm64"
if [ -z "$JDK_TGZ" ]; then
  JDK_TGZ="$WORK/$JDK_FILE"
  curl -sS -L --fail --max-time 900 -o "$JDK_TGZ" "$JDK_URL"
fi
echo "$JDK_SHA256  $JDK_TGZ" | shasum -a 256 -c - >/dev/null || fail "контрольная сумма архива JDK не совпала"
mkdir "$WORK/jdk-arm64"
tar -xzf "$JDK_TGZ" -C "$WORK/jdk-arm64"
ARM_HOME="$(ls -d "$WORK"/jdk-arm64/*/Contents/Home | head -1)"
[ "$(lipo -archs "$ARM_HOME/lib/libjava.dylib")" = arm64 ] || fail "в архиве JDK нет arm64"
[ "$(sed -n 's/^JAVA_RUNTIME_VERSION="\(.*\)"/\1/p' "$ARM_HOME/release")" = "$JDK_VER" ] || fail "версия JDK в архиве не $JDK_VER"
echo "  $ARM_HOME"

# ---------------------------------------------------------------------------------------------------------- копия приложения
step "Копия приложения"
ditto "$APP_IN" "$APP"
RT_X64="$APP/Contents/runtime"
ls "$APP/Contents/app"/skiko-awt-runtime-macos-arm64-*.jar >/dev/null 2>&1 || fail "в app/ нет skiko-awt-runtime-macos-arm64 (собирайте с -Puniversal=1)"

# ---------------------------------------------------------------------------------------------------------- среда Java arm64
step "Среда Java для arm64 (jlink)"
MODS="$(sed -n 's/^MODULES="\(.*\)"/\1/p' "$RT_X64/Contents/Home/release" | tr ' ' ',')"
echo "  модули: $MODS"
"$JAVA_HOME/bin/jlink" --module-path "$ARM_HOME/jmods" --add-modules "$MODS" --output "$WORK/rt-arm64" \
  --strip-native-commands --strip-debug --no-man-pages --no-header-files
[ "$(lipo -archs "$WORK/rt-arm64/lib/server/libjvm.dylib")" = arm64 ] || fail "jlink сделал не arm64-среду"       # в release у jlink нет OS_ARCH

# Мой jlink с теми же ключами даёт тот же lib/modules, что jpackage (проверено cmp): иначе набор ключей разошёлся бы с jpackage
step "Склейка файлов Mach-O среды (lipo)"
ORIG="$WORK/x64-orig"; mkdir "$ORIG"
USED="$WORK/arm-used.txt"; : > "$USED"
n=0
while IFS= read -r -d '' f; do
  lipo -archs "$f" >/dev/null 2>&1 || continue                          # не Mach-O
  rel="${f#"$RT_X64"/}"
  case "$rel" in
    Contents/MacOS/libjli.dylib) arm_rel="lib/libjli.dylib" ;;
    Contents/Home/*)             arm_rel="${rel#Contents/Home/}" ;;
    *) fail "неожиданный файл Mach-O в среде: $rel" ;;
  esac
  arm="$WORK/rt-arm64/$arm_rel"
  [ -f "$arm" ] || fail "нет arm64-пары для $rel ($arm_rel)"
  [ "$(lipo -archs "$f")" = x86_64 ] || fail "в x64-приложении не-x64 файл: $rel"
  [ "$(lipo -archs "$arm")" = arm64 ] || fail "arm64-пара не arm64: $arm_rel"
  cp "$f" "$ORIG/$n.x64"                                                  # исходный x64 — для побайтной проверки среза
  mode="$(stat -f %Lp "$f")"
  lipo -create "$f" "$arm" -output "$f.univ"
  chmod "$mode" "$f.univ"; mv "$f.univ" "$f"
  printf '%s\n' "$arm_rel" >> "$USED"
  printf '%s\t%s\n' "$n" "$rel" >> "$ORIG/index.txt"
  n=$((n + 1))
done < <(find "$RT_X64" -type f -print0)
echo "  склеено файлов: $n"
# все Mach-O arm64-среды должны были найти пару
while IFS= read -r -d '' f; do
  lipo -archs "$f" >/dev/null 2>&1 || continue
  rel="${f#"$WORK/rt-arm64"/}"
  grep -qxF "$rel" "$USED" || fail "arm64-файл без x64-пары (потерялся бы): $rel"
done < <(find "$WORK/rt-arm64" -type f -print0)

# ---------------------------------------------------------------------------------------------------------- launcher
step "Launcher (jpackageapplauncher)"
"$JAVA_HOME/bin/jmod" extract --dir "$WORK/jpkg-arm64" "$ARM_HOME/jmods/jdk.jpackage.jmod"
ARM_LAUNCHER="$WORK/jpkg-arm64/classes/jdk/jpackage/internal/resources/jpackageapplauncher"
[ -f "$ARM_LAUNCHER" ] || fail "в jdk.jpackage.jmod нет jpackageapplauncher"
[ "$(lipo -archs "$ARM_LAUNCHER")" = arm64 ] || fail "launcher из jmod не arm64"
LAUNCHER="$APP/Contents/MacOS/BMPCC Control"
[ "$(lipo -archs "$LAUNCHER")" = x86_64 ] || fail "launcher приложения не x64"
cp "$LAUNCHER" "$ORIG/launcher.x64"
mode="$(stat -f %Lp "$LAUNCHER")"
lipo -create "$LAUNCHER" "$ARM_LAUNCHER" -output "$LAUNCHER.univ"
chmod "$mode" "$LAUNCHER.univ"; mv "$LAUNCHER.univ" "$LAUNCHER"

# ---------------------------------------------------------------------------------------------------------- Skia arm64
step "Движок Skia для arm64"
unzip -p "$(ls "$APP/Contents/app"/skiko-awt-runtime-macos-arm64-*.jar | head -1)" libskiko-macos-arm64.dylib > "$APP/Contents/app/libskiko-macos-arm64.dylib"
chmod 644 "$APP/Contents/app/libskiko-macos-arm64.dylib"
[ "$(lipo -archs "$APP/Contents/app/libskiko-macos-arm64.dylib")" = arm64 ] || fail "libskiko-macos-arm64.dylib из jar не arm64"
[ -f "$APP/Contents/app/libskiko-macos-x64.dylib" ] || fail "нет libskiko-macos-x64.dylib в app/"
grep -q 'skiko.library.path=\$APPDIR' "$APP/Contents/app/BMPCC Control.cfg" || fail "в .cfg нет skiko.library.path=\$APPDIR"

# ---------------------------------------------------------------------------------------------------------- проверка x64-срезов
step "x64-срезы совпадают с исходными (побайтно)"
while IFS=$'\t' read -r idx rel; do
  lipo -thin x86_64 "$RT_X64/$rel" -output "$WORK/thin.x64"
  cmp -s "$WORK/thin.x64" "$ORIG/$idx.x64" || fail "x64-срез изменился: $rel"
done < "$ORIG/index.txt"
lipo -thin x86_64 "$LAUNCHER" -output "$WORK/thin.x64"
cmp -s "$WORK/thin.x64" "$ORIG/launcher.x64" || fail "x64-срез launcher изменился"
echo "  ок"

# ---------------------------------------------------------------------------------------------------------- подписи
step "Подпись всех файлов Mach-O (ad-hoc)"
sign() { codesign --force --sign - "$@"; }
sn=0
while IFS= read -r -d '' f; do
  lipo -archs "$f" >/dev/null 2>&1 || continue
  case "$f" in
    # Право запуска — до подписи: createDistributable кладёт ресурс без него, и до 2.2.9 его выставляла сама программа
    # при первом запуске (с образа «только чтение» или у другого пользователя захват тогда не стартовал).
    */Contents/app/resources/bmpcc-capture) chmod 755 "$f"; sign --identifier ua.bmpcc.control.capture "$f" ;;
    *) sign "$f" ;;
  esac
  sn=$((sn + 1))
done < <(find "$APP" -type f -print0)
echo "  подписано файлов: $sn"
( cd "$APP/Contents/app" && shasum -a 256 libskiko-macos-arm64.dylib | cut -d' ' -f1 | tr -d '\n' > libskiko-macos-arm64.dylib.sha256 )
sign --deep "$APP"
codesign --verify --deep --strict "$APP"

# ---------------------------------------------------------------------------------------------------------- проверки
step "Проверки структуры и подписей"
bad=0
while IFS= read -r -d '' f; do
  lipo -archs "$f" >/dev/null 2>&1 || continue
  a="$(lipo -archs "$f")"
  case "$f" in
    */libskiko-macos-arm64.dylib) want="arm64" ;;
    */libskiko-macos-x64.dylib)   want="x86_64" ;;
    */Contents/app/resources/bmpcc-capture|*/Contents/runtime/*|*/Contents/MacOS/*) want="x86_64 arm64" ;;
    *) want="" ;;
  esac
  [ -z "$want" ] || [ "$a" = "$want" ] || { echo "  архитектуры $a вместо $want: ${f#"$APP"/}"; bad=1; }
  codesign -vv "$f" >/dev/null 2>&1 || { echo "  подпись не проходит: ${f#"$APP"/}"; bad=1; }
  # без hardened runtime (флаг runtime в подписи): иначе библиотека Skia с другой подписью не загрузится
  codesign -dv "$f" 2>&1 | grep -q 'flags=.*runtime' && { echo "  hardened runtime в подписи: ${f#"$APP"/}"; bad=1; }
done < <(find "$APP" -type f -print0)
[ "$bad" = 0 ] || fail "проверки не пройдены"
# зависимости arm64-срезов: только системные библиотеки и @rpath/@loader_path
for f in "$APP/Contents/MacOS/BMPCC Control" "$APP/Contents/runtime/Contents/MacOS/libjli.dylib" "$APP/Contents/runtime/Contents/Home/lib/server/libjvm.dylib" "$APP/Contents/app/resources/bmpcc-capture"; do
  otool -arch arm64 -L "$f" | tail -n +2 | awk '{print $1}' | while read -r dep; do
    case "$dep" in /usr/lib/*|/System/*|@rpath/*|@loader_path/*|@executable_path/*) ;; *) echo "  внимание: зависимость $dep у ${f#"$APP"/}" ;; esac
  done
done
echo "  launcher: $(lipo -archs "$LAUNCHER"); libjli: $(lipo -archs "$APP/Contents/runtime/Contents/MacOS/libjli.dylib"); помощник: $(lipo -archs "$APP/Contents/app/resources/bmpcc-capture")"
echo "  версия: $(defaults read "$APP/Contents/Info.plist" CFBundleShortVersionString), минимум macOS: $(defaults read "$APP/Contents/Info.plist" LSMinimumSystemVersion 2>/dev/null || echo '—')"

# ---------------------------------------------------------------------------------------------------------- образ диска
step "Образ диска"
STAGE="$WORK/dmg-stage"; mkdir "$STAGE"
ditto "$APP" "$STAGE/BMPCC Control.app"                                  # ярлыка на /Applications в образе нет: см. журнал, авария 04.12.2026
mkdir -p "$(dirname "$OUT_DMG")"
[ ! -e "$OUT_DMG" ] || rm -f "$OUT_DMG"
hdiutil create -quiet -volname "BMPCC Control" -srcfolder "$STAGE" -ov -format UDZO "$OUT_DMG"
hdiutil verify -quiet "$OUT_DMG"
echo "  $OUT_DMG ($(stat -f %z "$OUT_DMG") Б)"
echo
echo "Готово. Рабочая тека со всем промежуточным: $WORK (можно удалить вручную)."
