# ripgrep (rg): fast recursive search. Built with Rust's cargo from crates.io, where
# Cargo.lock (--locked) pins every dependency by checksum.
NAME=ripgrep
VERSION=16.0.0
DESCRIPTION="ripgrep (rg): very fast recursive text search"
DEPENDS=""

build() {
  local target="$TRIPLE" var
  rustup target add "$target"
  var="$(echo "$target" | tr 'a-z-' 'A-Z_')"
  export "CARGO_TARGET_${var}_LINKER=$CC"
  export "CARGO_TARGET_${var}_RUSTFLAGS=-C link-arg=-Wl,-z,max-page-size=16384"
  cargo install ripgrep --version "$VERSION" --locked --target "$target" \
    --root "$DEST$NEKO_PREFIX" --no-track
}
