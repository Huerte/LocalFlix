package com.sarge.localflix.server

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.security.MessageDigest
import java.util.Locale

class Movie(
    val id: String, val uri: Uri?, val file: java.io.File?, val name: String, val title: String, val year: Int?, val path: String,
    val ext: String, val size: Long, val folder: String, val cat: String, val category: String, val added: Long,
)

/**
 * Walks the movie folder through Android's document provider. This is what lets the user pick a folder
 * with the normal system picker and no storage permission: the app only gets the folder it was given.
 */
class Library(private val resolver: ContentResolver, private val prefs: Prefs) {
    @Volatile private var movies: List<Movie> = emptyList()
    @Volatile private var at = 0L
    private val lock = Any()

    fun all(force: Boolean = false): List<Movie> = synchronized(lock) {
        if (force || System.currentTimeMillis() - at > 20_000) {
            movies = scan()
            at = System.currentTimeMillis()
        }
        movies
    }

    fun get(id: String) = all().firstOrNull { it.id == id }

    private fun scan(): List<Movie> {
        prefs.moviesPath?.let { p ->
            val out = ArrayList<Movie>()
            walkFiles(java.io.File(p), "", out)
            return out.sortedBy { sortKey(it.title) }
        }
        val tree = prefs.moviesTree ?: return emptyList()
        val out = ArrayList<Movie>()
        walk(tree, DocumentsContract.getTreeDocumentId(tree), "", out)
        return out.sortedBy { sortKey(it.title) }
    }

    private fun walkFiles(dir: java.io.File, rel: String, out: MutableList<Movie>) {
        for (f in dir.listFiles().orEmpty()) {
            if (f.name.startsWith(".") || f.name.startsWith("$")) continue
            val relPath = if (rel.isEmpty()) f.name else "$rel/${f.name}"
            if (f.isDirectory) { walkFiles(f, relPath, out); continue }
            val ext = f.extension.lowercase(Locale.ROOT)
            if (ext !in VIDEO_EXTS) continue
            val (title, year) = parseName(f.nameWithoutExtension)
            val top = rel.substringBefore('/')
            out += Movie(
                id = md5(relPath).take(12), uri = null, file = f, name = f.nameWithoutExtension, title = title, year = year,
                path = relPath, ext = ext.uppercase(Locale.ROOT), size = f.length(), folder = rel,
                cat = if (top.isEmpty()) "other" else top.lowercase(Locale.ROOT),
                category = if (top.isEmpty()) "Other" else top, added = f.lastModified() / 1000,
            )
        }
    }

    private fun walk(tree: Uri, docId: String, rel: String, out: MutableList<Movie>) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val subdirs = ArrayList<Pair<String, String>>()
        try {
            resolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val name = c.getString(1) ?: continue
                    if (name.startsWith(".") || name.startsWith("$")) continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        subdirs += id to name
                        continue
                    }
                    val dot = name.lastIndexOf('.')
                    if (dot <= 0) continue
                    val ext = name.substring(dot + 1).lowercase(Locale.ROOT)
                    if (ext !in VIDEO_EXTS) continue
                    val stem = name.substring(0, dot)
                    val (title, year) = parseName(stem)
                    val relPath = if (rel.isEmpty()) name else "$rel/$name"
                    val top = rel.substringBefore('/')
                    out += Movie(
                        id = md5(relPath).take(12), uri = DocumentsContract.buildDocumentUriUsingTree(tree, id), file = null,
                        name = stem, title = title, year = year, path = relPath, ext = ext.uppercase(Locale.ROOT),
                        size = c.getLong(3), folder = rel,
                        cat = if (top.isEmpty()) "other" else top.lowercase(Locale.ROOT),
                        category = if (top.isEmpty()) "Other" else top, added = c.getLong(4) / 1000,
                    )
                }
            }
        } catch (_: Exception) {
            return
        }
        for ((id, name) in subdirs) walk(tree, id, if (rel.isEmpty()) name else "$rel/$name", out)
    }

    companion object {
        val VIDEO_EXTS = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "mpg", "mpeg", "ts", "3gp", "ogv")
        private val YEAR = Regex("(?<![0-9])((?:19|20)\\d{2})(?![0-9])")
        private val JUNK = Regex("^(2160p|1080p|720p|480p|4k|bluray|brrip|bdrip|webrip|web-dl|hdrip|dvdrip|x264|x265|h264|hevc|yts|yify)$", RegexOption.IGNORE_CASE)

        /** Placeholder for the full parser in server/lf/core.py. It will be ported with shared test cases. */
        fun parseName(stem: String): Pair<String, Int?> {
            val s = stem.replace(Regex("[._]+"), " ").replace(Regex("\\s+"), " ").trim()
            val y = YEAR.findAll(s).lastOrNull()
            if (y != null && y.range.first > 0) return s.substring(0, y.range.first).trim(' ', '-', '(', '[') to y.groupValues[1].toInt()
            val keep = s.split(' ').takeWhile { !JUNK.matches(it.trim('-')) }
            return (keep.joinToString(" ").ifBlank { s }) to null
        }

        fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        fun sortKey(t: String) = t.lowercase(Locale.ROOT).removePrefix("the ").removePrefix("a ").removePrefix("an ")
        fun humanSize(b: Long): String {
            var n = b.toDouble()
            for (u in arrayOf("KB", "MB", "GB")) {
                n /= 1024
                if (n < 1024 || u == "GB") return "%.1f %s".format(Locale.US, n, u)
            }
            return b.toString()
        }
    }
}
