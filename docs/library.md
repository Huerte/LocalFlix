# Your movie folder

LocalFlix reads **one folder** and everything inside it. You can have more folders inside it.

```
C:\Users\you\Videos\Movies\
├── Inception (2010).mkv
├── [Rec].2007.720p.mp4
├── Horror\
│   └── Saw (2004).mp4
└── subtitle\
    ├── Inception.srt
    └── Rec.srt
```

## Choose the folder

- **Windows app:** the first screen asks **Where are your movies?**. Click **Choose folder**. Later, open **Settings**, **Library**, and use **Change...** or **Another drive or folder** (movies on more than one drive show as one library).
- **Phone app:** tap **Choose folder** on the Home screen, or **Settings**, **Movie folder**. **Use all storage** reads every folder on the phone.
- LocalFlix only reads your files. It never moves, renames or changes them.
- If it finds nothing, see [Fixes for common problems](troubleshooting.md#the-screen-says-no-movie-folder-yet-or-no-movies-found).
- The old Python server takes the folder with `--movies "D:\Films"`.

A folder called `subtitle` inside your movie folder is found by itself. You can choose another subtitle folder in **Settings** (**Subtitle folder**; **Automatic** puts it back). See [Subtitles](subtitles.md).

## Groups (categories)

Each group gets its own row on the Home page. It also appears in the **Filters** panel on the Library page.

A movie's group is its **genre** when LocalFlix knows it, and its **folder** when it does not.

- **Genre (first choice).** LocalFlix learns the genre when you pick a TMDB poster for the movie in the poster picker. The first genre TMDB lists is used, for example Horror or Sci-Fi. This needs your own free TMDB key (Settings, **Posters**). IMDb posters carry no genre, and **Back to automatic** forgets it. With a TMDB key, automatic posters are the best TMDB match too, so movies get their genre without picking. Without a key, no internet or no match, LocalFlix uses the movie's own artwork instead.
- **Folder (fallback).** A movie with no genre uses the folder rules below. Every folder **directly inside** your movie folder becomes a group. Movies that are loose in the movie folder go into **Other**.

You do not need to set anything. Until you pick a TMDB poster, LocalFlix follows your folders:

```
Heat.mkv                        goes to Other
Horror\Saw (2004).mp4           goes to Horror
Horrors\The Ring.mp4            goes to Horror
Horror movies\Hereditary.mp4    goes to Horror
horror list\Midsommar.mp4       goes to Horror
Comedy\Superbad.mp4             goes to Comedy
```

Rules:

- Folder names that mean the same thing become one group. LocalFlix does not care about big or small letters, a plural (`Horrors`), extra words such as `movies`, `films`, `list`, `collection` and `pack`, and spellings such as `Sci-Fi`, `SciFi` and `sci_fi`.
- Names that are different by a number are **never** joined. `Toy Story 2` and `Toy Story 3` stay separate.
- Only the first folder level counts. `Horror\Slashers\Scream.mp4` is in **Horror**.
- A folder with no video file makes no group. Hidden and system folders are skipped (names that start with a dot, and `$RECYCLE.BIN` and `@eaDir`).
- You can save a link to a group. Example: `http://192.168.1.10:8080/#/browse?cat=horror` (use your own Direct IP).

## File names

LocalFlix reads the movie title and the year from the file name.

- Put the **title first**. `Inception.2010.1080p.BluRay.mkv` and `Inception (2010).mkv` both work.
- A year such as `2010` or `(2010)` becomes the year of the movie.
- Brackets are fine. `[Rec]` shows as **Rec**.
- Tags such as `1080p`, `BluRay`, `x264`, `YIFY` and `RARBG` are removed from the title.

Wrong title, for example `1080P`? Put the real title first. See [Fixes for common problems](troubleshooting.md).
