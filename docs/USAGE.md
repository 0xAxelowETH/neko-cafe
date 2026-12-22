# Using Neko Cafe

A practical guide to the terminal: sessions, the keyboard, installing software and
running everyday command-line tools.

> Neko Cafe is young. Sections marked **(planned)** describe features that are not in the
> app yet; they are listed so you know what to expect.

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
| Close a session                | Long-press its tab, or type `exit`                     |

The extra keys rows above the keyboard have **ESC**, **TAB**, **CTRL**, **ALT**, the arrows,
**HOME**/**END**, **PGUP**/**PGDN**, `/` and `-`. Tap **CTRL** and then a letter for a control key: CTRL then `c` stops the
running program, CTRL then `d` ends input (and closes the shell at an empty prompt).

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
| `pkg update`           |          | `neko refresh`           | `apt update`             |
| `pkg upgrade`          | `up`     | `neko refresh && neko upgrade` | `apt upgrade`      |
| `pkg install <pkg>`    | `i`, `add` | `neko order <pkg>`     | `apt install <pkg>`      |
| `pkg reinstall <pkg>`  |          | `neko order --reinstall <pkg>` | `apt reinstall <pkg>` |
| `pkg uninstall <pkg>`  | `rm`, `remove` | `neko remove <pkg>` | `apt remove <pkg>`       |
| `pkg search <term>`    | `s`      | `neko menu <term>`       | `apt search <term>`      |
| `pkg list-all`         | `la`     | `neko menu`              | `apt list`               |
| `pkg list-installed`   | `li`     | `neko list`              | `apt list --installed`   |
| `pkg show <pkg>`       | `info`   | `neko info <pkg>`        | `apt show <pkg>`         |
| `pkg files <pkg>`      |          | `neko files <pkg>`       |                          |
| `pkg clean`            | `autoclean` | `neko clean`          | `apt clean`              |
| `pkg source [url]`     |          | `neko source [url]`      |                          |
| `pkg help`             |          | `neko help`              | `apt help`               |

`neko about` shows the app version, folders, package source, Android version and CPU type.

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

Access to the phone's shared storage (`/sdcard`, Downloads, ...) is **(planned)**.

## 6. Shell tips

```sh
alias gs='git status'    # add aliases to ~/.mkshrc to keep them (ll and la exist)
export EDITOR=vi         # some programs use this
history                  # previous commands (arrow up/down also works)
cmd > out.txt 2>&1       # save output and errors to a file
cmd &                    # run in the background; `jobs`, `fg`, `kill %1`
```

Once `bash` is installed (`$PREFIX/bin/bash`), new sessions start it automatically.

## 7. Troubleshooting

| Problem                                   | Try                                                      |
|-------------------------------------------|----------------------------------------------------------|
| "No menu source is set yet"               | `pkg source https://0xaxeloweth.github.io/neko-cafe`     |
| `pkg install` says a package is not found | `pkg update` first                                       |
| Download fails                            | Check the internet connection; try again                 |
| `Permission denied` running a file        | `chmod +x <file>`                                        |
| `not executable: 64-bit ELF file`         | The program was built for another CPU type               |
| A program hangs                           | CTRL then `c`; or close the session from its tab         |
| The screen looks garbled                  | Run `reset`                                              |

To start over completely, clear the app's storage in Android settings (this deletes your
home folder and every installed package).
