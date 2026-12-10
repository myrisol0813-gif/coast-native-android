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
methods=(actualWardrobeSaveReopenCancel actualIndependentReopenCancel actualIndependentLiveAnchorThreeRooms actualIndependentFrozenAnchorAndExcerptPreview actualWebBrandedArchiveBoundary actualWebUnbrandedArchiveProductRead actualDesktopPetDragInputLifecycle actualOriginalDensityThreeRoomFrameBaseline actualLandscapeDesktopPetKeyboardAndReturn actualStaticCascadePreservesPixels actualRoomViewResizeNamePersistence actualFurnitureColorAssociationUndoSaveCancel actualRoomComposerImeResizeRestore actualExtraFurnitureRasterCoverage actualJournalFourSwitchMatrix actualAllCreatureRasterMatrix actualRoomWardrobeThemeGeometry actualHeldFlower)
if [[ "${1:-}" == --r60 ]]; then
  methods=(actualIndependentLiveAnchorThreeRooms actualOriginalDensityThreeRoomFrameBaseline actualLandscapeDesktopPetKeyboardAndReturn)
elif [[ "${1:-}" == --r63 ]]; then
  methods=(actualOriginalDensityThreeRoomFrameBaseline actualLandscapeDesktopPetKeyboardAndReturn)
elif [[ "${1:-}" == --r64 ]]; then
  methods=(actualOriginalDensityThreeRoomFrameBaseline actualLandscapeDesktopPetKeyboardAndReturn actualStaticCascadePreservesPixels)
elif [[ "${1:-}" == --r66 ]]; then
  methods=(actualWardrobeSaveReopenCancel actualIndependentFrozenAnchorAndExcerptPreview actualRoomViewResizeNamePersistence actualOriginalDensityThreeRoomFrameBaseline actualFurnitureColorAssociationUndoSaveCancel)
elif [[ "${1:-}" == --r68 ]]; then
  methods=(actualWardrobeSaveReopenCancel actualRoomViewResizeNamePersistence actualFurnitureColorAssociationUndoSaveCancel actualRoomComposerImeResizeRestore)
elif [[ "${1:-}" == --r70 ]]; then
  methods=(actualFurnitureColorAssociationUndoSaveCancel actualRoomComposerImeResizeRestore)
elif [[ "${1:-}" == --r71 ]]; then
  methods=(actualFurnitureColorAssociationUndoSaveCancel actualRoomComposerImeResizeRestore actualExtraFurnitureRasterCoverage)
elif [[ "${1:-}" == --r72 ]]; then
  methods=(actualRoomComposerImeResizeRestore actualJournalFourSwitchMatrix)
elif [[ "${1:-}" == --r73 ]]; then
  methods=(actualRoomComposerImeResizeRestore)
elif [[ "${1:-}" == --r74 ]]; then
  methods=(actualAllCreatureRasterMatrix actualRoomWardrobeThemeGeometry)
elif [[ "${1:-}" == --r76 ]]; then
  methods=(actualAllCreatureRasterMatrix actualRoomWardrobeThemeGeometry actualHeldFlower)
elif [[ "${1:-}" == --r77 ]]; then
  methods=(actualRemainingRoomWardrobeThemeGeometry actualHeldFlower)
elif [[ "${1:-}" == --r95 || "${1:-}" == --r97 ]]; then
  python3 - <<'PY'
import zipfile
with zipfile.ZipFile("app/build/outputs/apk/debug/app-debug.apk") as z:
    names=z.namelist()
    assert not any("rest-home-private-png" in n or "R95-synthetic" in n or "R95-invalid" in n or n.endswith("/badges.json") for n in names)
    print("R95_NATIVE_RUNTIME_ONLY_PNG_APK_SCOPE_OK")
PY
  methods=(actualPrivateBadgePickerSaveCancelAndScope)
  if [[ "${1:-}" == --r95 ]]; then
    methods+=(actualWardrobeSaveReopenCancel)
  fi
elif [[ "${1:-}" == --r90 ]]; then
  methods=(actualFourFeatureOrdinaryMatrixAndCancellation)
elif [[ "${1:-}" == --r86 ]]; then
  methods=(actualLocalTracksInOrdinaryRoom actualStoatCommonPrimitivePhase)
elif [[ "${1:-}" == --r85 ]]; then
  methods=(actualRemainingRoomWardrobeLandscapeGeometry actualLocalTracksInOrdinaryRoom)
elif [[ "${1:-}" == --r84 ]]; then
  methods=(actualRemainingRoomWardrobeLandscapeGeometry actualAuthoredLocalMotionTracks)
elif [[ "${1:-}" == --r82 ]]; then
  methods=(actualOrdinaryModelBehaviorMotion actualRemainingRoomWardrobeLandscapeGeometry)
elif [[ "${1:-}" == --r80 ]]; then
  methods=(actualOrdinaryModelBehaviorMotion actualRemainingRoomWardrobeThemeGeometry)
elif [[ "${1:-}" == --r78 ]]; then
  methods=(actualRemainingRoomWardrobeThemeGeometry)
fi
echo REST_HOME_DEVICE_SELECTED "${methods[*]}"
for method in "${methods[@]}"; do
  adb shell pm clear com.elementeracoast.app | grep -Fx Success
  log="$RUNNER_TEMP/wardrobe-device.log"
  rc=0
  adb shell am instrument -w -r -e class "com.elementeracoast.app.feature.daily.resthome.RestHomeWardrobeDeviceTest#$method" com.elementeracoast.app.test/androidx.test.runner.AndroidJUnitRunner >"$log" 2>&1 || rc=$?
  grep -E '^INSTRUMENTATION_STATUS: coast_checkpoint=R(5[456789]|60|64|66|67|68|69|70|71|72|74|75|76|77|78|80|82|84|85|86|89|90|92|95)_NATIVE_[A-Z_]+_OK$' "$log" || true
  grep -E '^INSTRUMENTATION_STATUS: coast_blocker=R58_NATIVE_[A-Z_]+' "$log" | head -n 40 || true
  grep -E '^INSTRUMENTATION_STATUS: coast_(scroll|navigation)=' "$log" | head -n 40 || true
  # Synthetic picker diagnostics emit only allowlisted names/labels and structural metadata.
  grep -E '^INSTRUMENTATION_STATUS: coast_picker=' "$log" | cut -c1-600 | head -n 1200 || true
  grep -E '^INSTRUMENTATION_STATUS: coast_(extra_raster|matrix|creature_matrix|theme_geometry|local_track|composer)=' "$log" || true
  grep -E '^INSTRUMENTATION_STATUS: coast_((frame|window)_metrics|render_stages|ime_geometry)=' "$log" || true
  grep -E '^INSTRUMENTATION_STATUS: coast_ui_tree=' "$log" | cut -c1-8100 | head -n 6 || true
  grep -E '^INSTRUMENTATION_STATUS: coast_ui_tree=(theme_actual_options|theme_seek_boundary|theme_seek_progress|theme_daily_destination_|missing_state|actionable_coast_drawer_daily|gift_control_missing_at_scroll_boundary|actionable_coast_drawer_appearance)' "$log" | cut -c1-8100 || true
  if [[ "$rc" = 0 ]] && grep -Fq 'OK (1 test)' "$log" && ! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|Process crashed' "$log"; then
    echo REST_HOME_DEVICE_CASE_OK "$method"
  else
    echo REST_HOME_DEVICE_CASE_FAILED "$method" "exit=$rc"
    # Synthetic runner only. Never emit exception messages or raw stack
    # strings: redact to test method, exception class and repository frames.
    python3 - "$log" <<'PY'
import re,sys
lines=open(sys.argv[1],encoding="utf-8",errors="replace").read().splitlines()
out=[]
for line in lines:
    match=re.search(r"^\s*\d+\)\s+([A-Za-z_][A-Za-z0-9_]*\([A-Za-z0-9_.$]+\))",line)
    if match: out.append("R89_JUNIT_TEST "+match.group(1))
    match=re.search(r"(?:(?:Caused by:\s*)|(?:INSTRUMENTATION_STATUS: stack=)|^|\s)([A-Za-z_$][\w.$]*(?:Exception|Error|Failure))(?=[:\s]|$)",line)
    if match: out.append("R89_JUNIT_TYPE "+match.group(1))
    match=re.search(r"\bat (com\.elementeracoast\.app\.[A-Za-z0-9_.$<>-]+\([A-Za-z0-9_]+\.kt:\d+\))",line)
    if match: out.append("R89_JUNIT_FRAME "+match.group(1))
for item in list(dict.fromkeys(out))[:50]: print(item)
print("R89_JUNIT_SUMMARY_LINES",min(len(set(out)),50))
PY
    failed=1
  fi
done
test "$failed" = 0
echo REST_HOME_SELECTED_DEVICE_CASES_OK "${methods[*]}"
# Never present the prior branded boundary as a new visual acceptance.
if [[ "${1:-}" == --r60 || "${1:-}" == --r63 || "${1:-}" == --r64 || "${1:-}" == --r66 || "${1:-}" == --r68 || "${1:-}" == --r70 || "${1:-}" == --r71 || "${1:-}" == --r72 || "${1:-}" == --r73 || "${1:-}" == --r74 || "${1:-}" == --r76 || "${1:-}" == --r77 || "${1:-}" == --r78 || "${1:-}" == --r80 || "${1:-}" == --r82 || "${1:-}" == --r84 || "${1:-}" == --r85 || "${1:-}" == --r86 || "${1:-}" == --r90 || "${1:-}" == --r95 || "${1:-}" == --r97 ]]; then
  echo R60_PRIOR_BRANDED_VISUAL_GATE_UNCHANGED_NOT_RUN
else
  echo R59_NATIVE_BRANDED_RENDER_NOT_ACCEPTED
fi
