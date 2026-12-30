# Use an Android phone as the server (no PC)

This guide is for people who do **not** have a Windows PC. Your Android phone does the job of the PC. The phone keeps the movies and shares them. Other phones, tablets and TVs watch them.

The first time, it takes about 10 minutes. You do not need to know about computers.

> Older versions of this guide used Termux and typed commands. You do **not** need that any more. LocalFlix is now a normal Android app. See [The old Termux way](#the-old-termux-way-advanced) if you still use it.

## Before you start

### How it works

```
[Android phone]  The LocalFlix app runs here. The movies are here too.
      |
      |   same Wi-Fi  (a router, or a phone hotspot)
      |
[Other phone / Tablet / TV]  Open LocalFlix here and watch.
```

- Your movies stay on the server phone. LocalFlix only reads them.
- The server phone must be **on**, and sharing must be **running**, while you watch. Keep it charging.
- Nothing goes to the internet. You do not need an account.

### What you need

| Item | Notes |
|---|---|
| An Android phone | Android 7 or newer. This is the **server**. |
| Your movie files | They must be in the phone memory or on the SD card. |
| A phone charger | Keep the phone plugged in. Sharing uses a lot of battery. |
| Wi-Fi | A home router, **or** a phone hotspot. See [Use a phone hotspot](hotspot.md). |
| Another phone, tablet or TV | To watch. It must use the same Wi-Fi as the server phone. |

## Step 1. Install the LocalFlix phone app

1. On the server phone, open this page in the browser and download **[LocalFlix-Phone.apk](https://github.com/Huerte/LocalFlix/releases/latest/download/LocalFlix-Phone.apk)**.
2. Open the downloaded file (it is in the **Downloads** folder, or tap the download notification).
3. Android asks if this browser (or Files app) may install apps. Tap **Settings**, turn on **Allow from this source**, go back, and tap **Install**.
4. Tap **Open**.

> **If it does not work:**
> - "App not installed": you may have an older copy that was signed differently. Uninstall it first, then install again.
> - "Blocked by Play Protect": tap **More details**, then **Install anyway**.

To update later, download the newest APK and install it over the old one. Your settings stay.

## Step 2. Choose your movie folder

1. Open **LocalFlix**. The first screen says **No folder chosen**.
2. Tap **Choose folder**. Pick the folder that holds your movies (for example `Movies`). Tap **Use this folder** and allow access.
3. LocalFlix counts your movies (**Counting movies...**). When it says how many, you are ready.

> **Movies in many folders, or on the SD card?** Open **Settings** (the gear at the top), then tap **Use all storage**. Android asks for the **All files access** permission. Allow it. LocalFlix then reads every folder on the phone. Folders with no video files make no group.

To learn how folder names and file names work, read [Your movie folder](library.md).

## Step 3. Start sharing

1. Tap the big red **Play** button (**Tap to start sharing**). It beats like a heart while sharing is on.
2. On Android 13 or newer, Android asks to **send notifications**. Tap **Allow**. A notification, **LocalFlix is running**, shows while sharing. It has a **Stop** button.
3. Tap **Connect another device**. You see an address like `http://192.168.1.33:8080`. **Your numbers will be different. This is normal.**

To stop sharing, tap **Stop sharing**, or tap **Stop** in the notification.

> **If it says "No Wi-Fi found. Connect this phone to Wi-Fi, or turn on its hotspot."** join your home Wi-Fi first, or turn on the hotspot ([Use a phone hotspot](hotspot.md)). Tap **Network settings** to open the Wi-Fi settings.

## Step 4. Keep the phone running

Phones like to stop apps. Do these once, so sharing does not stop in the middle of a movie.

1. Tap **Run with the screen off**. Android asks to let LocalFlix **ignore battery optimization**. Tap **Allow**. The row then says **Allowed**.
2. Keep the phone plugged in.
3. On some brands (Xiaomi, Realme, Oppo, Vivo, Huawei, Samsung), also open phone **Settings**, **Apps**, **LocalFlix**, **Battery**, and choose **Unrestricted** (or **No restrictions**). Also allow **Auto-start** if the phone has that switch.

After these steps you can turn the screen off, and the movie keeps playing.

## Step 5. Open LocalFlix on another phone, tablet or computer

1. The other device must use the **same Wi-Fi** (or the server phone's hotspot).
2. Open the browser. Type the address from **Connect another device**, for example `http://192.168.1.33:8080`.
3. Your movies appear.

On iPhone, iPad, Mac or Windows you can also use `http://localflix.local:8080`. Android does not understand names that end in `.local`. Use the numbers address there.

**Make an icon on an Android phone:** in Chrome, tap the three dots, then **Add to Home screen**.

> **The address changes?** Your router (the box that makes your Wi-Fi) may give the phone a new address. Just read it again in **Connect another device** before you watch.

## Step 6. Open LocalFlix on a TV

### Choice 1. The TV browser (easy)

Open **Internet** or **Browser** on the TV and type the numbers address. Do **not** use `localflix.local`. The remote buttons are the same as in [Step 5 of the setup guide](setup-guide.md#step-5-open-localflix-on-a-tv).

### Choice 2. The LocalFlix TV app (better)

On an Android TV or Google TV, the LocalFlix app is better. When sharing is on, it finds the server phone by itself. Nothing to type. See [Android TV app](tv-app.md). To put the app on the TV you need a USB stick and, once, a computer (a friend's is fine).

## Settings

Tap the gear on the Home screen. The settings are:

| Setting | What it does |
|---|---|
| **Movie folder** | Choose another folder. |
| **Use all storage** | Read all folders on the phone (asks for **All files access**). |
| **TMDB key** | Optional. A free personal key adds more poster choices. It also gives each movie its genre, which becomes its category (Horror, Sci-Fi...). Without it, posters come from IMDb and categories follow your folders. |
| **Let them change posters** | Off by default (*Off: only this phone can*). Turn it on if other devices on your Wi-Fi may change posters. |
| **Port** | Normally 8080. Use a number from 1024 to 65535. |
| **About LocalFlix** | The version. Tap it to read the credits and licences. |

### Change a poster

Tap the **Posters** tile on the Home screen. Search your movies, tap one, and pick a picture: **From this phone**, **Automatic**, **From the internet**, or **From the movie**. **Swipe left or right** to go to the next or previous movie.

To refresh them all at once, tap **Find posters for all movies** on the **Posters** screen. Each movie gets the closest match from the internet. Posters you chose yourself are kept, unless you choose to replace them.

## Subtitles

Put subtitle files next to the movie, or in a folder called `subtitle`. If they are early or late, open the subtitle menu on the TV or in the web page and choose **Auto-sync to the speech** or **Adjust timing**. See [Subtitles](subtitles.md).

## Every day

1. Connect the server phone to Wi-Fi and plug it in.
2. Open LocalFlix. Tap the red **Play** button.
3. Open LocalFlix on the other device.

To stop, tap **Stop sharing**.

## Fixes for common problems on the phone

Find the message or problem you see. Then follow the steps under it. For problems that are not about the phone, see [Fixes for common problems](troubleshooting.md). **Remember:** the Windows fixes there (firewall, installer) are **not for a phone**. Android has no firewall that blocks LocalFlix.

### It says "No movies found"

1. Tap **Settings**, then **Movie folder**, and choose a folder that has video files.
2. Or tap **Use all storage** and allow **All files access**.
3. Movies in the hidden `Android/data` folder cannot be read. Move them to a normal folder like `Movies`.

### "No Wi-Fi found"

The phone is not on a Wi-Fi network. Join one, or turn on the hotspot. See [Use a phone hotspot](hotspot.md).

### Another phone or the TV cannot connect

1. Both devices must use the **exact same Wi-Fi** (not a guest network).
2. Sharing must be on (the notification **LocalFlix is running** shows).
3. Read the address again in **Connect another device**. It can change.
4. Still nothing? Your router may be stopping devices from seeing each other. In the router settings, turn off **AP isolation** (also called **client isolation**). Ask someone who knows your router if you are not sure.

### It works for a few minutes, then stops

Android stopped the app to save battery. Do Step 4 again: **Run with the screen off**, **Unrestricted** battery for LocalFlix, and keep the phone plugged in.

### The phone becomes hot, or the movies stop and start

LocalFlix sends movies to the TV as they are. Only when the TV cannot play one does the phone fix it with its built-in converter (ffmpeg): first it only repacks the file and converts the sound, which is light, and only if that is not enough does it convert the whole picture, at up to 720p. That last step is heavy. Keep the phone charging and out of the sun. Movies that the TV plays directly (for example H.264 MP4) use almost no power.

### One movie never plays, on any device

The TV tries several ways by itself ("Fixing this video for the TV...", then "Converting for this TV..."). If it still says **This video cannot be played**, the file itself cannot be read. It may be damaged, or **locked**: some movie apps lock the movies you download in them, so they only play inside that app. LocalFlix cannot open a locked file. Use a normal copy of the movie instead.

### There are no posters, or it is slow to start

Posters need the internet. With no internet (for example a hotspot with mobile data off), LocalFlix still works. The posters just do not load. You can also pick a poster **From this phone** or **From the movie**.

## The old Termux way (advanced)

Before the phone app, LocalFlix ran inside **Termux** with Python (`python localflix.py`). It still works, for example on a phone that cannot install the APK. It is the Python server in the `python-server` folder, so new features reach the phone app first. Steps in short:

1. Install **Termux** from F-Droid or GitHub (not the Play Store).
2. In Termux: `pkg update`, then `pkg install python ffmpeg`, then `termux-setup-storage`.
3. Copy the `python-server` folder to the phone and run `pip install flask waitress charset-normalizer`.
4. Start: `termux-wake-lock`, then `python localflix.py --movies "$HOME/storage/shared/Movies" --no-browser`.
5. Read the address from the **Direct IP** line, or from Wi-Fi settings.

You do not need any of this with the phone app.

## What to read next

- [Android TV app](tv-app.md): the LocalFlix app for your TV.
- [Use a phone hotspot](hotspot.md): no router.
- [Your movie folder](library.md): how to name folders and files.
- [Subtitles](subtitles.md).
- [Fixes for common problems](troubleshooting.md).
