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
  # glob() arrived in Android 9. Before that, source-file takes its path as written
  # (no wildcards); everything else in tmux is unaffected.
  cat > neko_glob.h <<'H'
#include <glob.h>
#include <stdlib.h>
#include <string.h>
#if __ANDROID_API__ < 28
static inline int neko_glob(const char *pattern, int flags, int (*errfunc)(const char *, int), glob_t *g) {
  (void) flags;
  (void) errfunc;
  g->gl_pathc = 0;
  g->gl_pathv = calloc(2, sizeof(char *));
  if (g->gl_pathv == NULL) return GLOB_NOSPACE;
  g->gl_pathv[0] = strdup(pattern);
  if (g->gl_pathv[0] == NULL) return GLOB_NOSPACE;
  g->gl_pathc = 1;
  return 0;
}
static inline void neko_globfree(glob_t *g) {
  if (g->gl_pathv != NULL) {
    for (size_t i = 0; i < (size_t) g->gl_pathc; i++) free(g->gl_pathv[i]);
    free(g->gl_pathv);
  }
  g->gl_pathv = NULL;
  g->gl_pathc = 0;
}
#define glob neko_glob
#define globfree neko_globfree
#endif
H
  make -j"$(nproc)" CC="$CC $ANDROID_COMPAT -include $PWD/neko_glob.h"
  make install DESTDIR="$DEST"
}
