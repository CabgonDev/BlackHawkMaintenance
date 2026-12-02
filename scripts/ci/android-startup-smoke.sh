#!/usr/bin/env bash
# Runs only on a disposable dev emulator after connectedDevDebugAndroidTest.
set -euo pipefail
package='com.cabgon.blackhawk.dev'
launcher="$package/com.cabgon.blackhawk.ui.StartupActivity"
report='app/build/reports/ci-startup-smoke.txt'
mkdir -p "$(dirname "$report")"
: > "$report"
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1 ]]
adb shell pm clear "$package" >/dev/null

require_login() {
  local label="$1" focus='' attempt
  for attempt in $(seq 1 30); do
    focus="$(adb shell dumpsys activity activities)"
    if grep -Eq '(mResumedActivity|topResumedActivity).*com\.cabgon\.blackhawk\.dev/.*LoginActivity' <<< "$focus"; then
      printf '%s: PASS\n' "$label" >> "$report"
      return
    fi
    sleep 1
  done
  printf '%s: FAIL (login did not resume)\n' "$label" >> "$report"
  return 1
}

adb shell am start -W -n "$launcher" >/dev/null
require_login 'Clean launch requires authentication'
adb shell am force-stop "$package"
adb shell am start -W -n "$launcher" >/dev/null
require_login 'Process restart preserves authentication requirement'
adb shell am force-stop "$package"
adb shell am start -W -n "$launcher" --ez access_already_validated true >/dev/null
require_login 'External access extra cannot bypass authentication'
if adb shell appops get "$package" REQUEST_INSTALL_PACKAGES | grep -q 'allow'; then
  echo 'Fresh dev install unexpectedly has unknown-source installation permission' >&2
  exit 1
fi
printf '%s\n' 'Unknown-source installation remains a system permission: PASS' >> "$report"
cat "$report"
