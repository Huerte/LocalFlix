"""Poster pipeline: TMDB poster (with a key and a connection), else local image -> embedded cover -> video frame grab."""
from __future__ import annotations

import json
import os
import threading
import time

from . import online
from .core import IMG_EXTS, cfg


class Posters:
    def __init__(self, lib, media):
        self.lib, self.media = lib, media
        self.dir = os.path.join(cfg.data_dir, "posters")
        self.meta_path = os.path.join(cfg.data_dir, "meta.json")
        os.makedirs(self.dir, exist_ok=True)
        self.meta = {}
        try:
            with open(self.meta_path, "r", encoding="utf-8") as fh:
                self.meta = json.load(fh)
        except (OSError, ValueError):
            pass
        self._lock = threading.Lock()
        self._queue = []
        self._queued = set()
        self._cv = threading.Condition()
        self._tmdb_paused_until = 0.0
        threading.Thread(target=self._worker, daemon=True).start()

    # ---- public
    def info(self, mid):
        return self.meta.get(mid) or {}

    def path(self, mid):
        for e in ("jpg", "png", "webp"):
            p = os.path.join(self.dir, f"{mid}.{e}")
            if os.path.isfile(p):
                return p
        return None

    def thumb(self, mid, width):
        """Small cached copy of a poster (TV app). Falls back to the original when ffmpeg is missing or fails.

        Local / embedded covers can be 1000+ px wide; decoding dozens of them is what makes a TV scroll badly.
        """
        src = self.path(mid)
        if not src or not self.media.available:
            return src
        width = max(120, min(int(width), 1080))
        out = os.path.join(self.dir, f"{mid}.t{width}.jpg")
        try:
            if os.path.isfile(out) and os.path.getmtime(out) >= os.path.getmtime(src):
                return out
            tmp = out + ".tmp.jpg"
            r = self.media.run([self.media.ffmpeg, "-y", "-v", "error", "-i", src, "-vf", f"scale={width}:-2",
                                "-frames:v", "1", "-q:v", "2", tmp], 30)
            if r.returncode == 0 and os.path.isfile(tmp) and os.path.getsize(tmp) > 300:
                os.replace(tmp, out)
                return out
        except Exception:
            pass
        return src

    def state(self, m):
        i = self.meta.get(m["id"])
        if not i:
            return "pending", 0
        if i.get("kind") and self.path(m["id"]):
            return "ready", i.get("ver", 0)
        with self._cv:
            if m["id"] in self._queued:
                return "pending", 0
        return "none", 0

    def pending_count(self):
        with self._cv:
            return len(self._queue)

    def schedule(self, movies, refresh=False):
        with self._cv:
            for m in movies:
                i = self.meta.get(m["id"])
                missing_file = not self.path(m["id"])
                if refresh and i and i.get("kind") == "custom" and not missing_file:
                    continue                    # a hand-picked poster is never replaced by "regenerate"
                if refresh or not i or not i.get("kind") or missing_file:
                    if m["id"] not in self._queued:
                        self._queued.add(m["id"])
                        self._queue.append(m)
            self._cv.notify()

    def set_custom(self, mid, data):
        """A picture chosen by hand. Returns False when the bytes are not a picture."""
        if not self._save_image(mid, data):
            return False
        self._record(mid, {"kind": "custom", "tried": time.time()})
        return True

    def overview(self, mid):
        return self.info(mid).get("overview", "")

    def genres(self, mid):
        """Genres from the online pick. The first one is the main category; empty means "use the folder"."""
        return list(self.info(mid).get("genres") or [])

    def set_details(self, mid, overview, genres):
        """Saves (or, when blank, clears) the brief info and genres chosen with a poster."""
        text = (overview or "").strip()[:2000]
        seen, clean = set(), []
        for g in genres or []:
            g = str(g).strip()
            if g and g.lower() not in seen:
                seen.add(g.lower())
                clean.append(g)
        with self._lock:
            i = self.meta.setdefault(mid, {})
            for key, val in (("overview", text), ("genres", clean[:5])):
                if val:
                    i[key] = val
                else:
                    i.pop(key, None)
            self._write()

    def reset(self, mid, movie=None):
        """Back to automatic: forget the hand-picked poster, description and genres and make a new automatic one."""
        for e in ("jpg", "png", "webp"):
            try:
                os.unlink(os.path.join(self.dir, f"{mid}.{e}"))
            except OSError:
                pass
        self._drop_thumbs(mid)
        with self._lock:
            i = self.meta.get(mid) or {}
            for key in ("overview", "genres", "kind"):
                i.pop(key, None)
            i["ver"] = int(time.time())
            self.meta[mid] = i
            self._write()
        if movie:
            self.schedule([movie])

    def frames(self, m, count=8):
        """Pictures taken across the video for the poster picker. Returns the frame numbers that exist."""
        d = os.path.join(self.dir, "frames", m["id"])
        os.makedirs(d, exist_ok=True)
        have = lambda n: os.path.isfile(os.path.join(d, f"{n}.jpg"))
        if all(have(n) for n in range(count)):
            return list(range(count))
        if not self.media.available:
            return [n for n in range(count) if have(n)]
        dur = self.info(m["id"]).get("dur")
        if not dur and self.media.ffprobe:
            probe = self.media.probe(m["full"])
            dur = probe["duration"] if probe else None
        if not dur:
            return [n for n in range(count) if have(n)]
        for n in range(count):
            if not have(n):
                t = dur * (0.06 + 0.88 * n / max(count - 1, 1))
                self.media.frame_at(m["full"], t, os.path.join(d, f"{n}.jpg"))
        return [n for n in range(count) if have(n)]

    def frame_path(self, mid, n):
        p = os.path.join(self.dir, "frames", mid, f"{int(n)}.jpg")
        return p if os.path.isfile(p) else None

    # ---- internals
    def _record(self, mid, info):
        with self._lock:
            old = self.meta.get(mid, {})
            old.update(info)
            old["ver"] = int(time.time())
            self.meta[mid] = old
            self._write()

    def _write(self):
        """Saves meta.json. Callers hold self._lock."""
        try:
            tmp = self.meta_path + ".tmp"
            with open(tmp, "w", encoding="utf-8") as fh:
                json.dump(self.meta, fh)
            os.replace(tmp, self.meta_path)
        except OSError:
            pass

    def _drop_thumbs(self, mid):
        for f in os.listdir(self.dir):          # cached TV thumbnails of the old poster
            if f.startswith(f"{mid}.t") and f.endswith(".jpg"):
                try:
                    os.unlink(os.path.join(self.dir, f))
                except OSError:
                    pass

    def _save_image(self, mid, data):
        if not data or len(data) < 500:
            return False
        ext = "jpg"
        if data[:8] == b"\x89PNG\r\n\x1a\n":
            ext = "png"
        elif data[:4] == b"RIFF" and data[8:12] == b"WEBP":
            ext = "webp"
        elif data[:3] != b"\xff\xd8\xff":
            return False
        for e in ("jpg", "png", "webp"):
            try:
                os.unlink(os.path.join(self.dir, f"{mid}.{e}"))
            except OSError:
                pass
        self._drop_thumbs(mid)
        tmp = os.path.join(self.dir, f"{mid}.tmp")
        with open(tmp, "wb") as fh:
            fh.write(data)
        os.replace(tmp, os.path.join(self.dir, f"{mid}.{ext}"))
        return True

    def _worker(self):
        while True:
            with self._cv:
                while not self._queue:
                    self._cv.wait()
                m = self._queue.pop(0)
            try:
                self._process(m)
            except Exception:
                self._record(m["id"], {"kind": None, "tried": time.time()})
            finally:
                with self._cv:
                    self._queued.discard(m["id"])

    def _local_image(self, m):
        d = os.path.dirname(m["full"])
        stem = os.path.splitext(os.path.basename(m["full"]))[0]
        names = [stem, stem + "-poster", stem + ".poster", "poster", "folder", "cover", "movie", "front"]
        for n in names:
            for e in IMG_EXTS:
                p = os.path.join(d, n + e)
                if os.path.isfile(p):
                    return p
        return None

    def _tmdb(self, m):
        """Best TMDB poster, description and genres. False means "use the offline fallback" (no key, no internet, no match)."""
        key = str(cfg.get("tmdb_key") or "").strip()
        if not key or time.time() < self._tmdb_paused_until:
            return False
        try:
            hit = online.best_tmdb(m["title"], m.get("year"), key)
            if not hit or not self._save_image(m["id"], online.download_image(hit["full"])):
                return False
        except Exception:
            self._tmdb_paused_until = time.time() + 60      # offline: do not wait on timeouts for every movie
            return False
        self.set_details(m["id"], hit.get("overview"), hit.get("genres"))
        return True

    def _process(self, m):
        mid = m["id"]
        info = {"tried": time.time()}
        kind = None

        if self._tmdb(m):
            info["kind"] = "tmdb"
            self._record(mid, info)
            return

        probe = self.media.probe(m["full"]) if self.media.ffprobe else None
        dur = probe["duration"] if probe else None
        if dur:
            info["dur"] = dur

        # Step 1: image file sitting next to the video (poster.jpg / folder.jpg / etc.)
        p = self._local_image(m)
        if p:
            try:
                with open(p, "rb") as fh:
                    if self._save_image(mid, fh.read()):
                        kind = "local"
            except OSError:
                pass

        # Step 2: cover art embedded inside the video container (MKV attachments, MP4 tags)
        if not kind and probe:
            out = os.path.join(self.dir, f"{mid}.cover.jpg")
            if self.media.extract_cover(m["full"], probe, out):
                try:
                    with open(out, "rb") as fh:
                        data = fh.read()
                    os.unlink(out)
                    if self._save_image(mid, data):
                        kind = "embedded"
                except OSError:
                    pass

        # Step 3: grab a representative static video frame directly from the video
        if not kind and self.media.available:
            out = os.path.join(self.dir, f"{mid}.frame.jpg")
            if self.media.grab_frame(m["full"], dur, out):
                try:
                    with open(out, "rb") as fh:
                        data = fh.read()
                    os.unlink(out)
                    if self._save_image(mid, data):
                        kind = "frame"
                except OSError:
                    pass

        info["kind"] = kind
        self._record(mid, info)
