# tree: lists folders as a tree.
NAME=tree
VERSION=2.2.1
DESCRIPTION="tree: list the contents of folders as a tree"
DEPENDS=""
SRC_URL=https://github.com/Old-Man-Programmer/tree/archive/refs/tags/2.2.1.tar.gz
SRC_SHA256=5caddcbca805131ff590b126d3218019882e4ca10bc9eb490bba51c05b9b3b75

build() {
  fetch_source
  make -j"$(nproc)" CC="$CC $ANDROID_COMPAT" CFLAGS="$CFLAGS -D_GNU_SOURCE -D_FILE_OFFSET_BITS=64" LDFLAGS="$LDFLAGS"
  mkdir -p "$DEST$NEKO_PREFIX/bin"
  install -m 755 tree "$DEST$NEKO_PREFIX/bin/tree"
}
