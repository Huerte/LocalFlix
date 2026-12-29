package com.sarge.localflix.core.service

import com.sarge.localflix.core.domain.PosterCandidate
import com.sarge.localflix.core.parser.TitleParser
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Online poster search (IMDb suggestion feed + optional TMDB API key). The picker uses [search] on demand;
 * the automatic pipeline uses [bestTmdb] when a TMDB key is set, before falling back to local artwork.
 */
object OnlinePosterClient {
    private const val UA = "LocalFlixServer/2.3"

    /** TMDB's fixed movie genre ids, so one search call is enough (no extra request per movie). */
    private val TMDB_GENRES = mapOf(
        28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime", 99 to "Documentary",
        18 to "Drama", 10751 to "Family", 14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music",
        9648 to "Mystery", 10749 to "Romance", 878 to "Sci-Fi", 10770 to "TV Movie", 53 to "Thriller",
        10752 to "War", 37 to "Western",
    )

    /**
     * Searches for [title] without tags such as "Tagalog". If that finds nothing, words are dropped from the end one at
     * a time (never below two), so a name with extra text still gets the closest movies.
     */
    fun search(title: String, year: Int?, tmdbKey: String?): Pair<List<PosterCandidate>, String?> {
        var words = TitleParser.searchTitle(title).split(' ').filter { it.isNotBlank() }
        while (true) {
            val found = searchOnce(words.joinToString(" "), year, tmdbKey)
            if (found.first.isNotEmpty() || found.second != null || words.size <= 2) return found
            words = words.dropLast(1)
        }
    }

    /** The one search result whose name really is this movie's, or null. Used when no person is there to choose. */
    fun closest(title: String, year: Int?, tmdbKey: String?): PosterCandidate? {
        val (found, error) = search(title, year, tmdbKey)
        if (found.isEmpty() && error != null) throw IOException(error)
        return pickClosest(TitleParser.searchTitle(title), year, found)
    }

    internal fun pickClosest(title: String, year: Int?, found: List<PosterCandidate>): PosterCandidate? {
        fun norm(s: String) = s.lowercase().replace("&", " and ").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        val want = norm(title)
        val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        fun score(c: PosterCandidate): Int {
            val y = Regex("\\((\\d{4})\\)\\s*$").find(c.label)?.groupValues?.get(1)?.toInt()
            val name = norm(c.label.replace(Regex("\\s*\\(\\d{4}\\)\\s*$"), ""))
            val (short, long) = if (name.length < want.length) name to want else want to name
            val names = when {
                name == want -> 6
                short.contains(' ') && long.startsWith("$short ") -> 4
                // A one-word name with a subtitle ("Merantau Warrior") counts only as the service's first answer.
                c === found.first() && long.startsWith("$short ") -> 2
                else -> return 0
            }
            // A film that is not out yet is rarely the file on someone's disk.
            val unreleased = if (y != null && y > thisYear) 1 else 0
            return names - unreleased + if (year != null && y == year) 1 else 0
        }
        // maxByOrNull keeps the first of equals, so the service's own order decides a tie.
        return found.maxByOrNull(::score)?.takeIf { score(it) > 0 }
    }

    private fun searchOnce(title: String, year: Int?, tmdbKey: String?): Pair<List<PosterCandidate>, String?> {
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

    /**
     * The best TMDB match for a movie (first result with a poster), used by the automatic poster pipeline.
     * Throws when TMDB cannot be reached, returns null when it simply has no match.
     */
    fun bestTmdb(title: String, year: Int?, key: String): PosterCandidate? =
        searchTmdb(TitleParser.searchTitle(title), year, key.trim()).firstOrNull()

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
                val ids = r.optJSONArray("genre_ids")
                val genres = if (ids == null) emptyList() else (0 until ids.length()).mapNotNull { TMDB_GENRES[ids.optInt(it)] }
                out += PosterCandidate("TMDB", label, "https://image.tmdb.org/t/p/w185$path", "https://image.tmdb.org/t/p/w500$path", r.optString("overview").trim(), genres)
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

