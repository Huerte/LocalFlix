<h1 align="center">
  <img src="docs/images/icon.png" alt="" width="56" height="56" align="absmiddle">&nbsp;LocalFlix
</h1>

<p align="center"><b>Your own movies, on your TV. No internet, no subscription, no account.</b></p>

<p align="center">
  <a href="https://github.com/Huerte/LocalFlix/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/Huerte/LocalFlix?color=E50914"></a>
  <a href="https://github.com/Huerte/LocalFlix/actions/workflows/ci.yml"><img alt="Build" src="https://img.shields.io/github/actions/workflow/status/Huerte/LocalFlix/ci.yml?branch=main"></a>
  <a href="https://github.com/Huerte/LocalFlix/releases/latest#security--verification"><img alt="VirusTotal" src="https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/Huerte/LocalFlix/badges/virustotal.json"></a>
  <img alt="Platform" src="https://img.shields.io/badge/platform-Windows%20%7C%20Android%20%7C%20Android%20TV-blue">
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/github/license/Huerte/LocalFlix"></a>
</p>

<p align="center"><img src="docs/images/hero.png" alt="LocalFlix" width="860"></p>

<p align="center">
  <a href="https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-Windows.msi"><img alt="Download for Windows" src="docs/images/badge-windows.svg" width="210" height="56"></a>
  <a href="https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-Phone.apk"><img alt="Download for Android phone" src="docs/images/badge-phone.svg" width="210" height="56"></a>
  <a href="https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-TV.apk"><img alt="Download for Android TV" src="docs/images/badge-tv.svg" width="210" height="56"></a>
  <br/><br/>
  <a href="#how-to-install">How to install</a>
  &nbsp;·&nbsp;
  <a href="https://github.com/Huerte/LocalFlix/issues">Report a problem</a>
</p>

---

LocalFlix plays the movies you already have. One device (a Windows PC or an Android phone) keeps the files. Your TV, phones and tablets on the same Wi-Fi watch them from there. Nothing leaves your home network.

## Watch on the TV

A real TV app, made for the remote. Posters, continue watching, subtitles, audio tracks and a player that remembers where you stopped. Subtitles out of step are fixed from the remote: let the server sync them to the speech, or nudge them with up and down while you watch. If your TV cannot play a movie, LocalFlix changes it while you watch.

<p align="center"><img src="docs/images/tv-home.png" alt="LocalFlix TV app: Home screen" width="860"></p>
<p align="center">
  <img src="docs/images/tv-library.png" alt="LocalFlix TV app: Library" width="49%">
  <img src="docs/images/tv-details.png" alt="LocalFlix TV app: a movie's page" width="49%">
</p>

## Use a phone as the server

No PC needed. Install the phone app, pick your movies folder and tap the red Play button. The TV finds the phone by itself. If the TV cannot play a movie, the phone changes it so it can. There is nothing extra to install. Posters are matched automatically, and you can change any of them from the app.

## Posters that look right

Posters come from the movie file or a frame of it. If one is wrong, choose another: a match from the internet, a frame from the movie, a link or a file. Works from the TV, a browser or the phone app.

## Subtitles

Put an `.srt` or `.vtt` file next to the movie, upload one from any device, or search for one online. Size, colour and position can be changed while you watch.

Subtitles early or late? **Auto-sync to the speech** lets the server listen to the movie and fit them, or **Adjust timing** moves them by hand with up and down while the movie stays in view. See [Subtitles](docs/subtitles.md).

## How to install

You need two things: something that **keeps the movies** (a Windows PC or an Android phone), and the **TV app**.

### 1. The server

**On a Windows PC or laptop**

1. Download [LocalFlix-Windows.msi](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-Windows.msi) <a href="https://github.com/Huerte/LocalFlix/releases/latest#security--verification"><img alt="VirusTotal Windows MSI" src="https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/Huerte/LocalFlix/badges/virustotal-windows-msi.json" align="absmiddle"></a> and open it. Read the license, choose where to install, and click **Next** until it finishes. (Windows may say it does not know the publisher. Click **More info**, then **Run anyway**.)

   No installation wanted? Download [LocalFlix-Windows-Portable.zip](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-Windows-Portable.zip) <a href="https://github.com/Huerte/LocalFlix/releases/latest#security--verification"><img alt="VirusTotal Windows Portable" src="https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/Huerte/LocalFlix/badges/virustotal-windows-portable.json" align="absmiddle"></a>, unzip it and run `LocalFlix.exe`. The license is in `LICENSE.txt` inside.
2. Open LocalFlix from the Start menu. Pick your movies folder, then click the red Play button. (`ffmpeg` is built in, and LocalFlix stays quietly in your system tray while you watch.)

*(Prefer the `.exe` setup wrapper? Download [LocalFlix-Windows-Setup.exe](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-Windows-Setup.exe) <a href="https://github.com/Huerte/LocalFlix/releases/latest#security--verification"><img alt="VirusTotal Windows Setup" src="https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/Huerte/LocalFlix/badges/virustotal-windows-setup.json" align="absmiddle"></a>. Prefer the Python command-line server for Linux or macOS? Download [LocalFlix-Server.zip](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-Server.zip) <a href="https://github.com/Huerte/LocalFlix/releases/latest#security--verification"><img alt="VirusTotal Server" src="https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/Huerte/LocalFlix/badges/virustotal-server.json" align="absmiddle"></a> instead.)*

**On an Android phone**

1. Download [LocalFlix-Phone.apk](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-Phone.apk) <a href="https://github.com/Huerte/LocalFlix/releases/latest#security--verification"><img alt="VirusTotal Phone APK" src="https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/Huerte/LocalFlix/badges/virustotal-phone.json" align="absmiddle"></a> and open it. Allow installs from this source if asked.
2. Pick your movies folder, then tap the red Play button.

### 2. The TV app

1. Download [LocalFlix-TV.apk](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-TV.apk) <a href="https://github.com/Huerte/LocalFlix/releases/latest#security--verification"><img alt="VirusTotal TV APK" src="https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/Huerte/LocalFlix/badges/virustotal-tv.json" align="absmiddle"></a>.
2. Install it on your Android TV (steps in the [TV app guide](docs/tv-app.md)).
3. Open it. It finds the server on its own.

Every step in plain words, for people who have never done this: [Windows setup guide](docs/setup-guide.md) and [phone setup guide](docs/phone-server.md). Running from source, or a developer? Read [CONTRIBUTING.md](CONTRIBUTING.md).

Free code signing provided by [SignPath.io](https://signpath.io/), certificate by [SignPath Foundation](https://signpath.org/).

## How to use it

1. Start the server: click the red Play button in the Windows app, or tap it in the phone app.
2. Open LocalFlix on the TV. Pick a movie and press OK.
3. In the player: **Left / Right** to skip (hold to scrub), **OK** to pause, **Up** for subtitles, audio and picture size.
4. Add movies by copying files into the movies folder. Click **Rescan** (or press **F5**) in the Windows app, or open the phone app again, and they show up.

New to this? See [what the words mean](docs/setup-guide.md#words-used-in-these-guides).

More: [Windows setup](docs/setup-guide.md) · [library](docs/library.md) · [subtitles](docs/subtitles.md) · [phone server](docs/phone-server.md) · [start with the TV](docs/tv-autostart.md) · [hotspot](docs/hotspot.md) · [troubleshooting](docs/troubleshooting.md)

> [!IMPORTANT]
> LocalFlix is for files you own. It does not download or share movies, and it is only reachable from your own Wi-Fi. Do not expose it to the internet.

## Credits and support

Made by [Huerte](https://github.com/Huerte). If LocalFlix is useful to you, you can [buy me a coffee on Ko-fi](https://ko-fi.com/huerte).

Thanks to these services and projects:

- **Subtitles:** [OpenSubtitles.com](https://www.opensubtitles.com) and [SubSource.net](https://subsource.net)
- **Posters and movie details:** [TMDB](https://www.themoviedb.org) and IMDb search suggestions. This product uses the TMDB API but is not endorsed or certified by TMDB.
- **Video conversion:** [FFmpeg](https://ffmpeg.org)
- **Subtitle auto-sync:** the engine from [ZPlayer](https://github.com/Huerte/ZPlayer), with [earshot](https://crates.io/crates/earshot) speech detection

Every library used, with its licence, is listed in [NOTICE.md](NOTICE.md).

## License

[GNU General Public License v3.0](LICENSE)

---

© 2026 Huerte
