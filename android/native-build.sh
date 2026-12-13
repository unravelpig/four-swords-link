#!/usr/bin/env bash
# Builds the mgba_splitscreen core + our JNI frontend for Android into app/src/main/jniLibs.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
NDK=${NDK:-${ANDROID_NDK_HOME:-$HOME/Data/android-sdk-extra/ndk/29.0.14206865}}  # set NDK or ANDROID_NDK_HOME (tested with NDK 29)
API=24
for ABI in ${ABIS:-arm64-v8a armeabi-v7a x86_64}; do
  B=$ROOT/build-android-$ABI
  cmake -S "$ROOT/core-src" -B "$B/core" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE=$NDK/build/cmake/android.toolchain.cmake \
    -DANDROID_ABI=$ABI -DANDROID_PLATFORM=android-$API \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_C_FLAGS_RELEASE='-O2 -DNDEBUG -DCOLOR_16_BIT -DCOLOR_5_6_5' \
    -DLIBMGBA_ONLY=ON -DBUILD_LIBRETRO_SPLITSCREEN=ON \
    -DUSE_ZLIB=OFF -DUSE_PNG=OFF -DUSE_LIBZIP=OFF -DUSE_MINIZIP=OFF -DUSE_SQLITE3=OFF \
    -DUSE_LZMA=OFF -DUSE_EPOXY=OFF -DUSE_FFMPEG=OFF -DUSE_ELF=OFF -DUSE_LUA=OFF -DUSE_JSON_C=OFF \
    -DUSE_DISCORD_RPC=OFF -DUSE_EDITLINE=OFF -DUSE_GDB_STUB=OFF -DUSE_DEBUGGERS=OFF \
    -DBUILD_GL=OFF -DBUILD_GLES2=OFF -DBUILD_GLES3=OFF > "$B.core.log" 2>&1 || { tail -30 "$B.core.log"; exit 1; }
  cmake --build "$B/core" --target mgba_splitscreen_libretro -j8 >> "$B.core.log" 2>&1 || { tail -30 "$B.core.log"; exit 1; }
  OUT=$ROOT/android/app/src/main/jniLibs/$ABI
  mkdir -p "$OUT"
  rm -f "$OUT/libmgbasp.so"
  OBJS=$(find "$B/core/CMakeFiles/mgba_splitscreen_libretro.dir" -name '*.o' | sort)
  CC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang
  case $ABI in arm64-v8a) T=aarch64-linux-android$API;; armeabi-v7a) T=armv7a-linux-androideabi$API;; x86_64) T=x86_64-linux-android$API;; esac
  $CC --target=$T -O2 -fPIC -shared -Wall -Wno-unused-variable \
    -I"$ROOT/native" -I"$ROOT/core-src/src/platform/libretro-splitscreen" \
    "$ROOT/native/fsfront.c" "$ROOT/native/jni.c" \
    -o "$OUT/libfsjni.so" $OBJS -lm -landroid -llog \
    -Wl,-soname,libfsjni.so -Wl,-z,max-page-size=16384
  $NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip "$OUT"/*.so
  ls -la "$OUT"
done
