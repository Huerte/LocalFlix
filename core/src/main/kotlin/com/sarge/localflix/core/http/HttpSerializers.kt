package com.sarge.localflix.core.http

import com.sarge.localflix.core.domain.Cue
import com.sarge.localflix.core.domain.MediaProbe
import com.sarge.localflix.core.domain.MovieItem
import com.sarge.localflix.core.parser.Subtitles
import com.sarge.localflix.core.service.LibraryCatalog
import com.sarge.localflix.core.service.PosterRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.FilterInputStream
import java.io.InputStream
import java.util.Locale

/**
 * Shared JSON builders and bounded byte stream for HTTP Range responses.
 */
object HttpSerializers {
    val VIDEO_MIMES = mapOf(
        "mkv" to "video/x-matroska",
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "webm" to "video/webm",
        "avi" to "video/x-msvideo",
        "mov" to "video/quicktime",
        "ts" to "video/mp2t",
        "ogv" to "video/ogg",
        "wmv" to "video/x-ms-wmv",
        "flv" to "video/x-flv",
        "mpg" to "video/mpeg",
        "mpeg" to "video/mpeg",
        "3gp" to "video/3gpp",
    )

    val ASSET_MIMES = mapOf(
        "html" to "text/html; charset=utf-8",
        "css" to "text/css; charset=utf-8",
        "js" to "application/javascript; charset=utf-8",
        "svg" to "image/svg+xml",
        "png" to "image/png",
        "ico" to "image/x-icon",
    )

    fun moviePublicJson(movie: MovieItem, posters: PosterRepository, durationOverride: Double? = null): JSONObject {
        val (posterState, posterVer) = posters.state(movie)
        val dur = durationOverride ?: posters.duration(movie.id)
        // The movie's main genre (from the online pick) is its category; the folder is only the fallback.
        val genres = posters.genres(movie.id)
        val main = genres.firstOrNull()
        return JSONObject()
            .put("id", movie.id)
            .put("stable_id", movie.id)
            .put("name", movie.name)
            .put("title", movie.title)
            .put("year", movie.year ?: JSONObject.NULL)
            .put("path", movie.path)
            .put("ext", movie.ext)
            .put("size", movie.size)
            .put("size_str", LibraryCatalog.humanSize(movie.size))
            .put("folder", movie.folder)
            .put("cat", if (main != null) main.lowercase(Locale.ROOT) else movie.cat)
            .put("category", main ?: movie.category)
            .put("genres", JSONArray(genres))
            .put("added", movie.added)
            .put("poster", posterState)
            .put("pv", posterVer)
            .put("subs", movie.subs)
            .put("dur", dur ?: JSONObject.NULL)
    }

    fun tracksJson(movie: MovieItem, catalog: LibraryCatalog): JSONArray {
        val list = catalog.subsFor(movie)
        val labels = Subtitles.labels(list)
        val arr = JSONArray()
        list.forEachIndexed { idx, entry ->
            arr.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("label", labels[idx])
                    .put("ext", entry.ext)
                    .put("lang", entry.lang)
                    .put("name", entry.name),
            )
        }
        return arr
    }

    fun probeJson(probe: MediaProbe?): Any {
        if (probe == null) return JSONObject.NULL
        val audioArr = JSONArray()
        probe.audio.forEach { a ->
            audioArr.put(
                JSONObject()
                    .put("n", a.index)
                    .put("codec", a.codec ?: JSONObject.NULL)
                    .put("lang", a.lang)
                    .put("title", a.title)
                    .put("ch", a.channels ?: JSONObject.NULL),
            )
        }
        val subArr = JSONArray()
        probe.subs.forEach { s ->
            subArr.put(
                JSONObject()
                    .put("n", s.index)
                    .put("codec", s.codec ?: JSONObject.NULL)
                    .put("lang", s.lang)
                    .put("title", s.title),
            )
        }
        val videoObj = probe.video?.let { v ->
            JSONObject()
                .put("codec", v.codec ?: JSONObject.NULL)
                .put("w", v.width ?: JSONObject.NULL)
                .put("h", v.height ?: JSONObject.NULL)
        } ?: JSONObject.NULL
        return JSONObject()
            .put("duration", probe.duration ?: JSONObject.NULL)
            .put("video", videoObj)
            .put("audio", audioArr)
            .put("subs", subArr)
    }

    fun cuesJson(cues: List<Cue>): JSONObject {
        val arr = JSONArray()
        cues.forEach { c -> arr.put(JSONArray().put(c.start).put(c.end).put(c.text)) }
        return JSONObject().put("cues", arr)
    }
}

class BoundedInputStream(inp: InputStream, private var remaining: Long) : FilterInputStream(inp) {
    override fun read(): Int {
        if (remaining <= 0) return -1
        return super.read().also { if (it >= 0) remaining-- }
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (remaining <= 0) return -1
        val count = super.read(b, off, minOf(len.toLong(), remaining).toInt())
        if (count > 0) remaining -= count
        return count
    }
}

