#!/usr/bin/env bash
set -euo pipefail
umask 077
scratch="$(mktemp -d "$RUNNER_TEMP/formal-android.XXXXXX")"
stage=initial
cleanup() {
  rc=$?
  trap - EXIT
  if [[ "$rc" != 0 ]]; then printf 'FORMAL_BUILD_FAILED stage=%s exit=%s\n' "$stage" "$rc"; fi
  rm -rf "$scratch" app/build/outputs/apk app/build/outputs/androidTest-results app/build/reports app/build/test-results
  exit "$rc"
}
trap cleanup EXIT
# Hosted runner, no secrets, no installation, no production API requests, no uploaded outputs.
if compgen -e | grep -q '^COAST_ANDROID_'; then
  echo 'FORMAL_BUILD_REFUSED signing environment present'; exit 1
fi
stage=ndk
ndk="$ANDROID_HOME/ndk/27.2.12479018"
if [[ ! -d "$ndk" ]]; then
  "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "ndk;27.2.12479018" >"$scratch/ndk.log" 2>&1
fi
test -x "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
grep -Eq '^Pkg.Revision[[:space:]]*=[[:space:]]*27\.2\.12479018[[:space:]]*$' "$ndk/source.properties"
printf '%s  %s\n' '0f0afe27f6592b561159e1c2e67e0e876317fd228a9a22e904a1d712aa676ff6' app/src/main/resthome-rust/Cargo.lock | sha256sum -c --status
echo 'FORMAL_PINNED_NDK_LOCK_OK'
stage=units
gradle :app:testDebugUnitTest --no-daemon --no-build-cache --no-scan --console=plain >"$scratch/unit.log" 2>&1
python3 - <<'PY'
import pathlib, xml.etree.ElementTree as ET
roots = [ET.parse(p).getroot() for p in pathlib.Path("app/build/test-results/testDebugUnitTest").glob("TEST-*.xml")]
assert roots
tests = sum(int(r.get("tests", "0")) for r in roots)
failed = sum(int(r.get("failures", "0")) + int(r.get("errors", "0")) for r in roots)
local = sum(int(r.get("tests", "0")) for r in roots if r.get("name", "").endswith(".LocalCoastTransportTest"))
assert tests > 0 and failed == 0 and local > 0
print(f"FORMAL_UNITS_OK tests={tests} failures={failed} localTransport={local}")
PY
stage=assemble
# Use default product debug identity, normal feature defaults and both renderer ABIs.
# No coastRestHomeValidation or offline-trial flags and no stable credentials.
gradle :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon --no-build-cache --no-scan --console=plain >"$scratch/build.log" 2>&1
apk=app/build/outputs/apk/debug/app-debug.apk
test -s "$apk"
test -s app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
echo 'FORMAL_ASSEMBLE_OK product=1 instrumentation=1'
stage=identity
tools_dir="$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
"$tools_dir/aapt" dump badging "$apk" >"$scratch/badging" 2>&1
"$tools_dir/apksigner" verify --verbose --print-certs "$apk" >"$scratch/signature" 2>&1
# Independently derive expected certificate from the runner's default debug keystore.
keytool -exportcert -keystore "$HOME/.android/debug.keystore" -storepass android -alias androiddebugkey -file "$scratch/debug.der" >"$scratch/keytool.log" 2>&1
stage=apk-audit
python3 validation/formal-android-build/audit.py "$apk" "$scratch/badging" "$scratch/signature" "$scratch/debug.der"
stage=jni
for abi in arm64-v8a x86_64; do
  unzip -p "$apk" "lib/$abi/libcoast_original_art.so" >"$scratch/renderer.so"
  "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm" -D --defined-only "$scratch/renderer.so" >"$scratch/symbols"
  for symbol in renderPng lastRenderTimings; do
    grep -q "Java_com_elementeracoast_app_feature_daily_resthome_NativeRaster_${symbol}$" "$scratch/symbols"
  done
done
echo 'FORMAL_JNI_SYMBOLS_OK rendererABIs=2'
echo 'FORMAL_ISOLATED_BUILD_OK publication=none stableSigning=false redistribution=NOT_CLEARED'
