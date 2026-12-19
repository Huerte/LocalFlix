# Use a phone hotspot instead of a router

This guide is for people who have **no router**, or who have no Wi-Fi at home, or who are in a place where they cannot use the Wi-Fi (a dorm, a rented room, a trip).

A **hotspot** means your phone makes its own Wi-Fi. Other devices join it, like they join a router. LocalFlix does **not** need the internet to play your movies. It only needs the devices to be on the **same Wi-Fi**. So a hotspot can do the job of the router.

You do not need to know about computers. Follow the steps in order. Take your time.

> **I want to be honest with you.** This should work on most phones, but I did not test it on every phone. Some phone brands block hotspot devices from seeing each other. If that happens, nothing connects, and there is no fix on that phone. See [If nothing connects](#if-nothing-connects).

## Read this first: what does NOT work with a hotspot

> **DOES NOT WORK, or works differently, with a hotspot. Do not follow these parts:**

| Do NOT use this | Why | What to do instead |
|---|---|---|
| Asking the router to keep the address (see [Give the PC an address that does not change](setup-guide.md#give-the-pc-an-address-that-does-not-change)) | A hotspot has no router page. You cannot reserve an address. | Read the address again each time (see [Find the address](#find-the-address-of-the-server)). |
| A fixed address typed in Windows network settings | The hotspot chooses its own numbers. A number you type may not fit, and then the PC has no connection. It may also break your normal Wi-Fi later. | Do not use it with a hotspot. |
| `http://localflix.local:8080` on Android phones and Android TVs | Android does not understand names that end in `.local`. | Use the numbers address. |
| **Start with the TV** in the Windows app ([Start LocalFlix by itself](tv-autostart.md)) | It is built around one **home Wi-Fi name** and a TV address that stays the same. A hotspot changes both. | Start sharing by hand. |
| Being on **two Wi-Fi networks at the same time** | Most phones cannot join a Wi-Fi and share a hotspot at the same time. | Choose one. |
| Seeing posters from the internet | Online poster lookup needs internet. | LocalFlix still works. Posters from the internet just do not load. Pick a poster **From the movie** instead. |
| Setting the same fixed address "once and forever" | The hotspot may give different numbers each day. | Always check the address before you watch. |

Everything else (the firewall step on Windows, keeping the phone running) works as in the normal guides.

## Choose your setup

Pick **one** of these. Each one has its own steps below.

| | Server (keeps the movies) | Hotspot (makes the Wi-Fi) | Watch on | Good for |
|---|---|---|---|---|
| **A** | Windows PC | Phone | TV, other phones | You have a PC but no router |
| **B** | Android phone (LocalFlix app) | The **same phone** | TV, other phones | You have only one phone. Simplest. |
| **C** | Android phone (LocalFlix app) | **Another** phone | TV, other phones | The server phone is busy or you have two phones |

Picture of setup B (the simplest):

```
[Android phone]  Hotspot is ON. The LocalFlix app runs here. The movies are here.
      |
      |  the phone's own Wi-Fi
      |
[TV or other phone]  Joins the hotspot, then opens LocalFlix.
```

## Step 1. Turn on the hotspot

The names are a little different on each phone. Look for words like these.

1. Open the phone **Settings**.
2. Open **Network & internet** (or **Connections**). Open **Hotspot & tethering** (or **Mobile Hotspot**).
3. Tap **Wi-Fi hotspot** (or **Mobile Hotspot**).
4. Look at the **name** and the **password**. You can change them. Choose a password that is long and that only you know.
5. Turn the hotspot **On**.

Then check the options on the same page:

| Option | What to do |
|---|---|
| **Band** (2.4 GHz or 5 GHz) | Choose **5 GHz** if your TV can use it. It is faster for movies. If the TV cannot see the hotspot, choose **2.4 GHz**. |
| **Turn off hotspot automatically** (or **Auto hotspot off**, **Timeout**) | Turn this **off**, or choose the longest time. Many phones switch the hotspot off when no device is joined for a few minutes. |
| **Maximize compatibility** (Samsung) | Turn **on** if the TV cannot see the hotspot. |
| **Block** or **Allowed devices** list | Make sure it does not block your TV. |

> **Mobile data:** some phones or phone companies do not start a hotspot if mobile data is off, or if you have no plan. If your hotspot will not start, turn on **mobile data**. LocalFlix itself does not use mobile data. But **other devices that join the hotspot can use it** (for example a TV that updates apps). If you pay for data, turn off updates on the TV, and watch your data use.

## Step 2. Connect the other devices to the hotspot

**TV:**

1. On the TV, open **Settings**, then **Network** (or **Network & Internet**).
2. Choose **Wi-Fi**. Pick the hotspot name. Type the password.

**Another phone or tablet:** open **Settings**, **Wi-Fi**, pick the hotspot name, type the password.

> **If the TV cannot see the hotspot name:** try the other band (2.4 or 5 GHz) in Step 1. Also bring the TV and the phone closer to each other.

Now follow **your** setup below.

## Setup A. Windows PC + phone hotspot

1. Do **Steps 1 to 3** of the [setup guide](setup-guide.md) as normal (install the Windows app, choose the movie folder, allow the firewall). You can do these **before** you use the hotspot, with your normal internet.
2. Turn on the hotspot on the phone (Step 1 above).
3. On the PC, click the Wi-Fi icon. Join the hotspot.
4. Connect the TV or other phone to the hotspot (Step 2 above).
5. On the PC, open **LocalFlix** and click **Start sharing**.
6. Read the address on the Home screen, for example `http://192.168.43.101:8080`. **The number is new each time you join a hotspot, so read it each time.**
7. On the TV or other phone, type that address.

If Windows asks about the firewall, click **Allow access**. If the TV gets `ERR_CONNECTION_REFUSED`, do [Step 3 of the setup guide](setup-guide.md#step-3-allow-the-firewall) again. It still applies, also on a hotspot.

## Setup B. Android phone is the server AND the hotspot

This is the simplest setup if you have only one phone. First do **Steps 1 and 2** of [the phone server guide](phone-server.md) (install the app, choose the movie folder) and **Step 4** (keep running). You can do those with your normal Wi-Fi or mobile data. Then:

1. Turn on the hotspot (Step 1 above).
2. Connect the TV or other phone to the hotspot (Step 2 above).
3. Open **LocalFlix** on the server phone and tap the red **Play** button.
4. Find the address (see [Find the address of the server](#find-the-address-of-the-server)). **Do not trust the address in the app when the phone is the hotspot.** It may show a mobile data number that does not work. If the app says **No Wi-Fi found**, that is normal for a hotspot. The sharing still works.
5. On the TV or other phone, type the address, for example `http://192.168.43.1:8080`.

The server phone is also the hotspot, so **the server address is the address of the hotspot itself.** It is often the same each time on the same phone, but this is **not guaranteed**. Check it before you watch.

To watch on the server phone itself, open `http://localhost:8080`. It always works.

## Setup C. Android phone server + another phone makes the hotspot

Use this if the server phone should not be the hotspot (for example, the other phone has more battery or a better data plan).

1. On **phone 2**, turn on the hotspot (Step 1 above).
2. On the **server phone** (phone 1), join the hotspot. Open **Settings**, **Wi-Fi**, pick the hotspot name, type the password.
3. Connect the TV or other devices to the hotspot of phone 2 (Step 2 above).
4. On the server phone, open **LocalFlix** and tap the red **Play** button.
5. Find the address (next part). The server phone gets a new address from the hotspot. It may change every time. Check it each time.

**Both phones need power.** Keep both plugged in. Phone 2 must stay awake and keep the hotspot on. Turn off its **auto hotspot off** setting.

## Find the address of the server

The address shown in the app may be wrong on a phone that makes a hotspot. Use one of these ways. They are the real address.

### Way 1. Server is on a Wi-Fi (setups A and C, or a phone on the router)

1. On the server phone, open **Settings**, **Wi-Fi**. (On a Windows PC, read the address on the LocalFlix Home screen.)
2. Tap the hotspot network (or the small gear icon).
3. Find **IP address**. It looks like `192.168.43.57`.

### Way 2. Server phone makes the hotspot (setup B)

You need the address of the phone itself. You can find it from a device that joined the hotspot:

1. On the **TV** or **other phone**, open its Wi-Fi details for the hotspot. (On a phone: **Settings**, **Wi-Fi**, tap the hotspot network, or the gear icon. On a TV: **Settings**, **Network**, the hotspot name, **Status** or **Advanced**.)
2. Find **Gateway** (it may be called **Router**). That number is the address of the server phone. For example `192.168.43.1`.

Your LocalFlix address is the number, then `:8080`:

```
http://192.168.43.1:8080
```

(Use **your** number. Yours will be different.)

## Step 3. Check that it works

1. On the **server**, check that LocalFlix is running.
2. On the **TV or other phone**, open the browser. Type the address with `http://` at the start and `:8080` at the end.
3. Your movies appear.

> **You should see:** the LocalFlix page.

### TV app

- If you use the LocalFlix TV app: it tries its saved address first, and then it looks for the server by itself. A hotspot changes the address, so the saved address often stops working. The automatic search **may** find the server, but I have not tested this on a hotspot. If it does not, type the new address in the app and press **Connect**.
- Making the TV app file needs a computer. See [Android TV app](tv-app.md). With no PC, use the TV browser.

## Keep it working while you watch

- Keep the server device **plugged in**. The hotspot and the server both use a lot of battery.
- On the phone, set battery use for **LocalFlix** to **Unrestricted**, and tap **Keep running with the screen off**. See [Step 4 of the phone guide](phone-server.md#step-4-keep-the-phone-running).
- Turn off **auto hotspot off** (Step 1). If the hotspot switches off, the TV loses LocalFlix.
- Keep the phone cool. A phone that is a hotspot **and** a server gets hot. Take off the case. Do not put it in the sun.
- Do not turn off the phone Wi-Fi or hotspot while you watch.
- **Every day, check the address again.** It can change when the hotspot or the server restarts.

## If nothing connects

Try these in order:

1. All devices are on the **same hotspot**. Not on a different Wi-Fi.
2. Sharing is on. The app shows **Stop sharing** (Windows) or the notification **LocalFlix is running** (phone). On the server itself, `http://localhost:8080` must open.
3. The address is right. Read it again (see [Find the address of the server](#find-the-address-of-the-server)).
4. The address starts with `http://` and ends with `:8080` (or your port number).
5. On the server phone, turn off any **VPN** app.
6. On a Windows PC server: do [Step 3 of the setup guide](setup-guide.md#step-3-allow-the-firewall).
7. Turn the hotspot off, wait 10 seconds, turn it on. Join the devices again. Read the address again.
8. Look in the hotspot settings for a switch like **Isolate clients**, **AP isolation** or **Allow devices to see each other**. If there is one, set it so that devices **can** see each other.

If still nothing connects, your phone may **block devices from seeing each other**. Many phones do this and give no switch to change it. **There is no fix on that phone.** Use another hotspot phone (setup C with a different phone), or a normal router.

## Summary: what works with a hotspot

| Thing | With a hotspot |
|---|---|
| Watching movies | **Works** |
| Internet | Not needed for movies |
| Address with numbers, typed by hand | **Works** |
| Reserved or fixed address | **Does not work** (no router page) |
| Name `localflix.local` | **Does not work** on Android. Only some iPhones and Macs. |
| **Start with the TV** | **Does not work** |
| TV app automatic search | Maybe (I have not tested it) |
| Online posters | Only with internet. Without internet, pick a poster **From the movie**. |

## What to read next

- [Use an Android phone as the server](phone-server.md): no PC.
- [Complete setup guide](setup-guide.md): for a Windows PC.
- [Fixes for common problems](troubleshooting.md): when something does not work.

LocalFlix is for personal use on your own network.
