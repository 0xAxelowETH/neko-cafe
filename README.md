# Neko Cafe — A Cozy Terminal for Android

```
    ( (        /\_/\
     ) )      ( o.o )
  .________.   > ^ <
  |  >_    |]
  \________/
```

Neko Cafe is a terminal emulator for Android. It runs a real shell inside a pseudo-terminal (PTY)
and renders it with its own xterm-256color emulator, with no third-party libraries.

*Keywords: terminal, shell, command line, linux, android terminal emulator.*

## Features

- A real interactive shell (`/system/bin/sh`, or `bash` if you place one in `$PREFIX/bin`)
- Terminal emulation: 16/256/truecolor, bold/italic/underline, scroll regions,
  alternate screen (for `vi`, `top`, `less`), bracketed paste, window titles, UTF-8
- Multiple sessions (tabs at the top, **+** for a new session, long-press a tab to close it)
- Extra keys row: `ESC / - HOME ↑ END PGUP` and `TAB CTRL ALT ← ↓ → PGDN`
  (CTRL/ALT apply to the next key, arrows repeat while held)
- Swipe to scroll back through history (3000 lines), pinch to zoom (size is remembered)
- Wide characters: emoji and CJK take two columns; emoji sequences (ZWJ families like 👨‍👩‍👧,
  skin tones like 👍🏽, flags like 🇮🇩) are kept together as one character
- Text selection: long-press a word to select it, drag the orange handles to adjust
  (dragging to the top/bottom edge scrolls), then **Copy · Paste · Select all · More…**
  from the floating toolbar. Tap elsewhere or start typing to cancel. Selections never split
  an emoji or wide character in half, and copied text keeps whole emoji sequences.
- **More…** opens the app menu: Paste, Copy all text, New session, Close session, Reset terminal
- Hardware keyboards supported (Ctrl, Alt, arrows, F1–F12, ...)
- Foreground service + notification keep sessions alive in the background
- Coffee-colored theme with a ginger-cat cursor

## The `neko` command

Every session has a `neko` command, which is also the package manager:

```
$ neko source https://example.com/neko-menu   # where the menu comes from (once)
$ neko refresh            # fetch the latest menu
$ neko menu [term]        # list / search packages
$ neko order hello-neko   # install packages + their dependencies
$ neko info hello-neko    # details of a package
$ neko list               # installed packages
$ neko upgrade            # update installed packages
$ neko remove hello-neko  # uninstall
$ neko about              # version, paths, source, Android version, CPU arch
```

How it works:
- Packages are `.tar.gz` archives whose files are extracted into `$PREFIX`
  (`bin/`, `lib/`, `share/`, ...). Every download is checked against the SHA-256
  checksum on the menu before anything is installed.
- Archives can't write outside `$PREFIX` (absolute paths, `..` and symlink tricks are refused).
- Files are replaced through a rename, so a program can be upgraded while it is running.
- Use an `https://` source: with plain `http://` the menu and its checksums could be altered
  on the network (`neko` prints a warning).
- Dependencies are installed first; removing a package that others need is refused
  unless `--force` is given.
- State lives in `$PREFIX/var/lib/neko`, the source URL in `$PREFIX/etc/neko/sources`.
- The package commands are Kotlin code inside the app, started from the shell through
  `app_process`, which runs code from the app's APK as a command-line program.

### Publishing a menu

`tools/neko-repo/build.sh` turns package folders into a menu:

```
tools/neko-repo/packages/<name>/package.conf   # NAME, VERSION, DESCRIPTION, DEPENDS
tools/neko-repo/packages/<name>/<arch>/...     # files relative to $PREFIX
```

`<arch>` is `all` (scripts) or `aarch64`, `arm`, `x86_64`, `i686` (binaries).
Binaries must be built for Android (bionic) or be statically linked, and must not
hard-code another app's paths.

```
cd tools/neko-repo
./build.sh ./packages ./dist "My Neko menu"
```
It works with GNU tar (Linux, Git Bash) and bsdtar (macOS); set `TAR=...` to pick a specific one.
Hard links inside a package are installed as copies.

Upload the contents of `dist/` to any static HTTPS host (GitHub Pages, a repo's raw URL, ...)
and run `neko source <that URL>` on the device. A sample package, `hello-neko`, is included.

## Directory layout on the device

| Variable  | Location                                        |
|-----------|-------------------------------------------------|
| `$HOME`   | `/data/data/com.nekocafe.terminal/files/home`   |
| `$PREFIX` | `/data/data/com.nekocafe.terminal/files/usr`    |
| `$PATH`   | `$PREFIX/bin` + Android's default PATH          |
| `$TMPDIR` | `$PREFIX/tmp`                                   |

Customize the prompt and aliases in `~/.mkshrc`.

## Building

### Option A — Android Studio
1. Install [Android Studio](https://developer.android.com/studio).
2. *File → Open* → select this folder. Android Studio downloads Gradle, the SDK, NDK and CMake.
3. Connect a phone with USB debugging enabled and press **Run ▶**.

### Option B — GitHub Actions
1. Push this folder to a GitHub repository.
2. The **Build APK** workflow runs the unit tests and builds the APK automatically
   (see the **Actions** tab).
3. Download the APK from the run's *Artifacts* (`neko-cafe-debug`).

### Option C — Command line
Requires JDK 17 and the Android SDK (with NDK and CMake 3.22.1).
Create `local.properties` with `sdk.dir=<path to your Android SDK>`, then:
```
./gradlew assembleDebug        # Windows: gradlew.bat assembleDebug
```
The APK is written to `app/build/outputs/apk/debug/`.

### Signing a release
Without a key of your own, `assembleRelease` signs with the debug key (fine for testing,
not for publishing: anyone has that key, and Android refuses updates signed by a different key).

1. Create a key once and keep it safe; losing it means you can never update the app:
   ```
   keytool -genkeypair -v -keystore neko-release.jks -alias neko -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Create `keystore.properties` in the project root (it is git-ignored, like `*.jks`):
   ```
   storeFile=neko-release.jks
   storePassword=...
   keyAlias=neko
   keyPassword=...
   ```
   For CI, set the environment variables `NEKO_KEYSTORE`, `NEKO_KEYSTORE_PASSWORD`,
   `NEKO_KEY_ALIAS` and `NEKO_KEY_PASSWORD` instead.
3. `./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk`.
   Increase `versionCode` in `app/build.gradle.kts` for every release you publish.

### Unit tests
```
./gradlew testDebugUnitTest
```
They run on the computer (no device needed) and cover:
- the emulator: wide characters, emoji clusters, invalid UTF-8, scrollback bookkeeping
- text selection (emoji-aware, following scrolled content)
- the package manager: menu parsing and validation, install order, checksums, unsafe archives,
  upgrades, removal, and the sample menu built by `tools/neko-repo/build.sh`
- reading process output with a bounded queue, and finding a session's processes

## Technical notes

- **targetSdk is 28 on purpose**: starting with targetSdk 29, Android forbids apps
  from executing programs stored in their own data directory. As a result the app cannot be published
  on Google Play, but it can be sideloaded.
- No public package menu exists yet: `neko` needs a source you publish with `tools/neko-repo`.
  Packages built for other Android terminal apps cannot be reused directly, because they are
  compiled for that app's own install directory (`$PREFIX`).

## Source layout

```
app/src/main/
├── assets/
│   ├── neko                       # the `neko` helper command (installed to $PREFIX/bin)
│   └── mkshrc                     # default ~/.mkshrc
├── cpp/pty.c                      # JNI: create a PTY, fork, exec the shell
└── java/com/nekocafe/terminal/
    ├── MainActivity.kt            # UI: session tabs, menu, extra keys
    ├── TerminalSession.kt         # one shell process + its PTY, writer thread, closing
    ├── OutputPump.kt              # reads process output into the UI with a bounded queue
    ├── ProcessTree.kt             # finds every process of a session (to stop them all)
    ├── SessionManager.kt          # list of sessions
    ├── TerminalService.kt         # foreground service + notification
    ├── ShellEnvironment.kt        # HOME/PREFIX/PATH, installs neko & ~/.mkshrc, welcome message
    ├── Pty.kt                     # native method declarations
    ├── emulator/                  # escape sequence parser, screen buffer, character widths
    ├── pkg/                       # package manager behind `neko` (menu, install, tar, JSON)
    └── view/                      # TerminalView (render + input), selection, extra keys, colors
app/src/test/                      # JVM unit tests (+ the sample menu in resources/)
tools/neko-repo/                   # build.sh + sample package for publishing a menu
```
