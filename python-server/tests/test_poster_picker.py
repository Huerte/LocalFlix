"""Poster picker, genres and descriptions on the CLI server (same behaviour as the Windows and phone servers)."""
import os
import struct
import sys
import tempfile
import zlib

_tmp = tempfile.mkdtemp()
os.environ["LOCALFLIX_DATA"] = os.path.join(_tmp, "data")
sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from lf import online                      # noqa: E402
from lf.core import cfg                    # noqa: E402
from lf.server import create_app           # noqa: E402


def _png():
    def chunk(t, d):
        c = struct.pack(">I", len(d)) + t + d
        return c + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    raw = b"".join(b"\x00" + os.urandom(60 * 3) for _ in range(60))      # random pixels so it is over 500 bytes
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 60, 60, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


def _client():
    movies = os.path.join(_tmp, "movies", "Action")
    os.makedirs(movies, exist_ok=True)
    with open(os.path.join(movies, "Arrival (2016).mkv"), "wb") as fh:
        fh.write(b"\0" * 2048)
    cfg.set("movies_dir", os.path.join(_tmp, "movies"), persist=False)
    cfg.set("subtitle_dir", "", persist=False)
    app = create_app()
    return app.test_client()


def test_genres_description_and_category():
    c = _client()
    assert c.get("/api/info").get_json()["poster_picker"] is True
    m = c.get("/api/movies").get_json()[0]
    mid, folder_cat = m["id"], m["category"]
    assert m["genres"] == []

    online.download_image = lambda url: _png()
    r = c.post(f"/api/poster/{mid}", json={"url": "https://example.test/p.png", "overview": "  A linguist meets aliens.  ",
                                           "genres": ["Sci-Fi", "Drama", "sci-fi"]})
    assert r.status_code == 200, r.get_data(as_text=True)
    after = c.get("/api/movies").get_json()[0]
    assert after["genres"] == ["Sci-Fi", "Drama"]            # every genre is kept, duplicates dropped
    assert after["category"] == "Sci-Fi" and after["cat"] == "sci-fi"      # the main genre is the category
    assert c.get(f"/api/movies/{mid}").get_json()["overview"] == "A linguist meets aliens."

    # a pick with no genres (for example an IMDb poster) goes back to the folder category
    c.post(f"/api/poster/{mid}", json={"url": "https://example.test/p.png"})
    again = c.get("/api/movies").get_json()[0]
    assert again["genres"] == [] and again["category"] == folder_cat
    assert c.get(f"/api/movies/{mid}").get_json()["overview"] == ""

    # a hand-picked poster survives "regenerate", and "back to automatic" forgets the details
    c.post(f"/api/poster/{mid}", json={"url": "https://example.test/p.png", "genres": ["Horror"]})
    assert c.get("/api/movies").get_json()[0]["category"] == "Horror"
    c.post("/api/refresh-posters")
    assert c.get("/api/movies").get_json()[0]["category"] == "Horror"
    c.post(f"/api/poster/{mid}", json={"reset": True})
    assert c.get("/api/movies").get_json()[0]["genres"] == []


def test_search_uses_the_tmdb_key_and_needs_admin():
    c = _client()
    mid = c.get("/api/movies").get_json()[0]["id"]
    seen = {}

    def fake(title, year, key):
        seen.update(title=title, year=year, key=key)
        return [{"src": "TMDB", "label": "Arrival (2016)", "thumb": "t", "full": "f", "overview": "o", "genres": ["Sci-Fi"]}], None
    online.search = fake
    cfg.set("tmdb_key", "abc", persist=False)
    j = c.get(f"/api/poster-search/{mid}").get_json()
    assert j["results"][0]["genres"] == ["Sci-Fi"] and seen["key"] == "abc" and seen["year"] == 2016
    assert c.get(f"/api/poster-search/{mid}?q=Other").get_json()["query"] == "Other" and seen["year"] is None
    assert c.get("/api/poster-search/ffff").status_code == 404
    assert c.get(f"/api/poster-search/{mid}", environ_overrides={"REMOTE_ADDR": "192.168.1.9"}).status_code == 403


def test_upload_rejects_non_pictures():
    c = _client()
    mid = c.get("/api/movies").get_json()[0]["id"]
    assert c.post(f"/api/poster-upload/{mid}", data=b"not a picture" * 100).status_code == 400
    assert c.post(f"/api/poster-upload/{mid}", data=_png()).status_code == 200
