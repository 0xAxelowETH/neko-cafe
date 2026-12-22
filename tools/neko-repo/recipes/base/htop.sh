# Interactive process viewer. (Android only shows the app's own processes.)
NAME=htop
VERSION=3.4.1
DESCRIPTION="Interactive process viewer (CPU, memory, your processes)"
DEPENDS="ncurses"
BUILD_AFTER="ncurses"
SRC_URL=https://github.com/htop-dev/htop/releases/download/3.4.1/htop-3.4.1.tar.xz
SRC_SHA256=904f7d4580fc11cffc7e0f06895a4789e0c1c054435752c151e812fead9f6220

build() {
  fetch_source
  configure_android --enable-unicode --disable-unwind --disable-capabilities \
    --disable-delayacct --disable-sensors --disable-hwloc \
    HTOP_NCURSESW_CONFIG_SCRIPT=false \
    LIBS="-lncursesw" ac_cv_lib_ncursesw_addnwstr=yes \
    ac_cv_header_execinfo_h=no ac_cv_search_backtrace=no # backtrace() is Android 13+ only
  # strchrnul is only declared with _GNU_SOURCE on Android.
  make -j"$(nproc)" CC="$CC $ANDROID_COMPAT -D_GNU_SOURCE"
  make install DESTDIR="$DEST"
}
