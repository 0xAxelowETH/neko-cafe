#!/usr/bin/env bash
# Cross-compiles Node.js (with npm) for Neko Cafe and stages it as a neko package folder.
#
# Usage: build.sh <node-version> <arch> <output-dir>
#   arch        aarch64 or x86_64
#   output-dir  receives the package files, relative to $PREFIX (bin/, lib/, ...)
#
# Needs a Linux x86_64 computer with: ANDROID_NDK_HOME (r29 or newer; V8 needs its libc++), python3, gcc/g++,
# make, curl, xz. Takes about 1-2 hours on 4 cores. Used by .github/workflows/packages.yml.
set -euo pipefail

VERSION="${1:?node version, e.g. 26.15.1}"
ARCH="${2:?arch: aarch64 or x86_64}"
OUT="${3:?output dir}"

NEKO_PREFIX=/data/data/com.nekocafe.terminal/files/usr
API=24 # Android 7.0, the app's minSdk

case "$ARCH" in
  aarch64) NODE_ARCH=arm64; DEST_CPU=arm64; TRIPLE=aarch64-linux-android ;;
  x86_64) NODE_ARCH=x64; DEST_CPU=x64; TRIPLE=x86_64-linux-android ;;
  *) echo "unsupported arch: $ARCH" >&2; exit 1 ;;
esac

: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME to an Android NDK (r29 or newer)}"
TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
[ -x "$TOOLCHAIN/bin/clang" ] || { echo "no NDK toolchain at $TOOLCHAIN" >&2; exit 1; }

WORK="${WORK:-$PWD/build/nodejs-$ARCH}"
OUT="$(mkdir -p "$OUT" && cd "$OUT" && pwd)"
mkdir -p "$WORK"
cd "$WORK"

# ---- Source, verified against the release's published checksums ----
TARBALL="node-v$VERSION.tar.xz"
if [ ! -d "node-v$VERSION" ]; then
  curl -fsSLO "https://nodejs.org/dist/v$VERSION/$TARBALL"
  curl -fsSLO "https://nodejs.org/dist/v$VERSION/SHASUMS256.txt"
  grep " $TARBALL\$" SHASUMS256.txt | sha256sum -c -
  tar -xf "$TARBALL"
fi
cd "node-v$VERSION"

# ---- Configure: the same settings as Node's own android-configure, plus our prefix ----
# Node ships a V8 patch needed on Android (https://github.com/nodejs/node/issues/36287).
if [ -f android-patches/trap-handler.h.patch ] && [ ! -f .neko-patched ]; then
  patch -f ./deps/v8/src/trap-handler/trap-handler.h < ./android-patches/trap-handler.h.patch
  touch .neko-patched
fi

# On Android, Node sends what its C++ code writes to stderr (uncaught errors, fatal errors)
# to logcat instead. In a terminal that means a program that crashes exits silently, with
# no message. Keep stderr as stderr.
DBG=src/debug_utils.cc
if grep -q '^#elif defined(__ANDROID__)$' "$DBG"; then
  sed -i 's|^#elif defined(__ANDROID__)$|#elif 0 /* neko: stderr goes to the terminal, not logcat */|' "$DBG"
fi
if grep -q '__android_log_print(ANDROID_LOG_ERROR, "nodejs"' "$DBG" && ! grep -q 'neko: stderr' "$DBG"; then
  echo "could not patch $DBG (stderr would go to logcat)" >&2
  exit 1
fi

# zlib's CPU detection uses the NDK's old cpufeatures library on Android, which current NDKs
# no longer ship (link error: android_getCpuFeatures). Android's libc has getauxval(), so
# use the plain Linux code path instead.
ZCPU=deps/zlib/cpu_features.c
if grep -q '^#include <cpu-features.h>' "$ZCPU" && ! grep -q 'neko: Android' "$ZCPU"; then
  sed -i '0,/^#include "zutil.h"/s//#include "zutil.h"\n\/* neko: Android uses the Linux getauxval() path (no cpufeatures library). *\/\n#if defined(ARMV8_OS_ANDROID)\n#undef ARMV8_OS_ANDROID\n#ifndef ARMV8_OS_LINUX\n#define ARMV8_OS_LINUX\n#endif\n#endif/' "$ZCPU"
  grep -q 'neko: Android' "$ZCPU" || { echo "could not patch $ZCPU" >&2; exit 1; }
fi

export PATH="$TOOLCHAIN/bin:$PATH"
export CC="$TOOLCHAIN/bin/$TRIPLE$API-clang"
export CXX="$TOOLCHAIN/bin/$TRIPLE$API-clang++"
export CC_host=gcc CXX_host=g++
# libc++ is linked statically so node needs no libc++_shared.so on the device.
export LDFLAGS="-static-libstdc++ -Wl,-z,max-page-size=16384"
export GYP_DEFINES="target_arch=$NODE_ARCH v8_target_arch=$NODE_ARCH android_target_arch=$NODE_ARCH host_os=linux OS=android android_ndk_path=$ANDROID_NDK_HOME"

if [ ! -f out/Makefile ] || [ ! -f .neko-configured ]; then
  ./configure --dest-cpu="$DEST_CPU" --dest-os=android --openssl-no-asm --cross-compiling \
    --prefix="$NEKO_PREFIX"
  touch .neko-configured
fi

make -j"$(nproc)"

# ---- Install into a staging folder, then keep what belongs on the device ----
STAGE="$WORK/stage"
rm -rf "$STAGE"
make install DESTDIR="$STAGE" PREFIX="$NEKO_PREFIX"
ROOT="$STAGE$NEKO_PREFIX"

# Headers and docs are only useful with a compiler / man reader on the device.
rm -rf "$ROOT/include" "$ROOT/share/doc" "$ROOT/share/man" "$ROOT/share/systemtap"
"$TOOLCHAIN/bin/llvm-strip" --strip-unneeded "$ROOT/bin/node"

# Android has no /usr/bin/env. The app's exec shim handles it, but the bundled tools
# (npm, npx) use the system's env directly so they work even without the shim.
{ grep -rlI --include='*.js' -e '^#!/usr/bin/env ' "$ROOT/lib/node_modules" || true; } | while read -r f; do
  sed -i '1s|^#!/usr/bin/env |#!/system/bin/env |' "$f"
done

# ---- Checks ----
READELF="$TOOLCHAIN/bin/llvm-readelf"
echo "node binary:"
"$READELF" -h "$ROOT/bin/node" | grep -E 'Class|Machine'
needed="$("$READELF" -d "$ROOT/bin/node" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p' | sort | tr '\n' ' ')"
echo "  needs: $needed"
for lib in $needed; do
  case "$lib" in
    libc.so|libm.so|libdl.so|liblog.so) ;;
    *) echo "unexpected library dependency: $lib (it would be missing on the device)" >&2; exit 1 ;;
  esac
done
"$READELF" -lW "$ROOT/bin/node" | awk '/LOAD/ && $NF != "0x4000" { bad=1 } END { exit bad }' ||
  { echo "node is not aligned to 16 KB pages" >&2; exit 1; }
[ -L "$ROOT/bin/npm" ] && [ -L "$ROOT/bin/npx" ] || { echo "npm/npx links missing" >&2; exit 1; }

rm -rf "$OUT"/*
cp -a "$ROOT"/. "$OUT"/
echo "Staged Node.js $VERSION for $ARCH in $OUT ($(du -sh "$OUT" | cut -f1))"
