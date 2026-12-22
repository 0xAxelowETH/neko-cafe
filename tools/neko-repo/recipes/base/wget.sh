# Downloads files over HTTP, HTTPS and FTP.
NAME=wget
VERSION=1.25.0
DESCRIPTION="Download files from the web (HTTP, HTTPS, FTP)"
DEPENDS="ca-certificates"
BUILD_AFTER="openssl"
SRC_URL=https://ftp.gnu.org/gnu/wget/wget-1.25.0.tar.gz
SRC_SHA256=766e48423e79359ea31e41db9e5c289675947a7fcf2efdcedb726ac9d0da3784

build() {
  fetch_source
  configure_android --with-ssl=openssl --with-zlib --without-libpsl --disable-nls \
    --disable-iri --disable-pcre --disable-pcre2 --without-libuuid \
    OPENSSL_CFLAGS="-I$DEV/include" OPENSSL_LIBS="-L$DEV/lib -lssl -lcrypto -ldl"
  make -j"$(nproc)"
  make install DESTDIR="$DEST"
  # OpenSSL finds the certificates in $PREFIX/etc/tls/cert.pem (its OPENSSLDIR).
  mkdir -p "$DEST$NEKO_PREFIX/etc"
  echo "ca_certificate = $NEKO_PREFIX/etc/tls/cert.pem" > "$DEST$NEKO_PREFIX/etc/wgetrc"
}
