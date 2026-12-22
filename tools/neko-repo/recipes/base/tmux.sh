# Terminal multiplexer: several windows and panes in one session, which keep running
# after you detach (tmux attach brings them back).
NAME=tmux
VERSION=3.5a
DESCRIPTION="Terminal multiplexer: windows, panes and detachable sessions"
DEPENDS="ncurses"
BUILD_AFTER="ncurses libevent"
SRC_URL=https://github.com/tmux/tmux/releases/download/3.5a/tmux-3.5a.tar.gz
SRC_SHA256=16216bd0877170dfcc64157085ba9013610b12b082548c7c9542cc0103198951

build() {
  fetch_source
  # Android has no /tmp: keep the server socket in $PREFIX/tmp ($TMUX_TMPDIR still wins).
  sed -i "s|^#define TMUX_SOCK \"\$TMUX_TMPDIR:\" _PATH_TMP|#define TMUX_SOCK \"\$TMUX_TMPDIR:$NEKO_PREFIX/tmp/\"|" tmux.h
  grep -q "$NEKO_PREFIX/tmp/" tmux.h
  configure_android --disable-utf8proc \
    LIBEVENT_CORE_CFLAGS="-I$DEV/include" LIBEVENT_CORE_LIBS="-L$DEV/lib -levent_core" \
    LIBEVENT_CFLAGS="-I$DEV/include" LIBEVENT_LIBS="-L$DEV/lib -levent" \
    LIBTINFO_CFLAGS="-I$DEV/include/ncursesw" LIBTINFO_LIBS="-L$DEV/lib -lncursesw" \
    LIBNCURSES_CFLAGS="-I$DEV/include/ncursesw" LIBNCURSES_LIBS="-L$DEV/lib -lncursesw"
  make -j"$(nproc)" CC="$CC $ANDROID_COMPAT"
  make install DESTDIR="$DEST"
}
