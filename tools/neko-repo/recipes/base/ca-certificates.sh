# Mozilla's trusted certificate authorities (as published by the curl project), used by
# curl, git and openssl to check HTTPS servers.
NAME=ca-certificates
VERSION=0 # replaced by the bundle's date
DESCRIPTION="Trusted certificate authorities for HTTPS (Mozilla's list)"
DEPENDS=""
ARCH_INDEPENDENT=1

build() {
  cd "$WORK"
  curl -fsSL --retry 3 -o cacert.pem https://curl.se/ca/cacert.pem
  curl -fsSL --retry 3 -o cacert.pem.sha256 https://curl.se/ca/cacert.pem.sha256
  sha256sum -c cacert.pem.sha256
  # "Certificate data from Mozilla as of: Tue Nov  4 04:12:02 2025 GMT" -> 2025.11.04
  date -u -d "$(sed -n 's/^## Certificate data from Mozilla as of: //p' cacert.pem)" +%Y.%m.%d > "$WORK/$NAME.version"
  mkdir -p "$DEST$NEKO_PREFIX/etc/tls"
  cp cacert.pem "$DEST$NEKO_PREFIX/etc/tls/cert.pem"
}
