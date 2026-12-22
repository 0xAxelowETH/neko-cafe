# file: tells what kind of data a file holds.
NAME=file
VERSION=5.46
DESCRIPTION="file: identify the type of a file (text, image, program, archive, ...)"
DEPENDS=""
SRC_URL=https://astron.com/pub/file/file-5.46.tar.gz
SRC_SHA256=c9cc77c7c560c543135edc555af609d5619dbef011997e988ce40a3d75d86088

build() {
  fetch_source
  # Building the magic database needs a `file` of the same version that runs here.
  local src="$PWD" host="$WORK/build/file-host"
  rm -rf "$host" && mkdir -p "$host"
  (cd "$host" && env -u CC -u CFLAGS -u CPPFLAGS -u LDFLAGS -u AR -u RANLIB -u PKG_CONFIG_PATH -u PKG_CONFIG_LIBDIR \
    "$src/configure" --disable-shared --disable-libseccomp --disable-bzlib --disable-xzlib --disable-zstdlib \
    --disable-lzlib > /dev/null && make -j"$(nproc)" > /dev/null)
  configure_android --disable-shared --enable-static --disable-libseccomp --disable-bzlib \
    --disable-xzlib --disable-zstdlib --disable-lzlib \
    --datadir="$NEKO_PREFIX/share"
  # bionic declares pipe2() only with _GNU_SOURCE; configure finds it at link time.
  make -j"$(nproc)" CC="$CC $ANDROID_COMPAT -D_GNU_SOURCE" FILE_COMPILE="$host/src/file"
  make install DESTDIR="$DEST" FILE_COMPILE="$host/src/file"
}
