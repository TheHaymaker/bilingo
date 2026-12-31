#!/usr/bin/env bash
# Builds libspm_jni.so (arm64-v8a) — a JNI wrapper around google/sentencepiece.
# Produces app/src/main/jniLibs/arm64-v8a/libspm_jni.so
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MAIN_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"          # app/src/main
SPM_SRC="${SPM_SRC:-$HOME/sentencepiece}"
HOST_PROTOC="${HOST_PROTOC:-$HOME/sentencepiece/build-host/_deps/protobuf-build/protoc}"
ABI="arm64-v8a"
API="${ANDROID_API:-26}"
BUILD_DIR="$SCRIPT_DIR/.build-$ABI"
JNI_LIBS_DIR="$MAIN_DIR/jniLibs/$ABI"

if [[ -z "${ANDROID_NDK_HOME:-}" || ! -d "$ANDROID_NDK_HOME" ]]; then
    echo "ERROR: ANDROID_NDK_HOME not set or invalid." >&2
    exit 1
fi
if [[ ! -d "$SPM_SRC" ]]; then
    echo "ERROR: sentencepiece source not found at $SPM_SRC" >&2
    exit 1
fi
if [[ ! -x "$HOST_PROTOC" ]]; then
    echo "ERROR: host protoc not found at $HOST_PROTOC" >&2
    exit 1
fi

rm -rf "$BUILD_DIR"
cmake -S "$SCRIPT_DIR" -B "$BUILD_DIR" \
    -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" -DANDROID_PLATFORM="android-$API" \
    -DCMAKE_BUILD_TYPE=Release \
    -DSPM_SRC_DIR="$SPM_SRC" \
    -DSPM_PROTOC_EXECUTABLE="$HOST_PROTOC" \
    -DSPM_ENABLE_SHARED=OFF -DSPM_ENABLE_TCMALLOC=OFF \
    -DSPM_USE_BUILTIN_PROTOBUF=ON

cmake --build "$BUILD_DIR" --target spm_jni --config Release -j8

mkdir -p "$JNI_LIBS_DIR"
cp -f "$BUILD_DIR/libspm_jni.so" "$JNI_LIBS_DIR/libspm_jni.so"
echo "==> Built: $JNI_LIBS_DIR/libspm_jni.so"
