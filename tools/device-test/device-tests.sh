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

# ---------------------------------------------------------------- phone features (bridge)
section "Phone features (neko open, copy, storage, ...)"
expect "the app answers" "Copied" sh -c 'neko copy "neko-clip-$$" && echo Copied'
clip=$(neko paste 2>&1)
case "$clip" in
  neko-clip-*) ok "clipboard round trip" ;;
  *) bad "clipboard round trip" "got: $clip" ;;
esac
expect "neko copy reads a pipe" "piped-text" sh -c 'printf piped-text | neko copy && neko paste'
# After the clipboard tests: on Android 13+ a first notification may show a permission
# dialog, and only the app in focus may read the clipboard.
check "neko notify" neko notify -t "Device test" "Notifications work"
expect "neko open checks the file" "no such file" sh -c 'neko open /nonexistent/file.txt 2>&1; true'
printf 'hello from neko\n' > "$HOME/neko-open-test.txt"
if out=$(cd "$HOME" && neko open neko-open-test.txt 2>&1); then
  ok "neko open a file"
else
  case "$out" in
    *"no app on this phone"*) skipped "neko open a file (no viewer app on this emulator)" ;;
    *) bad "neko open a file" "$out" ;;
  esac
fi
rm -f "$HOME/neko-open-test.txt"
expect "neko wake-lock" "awake" neko wake-lock
expect "neko wake-unlock" "released" neko wake-unlock
if out=$(neko setup-storage 2>&1); then
  check "~/storage/downloads is linked" test -L "$HOME/storage/downloads"
  # These tests run through run-as, which on Android 11+ does not see shared storage the way
  # the app does; run.sh checks writing there from a real session instead.
  if [ "$(getprop ro.build.version.sdk)" -lt 30 ]; then
    expect "write to shared storage" "storage-ok" sh -c 'echo storage-ok > "$HOME/storage/downloads/neko-devtest.txt" && cat "$HOME/storage/downloads/neko-devtest.txt"'
    rm -f "$HOME/storage/downloads/neko-devtest.txt"
  fi
else
  bad "neko setup-storage (permission granted by the test runner)" "$out"
fi
expect "agent key: save" "Saved DEVTEST_AGENT_KEY" sh -c 'printf "sk-test-123" | neko agent-key set DEVTEST_AGENT_KEY'
expect "agent key: list" "DEVTEST_AGENT_KEY" neko agent-key list
expect "agent key: delete" "Deleted" neko agent-key delete DEVTEST_AGENT_KEY
expect "agent key: rejects bad names" "not a valid" sh -c 'printf x | neko agent-key set "bad name" 2>&1; true'
expect "agent key: refuses to replace PATH" "not a valid" sh -c 'printf x | neko agent-key set PATH 2>&1; true'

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
  # ES modules (most AI agents are written as ES modules).
  printf 'import os from "node:os";\nawait Promise.resolve();\nconsole.log("esm-ok", typeof os.cpus);\n' > "$TMPDIR/t-esm.mjs"
  expect "ES module with top-level await" "esm-ok function" node "$TMPDIR/t-esm.mjs"
  expect "dynamic import()" "dyn-ok" node -e 'import("node:path").then(m => console.log("dyn-ok", typeof m.join))'
  expect "JS writes to stderr" "stderr-ok" node -e 'process.stderr.write("stderr-ok\n")'
  expect "uncaught errors are printed" "boom-cjs" sh -c 'node -e "throw new Error(\"boom-cjs\")" 2>&1; true'
  expect "uncaught ES module errors are printed" "boom-esm" sh -c 'node --input-type=module -e "throw new Error(\"boom-esm\")" 2>&1; true'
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

# ---------------------------------------------------------------- AI agents
section "AI agents (neko agent)"
if [ $node_ready -eq 1 ]; then
  # agent_test <name> <command> <text --version prints>: on failure, shows what npm installed.
  agent_test() {
    expect "neko agent add $1" "Ready" neko agent add "$1"
    out=$("$2" --version 2>&1)
    code=$?
    case "$out" in
      *"$3"*) [ $code -eq 0 ] && { ok "$2 runs"; return; } ;;
    esac
    bin=$(command -v "$2")
    real=$(readlink -f "$bin" 2>/dev/null)
    # The hook prints every way the process can end, also in child processes it starts.
    cat > "$TMPDIR/exit-hook.cjs" <<'HOOK'
const fs = require("fs");
const log = (...a) => { try { fs.writeSync(1, "[hook " + process.pid + "] " + a.join(" ") + "\n"); } catch {} };
process.on("uncaughtExceptionMonitor", (e, origin) => log("uncaught", origin, (e && e.stack) || e));
process.on("unhandledRejection", (r) => { log("unhandled rejection", (r && r.stack) || r); process.exitCode = 1; });
const realExit = process.exit;
process.exit = function (code) { log("process.exit(" + code + ")", new Error("from").stack); return realExit.apply(this, arguments); };
process.on("exit", (code) => log("exit event, code", code));
log("start", process.argv.slice(1).join(" "));
HOOK
    diag=$(NODE_OPTIONS="--require $TMPDIR/exit-hook.cjs" node --trace-uncaught "$real" --version 2>&1 | tail -n 60)
    bad "$2 runs" "exit $code: $out
bin: $bin -> $real
direct run: $diag"
  }
  expect "neko agent lists the agents" "gemini" neko agent
  agent_test gemini gemini "."
  agent_test claude claude "Claude Code"
  out=$(neko agent add codex 2>&1)
  code=$?
  case "$out" in
    *"not available on Android"*) [ $code -ne 0 ] && ok "codex is refused with a reason" || bad "codex is refused with a reason" "exit 0: $out" ;;
    *) bad "codex is refused with a reason" "exit $code: $out" ;;
  esac
  expect "Claude Code's self-updater is off" "1" sh -c 'echo "$DISABLE_AUTOUPDATER"'
  for a in gemini claude; do neko agent remove "$a" > /dev/null 2>&1; done
  pkg uninstall nodejs > /dev/null 2>&1
else
  skipped "AI agents (Node.js is not on the menu for $(uname -m))"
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
  # posix_spawn (used by Rust, Go, ...) also gets /usr/bin/env scripts mapped by the exec
  # shim. Called through ctypes: python is built for API 24, where os.posix_spawn is missing.
  expect "posix_spawn runs a #!/usr/bin/env script" "py-script-ok" python3 -c 'import ctypes, os, sys
libc = ctypes.CDLL(None)
script = sys.argv[1].encode()
argv = (ctypes.c_char_p * 2)(script, None)
env = [(k + "=" + v).encode() for k, v in os.environ.items()]
envp = (ctypes.c_char_p * (len(env) + 1))(*env, None)
pid = ctypes.c_int()
r, w = os.pipe()
saved = os.dup(1)
os.dup2(w, 1)
rc = libc.posix_spawn(ctypes.byref(pid), script, None, None, argv, envp)
os.dup2(saved, 1)
os.close(w)
if rc:
    print("posix_spawn error", os.strerror(rc))
    sys.exit(1)
out = os.read(r, 1000).decode()
os.waitpid(pid.value, 0)
print(out.strip())' "$TMPDIR/t-py"
  expect "pip runs" "pip " pip --version
  expect "pip install (pure Python package)" "Successfully installed" pip install --no-cache-dir six
  expect "installed module imports" "six-ok" python3 -c 'import six; print("six-ok")'
fi
rm -f "$TMPDIR/rg.txt" "$TMPDIR/k" "$TMPDIR/k.pub" "$TMPDIR/t-py"

# Tools added in 1.3.
W="$TMPDIR/t-tools"
rm -rf "$W" && mkdir -p "$W/src/sub" && printf 'alpha\nbeta\n' > "$W/src/a.txt" && printf 'x\n' > "$W/src/sub/b.txt"
if base_test vim; then
  expect "vim runs" "VIM - Vi IMproved" vim --version
  printf 'cat\n' > "$W/v.txt"
  check "vim edits a file (ex mode)" sh -c 'vim -es -u NONE -c "s/cat/neko/" -c "wq" "$1" && grep -q neko "$1"' _ "$W/v.txt"
fi
if base_test tmux; then
  expect "tmux runs" "tmux 3" tmux -V
  expect "tmux starts a session" "devtest" sh -c 'tmux new-session -d -s devtest "sleep 30" && tmux ls; tmux kill-server'
fi
if base_test htop; then
  expect "htop runs" "htop 3" htop --version
  # Android 8+ blocks /proc/stat; htop used to stop with "Cannot open /proc/stat".
  check "htop starts without /proc/stat" sh -c '
    out=$(TERM=xterm-256color timeout 10 htop -n 1 < /dev/null 2>&1)
    case "$out" in *"/proc/stat"*) echo "$out" | tail -n 3; exit 1 ;; esac'
fi
if base_test jq; then
  expect "jq filters JSON" "42" sh -c 'echo "{\"a\":{\"b\":42}}" | jq .a.b'
fi
if base_test fd; then
  expect "fd finds files" "b.txt" fd b.txt "$W/src"
fi
if base_test wget; then
  expect "wget HTTPS (checks the certificate)" "wget-ok" sh -c 'wget -q -O "$1/w.html" https://github.com && echo wget-ok' _ "$W"
fi
if base_test make; then
  printf 'all:\n\t@echo make-ok\n' > "$W/Makefile"
  expect "make runs a Makefile" "make-ok" make -C "$W"
fi
if base_test libarchive; then
  expect "bsdtar round trip" "beta" sh -c 'cd "$1" && bsdtar -czf t.tgz src && mkdir -p x && bsdtar -xzf t.tgz -C x && cat x/src/a.txt' _ "$W"
fi
if base_test tree; then
  expect "tree lists folders" "sub" tree "$W/src"
fi
if base_test zip; then
  expect "zip makes an archive" "adding" sh -c 'cd "$1" && zip -r t.zip src' _ "$W"
  if command -v unzip > /dev/null 2>&1; then
    expect "unzip reads it" "beta" sh -c 'cd "$1" && mkdir -p u && unzip -o -q t.zip -d u && cat u/src/a.txt' _ "$W"
  fi
fi
if base_test lua; then
  expect "lua runs" "lua-ok 4" lua -e 'print("lua-ok " .. 2 + 2)'
fi
if base_test rsync; then
  expect "rsync copies a folder" "x" sh -c 'rsync -a "$1/src/" "$1/copy/" && cat "$1/copy/sub/b.txt"' _ "$W"
fi
if base_test file; then
  expect "file knows a program" "ELF" file /system/bin/sh
  expect "file knows text" "text" file "$W/src/a.txt"
fi
if base_test zstd; then
  expect "zstd round trip" "alpha" sh -c 'zstd -q -f "$1/src/a.txt" -o "$1/a.zst" && zstd -q -d -c "$1/a.zst"' _ "$W"
fi
rm -rf "$W"
for name in vim tmux htop jq fd wget make libarchive tree zip lua rsync file zstd; do
  pkg list-installed 2>/dev/null | grep -q "^  $name " && neko remove --force "$name" > /dev/null 2>&1
done

for name in python openssh ripgrep sqlite xz bzip2 git curl openssl less nano bash ncurses ca-certificates; do
  pkg list-installed 2>/dev/null | grep -q "^  $name " && neko remove --force "$name" > /dev/null 2>&1
done
rm -rf "$TMPDIR/hw" "$TMPDIR/t-bash"

# ---------------------------------------------------------------- ARM packages
# Phones are ARM; these emulators are x86_64. Android 11+ emulator images can run ARM
# programs through Google's translation layer, so the aarch64 packages get a smoke test.
# (After the x86_64 packages are removed: their libraries would be found first.)
section "aarch64 packages (through ARM translation)"
ARMP="$TMPDIR/armprefix"
rm -rf "$ARMP"; mkdir -p "$ARMP/etc/neko"
cp "$PREFIX/etc/neko/sources" "$ARMP/etc/neko/sources"
if out=$(NEKO_ARCH=aarch64 PREFIX="$ARMP" neko order ripgrep 2>&1) && "$ARMP/bin/rg" --version > /dev/null 2>&1; then
  ok "aarch64 ripgrep installs and runs"
  if NEKO_ARCH=aarch64 PREFIX="$ARMP" neko order bash git curl python nodejs > "$TMPDIR/arm.log" 2>&1; then
    ok "aarch64 bash, git, curl, python and nodejs install"
    expect "aarch64 bash" "arm-bash-ok" "$ARMP/bin/bash" -c 'echo arm-bash-ok'
    expect "aarch64 git" "git version" "$ARMP/bin/git" --version
    expect "aarch64 curl HTTPS" "200" "$ARMP/bin/curl" -sS -o /dev/null -w '%{http_code}' --cacert "$ARMP/etc/tls/cert.pem" https://github.com
    # python3 finds libpython through its rpath ($PREFIX/lib of a real install), and the
    # emulator's ARM translation does not use LD_LIBRARY_PATH to point it at this test prefix.
    skipped "aarch64 python (ARM translation cannot load libpython from a test prefix)"
    expect "aarch64 node" "arm-node-ok arm64" "$ARMP/bin/node" -e 'console.log("arm-node-ok", process.arch)'
  else
    bad "aarch64 bash, git, curl, python and nodejs install" "$(tail -n 15 "$TMPDIR/arm.log")"
  fi
else
  case "$out" in
    *"Exec format error"*|"") skipped "aarch64 packages (this emulator cannot run ARM programs)" ;;
    *) if [ -x "$ARMP/bin/rg" ]; then skipped "aarch64 packages (this emulator cannot run ARM programs)"; else bad "aarch64 ripgrep installs" "$out"; fi ;;
  esac
fi
rm -rf "$ARMP" "$TMPDIR/arm.log"

rm -rf "$TMPDIR/t-env" "$TMPDIR/t-bin" "$TMPDIR/t-s" "$TMPDIR/t-node" "$TMPDIR/t-esm.mjs" "$TMPDIR/exit-hook.cjs" "$TMPDIR/proj"
echo
echo "Result: $pass passed, $fail failed, $skip skipped"
[ $fail -eq 0 ]
