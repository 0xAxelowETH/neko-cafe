# SQLite database: the sqlite3 command (and the library Python's sqlite3 module uses).
NAME=sqlite
VERSION=3.55.0
DESCRIPTION="SQLite database engine and the sqlite3 command"
DEPENDS=""
SRC_URL=https://www.sqlite.org/2026/sqlite-autoconf-3550000.tar.gz
SRC_SHA256=1d9c4569215c99f8e8e1c4a8aa405a89105de45bb1ce010a6bfba9dfa74049e8

build() {
  fetch_source
  configure_android --disable-shared --disable-readline --disable-editline
  make -j"$(nproc)"
  make install DESTDIR="$DEST"
}
