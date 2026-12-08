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
stage=identity_quick_python
python3 -m unittest discover -s validation/formal-android-build -p test_identity.py >"$scratch/identity-tests.log" 2>&1
echo 'FORMAL_IDENTITY_PYTHON_TEST_OK groups=4'
stage=identity_quick_certificates
for alias in good bad; do
  keytool -genkeypair -keystore "$scratch/$alias.jks" -storepass android -keypass android -alias "$alias" -keyalg RSA -keysize 2048 -validity 30 -dname "CN=Fixture $alias" >"$scratch/fixture-keytool.log" 2>&1
  keytool -exportcert -keystore "$scratch/$alias.jks" -storepass android -alias "$alias" -file "$scratch/$alias.der" >>"$scratch/fixture-keytool.log" 2>&1
done
stage=identity_quick_java
classes="$scratch/apksig-classes"
mkdir -p "$classes"
javac -d "$classes" validation/formal-android-build/FormalCertificatePolicy.java validation/formal-android-build/FormalCertificatePolicyTest.java >"$scratch/policy-compile.log" 2>&1
java -cp "$classes" FormalCertificatePolicyTest "$scratch/good.der" "$scratch/bad.der" >"$scratch/policy-test.log" 2>&1
grep -Fx 'FORMAL_CERT_POLICY_TEST_OK cases=12' "$scratch/policy-test.log"
stage=identity_sdk_tools
# Same SDK build-tools revision validated in the earlier independent apksig run.
tools_dir="$ANDROID_HOME/build-tools/37.0.0"
sdk_jar="$tools_dir/lib/apksigner.jar"
analyzer="$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer"
test -x "$tools_dir/aapt" && test -x "$tools_dir/apksigner" && test -s "$sdk_jar" && test -x "$analyzer" || exit 1
grep -Eq '^Pkg.Revision[[:space:]]*=[[:space:]]*37\.0\.0[[:space:]]*$' "$tools_dir/source.properties"
cli_version="$("$tools_dir/apksigner" version 2>"$scratch/signer-version.log")"
[[ "$cli_version" =~ ^[0-9]+(\.[0-9]+){1,3}$ ]]
printf 'FORMAL_APKSIG_TOOL buildTools=37.0.0 cliVersion=%s jarSha256=%s\n' "$cli_version" "$(sha256sum "$sdk_jar" | cut -d' ' -f1)"
stage=identity_apksig_compile
javac -cp "$sdk_jar:$classes" -d "$classes" validation/formal-android-build/FormalApkSigner.java >"$scratch/apksig-compile.log" 2>&1
classpath="$classes:$sdk_jar"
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
stage=identity_manifest_app_id
"$analyzer" manifest application-id "$apk" >"$scratch/package-id" 2>"$scratch/manifest.log"
stage=identity_manifest_version_code
"$analyzer" manifest version-code "$apk" >"$scratch/version-code" 2>"$scratch/manifest.log"
stage=identity_manifest_version_name
"$analyzer" manifest version-name "$apk" >"$scratch/version-name" 2>"$scratch/manifest.log"
stage=identity_manifest_values
python3 validation/formal-android-build/identity.py package "$scratch/package-id" "$scratch/version-code" "$scratch/version-name"
stage=identity_aapt_badging
"$tools_dir/aapt" dump badging "$apk" >"$scratch/badging" 2>&1
stage=identity_badging_values
python3 validation/formal-android-build/identity.py badging "$scratch/badging"
stage=identity_gradle_signing_report
# Read actual debug variant configuration, never derive the expected signer from the APK.
gradle :app:signingReport --no-daemon --no-build-cache --no-scan --console=plain >"$scratch/signing-report.log" 2>&1
stage=identity_independent_der
python3 validation/formal-android-build/identity.py report "$scratch/signing-report.log" "$scratch/debug.der"
stage=identity_cli_crypto
"$tools_dir/apksigner" verify --verbose "$apk" >"$scratch/signature.log" 2>&1
echo 'FORMAL_CLI_CRYPTO_OK'
stage=identity_structured_apksig
if java -cp "$classpath" FormalApkSigner "$apk" "$scratch/debug.der" >"$scratch/apksig-result.log" 2>"$scratch/apksig-error.log"; then
  grep -Fx 'FORMAL_SIGNATURE_OK signerCount=1 completeDerDigestMatch=true' "$scratch/apksig-result.log"
else
  grep -Ex 'FORMAL_SIGNATURE_REJECT reason=(argument_contract|expected_digest|cryptographic_verification|signer_count|certificate_missing|certificate_encoding|scheme_signer_count|scheme_identity_mismatch|scheme_evidence_missing|signing_lineage|digest_mismatch|verifier_exception)' "$scratch/apksig-result.log" || echo 'FORMAL_SIGNATURE_REJECT reason=structured_output'
  exit 1
fi
stage=apk-audit
python3 validation/formal-android-build/audit.py "$apk"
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
