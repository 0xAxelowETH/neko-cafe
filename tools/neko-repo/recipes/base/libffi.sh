# Foreign function interface library, used by Python's ctypes. Only needed while building.
NAME=libffi
VERSION=3.8.3
BUILD_ONLY=1
SRC_URL=https://github.com/libffi/libffi/releases/download/v3.8.3/libffi-3.8.3.tar.gz
SRC_SHA256=ec4eced49619165c5a18a66b00a0a501250e74eb1b0e7b6547c8beabf95a98e2

build() {
  fetch_source
  configure_android --disable-shared --enable-static --disable-docs --disable-multi-os-directory
  make -j"$(nproc)"
  make install DESTDIR="$DEST"
}
