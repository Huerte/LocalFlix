package com.sarge.localflix.core.storage

import com.sarge.localflix.core.domain.MovieItem
import com.sarge.localflix.core.domain.OpenedMediaStream
import com.sarge.localflix.core.domain.RawMediaFile
import com.sarge.localflix.core.domain.StoragePort
import java.io.File
import java.io.FileInputStream

/**
 * Pure JVM file-system StoragePort used on Windows Desktop (supporting single or multiple drives/folders)
 * and on Android when "All storage" direct path access is active.
 */
class FileSystemStorageAdapter(
    private val movieRootsProvider: () -> List<File>,
    private val subtitleRootProvider: () -> File? = { null },
) : StoragePort {

    override fun scanMovieTree(): List<RawMediaFile> {
        val roots = movieRootsProvider().filter { it.isDirectory }
        val out = ArrayList<RawMediaFile>()
        val multiRoot = roots.size > 1
        for (root in roots) {
            val prefix = if (multiRoot) root.name.ifEmpty { root.path.trimEnd('\\', '/').replace(":", "") } else ""
            walkDirectory(root, prefix, out)
        }
        return out
    }

    override fun scanExternalSubtitleTree(): List<RawMediaFile> {
        val subRoot = subtitleRootProvider()?.takeIf { it.isDirectory } ?: return emptyList()
        // Skip scanning twice when the subtitle folder sits inside one of the movie roots.
        val movieRoots = movieRootsProvider().mapNotNull { runCatching { it.canonicalPath }.getOrNull() }
        val subCanonical = runCatching { subRoot.canonicalPath }.getOrNull()
        if (subCanonical != null && movieRoots.any { subCanonical.startsWith(it + File.separator) || subCanonical == it }) {
            return emptyList()
        }
        val out = ArrayList<RawMediaFile>()
        walkDirectory(subRoot, "", out)
        return out
    }

    private fun walkDirectory(dir: File, relDir: String, out: MutableList<RawMediaFile>) {
        val children = dir.listFiles() ?: return
        for (f in children) {
            if (f.name.startsWith(".") || f.name.startsWith("$")) continue
            if (f.isDirectory) {
                val nextRel = if (relDir.isEmpty()) f.name else "$relDir/${f.name}"
                walkDirectory(f, nextRel, out)
            } else if (f.isFile) {
                out += RawMediaFile(
                    storageKey = f.absolutePath,
                    name = f.name,
                    relativeDir = relDir,
                    size = f.length(),
                    lastModifiedSec = f.lastModified() / 1000,
                    localFile = f,
                )
            }
        }
    }

    override fun openRangeStream(storageKey: String, offset: Long): OpenedMediaStream? {
        val file = File(storageKey)
        if (!file.isFile) return null
        val total = file.length()
        if (offset < 0 || offset > total) return null
        val fis = FileInputStream(file)
        return try {
            if (offset > 0) fis.channel.position(offset)
            OpenedMediaStream(fis, total)
        } catch (e: Exception) {
            runCatching { fis.close() }
            null
        }
    }

    override fun readBytes(storageKey: String): ByteArray? {
        val file = File(storageKey)
        return if (file.isFile) runCatching { file.readBytes() }.getOrNull() else null
    }

    override fun findSidecarImage(movie: MovieItem): ByteArray? {
        val parent = movie.localFile?.parentFile ?: return null
        val candidates = listOf(movie.name, "${movie.name}-poster", "${movie.name}.poster", "poster", "folder", "cover", "movie", "front")
        val exts = arrayOf("jpg", "jpeg", "png", "webp")
        for (base in candidates) {
            for (ext in exts) {
                val candidate = File(parent, "$base.$ext")
                if (candidate.isFile) {
                    return runCatching { candidate.readBytes() }.getOrNull()
                }
            }
        }
        return null
    }
}

