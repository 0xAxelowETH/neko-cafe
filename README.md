<h1 align="center">DYOR...!!!!</h1>
<h3 align="center">Do Your Own Research</h3>

<p align="center">
  <img src="docs/logo.png" alt="Neko Cafe logo" width="132">
</p>

<h2 align="center">Neko Cafe</h2>

<p align="center"><b>A cozy terminal for Android</b><br>
A real shell, a package menu with Python, Node.js, git, vim and more, and AI agents in your pocket.</p>

<p align="center">
  <a href="https://github.com/0xAxelowETH/neko-cafe/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/0xAxelowETH/neko-cafe?include_prereleases&label=release&color=f0913a"></a>
  <a href="https://github.com/0xAxelowETH/neko-cafe/actions/workflows/build.yml"><img alt="Build" src="https://github.com/0xAxelowETH/neko-cafe/actions/workflows/build.yml/badge.svg"></a>
  <a href="https://github.com/0xAxelowETH/neko-cafe/actions/workflows/device-test.yml"><img alt="Device tests" src="https://github.com/0xAxelowETH/neko-cafe/actions/workflows/device-test.yml/badge.svg"></a>
  <img alt="Android 7.0+" src="https://img.shields.io/badge/Android-7.0%2B-3e2f27?logo=android&logoColor=white">
  <a href="LICENSE"><img alt="License: Apache-2.0" src="https://img.shields.io/github/license/0xAxelowETH/neko-cafe?color=b8a595"></a>
</p>

<p align="center">
  <a href="https://github.com/0xAxelowETH/neko-cafe/releases/latest"><b>Download</b></a> ·
  <a href="docs/USAGE.md"><b>Usage guide</b></a> ·
  <a href="https://0xaxeloweth.github.io/neko-cafe/"><b>Website</b></a> ·
  <a href="SECURITY.md"><b>Security</b></a> ·
  <a href="CHANGELOG.md"><b>Changelog</b></a>
</p>

> **DYOR: Do Your Own Research.** Neko Cafe is free, open-source software provided as is,
> without warranty. Read the code, check what you install, and keep your API keys to
> yourself.

---

## Screenshots

<p align="center">
  <img src="docs/screenshots/01-welcome.png" alt="The welcome card on first start" width="19%">
  <img src="docs/screenshots/02-neko.png" alt="The neko command and its help" width="19%">
  <img src="docs/screenshots/03-pkg-install.png" alt="Installing Python and git with pkg" width="19%">
  <img src="docs/screenshots/04-htop.png" alt="htop running in Neko Cafe" width="19%">
  <img src="docs/screenshots/05-agents.png" alt="The list of AI agents in the terminal" width="19%">
</p>
<p align="center">
  <img src="docs/screenshots/06-packages.png" alt="The Packages screen" width="19%">
  <img src="docs/screenshots/07-agents-screen.png" alt="The AI agents screen" width="19%">
  <img src="docs/screenshots/08-settings.png" alt="The Settings screen" width="19%">
  <img src="docs/screenshots/09-about.png" alt="The About screen" width="19%">
</p>

## Features

| | |
|---|---|
| 🖥️ **A real terminal** | xterm-256color emulator with truecolor, sessions in tabs you can rename, your own extra keys, pinch to zoom, tappable links, emoji-aware text selection, and hardware keyboard shortcuts. |
| 🎨 **Made cozy** | Three themes (Espresso, Latte, Midnight), the JetBrains Mono font, a welcome card on first start, and screens for Packages, AI agents, Scripts, Settings and About. |
| 📦 **A package menu** | `pkg install` Python (with pip), Node.js (with npm), git, vim, tmux, openssh, curl, ripgrep and more, built from source for 64-bit ARM and x86 phones. |
| 🤖 **AI agents** | Gemini CLI, Claude Code or any agent from npm, from the terminal or the AI agents screen. API keys are stored encrypted with the Android Keystore. |
| 📱 **Works with your phone** | Share files into Neko Cafe or out of it, use the clipboard, reach shared storage at `~/storage`, get a notification when a job ends, run scripts from a home-screen widget, keep long jobs running with a wake lock. |
| 💾 **Backup** | Save your home folder and package list to a file, and restore it on a new phone. |
| 🐧 **Linux-friendly** | Scripts with `#!/usr/bin/env node` or `#!/bin/sh` run unchanged, and so do programs that start `/usr/bin/...`. |
| 🔒 **Safe by design** | Signed releases, a signed package menu, a SHA-256 checksum for every package, and safe archive extraction. |

## Quick start

1. Download `neko-cafe-<version>.apk` from the [latest release](https://github.com/0xAxelowETH/neko-cafe/releases/latest)
   and open it on your phone (allow installing from this source when Android asks).
   Android 7.0 or newer.
2. Open **Neko Cafe** and order something from the menu:

```sh
pkg update                      # fetch the latest menu
pkg install python git          # install packages (and what they need)
python3 -c "print('hello from Neko Cafe')"
```

## Usage examples

**Packages**

```sh
pkg search editor               # find packages
pkg install vim tmux htop       # install several at once
pkg list-installed              # what you have
pkg upgrade                     # update everything
pkg uninstall htop              # remove a package
```

**Coding on the go**

```sh
pkg install nodejs
npm install -g typescript       # npm and npx work as usual
pip install requests            # pip comes with python
git clone https://github.com/octocat/Hello-World
ssh-keygen -t ed25519           # then add ~/.ssh/id_ed25519.pub to GitHub
```

**AI agents**

```sh
neko agent                      # the agents you can add
neko agent add gemini           # installs Node.js too, if needed
neko agent key gemini           # paste your API key (it is not shown, and stored encrypted)
gemini                          # in a new session (tap +)
```

**Your phone**

```sh
neko setup-storage              # ~/storage/downloads, ~/storage/dcim, ...
cp ~/storage/downloads/data.csv .
neko open report.pdf            # open a file in another app
neko open https://example.com   # or a link
neko share photo.jpg            # share a file
ls | neko copy                  # copy to the clipboard; neko paste prints it
neko wake-lock                  # keep running with the screen off (wake-unlock to stop)
```

## Command reference

### `pkg`: packages

| Command | Also accepted | What it does |
|---|---|---|
| `pkg update` | `refresh` | Fetch the latest menu (and check its signature) |
| `pkg upgrade` | `up`, `full-upgrade` | Fetch the menu, then update every installed package |
| `pkg install <pkg>...` | `i`, `add` | Install packages and everything they need |
| `pkg reinstall <pkg>...` | | Install packages again (repairs a broken install) |
| `pkg uninstall <pkg>...` | `remove`, `rm`, `purge` | Remove packages (refused if another package needs them; `--force` overrides) |
| `pkg search <term>` | `s` | Search the menu by name or description |
| `pkg list-all` | `la` | Show every package on the menu |
| `pkg list-installed` | `li`, `list` | Show installed packages and their versions |
| `pkg show <pkg>` | `info` | Version, description, dependencies, size, installed or not |
| `pkg files <pkg>` | `list-files` | List the files an installed package put in `$PREFIX` |
| `pkg clean` | `autoclean` | Delete leftover downloads |
| `pkg source [url]` | | Show the menu address, or use another menu |
| `pkg help` | `-h`, `--help` | Show the commands |

Options such as `-y` / `--yes` are accepted and never needed: `pkg` does not stop to ask.
`apt update`, `apt install`, `apt remove`, `apt search`, `apt show`, `apt list [--installed]`,
`apt upgrade` and `apt clean` work too.

### `neko`: the cafe

| Command | What it does |
|---|---|
| `neko menu [term]`, `order`, `remove`, `list`, `info`, `files`, `refresh`, `upgrade`, `source`, `clean` | The same package commands under their cafe names |
| `neko about` | App version, folders, menu address, Android version and CPU type |
| `neko open [--chooser] <file\|url>` | Open a file or link in another app |
| `neko share <file>` / `neko share --text <text>` | Share a file or text |
| `neko copy [text]` / `neko paste` | Copy to / print the clipboard (`copy` also reads a pipe) |
| `neko setup-storage` | Link shared folders (Download, DCIM, ...) into `~/storage` |
| `neko wake-lock` / `neko wake-unlock` | Keep running with the screen off, or stop |
| `neko battery` | Ask Android not to stop Neko Cafe in the background |
| `neko notify [-t title] <text>` | Show a phone notification (for example when a long job ends) |
| `neko agent` | List the AI agents you can add |
| `neko agent add <name>` / `remove <name>` | Install or uninstall an agent (`gemini`, `claude` or any npm package) |
| `neko agent key <name>` | Save an agent's API key, encrypted (`--delete` removes it; no name lists saved keys) |
| `neko help`, `neko version` | Help and version |

Everything else, including the shell, files, Node.js, Python and troubleshooting, is in the
**[usage guide](docs/USAGE.md)**.

## On the menu

| Category | Packages |
|---|---|
| Languages | `python` (pip), `nodejs` (npm, npx), `lua` |
| Development | `git`, `make`, `jq`, `sqlite` |
| Editors and tools | `vim`, `nano`, `tmux`, `htop`, `less`, `ripgrep` (`rg`), `fd`, `tree`, `file` |
| Network | `curl`, `wget`, `rsync`, `openssh` (`ssh`, `scp`, `sftp`, `ssh-keygen`), `openssl` |
| Shell and archives | `bash`, `ncurses`, `xz`, `bzip2`, `zstd`, `zip`, `libarchive` (`unzip`, `bsdtar`) |

See the live list with `pkg search`, or on the [website](https://0xaxeloweth.github.io/neko-cafe/).
Missing something? [Request a package](https://github.com/0xAxelowETH/neko-cafe/issues/new/choose).

## Security

- **Releases** are signed with the Neko Cafe key, certificate SHA-256
  `1b:b5:34:a7:71:cb:bf:92:79:7c:37:89:9c:01:db:99:1e:a8:eb:3c:3b:e7:ee:17:c9:22:7b:cf:69:3f:cd:59`.
- **The package menu** is signed, and the app refuses a menu whose signature does not
  match the key built into it, or that is older than the one it already has. Every package
  is checked against its SHA-256 before it is installed.
- **Packages** are built from pinned, checksummed sources by GitHub Actions, in public.
- **The shell ↔ app bridge** only answers processes of the app itself. **Shared files** are
  read-only, one file at a time.
- **API keys** are encrypted with a key in the Android Keystore, and app backups are off.

Details and how to report a problem privately: **[SECURITY.md](SECURITY.md)**.

## Good to know

- Neko Cafe targets Android 9 (API 28) on purpose. Newer targets forbid running programs
  from the app's own folders, which is how a terminal works. This is why it is not on Google
  Play: install it from the [releases](https://github.com/0xAxelowETH/neko-cafe/releases).
- Packages are for 64-bit phones (aarch64 and x86_64).
- Android only lets an app see its own processes, so `ps` and `htop` show what you run in
  Neko Cafe. Android 8 and later also hide the system's CPU and load figures, so `htop`
  shows CPU use as 0 and the load average and uptime as unknown.
- AI agents use your own account and API key with their provider; their terms and costs apply.
  Claude Code runs at version 2.1.112, the last one that runs on Node.js (newer versions have
  no Android build). Codex CLI is not available on Android yet. Details are in the
  [usage guide](docs/USAGE.md#7-ai-agents).

## Contributing

Bug reports, package requests and pull requests are welcome. Please read
[CONTRIBUTING.md](CONTRIBUTING.md) and the [Code of Conduct](CODE_OF_CONDUCT.md). How the app,
the package menu and the tests are built is explained in the
[developer guide](docs/DEVELOPMENT.md).

## License

Neko Cafe is licensed under the [Apache License 2.0](LICENSE).

<p align="center"><sub>Made with ☕ and 🐱</sub></p>
