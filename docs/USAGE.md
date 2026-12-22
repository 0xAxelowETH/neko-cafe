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

## 2. Installing software

Software comes from the Neko Cafe menu, published at
`https://0xaxeloweth.github.io/neko-cafe`. Both `pkg` and `neko` work; use whichever you
prefer.

```sh
pkg update              # fetch the latest menu (do this first)
pkg search node         # find packages
pkg install nodejs      # install a package and what it needs
pkg list-installed      # what is installed
pkg show nodejs         # details of a package
pkg upgrade             # update everything
pkg uninstall nodejs    # remove a package
```

| `pkg`                 | `neko` (cafe words)       |
|-----------------------|---------------------------|
| `pkg update`          | `neko refresh`            |
| `pkg install <name>`  | `neko order <name>`       |
| `pkg uninstall <name>`| `neko remove <name>`      |
| `pkg search <term>`   | `neko menu <term>`        |
| `pkg list-installed`  | `neko list`               |
| `pkg show <name>`     | `neko info <name>`        |
| `pkg upgrade`         | `neko refresh && neko upgrade` |
| `pkg source <url>`    | `neko source <url>`       |

Packages install into `$PREFIX` (`/data/data/com.nekocafe.terminal/files/usr`). No root is
needed, and uninstalling the app removes everything.

### What is on the menu

| Package      | What you get                                     |
|--------------|--------------------------------------------------|
| `nodejs`     | Node.js (LTS) with `npm` and `npx`               |
| `nodejs-lts` | Same as `nodejs` (for guides that use this name) |
| `hello-neko` | A small sample package                           |

More basic tools (bash, coreutils, curl, git, nano, less, ...) are being added **(planned)**.
Until then, Android's built-in commands are available: `ls`, `cp`, `mv`, `rm`, `cat`,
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
