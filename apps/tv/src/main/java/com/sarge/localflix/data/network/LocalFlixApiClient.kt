package com.sarge.localflix.data.network

import com.sarge.localflix.AudioInfo
import com.sarge.localflix.Http
import com.sarge.localflix.SubTrack
import com.sarge.localflix.domain.model.MovieDetails
import com.sarge.localflix.domain.model.ServerInfo
import com.sarge.localflix.domain.model.TvMovie
import com.sarge.localflix.domain.model.WatchProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class LocalFlixApiClient {

    suspend fun pingServer(baseUrl: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val txt = Http.getText("$baseUrl/api/ping", 2500, 3500)
            JSONObject(txt).optString("name") == "LocalFlix"
        } catch (e: Exception) {
            try {
                val txt = Http.getText("$baseUrl/api/info", 2500, 4000)
                JSONObject(txt).optString("name") == "LocalFlix"
            } catch (e2: Exception) {
                false
            }
        }
    }

    suspend fun getServerInfo(baseUrl: String): ServerInfo = withContext(Dispatchers.IO) {
        val obj = JSONObject(Http.getText("$baseUrl/api/info", 4000, 6000))
        if (obj.optString("name") != "LocalFlix") {
            throw IOException("Unexpected server response")
        }
        ServerInfo(
            name = obj.optString("name", "LocalFlix"),
            version = obj.optString("version", ""),
            movieCount = obj.optInt("count", 0),
            ffmpegAvailable = obj.optBoolean("ffmpeg", false),
            posterPendingCount = obj.optInt("poster_pending", 0),
        )
    }

    suspend fun getMovies(baseUrl: String): List<TvMovie> = withContext(Dispatchers.IO) {
        val arr = JSONArray(Http.getText("$baseUrl/api/movies", 5000, 12_000))
        val out = ArrayList<TvMovie>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(parseMovie(o))
        }
        out
    }

    suspend fun getMovieDetails(baseUrl: String, movie: TvMovie): MovieDetails = withContext(Dispatchers.IO) {
        val o = JSONObject(Http.getText("$baseUrl/api/movies/${movie.id}", 4000, 8000))
        val parsedMovie = parseMovie(o)
        val probe = o.optJSONObject("probe")
        val videoObj = probe?.optJSONObject("video")
        val videoHeight = videoObj?.optInt("h", 0) ?: 0
        val dur = o.optDouble("dur", 0.0).takeIf { !it.isNaN() && it > 0.0 }
            ?: probe?.optDouble("duration", 0.0)?.takeIf { !it.isNaN() && it > 0.0 }
            ?: movie.durationSeconds

        val subs = ArrayList<SubTrack>()
        o.optJSONArray("tracks")?.let { tracksArr ->
            for (i in 0 until tracksArr.length()) {
                val t = tracksArr.getJSONObject(i)
                val sid = t.optString("id")
                if (sid.isNotEmpty()) {
                    subs.add(
                        SubTrack(
                            label = t.optString("label", "Subtitle ${i + 1}"),
                            lang = t.optString("lang", ""),
                            url = "$baseUrl/api/subtitle/$sid.vtt",
                        )
                    )
                }
            }
        }
        probe?.optJSONArray("subs")?.let { embArr ->
            var embIndex = 1
            for (i in 0 until embArr.length()) {
                val s = embArr.getJSONObject(i)
                val codec = s.optString("codec", "").lowercase(Locale.ROOT)
                if (codec in TEXT_SUB_CODECS) {
                    val n = s.optInt("n", i)
                    val lang = s.optString("lang", "")
                    val title = s.optString("title", "").ifEmpty {
                        displayLanguage(lang).ifEmpty { "Embedded ${embIndex++}" }
                    }
                    subs.add(
                        SubTrack(
                            label = title,
                            lang = lang,
                            url = "$baseUrl/api/embedded-subtitle/${movie.id}/$n.vtt",
                        )
                    )
                }
            }
        }

        val audioList = ArrayList<AudioInfo>()
        probe?.optJSONArray("audio")?.let { audioArr ->
            for (i in 0 until audioArr.length()) {
                val a = audioArr.getJSONObject(i)
                val n = a.optInt("n", i)
                val lang = a.optString("lang", "")
                val label = a.optString("title", "").ifEmpty {
                    displayLanguage(lang).ifEmpty { "Track ${n + 1}" }
                }
                audioList.add(
                    AudioInfo(
                        n = n,
                        label = label,
                        codec = a.optString("codec", ""),
                        channels = a.optInt("ch", 0),
                    )
                )
            }
        }

        val nextId = if (o.isNull("next")) null else o.optString("next", "").ifEmpty { null }
        MovieDetails(
            movie = parsedMovie,
            overview = o.optString("overview", "").trim(),
            videoHeight = videoHeight,
            durationSeconds = dur,
            subtitles = subs,
            audioTracks = audioList,
            nextMovieId = nextId,
        )
    }

    suspend fun getProgressList(baseUrl: String): List<WatchProgress> = withContext(Dispatchers.IO) {
        val arr = JSONArray(Http.getText("$baseUrl/api/progress", 3500, 5000))
        val out = ArrayList<WatchProgress>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optString("id", "")
            if (id.isEmpty()) continue
            out.add(
                WatchProgress(
                    movieId = id,
                    positionSeconds = o.optDouble("t", 0.0).coerceAtLeast(0.0),
                    durationSeconds = o.optDouble("d", 0.0).coerceAtLeast(0.0),
                    watched = o.optBoolean("w", false),
                    updatedAtMs = o.optLong("ts", 0L),
                )
            )
        }
        out
    }

    suspend fun postProgress(baseUrl: String, progress: WatchProgress) = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("id", progress.movieId)
            .put("seconds", progress.positionSeconds)
            .put("duration", progress.durationSeconds)
            .put("watched", progress.watched)
            .put("updatedAt", progress.updatedAtMs)
            .toString()
        postJson("$baseUrl/api/progress", payload, 3500, 4000)
    }

    suspend fun postRescan(baseUrl: String): Int = withContext(Dispatchers.IO) {
        // Empty body on purpose: servers up to 3.0.0 never read it, which broke the request that followed.
        val res = postJson("$baseUrl/api/rescan", "", 5000, 60_000)
        JSONObject(res).optInt("count", 0)
    }

    private fun postJson(url: String, body: String, connectMs: Int, readMs: Int): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = connectMs
        conn.readTimeout = readMs
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        val bytes = body.toByteArray(Charsets.UTF_8)
        conn.setFixedLengthStreamingMode(bytes.size)
        try {
            conn.outputStream.use { it.write(bytes) }
            if (conn.responseCode !in 200..299) {
                throw IOException("HTTP ${conn.responseCode}")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseMovie(o: JSONObject): TvMovie {
        val genres = ArrayList<String>()
        o.optJSONArray("genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                val g = arr.optString(i, "").trim()
                if (g.isNotEmpty()) genres.add(g)
            }
        }
        val yearVal = if (o.isNull("year")) null else o.optInt("year", 0).takeIf { it > 0 }
        val durVal = if (o.isNull("dur")) 0.0 else o.optDouble("dur", 0.0).takeIf { !it.isNaN() && it > 0 } ?: 0.0
        return TvMovie(
            id = o.getString("id"),
            title = o.optString("title", o.optString("name", "Untitled")),
            year = yearVal,
            ext = o.optString("ext", "").uppercase(Locale.ROOT),
            sizeBytes = o.optLong("size", 0L),
            sizeDisplay = o.optString("size_str", ""),
            folder = o.optString("folder", ""),
            categoryId = o.optString("cat", "other").ifEmpty { "other" },
            categoryLabel = o.optString("category", "Other").ifEmpty { "Other" },
            genres = genres,
            addedEpochSec = o.optLong("added", 0L),
            posterReady = o.optString("poster") == "ready",
            posterPending = o.optString("poster") == "pending",
            posterVersion = o.optInt("pv", 0),
            subtitleCount = o.optInt("subs", 0),
            durationSeconds = durVal,
        )
    }

    private fun displayLanguage(code: String): String {
        if (code.isBlank()) return ""
        return try {
            Locale(code).getDisplayLanguage(Locale.ENGLISH).takeIf { it.isNotBlank() && it != code }
                ?: code.uppercase(Locale.ROOT)
        } catch (e: Exception) {
            code.uppercase(Locale.ROOT)
        }
    }

    companion object {
        private val TEXT_SUB_CODECS = setOf(
            "subrip", "srt", "ass", "ssa", "mov_text", "webvtt", "text", "subviewer"
        )
    }
}

