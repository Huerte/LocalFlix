package com.sarge.localflix.core.domain

import com.sarge.localflix.core.media.SyncResult
import java.io.Closeable
import java.io.File
import java.io.InputStream

interface ServerConfigPort {
    var tmdbKey: String?
    var remoteAdmin: Boolean
    var port: Int
    val hasConfiguredFolder: Boolean
    val moviesDirDisplay: String
    val subtitleDirDisplay: String
    val canEditFoldersFromWeb: Boolean

    /** Returns null when saved, or a human-readable validation message on failure. */
    fun updateFoldersFromWeb(moviesDir: String?, subtitleDir: String?): String?
}

class OpenedMediaStream(
    val stream: InputStream,
    val totalSize: Long,
)

interface StoragePort {
    fun scanMovieTree(): List<RawMediaFile>
    fun scanExternalSubtitleTree(): List<RawMediaFile> = emptyList()
    fun openRangeStream(storageKey: String, offset: Long): OpenedMediaStream?
    fun readBytes(storageKey: String): ByteArray?
    fun findSidecarImage(movie: MovieItem): ByteArray?
}

interface ImageCodecPort {
    fun resizeToJpeg(raw: ByteArray, maxWidth: Int, quality: Int): ByteArray?
    fun readImageWidth(file: File): Int
    fun scoreLuminance(jpegBytes: ByteArray): Double
}

interface InspectedVideo : Closeable {
    val durationSeconds: Double?
    fun extractEmbeddedCover(): ByteArray?
    fun extractFrameJpeg(timeSeconds: Double, maxWidth: Int): ByteArray?
}

interface VideoInspectorPort {
    fun open(movie: MovieItem): InspectedVideo?
}

interface TranscoderPort {
    val isAvailable: Boolean
    fun probe(movie: MovieItem): MediaProbe?
    fun openTranscodeStream(movie: MovieItem, startSec: Double, audioTrack: Int, copyVideo: Boolean): InputStream?
    fun extractEmbeddedSubSrt(movie: MovieItem, subIndex: Int): ByteArray?
    val canSyncSubtitles: Boolean get() = false

    /** Listens to the whole movie, so it takes a while. Null when this server can't. */
    fun syncSubtitle(movie: MovieItem, cues: List<Cue>): SyncResult? = null
}

object NoOpTranscoder : TranscoderPort {
    override val isAvailable: Boolean = false
    override fun probe(movie: MovieItem): MediaProbe? = null
    override fun openTranscodeStream(movie: MovieItem, startSec: Double, audioTrack: Int, copyVideo: Boolean): InputStream? = null
    override fun extractEmbeddedSubSrt(movie: MovieItem, subIndex: Int): ByteArray? = null
}

interface StaticAssetPort {
    fun openAsset(relativePath: String): InputStream?
}

