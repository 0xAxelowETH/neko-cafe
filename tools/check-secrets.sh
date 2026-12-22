#!/usr/bin/env bash
# Fails when a tracked (or staged, with --staged) file looks like a secret: a private key,
# a keystore, an API token or a signing password. Run by CI and by tools/git-hooks/pre-commit.
# To use the hook locally: git config core.hooksPath tools/git-hooks
set -u
cd "$(git rev-parse --show-toplevel)" || exit 2

if [ "${1:-}" = "--staged" ]; then
  files="$(git diff --cached --name-only --diff-filter=ACMR)"
  show() { git show ":$1"; }
else
  files="$(git ls-files)"
  show() { cat -- "$1"; }
fi

bad=0
report() { echo "check-secrets: $1: $2" >&2; bad=1; }

pattern='-----BEGIN ([A-Z]+ )?PRIVATE KEY-----|sk-ant-[A-Za-z0-9_-]{20,}|sk-(proj-)?[A-Za-z0-9]{32,}|AIza[0-9A-Za-z_-]{35}|gh[pousr]_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9_]{40,}|xox[abprs]-[A-Za-z0-9-]{10,}|AKIA[0-9A-Z]{16}|(store|key)Password *= *[^.$ "][^ "]*$'

while IFS= read -r f; do
  [ -n "$f" ] || continue
  case "$f" in
    *.jks|*.keystore|*.p12|*.pfx|*.key|keystore.properties|.env|.env.*|local.properties)
      report "$f" "this kind of file must never be committed"; continue ;;
    tools/check-secrets.sh) continue ;;
  esac
  case "$f" in
    *.pem) [ "$f" = tools/neko-repo/menu-signing.pub.pem ] || { report "$f" "only the public menu key may be committed"; continue; } ;;
  esac
  if show "$f" 2>/dev/null | grep -I -n -E -e "$pattern" >/dev/null 2>&1; then
    report "$f" "looks like it contains a key, token or password"
  fi
done <<< "$files"

if [ "$bad" -ne 0 ]; then
  echo "check-secrets: refusing; remove the secret (and rotate it if it was ever pushed)." >&2
  exit 1
fi
echo "check-secrets: no secrets found"
