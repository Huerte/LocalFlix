package com.sarge.localflix.core.http

import com.sarge.localflix.core.domain.Cue
import com.sarge.localflix.core.domain.ServerConfigPort
import com.sarge.localflix.core.domain.TranscoderPort
import com.sarge.localflix.core.media.SyncNoMatch
import com.sarge.localflix.core.parser.Subtitles
import com.sarge.localflix.core.parser.TitleParser
import com.sarge.localflix.core.service.LibraryCatalog
import com.sarge.localflix.core.service.OnlinePosterClient
import com.sarge.localflix.core.service.OnlineSubtitleClient
import com.sarge.localflix.core.service.PosterRepository
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Poster and subtitle HTTP route handlers delegated by LocalFlixHttpServer.
 */
internal class PosterAndSubtitleRoutes(
    private val config: ServerConfigPort,
    private val catalog: LibraryCatalog,
    private val posters: PosterRepository,
    private val transcoder: TranscoderPort,
    private val cueCache: ConcurrentHashMap<String, List<Cue>>,
    private val isAdmin: (IHTTPSession) -> Boolean,
    private val readJsonBody: (IHTTPSession) -> JSONObject,
    private val online: OnlineSubtitleClient = OnlineSubtitleClient(),
) {
    val onlineSubtitlesReady: Boolean get() = online.isConfigured

    /** GET searches the online subtitle services; POST downloads one and keeps it with the movie. */
    fun onlineSubtitles(mid: String, s: IHTTPSession): Response {
        val m = catalog.get(mid) ?: return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "Unknown movie."))
        if (!online.isConfigured) return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "This server has no subtitle service key."))
        if (s.method == NanoHTTPD.Method.POST) {
            val body = readJsonBody(s)
            return try {
                val (name, bytes) = online.download(
                    body.optString("provider"), body.optString("id"), body.optString("release"), body.optString("lang"),
                )
                catalog.saveUpload(mid, name, bytes)
                cueCache.clear()
                json(Response.Status.OK, JSONObject().put("saved", name).put("tracks", HttpSerializers.tracksJson(m, catalog)))
            } catch (e: Exception) {
                json(Response.Status.INTERNAL_ERROR, JSONObject().put("error", e.message ?: "Download failed."))
            }
        }
        val query = s.parameters["q"]?.firstOrNull()?.trim().orEmpty()
        val lang = s.parameters["lang"]?.firstOrNull()?.takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "en"
        val found = online.search(query.ifEmpty { TitleParser.searchTitle(m.title) }, if (query.isEmpty()) m.year else null, lang)
        val hits = JSONArray()
        found.hits.forEach {
            hits.put(JSONObject().put("provider", it.provider).put("id", it.id).put("release", it.release).put("lang", it.lang)
                .put("label", it.label).put("downloads", it.downloads).put("hi", it.hearingImpaired))
        }
        return json(Response.Status.OK, JSONObject().put("results", hits).put("failed", JSONArray(found.failed)))
    }


    fun servePoster(rawId: String, s: IHTTPSession): Response {
        val id = rawId.replace(Regex("[^0-9a-f]"), "")
        val w = s.parameters["w"]?.firstOrNull()?.toIntOrNull()
        val f = (if (w != null) posters.thumb(id, w) else posters.file(id).takeIf { it.isFile }) ?: return notFound()
        return fileResponse(f, "image/jpeg")
    }

    fun posterSearch(id: String, s: IHTTPSession): Response {
        if (!isAdmin(s)) return json(Response.Status.FORBIDDEN, JSONObject())
        val m = catalog.get(id) ?: return notFound()
        val q = s.parameters["q"]?.firstOrNull()?.trim().orEmpty()
        val (found, error) = OnlinePosterClient.search(q.ifEmpty { m.title }, if (q.isEmpty()) m.year else null, config.tmdbKey)
        val arr = JSONArray()
        found.forEach { arr.put(JSONObject().put("src", it.source).put("label", it.label).put("thumb", it.thumb).put("full", it.full).put("overview", it.overview).put("genres", JSONArray(it.genres))) }
        return json(Response.Status.OK, JSONObject().put("query", q.ifEmpty { m.title }).put("results", arr).put("error", error ?: JSONObject.NULL))
    }

    fun posterFrames(id: String): Response {
        val m = catalog.get(id) ?: return notFound()
        val arr = JSONArray()
        posters.frames(m).forEach { f -> arr.put(JSONObject().put("n", f.nameWithoutExtension.toInt()).put("url", "/api/poster-frame/$id/${f.nameWithoutExtension}")) }
        return json(Response.Status.OK, JSONObject().put("frames", arr))
    }

    fun posterFrame(rest: String): Response {
        val parts = rest.split('/')
        val id = parts.getOrElse(0) { "" }.replace(Regex("[^0-9a-f]"), "")
        val n = parts.getOrElse(1) { "" }.toIntOrNull() ?: return notFound()
        val f = posters.frameFile(id, n)
        return if (f.isFile) fileResponse(f, "image/jpeg") else notFound()
    }

    fun posterSet(id: String, s: IHTTPSession): Response {
        if (!isAdmin(s)) return json(Response.Status.FORBIDDEN, JSONObject())
        if (catalog.get(id) == null) return notFound()
        val b = readJsonBody(s)
        return try {
            when {
                b.optBoolean("reset") -> {
                    posters.reset(id)
                    json(Response.Status.OK, JSONObject().put("ok", true))
                }
                b.has("frame") -> {
                    val f = posters.frameFile(id, b.getInt("frame"))
                    if (f.isFile && posters.setImage(id, f.readBytes(), byHand = true)) json(Response.Status.OK, JSONObject().put("ok", true))
                    else json(Response.Status.BAD_REQUEST, JSONObject().put("error", "That frame is not available any more."))
                }
                b.has("url") -> {
                    val bytes = OnlinePosterClient.downloadImage(b.getString("url"))
                    if (posters.setImage(id, bytes, byHand = true)) {
                        posters.setOverview(id, b.optString("overview"))
                        posters.setGenres(id, b.optJSONArray("genres")?.let { a -> (0 until a.length()).map { i -> a.optString(i) } })
                        json(Response.Status.OK, JSONObject().put("ok", true))
                    } else json(Response.Status.BAD_REQUEST, JSONObject().put("error", "That link is not a picture."))
                }
                else -> json(Response.Status.BAD_REQUEST, JSONObject().put("error", "Nothing to set."))
            }
        } catch (e: Exception) {
            json(Response.Status.BAD_REQUEST, JSONObject().put("error", "Could not download: ${e.message}"))
        }
    }

    fun posterUpload(id: String, s: IHTTPSession): Response {
        if (!isAdmin(s)) return json(Response.Status.FORBIDDEN, JSONObject())
        if (catalog.get(id) == null) return notFound()
        val files = HashMap<String, String>()
        s.parseBody(files)
        val tmp = files["file"]?.let(::File) ?: return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "No file received."))
        val ok = try {
            if (tmp.length() > 8 * 1024 * 1024) false else posters.setImage(id, tmp.readBytes(), byHand = true)
        } finally {
            tmp.delete()
        }
        return if (ok) json(Response.Status.OK, JSONObject().put("ok", true))
        else json(Response.Status.BAD_REQUEST, JSONObject().put("error", "That file is not a picture."))
    }

    fun subtitleLibrary(s: IHTTPSession): Response {
        val q = s.parameters["q"]?.firstOrNull()?.lowercase(Locale.ROOT).orEmpty()
        val out = JSONArray()
        catalog.subEntries
            .filter { q.isEmpty() || q in it.name.lowercase(Locale.ROOT) }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
            .take(300)
            .forEach { out.put(JSONObject().put("id", it.id).put("name", it.name).put("ext", it.ext).put("lang", it.lang)) }
        return NanoHTTPD.newFixedLengthResponse(Response.Status.OK, "application/json", out.toString()).also {
            it.addHeader("Cache-Control", "no-store")
        }
    }

    fun subtitleUpload(mid: String, s: IHTTPSession): Response {
        val m = catalog.get(mid) ?: return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "Unknown movie."))
        val files = HashMap<String, String>()
        s.parseBody(files)
        val tmp = files["file"]?.let(::File) ?: return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "No file received."))
        val sent = s.parameters["file"]?.firstOrNull() ?: "subtitle.srt"
        val cleanName = sent.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^A-Za-z0-9._ -]"), "_")
        val bytes = try {
            tmp.readBytes()
        } finally {
            tmp.delete()
        }
        if (cleanName.substringAfterLast('.', "").lowercase(Locale.ROOT) !in Subtitles.EXTS) {
            return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "Use an .srt, .vtt, .ass, .ssa or .sub file."))
        }
        if (bytes.size > 6 * 1024 * 1024) {
            return json(Response.Status.BAD_REQUEST, JSONObject().put("error", "That file is too big."))
        }
        catalog.saveUpload(mid, cleanName, bytes)
        cueCache.clear()
        return json(Response.Status.OK, JSONObject().put("tracks", HttpSerializers.tracksJson(m, catalog)))
    }

    /** POST fits one subtitle file to the speech in the movie and keeps the result beside it. */
    fun syncSubtitle(rest: String, s: IHTTPSession): Response {
        fun fail(status: Response.Status, why: String) = json(status, JSONObject().put("error", why))
        if (s.method != NanoHTTPD.Method.POST) return fail(Response.Status.BAD_REQUEST, "Send a POST.")
        val mid = rest.substringBefore('/')
        val m = catalog.get(mid) ?: return fail(Response.Status.BAD_REQUEST, "Unknown movie.")
        val entry = catalog.subtitle(rest.substringAfter('/')) ?: return fail(Response.Status.BAD_REQUEST, "Choose a subtitle file first.")
        if (!transcoder.canSyncSubtitles) return fail(Response.Status.BAD_REQUEST, "This server can't sync subtitles.")
        return try {
            val cues = Subtitles.parse(entry.open(), entry.ext)
            val done = transcoder.syncSubtitle(m, cues) ?: return fail(Response.Status.BAD_REQUEST, "This server can't sync subtitles.")
            val name = entry.name.substringBeforeLast('.').removeSuffix(".synced") + ".synced.vtt"
            catalog.saveUpload(mid, name, Subtitles.toVtt(done.cues).toByteArray())
            cueCache.clear()
            json(Response.Status.OK, JSONObject().put("saved", name).put("parts", done.parts).put("missing", done.missing)
                .put("tracks", HttpSerializers.tracksJson(m, catalog)))
        } catch (e: SyncNoMatch) {
            fail(Response.Status.BAD_REQUEST, e.message!!)
        } catch (e: Exception) {
            fail(Response.Status.INTERNAL_ERROR, e.message ?: "Couldn't listen to this video's sound.")
        }
    }

    fun serveSubtitle(rest: String): Response {
        val sid = rest.removeSuffix(".vtt")
        val cues = cueCache[sid] ?: run {
            val entry = catalog.subtitle(sid) ?: return notFound()
            val parsed = runCatching { Subtitles.parse(entry.open(), entry.ext) }.getOrNull() ?: return notFound()
            cueCache[sid] = parsed
            parsed
        }
        return if (rest.endsWith(".vtt")) NanoHTTPD.newFixedLengthResponse(Response.Status.OK, "text/vtt; charset=utf-8", Subtitles.toVtt(cues))
        else json(Response.Status.OK, HttpSerializers.cuesJson(cues))
    }

    fun serveEmbeddedSubtitle(rest: String): Response {
        val clean = rest.removeSuffix(".vtt")
        val parts = clean.split('/')
        val mid = parts.getOrElse(0) { "" }
        val trackIdx = parts.getOrElse(1) { "" }.toIntOrNull() ?: return notFound()
        val m = catalog.get(mid) ?: return notFound()
        val cacheKey = "emb:$mid:$trackIdx"
        val cues = cueCache[cacheKey] ?: run {
            val rawSrt = transcoder.extractEmbeddedSubSrt(m, trackIdx) ?: return notFound()
            val parsed = runCatching { Subtitles.parse(rawSrt, "srt") }.getOrNull() ?: return notFound()
            cueCache[cacheKey] = parsed
            parsed
        }
        return if (rest.endsWith(".vtt")) NanoHTTPD.newFixedLengthResponse(Response.Status.OK, "text/vtt; charset=utf-8", Subtitles.toVtt(cues))
        else json(Response.Status.OK, HttpSerializers.cuesJson(cues))
    }

    private fun fileResponse(f: File, mime: String): Response =
        NanoHTTPD.newChunkedResponse(Response.Status.OK, mime, f.inputStream()).also { it.addHeader("Cache-Control", "max-age=86400") }

    private fun json(st: Response.IStatus, o: JSONObject): Response =
        NanoHTTPD.newFixedLengthResponse(st, "application/json", o.toString()).also { it.addHeader("Cache-Control", "no-store") }

    private fun notFound(): Response =
        NanoHTTPD.newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found")
}

