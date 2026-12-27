#!/usr/bin/env bash
# Tworzy stały klucz podpisu MEK-a na Twoim komputerze z Linuksem. Uruchamiasz go TY, raz.
# Klucz zostaje w folderze ~/mek-klucz. Do GitHuba trafia tylko jako zaszyfrowany sekret i dopiero po Twojej zgodzie.
# Użycie: bash klucz.sh [FOLDER] [--tylko-klucz]
set -euo pipefail
umask 077
repo="koszTV/MEk"; name="MEK_SIGNING_BUNDLE"; dir="$HOME/mek-klucz"; only=0
for a in "$@"; do if [[ "$a" == --tylko-klucz ]]; then only=1; else dir="$a"; fi; done
command -v openssl >/dev/null || { echo "Brakuje programu openssl. Zainstaluj go i uruchom skrypt ponownie." >&2; exit 1; }
print_of() { openssl pkcs12 -in "$1/mek.p12" -passin "file:$1/haslo.txt" -nokeys -clcerts 2>/dev/null | openssl x509 -outform DER | sha256sum | cut -d ' ' -f1; }

if [[ -e "$dir" ]]; then
  for f in mek.p12 haslo.txt bundle.json odcisk.txt; do
    [[ -s "$dir/$f" ]] || { echo "Folder $dir istnieje, ale jest niekompletny. Nie tworzę drugiego klucza. Odzyskaj kopię." >&2; exit 1; }
  done
  [[ "$(print_of "$dir")" == "$(cat "$dir/odcisk.txt")" ]] || { echo "Pliki w $dir nie pasują do siebie. Niczego nie zmieniam." >&2; exit 1; }
  echo "Klucz już istnieje. Używam go, nie tworzę nowego."
else
  mkdir -p "$(dirname "$dir")"
  tmp="$(mktemp -d "$(dirname "$dir")/.mek-klucz-XXXXXX")"
  trap 'rm -rf -- "$tmp"' EXIT
  openssl rand -hex 24 > "$tmp/haslo.txt"
  openssl req -x509 -newkey rsa:3072 -sha256 -nodes -days 14600 -subj "/O=MEK/CN=MEK Android" -keyout "$tmp/k.pem" -out "$tmp/c.pem" 2>/dev/null
  openssl pkcs12 -export -name mek -inkey "$tmp/k.pem" -in "$tmp/c.pem" -out "$tmp/mek.p12" -passout "file:$tmp/haslo.txt"
  rm -f "$tmp/k.pem" "$tmp/c.pem"
  print_of "$tmp" > "$tmp/odcisk.txt"
  printf '{"keystore":"%s","password":"%s","certificateSha256":"%s"}\n' "$(base64 < "$tmp/mek.p12" | tr -d '\n')" "$(cat "$tmp/haslo.txt")" "$(cat "$tmp/odcisk.txt")" > "$tmp/bundle.json"
  mv -T -- "$tmp" "$dir"
  trap - EXIT
fi
echo
echo "Klucz jest w folderze: $dir"
echo "Odcisk (publiczny): $(cat "$dir/odcisk.txt")"
echo "Skopiuj cały ten folder na pendrive. Bez niego nie wydasz aktualizacji. Nikomu go nie wysyłaj, także do czatu."
[[ "$only" == 0 ]] || exit 0
echo
if command -v gh >/dev/null && gh auth status --hostname github.com >/dev/null 2>&1; then
  if gh secret list --repo "$repo" | cut -f1 | grep -qx "$name"; then
    echo "Sekret $name już jest w $repo. Nie nadpisuję go."; exit 0
  fi
  read -r -p "Dodać klucz jako zaszyfrowany sekret do $repo? Wpisz t i Enter: " answer < /dev/tty
  [[ "$answer" == [tT]* ]] || { echo "Nie dodano. Możesz uruchomić skrypt ponownie."; exit 0; }
  gh secret set "$name" --repo "$repo" < "$dir/bundle.json"
  echo "Gotowe. Napisz do Claude: klucz dodany."
else
  echo "Nie masz zalogowanego GitHub CLI (gh), więc dodaj sekret ręcznie:"
  echo "1. Otwórz https://github.com/$repo/settings/secrets/actions/new"
  echo "2. Name: $name"
  echo "3. Secret: cała zawartość pliku $dir/bundle.json (otwórz go w edytorze, Ctrl+A, Ctrl+C)"
  echo "4. Kliknij Add secret i napisz do Claude: klucz dodany."
fi
