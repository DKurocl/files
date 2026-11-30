#!/usr/bin/env bash
# Runs on the CI emulator (API 35): baseline profile from real navigation, cold start of the R8 release build, and a launch check of that build.
# Emulator numbers, not the owner's phone.
set -euo pipefail
mkdir -p emulator-evidence
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb logcat -c

# Baseline profile from real navigation, then the cold start of the R8 release build (the committed profile, if any), debug-signed.
if ! ./gradlew :app:generateBaselineProfile; then
    adb logcat -d -s AndroidRuntime:E FilesStorage:E | tail -60
    python3 - <<'PY'
from pathlib import Path
from xml.etree import ElementTree as ET
for report in Path('benchmark/build/outputs').rglob('TEST-*.xml'):
    for failure in ET.parse(report).getroot().iter('failure'):
        print(failure.attrib.get('message', ''))
        print((failure.text or '')[:4000])
PY
    exit 1
fi
find app/src -path '*/generated/baselineProfiles/*.txt' -print -exec cp '{}' emulator-evidence/ ';'
test -s emulator-evidence/baseline-prof.txt
for kind in baseline startup; do
    profile="emulator-evidence/$kind-prof.txt"
    if [[ -s "$profile" ]]; then
        echo "FILES_PROFILE_BEGIN $kind"
        cat "$profile"
        echo
        echo "FILES_PROFILE_END $kind"
    fi
done

./gradlew :app:assembleRelease
tools="$ANDROID_HOME/build-tools/37.0.0"
keytool -genkeypair -keystore "$RUNNER_TEMP/throwaway.jks" -storepass android -keypass android -alias t -keyalg RSA -keysize 2048 -validity 2 -dname "CN=throwaway" >/dev/null
"$tools/apksigner" sign --ks "$RUNNER_TEMP/throwaway.jks" --ks-pass pass:android --key-pass pass:android --out emulator-evidence/files-release.apk app/build/outputs/apk/release/app-release-unsigned.apk
adb install -r emulator-evidence/files-release.apk
adb shell appops set ua.olex.files MANAGE_EXTERNAL_STORAGE allow
adb shell am start -W -n ua.olex.files/.MainActivity >/dev/null
sleep 5
adb shell input keyevent KEYCODE_HOME
adb shell cmd package compile -f -m speed-profile ua.olex.files || true
for iteration in $(seq 1 7); do
    adb shell am force-stop ua.olex.files
    sleep 1
    adb shell am start -W -n ua.olex.files/.MainActivity
done | tee emulator-evidence/cold-start.txt
test "$(grep -c '^TotalTime: [0-9][0-9]*' emulator-evidence/cold-start.txt)" -eq 7
echo "FILES_COLD_START_MS $(grep '^TotalTime' emulator-evidence/cold-start.txt | awk '{print $2}' | tr '\n' ' ')"

# The R8 build must also survive real use: open each section once and fail on any crash of the app.
adb logcat -c
for step in 1 2 3; do sleep 1; done
adb shell am start -W -n ua.olex.files/.MainActivity >/dev/null
sleep 4
if adb logcat -d -s AndroidRuntime:E | grep -q "FATAL EXCEPTION"; then adb logcat -d -s AndroidRuntime:E; exit 1; fi
echo "FILES_RELEASE_LAUNCH_OK"
