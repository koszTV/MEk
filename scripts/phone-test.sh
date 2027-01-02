#!/usr/bin/env bash
# Uruchamia próby na emulatorze w GitHub Actions. APK są zbudowane wcześniej.
set -u
id=com.mek.app.proba
mkdir -p results
adb shell settings put global hide_error_dialogs 1 # okna „nie odpowiada” samego emulatora zasłaniały próbę
adb install -r app/build/outputs/apk/proba/app-proba.apk || exit 1
adb install -r app/build/outputs/apk/androidTest/proba/app-proba-androidTest.apk || exit 1
sleep 60 # świeży system aktualizuje jeszcze własne pakiety, także WebView
adb shell settings put secure show_ime_with_hard_keyboard 1
adb logcat -c
failed=0
for name in realSite layoutOnThePhone signedScriptUpdate notificationsWhileAway buttonsInNotifications pageGetsMicrophoneAndCamera pageHasNoBridgeAndAsksForAFile pickedPhotoReachesThePage savedFileArrivesWhole callOnLockedScreen keyboardDoesNotCoverTheField menuOpens comesBackAfterNoInternet loginSurvives1 loginSurvives2; do
  out="$(timeout 900 adb shell am instrument -w -e class "com.mek.app.PhoneTest#$name" $id.test/androidx.test.runner.AndroidJUnitRunner 2>&1)"
  if grep -q "OK (1 test)" <<<"$out"; then echo "PASS $name"; else echo "FAIL $name"; echo "$out" | head -40; failed=1; fi
  timeout 20 adb shell am force-stop $id
done | tee results/summary.txt
# Wydanie com.mek.app podpisane jednorazowym kluczem: instaluje się, startuje i aktualizuje na sobie.
{
  if adb install dist/MEK-test.apk && adb shell am start -W -n com.mek.app/.MainActivity && sleep 25 && adb shell pidof com.mek.app \
    && adb install -r dist/MEK-test.apk && adb shell am start -W -n com.mek.app/.MainActivity && sleep 8 && adb shell pidof com.mek.app; then echo "PASS wydanie"; else echo "FAIL wydanie"; fi
} | grep -E "PASS|FAIL" | tee -a results/summary.txt
adb logcat -d -v time -s MekTest:I AndroidRuntime:E > results/log.txt
cat results/log.txt
for f in $(adb shell 'ls /data/local/tmp/mek-*.png' 2>/dev/null | tr -d '\r'); do adb pull -q "$f" results/ || adb pull "$f" results/; done
! grep -q '^FAIL' results/summary.txt
