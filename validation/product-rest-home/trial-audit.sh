#!/usr/bin/env bash
set -euo pipefail
apk="$1"; abi="$2"; temp="$3"
signer="$(find "$ANDROID_HOME/build-tools" -name apksigner -type f | sort -V | tail -1)"
analyzer="$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer"
aapt="$(dirname "$signer")/aapt"
report="app/build/outputs/logs/manifest-merger-debug-report.txt"
llvm="$ANDROID_HOME/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin"
cert="$(keytool -exportcert -keystore "$temp/trial.jks" -storepass android -alias resthome-trial | sha256sum | cut -d' ' -f1)"
python3 validation/product-rest-home/trial-apk-audit.py "$apk" "$abi" "$analyzer" "$signer" "$llvm/llvm-nm" "$llvm/llvm-readelf" "$cert" "$temp" app/src/main/assets/rest-home/masters "$aapt" "$report"
