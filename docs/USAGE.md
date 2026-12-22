# Using Neko Cafe

A practical guide to the terminal: sessions, the keyboard, installing software and
running everyday command-line tools.

> DYOR (Do Your Own Research): check what you install and what a script does before you
> run it.

## 1. First steps

Open the app and you get a shell (Android's `sh`, or `bash` once you install it) in your
home folder.

| Action                         | How                                                    |
|--------------------------------|--------------------------------------------------------|
| Show the keyboard              | Tap the screen                                         |
| Zoom the text                  | Pinch                                                  |
| Scroll back                    | Swipe up and down                                      |
| Select text                    | Long-press, drag the handles, then **Copy**            |
| Paste                          | Long-press, then **Paste**                             |
| New session                    | Tap **+** in the tab bar                               |
| Switch session                 | Tap its tab                                            |
| Rename or close a session      | Long-press its tab                                     |
| Open a link in the output      | Tap it, then **Open** or **Copy**                      |
| Menu (Packages, AI agents, …)  | Tap **☰** in the tab bar, or long-press the terminal   |

The extra keys rows above the keyboard have **ESC**, **TAB**, **CTRL**, **ALT**, the arrows,
**HOME**/**END**, **PGUP**/**PGDN**, `/` and `-`. Tap **CTRL** and then a letter for a control key: CTRL then `c` stops the
running program, CTRL then `d` ends input (and closes the shell at an empty prompt).

The first time you open the app, a welcome card offers to install Python and git, link
your phone's storage, or add an AI agent.

### The app's screens

The **☰** menu opens these screens:

| Screen                  | What you can do there                                                          |
|-------------------------|--------------------------------------------------------------------------------|
| **Packages**            | Search the menu, install, update or remove with one tap                         |
| **AI agents**           | Install an agent, save its key, get a key, start it, add your own from npm     |
| **Scripts & shortcuts** | Run scripts from `~/.shortcuts`, or pin them to the home screen                |
| **Settings**            | Theme, font, bell, keep the screen on, extra keys, backup and restore          |
| **About**               | Version, links, report a problem, privacy, licenses, the signing certificate  |

Installing and starting from these screens happens in a new session, so you see every
command that runs.

### Settings

| Setting             | Choices                                                                       |
|---------------------|-------------------------------------------------------------------------------|
| Theme               | Espresso (dark coffee), Latte (light), Midnight (high contrast)               |
| Font                | JetBrains Mono (included) or the system's monospace font                      |
| Text size           | Pinch to zoom; reset it here                                                  |
| Keep the screen on  | While the terminal is open                                                    |
| Bell                | Vibrate, beep or nothing when a program rings the bell                        |
| Extra keys          | Show or hide them, and choose your own keys (below)                           |
| Backup              | Save `~` and your package list to a file; restore it (also on a new phone)    |

**Your own extra keys.** One row per line (up to 3 rows of 12 keys), keys separated by
spaces. Special names: `ESC TAB CTRL ALT HOME END PGUP PGDN DEL INS BKSP ENTER SPACE PASTE
F1`…`F12 ↑ ↓ ← →`. Anything else is typed as text, for example:

```text
ESC | ~ / - HOME ↑ END PGUP
TAB CTRL ALT { } ← ↓ → PGDN
```

**Backup and restore.** Settings → Backup asks where to save a `.tar.gz` file (Google
Drive, Downloads, …). It holds your home folder (without caches) and the names of your
installed packages; saved API keys are never included. Restoring puts the files back in
`~` and offers to install the same packages again.

### Keyboard shortcuts (hardware keyboard)

| Keys                        | Does                         |
|-----------------------------|------------------------------|
| Ctrl+Shift+T                | New session                  |
| Ctrl+Shift+W                | Close the session            |
| Ctrl+Shift+V / C            | Paste / copy all text        |
| Ctrl+Shift+← / → (or Tab)   | Previous / next session      |
| Ctrl+Shift+= / -            | Bigger / smaller text        |
| Ctrl+Shift+M                | The menu                     |

Neko Cafe also works on tablets, foldables and in split screen; the terminal resizes as
the window does.

## 2. Installing software with `pkg`

Software comes from the Neko Cafe menu, published at
`https://0xaxeloweth.github.io/neko-cafe` (already set up on first start). `pkg` is the
everyday command; `neko` is the same package manager with cafe-themed names, and `apt`
accepts the common apt commands. All three install from the same menu.

### 2.1 Your first install (step by step)

```sh
pkg update                 # 1. fetch the latest menu (always do this first)
pkg search node            # 2. find what you need
pkg show nodejs            # 3. read about it: version, size, dependencies
pkg install nodejs         # 4. install it (dependencies come along)
node --version             # 5. use it
```

What you see while installing:

```
Order: nodejs
==> Brewing nodejs 26.15.1
  [##########----------]  52%  24.1 MB / 46.3 MB
=^.^= Enjoy!
```

Every download is checked against the SHA-256 checksum on the menu before anything is
installed, so a broken or altered download is refused.

### 2.2 Keeping things up to date

```sh
pkg upgrade                # fetch the menu, then update every installed package
```

Run it now and then (once a week is plenty). `pkg update` alone only fetches the menu and
tells you what can be updated; `pkg upgrade` also installs the updates. Programs keep working
while they are being upgraded.

### 2.3 Finding packages

```sh
pkg list-all               # everything on the menu
pkg search json            # search names and descriptions
pkg list-installed         # what you have installed
pkg show <name>            # details of one package
pkg files <name>           # every file an installed package put in $PREFIX
```

In the menu, `[installed]` marks what you have, `[update: 1.0 -> 1.1]` an available update,
and `[not for aarch64]` a package that has no build for your phone's CPU.

### 2.4 Removing and repairing

```sh
pkg uninstall <name>       # remove a package and all of its files
pkg reinstall <name>       # install again, e.g. after deleting one of its files by mistake
pkg clean                  # delete leftover downloads from interrupted installs
```

Removing a package that another installed package needs is refused; the message names the
packages that need it. `neko remove --force <name>` removes it anyway.

### 2.5 Installing several packages at once

```sh
pkg install nodejs hello-neko
pkg install -y nodejs      # -y is accepted (pkg never stops to ask)
pkg update && pkg upgrade  # chain commands with &&
```

### 2.6 Command reference

| `pkg` command          | Short    | `neko` equivalent        | `apt` equivalent         |
|------------------------|----------|--------------------------|--------------------------|
| `pkg update`           | `refresh` | `neko refresh`          | `apt update`             |
| `pkg upgrade`          | `up`, `full-upgrade` | `neko refresh && neko upgrade` | `apt upgrade` |
| `pkg install <pkg>`    | `i`, `add` | `neko order <pkg>`     | `apt install <pkg>`      |
| `pkg reinstall <pkg>`  |          | `neko order --reinstall <pkg>` | `apt reinstall <pkg>` |
| `pkg uninstall <pkg>`  | `rm`, `remove`, `purge` | `neko remove <pkg>` | `apt remove <pkg>` |
| `pkg search <term>`    | `s`      | `neko menu <term>`       | `apt search <term>`      |
| `pkg list-all`         | `la`     | `neko menu`              | `apt list`               |
| `pkg list-installed`   | `li`, `list` | `neko list`          | `apt list --installed`   |
| `pkg show <pkg>`       | `info`   | `neko info <pkg>`        | `apt show <pkg>`         |
| `pkg files <pkg>`      | `list-files` | `neko files <pkg>`   |                          |
| `pkg clean`            | `autoclean` | `neko clean`          | `apt clean`              |
| `pkg source [url]`     |          | `neko source [url]`      |                          |
| `pkg help`             |          | `neko help`              | `apt help`               |

Options: `-y` / `--yes` are accepted (pkg never asks anyway); `pkg uninstall --force <pkg>`
removes a package even if another one needs it; `pkg reinstall` repairs a damaged install.

`neko about` shows the app version, folders, package source, Android version and CPU type.
The phone and AI agent commands of `neko` are in sections 6 and 7.

### 2.7 Where packages go

Packages install into `$PREFIX` (`/data/data/com.nekocafe.terminal/files/usr`): programs in
`$PREFIX/bin` (already on your `PATH`), libraries in `$PREFIX/lib`, data in `$PREFIX/share`.
No root is needed, and uninstalling the app removes everything. The package manager keeps
its records in `$PREFIX/var/lib/neko` and the menu address in `$PREFIX/etc/neko/sources`.

### 2.8 Using another menu

Anyone can publish a menu (see the README, *Publishing a menu*). To use one:

```sh
pkg source https://example.com/my-menu   # set it
pkg update                               # fetch it
pkg source https://0xaxeloweth.github.io/neko-cafe   # back to the official menu
```

Use `https://` addresses only: over plain `http://` a menu and its checksums could be
changed on the way (`pkg` warns you).

### 2.9 What is on the menu

| Package           | What you get                                              |
|-------------------|-----------------------------------------------------------|
| `nodejs`          | Node.js (LTS) with `npm` and `npx`                        |
| `nodejs-lts`      | Same as `nodejs` (for guides that use this name)          |
| `python`          | Python 3 with `pip`                                       |
| `bash`            | GNU bash; new sessions start it once it is installed      |
| `git`             | Version control (`git clone`, `commit`, `push`, ...)      |
| `curl`            | Downloads and uploads with URLs                           |
| `openssh`         | `ssh`, `scp`, `sftp`, `ssh-keygen`, `ssh-agent`           |
| `nano`            | Text editor                                               |
| `less`            | Pager for long text                                       |
| `ripgrep`         | `rg`, very fast text search                               |
| `openssl`         | The `openssl` command                                     |
| `sqlite`          | The `sqlite3` database command                            |
| `xz`, `bzip2`     | Compression tools                                         |
| `ncurses`         | Terminal database plus `clear`, `reset`, `tput`           |
| `vim`             | Vim text editor (`vi` too)                                |
| `tmux`            | Windows, panes and sessions that survive closing the tab  |
| `htop`            | Interactive process viewer                                |
| `jq`              | JSON processor                                            |
| `fd`              | Fast, friendly file finder                                |
| `wget`            | Downloads files from the web                              |
| `make`            | GNU make                                                  |
| `libarchive`      | `unzip`, `bsdtar` (also makes zip and 7z), `bsdcpio`      |
| `zip`             | Makes `.zip` archives (`zip -r site.zip site/`)           |
| `zstd`            | Fast `.zst` compression (`zstd`, `unzstd`, `zstdcat`)     |
| `tree`            | Shows folders as a tree                                   |
| `rsync`           | Copies and syncs folders, locally or over ssh             |
| `file`            | Tells what a file is (text, image, program, archive)      |
| `lua`             | Lua 5.4 scripting language (`lua`, `luac`)                |
| `ca-certificates` | Trusted certificates for HTTPS (installed automatically)  |
| `hello-neko`      | A small sample package                                    |

New packages are added over time: run `pkg update` and `pkg list-all` to see the current
menu. Android's built-in commands are always available too: `ls`, `cp`, `mv`, `rm`, `cat`,
`grep`, `sed`, `find`, `tar`, `ps`, `top`, `ping` and many more (run `ls /system/bin`).

## 3. Node.js and npm

```sh
pkg install nodejs
node --version
npm --version
```

Install command-line tools from npm globally; they go to `$PREFIX/bin`, which is already on
your `PATH`:

```sh
npm install -g <tool>
<tool> --help
```

Project work happens in your home folder:

```sh
mkdir -p ~/myapp && cd ~/myapp
npm init -y
npm install <library>
node index.js
```

Notes:

- Packages with native addons must be compiled on the device, which needs a compiler that
  is not on the menu yet **(planned)**. Pure JavaScript packages work.
- Keep secrets (API keys, tokens) out of shared files. Put them in a file only you can read,
  for example `~/.secrets` with `chmod 600 ~/.secrets`, and load it with `. ~/.secrets`.

## 4. How Linux programs run on Android

Android has no `/bin` or `/usr/bin`. Neko Cafe makes the usual paths work anyway: when a
program or script asks for `/usr/bin/env`, `/bin/sh`, `/usr/bin/node` and so on, the app's
exec helper (`libnekoexec.so`, loaded through `LD_PRELOAD`) runs the matching program from
`$PREFIX/bin` or `/system/bin`. That is why scripts starting with `#!/usr/bin/env node` run
without changes.

This works for scripts and for programs started by other programs (npm, node, git hooks, ...).
When you type a command yourself, use its name (`env`, `node`) rather than a Linux path such
as `/usr/bin/env`: the shell checks a typed path before running it and will say
"inaccessible or not found".

If a program you built yourself still cannot be found, start it with its full path or put
it in `$PREFIX/bin`.

## 5. Files and folders

| Path               | Variable   | Use                                              |
|--------------------|------------|--------------------------------------------------|
| `~`                | `$HOME`    | Your files                                       |
| `~/.mkshrc`        |            | Shell settings (aliases, prompt); edit freely    |
| `$PREFIX/bin`      |            | Installed and your own programs (on `PATH`)      |
| `$PREFIX/etc/neko` |            | Package manager settings and records             |
| `$PREFIX/tmp`      | `$TMPDIR`  | Temporary files                                  |

To run your own script:

```sh
cat > $PREFIX/bin/hello <<'EOF'
#!/system/bin/sh
echo "Hello from the cafe"
EOF
chmod +x $PREFIX/bin/hello
hello
```

### Shared storage (Downloads, photos, ...)

```sh
neko setup-storage
```

Allow access when Android asks. On Android 11 and newer a settings screen opens: turn on
**Allow access to manage all files** for Neko Cafe and come back. Then `~/storage` has links
to the shared folders:

| Link                  | Folder                    |
|-----------------------|---------------------------|
| `~/storage/shared`    | The whole shared storage  |
| `~/storage/downloads` | Download                  |
| `~/storage/dcim`      | Camera photos             |
| `~/storage/pictures`, `music`, `movies`, `documents` | The matching folders |

```sh
cp ~/storage/downloads/data.csv ~
cp report.pdf ~/storage/documents/
```

Programs you run can then read and change those files, so only run software you trust.

## 6. Working with your phone

These commands ask the app to do things only an app can do:

| Command                         | What it does                                                 |
|---------------------------------|--------------------------------------------------------------|
| `neko open <file>`              | Opens a file in the app Android picks (PDF viewer, gallery…) |
| `neko open <url>`               | Opens a link in the browser (`mailto:`, `tel:` work too)     |
| `neko open --chooser <file>`    | Lets you choose the app                                      |
| `neko share <file>`             | Shares a file (send it by chat, mail, …)                     |
| `neko share --text "hello"`     | Shares text                                                  |
| `neko copy [text]`              | Copies text, or what is piped in: `cat notes.txt \| neko copy` |
| `neko paste`                    | Prints the clipboard: `neko paste > notes.txt`               |
| `neko wake-lock`                | Keeps running with the screen off; `neko wake-unlock` stops  |
| `neko battery`                  | Asks Android not to stop Neko Cafe in the background         |
| `neko notify [-t title] <text>` | Shows a notification: `make; neko notify "Build done"`       |

Files you open or share are given to the other app read-only, one at a time.

**From other apps.** Choose **Share → Neko Cafe** in any app to save the file (or text)
in `~/downloads`. Nothing is run; you decide what to do with it.

**Scripts on the home screen.** Put scripts in `~/.shortcuts` and run them with one tap
from **☰ → Scripts & shortcuts**, from a pinned home-screen shortcut, or from the
**Neko Cafe scripts** widget (long-press the home screen → Widgets):

```sh
mkdir -p ~/.shortcuts
cat > ~/.shortcuts/sync-notes <<'EOF2'
#!/system/bin/sh
cd ~/notes && git pull && git push
neko notify "Notes synced"
EOF2
chmod +x ~/.shortcuts/sync-notes
```

**Long jobs.** Android may pause apps in the background. For a long build or download, run
`neko wake-lock` (or tap **Stay awake** in the notification) and, if the job still stops,
`neko battery` once. Release the wake lock when you are done: it uses battery.

## 7. AI agents

Neko Cafe can install AI coding agents that run in the terminal. They use **your own API
key** with their provider, so their terms and prices apply; nothing is shared with
Neko Cafe.

```sh
neko agent                    # the agents you can add, and which are installed
neko agent add gemini         # installs the agent (and Node.js first, if needed)
neko agent key gemini         # paste your API key; it is not shown on screen
```

Then open a **new session** (tap **+**) and start the agent, for example `gemini`.

| Name     | Agent                       | Key variable        | Where to get a key        |
|----------|-----------------------------|---------------------|---------------------------|
| `gemini` | Gemini CLI by Google        | `GEMINI_API_KEY`    | Google AI Studio          |
| `claude` | Claude Code by Anthropic    | `ANTHROPIC_API_KEY` | Anthropic Console         |

The **AI agents** screen (☰ menu) does the same with buttons, including **Get a key**,
which opens the provider's key page.

What to know about each agent on Android:

- **Gemini CLI** installs the latest version from npm.
- **Claude Code** is installed at **version 2.1.112**: newer versions are native programs
  built only for Linux, macOS and Windows, and Anthropic publishes no Android build. 2.1.112
  is the last version that runs on Node.js. Its self-updater is turned off
  (`DISABLE_AUTOUPDATER=1`) so it is not replaced by a version that cannot run, and it uses
  `ripgrep` from the menu (installed with it).
- **Codex CLI** is **not available yet**. OpenAI publishes it only as a native program for
  Linux (musl), which cannot look up host names on Android (it needs `/etc/resolv.conf`,
  which Android does not have), and building it for Android needs changes to many of its
  parts. `neko agent add codex` explains this instead of installing something that
  cannot work.

After installing, `neko agent add` runs the agent once (`--version`), so "Ready" means it
really starts on your phone; if not, it prints the error to report.

Any other agent published on npm works the same way: `neko agent add <npm-package>`, then
`neko agent key <VARIABLE_NAME>` for the variable it reads.

More:

```sh
neko agent key                # the names of the saved keys (never the keys themselves)
neko agent key gemini --delete
neko agent remove gemini
```

How keys are kept: they are encrypted with a key held by the Android Keystore (in the
phone's secure hardware where it has one) and given to new sessions as environment
variables. Anyone who can run commands in your sessions can read them (`env`), so do not
share screenshots of `env`, and delete keys you no longer use.

## 8. Shell tips

```sh
alias gs='git status'    # add aliases to ~/.mkshrc to keep them (ll and la exist)
export EDITOR=vi         # some programs use this
history                  # previous commands (arrow up/down also works)
cmd > out.txt 2>&1       # save output and errors to a file
cmd &                    # run in the background; `jobs`, `fg`, `kill %1`
```

Once `bash` is installed (`$PREFIX/bin/bash`), new sessions start it automatically.

## 9. Troubleshooting

| Problem                                   | Try                                                      |
|-------------------------------------------|----------------------------------------------------------|
| "No menu source is set yet"               | `pkg source https://0xaxeloweth.github.io/neko-cafe`     |
| `pkg install` says a package is not found | `pkg update` first                                       |
| Download fails                            | `pkg` already tries 3 times; check the connection, retry |
| `Permission denied` running a file        | `chmod +x <file>`                                        |
| `not executable: 64-bit ELF file`         | The program was built for another CPU type               |
| A program hangs                           | CTRL then `c`; or close the session from its tab         |
| The screen looks garbled                  | Run `reset`                                              |
| "Cannot reach the Neko Cafe app"          | Open the app; `neko open`/`copy`/... need it running     |
| "The menu's signature is not valid"       | Try again later; if it persists, report it (Security)    |
| An agent says its key is missing          | `neko agent key <name>`, then open a new session         |
| `~/storage` is empty or "Permission denied" | Run `neko setup-storage` again and allow access        |
| `htop` shows CPU 0% and load "nan"        | Normal on Android 8+: apps may not read the CPU figures  |

To start over completely, clear the app's storage in Android settings (this deletes your
home folder and every installed package).
