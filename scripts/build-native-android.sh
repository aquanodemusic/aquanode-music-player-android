#!/usr/bin/env bash
# Builds libaquanodemusic.so (arm64-v8a) and puts it, stripped, with the NDK's libc++_shared.so into
# android/app/src/main/jniLibs/arm64-v8a/.
# Needs ANDROID_NDK (r28), or ANDROID_HOME with ndk/28.2.13676358 in it; CMake and Ninja.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
ndk="${ANDROID_NDK:-${ANDROID_HOME:-$HOME/Android/Sdk}/ndk/28.2.13676358}"
[ -f "$ndk/build/cmake/android.toolchain.cmake" ] || { echo "No NDK at $ndk (set ANDROID_NDK)" >&2; exit 1; }
host="$(ls "$ndk/toolchains/llvm/prebuilt" | head -1)"
bin="$ndk/toolchains/llvm/prebuilt/$host"
build="$root/native/build-android"

cmake -S "$root/native" -B "$build" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_shared \
    -DCMAKE_BUILD_TYPE=Release
cmake --build "$build" -j"$(nproc 2>/dev/null || echo 4)"

out="$root/android/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$out"
"$bin/bin/llvm-strip" --strip-unneeded -o "$out/libaquanodemusic.so" "$build/libaquanodemusic.so"
"$bin/bin/llvm-strip" --strip-unneeded -o "$out/libc++_shared.so" "$bin/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so"
echo "installed into $out"
