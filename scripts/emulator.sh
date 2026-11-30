#!/usr/bin/env bash
# Runs on the CI emulator (API 35): the M3 proof with real files, the real engine and the real service.
# The numbers it prints are emulator numbers, not the owner's phone.
set -euo pipefail
mkdir -p emulator-evidence
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb logcat -c
status=0
./gradlew :app:connectedDebugAndroidTest :core:archive:connectedDebugAndroidTest --continue || status=$?
adb logcat -d -s FilesM3:I | tee emulator-evidence/m3-numbers.txt || true
if [[ $status -ne 0 ]]; then
    python3 - <<'PY'
from pathlib import Path
from xml.etree import ElementTree as ET
for report in list(Path('app/build/outputs').rglob('TEST-*.xml')) + list(Path('core/archive/build/outputs').rglob('TEST-*.xml')):
    for case in ET.parse(report).getroot().iter('testcase'):
        for failure in case.iter('failure'):
            print('FAILED', case.attrib.get('name'))
            print(failure.attrib.get('message', ''))
            print((failure.text or '')[:3000])
PY
    exit $status
fi
python3 - <<'PY'
from pathlib import Path
from xml.etree import ElementTree as ET
total = failed = 0
for report in list(Path('app/build/outputs').rglob('TEST-*.xml')) + list(Path('core/archive/build/outputs').rglob('TEST-*.xml')):
    for case in ET.parse(report).getroot().iter('testcase'):
        total += 1
        print('PASSED' if not list(case.iter('failure')) else 'FAILED', case.attrib['name'])
        failed += len(list(case.iter('failure')))
print(f'FILES_M3_TESTS total={total} failed={failed}')
PY

