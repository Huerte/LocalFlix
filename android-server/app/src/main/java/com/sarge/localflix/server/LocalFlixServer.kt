package com.sarge.localflix.server

import android.content.Context
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream

const val VERSION = "2.3.0"

/**
 * Same HTTP API as the Python server (server/lf/server.py), so the web interface and the TV app work unchanged.
 * This first version covers browsing, searching and playing. Posters, subtitles and conversion come next.
 */
class LocalFlixServer(private val ctx: Context, private val prefs: Prefs, port: Int) : NanoHTTPD(port) {
    private val lib = Library(ctx.contentResolver, prefs, ctx.filesDir)
    private val posters = Posters(ctx, lib)
    private val progressFile = File(ctx.filesDir, "progress.json")
    private val progress = HashMap<String, JSONObject>().also { m ->
        try {
            val arr = JSONArray(progressFile.readText())
            for (i in 0 until arr.length()) arr.getJSONObject(i).let { m[it.getString("id")] = it }
        } catch (_: Exception) {
        }
    }

    fun movieCount() = lib.all().size
    fun withSubtitles() = lib.all().count { it.subs > 0 }

    override fun serve(session: IHTTPSession): Response = try {
        route(session)
    } catch (e: Exception) {
        json(Response.Status.INTERNAL_ERROR, JSONObject().put("error", e.message ?: "error"))
    }

    private fun route(s: IHTTPSession): Response {
        val path = s.uri
        val get = s.method == Method.GET || s.method == Method.HEAD
        return when {
            path == "/" -> asset("static/index.html", noCache = true)
            path.startsWith("/static/") -> asset(path.removePrefix("/"))
            path == "/api/ping" -> json(Response.Status.OK, JSONObject().put("name", "LocalFlix").put("version", VERSION))
            path == "/api/info" -> info(s)
            path == "/api/movies" && get -> lib.all().let { ms -> posters.schedule(ms); JSONArray().also { a -> ms.forEach { a.put(pub(it)) } } }.let(::jsonArr)
            path.startsWith("/api/movies/") -> detail(path.removePrefix("/api/movies/"))
            path.startsWith("/media/") -> media(path.removePrefix("/media/"), s)
            path.startsWith("/poster/") -> poster(path.removePrefix("/poster/"), s)
            path.startsWith("/api/poster-search/") -> posterSearch(path.removePrefix("/api/poster-search/"), s)
            path.startsWith("/api/poster-frames/") -> posterFrames(path.removePrefix("/api/poster-frames/"))
            path.startsWith("/api/poster-frame/") -> posterFrame(path.removePrefix("/api/poster-frame/"))
            path.startsWith("/api/poster-upload/") -> posterUpload(path.removePrefix("/api/poster-upload/"), s)
            path.startsWith("/api/poster/") -> posterSet(path.removePrefix("/api/poster/"), s)
            path == "/api/rescan" -> { cueCache.clear(); json(Response.Status.OK, JSONObject().put("count", lib.all(force = true).size)) }
            path == "/api/refresh-posters" -> if (!isAdmin(s)) json(Response.Status.FORBIDDEN, JSONObject()) else { posters.schedule(lib.all(force = true), refresh = true); json(Response.Status.OK, JSONObject().put("queued", posters.pending())) }
            path == "/api/settings" -> json(Response.Status.OK, JSONObject().put("can_edit", false).put("movies_dir", "").put("subtitle_dir", ""))
            path == "/api/subtitle-library" -> subLibrary(s)
            path.startsWith("/api/subtitle-upload/") -> subUpload(path.removePrefix("/api/subtitle-upload/"), s)
            path.startsWith("/api/subtitle/") -> subtitle(path.removePrefix("/api/subtitle/"))
            path == "/api/progress" && s.method == Method.POST -> saveProgress(s)
            path == "/api/progress" -> jsonArr(JSONArray().also { a -> synchronized(progress) { progress.values.forEach { a.put(it) } } })
            else -> notFound()
        }
    }

    // ---- API
    private fun pub(m: Movie) = JSONObject()
        .put("id", m.id).put("stable_id", m.id).put("name", m.name).put("title", m.title)
        .put("year", m.year ?: JSONObject.NULL).put("path", m.path).put("ext", m.ext).put("size", m.size)
        .put("size_str", Library.humanSize(m.size)).put("folder", m.folder).put("cat", m.cat).put("category", m.category)
        .put("added", m.added).put("poster", posters.state(m).first).put("pv", posters.state(m).second).put("subs", m.subs).put("dur", posters.duration(m.id) ?: JSONObject.NULL)

    private fun info(s: IHTTPSession) = json(Response.Status.OK, JSONObject()
        .put("name", "LocalFlix").put("version", VERSION).put("count", lib.all().size)
        .put("movies_dir", "").put("movies_dir_ok", prefs.moviesTree != null || prefs.moviesPath != null).put("subtitle_files", lib.subEntries.size)
        .put("ffmpeg", false).put("admin", isAdmin(s)).put("poster_picker", true).put("poster_pending", posters.pending()))

    // ---- subtitles
    private val cueCache = java.util.concurrent.ConcurrentHashMap<String, List<Cue>>()

    private fun tracks(m: Movie): JSONArray {
        val list = lib.subsFor(m)
        val labels = Subtitles.labels(list)
        return JSONArray().also { a -> list.forEachIndexed { i, e -> a.put(JSONObject().put("id", e.id).put("label", labels[i]).put("ext", e.ext).put("lang", e.lang).put("name", e.name)) } }
    }

    private fun cues(sid: String): List<Cue>? {
        cueCache[sid]?.let { return it }
        val e = lib.subtitle(sid) ?: return null
        val c = try { Subtitles.parse(e.open(), e.ext) } catch (_: Exception) { return null }
        cueCache[sid] = c
        return c
    }

    private fun subtitle(rest: String): Response {
        val c = cues(rest.removeSuffix(".vtt")) ?: return notFound()
        if (rest.endsWith(".vtt")) return newFixedLengthResponse(Response.Status.OK, "text/vtt; charset=utf-8", Subtitles.toVtt(c))
        return json(Response.Status.OK, JSONObject().put("cues", JSONArray().also { a -> c.forEach { a.put(JSONArray().put(it.start).put(it.end).put(it.text)) } }))
    }

    private fun subLibrary(s: IHTTPSession): Response {
        val q = s.parameters["q"]?.firstOrNull()?.lowercase().orEmpty()
        val out = JSONArray()
        lib.subEntries.filter { q.isEmpty() || q in it.name.lowercase() }.sortedBy { it.name.lowercase() }.take(300)
            .forEach { out.put(JSONObject().put("id", it.id).put("name", it.name).put("ext", it.ext).put("lang", it.lang)) }
        return jsonArr(out)
    }

    private fun subUpload(mid: String, s: IHTTPSession): Response {
        val m = lib.get(mid) ?: return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "Unknown movie."))
        val files = HashMap<String, String>()
        s.parseBody(files)
        val tmp = files["file"]?.let { java.io.File(it) } ?: return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "No file received."))
        val sent = s.parameters["file"]?.firstOrNull() ?: "subtitle.srt"
        val name = sent.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^A-Za-z0-9._ -]"), "_")
        val bytes = try { tmp.readBytes() } finally { tmp.delete() }
        if (name.substringAfterLast('.', "").lowercase() !in Subtitles.EXTS)
            return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "Use an .srt, .vtt, .ass, .ssa or .sub file."))
        if (bytes.size > 6 * 1024 * 1024) return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "That file is too big."))
        lib.saveUpload(mid, name, bytes)
        cueCache.clear()
        return json(Response.Status.OK, JSONObject().put("tracks", tracks(m)))
    }

    // ---- posters
    /** This phone itself (browser on the phone, by localhost or by its own Wi-Fi address), or any device if the user allowed it. */
    private fun isAdmin(s: IHTTPSession): Boolean {
        val ip = s.remoteIpAddress ?: return false
        return prefs.remoteAdmin || ip == "127.0.0.1" || ip == "::1" || ip.startsWith("0:0:0:0:0:0:0:1") || ip in ServerService.addresses()
    }

    private fun fileResponse(f: java.io.File, mime: String) =
        newChunkedResponse(Response.Status.OK, mime, java.io.FileInputStream(f)).also { it.addHeader("Cache-Control", "max-age=86400") }

    private fun poster(rawId: String, s: IHTTPSession): Response {
        val id = rawId.replace(Regex("[^0-9a-f]"), "")
        val w = s.parameters["w"]?.firstOrNull()?.toIntOrNull()
        val f = (if (w != null) posters.thumb(id, w) else posters.file(id).takeIf { it.isFile }) ?: return notFound()
        return fileResponse(f, "image/jpeg")
    }

    private fun posterSearch(id: String, s: IHTTPSession): Response {
        if (!isAdmin(s)) return json(Response.Status.FORBIDDEN, JSONObject())
        val m = lib.get(id) ?: return notFound()
        val q = s.parameters["q"]?.firstOrNull()?.trim().orEmpty()
        val (found, error) = Online.search(q.ifEmpty { m.title }, if (q.isEmpty()) m.year else null, prefs.tmdbKey)
        val arr = JSONArray()
        found.forEach { arr.put(JSONObject().put("src", it.source).put("label", it.label).put("thumb", it.thumb).put("full", it.full)) }
        return json(Response.Status.OK, JSONObject().put("query", q.ifEmpty { m.title }).put("results", arr).put("error", error ?: JSONObject.NULL))
    }

    private fun posterFrames(id: String): Response {
        val m = lib.get(id) ?: return notFound()
        val arr = JSONArray()
        posters.frames(m).forEach { f -> arr.put(JSONObject().put("n", f.nameWithoutExtension.toInt()).put("url", "/api/poster-frame/$id/${f.nameWithoutExtension}")) }
        return json(Response.Status.OK, JSONObject().put("frames", arr))
    }

    private fun posterFrame(rest: String): Response {
        val (id, n) = rest.split('/').let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
        val f = posters.frameFile(id.replace(Regex("[^0-9a-f]"), ""), n.toIntOrNull() ?: return notFound())
        return if (f.isFile) fileResponse(f, "image/jpeg") else notFound()
    }

    private fun posterSet(id: String, s: IHTTPSession): Response {
        if (!isAdmin(s)) return json(Response.Status.FORBIDDEN, JSONObject())
        if (lib.get(id) == null) return notFound()
        val files = HashMap<String, String>()
        s.parseBody(files)
        val b = JSONObject(files["postData"] ?: "{}")
        return try {
            when {
                b.optBoolean("reset") -> { posters.reset(id); json(Response.Status.OK, JSONObject().put("ok", true)) }
                b.has("frame") -> {
                    val f = posters.frameFile(id, b.getInt("frame"))
                    if (f.isFile && posters.setImage(id, f.readBytes(), true)) json(Response.Status.OK, JSONObject().put("ok", true))
                    else json(Response.Status.BAD_REQUEST, JSONObject().put("error", "That frame is not available any more."))
                }
                b.has("url") -> {
                    val bytes = Online.download(b.getString("url"))
                    if (posters.setImage(id, bytes, true)) json(Response.Status.OK, JSONObject().put("ok", true))
                    else json(Response.Status.BAD_REQUEST, JSONObject().put("error", "That link is not a picture."))
                }
                else -> json(Response.Status.BAD_REQUEST, JSONObject().put("error", "Nothing to set."))
            }
        } catch (e: Exception) {
            json(Response.Status.BAD_REQUEST, JSONObject().put("error", "Could not download: ${e.message}"))
        }
    }

    private fun posterUpload(id: String, s: IHTTPSession): Response {
        if (!isAdmin(s)) return json(Response.Status.FORBIDDEN, JSONObject())
        if (lib.get(id) == null) return notFound()
        val files = HashMap<String, String>()
        s.parseBody(files)
        val tmp = files["file"]?.let { java.io.File(it) } ?: return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "No file received."))
        val ok = try { posters.setImage(id, tmp.readBytes(), true) } finally { tmp.delete() }
        return if (ok) json(Response.Status.OK, JSONObject().put("ok", true))
        else json(Response.Status.BAD_REQUEST, JSONObject().put("error", "That file is not a picture."))
    }

    private fun detail(id: String): Response {
        val m = lib.get(id) ?: return notFound()
        val sibs = lib.all().filter { it.folder == m.folder }.sortedBy { it.name.lowercase() }
        val next = if (m.folder.isNotEmpty()) sibs.getOrNull(sibs.indexOfFirst { it.id == id } + 1)?.id else null
        return json(Response.Status.OK, pub(m).put("tracks", tracks(m)).put("probe", JSONObject.NULL)
            .put("overview", "").put("next", next ?: JSONObject.NULL))
    }

    private fun saveProgress(s: IHTTPSession): Response {
        val files = HashMap<String, String>()
        s.parseBody(files)
        val b = JSONObject(files["postData"] ?: "{}")
        val key = b.optString("id").take(64)
        if (key.isEmpty()) return json(Response.Status.BAD_REQUEST, JSONObject())
        val row = JSONObject().put("id", key).put("t", b.optDouble("seconds", 0.0)).put("d", b.optDouble("duration", 0.0))
            .put("w", b.optBoolean("watched")).put("ts", b.optLong("updatedAt", System.currentTimeMillis()))
        synchronized(progress) {
            progress[key] = row
            progressFile.writeText(JSONArray(progress.values.toList()).toString())
        }
        return json(Response.Status.OK, JSONObject().put("ok", true))
    }

    // ---- video streaming with Range support (needed for seeking)
    private fun media(id: String, s: IHTTPSession): Response {
        val m = lib.get(id) ?: return notFound()
        val pfd = (if (m.file != null) android.os.ParcelFileDescriptor.open(m.file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            else ctx.contentResolver.openFileDescriptor(m.uri!!, "r")) ?: return notFound()
        val total = pfd.statSize
        val mime = MIMES[m.ext.lowercase()] ?: "application/octet-stream"
        val range = s.headers["range"]?.let { Regex("bytes=(\\d*)-(\\d*)").matchEntire(it.trim()) }
        var start = 0L
        var end = total - 1
        if (range != null) {
            val a = range.groupValues[1]
            val b = range.groupValues[2]
            if (a.isEmpty() && b.isNotEmpty()) start = maxOf(0L, total - b.toLong())
            else {
                if (a.isNotEmpty()) start = a.toLong()
                if (b.isNotEmpty()) end = minOf(b.toLong(), total - 1)
            }
            if (start > end || start >= total) {
                pfd.close()
                return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "").apply {
                    addHeader("Content-Range", "bytes */$total")
                }
            }
        }
        val len = end - start + 1
        val stream = java.io.FileInputStream(pfd.fileDescriptor).also { it.channel.position(start) }
        val body = object : FilterInputStream(Bounded(stream, len)) {
            override fun close() {
                try { super.close() } finally { pfd.close() }
            }
        }
        val status = if (range != null) Response.Status.PARTIAL_CONTENT else Response.Status.OK
        return newFixedLengthResponse(status, mime, body, len).apply {
            addHeader("Accept-Ranges", "bytes")
            if (range != null) addHeader("Content-Range", "bytes $start-$end/$total")
        }
    }

    private class Bounded(inp: InputStream, private var left: Long) : FilterInputStream(inp) {
        override fun read(): Int {
            if (left <= 0) return -1
            return super.read().also { if (it >= 0) left-- }
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = super.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) left -= n
            return n
        }
    }

    // ---- helpers
    private fun asset(name: String, noCache: Boolean = false): Response = try {
        val data = ctx.assets.open(name)
        val ext = name.substringAfterLast('.', "")
        newChunkedResponse(Response.Status.OK, ASSET_MIMES[ext] ?: "application/octet-stream", data).apply {
            if (noCache) addHeader("Cache-Control", "no-cache")
        }
    } catch (_: Exception) {
        notFound()
    }

    private fun json(st: Response.IStatus, o: JSONObject) = newFixedLengthResponse(st, "application/json", o.toString()).also { it.addHeader("Cache-Control", "no-store") }
    private fun jsonArr(a: JSONArray) = newFixedLengthResponse(Response.Status.OK, "application/json", a.toString()).also { it.addHeader("Cache-Control", "no-store") }
    private fun notFound() = newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found")

    companion object {
        val MIMES = mapOf("mkv" to "video/x-matroska", "mp4" to "video/mp4", "m4v" to "video/mp4", "webm" to "video/webm",
            "avi" to "video/x-msvideo", "mov" to "video/quicktime", "ts" to "video/mp2t", "ogv" to "video/ogg")
        val ASSET_MIMES = mapOf("html" to "text/html; charset=utf-8", "css" to "text/css; charset=utf-8",
            "js" to "application/javascript; charset=utf-8", "svg" to "image/svg+xml")
    }
}
