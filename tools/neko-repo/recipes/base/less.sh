# The pager: scroll through long output (git log, man pages, files).
NAME=less
VERSION=679
DESCRIPTION="Pager for reading long text, one screen at a time"
DEPENDS="ncurses"
BUILD_AFTER="ncurses"
SRC_URL=https://www.greenwoodsoftware.com/less/less-679.tar.gz
SRC_SHA256=9b68820c34fa8a0af6b0e01b74f0298bcdd40a0489c61649b47058908a153d78

build() {
  fetch_source
  use_android_compat
  configure_android --with-regex=posix
  make -j"$(nproc)"
  make install DESTDIR="$DEST"
}
