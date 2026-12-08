#!/usr/bin/env bash
set -euo pipefail
ndk="$ANDROID_HOME/ndk/27.2.12479018"
if [[ ! -d "$ndk" ]]; then
  "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "ndk;27.2.12479018"
fi
test -x "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
grep -Eq '^Pkg.Revision[[:space:]]*=[[:space:]]*27\.2\.12479018[[:space:]]*$' "$ndk/source.properties"
echo PINNED_RENDERER_NDK_OK
