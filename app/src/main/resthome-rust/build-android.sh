#!/usr/bin/env bash
set -euo pipefail
source_dir="$1"
work_dir="$2"
out_dir="$3"
abis="$4"
ndk="${ANDROID_HOME:?Android SDK required}/ndk/27.2.12479018"
if [[ ! -d "$ndk" ]]; then
  echo "Install the pinned Android NDK 27.2.12479018 first." >&2; exit 1
fi
mkdir -p "$work_dir" "$out_dir"
cp "$source_dir/Cargo.toml" "$work_dir/Cargo.toml"
mkdir -p "$work_dir/src"
cp "$source_dir/src/lib.rs" "$work_dir/src/lib.rs"
# Only copy the accepted lock. No resolver invocation in the normal build.
test -s "$source_dir/Cargo.lock" || { echo "Verified rest-home Cargo.lock is missing." >&2; exit 1; }
cp "$source_dir/Cargo.lock" "$work_dir/Cargo.lock"
# Exact same lock digest as accepted renderer CI 48062045684.
printf '%s  %s\n' '0f0afe27f6592b561159e1c2e67e0e876317fd228a9a22e904a1d712aa676ff6' "$work_dir/Cargo.lock" | sha256sum -c -
cargo fetch --locked --manifest-path "$work_dir/Cargo.toml"
IFS=',' read -ra targets <<< "$abis"
for abi in "${targets[@]}"; do
  case "$abi" in
    x86_64) target=x86_64-linux-android; key=X86_64_LINUX_ANDROID;;
    arm64-v8a) target=aarch64-linux-android; key=AARCH64_LINUX_ANDROID;;
    *) echo 'Unsupported rest-home ABI' >&2; exit 1;;
  esac
  rustup target add "$target"
  linker="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/${target}26-clang"
  env "CARGO_TARGET_${key}_LINKER=$linker" cargo build --manifest-path "$work_dir/Cargo.toml" --target "$target" --release --lib --locked --offline
  mkdir -p "$out_dir/$abi"
  cp "$work_dir/target/$target/release/libcoast_original_art.so" "$out_dir/$abi/"
done
