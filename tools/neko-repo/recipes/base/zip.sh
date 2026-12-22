# zip: makes .zip archives (unzip comes with libarchive, as bsdunzip).
NAME=zip
VERSION=3.0
DESCRIPTION="zip: create and update .zip archives"
DEPENDS=""
SRC_URL="https://downloads.sourceforge.net/project/infozip/Zip%203.x%20%28latest%29/3.0/zip30.tar.gz"
SRC_SHA256=f0e8bb1f9b7eb0b01285495a2699df3a4b766784c1765a8f1aeedf63c0806369

build() {
  fetch_source
  # Info-ZIP is old C: let today's compiler accept it. No bzip2 (no -lbz2 on the phone).
  make -f unix/Makefile generic -j1 \
    CC="$CC -std=gnu89 -Wno-implicit-function-declaration -Wno-implicit-int -Wno-int-conversion -Wno-incompatible-pointer-types" \
    CPP="$CC -E" LFLAGS1="$LDFLAGS" IZ_BZIP2=no_such_dir
  mkdir -p "$DEST$NEKO_PREFIX/bin"
  for p in zip zipnote zipsplit zipcloak; do
    [ -f "$p" ] && install -m 755 "$p" "$DEST$NEKO_PREFIX/bin/$p"
  done
  [ -x "$DEST$NEKO_PREFIX/bin/zip" ]
}
