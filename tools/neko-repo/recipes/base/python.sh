# Python 3 with pip. Needs the same Python version on the build machine (packages.yml
# sets it up) to compile its standard library.
NAME=python
VERSION=3.15.3
DESCRIPTION="Python 3 programming language with pip"
DEPENDS="ca-certificates ncurses"
BUILD_AFTER="openssl ncurses bzip2 xz libffi sqlite"
SRC_URL=https://www.python.org/ftp/python/3.15.3/Python-3.15.3.tar.xz
SRC_SHA256=56662f9aa410e0477977b21dcda5f81884e5e0083c915e7259d2f4ccde4fb1a8

build() {
  fetch_source
  local py=python3.15 build_python
  build_python="$(command -v "$py")" || { echo "$py is needed on the build machine" >&2; return 1; }
  # libpython is a shared library in $PREFIX/lib; programs find it through RUNPATH.
  export LDFLAGS="$LDFLAGS -Wl,-rpath,$NEKO_PREFIX/lib"
  export CURSES_CFLAGS="-I$DEV/include/ncursesw" CURSES_LIBS="-lncursesw"
  export PANEL_CFLAGS="-I$DEV/include/ncursesw" PANEL_LIBS="-lpanelw"
  export LIBFFI_CFLAGS="-I$DEV/include" LIBFFI_LIBS="-lffi"
  # The static libsqlite3 also needs libm and libdl when linking.
  export LIBSQLITE3_CFLAGS="-I$DEV/include" LIBSQLITE3_LIBS="-lsqlite3 -lm -ldl"
  export BZIP2_CFLAGS="-I$DEV/include" BZIP2_LIBS="-lbz2"
  export LIBLZMA_CFLAGS="-I$DEV/include" LIBLZMA_LIBS="-llzma"
  configure_android --with-build-python="$build_python" --enable-shared --without-ensurepip \
    --with-openssl="$DEV" --disable-test-modules \
    ac_cv_file__dev_ptmx=yes ac_cv_file__dev_ptc=no ac_cv_buggy_getaddrinfo=no
  make -j"$(nproc)"
  make install DESTDIR="$DEST"

  local root="$DEST$NEKO_PREFIX" lib
  lib="$root/lib/$py"
  # The test suite and GUI parts are large and of no use in a terminal.
  rm -rf "$lib/test" "$lib/idlelib" "$lib/tkinter" "$lib/turtledemo" "$lib/turtle.py" \
    "$root/bin/idle3"* "$root/bin/"*-config
  ln -sf python3 "$root/bin/python"

  # pip, from the wheel Python ships for ensurepip (a wheel is a zip archive).
  local wheel
  wheel="$(ls "$lib"/ensurepip/_bundled/pip-*.whl | head -n 1)"
  "$build_python" -m zipfile -e "$wheel" "$lib/site-packages/"
  for cmd in pip pip3 "pip${py#python}"; do
    printf '#!%s/bin/%s\nimport sys\nfrom pip._internal.cli.main import main\nsys.exit(main())\n' \
      "$NEKO_PREFIX" "$py" > "$root/bin/$cmd"
    chmod 755 "$root/bin/$cmd"
  done
}
