#!/usr/bin/env bash
# Runs only on a disposable dev emulator after connectedDevDebugAndroidTest.
set -euo pipefail
package='com.cabgon.blackhawk.dev'
report='app/build/reports/ci-startup-smoke.txt'
mkdir -p "$(dirname "$report")"
: > "$report"
adb start-server >/dev/null
printf 'Emulator ro.kernel.qemu=%s\n' "$(adb shell getprop ro.kernel.qemu 2>/dev/null | tr -d '\r')" >> "$report"
launcher="$(adb shell cmd package resolve-activity --brief "$package" 2>/dev/null | tail -n 1 | tr -d '\r')"
if [[ "$launcher" != "$package/"* ]]; then
  launcher=''
  printf 'Launcher resolution returned no explicit activity; using monkey discovery.\n' >> "$report"
fi
adb shell pm clear "$package" >/dev/null 2>&1 || true

require_login() {
  local label="$1" focus='' attempt
  for attempt in $(seq 1 30); do
    focus="$(adb shell dumpsys activity activities 2>/dev/null || true)"
    if grep -Eq '(mResumedActivity|topResumedActivity).*com\.cabgon\.blackhawk\.dev/.*LoginActivity' <<< "$focus"; then
      printf '%s: PASS\n' "$label" >> "$report"
      return
    fi
    sleep 1
  done
  printf '%s: FAIL (login did not resume)\n' "$label" >> "$report"
  printf '%s\n' "$focus" | tail -n 40 >> "$report"
  adb logcat -d -t 160 -s AndroidRuntime:W FirebaseAuth:W FirebaseAppCheck:W >> "$report" 2>&1 || true
  return 1
}

if [[ -n "$launcher" ]]; then
  adb shell am start -W -n "$launcher" >> "$report" 2>&1
else
  adb shell monkey -p "$package" 1 >> "$report" 2>&1
fi
require_login 'Clean launch requires authentication'
adb shell am force-stop "$package"
if [[ -n "$launcher" ]]; then
  adb shell am start -W -n "$launcher" >> "$report" 2>&1
else
  adb shell monkey -p "$package" 1 >> "$report" 2>&1
fi
require_login 'Process restart preserves authentication requirement'
adb shell am force-stop "$package"
if [[ -n "$launcher" ]]; then
  adb shell am start -W -n "$launcher" --ez access_already_validated true >> "$report" 2>&1
else
  adb shell monkey -p "$package" 1 >> "$report" 2>&1
fi
require_login 'External access extra cannot bypass authentication'
if adb shell appops get "$package" REQUEST_INSTALL_PACKAGES | grep -q 'allow'; then
  echo 'Fresh dev install unexpectedly has unknown-source installation permission' >&2
  exit 1
fi
printf '%s\n' 'Unknown-source installation remains a system permission: PASS' >> "$report"
cat "$report"
