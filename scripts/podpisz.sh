#!/usr/bin/env bash
# Podpisuje APK albo paczkę dodatków kluczem z sekretu MEK_SIGNING_BUNDLE. Tylko w zaufanym zadaniu wydania.
# Użycie: podpisz.sh apk NIEPODPISANY.apk WYNIK.apk   |   podpisz.sh paczka WYNIK.json [CERTYFIKAT.der]
set -euo pipefail
umask 077
root="$(cd "$(dirname "$0")/.." && pwd)"
: "${MEK_SIGNING_BUNDLE:?Brak sekretu MEK_SIGNING_BUNDLE}"
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
python3 - "$tmp" <<'PY'
import base64, json, os, pathlib, re, sys
p = pathlib.Path(sys.argv[1])
try:
    b = json.loads(os.environ['MEK_SIGNING_BUNDLE'].lstrip('\ufeff').strip())
    data, password, pin = base64.b64decode(b['keystore'], validate=True), b['password'], b['certificateSha256']
    assert re.fullmatch(r'[0-9a-f]{64}', pin) and re.fullmatch(r'[0-9a-f]{32,128}', password) and 0 < len(data) < 48000
    (p / 'mek.p12').write_bytes(data); (p / 'pass').write_text(password + '\n'); (p / 'pin').write_text(pin)
except Exception:
    sys.exit('Sekret MEK_SIGNING_BUNDLE jest uszkodzony. Niczego nie wydano.')
PY
unset MEK_SIGNING_BUNDLE
openssl pkcs12 -in "$tmp/mek.p12" -passin "file:$tmp/pass" -nokeys -clcerts 2>/dev/null | openssl x509 -outform DER -out "$tmp/cert.der"
print="$(sha256sum "$tmp/cert.der" | cut -d ' ' -f1)"
[[ "$print" == "$(cat "$tmp/pin")" ]] || { echo "Klucz nie zgadza się ze swoim odciskiem." >&2; exit 1; }
# Po pierwszym wydaniu odcisk jest zapisany w repo i żaden inny klucz już nie przejdzie.
known="${MEK_PIN_FILE:-$root/klucz.sha256}"
if [[ -f "$known" ]]; then [[ "$print" == "$(tr -d '[:space:]' < "$known")" ]] || { echo "To nie jest stały klucz MEK-a." >&2; exit 1; }; fi
case "${1:-}" in
  apk)
    sdk="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
    tools="$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)"
    "$tools/zipalign" -f -p 4 "$2" "$tmp/aligned.apk"
    "$tools/apksigner" sign --ks "$tmp/mek.p12" --ks-type PKCS12 --ks-pass "file:$tmp/pass" --out "$tmp/signed.apk" "$tmp/aligned.apk"
    java --class-path "$tools/lib/apksigner.jar" "$root/scripts/VerifyApkSigner.java" "$tmp/signed.apk" "$print"
    mkdir -p "$(dirname "$3")"; install -m 644 "$tmp/signed.apk" "$3" ;;
  paczka)
    python3 - "$root" "$tmp/data" "$(git -C "$root" log -1 --format=%ct)" <<'PY'
import json, pathlib, re, sys
root, out, serial = pathlib.Path(sys.argv[1]), sys.argv[2], int(sys.argv[3])
apk = int(re.search(r'versionCode = (\d+)', (root / 'app/build.gradle.kts').read_text('utf-8')).group(1))
items = json.loads((root / 'skrypty/List.json').read_text('utf-8'))
for i in items: i['code'] = (root / 'skrypty' / i['file']).read_text('utf-8')
pathlib.Path(out).write_text(json.dumps({'format': 1, 'serial': serial, 'apk': apk, 'minApk': apk, 'scripts': items}, ensure_ascii=False), 'utf-8')
PY
    openssl pkcs12 -in "$tmp/mek.p12" -passin "file:$tmp/pass" -nodes -nocerts -out "$tmp/key.pem" 2>/dev/null
    { printf 'MEK script pack v1\n'; cat "$tmp/data"; } > "$tmp/message"
    openssl dgst -sha256 -sign "$tmp/key.pem" -out "$tmp/sig" "$tmp/message"
    mkdir -p "$(dirname "$2")"
    printf '{"data":"%s","sig":"%s"}\n' "$(base64 -w0 "$tmp/data")" "$(base64 -w0 "$tmp/sig")" > "$2"
    chmod 644 "$2"
    [[ -z "${3:-}" ]] || install -m 644 "$tmp/cert.der" "$3" ;;
  *) echo "Nieznane polecenie." >&2; exit 2 ;;
esac
echo "Podpisane. Odcisk klucza: $print"
