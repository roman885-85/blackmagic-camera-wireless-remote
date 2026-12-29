#!/bin/zsh
# Проверка прошивки моста на компьютере, без платы: ответы веб-сервера (src/http_server.cpp) и команды BMPCC Link (src/link.cpp).
# Берёт нынешние исходники из src/, собирает во временной папке, слушает только 127.0.0.1 (порты 8877 и 5906). Плату не трогает.
#   ./run.sh          — все проверки      ./run.sh http | link | slide | heal | ble | wifi | beacon — одна
# slide — переходы между страницами экрана на модели панели ILI9341 (tools/screens/panel.h): каждый кадр, который увидит глаз.
# heal  — экран следит за собой: панель сбита, сброшена, не читается, помехи на шине — за сколько картинка снова цела. SEED=n — другие случайные числа.
set -e
H=${0:A:h}; SRC=$H/../../src; B=$(mktemp -d "${TMPDIR:-/tmp}/bmpcc-host.XXXXXX"); rc=0
one() { local w=$1; mkdir -p $B/$w; cp $H/$w/main.cpp $H/$w/test.py $B/$w/; cp -R $H/$w/stub $B/$w/stub; cd $B/$w; }
if [[ -z $1 || $1 == http ]]; then
  one http; cp $SRC/http_server.cpp $SRC/http_server.h .
  c++ -std=c++17 -O1 -w -pthread -I stub -I . -o host main.cpp
  ./host 8877 > host.log 2>&1 & P=$!; sleep 0.7; python3 -I test.py || rc=1; kill $P 2>/dev/null || true
fi
if [[ -z $1 || $1 == link ]]; then
  one link; sed 's/PORT = 5006;/PORT = 5906;/' $SRC/link.cpp > link_test.cpp; cp $SRC/link.h .
  c++ -std=c++17 -O1 -w -pthread -I stub -I . -o host main.cpp; python3 -I test.py $B/link || rc=1
fi
if [[ -z $1 || $1 == slide ]]; then
  c++ -std=c++17 -O2 -w -DBMPCC_PANEL -include random -include functional -I $H/../screens/stub -I $SRC -o $B/slide $H/../screens/slide_test.cpp
  $B/slide > $B/slide.log || rc=1; grep "✗" $B/slide.log || true; tail -1 $B/slide.log
fi
if [[ -z $1 || $1 == heal ]]; then
  c++ -std=c++17 -O2 -w -DBMPCC_PANEL -include random -include functional -I $H/../screens/stub -I $SRC -o $B/heal $H/../screens/heal_test.cpp
  for i in 0 1 2 3 4 5; do $B/heal ${SEED:-1} $i 6 > $B/heal.$i.log & done; wait
  grep -h "✗" $B/heal.?.log || true; cat $B/heal.?.log | awk '/^перевірок/ { a += $2; b += $5; n++ } END { print "экран сам себя лечит: проверок " a ", с ошибками " b; exit b || n != 6 }' || rc=1
fi
# ble — связь с камерой (src/camera_ble.cpp) на модели камеры и библиотеки NimBLE: обрывы в любой момент, «подключена, но молчит», зависший
#       Bluetooth. Час работы — доли секунды. MANY=2000 — больше случайных прогонов; ./ble -v N — один сценарий с журналом.
if [[ -z $1 || $1 == ble ]]; then
  mkdir -p $B/ble; cp $H/ble/main.cpp $B/ble/; cp -R $H/ble/stub $B/ble/stub; cd $B/ble
  cp $SRC/{camera_ble.cpp,camera_ble.h,ble_beacon.h,net_watch.h,camera_store.h,camera_state.h,camera_extras.h,bmd_protocol.h,fz.h,ptz.h} .
  print '#pragma once\n#define BRIDGE_BLE_NAME "BMPCC-Bridge"' > config.h
  c++ -std=c++17 -O1 -w -I stub -I . -o ble main.cpp
  ./ble s=${MANY:-300} > ble.log 2>&1 || rc=1; grep "FAIL" ble.log || true; tail -1 ble.log
fi
# wifi — «завжди найсильніша точка Wi-Fi» (src/wifi_roam.h, wifi_manager.cpp, net_watch.cpp) на модели модуля и точек вокруг: точка не пускает,
#        без адреса, без сети за ней, пропала, мост унесли, кто-то управляет, идёт обновление. MANY=2000 — больше; ./wifi -v N M — случай M сценария N с журналом.
if [[ -z $1 || $1 == wifi ]]; then
  mkdir -p $B/wifi; cp $H/wifi/main.cpp $B/wifi/; cp -R $H/wifi/stub $B/wifi/stub; cd $B/wifi
  cp $SRC/{wifi_manager.cpp,wifi_manager.h,wifi_roam.h,net_watch.cpp,net_watch.h,json_util.h,camera_ble.h,camera_state.h,bmd_protocol.h,fz.h,ptz.h,version.h} .
  c++ -std=c++17 -O1 -w -I stub -I . -o wifi main.cpp
  ./wifi s=${MANY:-160} > wifi.log 2>&1 || rc=1; grep "FAIL" wifi.log || true; tail -1 wifi.log
fi
# beacon — маячок Bluetooth, которым представляются модули nRF24 при проверке радио (src/ble_beacon.h): разбор побитно по описанию Bluetooth.
if [[ -z $1 || $1 == beacon ]]; then
  mkdir -p $B/beacon; c++ -std=c++17 -O1 -w -I $SRC -o $B/beacon/gen $H/beacon/main.cpp; $B/beacon/gen | python3 -I $H/beacon/test.py | tail -1 || rc=1
fi
echo "временная папка сборки: $B"; exit $rc
