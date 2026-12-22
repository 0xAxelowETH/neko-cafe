# Security

## Reporting a problem

Please report security problems **privately**, through
[GitHub's private vulnerability reporting](https://github.com/0xAxelowETH/neko-cafe/security/advisories/new),
not in a public issue. Include what you found, how to reproduce it, and the output of
`neko about`. You can expect a first answer within a week.

Only the latest release is supported with fixes.

## How Neko Cafe protects you

| Area | Protection |
|---|---|
| App updates | Releases are signed with the Neko Cafe release key. Certificate SHA-256: `1b:b5:34:a7:71:cb:bf:92:79:7c:37:89:9c:01:db:99:1e:a8:eb:3c:3b:e7:ee:17:c9:22:7b:cf:69:3f:cd:59`. Android refuses an update signed with any other key. |
| Package menu | The official menu (`index.json`) is signed (ECDSA P-256 / SHA-256). The app checks the signature against the public key built into it and refuses a menu that is unsigned or changed, or older than the one it already has (so an old menu cannot be served again to keep you on versions with known problems). Menus and signatures over a size limit are refused. Public key: [`tools/neko-repo/menu-signing.pub.pem`](tools/neko-repo/menu-signing.pub.pem). |
| Packages | Every package on the menu is listed with its SHA-256; a download that does not match, or grows past the listed size, is refused. Archives are checked before extraction: no absolute paths, no `..`, no links that point outside `$PREFIX`. |
| Package sources | Source archives are pinned by SHA-256 in the build recipes; Rust packages are built with `--locked`. Packages are built from source by GitHub Actions, in public. |
| App ↔ shell bridge | `neko open`, `neko copy`, ... talk to the app through a local socket. The app only answers processes running as its own Android user, and `neko` checks that the app is the one answering, so another app can neither ask it for anything nor pose as it. |
| Shared files | `neko open` / `neko share` give another app read-only access to that one file, through a content provider that is not exported. The folder with the agent keys is never shared. |
| AI agent keys | Keys saved with `neko agent key` are encrypted with AES-GCM under a key kept in the Android Keystore (secure hardware where the phone has it), so the stored files are useless off the phone. Sessions get them as environment variables, which programs you run in Neko Cafe can read. |
| Backups | Android backups are turned off for the app (`allowBackup="false"`). |
| Receiving shares | "Share → Neko Cafe" saves into `~/downloads` only and runs nothing. It accepts links from other apps only (never to Neko Cafe's own files), cleans file names (no folders, hidden names or text-direction tricks) and stops at 4 GB or when storage runs low. |
| Screens | The app's screens ignore taps while another app draws over them (tapjacking). The API key dialog is hidden from screenshots, screen recordings and the recent-apps preview, and a pasted key is taken off the clipboard once saved. Other apps cannot slip their screens into Neko Cafe's task. |
| Terminal | Pasting several lines asks first. Programs cannot make the terminal type text back to them (no title or clipboard reports), and window titles are cleaned of control and text-direction characters. Links open only after you confirm. |
| Repository and CI | Every push is checked for committed keys and passwords; the release and menu keys exist on the build machine only during signing; workflows run with read-only tokens by default and do not keep the token in the checkout. |

## Things to know

- Programs you install run with the app's permissions: internet, and shared storage once you
  allow it with `neko setup-storage`. Only install software you trust.
- `neko source <url>` can point the package manager at another menu. Menus other than the
  official one are not signature-checked; a plain `http://` source is warned about.
- Sharing the output of `env` shows your agent keys. Never paste keys into issues.
- AI agents send what you give them to their provider (Google, Anthropic or OpenAI) and use
  your own account and API key; their terms and costs apply.
