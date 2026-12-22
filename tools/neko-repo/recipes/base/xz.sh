# xz / LZMA compression: the xz, unxz and xzcat commands (and liblzma for Python).
NAME=xz
VERSION=5.8.5
DESCRIPTION="xz compression: xz, unxz, xzcat, lzma"
DEPENDS=""
SRC_URL=https://github.com/tukaani-project/xz/releases/download/v5.8.5/xz-5.8.5.tar.xz
SRC_SHA256=753b33d20371fc0765e202763ef7771000b255fcb0b73951cf8c2baa86be47d2

build() {
  fetch_source
  configure_android --disable-shared --enable-static --disable-nls --disable-doc \
    --disable-scripts --disable-lzmainfo
  make -j"$(nproc)"
  make install DESTDIR="$DEST"
}
