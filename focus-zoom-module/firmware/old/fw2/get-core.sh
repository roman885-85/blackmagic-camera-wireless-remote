#!/bin/bash
# Ядро для LGT8F328P (lgt8fx 3.2.2) → vendor/lgt8fx-3.2.2: завантажити з випуску автора і звірити контрольну суму.
# The board core for the LGT8F328P: download it from the author's release and check the checksum.
# Запускає build.sh, коли ядра ще немає / run by build.sh when the core is missing.
set -euo pipefail
cd "$(dirname "$0")"
URL=https://github.com/dbuezas/lgt8fx/releases/download/v3.2.2/lgt8f-3.2.2.zip
SUM=3387e9f387596c168307540a13312ff92176fc36fc588c0d5f095cd909a9b09e
V=vendor/lgt8fx-3.2.2
[ ! -e "$V" ] || { echo "$V — вже є / already there"; exit 0; }
T="$(mktemp -d "${TMPDIR:-/tmp}/lgt8fx.XXXXXX")"
echo "Завантажую ядро lgt8fx 3.2.2 / downloading the lgt8fx 3.2.2 core"
curl -fsSL --proto '=https' -o "$T/core.zip" "$URL"
if command -v shasum >/dev/null; then GOT="$(shasum -a 256 "$T/core.zip")"; else GOT="$(sha256sum "$T/core.zip")"; fi
[ "${GOT%% *}" = "$SUM" ] || { echo "Контрольна сума не збігається / wrong checksum: ${GOT%% *}"; exit 1; }
unzip -q "$T/core.zip" -d "$T"
mkdir -p vendor
mv "$T/lgt8f" "$V"
