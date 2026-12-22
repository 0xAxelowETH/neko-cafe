# Archives of every kind: bsdtar, bsdcpio, bsdcat and unzip (bsdunzip).
NAME=libarchive
VERSION=3.8.1
DESCRIPTION="Archive tools: unzip, bsdtar (zip, 7z, tar.*), bsdcpio, bsdcat"
DEPENDS=""
BUILD_AFTER="xz bzip2"
SRC_URL=https://github.com/libarchive/libarchive/releases/download/v3.8.1/libarchive-3.8.1.tar.xz
SRC_SHA256=19f917d42d530f98815ac824d90c7eaf648e9d9a50e4f309c812457ffa5496b5

build() {
  fetch_source
  configure_android --disable-shared --enable-static --disable-acl --disable-xattr \
    --enable-bsdtar=static --enable-bsdcpio=static --enable-bsdcat=static --enable-bsdunzip=static \
    --with-zlib --with-bz2lib --with-lzma --without-zstd --without-lz4 --without-libb2 \
    --without-openssl --without-nettle --without-mbedtls --without-xml2 --without-expat \
    --without-iconv
  make -j"$(nproc)" CC="$CC $ANDROID_COMPAT"
  make install DESTDIR="$DEST"
  ln -sf bsdunzip "$DEST$NEKO_PREFIX/bin/unzip"
}
