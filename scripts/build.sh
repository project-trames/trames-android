#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
set -eu
root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$root"
ndk_version=28.2.13676358
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [ -z "$sdk" ]; then echo 'Set ANDROID_HOME to an Android SDK directory.' >&2; exit 1; fi
case $(uname -s) in Darwin) host=darwin-x86_64;; Linux) host=linux-x86_64;; *) echo 'Use scripts/build.ps1 on Windows.' >&2; exit 1;; esac
bin="$sdk/ndk/$ndk_version/toolchains/llvm/prebuilt/$host/bin"
if [ ! -x "$bin/aarch64-linux-android30-clang" ]; then echo "Install Android NDK $ndk_version first." >&2; exit 1; fi
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$bin/aarch64-linux-android30-clang"
export CC_aarch64_linux_android="$bin/aarch64-linux-android30-clang"
export AR_aarch64_linux_android="$bin/llvm-ar"
export RANLIB_aarch64_linux_android="$bin/llvm-ranlib"
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$root/target}"
export CARGO_INCREMENTAL=0
export CARGO_BUILD_JOBS="${CARGO_BUILD_JOBS:-4}"
python3 runtime/scripts/build-guest-cli.py
rustup target add aarch64-linux-android
features=jit
native_only=false
release=false
for argument in "$@"; do
    case "$argument" in --native-only) native_only=true;; --release) release=true;; --interpreter-only) features=;; *) echo "Unknown argument: $argument" >&2; exit 1;; esac
done
if [ "$release" = true ] && [ "$native_only" = false ]; then
    if [ -z "${TRAMES_ANDROID_SIGNING_PROPERTIES:-}" ] || [ ! -f "$TRAMES_ANDROID_SIGNING_PROPERTIES" ]; then
        echo 'Set TRAMES_ANDROID_SIGNING_PROPERTIES to the private release signing properties.' >&2
        exit 1
    fi
fi
if [ -n "$features" ]; then
    cargo build --locked --release --target aarch64-linux-android -p trames-android-core --features "$features"
else
    cargo build --locked --release --target aarch64-linux-android -p trames-android-core
fi
# Cargo can restore an older feature artifact with its original mtime. Make
# Ninja relink the selected backend even after interpreter/JIT cache switches.
touch "$CARGO_TARGET_DIR/aarch64-linux-android/release/libtrames_android_core.a"
if [ "$native_only" = false ]; then
    if [ -z "$features" ]; then echo 'Use --native-only with --interpreter-only.' >&2; exit 1; fi
    if [ "$release" = true ]; then
        ./gradlew --no-daemon --max-workers=4 -PtramesTestBuildType=release :app:assembleRelease :app:assembleReleaseAndroidTest :app:lintRelease
    else
        ./gradlew --no-daemon --max-workers=4 :app:assembleValidation :app:assembleValidationAndroidTest :app:lintValidation
    fi
fi
