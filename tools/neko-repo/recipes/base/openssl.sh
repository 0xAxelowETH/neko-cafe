# TLS library (linked into curl and git) and the openssl command.
NAME=openssl
VERSION=3.5.4
DESCRIPTION="The openssl command: keys, certificates, hashes and TLS tests"
DEPENDS="ca-certificates"
SRC_URL=https://github.com/openssl/openssl/releases/download/openssl-3.5.4/openssl-3.5.4.tar.gz
SRC_SHA256=967311f84955316969bdb1d8d4b983718ef42338639c621ec4c34fddef355e99

build() {
  fetch_source
  # OpenSSL's Android targets pick the NDK compiler themselves from ANDROID_NDK_ROOT.
  export ANDROID_NDK_ROOT="$ANDROID_NDK_HOME"
  export CC=clang CXX=clang++
  unset CFLAGS CXXFLAGS CPPFLAGS LDFLAGS
  ./Configure "$OPENSSL_TARGET" -D__ANDROID_API__="$API" -Wl,-z,max-page-size=16384 \
    no-shared no-tests no-docs no-module \
    --prefix="$NEKO_PREFIX" --openssldir="$NEKO_PREFIX/etc/tls" --libdir=lib
  make -j"$(nproc)" build_sw
  make install_sw install_ssldirs DESTDIR="$DEST"
  # Perl helper scripts need perl, which is not installed.
  rm -rf "$DEST$NEKO_PREFIX/bin/c_rehash" "$DEST$NEKO_PREFIX/etc/tls/misc"
}
