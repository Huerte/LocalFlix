# Android TV app

The LocalFlix TV app is a native Android TV app with a Netflix-style layout. It plays movies with a better player, so it opens more kinds of files than a TV browser. You control it only with the remote (arrow keys, OK, Back). No mouse pointer appears.

**Screens**

- **Home**: the top of the screen describes whichever poster you are on. Under it are **Top Picks for You**, Continue Watching, Because You Watched, Recently Added and one row per genre.
- **Library**: every movie. Press **Filters** to sort and to combine genre, year, format, watch status and subtitles; **Clear filters** resets them.
- **Search**: an on-screen keyboard on the left with live results on the right. Press OK on the search box to use the TV's own keyboard or voice.
- **Title page**: Play or Resume, Start Over, **Get CC** and More Like This.

**Get CC (online subtitles):** on a title page or in the player (CC, then Search online) the app searches OpenSubtitles and SubSource, downloads the file, and saves it on the server so it is there next time. Add your keys to `local.properties` before building:

```
opensubtitles.key=YOUR_KEY
opensubtitles.releaseKey=KEY_FOR_BUILDS_YOU_SHARE
subsource.key=YOUR_KEY
```

A build you give to others needs `-PpublicBuild` (for example `.\gradlew.bat :tv:assembleRelease -PpublicBuild`). It carries the release key instead of yours. Anyone can read the keys inside an app.

This guide is for **Android TV** and **Google TV**. Many Sony, TCL, Hisense, Philips and Xiaomi TVs use one of these, and so do the Chromecast with Google TV and the Nvidia Shield. Samsung and LG TVs do **not**. For those, use the TV browser. If you are not sure, look for the Google Play Store on your TV.

The TV app is **optional**. You can also use the TV browser (see [Step 5 in the setup guide](setup-guide.md#step-5-open-localflix-on-a-tv)).

It takes about 45 to 90 minutes the first time. You do it once.

## Before you start

> **No computer?** Sending the app to the TV needs a computer once (a laptop, or a friend's computer). A phone cannot do it. Ask someone with a computer to install the app once, or use the TV browser. The app then works with a phone server. See [Use an Android phone as the server](phone-server.md#step-6-open-localflix-on-a-tv).

You need:

- LocalFlix sharing on a Windows PC (finish [the setup guide](setup-guide.md) up to Step 3: app, sharing on, firewall allowed) **or** on an Android phone (finish [the phone guide](phone-server.md) up to Step 3).
- The TV on the same Wi-Fi as the PC or phone.
- The address of your TV (you will find it in Part 2).
- About 8 GB of free space on the computer, **only** if you build the app yourself with Android Studio (Part 1, Way B). Downloading the ready app file (Way A) needs almost nothing.

## How it works

The TV app is an **app file** (it ends with `.apk`). You send this file to your TV.

There is a ready app file you can [download directly](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-TV.apk). If you want to change the app, or you prefer to build it yourself, the source code is in the `apps\tv` folder of the project, and you can build it with the free **Android Studio**.

## Part 1. Get the app file

### Way A. Download it (easiest)

1. Click **[Download LocalFlix-TV.apk](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-TV.apk)**. It is always the newest version. The file goes to your **Downloads** folder.

> **If the download does not start:** the newest release may still be building. Wait a few minutes and try again, or use Way B.
Now go to Part 2. You do not need Way B.

### Way B. Build it yourself with Android Studio

#### 1.1 Install Android Studio

1. Open **https://developer.android.com/studio** in your browser.
2. Download Android Studio. Open the file you downloaded.
3. Follow the screens. Choose the standard choices. Click **Next** and **Finish**.
4. Open Android Studio. The first time, it downloads more files. Wait until it finishes. This can take several minutes.

#### 1.2 Open the LocalFlix project

You need the whole project for this, not only the server ZIP. Open the [LocalFlix page on GitHub](https://github.com/Huerte/LocalFlix), click the green **Code** button, click **Download ZIP**, and extract it.

1. In Android Studio, click **Open**. (If a project is already open, choose **File**, then **Open**.)
2. Choose the **main project folder** (the one called `LocalFlix` that has `settings.gradle` and the `apps` folder inside).
3. Click **OK**.
4. If Android Studio asks "Trust this project?", click **Trust Project**.
5. Wait. At the bottom of the window you see a progress bar. The first time, Android Studio downloads many files and this can take 5 to 15 minutes. Wait until the bar is gone.

> **If it does not work:**
> - A message says a part is missing (for example an Android "SDK platform") and has a blue link such as **Install**. Click the link and follow the screens.
> - A red message says the sync failed. Check that you have internet. Click **Try Again** (or **File**, then **Sync Project with Gradle Files**).

#### 1.3 Build the app file

1. At the top, next to the green Run button, choose **tv** in the list of apps.
2. In the top menu, click **Build**. Choose **Generate App Bundles or APKs**, then **Generate APKs**.
    - In an older Android Studio, the menu says **Build Bundle(s) / APK(s)**, then **Build APK(s)**.
3. Wait. At the bottom right, a message says that the APK was generated. Click **locate** in that message.

The app file is here:

```
apps\tv\build\outputs\apk\debug\tv-debug.apk
```

This path starts inside the project folder. Do not delete this file yet.

## Part 2. Get the TV ready

You must turn on "developer mode" on the TV. This lets your computer send an app to the TV. Menu names are a little different on each TV. These are the usual ones:

1. On the TV, open **Settings**, then **Device Preferences**, then **About**. (On some TVs: **Settings**, **System**, **About**.)
2. Find **Build** (it may say **Android TV OS build**). Press **OK** on it **7 times**. A message says "You are now a developer".
3. Go back. Open **Developer options**. (It is in **Device Preferences** or in **System**.)
4. Turn on **USB debugging**.
5. Turn on **ADB debugging over network**, or **Network debugging**, or **Wireless debugging**. The name depends on your TV.
6. The TV shows an address with a number, for example `192.168.1.34:5555`. **Write it down.** This is the TV address.

You can also see the TV address in **Settings**, **Network & Internet**, your Wi-Fi name.

## Part 3. Send the app to the TV

Choose **Way A** first. If it does not work, use **Way B**.

### Way A. Send it from the computer (ADB)

ADB is a small free tool that sends the app to the TV. Android Studio already put it on your computer.

1. Open PowerShell. If you built the app yourself (Way B), open it **in the main project folder** (open the folder in File Explorer, click the address bar, type `powershell`, press Enter). If you downloaded the app file (Way A), any PowerShell window is fine.
2. Type this line and press Enter. It tells PowerShell where ADB is:

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
```

3. Connect to the TV. Use **your** TV address from Part 2:

```powershell
& $adb connect 192.168.1.34:5555
```

> **You should see:** `connected to 192.168.1.34:5555`.

4. Look at the TV screen. It may ask **Allow USB debugging?** Choose **Always allow from this computer**, then **OK** (or **Allow**).
5. Send the app:

If you downloaded the app file (Way A):

```powershell
& $adb install -r "$env:USERPROFILE\Downloads\LocalFlix-TV.apk"
```

If you built it yourself (Way B), in PowerShell in the main project folder:

```powershell
& $adb install -r "apps\tv\build\outputs\apk\debug\tv-debug.apk"
```

> **You should see:** the word `Success`.

The **LocalFlix** icon now appears on the TV home screen. If you do not see it, open the list of all apps.

The `-r` in the command keeps the saved server address when you update the app later.

> **If it does not work:**
> - PowerShell says it cannot find `adb.exe`: your Android Studio is in another place. Open **https://developer.android.com/tools/releases/platform-tools**, download the platform-tools ZIP, extract it, and change the first command to point to the `adb.exe` inside that folder.
> - `unable to connect` or `connection refused`: check that the TV is on, that **ADB debugging over network** is on, and that the address is right. Try again.
> - Newer TVs show **Wireless debugging** with a **pairing code**. Choose **Pair device with pairing code**. The TV shows an address and a 6 digit code. Run `& $adb pair ADDRESS:PORT`, type the code, and then run `& $adb connect` with the address shown on the main Wireless debugging screen. The pairing port and the connect port are different numbers.
> - `INSTALL_FAILED_...` or `device unauthorized`: look at the TV screen, and allow the connection from your computer. Then run the install command again.

### Way B. Use a USB stick

1. Copy the app file (`LocalFlix-TV.apk`, or `tv-debug.apk` if you built it) to a USB stick.
2. Put the USB stick in the TV.
3. On the TV, open a file manager app. If you do not have one, install a free one from the Play Store on the TV (for example "File Commander" or "X-plore").
4. Open the USB stick and choose the app file.
5. The TV may say it cannot install apps from this source. Choose **Settings**, and turn on **Allow from this source**. Go back and choose **Install**.

The **LocalFlix** icon appears on the TV home screen.

## Part 4. First start of the TV app

1. Make sure LocalFlix is sharing on the PC or phone.
2. On the TV, open **LocalFlix**.
3. The app checks the address it saved and looks for the server on the Wi-Fi at the same time. The first one that answers wins. This takes a few seconds.
4. If it finds the server, the LocalFlix page opens. You type nothing.
5. If not, the screen says **We cannot find LocalFlix yet** and shows one button, **Retry**. Start sharing in LocalFlix on the PC or phone. The screen keeps looking by itself, so it opens as soon as the server is on. You can also press **Retry** to look right now.
6. The app saves the address after the server answers.

**Still nothing?** Choose the small link **Enter the address yourself** under **Retry**. A box opens in the middle of the screen, already filled with the first numbers of your network. Type the address shown on the Home screen of the LocalFlix app (Windows or phone), for example `192.168.1.10` (or `http://192.168.1.10:8080`), and press **Connect**.

### Change the server address later

- Press the **Menu** key on the remote (any time), or
- open **Settings** (the sliders icon at the top right) and choose **Change TV server...**

## Part 5. Using the app

Choose the LocalFlix logo or the **Home** tab: the app looks for new movies, so you do not need to restart anything.

| Remote button | When you browse | While a movie plays |
|---|---|---|
| Arrow keys | Move the blue ring | Left or Right: go back or forward 10 seconds (hold for bigger steps). Up or Down: show the controls, then move between the time bar and the buttons. |
| OK | Open the movie or button | Controls hidden: pause or play. Controls shown: press the chosen button. |
| Back | Close the search list, a window or a screen. On the Home screen it closes the app. | Closes the Subtitles or Audio list, then hides the controls, then closes the player. |
| Menu | Change the server address | |
| Media keys | Play on a poster starts it at once | Play, Pause, Play/Pause, Rewind, Fast-forward, Next, Previous, Stop |

In the player, the **Subtitles** and **Audio** buttons open a list. Subtitles stay off until you choose one. The app remembers your choice. See [Subtitles](subtitles.md) for size and position, and for fixing subtitles that are early or late.

**Movies that the TV cannot play** (for example some AVI files, a damaged file, or sound the TV cannot decode): the Windows app and the phone app include ffmpeg, so the TV app fixes this by itself, one step at a time. It always tries the movie as it is first. If that fails, it shows **Fixing this video for the TV...** (the server only repacks the file and converts the sound, which is light). If that is not enough, it shows **Converting for this TV...** (the whole picture is converted, which is heavy, and a phone limits it to 720p). A damaged spot in the middle is skipped. Jumping forward or back takes a moment in a fixed or converted movie, because it starts again.

If it still shows **This video cannot be played**, the file itself cannot be read. It may be damaged, or **locked** by the app that downloaded it (some movie apps lock their downloads so they only play inside that app). LocalFlix cannot open a locked file. Use a normal copy. If the server has no ffmpeg (the old Python server without it), the message says so.

**Where you stopped** is saved. The app offers it next time. When a movie in a folder ends, an **Up next** question appears.

## Update the app later

Download the new [`LocalFlix-TV.apk`](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-TV.apk) (or build it again, Part 1.3) and run the install command again (Part 3, Way A). The `-r` keeps your saved server address.

## Test list

Use this list after you install the app. It checks that everything works.

1. New install, server sharing: the app finds the server by itself and shows the LocalFlix page (same colours, tabs, posters and search as the browser).
2. New install, server **not** sharing: the connect screen says **We cannot find LocalFlix yet** and shows one **Retry** button and the link **Enter the address yourself** (not a browser error). Start sharing: the screen opens LocalFlix by itself within a few seconds. **Retry** also works.
3. Choose **Enter the address yourself**, type a wrong address and press **Connect**: a clear message appears, and nothing is saved.
4. No mouse pointer appears anywhere, in the pages or in the player.
5. The arrow keys move the blue ring between tabs, search, buttons and movies in the right direction. Nothing gets stuck (also in Browse, Search and Settings).
6. OK on a movie opens its details. OK on **Play** starts the player.
7. In the player: Left and Right jump, OK pauses, Up and Down show the controls. The controls hide after about 4 seconds.
8. Back, in the player: first the list closes, then the controls hide, then the player closes. Back, in the pages: first a window closes, then the screen before, and on Home the app closes.
9. Play a file the TV cannot play directly: the app says "Fixing this video for the TV...", and if needed "Converting for this TV..." (needs ffmpeg). A locked or unreadable file ends with a clear message. If the server has no ffmpeg (the old Python server without it), the message says so.
10. Subtitles: choose Off, then one track, then another. Audio: choose another track (in a converted movie it starts again).
11. Stop a movie halfway and open it again: it continues from there. After the last file in a folder, **Up next** appears (OK plays it).
12. After the player closes, the blue ring is on the movie you came from.
13. In the search box, OK opens the on-screen keyboard.
14. The logo and **Home** look for new movies and show a short message.
15. Press **Menu** (or choose **Change TV server...** in Settings): the server screen opens. Back returns to the page.
16. Open the same address on a phone or laptop browser: it works as before.
17. Update the app with the install command (with `-r`): the saved address is still there.

If something does not work, see [Fixes for common problems](troubleshooting.md).
