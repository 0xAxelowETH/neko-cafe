# fd: a simple, fast alternative to find. Built with Rust's cargo from crates.io, where
# Cargo.lock (--locked) pins every dependency by checksum.
NAME=fd
VERSION=10.2.0
DESCRIPTION="fd: simple and fast file finder (a friendly find)"
DEPENDS=""

build() {
  local target="$TRIPLE" var
  rustup target add "$target"
  var="$(echo "$target" | tr 'a-z-' 'A-Z_')"
  export "CARGO_TARGET_${var}_LINKER=$CC"
  export "CARGO_TARGET_${var}_RUSTFLAGS=-C link-arg=-Wl,-z,max-page-size=16384"
  cargo install fd-find --version "$VERSION" --locked --target "$target" \
    --root "$DEST$NEKO_PREFIX" --no-track
}
