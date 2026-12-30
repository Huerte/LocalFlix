# Android TV app

This puts LocalFlix on your TV, so you can watch with the TV remote.

![The Home screen of the TV app](images/tv-home.png)

**What you will see on the TV**

- **Home**: rows of movie pictures. The top of the screen tells you about the movie you are on.
- **Library**: every movie. Press **Filters** to sort them or show only some. **Clear filters** shows all again.
- **Search**: letters on the left, matching movies on the right.
- **A movie's page**: **Play** (or **Resume**), **Start Over**, **Get CC** (find subtitles on the internet) and similar movies.

## Will it work on my TV?

It works on **Android TV** and **Google TV**. Many Sony, TCL, Hisense, Philips and Xiaomi TVs are one of these. So are the Chromecast with Google TV and the Nvidia Shield.

It does **not** work on Samsung or LG TVs. On those, use the TV's internet browser instead (see [Step 5 in the setup guide](setup-guide.md#step-5-open-localflix-on-a-tv)).

Not sure? Look for an app called **Play Store** on your TV. If you have it, the app works.

A word you do not know? See [Words used in these guides](setup-guide.md#words-used-in-these-guides).

## Before you start

- LocalFlix is already sharing on a Windows PC ([setup guide](setup-guide.md), Steps 1 to 3) **or** on an Android phone ([phone guide](phone-server.md), Steps 1 to 3).
- The TV is on the same Wi-Fi as that PC or phone.
- A USB stick, and a computer to copy one file onto it.

You do this only once.

## Part 1. Put the app on a USB stick

The app comes as one file. Its name ends with `.apk`, which means "Android app".

1. On the computer, click **[Download LocalFlix-TV.apk](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-TV.apk)**. The file goes to your **Downloads** folder.
2. Plug the USB stick into the computer.
3. Copy the file from **Downloads** onto the USB stick.
4. Take the USB stick out of the computer.

## Part 2. Get a file app on the TV

The TV needs an app that can open files on a USB stick.

1. On the TV, open the **Play Store**.
2. Search for **File Commander** (or **X-plore**). Install it.

## Part 3. Install LocalFlix on the TV

1. Plug the USB stick into the TV.
2. Open the file app. Open the USB stick.
3. Choose **LocalFlix-TV.apk**.
4. The TV may say it cannot install apps from this source. Choose **Settings**, turn on **Allow from this source**, then press **Back**.
5. Choose **Install**.

> **You should see:** the **LocalFlix** app on the TV home screen. If you do not see it there, open the list of all apps.

> **No USB port, or this does not work?** Use [another way, from a computer](#another-way-send-it-from-a-computer). It is harder.

## Part 4. Open the app for the first time

1. Make sure LocalFlix is sharing on the PC or phone.
2. On the TV, open **LocalFlix**.
3. The app checks the address it saved and looks for the server on the Wi-Fi at the same time. The first one that answers wins. This takes a few seconds.
4. If it finds the server, the Home screen opens. You type nothing.
5. If not, the screen says **Start LocalFlix on your PC or phone** and shows **Retry** and **Manual IP**. Start sharing in LocalFlix on the PC or phone. The screen keeps looking by itself, so it opens as soon as the server is on. You can also press **Retry** to look right now.
6. The app saves the address after the server answers.

**Still nothing?** Choose **Manual IP**. A **Server Address** box opens, already filled with the last address you used or the first numbers of your network. Type the address shown on the Home screen of the LocalFlix app (Windows or phone), for example `192.168.1.10` (or `http://192.168.1.10:8080`), and press **Connect**.

### Change the server address later

- Press the **Menu** key on the remote (any time), or
- choose the **Server settings** icon at the top right.

## Part 5. Using the remote

Choose the **Sync library** icon at the top right to look for new movies now. The app also checks by itself from time to time, so you do not need to restart anything.

| Remote button | When you browse | While a movie plays |
|---|---|---|
| Arrow keys | Move the highlight | Left or Right: go back or forward 10 seconds (hold for bigger steps). Up or Down: show the controls, then move between the time bar and the buttons. |
| OK | Open the movie or button | Controls hidden: pause or play. Controls shown: press the chosen button. |
| Back | Close a window. From Library or Search, go to Home. From the posters, go to the top bar, and once more to close the app. | Closes the Subtitles or Audio list, then hides the controls, then closes the player. |
| Menu | Change the server address | |
| Media keys | Play on a poster starts it at once | Play, Pause, Play/Pause, Rewind, Fast-forward, Next, Previous, Stop |

In the player, the **Subtitles** and **Audio** buttons open a list. Subtitles stay off until you choose one. The app remembers your choice. See [Subtitles](subtitles.md) for size and position, and for fixing subtitles that are early or late.

**Movies that the TV cannot play** (for example some AVI files, a damaged file, or sound the TV cannot decode): the Windows app and the phone app include ffmpeg, so the TV app fixes this by itself, one step at a time. It always tries the movie as it is first. If that fails, it shows **Fixing this video for the TV...** (the server only repacks the file and converts the sound, which is light). If that is not enough, it shows **Converting for this TV...** (the whole picture is converted, which is heavy, and a phone limits it to 720p). A damaged spot in the middle is skipped. Jumping forward or back takes a moment in a fixed or converted movie, because it starts again.

If it still shows **This video cannot be played**, the file itself cannot be read. It may be damaged, or **locked** by the app that downloaded it (some movie apps lock their downloads so they only play inside that app). LocalFlix cannot open a locked file. Use a normal copy. If the server has no ffmpeg (the old Python server without it), the message says so.

**Where you stopped** is saved. The app offers it next time. When a movie in a folder ends, an **Up next** question appears.

## Update the app later

Do Part 1 and Part 3 again with the new file. LocalFlix keeps your server address.

## Another way: send it from a computer

This way is for people who are comfortable typing commands. It uses **ADB**, a free tool from Google that sends apps from a computer to a TV.

### Turn on developer mode on the TV

1. On the TV, open **Settings**, then **Device Preferences**, then **About**. (On some TVs: **Settings**, **System**, **About**.)
2. Find **Build** (it may say **Android TV OS build**). Press **OK** on it **7 times**. A message says "You are now a developer".
3. Go back. Open **Developer options**.
4. Turn on **USB debugging**.
5. Turn on **Network debugging** (it may be called **ADB debugging over network** or **Wireless debugging**).
6. The TV shows numbers like `192.168.1.34:5555`. **Write them down.** This is the TV address.

### Send the app

1. On the computer, download [platform-tools](https://developer.android.com/tools/releases/platform-tools) from Google and unzip it. ADB is inside.
2. Open the unzipped `platform-tools` folder. Click the address bar at the top, type `powershell`, and press **Enter**. A window for typing commands opens.
3. Type this, with **your** TV address, and press **Enter**:

```powershell
.\adb.exe connect 192.168.1.34:5555
```

4. Look at the TV. If it asks **Allow USB debugging?**, choose **Always allow from this computer**, then **OK**.
5. Type this and press **Enter**:

```powershell
.\adb.exe install -r "$env:USERPROFILE\Downloads\LocalFlix-TV.apk"
```

> **You should see:** the word `Success`.

> **If it does not work:**
> - `unable to connect` or `connection refused`: check that the TV is on, network debugging is on, and the address is right.
> - Your TV shows a **pairing code**: choose **Pair device with pairing code**. Type `.\adb.exe pair` followed by the address the TV shows, press Enter, and type the code. Then do step 3 with the address on the main **Wireless debugging** screen.
> - `device unauthorized`: look at the TV screen, allow the computer, and try again.

## For developers: build the app yourself

You do not need this to use LocalFlix.

Install [Android Studio](https://developer.android.com/studio), open the main project folder (the one with `settings.gradle`), pick **tv** next to the Run button, then choose **Build**, **Generate App Bundles or APKs**, **Generate APKs**. The file is `apps\tv\build\outputs\apk\debug\tv-debug.apk`.

The downloaded app can already search for subtitles online. A build of your own needs your own keys in `local.properties`:

```
opensubtitles.key=YOUR_KEY
opensubtitles.releaseKey=KEY_FOR_BUILDS_YOU_SHARE
subsource.key=YOUR_KEY
```

A build you give to others needs `-PpublicBuild` (for example `.\gradlew.bat :tv:assembleRelease -PpublicBuild`). It carries the release key instead of yours. Anyone can read the keys inside an app.

## Test list (optional)

Use this list if you want to check that everything works.

1. New install, server sharing: the app finds the server by itself and shows the Home screen with your posters.
2. New install, server **not** sharing: the connect screen says **Start LocalFlix on your PC or phone** and shows **Retry** and **Manual IP**. Start sharing: the screen opens LocalFlix by itself within a few seconds. **Retry** also works.
3. Choose **Manual IP**, type a wrong address and press **Connect**: a clear message appears, and nothing is saved.
4. No mouse pointer appears anywhere, on the screens or in the player.
5. The arrow keys move the highlight between tabs, buttons and movies in the right direction. Nothing gets stuck (also in Library, Search and Filters).
6. OK on a movie opens its details. OK on **Play** starts the player.
7. In the player: Left and Right jump, OK pauses, Up and Down show the controls. The controls hide after about 4 seconds.
8. Back, in the player: first the list closes, then the controls hide, then the player closes. Back, outside the player: a window closes first; Library and Search go back to Home; from Home the app closes.
9. Play a file the TV cannot play directly: the app says "Fixing this video for the TV...", and if needed "Converting for this TV..." (needs ffmpeg). A locked or unreadable file ends with a clear message. If the server has no ffmpeg (the old Python server without it), the message says so.
10. Subtitles: choose Off, then one track, then another. Audio: choose another track (in a converted movie it starts again).
11. Stop a movie halfway and open it again: it continues from there. After the last file in a folder, **Up next** appears (OK plays it).
12. After the player closes, the highlight is on the movie you came from.
13. In the search box, OK opens the on-screen keyboard.
14. **Sync library** looks for new movies and shows a short message.
15. Press **Menu** (or choose **Server settings**): the **Server Address** box opens. Back returns to where you were.
16. Open the same address on a phone or laptop browser: it works as before.
17. Update the app with the install command (with `-r`): the saved address is still there.

If something does not work, see [Fixes for common problems](troubleshooting.md).
