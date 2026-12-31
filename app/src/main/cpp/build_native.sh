#!/usr/bin/env bash
# ==============================================================================
# build_native.sh — Manual arm64-v8a native build for libtinyasr_jni.so
# ==============================================================================
# This script is run manually (NOT by Gradle) so the Android APK still compiles
# and runs offline demo mode even if Rust / Android NDK are not installed.
#
# Prerequisites:
#   1. Rust toolchain (`rustup`, `cargo`)
#   2. Android NDK (r25+ recommended), with ANDROID_NDK_HOME set
#   3. CMake 3.22+ (either on PATH or installed under Android SDK's cmake/)
#   4. TinyASR Rust source checked out at ~/tinyasr-src (override via TINYASR_SRC)
#
# Usage:
#   export ANDROID_NDK_HOME="$HOME/Library/Android/sdk/ndk/26.3.11579264"
#   ./app/src/main/cpp/build_native.sh
#
# Outputs:
#   - app/src/main/cpp/include/tinyasr.h
#   - app/src/main/jniLibs/arm64-v8a/libtinyasr.a
#   - app/src/main/jniLibs/arm64-v8a/libtinyasr_jni.so
# ==============================================================================

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MAIN_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
TINYASR_SRC="${TINYASR_SRC:-$HOME/tinyasr-src}"
ABI="arm64-v8a"
ANDROID_API="${ANDROID_API:-26}"
RUST_TARGET="aarch64-linux-android"

JNI_LIBS_DIR="$MAIN_DIR/jniLibs/$ABI"
INCLUDE_DIR="$SCRIPT_DIR/include"
BUILD_DIR="$SCRIPT_DIR/.build-$ABI"

# 1. Resolve ANDROID_NDK_HOME
if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
    if [[ -n "${ANDROID_NDK_ROOT:-}" ]]; then
        export ANDROID_NDK_HOME="$ANDROID_NDK_ROOT"
    else
        for candidate_root in "$HOME/Library/Android/sdk/ndk" "$HOME/Android/Sdk/ndk"; do
            if [[ -d "$candidate_root" ]]; then
                latest="$(ls -1 "$candidate_root" | sort -V | tail -n 1 || true)"
                if [[ -n "$latest" && -d "$candidate_root/$latest" ]]; then
                    export ANDROID_NDK_HOME="$candidate_root/$latest"
                    break
                fi
            fi
        done
    fi
fi

if [[ -z "${ANDROID_NDK_HOME:-}" || ! -d "$ANDROID_NDK_HOME" ]]; then
    echo "ERROR: ANDROID_NDK_HOME is not set or does not exist." >&2
    echo "Set it to your Android NDK directory, e.g.:" >&2
    echo "  export ANDROID_NDK_HOME=\"\$HOME/Library/Android/sdk/ndk/<version>\"" >&2
    exit 1
fi

if [[ ! -d "$TINYASR_SRC" ]]; then
    echo "ERROR: TinyASR source directory not found at: $TINYASR_SRC" >&2
    echo "Clone tinyasr to ~/tinyasr-src or override TINYASR_SRC=/path/to/tinyasr-src" >&2
    exit 1
fi

# 2. Detect NDK host prebuilt toolchain directory
HOST_OS="$(uname -s)"
case "$HOST_OS" in
    Darwin)
        if [[ -d "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/darwin-arm64" ]]; then
            HOST_TAG="darwin-arm64"
        else
            HOST_TAG="darwin-x86_64"
        fi
        ;;
    Linux)
        HOST_TAG="linux-x86_64"
        ;;
    *)
        echo "ERROR: Unsupported host OS: $HOST_OS" >&2
        exit 1
        ;;
esac

NDK_TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST_TAG"
NDK_CLANG="$NDK_TOOLCHAIN/bin/aarch64-linux-android${ANDROID_API}-clang"
NDK_AR="$NDK_TOOLCHAIN/bin/llvm-ar"
CMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"

if [[ ! -x "$NDK_CLANG" ]]; then
    echo "ERROR: NDK clang not found at: $NDK_CLANG" >&2
    exit 1
fi

# Locate CMake (PATH or Android SDK)
CMAKE_BIN="$(command -v cmake || true)"
if [[ -z "$CMAKE_BIN" ]]; then
    for sdk_root in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
        if [[ -n "$sdk_root" && -d "$sdk_root/cmake" ]]; then
            latest_cmake="$(ls -1 "$sdk_root/cmake" | sort -V | tail -n 1 || true)"
            if [[ -n "$latest_cmake" && -x "$sdk_root/cmake/$latest_cmake/bin/cmake" ]]; then
                CMAKE_BIN="$sdk_root/cmake/$latest_cmake/bin/cmake"
                break
            fi
        fi
    done
fi

if [[ -z "$CMAKE_BIN" ]]; then
    echo "ERROR: cmake (>= 3.22) not found in PATH or Android SDK." >&2
    exit 1
fi

echo "==> Using ANDROID_NDK_HOME: $ANDROID_NDK_HOME"
echo "==> Using TINYASR_SRC:      $TINYASR_SRC"
echo "==> Using CMake:            $CMAKE_BIN"

# 3. Ensure Rust Android target is installed and build libtinyasr.a
echo "==> Adding Rust target: $RUST_TARGET"
rustup target add "$RUST_TARGET"

echo "==> Building libtinyasr.a (release, --features c-api)..."
(
    cd "$TINYASR_SRC"
    CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$NDK_CLANG" \
    CC_aarch64_linux_android="$NDK_CLANG" \
    AR_aarch64_linux_android="$NDK_AR" \
    cargo build --release --target "$RUST_TARGET" --features c-api
)

STATIC_LIB_SRC="$TINYASR_SRC/target/$RUST_TARGET/release/libtinyasr.a"
if [[ ! -f "$STATIC_LIB_SRC" ]]; then
    echo "ERROR: Expected static library not produced at: $STATIC_LIB_SRC" >&2
    exit 1
fi

# 4. Stage libtinyasr.a and C headers into the Android project
mkdir -p "$JNI_LIBS_DIR" "$INCLUDE_DIR"
cp -f "$STATIC_LIB_SRC" "$JNI_LIBS_DIR/libtinyasr.a"
cp -f "$TINYASR_SRC"/include/*.h "$INCLUDE_DIR/"

echo "==> Staged libtinyasr.a -> $JNI_LIBS_DIR/libtinyasr.a"
echo "==> Staged headers      -> $INCLUDE_DIR/"

# 5. Build libtinyasr_jni.so with CMake + Android NDK toolchain
echo "==> Configuring and building libtinyasr_jni.so ($ABI, android-$ANDROID_API)..."
rm -rf "$BUILD_DIR"
"$CMAKE_BIN" \
    -S "$SCRIPT_DIR" \
    -B "$BUILD_DIR" \
    -DCMAKE_TOOLCHAIN_FILE="$CMAKE_TOOLCHAIN_FILE" \
    -DANDROID_ABI="$ABI" \
    -DANDROID_PLATFORM="android-${ANDROID_API}" \
    -DCMAKE_BUILD_TYPE=Release \
    -Dtinyasr_include="$INCLUDE_DIR" \
    -DTINYASR_LIB="$JNI_LIBS_DIR/libtinyasr.a"

"$CMAKE_BIN" --build "$BUILD_DIR" --config Release --parallel

SO_OUT="$BUILD_DIR/libtinyasr_jni.so"
if [[ ! -f "$SO_OUT" ]]; then
    echo "ERROR: Expected shared library not produced at: $SO_OUT" >&2
    exit 1
fi

cp -f "$SO_OUT" "$JNI_LIBS_DIR/libtinyasr_jni.so"
echo "==> Done! Built shared library at:"
echo "    $JNI_LIBS_DIR/libtinyasr_jni.so"
