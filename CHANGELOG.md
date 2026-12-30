# Changelog

Notable changes to LocalFlix. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased]

## [3.0.0] - 2026-12-29

### Added
- **Auto-sync to the speech** in the TV and web subtitle menus, using the engine from ZPlayer. The server listens to the movie and saves a fitted copy of the subtitle, also when scenes were cut. Works with the Windows app, the phone app and the Python server.
- **Adjust timing** in the subtitle menu: up and down arrows beside the running movie, in the TV app and the web player.
- **Find posters for all movies** button in the Posters screen of the Windows and phone apps. It uses the closest online match; posters you chose yourself are kept unless you ask to replace them
- Credits for every third-party service and library: `NOTICE.md`, the README and the About sections
- Online subtitle search and download in the web page, the same as in the TV app: **Search online** in the player and **Get CC** on a movie's page. Works with the Windows app, the phone app and the Python server (the Python server needs your own keys, or `OPENSUBTITLES_KEY` / `SUBSOURCE_KEY`)
- Windows portable build (`LocalFlix-Windows-Portable.zip`): unzip and run `LocalFlix.exe`, no installation. Includes the license
- TV app: animated skeleton loading on every card and on the opening screen
- Web player: Library page with a single Filters panel

### Changed
- TV app: **Picture** ratio modes expanded to **Fit**, **Zoom** (crops baked-in 21:9 black bars on 16:9 frames), **Cinema** (116%), **Stretch**, and **4:3**, applied directly to the video surface so every mode visibly resizes the picture.
- The delay is no longer in **Appearance and timing** (now **Appearance**) or on the web player's **Subtitle sync** screen; both are replaced by **Adjust timing**.
- TV app redesigned: home, library, details and player screens. Solid white marks only the item the remote is on
- Web, Windows and phone screens aligned and centred, without focus underlines or side bars
- Smoother browsing on low-end TVs

### Fixed
- TV & web players: subtitles now render in front of the video frame and bottom controls so lower lines are never clipped or hidden in `Fit` mode or non-fullscreen windows.
- TV app: embedded MKV subtitles (SRT, ASS/SSA, PGS, VobSub) stream directly from the container at zero delay and auto-enable when available unless turned off.
- TV app: faster server reconnect when switching between phone and PC servers. It now checks every few seconds instead of every 40 seconds, starts searching after two missed pings, and the refresh button searches for another server when the current one stops answering.
- TV app: **Start Over** begins at 0:00 again instead of continuing from the saved position.
- TV app: the remote can reach every row of a long player menu, and focused icons stay visible.
- Poster and subtitle search ignore tags such as "Tagalog" or "Dubbed" at the end of a movie name
- Web player: Enter on a button opens its menu, arrow keys seek 10 seconds, subtitles return after turning them off and on, buttons fit on phone screens
- Phone app: posters appear by themselves when they are ready

## [2.3.0] - 2026-12-19

### Added
- **Windows app** (`LocalFlix-Windows-Setup.exe`, also as `LocalFlix-Windows.msi`): a standard installer showing the license and included software notices, letting you choose the install folder, and adding Start menu and desktop shortcuts. Runs the server in a native window with no Python or terminal required: pick a folder, click the red Play button. Includes a system tray icon, sleep prevention while sharing, one-click Windows Firewall setup, launch with Windows, auto-start when your TV turns on, the poster picker, and bundled `ffmpeg`
- **Android phone server app** (`apps/phone/`): turn a phone into the server with no Termux. Pick a folder, tap the red Play button. Includes subtitles (sidecar files, a subtitle folder, upload from a device), automatic posters, a poster picker (IMDb with no setup, TMDB with your own free key), and the library and poster editor inside the app. Download: `LocalFlix-Phone.apk`
- **Terminal menu** for the Python server: `py localflix.py` opens a menu (arrow keys and Enter) to choose the movie folder, change settings and start. `py localflix.py start` skips it. The settings are saved in `config.json`
- `.\gradlew.bat :windows:renderPreviews` renders every Windows screen to an image to check UI changes without running the app
- New logo for the project, the TV app, the phone app and the web page
- Poster picker in the web page (Choose poster): matches from the internet, frames from the movie, a link or a file. Shown when the server supports it
- Python server: the same poster picker, brief info and genres as the apps. Picks are saved in its own `meta.json`. A free TMDB key is set in the menu (Settings) or with `--tmdb-key`
- Picking an online poster now also saves the movie's brief info (TMDB overview, or the cast line from IMDb) next to the posters and shows it in the movie details. Video files are never touched; going back to the automatic poster clears it
- The release now attaches `LocalFlix-Windows-Setup.exe`, `LocalFlix-Windows.msi`, `LocalFlix-Phone.apk`, `LocalFlix-TV.apk` and `LocalFlix-Server.zip`, with direct links in the README and the guides
- Phone app: built-in ffmpeg, used only as a guard. Movies still go to the TV as they are; only when the TV cannot play one does the phone repack it (light) or convert it (heavy, up to 720p). Built on GitHub from the official ffmpeg source and checked by SHA-256

### Changed
- With a TMDB key set, the automatic poster is now the best TMDB match (poster, brief info and genres) for every movie that has no hand-picked poster. If there is no key, no internet connection or no match, it falls back to the movie's own artwork as before: embedded cover, a picture next to the file, or the best frame. Applies to the Windows app, the phone app and the Python server. The TV app needs no update
- A movie's main category is now its first TMDB genre (Action, Horror, Sci-Fi...), saved when you pick a TMDB poster for it. Movies without a pick, or with an IMDb pick (which has no genres), still use their folder, so nothing changes until you pick. "Back to automatic" goes back to the automatic poster (see the next item) and forgets the pick. The web page, TV and Windows/phone apps all follow this through the same `category` field
- The movie details show every genre of a movie (for example Sci-Fi, Drama), and search finds a movie by any of them. The category row still uses the first genre
- The web page's poster picker now also saves the brief info with the poster, like the Windows and phone pickers do
- Windows app: next / previous movie in the poster picker with PgUp / PgDn or Alt+Left / Alt+Right from anywhere in the window; the list scrolls to the active poster
- Windows app: the white focus outline shows only when navigating with the keyboard (Tab), not after a mouse click
- Phone and Windows apps: the glow around the red Play button now pulses gently (two quick beats, then a rest) instead of standing still
- Shared Kotlin server (`core/`): HTTP API, library scanner, poster pipeline, subtitles and discovery are written once in Kotlin and shared by the Windows and phone apps
- New folder layout: `core/`, `apps/windows/`, `apps/phone/`, `apps/tv/`, `web/` (the web player), `python-server/` and `testdata/`. All Kotlin modules share one Gradle build at the repo root
- The version number for all Kotlin apps is set once in `gradle.properties`
- TV focus has no rings or frames any more: cards lift and the others in the row step back, buttons fill white, bars get a soft fill, fields get a white border
- TV player: the seek bar thickens and shows a dot and a time bubble when it has focus (the big white frame is gone). Holding Left or Right now moves smoothly and faster the longer you hold, and the picture follows when you let go
- The server start screen is short and plain: the address for phones and TVs, the movie count, and hints only when something is missing
- Removed the QR page (`/qr`) and the QR button: it needed the internet and often showed a wrong address
- TV player: when a video fails, it now tries step by step by itself: play directly, then repack (only the sound is converted), then full conversion, then skip a damaged part. Only then does it show a message, which now mentions files locked by download apps
- Windows and phone use the same, more forgiving ffmpeg settings for damaged files (missing index, bad timestamps, broken frames)

### Documentation
- The setup guide is now for the Windows app (install, choose folder, allow the firewall, shortcuts, tray, tips). The Python steps moved to a short "Python server (advanced)" part
- The phone guide is now for the phone app (install the APK, choose the folder, tap Play, keep it running). The Termux steps are a short note at the end
- Updated the troubleshooting, hotspot, library, subtitles, TV app, auto-start and security pages, and the README, to match the apps' real buttons and screens

### Fixed
- TV: after the page redraws or a dialog closes, the first key press returns to the card you were on instead of jumping to the top of the page
- TV player: no grey box around the seek bar, no clipped button highlights
- TV app: finding the server is much faster, about a quarter of a second even when the saved address is old. The answer to the search is trusted at once (a second check used to time out on busy Wi-Fi and made it look stuck). If the Wi-Fi drops the broadcast, the TV also tries the web port of every address on its network, one moment later, so it does not flood the Wi-Fi
- TV app: the connect screen shows one **Retry** button and keeps looking by itself while the server is off. **Enter the address yourself** opens a pop-up in the middle of the screen, which starts with your network's first numbers (for example `http://192.168.1.`) so you only type the last number
- Windows app: converting a movie the browser cannot play (for example HEVC / H.265) failed with "This video cannot be played", because the installer contained a small stand-in file instead of the real ffmpeg. The installer now bundles the real ffmpeg, and the app ignores such stand-ins and uses the ffmpeg installed on the PC if there is one
## [2.2.0] - 2026-11-08

### Added
- TV player aspect ratio controls: cycle button on the player control bar (Fit, Fill, Stretch) and choices in the Playback settings menu
- High-definition poster frames: video frame grabs now generate at 960px with high-quality JPEG encoding (`-q:v 2`), removing blurry poster cards
- TV poster thumbnails upgraded to 540px width with `-q:v 2` compression for crisp rendering on 1080p and 4K screens
- Safe poster placeholders: cards with pending or missing posters display movie titles on a clean dark card, avoiding blank cards or broken image icons
- TV app connection screen now displays the installed version badge (`v2.2.0`)
- Continuous integration workflow running syntax checks, unit tests, and Android debug builds

### Changed
- Removed online poster lookup completely: all external TMDb and iTunes lookups, API keys, and related settings are gone. Posters are sourced locally from folder sidecars, embedded container art, or video frames
- Device-neutral language: replaced "laptop" and "computer" terms with "server device" across the web player, TV app, and server output

### Fixed
- Subtitle black background overflow: transcode and offset subtitles now wrap text tightly instead of stretching a black box across the full width of the screen
- Subtitle vertical positioning: embedded subtitles in direct play mode now translate correctly when adjusting vertical position in the appearance menu
- Web subtitle position persistence: dynamic CSS variables ensure custom subtitle positions stay in place when playback controls show or hide
- Poster self-healing: poster status now verifies physical file existence on disk before reporting ready, automatically queueing generation for missing files

## [2.1.0]

### Added
- `.github/workflows/release.yml`: pushing a `v*` tag builds `LocalFlix-Server.zip` and publishes a GitHub Release
- The TV app guide explains how to download `LocalFlix-TV.apk` from Releases, with building it yourself as the second way
- "Making a release" section in CONTRIBUTING.md
- `docs/phone-server.md`: a complete guide to run the LocalFlix server on an Android phone with Termux, with a list of the Windows steps and commands that do not work on a phone
- `docs/hotspot.md`: a guide to use a phone hotspot instead of a router (laptop server, phone server, or two phones), with a list of what does not work
- GNU GPL v3 license
- Contributing guide, code of conduct, security policy, and issue and pull request templates
- Selecting the logo or the Home tab in the TV app rescans the library and refreshes the page

### Changed
- The repo is now split into `server/` (everything needed to run LocalFlix) and `android-tv/` (the TV app). `docs/` and the project files stay at the top
- The server is now downloaded from the Releases page as `LocalFlix-Server.zip`, so you no longer need the whole repo ZIP. The guides and the extracted folder name changed from `LocalFlix-main` to `LocalFlix-Server`
- Open the `android-tv` folder in Android Studio (not the repo root). The built app file is now at `android-tv\app\build\outputs\apk\debug\app-debug.apk`
- Guides and project files are written in my own words (first person) instead of "the author" and "we"
- `.gitignore` paths now point to `server/` and `android-tv/`
- README shortened, with the detailed guides moved to `docs/`
- All guides rewritten in simple words for readers who are not technical and whose first language is not English
- New `docs/setup-guide.md`: one complete step-by-step manual from installing Python to watching on a phone or TV. It replaces `docs/installation.md` and `docs/network.md`
- `docs/tv-app.md` now explains Android Studio, developer mode on the TV and installing the app file in detail
- `docs/troubleshooting.md` is grouped by what you see on the screen
- TV auto-start guide moved from `TV_AUTOSTART_GUIDE.md` to `docs/tv-autostart.md`
- Removed the separate Subtitle sync screen in the TV app. Delay is set in Appearance and timing
- Removed the Next button from the TV app player. The Next media key and the end-of-file prompt still work

### Fixed
- The default movie folder was a fixed path from my own laptop (`C:\Users\hp\...`). It is now made from the home folder of whoever runs LocalFlix, and the default subtitle folder is empty, so it follows the movie folder
- `fix_firewall.ps1` no longer uses a fixed Python path from my own laptop. It finds the real `python.exe` that `py` starts (or you give it with `-PythonPath`), stops with a clear message if it cannot find Python or is not run as administrator, and does not make a double rule when you run it twice
- Guides no longer tell readers to run `gradlew assembleDebug`, because the project has no `gradlew` file. Use Android Studio's Build menu
- Subtitle guide used the wrong menu name for the browser (it is Browse subtitle folder)
- The search box in the TV app did not show the keyboard when OK was pressed and held

## 2.0.1

Version in the code at the time this changelog was started. Earlier history is not listed.

[2.2.0]: https://github.com/Huerte/LocalFlix/compare/v2.1.0...v2.2.0
[2.1.0]: https://github.com/Huerte/LocalFlix/compare/v2.0.1...v2.1.0
