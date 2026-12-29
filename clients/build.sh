#!/usr/bin/env bash
# Сборка клиентов BMPCC Control.
# Программы для Mac, Windows и Android — свои, на Kotlin + Compose (app/): свой интерфейс (режимы Зйомка, Картинка,
# Звук, Хлопавка, Голова, Пристрій), свои значки и ресурсы. С веб-клиентом моста (web/) общий только протокол:
# таблица параметров генерируется из web/protocol.js (app/tools/gen-params.mjs).
#   ./build.sh test      — тесты кодека протокола (веб)
#   ./build.sh mac       — программа для Mac: два .dmg — только Intel (mac-x64) и универсальный Intel + Apple Silicon
#                          (mac-universal, app/tools/mac-universal.sh; при первой сборке скачивает JDK Temurin для arm64)
#   ./build.sh windows   — программа для Windows (.zip с BMPCC Control.exe): jar-файлы готовятся здесь, сам пакет
#                          собирает app/tools/win-package.ps1 в Windows (или в виртуалке Parallels — тогда сам, см. BMPCC_WIN_VM)
#   ./build.sh android   — приложение для Android (APK)
#   ./build.sh all       — всё
# Готовое — в dist/. Нужно: Node.js 18+, JDK 17, Android SDK (ANDROID_HOME или ~/Library/Android/sdk);
# для Windows — desktop/build/win/jdk.zip (JDK 21 для Windows x64, Eclipse Temurin) и Windows с доступом к \\Mac\Home.
set -euo pipefail
cd "$(dirname "$0")"
ROOT="$PWD"
DIST="$ROOT/dist"
APP="$ROOT/app"
VERSION="$(sed -n 's/.*packageVersion = "\(.*\)".*/\1/p' "$APP/desktop/build.gradle.kts")"
VM="${BMPCC_WIN_VM:-Windows}"

step() { printf '\n==> %s\n' "$*"; }

do_test() {
  step "Тесты кодека"
  node web/test/protocol.test.mjs
  node --expose-internals web/test/names.test.mjs
  step "Тесты памяти заданных значений (веб)"
  node web/test/memo.test.mjs
  node web/test/send.test.mjs
  node web/test/boot.test.mjs
  node web/test/iris.test.mjs
  node web/test/ptz.test.mjs
  node web/test/drive.test.mjs
}

gen() {
  step "Таблица параметров из web/protocol.js"
  node "$APP/tools/gen-params.mjs"
}

do_mac() {
  step "Программа для Mac (Intel)"
  (cd "$APP/desktop" && ./gradlew --no-daemon -q macDmg)      # образ із програмою, підписаною ad-hoc
  mkdir -p "$DIST"
  cp "$APP/desktop/build/compose/binaries/main/dmg/BMPCC Control-$VERSION.dmg" "$DIST/BMPCC-Control-$VERSION-mac-x64.dmg"
  echo "  $DIST/BMPCC-Control-$VERSION-mac-x64.dmg"
  step "Программа для Mac (универсальная: Intel + Apple Silicon)"
  # Тот же jpackage-образ, но с движком Skia и для arm64 (-Puniversal=1); дальше mac-universal.sh добавляет arm64-среду Java
  # и launcher, склеивает всё lipo, подписывает каждый Mach-O ad-hoc и делает образ диска. Запускать arm64-часть на
  # Intel-Mac нельзя — проверяются структура и подписи, x64-срезы сверяются побайтно (подробности — в шапке скрипта).
  (cd "$APP/desktop" && ./gradlew --no-daemon -q createDistributable -Puniversal=1)
  "$APP/tools/mac-universal.sh" "$APP/desktop/build/compose/binaries/main/app/BMPCC Control.app" \
    "$DIST/BMPCC-Control-$VERSION-mac-universal.dmg"
  echo "  $DIST/BMPCC-Control-$VERSION-mac-universal.dmg"
}

do_windows() {
  step "Программа для Windows"
  (cd "$APP/desktop" && ./gradlew --no-daemon -q winInput -Ptarget=windows)
  [ -f "$APP/desktop/build/win/jdk.zip" ] || {
    echo "Нет desktop/build/win/jdk.zip — скачайте JDK 21 для Windows x64:"
    echo "  curl -L -o '$APP/desktop/build/win/jdk.zip' https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jdk/hotspot/normal/eclipse"
    exit 1; }
  if command -v prlctl >/dev/null && prlctl list | grep -q "$VM"; then
    prlctl exec "$VM" --current-user powershell -NoProfile -ExecutionPolicy Bypass -File \
      "${BMPCC_WIN_PS1:?путь к app\\tools\\win-package.ps1, как его видит Windows}"
    mkdir -p "$DIST"
    cp "$APP/desktop/build/win/BMPCC-Control-$VERSION-windows-x64.zip" "$DIST/"
    echo "  $DIST/BMPCC-Control-$VERSION-windows-x64.zip"
  else
    echo "Виртуалка «$VM» не запущена: в Windows выполните app\\tools\\win-package.ps1, затем заберите"
    echo "  app/desktop/build/win/BMPCC-Control-$VERSION-windows-x64.zip"
  fi
}

do_android() {
  step "Приложение для Android"
  local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
  [ -d "$sdk" ] || { echo "Не найден Android SDK ($sdk). Задайте ANDROID_HOME." >&2; exit 1; }
  local key="${BMPCC_KEY_DIR:-$HOME/Documents/bmpcc-control-key}/key.properties"
  [ -f "$key" ] || { echo "Нет ключа выпуска ($key). Создайте один раз: ./tools/make-release-key.sh" >&2; exit 1; }
  echo "sdk.dir=$sdk" > "$APP/android/local.properties"
  (cd "$APP/android" && ./gradlew --no-daemon -q assembleRelease)
  mkdir -p "$DIST"
  cp "$APP/android/app/build/outputs/apk/release/app-release.apk" "$DIST/BMPCC-Control-$VERSION-android.apk"
  echo "  $DIST/BMPCC-Control-$VERSION-android.apk"
}

case "${1:-all}" in
  test) do_test ;;
  mac) do_test; gen; do_mac ;;
  windows) do_test; gen; do_windows ;;
  android) do_test; gen; do_android ;;
  all) do_test; gen; do_mac; do_windows; do_android ;;
  *) echo "Использование: $0 {test|mac|windows|android|all}"; exit 1 ;;
esac
