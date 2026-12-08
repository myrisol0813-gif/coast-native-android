#!/usr/bin/env bash
set -euo pipefail
umask 077
apk="$1"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
sdk="$ANDROID_HOME/build-tools/37.0.0"
analyzer="$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer"
test -s "$sdk/lib/apksigner.jar"
test "$("$analyzer" manifest application-id "$apk")" = com.elementeracoast.app
test "$("$analyzer" manifest version-code "$apk")" = "$COAST_VERSION_CODE"
test "$("$analyzer" manifest version-name "$apk")" = "$COAST_VERSION_NAME"
keytool -exportcert -keystore "$COAST_ANDROID_KEYSTORE_PATH" -storepass:env COAST_ANDROID_KEYSTORE_PASSWORD -alias "$COAST_ANDROID_KEY_ALIAS" -file "$tmp/stable.der" >"$tmp/keytool.log" 2>&1 || { echo RELEASE_EXPECTED_DER_FAILED; exit 1; }
javac -cp "$sdk/lib/apksigner.jar" -d "$tmp" validation/formal-android-build/FormalCertificatePolicy.java validation/formal-android-build/FormalApkSigner.java
cp="$tmp:$sdk/lib/apksigner.jar"
java -cp "$cp" FormalApkSigner "$apk" "$tmp/stable.der"
# Require the preceding public release and its exact API digest; no replacement or upload.
prev="coast-v1-closeout-native-$((COAST_VERSION_CODE - 1))"
gh release download "$prev" --pattern '*.apk' --dir "$tmp" >"$tmp/download.log" 2>&1 || { echo RELEASE_PREVIOUS_DOWNLOAD_FAILED; exit 1; }
shopt -s nullglob
previous=("$tmp"/*.apk)
test "${#previous[@]}" = 1
name="$(basename "${previous[0]}")"
digest="$(gh api "repos/$GITHUB_REPOSITORY/releases/tags/$prev" --jq ".assets[] | select(.name == \"$name\") | .digest")"
test "$digest" = "sha256:$(sha256sum "${previous[0]}" | cut -d' ' -f1)"
test "$("$analyzer" manifest application-id "${previous[0]}")" = com.elementeracoast.app
test "$("$analyzer" manifest version-code "${previous[0]}")" = "$((COAST_VERSION_CODE - 1))"
java -cp "$cp" FormalApkSigner "${previous[0]}" "$tmp/stable.der"
echo RELEASE_SIGNER_CONTINUITY_OK
# Verify the same real JNI exports on both ABIs in the final signed bytes.
nm="$ANDROID_HOME/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
for abi in arm64-v8a x86_64; do
  unzip -p "$apk" "lib/$abi/libcoast_original_art.so" >"$tmp/renderer.so"
  "$nm" -D --defined-only "$tmp/renderer.so" >"$tmp/symbols"
  for symbol in renderPng lastRenderTimings; do
    grep -Eq "Java_com_elementeracoast_app_feature_daily_resthome_NativeRaster_${symbol}$" "$tmp/symbols"
  done
done
echo RELEASE_JNI_SYMBOLS_OK rendererABIs=2
python3 validation/formal-android-build/audit.py "$apk"
python3 scripts/ci/verify-bundled-notices.py "$apk"
