package com.sarge.localflix.core.service

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.Properties
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * Online subtitle search and download (OpenSubtitles.com, with SubSource beside it), the same two sources the TV app
 * uses. The server does the talking, so the keys never reach a web page.
 */
class OnlineSubtitleClient(
    private val openSubtitlesKey: String = key("OPENSUBTITLES_KEY", "opensubtitles"),
    private val subSourceKey: String = key("SUBSOURCE_KEY", "subsource"),
) {
    val isConfigured: Boolean get() = openSubtitlesKey.isNotBlank() || subSourceKey.isNotBlank()

    data class Hit(
        val provider: String, val id: String, val release: String, val lang: String,
        val label: String, val downloads: Int, val hearingImpaired: Boolean,
    )

    class Result(val hits: List<Hit>, val failed: List<String>)

    fun search(query: String, year: Int?, lang: String): Result {
        val pool = Executors.newFixedThreadPool(2)
        try {
            val jobs = listOfNotNull(
                if (openSubtitlesKey.isBlank()) null else "OpenSubtitles" to pool.submit(Callable { searchOpenSubtitles(query, year, lang) }),
                if (subSourceKey.isBlank()) null else "SubSource" to pool.submit(Callable { searchSubSource(query, year, lang) }),
            )
            val hits = ArrayList<Hit>()
            val failed = ArrayList<String>()
            for ((name, job) in jobs) runCatching { job.get() }.onSuccess { hits.addAll(it) }.onFailure { failed.add(name) }
            // Up to 25 of each, so a long OpenSubtitles list cannot hide the backup source.
            val best = hits.groupBy { it.provider }.values.flatMap { list -> list.sortedByDescending { it.downloads }.take(25) }
                .sortedWith(compareByDescending<Hit> { it.provider == OS }.thenByDescending { it.downloads })
            return Result(best, failed)
        } finally {
            pool.shutdown()
        }
    }

    /** Returns a safe file name and the subtitle bytes. [id] must be the number a search returned. */
    fun download(provider: String, id: String, release: String, lang: String): Pair<String, ByteArray> {
        require(id.isNotEmpty() && id.length <= 18 && id.all { it in '0'..'9' }) { "Bad subtitle id." }
        val (name, bytes) = if (provider == OS) {
            val body = JSONObject().put("file_id", id.toLong()).toString().toByteArray()
            val resp = JSONObject(String(fetch("https://api.opensubtitles.com/api/v1/download", osHeaders(), body), Charsets.UTF_8))
            val link = resp.optString("link")
            if (link.isBlank()) throw IOException(resp.optString("message").ifBlank { "OpenSubtitles gave no download link." })
            unpack(resp.optString("file_name").ifBlank { "$release.srt" }, fetch(link, mapOf("User-Agent" to AGENT)))
        } else {
            unpack("$release.srt", fetch("https://api.subsource.net/api/v1/subtitles/$id/download", ssHeaders()))
        }
        return safeName(name, lang) to bytes
    }

    private fun osHeaders() = mapOf("Api-Key" to openSubtitlesKey, "Accept" to "application/json", "User-Agent" to AGENT)
    private fun ssHeaders() = mapOf("X-API-Key" to subSourceKey, "Accept" to "application/json", "User-Agent" to AGENT)

    private fun searchOpenSubtitles(query: String, year: Int?, lang: String): List<Hit> {
        var url = "https://api.opensubtitles.com/api/v1/subtitles?query=" + enc(query)
        if (year != null && year > 1900) url += "&year=$year"
        if (lang != "all") url += "&languages=" + enc(lang)
        val data = JSONObject(String(fetch(url, osHeaders()), Charsets.UTF_8)).optJSONArray("data") ?: return emptyList()
        return data.objects().mapNotNull { item ->
            val a = item.optJSONObject("attributes") ?: return@mapNotNull null
            val file = a.optJSONArray("files")?.optJSONObject(0) ?: return@mapNotNull null
            val id = file.optLong("file_id", -1)
            if (id <= 0) return@mapNotNull null
            val code = a.optString("language", "en").lowercase(Locale.ROOT)
            val release = a.optString("release").ifBlank { file.optString("file_name").substringBeforeLast('.') }
            Hit(OS, id.toString(), release.ifBlank { "Subtitle $id" }, code, languageName(code),
                a.optInt("download_count"), a.optBoolean("hearing_impaired"))
        }
    }

    private fun searchSubSource(query: String, year: Int?, lang: String): List<Hit> {
        val found = JSONObject(String(fetch("https://api.subsource.net/api/v1/movies/search?searchType=text&q=" + enc(query), ssHeaders()), Charsets.UTF_8))
        val movies = (found.optJSONArray("data") ?: found.optJSONArray("results") ?: return emptyList()).objects()
            .filter { it.optLong("id", it.optLong("movieId", -1)) > 0 }
        val movie = movies.firstOrNull { year != null && it.optInt("year", it.optInt("releaseYear")) == year } ?: movies.firstOrNull() ?: return emptyList()
        var url = "https://api.subsource.net/api/v1/subtitles?movieId=" + movie.optLong("id", movie.optLong("movieId"))
        if (lang != "all") url += "&language=" + enc(languageName(lang).lowercase(Locale.ROOT))
        val json = JSONObject(String(fetch(url, ssHeaders()), Charsets.UTF_8))
        val subs = json.optJSONArray("data") ?: json.optJSONArray("subtitles") ?: return emptyList()
        return subs.objects().mapNotNull { s ->
            val id = s.optLong("id", s.optLong("subtitleId", -1))
            if (id <= 0) return@mapNotNull null
            val raw = s.optString("language", "english")
            val release = s.optJSONArray("releaseInfo")?.optString(0).orEmpty().ifBlank { s.optString("releaseName") }.ifBlank { "Subtitle $id" }
            Hit(SS, id.toString(), release, if (lang == "all") raw.take(2).lowercase(Locale.ROOT) else lang,
                raw.replaceFirstChar { it.titlecase(Locale.ROOT) }, s.optInt("downloadCount", s.optInt("downloads")), s.optBoolean("hearingImpaired"))
        }
    }

    companion object {
        const val OS = "OpenSubtitles"
        const val SS = "SubSource"
        private const val AGENT = "LocalFlixServer v3.0"
        private const val MAX = 5 * 1024 * 1024
        private val EXTS = setOf("srt", "vtt", "ass", "ssa", "sub")

        /** A key from the environment, else the one written into the build (see core/build.gradle). */
        private fun key(env: String, name: String): String {
            System.getenv(env)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            val props = Properties()
            OnlineSubtitleClient::class.java.getResourceAsStream("/localflix-subtitles.properties")?.use { props.load(it) }
            return props.getProperty(name, "").trim()
        }

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        private fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }

        private fun languageName(code: String): String =
            if (code == "tl" || code == "fil") "Tagalog"
            else Locale(code.take(2)).getDisplayLanguage(Locale.ENGLISH).ifBlank { code.uppercase(Locale.ROOT) }

        private fun fetch(url: String, headers: Map<String, String>, post: ByteArray? = null): ByteArray {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 6000
            c.readTimeout = 15000
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            try {
                if (post != null) {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    c.outputStream.use { it.write(post) }
                }
                if (c.responseCode !in 200..299) {
                    val why = runCatching { JSONObject(c.errorStream.bufferedReader().readText()).optString("message") }.getOrNull()
                    throw IOException(why?.takeIf { it.isNotBlank() } ?: "The subtitle service answered ${c.responseCode}.")
                }
                return c.inputStream.use { readCapped(it) }
            } finally {
                c.disconnect()
            }
        }

        private fun readCapped(input: java.io.InputStream): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) return out.toByteArray()
                if (out.size() + n > MAX) throw IOException("That subtitle file is too big.")
                out.write(buf, 0, n)
            }
        }

        /** Downloads come as plain text, a gzip file or a zip with the subtitle inside. */
        internal fun unpack(name: String, bytes: ByteArray): Pair<String, ByteArray> {
            if (bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        if (!e.isDirectory && e.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in EXTS) return e.name to readCapped(zip)
                    }
                }
                throw IOException("The download had no subtitle file in it.")
            }
            if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
                return name.removeSuffix(".gz") to GZIPInputStream(ByteArrayInputStream(bytes)).use { readCapped(it) }
            }
            return name to bytes
        }

        internal fun safeName(raw: String, lang: String): String {
            val base = raw.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^A-Za-z0-9._ -]"), "_").trim('_', '.', ' ')
            val found = base.substringAfterLast('.', "").lowercase(Locale.ROOT)
            val ext = if (found in EXTS) found else "srt"
            val stem = (if (found in EXTS) base.substringBeforeLast('.') else base).take(72).ifBlank { "online_cc" }
            val tag = lang.lowercase(Locale.ROOT).takeIf { it.matches(Regex("[a-z]{2,3}")) && it != "all" }
            return if (tag != null && !stem.endsWith(".$tag", true)) "$stem.$tag.$ext" else "$stem.$ext"
        }
    }
}
