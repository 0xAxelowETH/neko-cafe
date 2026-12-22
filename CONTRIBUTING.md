# Contributing to Neko Cafe

Thanks for helping! Bug reports, package requests, fixes and docs are all welcome.

## Ground rules

- Everything in the repository is in **English**: texts in the app, code comments, docs.
- Keep the theme light: coffee-and-cat wording in playful spots (welcome text, `neko`),
  plain wording in menus and error messages.
- No third-party libraries in the app: it is plain Kotlin, the Android SDK and a little C.
- Never commit secrets (API keys, passwords, keystores, `keystore.properties`).

## Building

You need JDK 17 and the Android SDK (with NDK 28.2.13676358 and CMake 3.22.1).

```
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # unit tests (no device needed)
./gradlew lintDebug              # Android lint
```

The C exec shim has its own test: see `.github/workflows/build.yml` ("Test the exec shim (C)").

## Device tests

`tools/device-test/run.sh app-debug.apk` installs the app on a phone or emulator connected
with adb and runs `tools/device-test/device-tests.sh` inside the app. GitHub Actions runs them
on Android 10 and Android 15 emulators for every change to the app.

## Adding a package to the menu

Packages are built from source in `.github/workflows/packages.yml`:

1. Add a recipe in `tools/neko-repo/recipes/base/<name>.sh` (see `lib.sh` for the format and
   the other recipes for examples). Pin the source with its SHA-256.
2. Add the name to `ALL_RECIPES` in `tools/neko-repo/recipes/base/build.sh`.
3. Add a few checks to the base packages section of `tools/device-test/device-tests.sh`.
4. Open a pull request. The menu is built and published from `main`.

## Pull requests

- One topic per pull request; describe what changed and how you tested it.
- Run the unit tests and lint before pushing.
- Commit messages: a short summary line, then what and why.

By contributing you agree that your work is licensed under the [Apache License 2.0](LICENSE).
