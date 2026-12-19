package com.sarge.localflix.server

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class Candidate(val source: String, val label: String, val thumb: String, val full: String)

/**
 * Online poster lookup. It never runs by itself: only when the user opens the poster picker and looks at the
 * results, so a wrong guess can never end up on a card. The IMDb search feed needs no key. TMDB gives more results with a free key.
 */
object Online {
    private const val UA = "LocalFlixServer/0.1"

    fun search(title: String, year: Int?, tmdbKey: String?): Pair<List<Candidate>, String?> {
        val out = ArrayList<Candidate>()
        var error: String? = null
        if (!tmdbKey.isNullOrBlank()) {
            try { out += tmdb(title, year, tmdbKey.trim()) } catch (e: Exception) { error = "TMDB: ${e.message}" }
        }
        try { out += imdb(title, year) } catch (e: Exception) { if (out.isEmpty()) error = (error?.plus(". ") ?: "") + "Could not reach the internet." }
        return out to error
    }

    /**
     * IMDb's public search-box feed: no key, but unofficial, so it may change one day. If it stops working the picker
     * simply shows no matches and the other options (frames, link, own picture, TMDB) still work.
     */
    private fun imdb(title: String, year: Int?): List<Candidate> {
        val q = title.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (q.isEmpty()) return emptyList()
        val items = JSONObject(String(get("https://v2.sg.media-imdb.com/suggestion/${q[0]}/${URLEncoder.encode(q, "UTF-8").replace("+", "%20")}.json")))
            .optJSONArray("d") ?: return emptyList()
        val list = ArrayList<Pair<Int, Candidate>>()
        for (i in 0 until items.length()) {
            val r = items.getJSONObject(i)
            val img = r.optJSONObject("i")?.optString("imageUrl").orEmpty()
            val kind = r.optString("qid")
            if (img.isEmpty() || kind !in setOf("movie", "tvMovie", "video", "tvMiniSeries")) continue
            val y = r.optInt("y", 0)
            val rank = (if (year != null && y == year) 0 else 4) + (if (kind == "movie") 0 else 2) + (if (i < 3) 0 else 1)
            val label = r.optString("l") + if (y > 0) " ($y)" else ""
            list += rank to Candidate("IMDb", label, img.replace("._V1_.", "._V1_UX300_."), img)
        }
        return list.sortedBy { it.first }.map { it.second }
    }

    private fun tmdb(title: String, year: Int?, key: String): List<Candidate> {
        fun query(withYear: Boolean): List<Candidate> {
            var url = "https://api.themoviedb.org/3/search/movie?include_adult=false&query=" + URLEncoder.encode(title, "UTF-8")
            if (withYear && year != null) url += "&year=$year"
            val bearer = key.length > 40
            if (!bearer) url += "&api_key=$key"
            val results = JSONObject(String(get(url, if (bearer) "Bearer $key" else null))).optJSONArray("results") ?: return emptyList()
            val out = ArrayList<Candidate>()
            for (i in 0 until results.length()) {
                val r = results.getJSONObject(i)
                val p = r.optString("poster_path")
                if (p.isEmpty() || p == "null") continue
                val y = r.optString("release_date").take(4)
                out += Candidate("TMDB", r.optString("title") + if (y.isNotEmpty()) " ($y)" else "",
                    "https://image.tmdb.org/t/p/w185$p", "https://image.tmdb.org/t/p/w500$p")
            }
            return out
        }
        return query(true).ifEmpty { query(false) }
    }

    /** Downloads an image (any http/https link) for the "paste a link" option. Capped at 8 MB. */
    fun download(link: String): ByteArray {
        val u = URL(link.trim())
        require(u.protocol == "http" || u.protocol == "https") { "Only http and https links work." }
        return get(u.toString(), max = 8 * 1024 * 1024)
    }

    private fun get(url: String, auth: String? = null, max: Int = 2 * 1024 * 1024): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 12000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", UA)
        if (auth != null) c.setRequestProperty("Authorization", auth)
        try {
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            val buf = java.io.ByteArrayOutputStream()
            c.inputStream.use { s ->
                val b = ByteArray(16 * 1024)
                while (true) {
                    val n = s.read(b)
                    if (n < 0) break
                    buf.write(b, 0, n)
                    if (buf.size() > max) throw java.io.IOException("File too large")
                }
            }
            return buf.toByteArray()
        } finally { c.disconnect() }
    }
}
