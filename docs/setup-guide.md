# Complete setup guide (Windows)

This guide takes you from nothing to watching your own movies on your phone or TV. The server is the **LocalFlix Windows app**.

You do not need to know about computers. Follow the steps in order. The first time, it takes about 10 to 15 minutes.

> **No Windows PC?** Use an Android phone as the server. See [Use an Android phone as the server](phone-server.md).
>
> **No router?** Use a phone hotspot. See [Use a phone hotspot instead of a router](hotspot.md).
>
> **Used LocalFlix before version 2.3 with Python and PowerShell?** The Windows app replaces that. You do not need Python, pip or ffmpeg any more. See [If you used the old Python server](#if-you-used-the-old-python-server).

## Words used in these guides

| Word | What it means |
|---|---|
| **Server** | The PC or phone that keeps your movies and sends them to the other devices. |
| **Sharing** | LocalFlix is switched on and other devices can watch. |
| **Browser** | The app you use to open websites, such as Chrome, Safari or **Internet** on a TV. |
| **Address** | Numbers like `192.168.1.33:8080`. You type them in a browser to reach your server. |
| **Router** | The box that makes your home Wi-Fi. |
| **Firewall** | A guard in Windows that stops other devices from connecting until you allow it. |
| **Tray** | The small icons next to the clock in Windows. |
| **APK** | An Android app in a single file that you install yourself. |
| **Subtitles (CC)** | The words shown at the bottom of a movie. |
| **ffmpeg** | A tool inside LocalFlix that changes a movie so your TV can play it. You do not need to do anything with it. |
| **TMDB key** | Optional. A free code from the website themoviedb.org that gets you movie descriptions and types (Action, Horror...). |

## Before you start

### How LocalFlix works

```
[Your Windows PC]  The LocalFlix app runs here. The movies are here too.
      |
      |   same Wi-Fi at home
      |
[Phone / Tablet / TV]  Open LocalFlix here and watch.
```

- Your movies stay on your PC. LocalFlix only reads them. It never moves, renames or changes them.
- The PC shares the movies on your home Wi-Fi. A phone, tablet or TV opens them.
- The PC must be **on**, and the LocalFlix window must be **open**, while you watch. You can also let it stay in the tray (see [Run it in the background](#run-it-in-the-background)).
- Nothing goes to the internet. You do not need an account.

### What you need

| Item | Notes |
|---|---|
| A Windows PC | Windows 10 or Windows 11, 64-bit. It stays on while you watch. |
| Your movie files | MP4, MKV, AVI, MOV and similar files |
| A phone, tablet or TV | It must use the same Wi-Fi as the PC |
| About 600 MB of free space | For the app. It already includes everything it needs (Java and ffmpeg). |

### Quick checklist

- [ ] Step 1. Install LocalFlix
- [ ] Step 2. Choose your movie folder and start sharing
- [ ] Step 3. Allow the firewall
- [ ] Step 4. Open LocalFlix on a phone or tablet
- [ ] Step 5. Open LocalFlix on a TV
- [ ] Step 6. Make it easy every day (optional)

## Step 1. Install LocalFlix

1. Download **[LocalFlix-Windows-Setup.exe](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-Windows-Setup.exe)**. It is always the newest version.
2. Open the file. Windows may say it does not know the publisher (the installer is not signed). Click **More info**, then **Run anyway**.
3. The installer shows the **license** and a list of the free software that is included. Read it and click **I agree** (or **Accept**).
4. Choose the folder to install to, or keep the one it suggests. Click **Next**.
5. Click **Install**, then **Finish**. The installer makes the shortcuts for you.

The installer does not need administrator rights. It installs only for you.

> **You should see:** a **LocalFlix** icon on your desktop and in the Start menu.

> **If it does not work:**
> - Windows blocks the file: right-click it, choose **Properties**, tick **Unblock**, click **OK**, and open it again.
> - A company or school PC will not run it: download the [`LocalFlix-Windows.msi`](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-Windows.msi) file instead and ask your IT person to install it.

To update later, download the newest Setup file and run it. Your settings stay.

## Step 2. Choose your movie folder and start sharing

1. Open **LocalFlix** from the Start menu or the desktop.
2. The first screen says **Where are your movies?**. Click the folder button and choose the folder that holds your movies. It can have more folders inside it.
3. LocalFlix counts your movies. Then it shows a big red **Play** button (or click **Start sharing**). Click it.

Sharing is now on. The Home screen shows three things:

- **On your TV:** your TV finds this PC by itself. Nothing to type.
- **On a phone, tablet or computer:** an address like `http://192.168.1.33:8080`. You type this in a browser. **Your numbers will be different. This is normal.**
- **In your library:** your movies, with posters.

To stop sharing, click **Stop sharing**. **Closing the window also stops sharing**, unless you turn on [background mode](#run-it-in-the-background).

To learn how folder names and file names work, read [Your movie folder](library.md). You can read it later.

### Movies on more than one drive

Open **Settings**, find **Library**, and click **Another drive or folder**. Use **Remove** next to a folder to drop it. LocalFlix shows all of them as one library.

### Posters

LocalFlix finds posters by itself. To choose a different one, open the **Posters** tab (or click **Change posters**), click a movie, and pick a picture. Press **PgDn** and **PgUp** (or **Alt+Right** and **Alt+Left**) to go to the next or previous movie without using the mouse.

To refresh them all at once, click **Find posters for all movies** on the **Posters** tab. Each movie gets the closest match from the internet. Posters you chose yourself are kept, unless you answer **Replace all** when asked.

## Step 3. Allow the firewall

Windows protects your PC with a firewall. It can stop your phone and TV from reaching LocalFlix. You allow it **one time**.

If the Home screen shows *Windows Firewall may stop your TV and phones from reaching this PC*:

1. Click **Allow...** (also in **Settings**, under **Windows Firewall**).
2. Windows asks "Do you want to allow this app to make changes?". Click **Yes**.

> **You should see:** *Allowed: TVs and phones can reach port 8080.*

This adds two rules named `LocalFlix 8080` (for the phone and TV page) and `LocalFlix discovery` (so a TV can find the PC).

> **If it does not work:** see [Fixes for common problems](troubleshooting.md#phone-or-tv-cannot-connect).

## Step 4. Open LocalFlix on a phone or tablet

1. Make sure the phone uses the **same Wi-Fi** as the PC. Do not use a guest network.
2. Make sure sharing is on in LocalFlix.
3. Open Chrome, Firefox or Safari on the phone.
4. Type the address from the Home screen, for example `http://192.168.1.33:8080`. Press Go.
5. Your movies appear.

On an iPhone, iPad, Mac or Windows PC you can also type `http://localflix.local:8080`. Android does not understand names that end in `.local`. Use the numbers address there.

**Make an icon on an Android phone:** in Chrome, tap the three dots, then **Add to Home screen**.

> **If it does not work:** see [Fixes for common problems](troubleshooting.md).

## Step 5. Open LocalFlix on a TV

You have two choices.

### Choice 1. The TV browser (easy)

Most smart TVs have a browser app, often called **Internet** or **Browser**. Open it, and type the numbers address from the Home screen. Do **not** use `localflix.local`.

| Remote button | What it does |
|---|---|
| Arrow keys | Move between movies |
| OK | Open a movie, or confirm |
| Back | Close the player, or go back |
| Left or Right while playing | Go back or forward 10 seconds |
| Up or Down while playing | Volume up or down |
| OK twice on the video | Full screen on or off |

### Choice 2. The LocalFlix TV app (better)

For an Android TV or Google TV, the LocalFlix app plays more kinds of movies and is made for the remote. It finds your PC by itself. See [Android TV app](tv-app.md).

## Step 6. Make it easy every day (optional)

Open **Settings** in LocalFlix. These are the useful ones:

| Setting | What it does |
|---|---|
| **Keep this PC awake while sharing** | Stops Windows from sleeping in the middle of a movie. On by default. |
| **Keep running when the window is closed** | Closing the window hides LocalFlix in the tray, next to the clock. Sharing goes on. |
| **Start with Windows** (in the **Windows** group) | Opens LocalFlix quietly in the tray when you sign in. |
| **Start with the TV** | Starts sharing by itself when your TV turns on, only at home. See [Start LocalFlix by itself](tv-autostart.md). |
| **Other devices can change posters** | Off by default. Turn it on only if you want phones on your Wi-Fi to change posters. |
| **Port** | Normally 8080. Change it only if another program uses it. It applies the next time you start sharing. |

### Run it in the background

Turn on **Keep running when the window is closed**. Then clicking the **X** hides LocalFlix in the tray. To quit for real, right-click the tray icon and choose **Quit LocalFlix** (or use **File**, **Exit**).

### Stop the PC from sleeping

LocalFlix already keeps the PC awake while sharing. If your PC still sleeps when you close the lid, open **Control Panel**, **Power Options**, **Choose what closing the lid does**, and set **When plugged in** to **Do nothing**.

### Give the PC an address that does not change

Your router may give the PC a new address from time to time. Then the address you saved on a phone stops working. You can skip this part if you only use the TV app, because it finds the PC by itself.

- **Easy way:** on Apple and Windows devices, type `http://localflix.local:8080` instead of the numbers.
- **Or** just read the new address on the Home screen of LocalFlix.
- **Advanced:** you can set your router to always give this PC the same address. The setting is often called **Address Reservation**. It is different on every router, so ask someone who knows your router, or your internet company.

> Using a phone hotspot? The router steps do not apply. See [Use a phone hotspot](hotspot.md).

## Keyboard shortcuts

| Keys | What it does |
|---|---|
| **F5** | Rescan the movie folder (while sharing) |
| **Ctrl+Enter** | Start or stop sharing |
| **PgDn** / **PgUp** | Next or previous movie in the poster picker |
| **Alt+Right** / **Alt+Left** | The same, for keyboards with no PgUp or PgDn |
| **Tab** | Move between buttons. A white outline shows where you are. |
| **Esc** | Close the poster picker |

## Every day: start and stop LocalFlix

**To start:** open LocalFlix and click the red **Play** button, or **Start sharing** (or turn on **Start with Windows** and **Start with the TV**).

**To stop:** click **Stop sharing**, or quit LocalFlix.

## Where LocalFlix keeps its files

| What | Where |
|---|---|
| Your settings | `%APPDATA%\LocalFlix\desktop_config.json` |
| Posters and other temporary files | `%LOCALAPPDATA%\LocalFlix\cache` |

Press **Windows key + R**, type one of these addresses, and press Enter to open it. Uninstalling LocalFlix keeps these. Delete them by hand if you want a clean start. Your movies are never touched.

## If you used the old Python server

LocalFlix before 2.3 was a Python program that you started with PowerShell (`py localflix.py`). The Windows app does the same job with a normal window, a normal installer and no commands.

- You do **not** need Python, `pip`, `ffmpeg` or `fix_firewall.ps1` any more. ffmpeg is built in.
- You do not need a static IP or special steps for the TV app. The TV finds the app by itself.
- Your old `config.json` is not read. Choose your movie folder again in Step 2.
- The Python server still exists, for Linux, macOS or a server with no screen. See [Python server](#the-python-server-advanced).

## The Python server (advanced)

The command-line server still lives in the `python-server` folder of the project. It is the same idea (movies shared from a PC), but you start it by typing. It is kept for people who run it on Linux or macOS, or who want a server with no window.

1. Install Python 3.10 or newer from https://www.python.org/downloads/ and tick **Add python.exe to PATH**.
2. Download the project (the green **Code** button on GitHub, then **Download ZIP**) or use the `LocalFlix-Server.zip` from the [releases page](https://github.com/Huerte/LocalFlix/releases/latest).
3. Open PowerShell in the folder that has `localflix.py` (`python-server` in the project, `LocalFlix-Server` in the ZIP) and type: `py -m pip install -r requirements.txt`
4. Install ffmpeg (optional, for posters and movies a TV cannot play) and add it to your `PATH`.
5. Start it: `py localflix.py --movies "D:\Films"`
6. Allow the firewall once, in PowerShell as administrator: `py localflix.py firewall`

Useful settings after `py localflix.py`: `--port 9000`, `--subtitles "D:\Subs"`, `--tmdb-key KEY`, `--no-browser`, `--local-only`, `--remote-admin`.

The Python server has the same poster picker, genres and descriptions as the apps (open a movie, then **Choose poster**; it keeps its own copy of your picks). Genres need a free TMDB key: `--tmdb-key KEY`, or set it in the menu under Settings. The Python server is a separate copy, so new features still reach the Windows app and the phone app first. See [CONTRIBUTING.md](../CONTRIBUTING.md).

## What to read next

- [Android TV app](tv-app.md): put the LocalFlix app on your TV.
- [Your movie folder](library.md): how to name folders and files.
- [Subtitles](subtitles.md): add subtitles and fix the timing.
- [Start LocalFlix by itself](tv-autostart.md): no clicking every day.
- [Fixes for common problems](troubleshooting.md): when something does not work.

LocalFlix is for personal use on your home network.
