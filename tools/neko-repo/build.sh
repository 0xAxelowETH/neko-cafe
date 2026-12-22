#!/usr/bin/env bash
# Builds a Neko Cafe package menu (index.json + .tar.gz archives) from package folders.
#
# Usage: ./build.sh [packages-dir] [output-dir] [menu-title]
#   packages-dir  default: ./packages
#   output-dir    default: ./dist
#
# Package folder layout:
#   packages/<name>/package.conf      NAME, VERSION, DESCRIPTION, DEPENDS="dep1 dep2"
#   packages/<name>/<arch>/...        files, relative to $PREFIX (bin/, lib/, share/, ...)
# <arch> is one of: all, aarch64, arm, x86_64, i686
#
# Upload the contents of the output dir anywhere that serves static files over HTTPS
# (GitHub Pages, a GitHub repo's raw URL, S3, ...) and point the app at it:
#   neko source https://example.com/neko-menu
set -euo pipefail

PKG_DIR="${1:-./packages}"
OUT_DIR="${2:-./dist}"
TITLE="${3:-Neko Cafe menu}"

json_escape() {
  local s="$1"
  s="${s//\\/\\\\}"
  s="${s//\"/\\\"}"
  s="${s//$'\t'/\\t}"
  s="${s//$'\n'/\\n}"
  printf '%s' "$s"
}

sha256_of() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | cut -d' ' -f1
  else
    shasum -a 256 "$1" | cut -d' ' -f1
  fi
}

size_of() { wc -c < "$1" | tr -d ' '; }

# Works with GNU tar (Linux, Git Bash) and bsdtar (macOS, Windows' tar.exe). Files are stored
# as owned by root, without macOS extended attributes or "._" metadata files.
TAR="${TAR:-tar}"
if "$TAR" --version 2>/dev/null | grep -q 'GNU tar'; then
  TAR_FLAGS=(--format=gnu --owner=0 --group=0 --numeric-owner)
else
  TAR_FLAGS=(--format=ustar --uid 0 --gid 0 --uname root --gname root)
  export COPYFILE_DISABLE=1
fi

mkdir -p "$OUT_DIR"
rm -f "$OUT_DIR"/*.tar.gz "$OUT_DIR/index.json"

entries=()
for pkg in "$PKG_DIR"/*/; do
  [ -f "$pkg/package.conf" ] || continue
  NAME="" VERSION="" DESCRIPTION="" DEPENDS=""
  # shellcheck disable=SC1091
  . "$pkg/package.conf"
  [ -n "$NAME" ] && [ -n "$VERSION" ] || { echo "skip $pkg: NAME and VERSION are required" >&2; continue; }

  files_json=""
  for archdir in "$pkg"*/; do
    arch="$(basename "$archdir")"
    case "$arch" in all|aarch64|arm|x86_64|i686) ;; *) continue ;; esac
    archive="$NAME-$VERSION-$arch.tar.gz"
    # Shell scripts must keep Unix line endings and be executable.
    find "$archdir" -type f -path '*/bin/*' -exec chmod 755 {} +
    "$TAR" "${TAR_FLAGS[@]}" -czf "$OUT_DIR/$archive" -C "$archdir" .
    [ -n "$files_json" ] && files_json+=","
    files_json+="\"$arch\":{\"url\":\"$archive\",\"sha256\":\"$(sha256_of "$OUT_DIR/$archive")\",\"size\":$(size_of "$OUT_DIR/$archive")}"
    echo "  packed $archive"
  done
  [ -n "$files_json" ] || { echo "skip $NAME: no architecture folders" >&2; continue; }

  deps_json=""
  for d in $DEPENDS; do
    [ -n "$deps_json" ] && deps_json+=","
    deps_json+="\"$(json_escape "$d")\""
  done

  entries+=("{\"name\":\"$(json_escape "$NAME")\",\"version\":\"$(json_escape "$VERSION")\",\"description\":\"$(json_escape "$DESCRIPTION")\",\"depends\":[$deps_json],\"files\":{$files_json}}")
done

{
  # "generated" (seconds since 1970) lets the app refuse an older menu replayed in place of
  # a newer one: the signature covers it, so it cannot be changed on the way.
  printf '{\n  "name": "%s",\n  "generated": %s,\n  "packages": [\n' "$(json_escape "$TITLE")" "${SOURCE_DATE_EPOCH:-$(date +%s)}"
  for i in "${!entries[@]}"; do
    sep=","; [ "$i" -eq $((${#entries[@]} - 1)) ] && sep=""
    printf '    %s%s\n' "${entries[$i]}" "$sep"
  done
  printf '  ]\n}\n'
} > "$OUT_DIR/index.json"

echo "Menu written to $OUT_DIR/index.json (${#entries[@]} package(s))"
