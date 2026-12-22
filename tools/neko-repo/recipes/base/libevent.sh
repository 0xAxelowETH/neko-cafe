# Event notification library, used by tmux. Only needed while building.
NAME=libevent
VERSION=2.1.12
BUILD_ONLY=1
SRC_URL=https://github.com/libevent/libevent/releases/download/release-2.1.12-stable/libevent-2.1.12-stable.tar.gz
SRC_SHA256=92e6de1be9ec176428fd2367677e61ceffc2ee1cb119035037a27d346b0403bb

build() {
  fetch_source
  configure_android --disable-shared --enable-static --disable-openssl --disable-samples \
    --disable-libevent-regress --disable-debug-mode
  make -j"$(nproc)"
  make install DESTDIR="$DEST"
}
