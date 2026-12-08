#!/usr/bin/env bash
set -euo pipefail
apk="$1"; abi="$2"; temp="$3"
signer="$(find "$ANDROID_HOME/build-tools" -name apksigner -type f | sort -V | tail -1)"
analyzer="$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer"
aapt="$(dirname "$signer")/aapt"
report="app/build/outputs/logs/manifest-merger-debug-report.txt"
llvm="$ANDROID_HOME/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin"
# Expected identity is the independently exported pre-build public DER.
# Re-export to a separate file and reject any change; no APK-derived expected value.
test -s "$temp/trial-cert.der"
keytool -exportcert -keystore "$temp/trial.jks" -storepass android -alias resthome-trial -file "$temp/trial-cert-check.der" >/dev/null 2>&1
cmp -s "$temp/trial-cert.der" "$temp/trial-cert-check.der" || { echo OFFLINE_TRIAL_SIGNATURE_REJECT reason=expected_certificate_changed; exit 1; }
cert="$(sha256sum "$temp/trial-cert.der" | cut -d' ' -f1)"
openssl_cert="$(LC_ALL=C openssl x509 -inform DER -in "$temp/trial-cert.der" -noout -fingerprint -sha256 | cut -d= -f2 | tr -d ':' | tr '[:upper:]' '[:lower:]')"
test "$cert" = "$openssl_cert" || { echo OFFLINE_TRIAL_SIGNATURE_REJECT reason=expected_der_fingerprint; exit 1; }
printf 'OFFLINE_TRIAL_EXPECTED_CERT abi=%s sha256=%s\n' "$abi" "$cert"
python3 validation/product-rest-home/trial-apk-audit.py "$apk" "$abi" "$analyzer" "$signer" "$llvm/llvm-nm" "$llvm/llvm-readelf" "$cert" "$temp" app/src/main/assets/rest-home/masters "$aapt" "$report"
