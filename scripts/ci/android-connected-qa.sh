#!/usr/bin/env bash
set -euo pipefail
# Dev's compiled endpoint is 10.0.2.2, which reaches these runner-local services.
for port in 9099 8080 9199 5001; do
  timeout 10 bash -c "until echo > /dev/tcp/127.0.0.1/$port; do sleep 1; done"
done
./gradlew :app:connectedDevDebugAndroidTest --no-daemon --console=plain --max-workers=2 \
  -Pandroid.testInstrumentationRunnerArguments.requireEmulators=true \
  -Pandroid.testInstrumentationRunnerArguments.notClass=com.cabgon.blackhawk.data.ManualOfflineStorageTest,com.cabgon.blackhawk.ui.ProductionUiActionTest,com.cabgon.blackhawk.ui.RealSikorskyPackageEmulatorTest,com.cabgon.blackhawk.ui.RealIadsPackageEmulatorTest,com.cabgon.blackhawk.data.inspection.InspectionProcessRecoveryTest
# These opt-in suites require authorized real manuals, a second process with
# network disabled, or an already authenticated physical production UI. Their
# explicit device receipts are reviewed separately; they are not CI fixtures.
python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET
reports = list(Path('app/build/outputs/androidTest-results/connected').rglob('TEST-*.xml'))
assert reports, 'Instrumentation reports are missing'
for path in reports:
    root = ET.parse(path).getroot()
    for case in root.iter('testcase'):
        assert case.find('skipped') is None, f"Skipped instrumentation case: {case.attrib}"
PY
# The connected-test runner may uninstall the target APK during cleanup.
# Reinstall the exact dev artifact before the independent startup smoke.
adb install -r app/build/outputs/apk/dev/debug/app-dev-debug.apk >/dev/null
bash scripts/ci/android-startup-smoke.sh
