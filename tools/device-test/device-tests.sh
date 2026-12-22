#!/system/bin/sh
# Device tests for Neko Cafe. Runs inside the app's sandbox (adb shell run-as), using the
# exact environment of the shell the app started, so commands run as they do in the terminal.
#
# Usage (from run.sh): sh files/devtest.sh <require-node: 0|1>
REQUIRE_NODE="${1:-0}"
DEFAULT_SOURCE="https://0xaxeloweth.github.io/neko-cafe"

pass=0
fail=0
skip=0
ok() { pass=$((pass + 1)); echo "PASS  $1"; }
bad() {
  fail=$((fail + 1))
  echo "FAIL  $1"
  [ -n "$2" ] && printf '%s\n' "$2" | head -n 25 | sed 's/^/        /'
}
skipped() { skip=$((skip + 1)); echo "SKIP  $1"; }

# expect <name> <text the output must contain> <command...>
expect() {
  name="$1" want="$2"
  shift 2
  out=$("$@" 2>&1)
  code=$?
  case "$out" in
    *"$want"*) [ $code -eq 0 ] && ok "$name" || bad "$name" "exit $code: $out" ;;
    *) bad "$name" "expected '$want', exit $code, got: $out" ;;
  esac
}
# check <name> <command...>  (passes when the command succeeds)
check() {
  name="$1"
  shift
  if out=$("$@" 2>&1); then ok "$name"; else bad "$name" "$out"; fi
}

section() { echo; echo "== $1"; }

# ---------------------------------------------------------------- environment
section "App shell environment"
if [ "${NEKO_DEVTEST_INNER:-}" != 1 ]; then
  # Take over the environment of the shell the app started...
  shellpid=""
  for p in /proc/[0-9]*; do
    [ "$p" = "/proc/$$" ] && continue
    if (tr '\0' '\n' < "$p/environ") 2>/dev/null | grep -q '^NEKO_APK='; then
      shellpid="${p#/proc/}"
      break
    fi
  done
  if [ -z "$shellpid" ]; then
    bad "find the app's shell" "no process with NEKO_APK in its environment (did a session start?)"
    echo; echo "Result: $pass passed, $fail failed, $skip skipped"
    exit 1
  fi
  (tr '\0' '\n' < "/proc/$shellpid/environ") 2>/dev/null > "$PWD/devtest.env"
  while IFS= read -r line; do
    case "$line" in [A-Za-z_]*=*) export "$line" ;; esac
  done < "$PWD/devtest.env"
  # ...and start again as a new shell, so LD_PRELOAD (the exec shim) is loaded like in the app.
  export NEKO_DEVTEST_INNER=1 NEKO_DEVTEST_SHELL="$shellpid"
  exec /system/bin/sh "$0" "$@"
fi
ok "running with the environment of the app's shell (pid $NEKO_DEVTEST_SHELL)"
cd "$HOME" || exit 1

for v in HOME PREFIX TMPDIR PATH TERM NEKO_APK LD_PRELOAD; do
  eval "val=\${$v:-}"
  [ -n "$val" ] && ok "\$$v = $val" || bad "\$$v is set"
done
check "libnekoexec.so was extracted" test -f "$LD_PRELOAD"
check "neko is installed" test -x "$PREFIX/bin/neko"
check "pkg is installed" test -x "$PREFIX/bin/pkg"
check "apt is installed" test -x "$PREFIX/bin/apt"
expect "default package source" "$DEFAULT_SOURCE" cat "$PREFIX/etc/neko/sources"
echo "        Android $(getprop ro.build.version.release) (API $(getprop ro.build.version.sdk)), $(uname -m)"

# ---------------------------------------------------------------- exec shim
section "Exec shim (Linux paths and #! lines)"
# Paths are given to a program that runs them (like node or npm do). mksh itself checks a
# typed path before running it, so typing /usr/bin/env at the prompt is not covered.
expect "/usr/bin/env runs" "shim-ok" env /usr/bin/env echo shim-ok
expect "/bin/sh runs" "bin-sh-ok" sh -c '/bin/sh -c "echo bin-sh-ok"'
printf '#!/usr/bin/env sh\necho env-script-ok "$@"\n' > "$TMPDIR/t-env"
printf '#!/bin/sh\necho bin-script-ok\n' > "$TMPDIR/t-bin"
printf '#!/usr/bin/env -S sh\necho dash-s-ok\n' > "$TMPDIR/t-s"
chmod 700 "$TMPDIR/t-env" "$TMPDIR/t-bin" "$TMPDIR/t-s"
expect "#!/usr/bin/env sh script (with args)" "env-script-ok a b" "$TMPDIR/t-env" a b
expect "#!/bin/sh script" "bin-script-ok" "$TMPDIR/t-bin"
mkdir -p "$PREFIX/bin"
printf '#!/system/bin/sh\necho prefix-wins\n' > "$PREFIX/bin/neko-devtest-tool"
chmod 700 "$PREFIX/bin/neko-devtest-tool"
expect "\$PREFIX/bin wins for /usr/bin/<name>" "prefix-wins" env /usr/bin/neko-devtest-tool
rm -f "$PREFIX/bin/neko-devtest-tool"
# Without the shim the same command must fail: proves the shim is what makes it work.
if env -u LD_PRELOAD env /usr/bin/env true >/dev/null 2>&1; then
  skipped "control without shim (this device has a real /usr/bin/env)"
else
  ok "control: without the shim /usr/bin/env fails"
fi
expect "Android programs still work" "devtest" sh -c 'echo devtest | /system/bin/cat'

# ---------------------------------------------------------------- neko / pkg / apt
section "neko, pkg and apt commands"
expect "neko version" "neko " neko version
expect "neko help" "Usage: neko" neko help
expect "pkg help" "Usage: pkg" pkg help
expect "apt help" "apt in Neko Cafe" apt help
expect "neko source (runs app_process)" "$DEFAULT_SOURCE" neko source
expect "neko about" "Prefix" neko about

MENU="file://$(dirname "$HOME")/devmenu"
if [ -f "$(dirname "$HOME")/devmenu/index.json" ]; then
  check "use the local test menu" neko source "$MENU"
  expect "pkg update" "Menu refreshed" pkg update
  expect "pkg search" "hello-neko" pkg search hello
  expect "pkg list-all" "hello-neko" pkg list-all
  expect "pkg show" "Installed: no" pkg show hello-neko
  expect "pkg install -y" "Enjoy" pkg install -y hello-neko
  expect "installed program runs" "Hello, cafe!" hello-neko cafe
  expect "pkg list-installed" "hello-neko" pkg list-installed
  expect "apt list --installed" "hello-neko" apt list --installed
  expect "pkg files" "bin/hello-neko" pkg files hello-neko
  expect "pkg install again is a no-op" "already" pkg install hello-neko
  expect "pkg reinstall" "Enjoy" pkg reinstall hello-neko
  expect "pkg upgrade" "" pkg upgrade
  expect "pkg uninstall" "Removed" pkg uninstall hello-neko
  check "files are gone after uninstall" test ! -e "$PREFIX/bin/hello-neko"
  expect "pkg clean" "" pkg clean
  out=$(pkg install does-not-exist 2>&1) && bad "unknown package is an error" "$out" || ok "unknown package is an error"
else
  bad "local test menu was copied" "missing $(dirname "$HOME")/devmenu/index.json"
fi
check "back to the official source" neko source "$DEFAULT_SOURCE"

# ---------------------------------------------------------------- Node.js
section "Node.js from the official menu"
node_ready=0
arch_missing=0
if out=$(pkg update 2>&1) && pkg search nodejs 2>/dev/null | grep -q '^  .*nodejs .*[0-9]'; then
  if pkg search nodejs | grep -q "not for"; then
    msg="nodejs has no build for $(uname -m) on the menu"
    arch_missing=1
  else
    node_ready=1
  fi
else
  msg="the official menu has no nodejs yet: $(printf '%s' "$out" | tail -n 2)"
fi

if [ $node_ready -eq 1 ]; then
  expect "pkg install nodejs" "Enjoy" pkg install -y nodejs
  expect "node runs" "2" node -e 'console.log(1 + 1)'
  expect "node knows it is on Android" "android" node -p process.platform
  expect "npm runs" "." npm --version
  expect "npx runs" "." npx --version
  printf '#!/usr/bin/env node\nconsole.log("node-script-ok", process.argv.slice(2).join(","))\n' > "$TMPDIR/t-node"
  chmod 700 "$TMPDIR/t-node"
  expect "#!/usr/bin/env node script" "node-script-ok x,y" "$TMPDIR/t-node" x y
  expect "child_process uses the shell" "cp-ok" node -e 'process.stdout.write(require("child_process").execSync("echo cp-ok").toString())'
  # Reports everything about the child, so a failure explains itself.
  SPAWN_JS='const r = require("child_process").spawnSync(process.argv[1], process.argv.slice(2), { encoding: "utf8" });
console.log(JSON.stringify({ status: r.status, signal: r.signal, error: r.error && r.error.message, stdout: r.stdout, stderr: r.stderr }));
process.exit(r.status === 0 ? 0 : 1);'
  expect "child_process can run /usr/bin/env" "spawn-ok" node -e "$SPAWN_JS" /usr/bin/env echo spawn-ok
  expect "child_process can run a #!/usr/bin/env node script" "node-script-ok" node -e "$SPAWN_JS" "$TMPDIR/t-node" z
  expect "child_process can run /system/bin/env" "system-ok" node -e "$SPAWN_JS" /system/bin/env echo system-ok
  expect "HTTPS from node (fetch)" "200" node -e 'fetch("https://registry.npmjs.org/semver").then(r => console.log(r.status)).catch(e => { console.error(e); process.exit(1) })'
  expect "npm install -g (pure JS package)" "added" npm install -g semver --no-fund --no-audit
  expect "npm global command runs" "1.2.3" semver 1.2.3
  expect "npm init + local install" "added" sh -c 'mkdir -p "$TMPDIR/proj" && cd "$TMPDIR/proj" && npm init -y >/dev/null && npm install ms --no-fund --no-audit'
  expect "require a local package" "2000" sh -c 'cd "$TMPDIR/proj" && node -e "console.log(require(\"ms\")(\"2s\"))"'
  expect "pkg uninstall nodejs" "Removed" pkg uninstall nodejs
  check "node is gone" test ! -e "$PREFIX/bin/node"
elif [ "$REQUIRE_NODE" = "1" ] && [ $arch_missing -eq 0 ]; then
  bad "Node.js is on the menu" "$msg"
else
  skipped "Node.js tests ($msg)"
fi

# ---------------------------------------------------------------- base packages
section "Base packages from the official menu"
# on_menu <name>: the package is on the menu with a build for this phone
on_menu() {
  pkg search "$1" 2>/dev/null | grep -Eq "^  $1 [^ ]+( |\$)" || return 1
  ! pkg search "$1" 2>/dev/null | grep -E "^  $1 " | grep -q "not for"
}
base_test() {
  name="$1"
  shift
  # Every base package builds for every architecture, so a missing one means its
  # recipe failed in the last menu build (which only warns about it).
  if ! on_menu "$name"; then
    bad "$name is on the menu for $(uname -m)" "missing: its recipe failed in the last menu build"
    return 1
  fi
  expect "pkg install $name" "" pkg install -y "$name"
}
pkg update > /dev/null 2>&1
if base_test ncurses; then
  expect "tput knows 256 colors" "256" tput -T xterm-256color colors
  expect "terminfo: backspace sends DEL" 'kbs=^?' infocmp xterm-256color
  check "clear runs" sh -c 'TERM=xterm-256color clear > /dev/null'
fi
if base_test bash; then
  expect "bash runs" "5.3" bash -c 'echo "$BASH_VERSION"'
  printf '#!/usr/bin/env bash\narr=(a b c); echo "bash-script-ok ${#arr[@]}"\n' > "$TMPDIR/t-bash"
  chmod 700 "$TMPDIR/t-bash"
  expect "#!/usr/bin/env bash script" "bash-script-ok 3" "$TMPDIR/t-bash"
  expect "bash reads bash.bashrc" "ll" bash -ic 'alias ll'
fi
if base_test nano; then
  expect "nano runs" "8.7" nano --version
fi
if base_test less; then
  expect "less pages a file" "less-ok" sh -c 'echo less-ok | less -FX'
fi
if base_test openssl; then
  expect "openssl runs" "OpenSSL 3" openssl version
  expect "openssl hashes" "SHA2-256" sh -c 'echo hi | openssl sha256'
fi
if base_test curl; then
  expect "curl has TLS" "OpenSSL" curl --version
  expect "curl HTTPS (checks the certificate)" "200" curl -fsS -o /dev/null -w '%{http_code}' https://example.com/
fi
if base_test git; then
  expect "git runs" "git version 2" git --version
  expect "git clone over HTTPS" "Cloning" sh -c 'rm -rf "$TMPDIR/hw" && git clone --depth 1 https://github.com/octocat/Hello-World "$TMPDIR/hw" 2>&1'
  expect "git log" "Merge" git -C "$TMPDIR/hw" log --oneline -1
  expect "git commit" "devtest" sh -c 'cd "$TMPDIR/hw" && echo x > devtest && git add devtest && git -c user.name=neko -c user.email=neko@example.com commit -qm devtest && git log --oneline -1'
fi
if base_test bzip2; then
  expect "bzip2 round trip" "bz-ok" sh -c 'echo bz-ok | bzip2 | bzcat'
fi
if base_test xz; then
  expect "xz round trip" "xz-ok" sh -c 'echo xz-ok | xz | xz -d'
fi
if base_test sqlite; then
  expect "sqlite3 runs SQL" "42" sqlite3 :memory: 'select 6 * 7;'
fi
if base_test ripgrep; then
  printf 'alpha\nneedle here\nomega\n' > "$TMPDIR/rg.txt"
  expect "rg finds text" "needle here" rg needle "$TMPDIR/rg.txt"
fi
if base_test openssh; then
  expect "ssh runs" "OpenSSH" sh -c 'ssh -V 2>&1'
  rm -f "$TMPDIR/k" "$TMPDIR/k.pub"
  expect "ssh-keygen makes a key" "ssh-ed25519" sh -c 'ssh-keygen -q -t ed25519 -N "" -f "$TMPDIR/k" && cat "$TMPDIR/k.pub"'
  # Reaching GitHub and being refused (no key there) proves DNS, TCP and the SSH handshake.
  expect "ssh connects to a server" "Permission denied" sh -c 'ssh -o BatchMode=yes -o StrictHostKeyChecking=accept-new -o ConnectTimeout=20 -T git@github.com 2>&1; true'
  check "ssh uses the app's home for ~/.ssh" grep -q github.com "$HOME/.ssh/known_hosts"
fi
if base_test python; then
  expect "python runs" "Python 3.15" python3 --version
  expect "python knows it is on Android" "android" python3 -c 'import sys; print(sys.platform)'
  expect "python modules (ssl, sqlite3, ctypes, lzma, bz2, zlib)" "modules-ok" python3 -c 'import ssl, sqlite3, ctypes, lzma, bz2, zlib, json, curses; print("modules-ok")'
  expect "python HTTPS (checks the certificate)" "200" python3 -c 'import urllib.request; print(urllib.request.urlopen("https://pypi.org/simple/six/", timeout=30).status)'
  printf '#!/usr/bin/env python3\nprint("py-script-ok")\n' > "$TMPDIR/t-py"
  chmod 700 "$TMPDIR/t-py"
  expect "#!/usr/bin/env python3 script" "py-script-ok" "$TMPDIR/t-py"
  expect "pip runs" "pip " pip --version
  expect "pip install (pure Python package)" "Successfully installed" pip install --no-cache-dir six
  expect "installed module imports" "six-ok" python3 -c 'import six; print("six-ok")'
fi
rm -f "$TMPDIR/rg.txt" "$TMPDIR/k" "$TMPDIR/k.pub" "$TMPDIR/t-py"
for name in python openssh ripgrep sqlite xz bzip2 git curl openssl less nano bash ncurses ca-certificates; do
  pkg list-installed 2>/dev/null | grep -q "^  $name " && neko remove --force "$name" > /dev/null 2>&1
done
rm -rf "$TMPDIR/hw" "$TMPDIR/t-bash"

rm -rf "$TMPDIR/t-env" "$TMPDIR/t-bin" "$TMPDIR/t-s" "$TMPDIR/t-node" "$TMPDIR/proj"
echo
echo "Result: $pass passed, $fail failed, $skip skipped"
[ $fail -eq 0 ]
