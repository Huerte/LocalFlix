package com.sarge.localflix.server

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.sarge.localflix.core.domain.MovieItem
import com.sarge.localflix.core.domain.OpenedMediaStream
import com.sarge.localflix.core.domain.RawMediaFile
import com.sarge.localflix.core.domain.StoragePort
import com.sarge.localflix.core.storage.FileSystemStorageAdapter
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream

/**
 * Android StoragePort supporting both Storage Access Framework (SAF) folder URIs and "All storage" file paths.
 */
class AndroidStorageAdapter(
    private val resolver: ContentResolver,
    private val prefs: Prefs,
) : StoragePort {

    private val fileFallback = FileSystemStorageAdapter(
        movieRootsProvider = { prefs.moviesPath?.let { listOf(File(it)) } ?: emptyList() },
    )

    override fun scanMovieTree(): List<RawMediaFile> {
        if (prefs.moviesPath != null) return fileFallback.scanMovieTree()
        val tree = prefs.moviesTree ?: return emptyList()
        val out = ArrayList<RawMediaFile>()
        walkSafTree(tree, DocumentsContract.getTreeDocumentId(tree), "", out)
        return out
    }

    private fun walkSafTree(tree: Uri, docId: String, rel: String, out: MutableList<RawMediaFile>) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val subdirs = ArrayList<Pair<String, String>>()
        try {
            resolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    if (name.startsWith(".") || name.startsWith("$")) continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        subdirs += id to name
                        continue
                    }
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    out += RawMediaFile(
                        storageKey = docUri.toString(),
                        name = name,
                        relativeDir = rel,
                        size = c.getLong(3),
                        lastModifiedSec = c.getLong(4) / 1000,
                        localFile = null,
                    )
                }
            }
        } catch (_: Exception) {
            return
        }
        for ((subId, subName) in subdirs) {
            walkSafTree(tree, subId, if (rel.isEmpty()) subName else "$rel/$subName", out)
        }
    }

    override fun openRangeStream(storageKey: String, offset: Long): OpenedMediaStream? {
        if (!storageKey.startsWith("content://")) {
            return fileFallback.openRangeStream(storageKey, offset)
        }
        val uri = Uri.parse(storageKey)
        val pfd = runCatching { resolver.openFileDescriptor(uri, "r") }.getOrNull() ?: return null
        val total = pfd.statSize
        if (offset < 0 || offset > total) {
            runCatching { pfd.close() }
            return null
        }
        return try {
            val fis = FileInputStream(pfd.fileDescriptor)
            if (offset > 0) fis.channel.position(offset)
            val closingWrapper = object : FilterInputStream(fis) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        runCatching { pfd.close() }
                    }
                }
            }
            OpenedMediaStream(closingWrapper, total)
        } catch (_: Exception) {
            runCatching { pfd.close() }
            null
        }
    }

    override fun readBytes(storageKey: String): ByteArray? {
        if (!storageKey.startsWith("content://")) return fileFallback.readBytes(storageKey)
        return runCatching {
            resolver.openInputStream(Uri.parse(storageKey))?.use { it.readBytes() }
        }.getOrNull()
    }

    override fun findSidecarImage(movie: MovieItem): ByteArray? {
        if (movie.localFile != null) return fileFallback.findSidecarImage(movie)
        return null
    }
}

