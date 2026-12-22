# Developer guide

How Neko Cafe is built, tested and published. For using the app, see the
[usage guide](USAGE.md); for contributing, [CONTRIBUTING.md](../CONTRIBUTING.md).

## How the package manager works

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
- The official menu is signed: the menu build signs `index.json` (ECDSA P-256 / SHA-256) with
  the key in the `NEKO_MENU_KEY` secret and the app checks `index.json.sig` against the key
  built into it (`PackageManager.OFFICIAL_KEY`, the same as
  `tools/neko-repo/menu-signing.pub.pem`). Other sources are not signature-checked.

## Publishing a menu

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

The official menu is built by `.github/workflows/packages.yml`: it cross-compiles the
packages that have a recipe in `tools/neko-repo/recipes/` (Node.js for `aarch64` and
`x86_64`, with the Android NDK), adds the folders in `tools/neko-repo/packages/` and
publishes the result to GitHub Pages.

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

## Signing a release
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
   Elsewhere, set the environment variables `NEKO_KEYSTORE`, `NEKO_KEYSTORE_PASSWORD`,
   `NEKO_KEY_ALIAS` and `NEKO_KEY_PASSWORD` instead. On GitHub Actions, store them as the
   repository secrets `NEKO_KEYSTORE_BASE64` (the keystore file, base64-encoded),
   `NEKO_KEYSTORE_PASSWORD`, `NEKO_KEY_ALIAS` and `NEKO_KEY_PASSWORD`; the build checks that the
   release APK carries the expected certificate (`RELEASE_CERT_SHA256` in `build.yml`).
3. `./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk`.
   Increase `versionCode` in `app/build.gradle.kts` for every release you publish.
4. To publish: add `.github/release-notes/v<versionName>.md`, then push the tag
   `v<versionName>`; CI builds, verifies and attaches the signed APK to a new GitHub Release.

## Keeping secrets out of the repository

The release keystore, `keystore.properties`, the private menu key and any API key stay outside
the repository; `.gitignore` covers them. `tools/check-secrets.sh` fails when a tracked file looks
like a private key, a keystore, an API token or a signing password. CI runs it on every push,
and it can also stop a commit on your machine:

```sh
git config core.hooksPath tools/git-hooks
```

If a secret was ever pushed, rotate it: removing it from a later commit does not take it back.

## Device tests

`.github/workflows/device-test.yml` builds the debug APK, starts Android 10 and Android 15
emulators, opens the app and runs `tools/device-test/device-tests.sh` inside the app's sandbox
(`adb shell run-as`) with the environment of the app's own shell. It covers the exec shim,
`neko`/`pkg`/`apt` with a local test menu, the phone features (clipboard, open, storage,
wake lock, agent keys), Node.js and npm, the AI agents, every base package of the official
menu (a base package missing from the menu is a failure) and, on Android 11+ images, the
aarch64 packages through ARM translation. They run on pushes that
change the app or the tests, and after every menu build; a push that only changes package
recipes is tested once its menu build has published the new packages. A recipe that fails
to build does not fail the menu build: it is a warning listed in that run's summary.
The same script works with a phone connected over adb:

```
tools/device-test/run.sh app/build/outputs/apk/debug/app-debug.apk
```

## Unit tests
```
./gradlew testDebugUnitTest
```
They run on the computer (no device needed) and cover:
- the emulator: wide characters, emoji clusters, invalid UTF-8, scrollback bookkeeping
- text selection (emoji-aware, following scrolled content)
- the package manager: menu parsing and validation, install order, checksums, unsafe archives,
  upgrades, removal, and the sample menu built by `tools/neko-repo/build.sh`
- reading process output with a bounded queue, and finding a session's processes

## The app ↔ shell bridge

`neko open`, `share`, `copy`, `paste`, `setup-storage`, `wake-lock`, `battery` and
`agent-key` are requests from the shell to the running app. NekoCli (under `app_process`)
connects to the local socket `com.nekocafe.terminal.bridge` (abstract namespace) and sends a
request in the format of `pkg/BridgeProtocol.kt`; `BridgeServer.kt` in the app answers it,
but only for processes with the app's own uid. Files go to other apps through
`FilesProvider.kt` (not exported, read-only, one-file grants). Agent keys are stored by
`AgentKeys.kt` (AES-GCM, key in the Android Keystore) and added to the environment of new
sessions by `ShellEnvironment.kt`.

## Screenshots

The README screenshots are taken on an emulator by `tools/device-test/screenshots.sh`; run
the **Screenshots** workflow from the Actions tab and copy its images to `docs/screenshots/`.

## Technical notes

- **targetSdk is 28 on purpose**: starting with targetSdk 29, Android forbids apps
  from executing programs stored in their own data directory. As a result the app cannot be published
  on Google Play, but it can be sideloaded.
- Packages built for other Android terminal apps cannot be reused directly, because they are
  compiled for that app's own install directory (`$PREFIX`).
- **Exec shim**: Android has no `/bin` or `/usr/bin`. The shell starts with
  `LD_PRELOAD=libnekoexec.so` (`app/src/main/cpp/neko_exec.c`), which wraps `execve()` and
  the `execv`/`execvp`/`execvpe`/`execl*` family (newer Android versions no longer send those
  through an interposable `execve`, so Node.js's `child_process` would miss the shim):
  a program path in `/bin`, `/usr/bin`, `/usr/local/bin`, `/sbin` or `/usr/sbin` runs from
  `$PREFIX/bin` or `/system/bin` instead, and so does the interpreter of a script with
  such a `#!` line. Native libraries are extracted on install (`useLegacyPackaging`) so the
  library has a real file path. The path logic is tested with
  `app/src/main/cpp/test/neko_exec_test.c` (any C compiler; it runs in CI).

## Source layout

```
app/src/main/
├── assets/
│   ├── neko                       # the `neko` helper command (installed to $PREFIX/bin)
│   ├── pkg                        # `pkg` command names, forwarded to `neko`
│   └── mkshrc                     # default ~/.mkshrc
├── cpp/pty.c                      # JNI: create a PTY, fork, exec the shell
├── cpp/neko_exec*.c               # LD_PRELOAD exec shim for /bin, /usr/bin and #! lines
└── java/com/nekocafe/terminal/
    ├── MainActivity.kt            # UI: session tabs, menu, extra keys
    ├── TerminalSession.kt         # one shell process + its PTY, writer thread, closing
    ├── OutputPump.kt              # reads process output into the UI with a bounded queue
    ├── ProcessTree.kt             # finds every process of a session (to stop them all)
    ├── SessionManager.kt          # list of sessions
    ├── TerminalService.kt         # foreground service + notification, wake lock
    ├── BridgeServer.kt            # answers neko open/share/copy/paste/storage/... from the shell
    ├── FilesProvider.kt           # read-only file sharing with other apps
    ├── StorageAccess.kt           # ~/storage links to shared folders
    ├── AgentKeys.kt               # API keys encrypted with the Android Keystore
    ├── ShellEnvironment.kt        # HOME/PREFIX/PATH, installs neko/pkg & ~/.mkshrc, welcome message
    ├── Pty.kt                     # native method declarations
    ├── emulator/                  # escape sequence parser, screen buffer, character widths
    ├── pkg/                       # package manager behind `neko` (menu + signature, install,
    │                              # tar, JSON, bridge protocol)
    └── view/                      # TerminalView (render + input), selection, extra keys, colors
app/src/test/                      # JVM unit tests (+ the sample menu in resources/)
tools/neko-repo/                   # build.sh + package folders for publishing a menu
tools/neko-repo/recipes/           # cross-compile scripts (nodejs/, base/*.sh)
tools/neko-repo/site/              # home page of the menu site
tools/device-test/                 # emulator / phone tests (run.sh + device-tests.sh)
docs/                              # usage and developer guides, screenshots
```
