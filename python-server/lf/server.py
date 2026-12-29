"""HTTP routes."""
from __future__ import annotations

import json
import mimetypes
import os
import re
import socket
import sqlite3
import subprocess
import threading
import time

from flask import Flask, Response, abort, jsonify, request, send_file, send_from_directory

from .core import ROOT, SUB_EXTS, VERSION, Library, SubtitleIndex, cfg, parse_subtitles, to_vtt, track_label
from .media import NOWIN, Media
from . import online, online_subs, sync
from .posters import Posters

DISCOVERY_PORT = 50505
MIMES = {".mkv": "video/x-matroska", ".mp4": "video/mp4", ".m4v": "video/mp4", ".webm": "video/webm",
         ".avi": "video/x-msvideo", ".mov": "video/quicktime", ".ts": "video/mp2t", ".ogv": "video/ogg"}


def lan_addresses():
    ips = []
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            ips.append(s.getsockname()[0])
    except Exception:
        pass
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if not ip.startswith(("127.", "169.254.")) and ip not in ips:
                ips.append(ip)
    except Exception:
        pass
    return ips or ["127.0.0.1"]



def start_discovery(port):
    """Answer UDP broadcasts so the TV app can find this computer without typing an address."""
    def run():
        try:
            s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            s.bind(("", DISCOVERY_PORT))
        except OSError:
            return
        while True:
            try:
                data, addr = s.recvfrom(256)
                if data.strip() == b"LOCALFLIX_DISCOVER":
                    s.sendto(json.dumps({"app": "LocalFlix", "port": port, "name": socket.gethostname()}).encode(), addr)
            except OSError:
                return
    threading.Thread(target=run, daemon=True).start()


def start_mdns(port):
    """Register localflix.local via mDNS (Bonjour/zeroconf).

    Phones and TVs can reach the server via http://localflix.local:<port>
    without ever knowing the laptop's IP address. Works natively on iOS,
    macOS, Windows 10+, and modern Android.
    Silently skipped if the 'zeroconf' package is not installed.
    """
    try:
        from zeroconf import ServiceInfo, Zeroconf  # pip install zeroconf
        ips = lan_addresses()
        # Prefer the real Wi-Fi IP — skip VMware/VirtualBox virtual adapters
        primary = next(
            (ip for ip in ips
             if not ip.startswith(("192.168.81.", "192.168.222.", "172.16.", "172.17.", "172.18.", "172.19.", "172.20."))),
            ips[0]
        )
        info = ServiceInfo(
            "_http._tcp.local.",
            "LocalFlix._http._tcp.local.",
            addresses=[socket.inet_aton(primary)],
            port=port,
            properties={"path": "/", "app": "LocalFlix", "version": VERSION},
            server="localflix.local.",
        )
        zc = Zeroconf()
        zc.register_service(info)
        return zc  # caller must keep a reference or it gets garbage-collected
    except Exception:
        return None   # optional: without it, devices simply use the IP address



def _static_dir():
    """The web player. In the release zip it is copied to static/; in the repo it is the shared web/ folder."""
    bundled = os.path.join(ROOT, "static")
    return bundled if os.path.isdir(bundled) else os.path.join(os.path.dirname(ROOT), "web")


def create_app():
    app = Flask(__name__, static_folder=_static_dir(), static_url_path="/static")
    app.config["MAX_CONTENT_LENGTH"] = 6 * 1024 * 1024
    subs = SubtitleIndex()
    lib = Library(subs)
    media = Media()
    posters = Posters(lib, media)
    app.services = {"lib": lib, "subs": subs, "media": media, "posters": posters}
    cache = {}

    def kick(refresh=False):
        posters.schedule(lib.scan(), refresh=refresh)

    def pub(m):
        st, ver = posters.state(m)
        info = posters.info(m["id"])
        # The movie's main genre (from the online pick) is its category; the folder is only the fallback.
        genres = posters.genres(m["id"])
        main = genres[0] if genres else None
        return {"id": m["id"], "stable_id": m.get("stable_id", m["id"]), "name": m["name"], "title": m["title"], "year": m["year"],
                "path": m["path"], "ext": m["ext"], "size": m["size"], "size_str": m["size_str"], "folder": m["folder"],
                "cat": main.lower() if main else m["cat"], "category": main or m["category"], "genres": genres, "added": m["added"], "poster": st, "pv": ver, "subs": m.get("subs", 0), "dur": info.get("dur")}

    def _int(v):
        try:
            return int(v)
        except (TypeError, ValueError):
            return None

    def is_local():
        return request.remote_addr in ("127.0.0.1", "::1")

    # ------------------------------------------------------------------ pages
    @app.after_request
    def headers(resp):
        resp.headers["X-Content-Type-Options"] = "nosniff"
        if request.path.startswith("/api/"):
            resp.headers["Cache-Control"] = "no-store"
        return resp

    @app.route("/")
    def index():
        r = send_from_directory(app.static_folder, "index.html")
        r.headers["Cache-Control"] = "no-cache"
        return r

    # ------------------------------------------------------------------ api
    @app.route("/api/ping")
    def ping():
        """Cheap liveness check that does NOT scan the library."""
        return jsonify({"name": "LocalFlix", "version": VERSION})

    def _prog_db():
        os.makedirs(cfg.data_dir, exist_ok=True)
        db_path = os.path.join(cfg.data_dir, "progress.db")
        conn = sqlite3.connect(db_path)
        conn.execute("""
            CREATE TABLE IF NOT EXISTS progress (
                stable_key TEXT PRIMARY KEY,
                seconds REAL,
                duration REAL,
                watched INTEGER,
                updated_at INTEGER
            )
        """)
        return conn

    @app.route("/api/progress")
    def get_progress():
        try:
            with _prog_db() as conn:
                rows = conn.execute("SELECT stable_key, seconds, duration, watched, updated_at FROM progress").fetchall()
            return jsonify([{"id": r[0], "t": r[1], "d": r[2], "w": bool(r[3]), "ts": r[4]} for r in rows])
        except Exception:
            return jsonify([])

    @app.route("/api/progress", methods=["POST"])
    def set_progress():
        body = request.get_json(silent=True) or {}
        key = str(body.get("id", "")).strip()[:64]
        if not key:
            abort(400)
        secs = float(body.get("seconds", 0.0))
        dur = float(body.get("duration", 0.0))
        watched = 1 if body.get("watched") else 0
        ts = int(body.get("updatedAt", time.time() * 1000))
        try:
            with _prog_db() as conn:
                conn.execute("""
                    INSERT INTO progress (stable_key, seconds, duration, watched, updated_at)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT(stable_key) DO UPDATE SET
                        seconds=excluded.seconds,
                        duration=excluded.duration,
                        watched=excluded.watched,
                        updated_at=CASE WHEN excluded.updated_at >= progress.updated_at THEN excluded.updated_at ELSE progress.updated_at END
                """, (key, secs, dur, watched, ts))
            return jsonify({"ok": True})
        except Exception as e:
            return jsonify({"ok": False, "error": str(e)}), 500

    @app.route("/api/info")
    def info():
        movies = lib.scan()
        return jsonify({"name": "LocalFlix", "version": VERSION, "count": len(movies),
                        "movies_dir": cfg.movies_dir if is_local() else "", "movies_dir_ok": os.path.isdir(cfg.movies_dir),
                        "subtitle_files": len(subs.entries), "ffmpeg": media.available,
                        "admin": is_local() or cfg.allow_remote_admin, "poster_picker": True, "subtitle_sync": bool(media.ffmpeg and sync.find()), "online_subtitles": any(online_subs.keys(cfg)),
                        "poster_pending": posters.pending_count()})

    @app.route("/api/movies")
    def movies():
        ms = lib.scan()
        kick()
        return jsonify([pub(m) for m in ms])

    @app.route("/api/movies/<mid>")
    def movie(mid):
        m = lib.get(mid)
        if not m:
            abort(404)
        idx = {}
        tracks = [{"id": e["id"], "label": track_label(e, idx), "ext": e["ext"], "lang": e["lang"], "name": e["name"]}
                  for e in subs.match(m)]
        probe = media.probe(m["full"]) if media.ffprobe else None
        if probe:
            probe = {k: v for k, v in probe.items() if k != "streams"}
        d = pub(m)
        d.update({"tracks": tracks, "probe": probe, "overview": posters.overview(mid),
                  "dur": (probe or {}).get("duration") or d["dur"]})
        sibs = [x for x in lib.scan() if x["folder"] == m["folder"] and x["id"] != mid]
        key = lambda x: x["name"].lower()
        nxt = [x for x in sorted(sibs + [m], key=key)]
        i = nxt.index(m)
        d["next"] = nxt[i + 1]["id"] if m["folder"] and i + 1 < len(nxt) else None
        return jsonify(d)

    @app.route("/poster/<mid>")
    def poster(mid):
        mid = re.sub(r"[^0-9a-f]", "", mid)
        w = request.args.get("w", type=int)
        p = posters.thumb(mid, w) if w else posters.path(mid)
        if not p:
            abort(404)
        r = send_file(p, conditional=True, max_age=86400)
        return r

    # ------------------------------------------------------------------ poster picker (same routes as the app servers)
    def need_admin():
        if not (is_local() or cfg.allow_remote_admin):
            abort(403)

    def movie_or_404(mid):
        m = lib.get(re.sub(r"[^0-9a-f]", "", mid))
        if not m:
            abort(404)
        return m

    @app.route("/api/poster-search/<mid>")
    def poster_search(mid):
        need_admin()
        m = movie_or_404(mid)
        q = (request.args.get("q") or "").strip()
        found, error = online.search(q or m["title"], None if q else m["year"], cfg.get("tmdb_key"))
        return jsonify({"query": q or m["title"], "results": found, "error": error})

    @app.route("/api/poster-frames/<mid>")
    def poster_frames(mid):
        m = movie_or_404(mid)
        return jsonify({"frames": [{"n": n, "url": f"/api/poster-frame/{m['id']}/{n}"} for n in posters.frames(m)]})

    @app.route("/api/poster-frame/<mid>/<int:n>")
    def poster_frame(mid, n):
        p = posters.frame_path(movie_or_404(mid)["id"], n)
        if not p:
            abort(404)
        return send_file(p, mimetype="image/jpeg", max_age=3600)

    @app.route("/api/poster-upload/<mid>", methods=["POST"])
    def poster_upload(mid):
        need_admin()
        m = movie_or_404(mid)
        data = request.files["file"].read() if "file" in request.files else request.get_data()
        if len(data) > 8 * 1024 * 1024 or not posters.set_custom(m["id"], data):
            return jsonify({"error": "That file is not a picture."}), 400
        return jsonify({"ok": True})

    @app.route("/api/poster/<mid>", methods=["POST"])
    def poster_set(mid):
        need_admin()
        m = movie_or_404(mid)
        b = request.get_json(silent=True) or {}
        if b.get("reset"):
            posters.reset(m["id"], m)
            return jsonify({"ok": True})
        if "frame" in b:
            p = posters.frame_path(m["id"], _int(b["frame"]) if _int(b["frame"]) is not None else -1)
            data = open(p, "rb").read() if p else b""
            if posters.set_custom(m["id"], data):
                return jsonify({"ok": True})
            return jsonify({"error": "That frame is not available any more."}), 400
        if b.get("url"):
            try:
                data = online.download_image(str(b["url"]))
            except Exception as e:
                return jsonify({"error": f"Could not download: {e}"}), 400
            if not posters.set_custom(m["id"], data):
                return jsonify({"error": "That link is not a picture."}), 400
            posters.set_details(m["id"], b.get("overview"), b.get("genres") if isinstance(b.get("genres"), list) else [])
            return jsonify({"ok": True})
        return jsonify({"error": "Nothing to set."}), 400

    _last_rescan = [0.0]

    @app.route("/api/rescan", methods=["POST"])
    def rescan():
        now = time.time()
        # Rate-limit to at most once every 10 seconds to avoid library-walk storms
        if now - _last_rescan[0] < 10.0:
            return jsonify({"count": len(lib._movies), "throttled": True})
        _last_rescan[0] = now
        lib.scan(force=True)
        kick()
        return jsonify({"count": len(lib._movies)})

    @app.route("/api/refresh-posters", methods=["POST"])
    def refresh_posters():
        if not (is_local() or cfg.allow_remote_admin):
            abort(403)
        posters.schedule(lib.scan(force=True), refresh=True)
        return jsonify({"queued": posters.pending_count()})

    @app.route("/api/settings", methods=["GET", "POST"])
    def settings():
        can = is_local() or cfg.allow_remote_admin
        if request.method == "POST":
            if not can:
                abort(403)
            body = request.get_json(silent=True) or {}
            for key in ("movies_dir", "subtitle_dir"):
                if key in body:
                    v = str(body[key]).strip().strip('"')
                    if v and not os.path.isdir(v):
                        return jsonify({"error": f"That folder does not exist: {v}"}), 400
                    cfg.set(key, v)
            lib.scan(force=True)
            kick(refresh=True)
        return jsonify({"can_edit": can, "movies_dir": cfg.movies_dir if can else "",
                        "subtitle_dir": cfg.get("subtitle_dir") if can else ""})

    # ------------------------------------------------------------------ media
    @app.route("/media/<mid>")
    def media_file(mid):
        m = lib.get(mid)
        if not m or not os.path.isfile(m["full"]):
            abort(404)
        return send_file(m["full"], mimetype=MIMES.get(os.path.splitext(m["full"])[1].lower(), "application/octet-stream"),
                         conditional=True, max_age=0)

    @app.route("/stream/<path:rel>")  # kept so the original TV app keeps working
    def legacy_stream(rel):
        m = lib.by_path(rel.replace("\\", "/"))
        if not m:
            abort(404)
        return media_file(m["id"])

    @app.route("/transcode/<mid>")
    def transcode(mid):
        m = lib.get(mid)
        if not m or not media.available:
            abort(404)
        try:
            start = max(0.0, float(request.args.get("start", 0)))
            audio = max(0, int(request.args.get("audio", 0)))
            copy_video = request.args.get("video_copy", "0") in ("1", "true")
        except ValueError:
            abort(400)
        proc = subprocess.Popen(media.transcode_cmd(m["full"], start, audio, copy_video=copy_video), stdout=subprocess.PIPE,
                                stderr=subprocess.DEVNULL, creationflags=NOWIN)

        def gen():
            try:
                while True:
                    chunk = proc.stdout.read(65536)
                    if not chunk:
                        break
                    yield chunk
            finally:
                try:
                    proc.kill()
                except Exception:
                    pass
        return Response(gen(), mimetype="video/mp4", headers={"Cache-Control": "no-store"})

    # ------------------------------------------------------------------ subtitles
    def cues_for(sid):
        if sid in cache:
            return cache[sid]
        e = subs.find(sid)
        if not e:
            abort(404)
        try:
            with open(e["full"], "rb") as fh:
                cues = parse_subtitles(fh.read(), e["ext"])
        except OSError:
            abort(404)
        cache[sid] = cues
        return cues

    @app.route("/api/subtitle/<sid>")
    def subtitle_json(sid):
        return jsonify({"cues": cues_for(sid)})

    @app.route("/api/subtitle/<sid>.vtt")
    def subtitle_vtt(sid):
        return Response(to_vtt(cues_for(sid)), mimetype="text/vtt; charset=utf-8")

    def embedded(mid, n):
        m = lib.get(mid)
        if not m:
            abort(404)
        key = f"emb:{mid}:{n}"
        if key not in cache:
            raw = media.embedded_sub_vtt(m["full"], n)
            if not raw:
                abort(404)
            cache[key] = parse_subtitles(raw, "srt")
        return cache[key]

    @app.route("/api/embedded-subtitle/<mid>/<int:n>")
    def embedded_json(mid, n):
        return jsonify({"cues": embedded(mid, n)})

    @app.route("/api/embedded-subtitle/<mid>/<int:n>.vtt")
    def embedded_vtt(mid, n):
        return Response(to_vtt(embedded(mid, n)), mimetype="text/vtt; charset=utf-8")

    @app.route("/api/subtitle-library")
    def sub_library():
        q = (request.args.get("q") or "").lower()
        out = [{"id": e["id"], "name": e["name"], "ext": e["ext"], "lang": e["lang"]} for e in subs.entries
               if not q or q in e["name"].lower()]
        out.sort(key=lambda e: e["name"].lower())
        return jsonify(out[:300])

    def tracks_of(m):
        idx = {}
        return [{"id": e["id"], "label": track_label(e, idx), "ext": e["ext"], "lang": e["lang"], "name": e["name"]}
                for e in subs.match(m)]

    @app.route("/api/subtitle-online/<mid>", methods=["GET", "POST"])
    def sub_online(mid):
        m = lib.get(mid)
        if not m:
            return jsonify({"error": "Unknown movie."}), 400
        if not any(online_subs.keys(cfg)):
            return jsonify({"error": "This server has no subtitle service key."}), 400
        if request.method == "POST":
            body = request.get_json(silent=True) or {}
            try:
                name, data = online_subs.download(cfg, str(body.get("provider")), str(body.get("id")),
                                                  str(body.get("release") or ""), str(body.get("lang") or ""))
                d = os.path.join(cfg.data_dir, "uploaded_subs", mid)
                os.makedirs(d, exist_ok=True)
                with open(os.path.join(d, name), "wb") as f:
                    f.write(data)
            except Exception as e:
                return jsonify({"error": str(e) or "Download failed."}), 500
            lib.scan(force=True)
            return jsonify({"saved": name, "tracks": tracks_of(m)})
        q = (request.args.get("q") or "").strip()
        lang = request.args.get("lang") or "en"
        if not re.fullmatch(r"[a-z]{2,3}", lang):
            lang = "en"
        results, failed = online_subs.search(cfg, q or online.search_title(m["title"]), None if q else m["year"], lang)
        return jsonify({"results": results, "failed": failed})

    @app.route("/api/subtitle-sync/<mid>/<sid>", methods=["POST"])
    def sub_sync(mid, sid):
        m = lib.get(mid)
        entry = next((e for e in subs.entries if e["id"] == sid), None)
        if not m or not entry:
            return jsonify({"error": "Choose a subtitle file first."}), 400
        zsync = sync.find()
        if not (media.ffmpeg and zsync):
            return jsonify({"error": "This server can't sync subtitles."}), 400
        try:
            fitted, parts, missing = sync.run(media.ffmpeg, zsync, m["full"], cues_for(sid))
            stem = os.path.splitext(entry["name"])[0]
            name = (stem[:-7] if stem.endswith(".synced") else stem) + ".synced.vtt"
            d = os.path.join(cfg.data_dir, "uploaded_subs", mid)
            os.makedirs(d, exist_ok=True)
            with open(os.path.join(d, name), "w", encoding="utf-8", newline="\n") as f:
                f.write(to_vtt(fitted))
        except Exception as e:
            return jsonify({"error": str(e) or "Couldn't listen to this video's sound."}), 422 if isinstance(e, ValueError) else 500
        cache.clear()
        lib.scan(force=True)
        return jsonify({"saved": name, "parts": parts, "missing": missing, "tracks": tracks_of(m)})

    @app.route("/api/subtitle-upload/<mid>", methods=["POST"])
    def sub_upload(mid):
        m = lib.get(mid)
        f = request.files.get("file")
        if not m or not f:
            abort(400)
        name = re.sub(r"[^A-Za-z0-9._ -]", "_", os.path.basename(f.filename or "subtitle.srt"))
        if os.path.splitext(name)[1].lower() not in SUB_EXTS:
            return jsonify({"error": "Use an .srt, .vtt, .ass, .ssa or .sub file."}), 400
        d = os.path.join(cfg.data_dir, "uploaded_subs", mid)
        os.makedirs(d, exist_ok=True)
        f.save(os.path.join(d, name))
        lib.scan(force=True)
        return jsonify({"tracks": tracks_of(m)})

    return app
