package com.sarge.localflix.desktop.platform

import com.sarge.localflix.core.domain.AudioTrackInfo
import com.sarge.localflix.core.domain.EmbeddedSubInfo
import com.sarge.localflix.core.domain.InspectedVideo
import com.sarge.localflix.core.domain.MediaProbe
import com.sarge.localflix.core.domain.MovieItem
import com.sarge.localflix.core.domain.TranscoderPort
import com.sarge.localflix.core.domain.VideoInspectorPort
import com.sarge.localflix.core.domain.VideoTrackInfo
import com.sarge.localflix.core.domain.Cue
import com.sarge.localflix.core.media.FfmpegCommands
import com.sarge.localflix.core.media.SubtitleSync
import com.sarge.localflix.core.media.SyncResult
import org.json.JSONObject
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Desktop ffmpeg/ffprobe adapter powering on-the-fly MKV/HEVC/DTS transcoding, embedded subtitle extraction,
 * video probing, and automatic poster frame sampling.
 * Prioritizes binaries bundled inside the installer before checking system PATH.
 */
class FfmpegMediaAdapter(
    customBinaryDir: File? = DesktopPaths.bundledResourcesDir,
) : VideoInspectorPort, TranscoderPort {

    val ffmpegPath: String? = locateBinary("ffmpeg", customBinaryDir)
    val ffprobePath: String? = locateBinary("ffprobe", customBinaryDir)

    override val isAvailable: Boolean
        get() = ffmpegPath != null

    private val zsyncPath: String? = locateBinary("zsync", customBinaryDir, minBytes = 100_000L)

    override val canSyncSubtitles: Boolean
        get() = ffmpegPath != null && zsyncPath != null

    override fun syncSubtitle(movie: MovieItem, cues: List<Cue>): SyncResult? {
        val ffmpeg = ffmpegPath ?: return null
        val zsync = zsyncPath ?: return null
        return SubtitleSync.run(ffmpeg, zsync, movie.localFile ?: return null, cues)
    }

    override fun probe(movie: MovieItem): MediaProbe? = probeRaw(movie)?.first

    private fun probeRaw(movie: MovieItem): Pair<MediaProbe, JSONObject>? {
        val probeBin = ffprobePath ?: return null
        val path = movie.localFile?.absolutePath ?: return null
        val rawBytes = runCapture(listOf(probeBin, "-v", "error", "-print_format", "json", "-show_streams", "-show_format", path), timeoutSec = 40)
            ?: return null
        val data = runCatching { JSONObject(String(rawBytes, Charsets.UTF_8)) }.getOrNull() ?: return null
        val duration = data.optJSONObject("format")?.optString("duration")?.toDoubleOrNull()

        var videoInfo: VideoTrackInfo? = null
        val audioList = ArrayList<AudioTrackInfo>()
        val subList = ArrayList<EmbeddedSubInfo>()
        var audioIdx = 0
        var subIdx = 0

        val streams = data.optJSONArray("streams")
        if (streams != null) {
            for (i in 0 until streams.length()) {
                val st = streams.getJSONObject(i)
                val kind = st.optString("codec_type")
                val tags = lowercaseTags(st.optJSONObject("tags"))
                val attachedPic = st.optJSONObject("disposition")?.optInt("attached_pic", 0) == 1

                when (kind) {
                    "video" -> {
                        if (!attachedPic && videoInfo == null && "filename" !in tags) {
                            videoInfo = VideoTrackInfo(
                                codec = st.optString("codec_name").ifEmpty { null },
                                width = st.optInt("width").takeIf { it > 0 },
                                height = st.optInt("height").takeIf { it > 0 },
                            )
                        }
                    }
                    "audio" -> {
                        audioList += AudioTrackInfo(
                            index = audioIdx++,
                            codec = st.optString("codec_name").ifEmpty { null },
                            lang = tags["language"].orEmpty(),
                            title = tags["title"].orEmpty(),
                            channels = st.optInt("channels").takeIf { it > 0 },
                        )
                    }
                    "subtitle" -> {
                        subList += EmbeddedSubInfo(
                            index = subIdx++,
                            codec = st.optString("codec_name").ifEmpty { null },
                            lang = tags["language"].orEmpty(),
                            title = tags["title"].orEmpty(),
                        )
                    }
                }
            }
        }
        return MediaProbe(duration, videoInfo, audioList, subList) to data
    }

    override fun open(movie: MovieItem): InspectedVideo? {
        val ffmpeg = ffmpegPath ?: return null
        val file = movie.localFile?.takeIf { it.isFile } ?: return null
        val probed = probeRaw(movie)
        val dur = probed?.first?.duration
        val rawJson = probed?.second

        return object : InspectedVideo {
            override val durationSeconds: Double? = dur

            override fun extractEmbeddedCover(): ByteArray? {
                val streams = rawJson?.optJSONArray("streams") ?: return null
                for (i in 0 until streams.length()) {
                    val st = streams.getJSONObject(i)
                    if (st.optString("codec_type") != "video") continue
                    val tags = lowercaseTags(st.optJSONObject("tags"))
                    val isPic = st.optJSONObject("disposition")?.optInt("attached_pic", 0) == 1
                    val codec = st.optString("codec_name").lowercase(Locale.ROOT)
                    val fileNameTag = tags["filename"].orEmpty().lowercase(Locale.ROOT)
                    val isAttachmentCover = codec in setOf("mjpeg", "png", "bmp", "webp") &&
                        listOf("cover", "poster", "folder", "front").any { it in fileNameTag }
                    if (!isPic && !isAttachmentCover) continue

                    val idx = st.optInt("index", -1)
                    if (idx < 0) continue
                    val bytes = runCapture(
                        listOf(ffmpeg, "-v", "error", "-i", file.absolutePath, "-map", "0:$idx", "-frames:v", "1", "-f", "image2pipe", "-vcodec", "mjpeg", "-"),
                        timeoutSec = 40,
                    )
                    if (bytes != null && bytes.size > 500) return bytes
                }
                return null
            }

            override fun extractFrameJpeg(timeSeconds: Double, maxWidth: Int): ByteArray? {
                val ts = String.format(Locale.US, "%.2f", timeSeconds.coerceAtLeast(0.0))
                val bytes = runCapture(
                    listOf(
                        ffmpeg, "-v", "error", "-ss", ts, "-i", file.absolutePath,
                        "-frames:v", "1", "-vf", "scale=${maxWidth.coerceIn(120, 1920)}:-2",
                        "-q:v", "3", "-f", "image2pipe", "-vcodec", "mjpeg", "-",
                    ),
                    timeoutSec = 45,
                )
                return bytes?.takeIf { it.size > 500 }
            }

            override fun close() = Unit
        }
    }

    override fun openTranscodeStream(movie: MovieItem, startSec: Double, audioTrack: Int, copyVideo: Boolean): InputStream? {
        val ffmpeg = ffmpegPath ?: return null
        val path = movie.localFile?.absolutePath ?: return null
        val cmd = buildTranscodeCommand(ffmpeg, path, startSec, audioTrack, copyVideo)
        val proc = runCatching {
            ProcessBuilder(cmd)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        }.getOrNull() ?: return null

        return object : FilterInputStream(proc.inputStream) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    runCatching { proc.destroyForcibly() }
                }
            }
        }
    }

    override fun extractEmbeddedSubSrt(movie: MovieItem, subIndex: Int): ByteArray? {
        val ffmpeg = ffmpegPath ?: return null
        val path = movie.localFile?.absolutePath ?: return null
        return runCapture(
            listOf(ffmpeg, "-v", "error", "-i", path, "-map", "0:s:${subIndex.coerceAtLeast(0)}", "-f", "srt", "-"),
            timeoutSec = 120,
        )?.takeIf { it.isNotEmpty() }
    }

    private fun runCapture(cmd: List<String>, timeoutSec: Long): ByteArray? {
        val proc = runCatching {
            ProcessBuilder(cmd)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        }.getOrNull() ?: return null

        return try {
            val out = proc.inputStream.use { it.readBytes() }
            val finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                null
            } else if (proc.exitValue() == 0) {
                out
            } else {
                null
            }
        } catch (_: Exception) {
            runCatching { proc.destroyForcibly() }
            null
        }
    }

    private fun lowercaseTags(tagsObj: JSONObject?): Map<String, String> {
        if (tagsObj == null) return emptyMap()
        val out = HashMap<String, String>()
        val keys = tagsObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out[k.lowercase(Locale.ROOT)] = tagsObj.optString(k, "")
        }
        return out
    }

    companion object {
        /** Same tolerant command as the phone app (see core FfmpegCommands), at desktop quality. */
        fun buildTranscodeCommand(ffmpeg: String, moviePath: String, startSec: Double, audioTrack: Int, copyVideo: Boolean): List<String> =
            FfmpegCommands.transcode(ffmpeg, moviePath, startSec, audioTrack, copyVideo, FfmpegCommands.DESKTOP)

        fun locateBinary(baseName: String, customDir: File?, minBytes: Long = 5_000_000L): String? {
            val exe = if (DesktopPaths.isWindows) "$baseName.exe" else baseName
            val searchDirs = ArrayList<File>()
            if (customDir != null) searchDirs += customDir
            DesktopPaths.bundledResourcesDir?.let { searchDirs += it }
            searchDirs += File(System.getProperty("user.dir"))
            searchDirs += File(System.getProperty("user.dir"), "../server")
            if (DesktopPaths.isWindows) {
                searchDirs += File("C:/ffmpeg")
                searchDirs += File("C:/ffmpeg/bin")
            }
            System.getenv("PATH")?.split(File.pathSeparatorChar)?.forEach { p ->
                if (p.isNotBlank()) searchDirs += File(p)
            }
            // Skip tiny stubs: a package-manager shim (Chocolatey, Scoop) is a few hundred KB that points to a folder
            // which does not exist once it was copied elsewhere. Using it would claim "ffmpeg available" and then fail.
            return searchDirs.map { File(it, exe) }.firstOrNull { it.isFile && it.canExecute() && it.length() > minBytes }?.absolutePath
        }
    }
}

