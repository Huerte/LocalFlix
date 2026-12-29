"""On-demand online poster search (IMDb suggestion feed + optional TMDB key). Mirrors the app servers' OnlinePosterClient.

The picker uses search() on demand; the automatic poster pipeline uses best_tmdb() when a TMDB key is set,
before falling back to the movie's own artwork.
"""
from __future__ import annotations

import json
import re
import urllib.parse
import urllib.request

UA = "LocalFlixServer/2.3"

# TMDB's fixed movie genre ids, so one search call is enough (no extra request per movie).
TMDB_GENRES = {
    28: "Action", 12: "Adventure", 16: "Animation", 35: "Comedy", 80: "Crime", 99: "Documentary",
    18: "Drama", 10751: "Family", 14: "Fantasy", 36: "History", 27: "Horror", 10402: "Music",
    9648: "Mystery", 10749: "Romance", 878: "Sci-Fi", 10770: "TV Movie", 53: "Thriller",
    10752: "War", 37: "Western",
}


def _get(url, auth=None, max_bytes=2 * 1024 * 1024):
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    if auth:
        req.add_header("Authorization", auth)
    with urllib.request.urlopen(req, timeout=12) as r:
        data = r.read(max_bytes + 1)
    if len(data) > max_bytes:
        raise OSError("File too large")
    return data


def download_image(link):
    link = (link or "").strip()
    if not link.lower().startswith(("http://", "https://")):
        raise ValueError("Only http and https links work.")
    return _get(link, max_bytes=8 * 1024 * 1024)


# Tags people put after a title that are not part of it. A bare language name is only dropped when it cannot be part of
# a real title, so "Johnny English" and "The French Connection" stay whole.
TRAILING_TAG = re.compile(
    r"[\s\-\[\(]+((tagalog|filipino|pinoy|english|hindi|korean|japanese|spanish|french|chinese|thai)[\s\-]*(dubbed|dub|subbed|sub|subs|audio|version)"
    r"|tagalog|pinoy|dubbed|dual[\s\-]*audio|eng[\s\-]*subs?|full[\s\-]*movie)[\]\)\s]*$", re.IGNORECASE)


def search_title(title):
    """The title to send to an online search, without tags such as "Tagalog Dubbed" at the end."""
    t = (title or "").strip()
    while True:
        cut = TRAILING_TAG.sub("", t).strip()
        if not cut or cut == t:
            return t
        t = cut


def search(title, year, tmdb_key):
    """Returns (candidates, error). Tags are dropped, then words from the end (never below two) until something is found."""
    words = search_title(title).split()
    while True:
        found, error = _search_once(" ".join(words), year, tmdb_key)
        if found or error or len(words) <= 2:
            return found, error
        words = words[:-1]


def _search_once(title, year, tmdb_key):
    """Returns (candidates, error). A candidate is {src, label, thumb, full, overview, genres}."""
    out, error = [], None
    if tmdb_key and tmdb_key.strip():
        try:
            out += _search_tmdb(title, year, tmdb_key.strip())
        except Exception as e:
            error = f"TMDB: {e}"
    try:
        out += _search_imdb(title, year)
    except Exception:
        if not out:
            error = (error + ". " if error else "") + "Could not reach the internet."
    return out, error


def _search_imdb(title, year):
    q = re.sub(r"\s+", " ", re.sub(r"[^a-z0-9 ]", " ", title.lower())).strip()
    if not q:
        return []
    url = f"https://v2.sg.media-imdb.com/suggestion/{q[0]}/{urllib.parse.quote(q)}.json"
    items = json.loads(_get(url).decode("utf-8", "replace")).get("d") or []
    ranked = []
    for i, r in enumerate(items):
        img = ((r.get("i") or {}).get("imageUrl")) or ""
        kind = r.get("qid") or ""
        if not img or kind not in ("movie", "tvMovie", "video", "tvMiniSeries"):
            continue
        y = r.get("y") or 0
        rank = (0 if year and y == year else 4) + (0 if kind == "movie" else 2) + (0 if i < 3 else 1)
        label = (r.get("l") or "") + (f" ({y})" if y else "")
        ranked.append((rank, {"src": "IMDb", "label": label, "thumb": img.replace("._V1_.", "._V1_UX300_."),
                              "full": img, "overview": (r.get("s") or "").strip(), "genres": []}))
    ranked.sort(key=lambda x: x[0])
    return [c for _, c in ranked]


def best_tmdb(title, year, key):
    """First TMDB match with a poster. Raises when TMDB cannot be reached, returns None when there is no match."""
    found = _search_tmdb(search_title(title), year, (key or "").strip())
    return found[0] if found else None


def _search_tmdb(title, year, key):
    def query(with_year):
        url = "https://api.themoviedb.org/3/search/movie?include_adult=false&query=" + urllib.parse.quote(title)
        if with_year and year:
            url += f"&year={year}"
        bearer = len(key) > 40
        if not bearer:
            url += "&api_key=" + urllib.parse.quote(key)
        results = json.loads(_get(url, f"Bearer {key}" if bearer else None).decode("utf-8", "replace")).get("results") or []
        out = []
        for r in results:
            path = r.get("poster_path")
            if not path:
                continue
            y = (r.get("release_date") or "")[:4]
            genres = [TMDB_GENRES[g] for g in (r.get("genre_ids") or []) if g in TMDB_GENRES]
            out.append({"src": "TMDB", "label": (r.get("title") or "") + (f" ({y})" if y else ""),
                        "thumb": "https://image.tmdb.org/t/p/w185" + path, "full": "https://image.tmdb.org/t/p/w500" + path,
                        "overview": (r.get("overview") or "").strip(), "genres": genres})
        return out
    return query(True) or query(False)
