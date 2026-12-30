# Fixes for common problems

Find the message or problem you see. Then follow the steps under it. A word you do not know? See [Words used in these guides](setup-guide.md#words-used-in-these-guides).

These fixes are for the **LocalFlix Windows app**. Using the phone app or a hotspot? Use these pages instead:

- [Fixes for common problems on the phone](phone-server.md#fixes-for-common-problems-on-the-phone)
- [If nothing connects with a hotspot](hotspot.md#if-nothing-connects)

Still using the old Python server (`py localflix.py`)? Go to [Problems with the Python server](#problems-with-the-python-server) at the end.

## Problems when you install

### Windows says it does not know the publisher, or blocks the installer

The installer is not signed, so Windows is careful. Click **More info**, then **Run anyway**. If there is no such button, right-click the file, choose **Properties**, tick **Unblock**, click **OK**, and open it again.

### The installer does not start on a work or school PC

Those PCs often block normal installers. Download `LocalFlix-Windows.msi` from the [releases page](https://github.com/Huerte/LocalFlix/releases/latest) and ask your IT person to install it.

### The installer closes at once, or says another version is already installed

This happens when a copy of the same version (for example one built on your own PC) is already installed. Windows sees two different installers for one version and refuses. Open **Settings > Apps > Installed apps**, uninstall **LocalFlix**, then run the Setup file again. Your movie folder choice, posters and settings are kept.

### I cannot find LocalFlix after installing

Press the **Windows key** and type `LocalFlix`. If it is not there, run the Setup file again and choose **Finish** at the end.

## Problems when you start LocalFlix

### The screen says "No movie folder yet" or "No movies found"

1. Click **Choose folder** and choose the folder that holds your movies. Pick the top folder, not one movie file.
2. Make sure the folder has video files (MP4, MKV, AVI, MOV, and so on). Click **Rescan** (or press **F5** while sharing).
3. The folder must be one that this Windows account can read. A network drive that is not connected, or a drive that is unplugged, shows no movies.

See [Your movie folder](library.md).

### "Could not start" or the port is in use

Another program uses port 8080, or another LocalFlix is still running (check the tray next to the clock, and quit it). Open **Settings**, change **Port** (for example to 8090), and start sharing again. Use the new number in the addresses on your phone and TV.

### Closing the window stopped everything

That is normal unless you turn on **Keep running when the window is closed** in **Settings**. Then the **X** hides LocalFlix in the tray and sharing goes on. To quit for real, right-click the tray icon and choose **Quit LocalFlix**.

## Problems when a phone or TV connects

### Phone or TV cannot connect

1. Sharing must be **on**. The Home screen must show **Stop sharing**, not **Start sharing**.
2. The phone or TV must use the **exact same Wi-Fi** as the PC. Not one on a guest network and one on the main network.
3. Check the firewall. The Home screen, or **Settings**, shows **Windows Firewall**. If it says **Not allowed yet**, click **Allow...** and answer **Yes** to Windows.
4. Type the address shown on the Home screen in the phone browser. Do not guess the number. It can change.
5. Your router may be stopping devices from seeing each other. In the router settings, turn off **AP isolation** (also called **client isolation**). The router settings are a web page, often at `http://192.168.1.1`. Ask someone who knows your router if you are not sure.

### `ERR_CONNECTION_REFUSED`

Windows has a block rule that is stronger than the allow rule. This can happen if you pressed **Cancel** the first time Windows asked about the firewall.

1. Press the **Windows key**, type `Windows Defender Firewall with Advanced Security`, and open it.
2. Click **Inbound Rules**. Look for rules that mention **LocalFlix** or **Java** with the action **Block**.
3. Right-click each such rule and choose **Delete**.
4. In LocalFlix, click **Allow...** in **Settings** under **Windows Firewall**, then start sharing again.

### `ERR_ADDRESS_UNREACHABLE`, or the address cannot be found

The phone or TV cannot reach the PC at all. The Wi-Fi is not the same, the address is wrong, or the router blocks devices from seeing each other (AP isolation). See "Phone or TV cannot connect" above.

### `DNS_PROBE_FINISHED_NXDOMAIN` on `localflix.local`

Android does not understand names that end in `.local`. This is not a mistake in your setup. Use the **numbers address** (like `http://192.168.1.33:8080`) from the Home screen.

### The phone or TV reaches the PC only sometimes

The PC may be asleep, or it may have a new address.

1. Check that sharing is still on. **Keep this PC awake while sharing** (Settings) should be on.
2. Closing the lid makes many laptops sleep. See [Step 6 in the setup guide](setup-guide.md#step-6-make-it-easy-every-day-optional).
3. Check the address on the Home screen again. Your router may have given the PC a new one. See [Give the PC an address that does not change](setup-guide.md#give-the-pc-an-address-that-does-not-change).

### The TV app does not find the PC

1. LocalFlix must be running and sharing.
2. The TV and the PC must use the same Wi-Fi.
3. Allow the firewall (see above). The firewall can stop the TV app from finding the PC. The rule is called `LocalFlix discovery`.
4. On the TV, choose **Manual IP**, type the address shown on the PC, and press **Connect**. See [Android TV app](tv-app.md).

### A movie is in the wrong category

The category is the movie's first TMDB genre. To change it, open the poster picker for that movie and pick a different TMDB match. To go back to the folder, pick an IMDb poster. Without a TMDB key (or when TMDB has no match or there is no internet), a movie uses its folder. See [Groups (categories)](library.md#groups-categories).

## Problems with playing movies

### The movie plays on the PC but not on the TV or phone

The TV or phone does not understand how this movie is made. The Windows app and the phone app both include ffmpeg, so they convert the movie while it plays.

1. In the browser player, click the **Playback settings** button (the sliders icon). Under **Playback mode**, choose **Compatibility**.
2. The TV app tries this by itself: first **Fixing this video for the TV...** (light), then **Converting for this TV...** (heavy). Damaged parts are skipped.
3. Check **Settings** in LocalFlix. If it says **No ffmpeg: files play as they are**, the converter is missing. Reinstall LocalFlix with the Setup file.
4. Converting makes the PC work hard. Most MP4 movies do not need it.
5. If it says **LocalFlix could not read this file**, the file may be damaged, or **locked** by the movie app you downloaded it with (some apps lock downloads so they only play inside that app). LocalFlix cannot open locked files.
6. Still not working? Change the movie once with **HandBrake** (free, from https://handbrake.fr). Choose the format **H.264 MP4**.

### The movie shows the wrong title (for example "1080P")

Rename the file so the real title is first:

```
Bad:   1080P.BluRay.Inception.2010.mkv
Good:  Inception.2010.1080p.BluRay.mkv
Good:  Inception (2010).mkv
Good:  [Rec].2007.720p.mkv       (brackets are fine, it shows as Rec)
```

Then click **Rescan** in LocalFlix.

### The poster is wrong or missing

If many are wrong or missing, click **Find posters for all movies** on the **Posters** tab first. For one movie, open the **Posters** tab, click the movie, and pick another picture, or use a frame from the movie itself. Press **PgDn** and **PgUp** to move to the next or previous movie. Without a [TMDB key](https://www.themoviedb.org/settings/api) (Settings, **Posters**), LocalFlix uses IMDb and the movie itself.

## Problems with subtitles

### Subtitles not found

1. Check that the file is in your subtitle folder (for example `Movies\subtitle\`).
2. The file type must be `.srt`, `.vtt`, `.ass`, `.ssa` or `.sub`.
3. Open **Settings** and check **Subtitle folder**. It says **Automatic** when LocalFlix uses a folder named `subtitle`, or the folder next to each movie.
4. Click **Rescan** (or press **F5** while sharing).
5. In the player, open **Subtitles**, then **Browse subtitle folder**, and choose the file by hand.

More: [Subtitles](subtitles.md).

### Subtitles are early or late

1. Choose the subtitle, then open **Subtitles** again.
2. Choose **Auto-sync to the speech**. Wait a minute or two.
3. Still a little off? Choose **Adjust timing**. Press **Up** when the subtitles are early, **Down** when they are late.

## Problems with the look of the app

### A white outline around a button or tab

That is the keyboard focus outline. It shows only when you move with **Tab** or the arrow keys, so you can see where you are. It disappears when you use the mouse. It is not a mistake.

## Problems with the TV app

### The keyboard does not appear in the search box of the TV app

Update the app, and restart LocalFlix on the PC. If it still does not work, open an issue. Please say if the box flashes and closes, or if nothing happens.

## Problems with the Python server

These are only for the old command-line server in `python-server`. Open **PowerShell in the `python-server` folder** first.

### Windows says it does not know `py`

Close all PowerShell windows and open a new one. Still the same? Run the Python installer again and tick **Add python.exe to PATH**.

### Installing the parts shows red text (`pip install` fails)

Check that you have internet and run `py -m pip install -r requirements.txt` again. A yellow message about a new `pip` is fine. With a very new Python, try Python 3.13.

### `ffmpeg not found` in the start text

Install ffmpeg and add `C:\ffmpeg\bin` to your `PATH`, then close PowerShell and open a new one. Check with `ffmpeg -version`.

### `ERR_CONNECTION_REFUSED` with the Python server

Windows has a hidden block for `python.exe`. In **PowerShell as administrator**, in the `python-server` folder:

```powershell
py localflix.py firewall
powershell -ExecutionPolicy Bypass -File .\fix_firewall.ps1
```

Then start LocalFlix again.

### `Could not start on port 8080`

```powershell
py localflix.py --port 8090
```

## Still stuck?

Open an issue on GitHub. Please write: your Windows version, which LocalFlix version you have (it is in **Settings** and in the **About** group), the device you watch on (browser, phone or TV app), what you did, and the text you see on the screen. See [CONTRIBUTING.md](../CONTRIBUTING.md).
