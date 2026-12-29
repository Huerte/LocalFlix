package com.sarge.localflix.data.subtitle

import com.sarge.localflix.BuildConfig
import com.sarge.localflix.Cue
import com.sarge.localflix.SubTrack
import com.sarge.localflix.domain.model.InstalledSubtitleResult
import com.sarge.localflix.domain.model.RemoteSubtitleHit
import com.sarge.localflix.domain.model.SubtitleProvider
import com.sarge.localflix.domain.repository.OnlineSubtitleRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * Queries OpenSubtitles REST API v1 and SubSource API v1 concurrently, downloads SRT/ZIP payloads,
 * persists the track onto the LocalFlix server via /api/subtitle-upload/<movieId>, and parses cues locally
 * as an immediate fallback.
 */
class OnlineSubtitleRepositoryImpl(
    private val openSubtitlesKey: String = BuildConfig.OPENSUBTITLES_API_KEY,
    private val subSourceKey: String = BuildConfig.SUBSOURCE_API_KEY,
) : OnlineSubtitleRepository {

    override suspend fun searchOnlineSubtitles(
        query: String,
        year: Int?,
        languageCode: String,
    ): List<RemoteSubtitleHit> = coroutineScope {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@coroutineScope emptyList()

        val openSubJob = async(Dispatchers.IO) {
            if (openSubtitlesKey.isBlank()) emptyList()
            else runCatching { searchOpenSubtitles(cleanQuery, year, languageCode) }.getOrElse { emptyList() }
        }
        val subSourceJob = async(Dispatchers.IO) {
            if (subSourceKey.isBlank()) emptyList()
            else runCatching { searchSubSource(cleanQuery, year, languageCode) }.getOrElse { emptyList() }
        }

        val combined = openSubJob.await() + subSourceJob.await()
        combined.sortedWith(
            compareByDescending<RemoteSubtitleHit> { it.provider == SubtitleProvider.OPENSUBTITLES }
                .thenByDescending { it.downloadCount }
        ).take(40)
    }

    override suspend fun downloadAndAttachSubtitle(
        serverBaseUrl: String,
        movieId: String,
        hit: RemoteSubtitleHit,
    ): InstalledSubtitleResult = withContext(Dispatchers.IO) {
        val (fileName, rawBytes) = when (hit.provider) {
            SubtitleProvider.OPENSUBTITLES -> downloadFromOpenSubtitles(hit)
            SubtitleProvider.SUBSOURCE -> downloadFromSubSource(hit)
        }

        val safeName = sanitizeSubFilename(fileName, hit.languageCode)
        val uploadedTrack = runCatching {
            uploadSubtitleToServer(serverBaseUrl, movieId, safeName, rawBytes)
        }.getOrNull()

        val localCues = runCatching { parseLocalSrtOrVtt(decodeSubtitleText(rawBytes)) }.getOrElse { emptyList() }
        InstalledSubtitleResult(
            track = uploadedTrack,
            fallbackCues = localCues,
            displayLabel = uploadedTrack?.label ?: "${hit.languageLabel} (${hit.provider.label})",
        )
    }

    private fun searchOpenSubtitles(query: String, year: Int?, langCode: String): List<RemoteSubtitleHit> {
        val params = buildString {
            append("query=").append(URLEncoder.encode(query, "UTF-8"))
            if (year != null && year > 1900) append("&year=").append(year)
            if (langCode.isNotBlank() && langCode != "all") {
                append("&languages=").append(URLEncoder.encode(langCode.lowercase(Locale.ROOT), "UTF-8"))
            }
        }
        val body = httpGetText(
            url = "https://api.opensubtitles.com/api/v1/subtitles?$params",
            headers = mapOf(
                "Api-Key" to openSubtitlesKey,
                "Accept" to "application/json",
                "User-Agent" to USER_AGENT,
            ),
        )
        val data = JSONObject(body).optJSONArray("data") ?: return emptyList()
        val out = ArrayList<RemoteSubtitleHit>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val attrs = item.optJSONObject("attributes") ?: continue
            val files = attrs.optJSONArray("files") ?: continue
            if (files.length() == 0) continue
            val f0 = files.optJSONObject(0) ?: continue
            val fileId = f0.optLong("file_id", -1L)
            if (fileId <= 0L) continue
            val lang = attrs.optString("language", "en").lowercase(Locale.ROOT)
            val fileName = f0.optString("file_name", "").ifBlank { "subtitle_$fileId.srt" }
            val release = attrs.optString("release", "").ifBlank { fileName.substringBeforeLast('.') }
            out.add(
                RemoteSubtitleHit(
                    provider = SubtitleProvider.OPENSUBTITLES,
                    remoteId = fileId.toString(),
                    fileName = ensureSubExt(fileName),
                    releaseName = release,
                    languageCode = lang,
                    languageLabel = languageLabelFor(lang),
                    downloadCount = attrs.optInt("download_count", 0),
                    hearingImpaired = attrs.optBoolean("hearing_impaired", false),
                )
            )
        }
        return out
    }

    private fun downloadFromOpenSubtitles(hit: RemoteSubtitleHit): Pair<String, ByteArray> {
        val reqJson = JSONObject().put("file_id", hit.remoteId.toLong()).toString()
        val respText = httpPostJson(
            url = "https://api.opensubtitles.com/api/v1/download",
            jsonBody = reqJson,
            headers = mapOf(
                "Api-Key" to openSubtitlesKey,
                "Accept" to "application/json",
                "User-Agent" to USER_AGENT,
            ),
        )
        val resp = JSONObject(respText)
        val link = resp.optString("link", "")
        if (link.isBlank()) {
            throw IOException(resp.optString("message", "OpenSubtitles download link unavailable"))
        }
        val dlName = resp.optString("file_name", hit.fileName).ifBlank { hit.fileName }
        val raw = httpGetBytes(link, mapOf("User-Agent" to USER_AGENT))
        return extractSubtitleBytes(dlName, raw)
    }

    private fun searchSubSource(query: String, year: Int?, langCode: String): List<RemoteSubtitleHit> {
        val headers = mapOf(
            "X-API-Key" to subSourceKey,
            "Accept" to "application/json",
            "User-Agent" to USER_AGENT,
        )
        val movieSearchUrl = "https://api.subsource.net/api/v1/movies/search?searchType=text&q=" +
            URLEncoder.encode(query, "UTF-8")
        val searchJson = JSONObject(httpGetText(movieSearchUrl, headers))
        val moviesArr = searchJson.optJSONArray("data") ?: searchJson.optJSONArray("results") ?: return emptyList()
        if (moviesArr.length() == 0) return emptyList()

        var chosenMovieId = -1L
        for (i in 0 until moviesArr.length()) {
            val m = moviesArr.optJSONObject(i) ?: continue
            val id = m.optLong("id", m.optLong("movieId", -1L))
            if (id <= 0L) continue
            val mYear = m.optInt("year", m.optInt("releaseYear", 0))
            if (chosenMovieId <= 0L || (year != null && mYear == year)) {
                chosenMovieId = id
                if (year != null && mYear == year) break
            }
        }
        if (chosenMovieId <= 0L) return emptyList()

        val subLang = subSourceLanguageName(langCode)
        val subUrl = buildString {
            append("https://api.subsource.net/api/v1/subtitles?movieId=").append(chosenMovieId)
            if (subLang.isNotEmpty()) append("&language=").append(URLEncoder.encode(subLang, "UTF-8"))
        }
        val subsJson = JSONObject(httpGetText(subUrl, headers))
        val subsArr = subsJson.optJSONArray("data") ?: subsJson.optJSONArray("subtitles") ?: return emptyList()
        val out = ArrayList<RemoteSubtitleHit>()
        for (i in 0 until subsArr.length()) {
            val s = subsArr.optJSONObject(i) ?: continue
            val sid = s.optLong("id", s.optLong("subtitleId", -1L))
            if (sid <= 0L) continue
            val rawLang = s.optString("language", "english")
            // SubSource sends releaseInfo as a list of release names.
            val release = s.optJSONArray("releaseInfo")?.optString(0).orEmpty()
                .ifBlank { s.optString("releaseName") }
                .ifBlank { "Subtitle $sid" }
            out.add(
                RemoteSubtitleHit(
                    provider = SubtitleProvider.SUBSOURCE,
                    remoteId = sid.toString(),
                    fileName = ensureSubExt(release),
                    releaseName = release,
                    languageCode = if (langCode == "all") rawLang.take(2).lowercase(Locale.ROOT) else langCode,
                    languageLabel = rawLang.replaceFirstChar { it.titlecase(Locale.ROOT) },
                    downloadCount = s.optInt("downloadCount", s.optInt("downloads", 0)),
                    hearingImpaired = s.optBoolean("hearingImpaired", false),
                )
            )
        }
        return out
    }

    private fun downloadFromSubSource(hit: RemoteSubtitleHit): Pair<String, ByteArray> {
        val raw = httpGetBytes(
            url = "https://api.subsource.net/api/v1/subtitles/${hit.remoteId}/download",
            headers = mapOf(
                "X-API-Key" to subSourceKey,
                "User-Agent" to USER_AGENT,
            ),
        )
        return extractSubtitleBytes(hit.fileName, raw)
    }

    private fun extractSubtitleBytes(defaultName: String, bytes: ByteArray): Pair<String, ByteArray> {
        if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val ext = entry.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                        if (ext in VALID_SUB_EXTS) {
                            val name = entry.name.substringAfterLast('/').substringAfterLast('\\')
                            return name to zis.readBytes()
                        }
                    }
                    entry = zis.nextEntry
                }
            }
            throw IOException("Archive did not contain a supported subtitle file")
        }
        if (bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) {
            val unzipped = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
            return ensureSubExt(defaultName.removeSuffix(".gz")) to unzipped
        }
        return ensureSubExt(defaultName) to bytes
    }

    private fun uploadSubtitleToServer(
        serverBaseUrl: String,
        movieId: String,
        fileName: String,
        fileBytes: ByteArray,
    ): SubTrack? {
        val boundary = "----LocalFlixSubBoundary${System.currentTimeMillis()}"
        val url = "$serverBaseUrl/api/subtitle-upload/$movieId?file=" + URLEncoder.encode(fileName, "UTF-8")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5000
            readTimeout = 12_000
            doOutput = true
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        try {
            val payload = ByteArrayOutputStream()
            val header = "--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"file\"; filename=\"$fileName\"\r\n" +
                "Content-Type: application/octet-stream\r\n\r\n"
            payload.write(header.toByteArray(Charsets.UTF_8))
            payload.write(fileBytes)
            payload.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
            val bodyBytes = payload.toByteArray()
            conn.setFixedLengthStreamingMode(bodyBytes.size)
            conn.outputStream.use { it.write(bodyBytes) }
            if (conn.responseCode !in 200..299) return null
            val resp = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tracks = resp.optJSONArray("tracks") ?: JSONArray()
            if (tracks.length() == 0) return null
            var picked: JSONObject? = null
            for (i in 0 until tracks.length()) {
                val t = tracks.optJSONObject(i) ?: continue
                if (t.optString("name").equals(fileName, ignoreCase = true)) {
                    picked = t
                    break
                }
            }
            val chosen = picked ?: tracks.getJSONObject(tracks.length() - 1)
            val sid = chosen.getString("id")
            return SubTrack(
                label = chosen.optString("label", fileName.substringBeforeLast('.')),
                lang = chosen.optString("lang", ""),
                url = "$serverBaseUrl/api/subtitle/$sid.vtt",
            )
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val USER_AGENT = "LocalFlixTV v2.3"
        private const val MAX_SUB_BYTES = 5 * 1024 * 1024
        private val VALID_SUB_EXTS = setOf("srt", "vtt", "ass", "ssa", "sub")

        fun decodeSubtitleText(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
                return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            }
            if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            }
            if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            }
            val utf8 = String(bytes, Charsets.UTF_8)
            return if (utf8.contains('\uFFFD')) {
                String(bytes, java.nio.charset.Charset.forName("windows-1252"))
            } else {
                utf8
            }
        }

        fun parseLocalSrtOrVtt(rawText: String): List<Cue> {
            val normalized = rawText.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
            val blocks = normalized.split(Regex("\n\\s*\n"))
            val out = ArrayList<Cue>()
            val timeRegex = Regex("(\\d{1,2}:)?(\\d{2}):(\\d{2})[.,](\\d{3})\\s*-->\\s*(\\d{1,2}:)?(\\d{2}):(\\d{2})[.,](\\d{3})")
            for (block in blocks) {
                val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
                if (lines.isEmpty()) continue
                val timeIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
                if (timeIdx < 0 || timeIdx + 1 >= lines.size) continue
                val m = timeRegex.find(lines[timeIdx]) ?: continue
                val start = parseTimeMatch(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
                val end = parseTimeMatch(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8])
                val text = lines.subList(timeIdx + 1, lines.size)
                    .joinToString("\n")
                    .replace(Regex("<[^>]+>"), "")
                    .replace(Regex("\\{\\\\[^}]*\\}"), "")
                    .trim()
                if (text.isNotEmpty() && end > start) {
                    out.add(Cue(start, end, text))
                }
            }
            out.sortBy { it.start }
            return out
        }

        private fun parseTimeMatch(hStr: String, mStr: String, sStr: String, msStr: String): Double {
            val h = hStr.trimEnd(':').toIntOrNull() ?: 0
            val m = mStr.toIntOrNull() ?: 0
            val s = sStr.toIntOrNull() ?: 0
            val ms = msStr.toIntOrNull() ?: 0
            return h * 3600.0 + m * 60.0 + s + ms / 1000.0
        }

        private fun sanitizeSubFilename(rawName: String, langCode: String): String {
            val base = rawName.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[^A-Za-z0-9._ -]"), "_")
                .trim('_')
            val ext = base.substringAfterLast('.', "").lowercase(Locale.ROOT)
            val stem = (if (ext in VALID_SUB_EXTS) base.substringBeforeLast('.') else base).take(72).ifBlank { "online_cc" }
            val finalExt = if (ext in VALID_SUB_EXTS) ext else "srt"
            val langPart = langCode.lowercase(Locale.ROOT).takeIf { it.length in 2..3 && it != "all" }
            return if (langPart != null && !stem.endsWith(".$langPart", ignoreCase = true)) {
                "$stem.$langPart.$finalExt"
            } else {
                "$stem.$finalExt"
            }
        }

        private fun ensureSubExt(name: String): String {
            val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return if (ext in VALID_SUB_EXTS) name else "$name.srt"
        }

        private fun languageLabelFor(code: String): String = try {
            Locale(code).getDisplayLanguage(Locale.ENGLISH).takeIf { it.isNotBlank() } ?: code.uppercase(Locale.ROOT)
        } catch (e: Exception) {
            code.uppercase(Locale.ROOT)
        }

        private fun subSourceLanguageName(code: String): String = when (code.lowercase(Locale.ROOT)) {
            "all", "" -> ""
            "en" -> "english"
            "es" -> "spanish"
            "fr" -> "french"
            "de" -> "german"
            "it" -> "italian"
            "pt" -> "portuguese"
            "ja" -> "japanese"
            "ko" -> "korean"
            "zh" -> "chinese"
            "ar" -> "arabic"
            "hi" -> "hindi"
            "tl", "fil" -> "tagalog"
            "id" -> "indonesian"
            else -> Locale(code).getDisplayLanguage(Locale.ENGLISH).lowercase(Locale.ROOT)
        }

        private fun httpGetText(url: String, headers: Map<String, String>): String =
            String(httpGetBytes(url, headers), Charsets.UTF_8)

        private fun httpGetBytes(url: String, headers: Map<String, String>): ByteArray {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 15_000
                instanceFollowRedirects = true
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                if (conn.responseCode !in 200..299) {
                    throw IOException("HTTP ${conn.responseCode}")
                }
                if (conn.contentLength > MAX_SUB_BYTES) {
                    throw IOException("Subtitle response exceeds maximum size")
                }
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                conn.inputStream.use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (out.size() + n > MAX_SUB_BYTES) {
                            throw IOException("Subtitle stream exceeds maximum size")
                        }
                        out.write(buf, 0, n)
                    }
                }
                return out.toByteArray()
            } finally {
                conn.disconnect()
            }
        }

        private fun httpPostJson(url: String, jsonBody: String, headers: Map<String, String>): String {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            val bytes = jsonBody.toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            try {
                conn.outputStream.use { it.write(bytes) }
                if (conn.responseCode !in 200..299) {
                    val err = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
                    throw IOException("HTTP ${conn.responseCode}: $err")
                }
                return conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }
    }
}
