# Changelog

All notable changes to Neko Cafe. Versions follow the app's `versionName`.

## [Unreleased]

### Added
- **AI agents**: `neko agent add gemini | claude | codex` (or any npm package) and
  `neko agent key`, which stores API keys encrypted with the Android Keystore.
- **Phone features**: `neko open`, `neko share`, `neko copy`, `neko paste`,
  `neko setup-storage` (`~/storage` links to Download, DCIM, ...), `neko wake-lock` /
  `wake-unlock` (also in the notification) and `neko battery`.
- **Packages**: vim, tmux, htop, jq, fd, wget, make and libarchive (unzip, bsdtar).
- **Signed menu**: the app checks the signature of the official menu.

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
