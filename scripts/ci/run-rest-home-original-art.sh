#!/usr/bin/env bash
set -eu
test "${GITHUB_ACTIONS:-}" = true
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1 || test "$(adb shell getprop ro.boot.qemu | tr -d '\r')" = 1
adb shell svc wifi disable
adb shell svc data disable
adb shell wm size 720x1280
adb shell wm density 320
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
log="$RUNNER_TEMP/original-art-device.log"
rc=0
adb shell am instrument -w -r -e class com.elementeracoast.app.feature.daily.resthome.ProductRestHomeDeviceTest com.elementeracoast.app.resthomevalidation.test/androidx.test.runner.AndroidJUnitRunner >"$log" 2>&1 || rc=$?
grep -E '^PRODUCT_REST_HOME_(SAVED_LOCAL|ENTRY |ROUTE |ROUTE_LIFECYCLE_OK|RETURN |LAYER |FILTER |PERF |THREE_ROOMS_OK|TRACE |OBSERVE |NATIVE_PROBE )|^R65_NATIVE_ROOM_BACKGROUND_RESUME_OK|^INSTRUMENTATION_STATUS: coast_(checkpoint|scroll|navigation|ui_tree)=' "$log" | cut -c1-8100 | head -n 300 || true
if [ "$rc" != 0 ] || ! grep -Fq 'OK (1 test)' "$log" || grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|Process crashed' "$log"; then
  grep -E 'AssertionError|state_missing:|control_missing:|Exception|FAILURES!!!|INSTRUMENTATION_FAILED' "$log" | head -n 30 || true
  exit 1
fi
grep -F 'PRODUCT_REST_HOME_THREE_ROOMS_OK' "$log"
grep -F 'R65_NATIVE_ROOM_BACKGROUND_RESUME_OK' "$log"
grep -F 'PRODUCT_REST_HOME_ROUTE_LIFECYCLE_OK' "$log"
