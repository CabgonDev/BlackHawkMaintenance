#!/usr/bin/env bash
set -euo pipefail
: "${GCLOUD_PROJECT:?Local demo project is required}"
: "${FUNCTIONS_EMULATOR_HOST:?Functions emulator is required}"
: "${FIREBASE_AUTH_EMULATOR_HOST:?Auth emulator is required}"
: "${FIRESTORE_EMULATOR_HOST:?Firestore emulator is required}"
: "${FIREBASE_STORAGE_EMULATOR_HOST:?Storage emulator is required}"
report="${RUNNER_TEMP:-/tmp}/bhm-firebase-contracts.xml"
node --test --test-reporter=spec --test-reporter=junit \
  --test-reporter-destination=stdout --test-reporter-destination="$report" functions/test/*.test.js
python3 - "$report" <<'PY'
import sys
import xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
cases = list(root.iter('testcase'))
assert cases, 'Firebase test cases are missing'
for case in cases:
    assert case.find('skipped') is None, f"Skipped Firebase case: {case.attrib}"
PY
