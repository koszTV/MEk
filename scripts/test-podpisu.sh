#!/usr/bin/env bash
# Sprawdza podpisywanie jednorazowym kluczem zrobionym przez klucz.ps1. Użycie: test-podpisu.sh FOLDER_KLUCZA APK WYNIKI
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
export MEK_SIGNING_BUNDLE; MEK_SIGNING_BUNDLE="$(cat "$1/bundle.json")"
export MEK_PIN_FILE=/brak
bash "$root/scripts/podpisz.sh" paczka "$3/pack.json" "$3/cert.der"
[[ "$2" == - ]] && exit 0
bash "$root/scripts/podpisz.sh" apk "$2" "$3/MEK-test.apk"
printf '%064d' 0 > "$3/zly.sha256"
if MEK_PIN_FILE="$3/zly.sha256" bash "$root/scripts/podpisz.sh" apk "$2" "$3/zly.apk" 2>/dev/null; then echo "Przeszedł obcy klucz"; exit 1; fi
if MEK_SIGNING_BUNDLE='{}' bash "$root/scripts/podpisz.sh" apk "$2" "$3/zly.apk" 2>/dev/null; then echo "Przeszedł zepsuty sekret"; exit 1; fi
[[ ! -e "$3/zly.apk" ]]; rm "$3/zly.sha256"
echo "Podpisywanie: obcy i zepsuty klucz odrzucone"
