#!/usr/bin/env bash
# Ключ выпуска Android для BMPCC Control — создаётся один раз. Пароль вводит человек; на экран, в историю команд
# и в список процессов он не попадает. Ключ и key.properties лежат вне проекта (BMPCC_KEY_DIR, по умолчанию
# ~/Documents/bmpcc-control-key). Потерять их нельзя: обновление, подписанное другим ключом, телефон не поставит
# поверх старого.
set -euo pipefail
DIR="${BMPCC_KEY_DIR:-$HOME/Documents/bmpcc-control-key}"
STORE="$DIR/bmpcc-release.jks"
PROPS="$DIR/key.properties"

if [ -e "$STORE" ] || [ -e "$PROPS" ]; then
  echo "Ключ уже есть в $DIR — ничего не меняю."
  exit 0
fi

KEYTOOL="$(/usr/libexec/java_home -v 17 2>/dev/null || true)/bin/keytool"
[ -x "$KEYTOOL" ] || KEYTOOL=keytool

echo "Придумайте пароль ключа выпуска BMPCC Control: не короче 8 знаков, латинские буквы, цифры и . _ @ % + = -"
echo "Сохраните его в менеджере паролей. При вводе знаки не показываются."
read -r -s -p "Пароль: " P1; echo
read -r -s -p "Ещё раз: " P2; echo
[ "$P1" = "$P2" ] || { echo "Пароли не совпали. Запустите ещё раз."; exit 1; }
[ "${#P1}" -ge 8 ] || { echo "Слишком короткий. Запустите ещё раз."; exit 1; }
case "$P1" in *[!A-Za-z0-9._@%+=-]*) echo "Есть недопустимые знаки. Запустите ещё раз."; exit 1 ;; esac

umask 077
mkdir -p "$DIR"
BMPCC_PASS="$P1" "$KEYTOOL" -genkeypair -keystore "$STORE" -storetype PKCS12 -alias bmpcc \
  -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=BMPCC Control, O=BMPCC Bridge, C=UA" \
  -storepass:env BMPCC_PASS -keypass:env BMPCC_PASS
printf 'storeFile=%s\nstorePassword=%s\nkeyAlias=bmpcc\nkeyPassword=%s\n' "$STORE" "$P1" "$P1" > "$PROPS"
unset P1 P2

echo
echo "Готово: $DIR"
echo "Скопируйте эту папку в надёжное место (флешка или менеджер паролей)."
