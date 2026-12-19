package com.sarge.localflix.server

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.security.MessageDigest
import java.util.Locale

class Movie(
    val id: String, val uri: Uri?, val file: java.io.File?, val name: String, val title: String, val year: Int?, val path: String,
    val ext: String, val size: Long, val folder: String, val cat: String, val category: String, val added: Long,
) {
    /** How many subtitle files belong to this movie. */
    @Volatile var subs = 0
}

/** A subtitle file seen while walking the folders. */
private class SubFile(val name: String, val folder: String, val uri: Uri?, val file: java.io.File?)

/**
 * Walks the movie folder through Android's document provider. This is what lets the user pick a folder
 * with the normal system picker and no storage permission: the app only gets the folder it was given.
 */
class Library(private val resolver: ContentResolver, private val prefs: Prefs, private val dataDir: java.io.File) {
    @Volatile private var movies: List<Movie> = emptyList()
    @Volatile private var at = 0L
    private val lock = Any()
    private val found = ArrayList<SubFile>()
    @Volatile var subEntries: List<SubEntry> = emptyList()
        private set

    fun all(force: Boolean = false): List<Movie> = synchronized(lock) {
        if (force || System.currentTimeMillis() - at > 20_000) {
            movies = scan()
            at = System.currentTimeMillis()
        }
        movies
    }

    fun get(id: String) = all().firstOrNull { it.id == id }

    private fun scan(): List<Movie> {
        found.clear()
        val out = ArrayList<Movie>()
        val path = prefs.moviesPath
        val tree = prefs.moviesTree
        when {
            path != null -> walkFiles(java.io.File(path), "", out)
            tree != null -> walk(tree, DocumentsContract.getTreeDocumentId(tree), "", out)
            else -> return emptyList()
        }
        val sorted = out.sortedBy { sortKey(it.title) }
        indexSubtitles(sorted)
        return sorted
    }

    // ---- subtitles
    private fun uploadDir(mid: String) = java.io.File(java.io.File(dataDir, "uploaded_subs"), mid)

    /** Files saved from "Upload from this device" in the player. */
    fun saveUpload(mid: String, fileName: String, bytes: ByteArray) {
        val dir = uploadDir(mid).apply { mkdirs() }
        java.io.File(dir, fileName).writeBytes(bytes)
        all(force = true)
    }

    private fun indexSubtitles(list: List<Movie>) {
        val movieFolders = list.map { it.folder }.toSet()
        val entries = ArrayList<SubEntry>()
        for (f in found) {
            val stem = f.name.substringBeforeLast('.')
            val ext = f.name.substringAfterLast('.').uppercase(Locale.ROOT)
            val sidecar = f.folder in movieFolders
            val last = f.folder.substringAfterLast('/')
            val parent = if (sidecar || f.folder.isEmpty() || last.lowercase(Locale.ROOT) in GENERIC_SUB_DIRS) "" else last
            val rel = if (f.folder.isEmpty()) f.name else f.folder + "/" + f.name
            entries += SubEntry(md5(rel.lowercase(Locale.ROOT)).take(12), f.name, ext, Subtitles.langOf(stem), if (sidecar) "sidecar" else "folder",
                f.folder, Subtitles.keysFor(stem, parent), null) {
                if (f.file != null) f.file.readBytes() else resolver.openInputStream(f.uri!!)!!.use { it.readBytes() }
            }
        }
        for (m in list) {
            uploadDir(m.id).listFiles()?.forEach { up ->
                if (up.extension.lowercase(Locale.ROOT) !in Subtitles.EXTS) return@forEach
                entries += SubEntry(md5("upload/${m.id}/${up.name}").take(12), up.name, up.extension.uppercase(Locale.ROOT),
                    Subtitles.langOf(up.nameWithoutExtension), "upload", "", emptyList(), m.id) { up.readBytes() }
            }
        }
        subEntries = entries
        for (m in list) m.subs = subsFor(m).size
    }

    fun subsFor(m: Movie): List<SubEntry> = Subtitles.match(subEntries, m.id, m.title, m.year, m.name, m.folder)
    fun subtitle(id: String): SubEntry? = subEntries.firstOrNull { it.id == id }

    private fun walkFiles(dir: java.io.File, rel: String, out: MutableList<Movie>) {
        for (f in dir.listFiles().orEmpty()) {
            if (f.name.startsWith(".") || f.name.startsWith("$")) continue
            val relPath = if (rel.isEmpty()) f.name else "$rel/${f.name}"
            if (f.isDirectory) { walkFiles(f, relPath, out); continue }
            val ext = f.extension.lowercase(Locale.ROOT)
            if (ext in Subtitles.EXTS) { found += SubFile(f.name, rel, null, f); continue }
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
                    if (ext in Subtitles.EXTS) { found += SubFile(name, rel, DocumentsContract.buildDocumentUriUsingTree(tree, id), null); continue }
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
        private val GENERIC_SUB_DIRS = setOf("subtitle", "subtitles", "subs", "sub", "srt")
        val VIDEO_EXTS = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "mpg", "mpeg", "ts", "3gp", "ogv")
        fun parseName(stem: String): Pair<String, Int?> = TitleParser.parse(stem)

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
