package com.sarge.localflix.core.service

import com.sarge.localflix.core.domain.PosterCandidate
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * On-demand online poster search (IMDb suggestion feed + optional TMDB API key).
 * Only called when the user opens the poster picker so automatic guesses never overwrite local artwork.
 */
object OnlinePosterClient {
    private const val UA = "LocalFlixServer/2.3"

    fun search(title: String, year: Int?, tmdbKey: String?): Pair<List<PosterCandidate>, String?> {
        val out = ArrayList<PosterCandidate>()
        var error: String? = null
        if (!tmdbKey.isNullOrBlank()) {
            try {
                out += searchTmdb(title, year, tmdbKey.trim())
            } catch (e: Exception) {
                error = "TMDB: ${e.message}"
            }
        }
        try {
            out += searchImdb(title, year)
        } catch (_: Exception) {
            if (out.isEmpty()) error = (error?.plus(". ") ?: "") + "Could not reach the internet."
        }
        return out to error
    }

    private fun searchImdb(title: String, year: Int?): List<PosterCandidate> {
        val q = title.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (q.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(q, "UTF-8").replace("+", "%20")
        val payload = String(httpGet("https://v2.sg.media-imdb.com/suggestion/${q[0]}/$encoded.json"), Charsets.UTF_8)
        val items = JSONObject(payload).optJSONArray("d") ?: return emptyList()
        val ranked = ArrayList<Pair<Int, PosterCandidate>>()
        for (i in 0 until items.length()) {
            val r = items.getJSONObject(i)
            val img = r.optJSONObject("i")?.optString("imageUrl").orEmpty()
            val kind = r.optString("qid")
            if (img.isEmpty() || kind !in setOf("movie", "tvMovie", "video", "tvMiniSeries")) continue
            val y = r.optInt("y", 0)
            val rank = (if (year != null && y == year) 0 else 4) + (if (kind == "movie") 0 else 2) + (if (i < 3) 0 else 1)
            val label = r.optString("l") + if (y > 0) " ($y)" else ""
            ranked += rank to PosterCandidate("IMDb", label, img.replace("._V1_.", "._V1_UX300_."), img, r.optString("s").trim())
        }
        return ranked.sortedBy { it.first }.map { it.second }
    }

    private fun searchTmdb(title: String, year: Int?, key: String): List<PosterCandidate> {
        fun query(withYear: Boolean): List<PosterCandidate> {
            var url = "https://api.themoviedb.org/3/search/movie?include_adult=false&query=" + URLEncoder.encode(title, "UTF-8")
            if (withYear && year != null) url += "&year=$year"
            val bearer = key.length > 40
            if (!bearer) url += "&api_key=$key"
            val payload = String(httpGet(url, if (bearer) "Bearer $key" else null), Charsets.UTF_8)
            val results = JSONObject(payload).optJSONArray("results") ?: return emptyList()
            val out = ArrayList<PosterCandidate>()
            for (i in 0 until results.length()) {
                val r = results.getJSONObject(i)
                val path = r.optString("poster_path")
                if (path.isEmpty() || path == "null") continue
                val y = r.optString("release_date").take(4)
                val label = r.optString("title") + if (y.isNotEmpty()) " ($y)" else ""
                out += PosterCandidate("TMDB", label, "https://image.tmdb.org/t/p/w185$path", "https://image.tmdb.org/t/p/w500$path", r.optString("overview").trim())
            }
            return out
        }
        return query(true).ifEmpty { query(false) }
    }

    fun downloadImage(link: String): ByteArray {
        val u = java.net.URI(link.trim()).toURL()
        require(u.protocol == "http" || u.protocol == "https") { "Only http and https links work." }
        return httpGet(u.toString(), maxBytes = 8 * 1024 * 1024)
    }

    private fun httpGet(url: String, auth: String? = null, maxBytes: Int = 2 * 1024 * 1024): ByteArray {
        val conn = java.net.URI(url).toURL().openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 12000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", UA)
        if (auth != null) conn.setRequestProperty("Authorization", auth)
        try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            val buf = ByteArrayOutputStream()
            conn.inputStream.use { stream ->
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val read = stream.read(chunk)
                    if (read < 0) break
                    buf.write(chunk, 0, read)
                    if (buf.size() > maxBytes) throw IOException("File too large")
                }
            }
            return buf.toByteArray()
        } finally {
            conn.disconnect()
        }
    }
}

