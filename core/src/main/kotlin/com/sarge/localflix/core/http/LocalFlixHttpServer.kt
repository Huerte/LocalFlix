package com.sarge.localflix.core.http

import com.sarge.localflix.core.domain.Cue
import com.sarge.localflix.core.domain.LOCALFLIX_VERSION
import com.sarge.localflix.core.domain.NoOpTranscoder
import com.sarge.localflix.core.domain.ServerConfigPort
import com.sarge.localflix.core.domain.StaticAssetPort
import com.sarge.localflix.core.domain.StoragePort
import com.sarge.localflix.core.domain.TranscoderPort
import com.sarge.localflix.core.network.LanNetwork
import com.sarge.localflix.core.service.LibraryCatalog
import com.sarge.localflix.core.service.PosterRepository
import com.sarge.localflix.core.service.ProgressStore
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Unified HTTP API serving the web player, Android TV app, Android Phone UI, and Windows Desktop UI.
 */
class LocalFlixHttpServer(
    port: Int,
    host: String? = null,
    private val config: ServerConfigPort,
    private val storage: StoragePort,
    private val catalog: LibraryCatalog,
    private val posters: PosterRepository,
    private val progressStore: ProgressStore,
    private val assets: StaticAssetPort,
    private val transcoder: TranscoderPort = NoOpTranscoder,
) : NanoHTTPD(host, port) {

    private val cueCache = ConcurrentHashMap<String, List<Cue>>()
    @Volatile
    private var lastRescanMs: Long = 0L

    private val mediaRoutes = PosterAndSubtitleRoutes(
        config = config,
        catalog = catalog,
        posters = posters,
        transcoder = transcoder,
        cueCache = cueCache,
        isAdmin = ::isAdmin,
        readJsonBody = ::readJsonBody,
    )

    fun movieCount(): Int = catalog.all().size
    fun withSubtitlesCount(): Int = catalog.all().count { it.subs > 0 }

    fun forceRescan(): Int {
        cueCache.clear()
        val list = catalog.all(force = true)
        posters.schedule(list)
        return list.size
    }

    override fun serve(session: IHTTPSession): Response {
        val resp = try {
            route(session)
        } catch (e: Exception) {
            json(Response.Status.INTERNAL_ERROR, JSONObject().put("error", e.message ?: "error"))
        }
        resp.addHeader("X-Content-Type-Options", "nosniff")
        return resp
    }

    private fun route(s: IHTTPSession): Response {
        val path = s.uri
        val isGet = s.method == Method.GET || s.method == Method.HEAD
        return when {
            path == "/" -> serveAsset("static/index.html", noCache = true)
            path.startsWith("/static/") -> serveAsset(path.removePrefix("/"))
            path == "/api/ping" -> json(Response.Status.OK, JSONObject().put("name", "LocalFlix").put("version", LOCALFLIX_VERSION))
            path == "/api/info" -> info(s)
            path == "/api/movies" && isGet -> listMovies()
            path.startsWith("/api/movies/") -> movieDetail(path.removePrefix("/api/movies/"))
            path.startsWith("/media/") -> streamMedia(path.removePrefix("/media/"), s)
            path.startsWith("/stream/") -> legacyStream(path.removePrefix("/stream/"), s)
            path.startsWith("/transcode/") -> streamTranscode(path.removePrefix("/transcode/"), s)
            path.startsWith("/poster/") -> mediaRoutes.servePoster(path.removePrefix("/poster/"), s)
            path.startsWith("/api/poster-search/") -> mediaRoutes.posterSearch(path.removePrefix("/api/poster-search/"), s)
            path.startsWith("/api/poster-frames/") -> mediaRoutes.posterFrames(path.removePrefix("/api/poster-frames/"))
            path.startsWith("/api/poster-frame/") -> mediaRoutes.posterFrame(path.removePrefix("/api/poster-frame/"))
            path.startsWith("/api/poster-upload/") -> mediaRoutes.posterUpload(path.removePrefix("/api/poster-upload/"), s)
            path.startsWith("/api/poster/") -> mediaRoutes.posterSet(path.removePrefix("/api/poster/"), s)
            path == "/api/rescan" -> rescan(s)
            path == "/api/refresh-posters" -> refreshPosters(s)
            path == "/api/auto-posters" -> autoPosters(s)
            path == "/api/settings" -> settings(s)
            path == "/api/subtitle-library" -> mediaRoutes.subtitleLibrary(s)
            path.startsWith("/api/subtitle-online/") -> mediaRoutes.onlineSubtitles(path.removePrefix("/api/subtitle-online/"), s)
            path.startsWith("/api/subtitle-sync/") -> mediaRoutes.syncSubtitle(path.removePrefix("/api/subtitle-sync/"), s)
            path.startsWith("/api/subtitle-upload/") -> mediaRoutes.subtitleUpload(path.removePrefix("/api/subtitle-upload/"), s)
            path.startsWith("/api/subtitle/") -> mediaRoutes.serveSubtitle(path.removePrefix("/api/subtitle/"))
            path.startsWith("/api/embedded-subtitle/") -> mediaRoutes.serveEmbeddedSubtitle(path.removePrefix("/api/embedded-subtitle/"))
            path == "/api/progress" && s.method == Method.POST -> saveProgress(s)
            path == "/api/progress" -> jsonArr(progressStore.allJson())
            else -> notFound()
        }
    }

    private fun isLocal(s: IHTTPSession): Boolean {
        val ip = s.remoteIpAddress ?: return false
        return ip == "127.0.0.1" || ip == "::1" || ip.startsWith("0:0:0:0:0:0:0:1") || ip in LanNetwork.ipv4Addresses()
    }

    private fun isAdmin(s: IHTTPSession): Boolean = config.remoteAdmin || isLocal(s)

    private fun info(s: IHTTPSession): Response {
        val local = isLocal(s)
        val movies = catalog.all()
        return json(
            Response.Status.OK,
            JSONObject()
                .put("name", "LocalFlix")
                .put("version", LOCALFLIX_VERSION)
                .put("count", movies.size)
                .put("movies_dir", if (local) config.moviesDirDisplay else "")
                .put("movies_dir_ok", config.hasConfiguredFolder)
                .put("subtitle_files", catalog.subEntries.size)
                .put("ffmpeg", transcoder.isAvailable)
                .put("admin", isAdmin(s))
                .put("poster_picker", true)
                .put("subtitle_sync", transcoder.canSyncSubtitles)
                .put("online_subtitles", mediaRoutes.onlineSubtitlesReady)
                .put("poster_pending", posters.pendingCount()),
        )
    }

    private fun listMovies(): Response {
        val ms = catalog.all()
        posters.schedule(ms)
        val arr = JSONArray()
        ms.forEach { arr.put(HttpSerializers.moviePublicJson(it, posters)) }
        return jsonArr(arr)
    }

    private fun movieDetail(id: String): Response {
        val m = catalog.get(id) ?: return notFound()
        val sibs = catalog.all().filter { it.folder == m.folder }.sortedBy { it.name.lowercase(Locale.ROOT) }
        val next = if (m.folder.isNotEmpty()) sibs.getOrNull(sibs.indexOfFirst { it.id == id } + 1)?.id else null
        val probe = if (transcoder.isAvailable) transcoder.probe(m) else null
        val obj = HttpSerializers.moviePublicJson(m, posters, probe?.duration)
            .put("tracks", HttpSerializers.tracksJson(m, catalog))
            .put("probe", HttpSerializers.probeJson(probe))
            .put("overview", posters.overview(id))
            .put("next", next ?: JSONObject.NULL)
        return json(Response.Status.OK, obj)
    }

    private fun rescan(s: IHTTPSession): Response {
        // Read the body even though it is unused, or it corrupts the next request on this connection.
        if (s.method == Method.POST) s.parseBody(HashMap())
        val now = System.currentTimeMillis()
        if (now - lastRescanMs < 10_000L) {
            return json(Response.Status.OK, JSONObject().put("count", catalog.all().size).put("throttled", true))
        }
        lastRescanMs = now
        return json(Response.Status.OK, JSONObject().put("count", forceRescan()))
    }

    private fun refreshPosters(s: IHTTPSession): Response {
        if (s.method == Method.POST) s.parseBody(HashMap())
        if (!isAdmin(s)) return json(Response.Status.FORBIDDEN, JSONObject())
        posters.schedule(catalog.all(force = true), refresh = true)
        return json(Response.Status.OK, JSONObject().put("queued", posters.pendingCount()))
    }

    /** POST starts "find posters for all movies" (replace=1 includes chosen ones); GET says how far it is. */
    private fun autoPosters(s: IHTTPSession): Response {
        val start = s.method == Method.POST
        if (start) s.parseBody(HashMap())
        if (!isAdmin(s)) return json(Response.Status.FORBIDDEN, JSONObject())
        val queued = if (start) posters.pickAll(catalog.all(), s.parameters["replace"]?.firstOrNull() == "1") else 0
        val (left, found, missed) = posters.pickAllStatus()
        return json(Response.Status.OK, JSONObject().put("queued", queued).put("left", left).put("found", found).put("missed", missed).put("chosen", posters.chosenCount(catalog.all())))
    }

    private fun settings(s: IHTTPSession): Response {
        val canEdit = isAdmin(s) && config.canEditFoldersFromWeb
        if (s.method == Method.POST) {
            if (!canEdit) return json(Response.Status.FORBIDDEN, JSONObject())
            val body = readJsonBody(s)
            val moviesDir = if (body.has("movies_dir")) body.optString("movies_dir").trim().trim('"') else null
            val subDir = if (body.has("subtitle_dir")) body.optString("subtitle_dir").trim().trim('"') else null
            val err = config.updateFoldersFromWeb(moviesDir, subDir)
            if (err != null) return json(Response.Status.BAD_REQUEST, JSONObject().put("error", err))
            forceRescan()
        }
        return json(
            Response.Status.OK,
            JSONObject()
                .put("can_edit", canEdit)
                .put("movies_dir", if (canEdit) config.moviesDirDisplay else "")
                .put("subtitle_dir", if (canEdit) config.subtitleDirDisplay else ""),
        )
    }

    private fun legacyStream(relPath: String, s: IHTTPSession): Response {
        val m = catalog.byPath(relPath) ?: return notFound()
        return streamMedia(m.id, s)
    }

    private fun streamMedia(id: String, s: IHTTPSession): Response {
        val m = catalog.get(id) ?: return notFound()
        val probeOpened = storage.openRangeStream(m.storageKey, 0L) ?: return notFound()
        val total = probeOpened.totalSize
        runCatching { probeOpened.stream.close() }
        if (total <= 0L) return notFound()

        val rangeMatch = s.headers["range"]?.let { Regex("bytes=(\\d*)-(\\d*)").matchEntire(it.trim()) }
        var start = 0L
        var end = total - 1
        if (rangeMatch != null) {
            val a = rangeMatch.groupValues[1]
            val b = rangeMatch.groupValues[2]
            if (a.isEmpty() && b.isNotEmpty()) {
                start = maxOf(0L, total - (b.toLongOrNull() ?: 0L))
            } else {
                if (a.isNotEmpty()) start = a.toLongOrNull() ?: total
                if (b.isNotEmpty()) end = minOf(b.toLongOrNull() ?: (total - 1), total - 1)
            }
            if (start > end || start >= total) {
                return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "").apply {
                    addHeader("Content-Range", "bytes */$total")
                }
            }
        }
        val opened = storage.openRangeStream(m.storageKey, start) ?: return notFound()
        val len = end - start + 1
        val mime = HttpSerializers.VIDEO_MIMES[m.ext.lowercase(Locale.ROOT)] ?: "application/octet-stream"
        val status = if (rangeMatch != null) Response.Status.PARTIAL_CONTENT else Response.Status.OK
        return newFixedLengthResponse(status, mime, BoundedInputStream(opened.stream, len), len).apply {
            addHeader("Accept-Ranges", "bytes")
            if (rangeMatch != null) addHeader("Content-Range", "bytes $start-$end/$total")
        }
    }

    private fun streamTranscode(id: String, s: IHTTPSession): Response {
        val m = catalog.get(id) ?: return notFound()
        if (!transcoder.isAvailable) return notFound()
        val start = (s.parameters["start"]?.firstOrNull()?.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val audio = (s.parameters["audio"]?.firstOrNull()?.toIntOrNull() ?: 0).coerceAtLeast(0)
        val copyVideo = s.parameters["video_copy"]?.firstOrNull() in setOf("1", "true")
        val stream = transcoder.openTranscodeStream(m, start, audio, copyVideo) ?: return notFound()
        return newChunkedResponse(Response.Status.OK, "video/mp4", stream).apply {
            addHeader("Cache-Control", "no-store")
        }
    }

    private fun saveProgress(s: IHTTPSession): Response {
        val b = readJsonBody(s)
        val key = b.optString("id").trim().take(64)
        if (key.isEmpty()) return json(Response.Status.BAD_REQUEST, JSONObject())
        progressStore.save(
            key = key,
            seconds = b.optDouble("seconds", 0.0),
            duration = b.optDouble("duration", 0.0),
            watched = b.optBoolean("watched"),
            updatedAtMs = b.optLong("updatedAt", System.currentTimeMillis()),
        )
        return json(Response.Status.OK, JSONObject().put("ok", true))
    }

    private fun readJsonBody(s: IHTTPSession): JSONObject {
        val files = HashMap<String, String>()
        s.parseBody(files)
        return runCatching { JSONObject(files["postData"] ?: "{}") }.getOrElse { JSONObject() }
    }

    private fun serveAsset(name: String, noCache: Boolean = false): Response {
        if (".." in name || name.startsWith("/")) return notFound()
        val stream = assets.openAsset(name) ?: return notFound()
        val ext = name.substringAfterLast('.', "")
        return newChunkedResponse(Response.Status.OK, HttpSerializers.ASSET_MIMES[ext] ?: "application/octet-stream", stream).apply {
            if (noCache) addHeader("Cache-Control", "no-cache")
        }
    }

    private fun json(st: Response.IStatus, o: JSONObject): Response =
        newFixedLengthResponse(st, "application/json", o.toString()).also { it.addHeader("Cache-Control", "no-store") }

    private fun jsonArr(a: JSONArray): Response =
        newFixedLengthResponse(Response.Status.OK, "application/json", a.toString()).also { it.addHeader("Cache-Control", "no-store") }

    private fun notFound(): Response =
        newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found")
}
