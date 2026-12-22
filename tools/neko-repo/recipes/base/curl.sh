# Transfer data from and to servers (HTTP, HTTPS, FTP, ...).
NAME=curl
VERSION=8.17.0
DESCRIPTION="Download and upload with URLs (HTTP, HTTPS, FTP, ...)"
DEPENDS="ca-certificates"
BUILD_AFTER="openssl"
SRC_URL=https://curl.se/download/curl-8.17.0.tar.xz
SRC_SHA256=955f6e729ad6b3566260e8fef68620e76ba3c31acf0a18524416a185acf77992

build() {
  fetch_source
  configure_android \
    --disable-shared --enable-static --with-openssl="$DEV" --with-zlib \
    --with-ca-bundle="$NEKO_PREFIX/etc/tls/cert.pem" --without-ca-path \
    --disable-ldap --disable-ldaps --without-libpsl --without-libidn2 --without-nghttp2 \
    --without-brotli --without-zstd --disable-manual --disable-docs
  make -j"$(nproc)"
  make install DESTDIR="$DEST"
  rm -f "$DEST$NEKO_PREFIX/bin/curl-config" "$DEST$NEKO_PREFIX/bin/wcurl"
}
