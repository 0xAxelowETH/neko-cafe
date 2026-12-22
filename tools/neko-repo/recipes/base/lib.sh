# Shared helpers for the base package recipes (sourced by build.sh, not run directly).
#
# Every recipe file defines:
#   NAME, VERSION, DESCRIPTION, DEPENDS   package metadata (DEPENDS: runtime packages)
#   SRC_URL, SRC_SHA256                   source archive and its checksum (optional)
#   BUILD_AFTER                           recipes whose build output (headers, static
#                                         libraries in $DEV) this one needs
#   ARCH_INDEPENDENT=1                    for data-only packages (installed as "all")
#   build()                               builds and installs into $DEST$NEKO_PREFIX
#   BUILD_ONLY=1                          for libraries other recipes link in (no package)
# Libraries are linked statically where possible, so packages need nothing but Android's
# own libc, libm, libdl, liblog and libz at run time (Python also ships its libpython).

NEKO_PREFIX=/data/data/com.nekocafe.terminal/files/usr
API=24 # the app's minSdk

case "$ARCH" in
  aarch64) TRIPLE=aarch64-linux-android; OPENSSL_TARGET=android-arm64 ;;
  x86_64) TRIPLE=x86_64-linux-android; OPENSSL_TARGET=android-x86_64 ;;
  *) echo "unsupported arch: $ARCH" >&2; exit 1 ;;
esac

: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME to an Android NDK (r29 or newer)}"
TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
export PATH="$TOOLCHAIN/bin:$PATH"

# Compiler settings for a recipe; called fresh before each build.
toolchain_env() {
  export CC="$TOOLCHAIN/bin/$TRIPLE$API-clang"
  export CXX="$TOOLCHAIN/bin/$TRIPLE$API-clang++"
  export AR="$TOOLCHAIN/bin/llvm-ar"
  export RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
  export STRIP="$TOOLCHAIN/bin/llvm-strip"
  export NM="$TOOLCHAIN/bin/llvm-nm"
  export LD="$TOOLCHAIN/bin/ld.lld"
  export CFLAGS="-O2 -fPIC"
  export CXXFLAGS="$CFLAGS"
  export CPPFLAGS="-I$DEV/include -I$DEV/include/ncursesw"
  export LDFLAGS="-L$DEV/lib -Wl,-z,max-page-size=16384"
  export PKG_CONFIG_PATH="$DEV/lib/pkgconfig"
  export PKG_CONFIG_LIBDIR="$DEV/lib/pkgconfig"
}

# Compiler flag that adds files/android-compat.h (stand-ins for libc functions Android 7
# lacks). Use it for compiling only (make CC="$CC $ANDROID_COMPAT"), never for configure:
# configure's function checks declare functions in ways that clash with the header.
ANDROID_COMPAT="-include $HERE/files/android-compat.h"

# Downloads SRC_URL (cached in $WORK/sources), checks SRC_SHA256 and unpacks it into a
# clean $WORK/build/$NAME, then changes into the source folder.
fetch_source() {
  mkdir -p "$WORK/sources"
  local file="$WORK/sources/$(basename "$SRC_URL")"
  if [ ! -f "$file" ] || ! echo "$SRC_SHA256  $file" | sha256sum -c --status -; then
    curl -fsSL --retry 3 -o "$file.part" "$SRC_URL"
    mv "$file.part" "$file"
  fi
  echo "$SRC_SHA256  $file" | sha256sum -c -
  rm -rf "$WORK/build/$NAME"
  mkdir -p "$WORK/build/$NAME"
  tar -xf "$file" -C "$WORK/build/$NAME" --strip-components=1
  cd "$WORK/build/$NAME"
}

# ./configure for Android, installing under $NEKO_PREFIX.
configure_android() {
  ./configure --host="$TRIPLE" --build=x86_64-pc-linux-gnu --prefix="$NEKO_PREFIX" "$@"
}

# Copies headers, static libraries and pkg-config files of the installed build into $DEV,
# for recipes that build after this one.
export_dev_files() {
  local root="$DEST$NEKO_PREFIX"
  mkdir -p "$DEV/include" "$DEV/lib"
  [ -d "$root/include" ] && cp -a "$root/include/." "$DEV/include/"
  find "$root/lib" -maxdepth 1 -name '*.a' -exec cp -a {} "$DEV/lib/" \; 2>/dev/null || true
  if [ -d "$root/lib/pkgconfig" ]; then
    mkdir -p "$DEV/lib/pkgconfig"
    for pc in "$root/lib/pkgconfig"/*.pc; do
      sed -e "s|^prefix=.*|prefix=$DEV|" -e "s|$NEKO_PREFIX|$DEV|g" "$pc" > "$DEV/lib/pkgconfig/$(basename "$pc")"
    done
  fi
}

# Removes what has no use on the device (headers, static libraries, docs, man pages).
prune_dev_files() {
  local root="$1"
  rm -rf "$root/include" "$root/share/man" "$root/share/doc" "$root/share/info" \
    "$root/lib/pkgconfig"
  find "$root" -name '*.a' -delete -o -name '*.la' -delete
  [ -d "$root/lib" ] && [ -z "$(ls -A "$root/lib")" ] && rmdir "$root/lib"
  return 0
}

# Strips every ELF file and checks it: right CPU, 16 KB pages, and only libraries that
# Android itself provides.
strip_and_check() {
  local root="$1" f machine needed lib header
  case "$ARCH" in aarch64) machine=AArch64 ;; x86_64) machine="X86-64" ;; esac
  while IFS= read -r -d '' f; do
    head -c 4 "$f" | grep -q 'ELF' || continue
    llvm-strip --strip-unneeded "$f"
    # (Output is read into a variable first: "readelf | grep -q" fails under pipefail when
    # grep stops reading early.)
    header="$(llvm-readelf -h "$f")"
    case "$header" in
      *"Machine:"*"$machine"*) ;;
      *) echo "$f: not built for $ARCH ($(printf '%s\n' "$header" | sed -n 's/.*Machine: *//p'))" >&2; return 1 ;;
    esac
    llvm-readelf -lW "$f" | awk '/LOAD/ && $NF != "0x4000" { bad=1 } END { exit bad }' ||
      { echo "$f: not aligned to 16 KB pages" >&2; return 1; }
    needed="$(llvm-readelf -d "$f" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')"
    for lib in $needed; do
      case "$lib" in
        libc.so | libm.so | libdl.so | liblog.so | libz.so) ;;
        *)
          # A library shipped in the same package (found through RUNPATH $PREFIX/lib).
          [ -f "$root/lib/$lib" ] ||
            { echo "$f needs $lib, which neither Android nor the package provides" >&2; return 1; }
          ;;
      esac
    done
  done < <(find "$root" -type f -print0)
}
