# Changelog

All notable changes to Neko Cafe. Versions follow the app's `versionName`.

## [Unreleased]

## [1.3] - 2026-12-23

### Added
- **App screens** (☰ in the tab bar): Packages (install, update, remove with a tap),
  AI agents (install, save a key, get a key, start, add your own), Scripts & shortcuts,
  Settings and About (links, report a problem, privacy, licenses, signing certificate).
- **Settings**: themes (Espresso, Latte, Midnight), JetBrains Mono font, bell (vibrate or
  beep), keep the screen on, your own extra keys (F1–F12, DEL, INS, PASTE, ...), and backup
  and restore of the home folder with the package list.
- **Welcome card** on first start with one-tap actions.
- Tappable links in the terminal output (Open or Copy).
- Rename sessions (long-press a tab), and keyboard shortcuts (Ctrl+Shift+T, W, V, C, M,
  arrows, = and -).
- **Share → Neko Cafe** from other apps saves files or text in `~/downloads`.
- `neko notify` shows a notification, for example when a long job ends.
- Run scripts from `~/.shortcuts` with a home-screen widget or pinned shortcuts.
- Works on tablets, foldables and in split screen.
- **AI agents**: `neko agent add gemini | claude` (or any npm package) and
  `neko agent key`, which stores API keys encrypted with the Android Keystore.
  `neko agent add` tries the agent once, so "Ready" means it really starts.
- **Phone features**: `neko open`, `neko share`, `neko copy`, `neko paste`,
  `neko setup-storage` (`~/storage` links to Download, DCIM, ...), `neko wake-lock` /
  `wake-unlock` (also in the notification) and `neko battery`.
- **Packages**: vim, tmux, htop, jq, fd, wget, make, libarchive (unzip, bsdtar), zip,
  zstd, tree, rsync, file and lua.
- **Signed menu**: the app checks the signature of the official menu.

### Fixed
- `htop` works on Android 8 and later, where apps may not read `/proc/stat` (it stopped
  with "Cannot open /proc/stat"); the CPU meters stay at 0 there (htop 3.4.1-1 on the menu).
- The welcome card shows its text first and the choices after it.
- `pkg` tries a download again when the network drops out for a moment (no DNS, a reset
  connection) instead of failing the whole install.
- Node.js programs that crash print their error in the terminal instead of exiting silently
  (Node.js 26.15.1-1 on the menu).
- Gemini CLI starts on Android.
- Programs that start others with `posix_spawn` (Rust, Go, ...) can run `#!/usr/bin/env`
  scripts and `/usr/bin/...` paths too.

### Security
- `neko` checks that the app answers on the bridge before sending anything (another app
  could take the bridge's name and receive an API key).
- Saved API keys can no longer replace variables the terminal needs (`PATH`, `LD_PRELOAD`,
  `HOME`, ...).
- Pasting several lines asks first, because each line runs as a command; pasted text can no
  longer end a bracketed paste early.
- Restoring a backup warns that it can change your shell settings.
- The Node.js source is checked against a hash kept in the repository.
- Every GitHub Action the workflows use is pinned to a commit, so a moved tag cannot change
  what runs in the build.
- Every push is checked for committed keys, tokens and passwords, and the release and menu keys
  are removed from the build machine even when a build fails.
- The package manager refuses a signed menu older than the one it has (an old menu could be
  served again to hold back fixes), and stops downloads that are larger than expected.
- "Share → Neko Cafe" no longer accepts links to the app's own files, cleans text-direction
  tricks from file names, and stops before it fills the phone's storage.
- The app's screens ignore taps through overlays; the API key dialog is hidden from screenshots
  and recent apps, and a pasted key is cleared from the clipboard once saved.
- Terminal titles can no longer carry control or text-direction characters.

### Changed
- Claude Code is installed at 2.1.112, the last version that runs on Node.js; its
  self-updater is off. Codex CLI is listed as not available on Android yet, with the reason.

## [1.2] - 2026-12-22

### Added
- Packages on the menu: python (with pip), git, openssh, bash, nano, less, ripgrep, curl,
  openssl, sqlite, xz, bzip2, ncurses, ca-certificates.

### Fixed
- `pkg` / `neko` could report an error after a command that worked, on Android 10.

## [1.1] - 2026-12-22

### Added
- The online package menu with Node.js 26 LTS (npm, npx).
- `pkg` and `apt` commands with the familiar names.
- Linux paths: `#!/usr/bin/env ...` and `/bin/sh` scripts work.
- Release signing with the Neko Cafe key; Apache-2.0 license; usage guide.

## [1.0] - 2026-12-22

- First release: terminal emulator with sessions, extra keys, text selection, the `neko`
  helper and its package manager.

[Unreleased]: https://github.com/0xAxelowETH/neko-cafe/compare/v1.2...HEAD
[1.2]: https://github.com/0xAxelowETH/neko-cafe/releases/tag/v1.2
[1.1]: https://github.com/0xAxelowETH/neko-cafe/releases/tag/v1.1
[1.0]: https://github.com/0xAxelowETH/neko-cafe/releases/tag/v1.0
