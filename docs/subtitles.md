# Subtitles

## Subtitles that are found by themselves

Put your subtitle files in the **subtitle folder**. LocalFlix accepts these file types: `.srt`, `.vtt`, `.ass`, `.ssa` and `.sub`.

LocalFlix matches the subtitle name to the movie name. The names do not need to be exactly the same.

```
Movies\subtitle\
├── Inception.srt             matches Inception (2010).mkv
├── Inception.English.srt     the same movie, with the label English
├── Rec.srt                   matches [Rec].720p.mp4
└── The.Dark.Knight.srt
```

Subtitles that are **inside** the movie file are listed too.

By default (**Automatic**), LocalFlix looks next to each movie and in a folder called `subtitle` inside your movie folder. To use another folder, open **Settings** in the LocalFlix Windows app, find **Subtitle folder**, and click **Change...**. Click **Automatic** to go back. (The old Python server uses `--subtitles "D:\Subs"`.)

## Turn on a subtitle

1. Start a movie.
2. Open the **Subtitles** menu in the player (the **CC** button).
3. Choose a subtitle from the list.

Subtitles are **off** until you choose one. LocalFlix remembers your choice.

## Add a subtitle while you watch

Open the **Subtitles** menu and look under **Add subtitles**:

- **Browse subtitle folder** (in the TV app: **Browse subtitle files**): search all the subtitle files LocalFlix knows, and pick one.
- **Upload from this device** (browser only): send a subtitle file from your phone or computer.

## Change the size, position and colour

Open **Subtitles**, then **Appearance**. You can change:

- **Size** and **Position**
- **Color** and **Background**
- **Reset to defaults**

## Adjust the timing by hand

Choose a subtitle, open **Subtitles**, then **Adjust timing**. The menu closes, and two arrows with the delay sit at the side, so you can watch the movie while you adjust.

- Press **Up** when the subtitles appear **too early**.
- Press **Down** when the subtitles appear **too late**.
- Each press moves 0.1 seconds. Hold the button to keep going, up to 60 seconds.
- **Left** and **Right** still skip 10 seconds.
- Press **OK** or **Back** when you are done.

With a mouse or touch, press the arrows, then **Done** or anywhere on the picture. In the browser, the keys `[` and `]` also move the timing by 0.5 seconds. The delay is saved for each movie.

## Subtitles not found?

1. Check that the file is in the subtitle folder, and that its type is one of the types above.
2. Check **Subtitle folder** in **Settings**.
3. Click **Rescan** in LocalFlix.
4. Choose the file by hand: **Subtitles**, then **Browse subtitle folder**.

More help: [Fixes for common problems](troubleshooting.md).

## Sync a subtitle that is early or late

Choose the subtitle, open the subtitle menu on the TV or in the web page, and pick **Auto-sync to the speech**. The server listens to the whole movie, which takes a minute or two, and saves a new copy of the subtitle that fits, also when scenes were cut. Your own file is not changed.

This works with the Windows app and the phone app. You do not need to install anything.

*For developers:* the Python server also needs ffmpeg and the sync program. To build it, install [Rust](https://rustup.rs) and run `cargo build --release` in the `native` folder.

## Download subtitles online

In the web page, open a movie and press **Get CC**, or in the player press **Subtitles**, then **Search online**. Pick a language and a result. The file is saved with the movie, so the TV and other devices get it too. It needs internet on the server.

The Windows and phone apps you download are ready to search. You do not need to set up anything.

*For developers:* for the Python server, or a build of your own, set `OPENSUBTITLES_KEY` and `SUBSOURCE_KEY`, or put them in `local.properties` (see [the TV guide](tv-app.md)).
