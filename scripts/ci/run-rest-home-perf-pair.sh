#!/usr/bin/env bash
set -euo pipefail
test "${GITHUB_ACTIONS:-}" = true
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1 || test "$(adb shell getprop ro.boot.qemu | tr -d '\r')" = 1
adb shell svc wifi disable
adb shell svc data disable
adb shell wm size 720x1280
adb shell wm density 320
app=com.elementeracoast.app.resthomevalidation
testpkg="$app.test"
failed=0
for variant in before after; do
  adb install -r "$RUNNER_TEMP/r87-$variant/app.apk"
  adb install -r "$RUNNER_TEMP/r87-$variant/test.apk"
  adb shell pm clear "$app" | grep -Fx Success
  adb shell pm clear "$testpkg" | grep -Fx Success
  log="$RUNNER_TEMP/r87-$variant/device.log"
  rc=0
  echo "R87_PROFILE_VARIANT $variant"
  adb shell am instrument -w -r -e class 'com.elementeracoast.app.feature.daily.resthome.RestHomeWardrobeDeviceTest#actualRoomPerformanceProfile' "$testpkg/androidx.test.runner.AndroidJUnitRunner" >"$log" 2>&1 || rc=$?
  grep -E '^INSTRUMENTATION_STATUS: coast_(checkpoint|window_metrics|perf_profile|perf_raster)=' "$log" || true
  if [[ "$rc" = 0 ]] && grep -Fq 'OK (1 test)' "$log" && grep -Fq 'R87_NATIVE_ROOM_PERF_PROFILE_OK' "$log" && ! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|Process crashed' "$log"; then
    echo "R87_PROFILE_CASE_OK $variant"
  else
    echo "R87_PROFILE_CASE_FAILED $variant"
    grep -E 'AssertionError|state_missing:|control_missing:|Exception|FAILURES!!!|INSTRUMENTATION_FAILED|coast_ui_tree=' "$log" | cut -c1-8100 | head -n 30 || true
    failed=1
  fi
done
test "$failed" = 0
python3 - <<'PY'
import os,pathlib
root=pathlib.Path(os.environ["RUNNER_TEMP"])
def read(variant):
    lines=(root/f"r87-{variant}"/"device.log").read_text().splitlines()
    out={}
    for l in lines:
        if not l.startswith("INSTRUMENTATION_STATUS: coast_perf_profile=scenario=") or "persistentHash=" not in l: continue
        fields=dict(v.split("=",1) for v in l.split("coast_perf_profile=",1)[1].split(";"))
        out[fields["scenario"]]=fields
    assert set(out)=={"cold_quiet","warm_quiet","warm_observed"}
    return out
a,b=read("before"),read("after")
for name in a:
    for key in ("persistentHash","canvasWidth","canvasHeight","layers","actors"):
        assert a[name][key]==b[name][key],(name,key,a[name][key],b[name][key])
print("R87_NATIVE_PAIRED_STATIC_PIXELS_OK",a["cold_quiet"]["canvasWidth"],a["cold_quiet"]["canvasHeight"],a["cold_quiet"]["persistentHash"])
PY
