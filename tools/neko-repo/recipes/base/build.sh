#!/usr/bin/env bash
# Cross-compiles the base packages (bash, nano, less, curl, git, ...) for Neko Cafe.
#
# Usage: build.sh <arch> <output-dir> [recipe...]
#   arch        aarch64 or x86_64
#   output-dir  receives one folder per package: <name>/package.conf and <name>/files/...
#               (files relative to $PREFIX). Finished packages are skipped on the next run
#               unless their recipe changed, so a cached output-dir resumes where it stopped.
#   recipe      build only these (and what they need); default: all, in dependency order
#
# A recipe that fails does not stop the others; the exit status is 1 if any failed.
# Needs Linux x86_64 with ANDROID_NDK_HOME, gcc, make, curl, perl (for OpenSSL) and tic.
set -uo pipefail

ARCH="${1:?arch: aarch64 or x86_64}"
OUT="${2:?output dir}"
shift 2

HERE="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd)"
WORK="${WORK:-$PWD/build/base-$ARCH}"
mkdir -p "$WORK"
WORK="$(cd "$WORK" && pwd)"
DEV="$OUT/.dev" # headers and static libraries shared between recipes (not shipped)
mkdir -p "$DEV"

# shellcheck source=lib.sh
. "$HERE/lib.sh"

# Build order: a recipe comes after everything in its BUILD_AFTER.
ALL_RECIPES=(ca-certificates ncurses bash nano less openssl curl git bzip2 xz libffi sqlite python openssh ripgrep
  libevent tmux htop jq fd wget make libarchive vim tree zip lua rsync file zstd)
if [ $# -gt 0 ]; then RECIPES=("$@"); else RECIPES=("${ALL_RECIPES[@]}"); fi

recipe_value() { (. "$HERE/$1.sh" && eval "printf '%s' \"\${$2:-}\""); }
recipe_hash() { cat "$HERE/lib.sh" "$HERE/$1.sh" "$HERE"/files/* | sha256sum | cut -c1-16; }

declare -A STATE # recipe -> done | failed | skipped
failed_any=0

build_recipe() {
  local r="$1" dep
  [ -n "${STATE[$r]:-}" ] && return 0
  [ -f "$HERE/$r.sh" ] || { echo "no recipe: $r" >&2; STATE[$r]=failed; failed_any=1; return 0; }

  for dep in $(recipe_value "$r" BUILD_AFTER); do
    build_recipe "$dep"
    if [ "${STATE[$dep]}" != done ]; then
      echo "::warning::$r skipped: $dep did not build"
      STATE[$r]=skipped
      failed_any=1
      return 0
    fi
  done

  local hash stamp="$OUT/$r/.stamp"
  hash="$(recipe_hash "$r")"
  if [ -f "$stamp" ] && [ "$(cat "$stamp")" = "$hash" ]; then
    echo "== $r: up to date"
    STATE[$r]=done
    return 0
  fi

  echo "::group::Build $r ($ARCH)"
  local start=$SECONDS log="$WORK/$r.log"
  (
    set -euo pipefail
    NAME="" VERSION="" DESCRIPTION="" DEPENDS="" SRC_URL="" SRC_SHA256="" ARCH_INDEPENDENT="" BUILD_ONLY=""
    . "$HERE/$r.sh"
    DEST="$WORK/dest/$r"
    rm -rf "$DEST" "$OUT/$r"
    mkdir -p "$DEST$NEKO_PREFIX"
    toolchain_env
    build
    export_dev_files
    if [ -n "$BUILD_ONLY" ]; then # a library other recipes link in; not a package
      mkdir -p "$OUT/$r"
      echo "$hash" > "$stamp"
      exit 0
    fi
    files="$OUT/$r/files"
    mkdir -p "$files"
    cp -a "$DEST$NEKO_PREFIX/." "$files/"
    prune_dev_files "$files"
    strip_and_check "$files"
    # package.conf may get its VERSION from the build (ca-certificates).
    [ -f "$WORK/$r.version" ] && VERSION="$(cat "$WORK/$r.version")"
    {
      printf 'NAME="%s"\n' "$NAME"
      printf 'VERSION="%s"\n' "$VERSION"
      printf 'DESCRIPTION="%s"\n' "$DESCRIPTION"
      printf 'DEPENDS="%s"\n' "$DEPENDS"
      printf 'ARCH_INDEPENDENT="%s"\n' "$ARCH_INDEPENDENT"
    } > "$OUT/$r/package.conf"
    echo "$hash" > "$stamp"
  ) > >(tee "$log") 2>&1
  local status=$?
  echo "::endgroup::"
  if [ $status -eq 0 ]; then
    echo "== $r: built in $((SECONDS - start)) s ($(du -sh "$OUT/$r" | cut -f1))"
    STATE[$r]=done
  else
    echo "::warning::$r failed for $ARCH (last lines of its log below)"
    tail -n 40 "$log"
    rm -rf "$OUT/$r"
    STATE[$r]=failed
    failed_any=1
  fi
}

for r in "${RECIPES[@]}"; do build_recipe "$r"; done

echo
echo "Summary for $ARCH:"
for r in "${!STATE[@]}"; do echo "  $r: ${STATE[$r]}"; done | sort
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  {
    echo "### Base packages for $ARCH"
    for r in "${!STATE[@]}"; do
      case "${STATE[$r]}" in done) m="built" ;; failed) m="**failed**" ;; *) m="${STATE[$r]}" ;; esac
      echo "- $r: $m"
    done | sort
  } >> "$GITHUB_STEP_SUMMARY"
fi
exit $failed_any
