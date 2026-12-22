# Command-line JSON processor.
NAME=jq
VERSION=1.8.1
DESCRIPTION="Command-line JSON processor: filter, transform and pretty-print JSON"
DEPENDS=""
SRC_URL=https://github.com/jqlang/jq/releases/download/jq-1.8.1/jq-1.8.1.tar.gz
SRC_SHA256=2be64e7129cecb11d5906290eba10af694fb9e3e7f9fc208a311dc33ca837eb0

build() {
  fetch_source
  configure_android --disable-shared --enable-static --disable-docs --disable-valgrind \
    --with-oniguruma=builtin
  make -j"$(nproc)"
  make install DESTDIR="$DEST"
}
