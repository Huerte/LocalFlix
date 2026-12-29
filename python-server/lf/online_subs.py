"""Online subtitle search and download (OpenSubtitles.com and SubSource). Mirrors the app servers' OnlineSubtitleClient.

Keys, first one found: the environment (OPENSUBTITLES_KEY, SUBSOURCE_KEY), config.json (opensubtitles_key,
subsource_key), then local.properties at the top of the project when the server runs from the source code.
"""
from __future__ import annotations

import gzip
import io
import json
import os
import re
import urllib.error
import urllib.parse
import urllib.request
import zipfile

UA = "LocalFlixServer v3.0"
MAX_BYTES = 5 * 1024 * 1024
EXTS = (".srt", ".vtt", ".ass", ".ssa", ".sub")
LANGUAGES = {"en": "English", "es": "Spanish", "fr": "French", "de": "German", "it": "Italian", "pt": "Portuguese",
             "ja": "Japanese", "ko": "Korean", "zh": "Chinese", "ar": "Arabic", "hi": "Hindi", "tl": "Tagalog",
             "id": "Indonesian"}
OS_NAME, SS_NAME = "OpenSubtitles", "SubSource"
PROPERTIES = os.path.join(os.path.dirname(__file__), "..", "..", "local.properties")


def keys(cfg):
    local = {}
    try:
        with open(PROPERTIES, encoding="utf-8") as f:
            local = dict(line.strip().split("=", 1) for line in f if "=" in line and not line.startswith("#"))
    except OSError:
        pass
    os_key = (os.environ.get("OPENSUBTITLES_KEY") or cfg.get("opensubtitles_key")
              or local.get("opensubtitles.key") or local.get("opensubtitles.releaseKey") or "")
    ss_key = os.environ.get("SUBSOURCE_KEY") or cfg.get("subsource_key") or local.get("subsource.key") or ""
    return os_key.strip(), ss_key.strip()


def _fetch(url, headers, body=None):
    req = urllib.request.Request(url, data=body, headers={"User-Agent": UA, "Accept": "application/json", **headers})
    if body is not None:
        req.add_header("Content-Type", "application/json; charset=utf-8")
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            data = r.read(MAX_BYTES + 1)
    except urllib.error.HTTPError as e:
        try:
            why = json.loads(e.read().decode("utf-8")).get("message")
        except Exception:
            why = None
        raise OSError(why or f"The subtitle service answered {e.code}.")
    if len(data) > MAX_BYTES:
        raise OSError("That subtitle file is too big.")
    return data


def _search_os(key, query, year, lang):
    p = {"query": query}
    if year and int(year) > 1900:
        p["year"] = year
    if lang != "all":
        p["languages"] = lang
    data = json.loads(_fetch("https://api.opensubtitles.com/api/v1/subtitles?" + urllib.parse.urlencode(p), {"Api-Key": key}))
    for item in data.get("data") or []:
        a = item.get("attributes") or {}
        files = a.get("files") or []
        if not files or not files[0].get("file_id"):
            continue
        code = (a.get("language") or "en").lower()
        fid = str(files[0]["file_id"])
        release = a.get("release") or os.path.splitext(files[0].get("file_name") or "")[0] or f"Subtitle {fid}"
        yield {"provider": OS_NAME, "id": fid, "release": release, "lang": code,
               "label": LANGUAGES.get(code[:2], code.upper()), "downloads": a.get("download_count") or 0,
               "hi": bool(a.get("hearing_impaired"))}


def _search_ss(key, query, year, lang):
    head = {"X-API-Key": key}
    found = json.loads(_fetch("https://api.subsource.net/api/v1/movies/search?" +
                              urllib.parse.urlencode({"searchType": "text", "q": query}), head))
    movies = [m for m in found.get("data") or found.get("results") or [] if m.get("id") or m.get("movieId")]
    if not movies:
        return
    movie = next((m for m in movies if year and (m.get("year") or m.get("releaseYear")) == year), movies[0])
    p = {"movieId": movie.get("id") or movie.get("movieId")}
    if lang != "all" and lang in LANGUAGES:
        p["language"] = LANGUAGES[lang].lower()
    data = json.loads(_fetch("https://api.subsource.net/api/v1/subtitles?" + urllib.parse.urlencode(p), head))
    for s in data.get("data") or data.get("subtitles") or []:
        sid = s.get("id") or s.get("subtitleId")
        if not sid:
            continue
        raw = s.get("language") or "english"
        release = (s.get("releaseInfo") or [""])[0] or s.get("releaseName") or f"Subtitle {sid}"
        yield {"provider": SS_NAME, "id": str(sid), "release": release, "lang": raw[:2].lower() if lang == "all" else lang,
               "label": raw.title(), "downloads": s.get("downloadCount") or s.get("downloads") or 0,
               "hi": bool(s.get("hearingImpaired"))}


def search(cfg, query, year, lang):
    """Returns (results, names of the services that failed)."""
    os_key, ss_key = keys(cfg)
    hits, failed = [], []
    for name, key, fn in ((OS_NAME, os_key, _search_os), (SS_NAME, ss_key, _search_ss)):
        if not key:
            continue
        try:
            hits += list(fn(key, query, year, lang))
        except Exception:
            failed.append(name)
    hits.sort(key=lambda h: (h["provider"] == OS_NAME, h["downloads"]), reverse=True)
    # Up to 25 of each, so a long OpenSubtitles list cannot hide the backup source.
    return [h for n in (OS_NAME, SS_NAME) for h in [x for x in hits if x["provider"] == n][:25]], failed


def safe_name(raw, lang):
    base = re.sub(r"[^A-Za-z0-9._ -]", "_", os.path.basename(raw.replace("\\", "/"))).strip("_. ")
    stem, ext = os.path.splitext(base)
    if ext.lower() not in EXTS:
        stem, ext = base, ".srt"
    stem = stem[:72] or "online_cc"
    tag = (lang or "").lower()
    if re.fullmatch(r"[a-z]{2,3}", tag) and tag != "all" and not stem.lower().endswith("." + tag):
        stem += "." + tag
    return stem + ext.lower()


def _unpack(name, data):
    if data[:2] == b"PK":
        with zipfile.ZipFile(io.BytesIO(data)) as z:
            for info in z.infolist():
                if info.filename.lower().endswith(EXTS):
                    if info.file_size > MAX_BYTES:
                        raise OSError("That subtitle file is too big.")
                    return info.filename, z.read(info)
        raise OSError("The download had no subtitle file in it.")
    if data[:2] == b"\x1f\x8b":
        with gzip.GzipFile(fileobj=io.BytesIO(data)) as g:
            out = g.read(MAX_BYTES + 1)
        if len(out) > MAX_BYTES:
            raise OSError("That subtitle file is too big.")
        return name[:-3] if name.endswith(".gz") else name, out
    return name, data


def download(cfg, provider, sid, release, lang):
    """Returns (safe file name, bytes). sid must be the number a search returned."""
    if not re.fullmatch(r"[0-9]{1,18}", sid or ""):
        raise ValueError("Bad subtitle id.")
    os_key, ss_key = keys(cfg)
    if provider == OS_NAME:
        head = {"Api-Key": os_key}
        r = json.loads(_fetch("https://api.opensubtitles.com/api/v1/download", head, json.dumps({"file_id": int(sid)}).encode()))
        if not r.get("link"):
            raise OSError(r.get("message") or "OpenSubtitles gave no download link.")
        name, data = _unpack(r.get("file_name") or f"{release}.srt", _fetch(r["link"], {}))
    else:
        name, data = _unpack(f"{release}.srt", _fetch(f"https://api.subsource.net/api/v1/subtitles/{sid}/download", {"X-API-Key": ss_key}))
    return safe_name(name, lang), data
