#!/bin/zsh
# Проверка прошивки моста на компьютере, без платы: ответы веб-сервера (src/http_server.cpp) и команды BMPCC Link (src/link.cpp).
# Берёт нынешние исходники из src/, собирает во временной папке, слушает только 127.0.0.1 (порты 8877 и 5906). Плату не трогает.
#   ./run.sh          — обе проверки      ./run.sh http | link — одна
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
echo "временная папка сборки: $B"; exit $rc
