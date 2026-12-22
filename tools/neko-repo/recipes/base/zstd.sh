# Zstandard: fast compression (.zst).
NAME=zstd
VERSION=1.5.7
DESCRIPTION="zstd: fast compression and decompression (.zst files)"
DEPENDS=""
SRC_URL=https://github.com/facebook/zstd/releases/download/v1.5.7/zstd-1.5.7.tar.gz
SRC_SHA256=eb33e51f49a15e023950cd7825ca74a4a2b43db8354825ac24fc1b7ee09e6fa3

build() {
  fetch_source
  # Only the command (static, with threads); the library is not needed on the phone.
  make -j"$(nproc)" -C programs zstd-release CC="$CC" AR="$AR" LDFLAGS="$LDFLAGS" HAVE_ZLIB=0 HAVE_LZMA=0 HAVE_LZ4=0
  mkdir -p "$DEST$NEKO_PREFIX/bin"
  install -m 755 programs/zstd "$DEST$NEKO_PREFIX/bin/zstd"
  for l in unzstd zstdcat; do ln -sf zstd "$DEST$NEKO_PREFIX/bin/$l"; done
}
