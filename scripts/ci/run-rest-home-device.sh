#!/usr/bin/env bash
set -euo pipefail
# Only the disposable GitHub Actions emulator may be reset; never a user device.
test "${GITHUB_ACTIONS:-}" = true
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1 || test "$(adb shell getprop ro.boot.qemu | tr -d '\r')" = 1
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell svc wifi disable
adb shell svc data disable
adb shell wm size 720x1280
adb shell wm density 320
failed=0
for method in actualWardrobeSaveReopenCancel actualIndependentReopenCancel actualIndependentLiveAnchorThreeRooms actualIndependentFrozenAnchorAndExcerptPreview actualWebDualAnimalArchiveProductRead actualDesktopPetDragInputLifecycle; do
  adb shell pm clear com.elementeracoast.app | grep -Fx Success
  log="$RUNNER_TEMP/wardrobe-device.log"
  rc=0
  adb shell am instrument -w -r -e class "com.elementeracoast.app.feature.daily.resthome.RestHomeWardrobeDeviceTest#$method" com.elementeracoast.app.test/androidx.test.runner.AndroidJUnitRunner >"$log" 2>&1 || rc=$?
  grep -E '^INSTRUMENTATION_STATUS: coast_checkpoint=R5[45678]_NATIVE_[A-Z_]+_OK$' "$log" || true
  grep -E '^INSTRUMENTATION_STATUS: coast_blocker=R58_NATIVE_[A-Z_]+' "$log" | head -n 40 || true
  grep -E '^INSTRUMENTATION_STATUS: coast_ui_tree=' "$log" | cut -c1-8100 | head -n 6 || true
  if [[ "$rc" = 0 ]] && grep -Fq 'OK (1 test)' "$log" && ! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|Process crashed' "$log"; then
    echo REST_HOME_DEVICE_CASE_OK "$method"
  else
    echo REST_HOME_DEVICE_CASE_FAILED "$method" "exit=$rc"
    grep -E 'control_missing:|state_missing:|wardrobe_option_missing:|rest_home_entry_missing|AssertionError|FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed|^INSTRUMENTATION_STATUS: stack=' "$log" | head -n 20 || true
    failed=1
  fi
done
test "$failed" = 0
echo REST_HOME_NATIVE_PRODUCT_UI_OK wardrobe anchor dual-role and exact source preview
 "$log" || true
  grep -E '^INSTRUMENTATION_STATUS: coast_scroll=' "$log" | head -n 40 || true
  grep -E '^INSTRUMENTATION_STATUS: coast_ui_tree=' "$log" | cut -c1-8100 | head -n 6 || true
  if [[ "$rc" = 0 ]] && grep -Fq 'OK (1 test)' "$log" && ! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|Process crashed' "$log"; then
    echo REST_HOME_DEVICE_CASE_OK "$method"
  else
    echo REST_HOME_DEVICE_CASE_FAILED "$method" "exit=$rc"
    grep -E 'control_missing:|state_missing:|wardrobe_option_missing:|rest_home_entry_missing|AssertionError|FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed|^INSTRUMENTATION_STATUS: stack=' "$log" | head -n 20 || true
    failed=1
  fi
done
test "$failed" = 0
echo REST_HOME_NATIVE_PRODUCT_UI_OK wardrobe anchor dual-role and exact source preview
