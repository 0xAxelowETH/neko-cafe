# A small, friendly text editor.
NAME=nano
VERSION=8.7
DESCRIPTION="Small and friendly text editor"
DEPENDS="ncurses"
BUILD_AFTER="ncurses"
SRC_URL=https://www.nano-editor.org/dist/v8/nano-8.7.tar.xz
SRC_SHA256=afd287aa672c48b8e1a93fdb6c6588453d527510d966822b687f2835f0d986e9

build() {
  fetch_source
  # getpwent() (user name completion) only exists from Android 8. The compat header cannot be
  # forced in here: gnulib reads the preprocessor's output to locate system headers.
  sed -i 's/getpwent()/NULL/g; s/endpwent();//g' src/files.c
  ! grep -q 'getpwent\|endpwent' src/files.c || { echo "could not patch src/files.c" >&2; return 1; }
  NCURSESW_CFLAGS="-I$DEV/include/ncursesw" NCURSESW_LIBS="-L$DEV/lib -lncursesw" \
    configure_android --disable-nls --disable-libmagic --enable-utf8 --sysconfdir="$NEKO_PREFIX/etc"
  make -j"$(nproc)"
  make install DESTDIR="$DEST"
  mkdir -p "$DEST$NEKO_PREFIX/etc"
  # Syntax highlighting for every language nano knows.
  printf 'include "%s/share/nano/*.nanorc"\n' "$NEKO_PREFIX" > "$DEST$NEKO_PREFIX/etc/nanorc"
}
