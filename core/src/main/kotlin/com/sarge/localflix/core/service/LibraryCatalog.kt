package com.sarge.localflix.core.service

import com.sarge.localflix.core.domain.MovieItem
import com.sarge.localflix.core.domain.RawMediaFile
import com.sarge.localflix.core.domain.StoragePort
import com.sarge.localflix.core.domain.SubEntry
import com.sarge.localflix.core.parser.Subtitles
import com.sarge.localflix.core.parser.TitleParser
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * Indexes movies and subtitles through StoragePort so Android SAF trees and Windows drives share one catalog engine.
 */
class LibraryCatalog(
    private val storage: StoragePort,
    private val dataDir: File,
) {
    @Volatile
    private var movies: List<MovieItem> = emptyList()

    @Volatile
    private var scannedAtMs: Long = 0L

    private val lock = Any()

    @Volatile
    var subEntries: List<SubEntry> = emptyList()
        private set

    fun all(force: Boolean = false): List<MovieItem> = synchronized(lock) {
        if (force || System.currentTimeMillis() - scannedAtMs > 20_000L) {
            movies = scanNow()
            scannedAtMs = System.currentTimeMillis()
        }
        movies
    }

    fun get(id: String): MovieItem? = all().firstOrNull { it.id == id }

    fun byPath(relativePath: String): MovieItem? {
        val normalized = relativePath.replace('\\', '/')
        return all().firstOrNull { it.path == normalized }
    }

    fun subsFor(movie: MovieItem): List<SubEntry> =
        Subtitles.match(subEntries, movie.id, movie.title, movie.year, movie.name, movie.folder)

    fun subtitle(id: String): SubEntry? = subEntries.firstOrNull { it.id == id }

    fun saveUpload(movieId: String, fileName: String, bytes: ByteArray) {
        val dir = uploadDir(movieId).apply { mkdirs() }
        File(dir, fileName).writeBytes(bytes)
        all(force = true)
    }

    private fun uploadDir(movieId: String): File = File(File(dataDir, "uploaded_subs"), movieId)

    private fun scanNow(): List<MovieItem> {
        val rawFiles = storage.scanMovieTree()
        val extSubs = storage.scanExternalSubtitleTree()
        val foundMovies = ArrayList<MovieItem>()
        val foundSubs = ArrayList<RawMediaFile>()

        for (raw in rawFiles) {
            val dot = raw.name.lastIndexOf('.')
            if (dot <= 0) continue
            val ext = raw.name.substring(dot + 1).lowercase(Locale.ROOT)
            if (ext in Subtitles.EXTS) {
                foundSubs += raw
                continue
            }
            if (ext !in VIDEO_EXTS) continue
            val stem = raw.name.substring(0, dot)
            val (title, year) = TitleParser.parse(stem)
            val relPath = if (raw.relativeDir.isEmpty()) raw.name else "${raw.relativeDir}/${raw.name}"
            val top = raw.relativeDir.substringBefore('/')
            foundMovies += MovieItem(
                id = md5(relPath).take(12),
                storageKey = raw.storageKey,
                localFile = raw.localFile,
                name = stem,
                title = title,
                year = year,
                path = relPath,
                ext = ext.uppercase(Locale.ROOT),
                size = raw.size,
                folder = raw.relativeDir,
                cat = if (top.isEmpty()) "other" else top.lowercase(Locale.ROOT),
                category = if (top.isEmpty()) "Other" else top,
                added = raw.lastModifiedSec,
            )
        }

        for (raw in extSubs) {
            val dot = raw.name.lastIndexOf('.')
            if (dot > 0 && raw.name.substring(dot + 1).lowercase(Locale.ROOT) in Subtitles.EXTS) {
                foundSubs += raw
            }
        }

        val sorted = foundMovies.sortedBy { sortKey(it.title) }
        indexSubtitles(sorted, foundSubs)
        return sorted
    }

    private fun indexSubtitles(movieList: List<MovieItem>, rawSubs: List<RawMediaFile>) {
        val movieFolders = movieList.map { it.folder }.toSet()
        val entries = ArrayList<SubEntry>()
        val seenIds = HashSet<String>()

        for (f in rawSubs) {
            val stem = f.name.substringBeforeLast('.')
            val ext = f.name.substringAfterLast('.').uppercase(Locale.ROOT)
            val sidecar = f.relativeDir in movieFolders
            val last = f.relativeDir.substringAfterLast('/')
            val parent = if (sidecar || f.relativeDir.isEmpty() || last.lowercase(Locale.ROOT) in GENERIC_SUB_DIRS) "" else last
            val rel = if (f.relativeDir.isEmpty()) f.name else "${f.relativeDir}/${f.name}"
            val id = md5(rel.lowercase(Locale.ROOT)).take(12)
            if (!seenIds.add(id)) continue
            entries += SubEntry(
                id = id,
                name = f.name,
                ext = ext,
                lang = Subtitles.langOf(stem),
                kind = if (sidecar) "sidecar" else "folder",
                dir = f.relativeDir,
                keys = Subtitles.keysFor(stem, parent),
                uploadId = null,
                open = { storage.readBytes(f.storageKey) ?: ByteArray(0) },
            )
        }

        for (m in movieList) {
            uploadDir(m.id).listFiles()?.forEach { up ->
                val extLower = up.extension.lowercase(Locale.ROOT)
                if (extLower !in Subtitles.EXTS) return@forEach
                val id = md5("upload/${m.id}/${up.name}").take(12)
                if (!seenIds.add(id)) return@forEach
                entries += SubEntry(
                    id = id,
                    name = up.name,
                    ext = extLower.uppercase(Locale.ROOT),
                    lang = Subtitles.langOf(up.nameWithoutExtension),
                    kind = "upload",
                    dir = "",
                    keys = emptyList(),
                    uploadId = m.id,
                    open = { runCatching { up.readBytes() }.getOrDefault(ByteArray(0)) },
                )
            }
        }

        subEntries = entries
        for (m in movieList) m.subs = subsFor(m).size
    }

    companion object {
        private val GENERIC_SUB_DIRS = setOf("subtitle", "subtitles", "subs", "sub", "srt")
        val VIDEO_EXTS = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "mpg", "mpeg", "ts", "3gp", "ogv")

        fun md5(input: String): String =
            MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

        fun sortKey(title: String): String =
            title.lowercase(Locale.ROOT).removePrefix("the ").removePrefix("a ").removePrefix("an ")

        fun humanSize(bytes: Long): String {
            var value = bytes.toDouble()
            for (unit in arrayOf("KB", "MB", "GB")) {
                value /= 1024.0
                if (value < 1024.0 || unit == "GB") return "%.1f %s".format(Locale.US, value, unit)
            }
            return bytes.toString()
        }
    }
}

