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

rm -rf "$TMPDIR/t-env" "$TMPDIR/t-bin" "$TMPDIR/t-s" "$TMPDIR/t-node" "$TMPDIR/proj"
echo
echo "Result: $pass passed, $fail failed, $skip skipped"
[ $fail -eq 0 ]
