# Contributing

Thanks for helping with LocalFlix. Bug reports, ideas, docs fixes and code are all welcome.

## Reporting a bug

Open an issue and include which server you use (Windows app, phone app or Python server) and its version, the device you watch on (browser, phone or TV app), and the steps that trigger it. The startup banner and any error text help a lot.

Security problems go through [SECURITY.md](SECURITY.md), not a public issue.

## Project layout

```
core/            shared Kotlin server: HTTP API, library, posters, subtitles, TV discovery
apps/windows/    Windows app (Compose Desktop)          Gradle module :windows
apps/phone/      Android phone-as-server app            Gradle module :phone
apps/tv/         Android TV app (the remote-friendly client)   Gradle module :tv
web/             the web player every server serves (HTML, CSS, JS)
native/          Rust subtitle auto-sync (zsync), from ZPlayer
python-server/   Python command-line server for Linux and macOS (a second copy of the server: port changes by hand)
testdata/        title and subtitle examples that every parser must pass
docs/            guides for people who use LocalFlix
```

All the Kotlin parts are one Gradle build: open the **repo root** in Android Studio or IntelliJ IDEA.

## Rust for the subtitle sync

Building the Windows or phone app also builds `native/`, so install [Rust](https://rustup.rs) first. For the phone app, add the Android targets and have the Android NDK installed:

```powershell
rustup target add aarch64-linux-android armv7-linux-androideabi
```

The Python server uses the same program. Build it with `cargo build --release` in `native`.

## Running from source

Windows app:

```powershell
.\gradlew.bat :windows:run
```

Tests for the shared server, the phone app and the Windows app:

```powershell
.\gradlew.bat :core:test :phone:testDebugUnitTest :windows:test
```

Android apps (the APKs land in `apps\phone\build\outputs\apk\debug\` and `apps\tv\build\outputs\apk\debug\`):

```powershell
.\gradlew.bat :phone:assembleDebug :tv:assembleDebug
```

Python server:

```powershell
cd python-server
py -m pip install -r requirements.txt
py localflix.py --movies "D:\Films" --no-browser
py -m pytest tests
```

Changes in `web/` show after a browser refresh with the Python server. The Kotlin apps copy `web/` in when they are built, so rebuild them to see the change there.

## ffmpeg in the phone app

The phone app carries ffmpeg as a guard, used only when the TV cannot play a file. It is not built on your PC: [ffmpeg-android.yml](.github/workflows/ffmpeg-android.yml) builds it on GitHub from the official, signature-checked ffmpeg.org source (plus x264) and stores it as the pre-release `ffmpeg-android-<version>`. The phone build downloads it once into `.cache/` and checks it against `ffmpegAndroidSha256` in `gradle.properties`. To update ffmpeg: run that workflow with the new version, then set `ffmpegAndroidVersion` and `ffmpegAndroidSha256` to what it prints.

## Making a release (for me)

People download the files from the [latest release](https://github.com/Huerte/LocalFlix/releases/latest), not from the repo ZIP. The [release workflow](.github/workflows/release.yml) builds and attaches all five: `LocalFlix-Windows-Setup.exe`, `LocalFlix-Windows.msi`, `LocalFlix-Phone.apk`, `LocalFlix-TV.apk` and `LocalFlix-Server.zip`.

1. Change the version in two places: `localflixVersion` in `gradle.properties` (all Kotlin apps) and `VERSION` in `python-server/lf/core.py` (the workflow checks that it matches the tag). Raise `versionCode` by one in `apps/tv/build.gradle` and `apps/phone/build.gradle`. Move the notes in [CHANGELOG.md](CHANGELOG.md) from **Unreleased** to the new version.
2. Commit, then push a tag: `git tag v2.3.0` and `git push origin v2.3.0`.
3. Watch the run in the [Actions tab](https://github.com/Huerte/LocalFlix/actions). When it is green, the release has all five files.

**Signing (once).** To make the APKs update in place from one release to the next, add four repository secrets: `LOCALFLIX_KEYSTORE_BASE64` (your `.jks` file, base64), `LOCALFLIX_KEYSTORE_PASSWORD`, `LOCALFLIX_KEY_ALIAS` and `LOCALFLIX_KEY_PASSWORD`. Keep that keystore safe: if it is lost, people must uninstall before they can install the next version. Without the secrets the workflow still works, but each APK gets a throwaway key.

If you send a pull request, you do not need to do any of this. I make the releases.

## Pull requests

1. Fork the repo and create a branch.
2. Keep the change small and focused on one thing.
3. Test it. For TV app changes, go through the checklist in [docs/tv-app.md](docs/tv-app.md).
4. Open a pull request that says what changed and why.

Guidelines:

- Server features go in `core/` first, so the Windows and phone apps get them together. `core/` must not import anything from Android or Windows.
- A parser change needs a case in `testdata/`. The Kotlin and Python tests both read it.
- Python 3.10 or newer, and no new required dependency without a good reason. Optional packages must fail quietly when missing.
- Match the style of the file you edit.
- Update the docs when behaviour changes, and add a line to [CHANGELOG.md](CHANGELOG.md).
- In docs, write for readers who are **not technical** and whose first language is **not English**. Use short sentences and simple words. Use as few technical words as you can, and explain each one the first time. Give every step as a numbered action, say what the reader should see, and say what to do if it does not work.

## License

By contributing you agree that your work is released under the [GNU General Public License v3.0](LICENSE), the same as the rest of the project.
