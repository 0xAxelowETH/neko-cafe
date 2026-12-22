# bzip2 compression: the bzip2, bunzip2 and bzcat commands (and libbz2 for Python).
NAME=bzip2
VERSION=1.0.8
DESCRIPTION="bzip2 compression: bzip2, bunzip2, bzcat"
DEPENDS=""
SRC_URL=https://sourceware.org/pub/bzip2/bzip2-1.0.8.tar.gz
SRC_SHA256=ab5a03176ee106d3f0fa90e381da478ddae405918153cca248e682cd0c4a2269

build() {
  fetch_source
  make -j"$(nproc)" CC="$CC" AR="$AR" RANLIB="$RANLIB" \
    CFLAGS="$CFLAGS -D_FILE_OFFSET_BITS=64" LDFLAGS="$LDFLAGS" libbz2.a bzip2 bzip2recover
  # Installed by hand: the Makefile's install makes absolute symlinks into the build folder.
  local root="$DEST$NEKO_PREFIX"
  mkdir -p "$root/bin" "$root/include" "$root/lib"
  cp bzip2 bzip2recover "$root/bin/"
  ln -sf bzip2 "$root/bin/bunzip2"
  ln -sf bzip2 "$root/bin/bzcat"
  cp bzlib.h "$root/include/"
  cp libbz2.a "$root/lib/"
}
