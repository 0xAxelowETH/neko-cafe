# Terminal handling library (linked into bash, nano and less) plus the terminal database
# and the clear, reset, tput and tset commands.
NAME=ncurses
VERSION=6.5
DESCRIPTION="Terminal database and tools: clear, reset, tput, tset, infocmp, tic"
DEPENDS=""
SRC_URL=https://ftp.gnu.org/gnu/ncurses/ncurses-6.5.tar.gz
SRC_SHA256=136d91bc269a9a5785e5f9e980bc76ab57428f604ce3e5a5a90cebc767971cc6

build() {
  fetch_source
  # The terminal sends DEL (0x7f) for backspace, so xterm entries must say so (kbs=^?).
  configure_android \
    --without-shared --with-normal --enable-widec --disable-stripping \
    --without-cxx --without-cxx-binding --without-ada --without-manpages --without-tests \
    --without-debug --disable-pc-files \
    --with-default-terminfo-dir="$NEKO_PREFIX/share/terminfo" \
    --with-terminfo-dirs="$NEKO_PREFIX/share/terminfo" \
    --with-xterm-kbs=DEL --with-build-cc=gcc --with-tic-path=/usr/bin/tic
  make -j"$(nproc)"
  make install DESTDIR="$DEST" TIC_PATH=/usr/bin/tic
  # Programs that look for -lncurses / -lcurses / -ltinfo get the wide-character library.
  local lib="$DEST$NEKO_PREFIX/lib"
  for alias in ncurses curses tinfo; do ln -sf libncursesw.a "$lib/lib$alias.a"; done
  # toe (lists terminal types) is left out: the cross build installs a copy for the build machine.
  rm -f "$DEST$NEKO_PREFIX/bin/ncursesw6-config" "$DEST$NEKO_PREFIX/bin/toe"
}
