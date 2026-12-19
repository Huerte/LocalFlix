package com.sarge.localflix.core.media

import com.sarge.localflix.core.domain.AudioTrackInfo
import com.sarge.localflix.core.domain.EmbeddedSubInfo
import com.sarge.localflix.core.domain.MediaProbe
import com.sarge.localflix.core.domain.MovieItem
import com.sarge.localflix.core.domain.TranscoderPort
import com.sarge.localflix.core.domain.VideoTrackInfo
import org.json.JSONObject
import java.io.FilterInputStream
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * How LocalFlix asks ffmpeg to convert a movie. One place, used by the Windows app and the phone app.
 *
 * The input flags make ffmpeg forgiving with damaged files (broken index, bad timestamps, corrupt frames):
 * it drops what it cannot read and keeps going, instead of stopping. The output is always the same
 * simple stream every TV understands: fragmented MP4 with H.264 video (or the original video) and stereo AAC.
 */
object FfmpegCommands {

    /** Speed and size limits for converting the video. A phone uses [PHONE]: smaller picture, fastest preset. */
    data class VideoProfile(val maxWidth: Int, val preset: String, val crf: Int)

    val DESKTOP = VideoProfile(maxWidth = 1920, preset = "veryfast", crf = 23)
    val PHONE = VideoProfile(maxWidth = 1280, preset = "ultrafast", crf = 25)

    /** Flags that go before `-i`: be tolerant of damaged input. */
    val TOLERANT_INPUT = listOf(
        "-fflags", "+genpts+discardcorrupt+igndts",
        "-err_detect", "ignore_err",
    )

    fun transcode(
        ffmpeg: String,
        input: String,
        startSec: Double,
        audioTrack: Int,
        copyVideo: Boolean,
        profile: VideoProfile = DESKTOP,
    ): List<String> {
        val cmd = ArrayList<String>()
        cmd += listOf(ffmpeg, "-hide_banner", "-nostdin", "-v", "error")
        cmd += TOLERANT_INPUT
        if (startSec > 0.0) cmd += listOf("-ss", String.format(Locale.US, "%.2f", startSec))
        cmd += listOf("-i", input, "-map", "0:v:0", "-map", "0:a:${audioTrack.coerceAtLeast(0)}?")
        if (copyVideo) {
            cmd += listOf("-c:v", "copy")
        } else {
            cmd += listOf(
                "-c:v", "libx264", "-preset", profile.preset, "-crf", profile.crf.toString(),
                "-vf", "scale='min(${profile.maxWidth},iw)':-2,format=yuv420p",
            )
        }
        cmd += listOf(
            "-c:a", "aac", "-b:a", "160k", "-ac", "2",
            "-sn", "-avoid_negative_ts", "make_zero", "-max_muxing_queue_size", "2048",
            "-movflags", "frag_keyframe+empty_moov+default_base_moof", "-f", "mp4", "-",
        )
        return cmd
    }
}

/**
 * A [TranscoderPort] that runs ffmpeg/ffprobe as separate programs. Used by the phone app.
 *
 * @param inputFor where ffmpeg reads the movie: a file path, or this server's own `/media/<id>` address when the
 *   movie lives behind an Android content URI (ffmpeg reads it over HTTP, with seeking).
 * @param environment extra environment, e.g. LD_LIBRARY_PATH so ffmpeg finds its libraries on Android.
 * @param oneAtATime stop the previous conversion when a new one starts. A phone cannot run two at once well,
 *   and a seek on the TV always starts a new one.
 */
class FfmpegTranscoder(
    private val ffmpegPath: String,
    private val ffprobePath: String?,
    private val inputFor: (MovieItem) -> String?,
    private val environment: Map<String, String> = emptyMap(),
    private val profile: FfmpegCommands.VideoProfile = FfmpegCommands.PHONE,
    private val oneAtATime: Boolean = true,
) : TranscoderPort {

    override val isAvailable: Boolean = true

    private val active = AtomicReference<Process?>(null)
    private val probeCache = object : LinkedHashMap<String, MediaProbe>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaProbe>?) = size > 200
    }

    override fun probe(movie: MovieItem): MediaProbe? {
        val key = movie.id + ":" + movie.size
        synchronized(probeCache) { probeCache[key]?.let { return it } }
        val probe = ffprobePath ?: return null
        val input = inputFor(movie) ?: return null
        val raw = runCapture(listOf(probe, "-v", "error", "-print_format", "json", "-show_streams", "-show_format", input), 30)
            ?: return null
        val data = runCatching { JSONObject(String(raw, Charsets.UTF_8)) }.getOrNull() ?: return null
        val result = parseProbe(data)
        synchronized(probeCache) { probeCache[key] = result }
        return result
    }

    override fun openTranscodeStream(movie: MovieItem, startSec: Double, audioTrack: Int, copyVideo: Boolean): InputStream? {
        val input = inputFor(movie) ?: return null
        val cmd = FfmpegCommands.transcode(ffmpegPath, input, startSec, audioTrack, copyVideo, profile)
        val proc = start(cmd) ?: return null
        if (oneAtATime) active.getAndSet(proc)?.let { old -> runCatching { old.destroyForcibly() } }
        return object : FilterInputStream(proc.inputStream) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    runCatching { proc.destroyForcibly() }
                    active.compareAndSet(proc, null)
                }
            }
        }
    }

    override fun extractEmbeddedSubSrt(movie: MovieItem, subIndex: Int): ByteArray? {
        val input = inputFor(movie) ?: return null
        return runCapture(
            listOf(ffmpegPath, "-v", "error", "-nostdin") + FfmpegCommands.TOLERANT_INPUT +
                listOf("-i", input, "-map", "0:s:${subIndex.coerceAtLeast(0)}", "-f", "srt", "-"),
            120,
        )?.takeIf { it.isNotEmpty() }
    }

    private fun start(cmd: List<String>): Process? = runCatching {
        ProcessBuilder(cmd)
            // Redirect.DISCARD does not exist before Android 13 (API 33), so write ffmpeg's messages to /dev/null instead.
            .redirectError(ProcessBuilder.Redirect.appendTo(java.io.File("/dev/null")))
            .apply { environment().putAll(this@FfmpegTranscoder.environment) }
            .start()
    }.getOrNull()

    private fun runCapture(cmd: List<String>, timeoutSec: Long): ByteArray? {
        val proc = start(cmd) ?: return null
        return try {
            val out = proc.inputStream.use { it.readBytes() }
            if (!proc.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                proc.destroyForcibly(); null
            } else if (proc.exitValue() == 0) out else null
        } catch (_: Exception) {
            runCatching { proc.destroyForcibly() }
            null
        }
    }

    companion object {
        /** Turns ffprobe's JSON into a [MediaProbe]. */
        fun parseProbe(data: JSONObject): MediaProbe {
            val duration = data.optJSONObject("format")?.optString("duration")?.toDoubleOrNull()
            var video: VideoTrackInfo? = null
            val audio = ArrayList<AudioTrackInfo>()
            val subs = ArrayList<EmbeddedSubInfo>()
            val streams = data.optJSONArray("streams")
            if (streams != null) {
                for (i in 0 until streams.length()) {
                    val st = streams.getJSONObject(i)
                    val tags = st.optJSONObject("tags")
                    fun tag(name: String) = tags?.keys()?.asSequence()?.firstOrNull { it.equals(name, true) }?.let { tags.optString(it) }.orEmpty()
                    val picture = st.optJSONObject("disposition")?.optInt("attached_pic", 0) == 1
                    when (st.optString("codec_type")) {
                        "video" -> if (!picture && video == null && tag("filename").isEmpty()) {
                            video = VideoTrackInfo(
                                codec = st.optString("codec_name").ifEmpty { null },
                                width = st.optInt("width").takeIf { it > 0 },
                                height = st.optInt("height").takeIf { it > 0 },
                            )
                        }
                        "audio" -> audio += AudioTrackInfo(
                            index = audio.size,
                            codec = st.optString("codec_name").ifEmpty { null },
                            lang = tag("language"),
                            title = tag("title"),
                            channels = st.optInt("channels").takeIf { it > 0 },
                        )
                        "subtitle" -> subs += EmbeddedSubInfo(
                            index = subs.size,
                            codec = st.optString("codec_name").ifEmpty { null },
                            lang = tag("language"),
                            title = tag("title"),
                        )
                    }
                }
            }
            return MediaProbe(duration, video, audio, subs)
        }
    }
}
