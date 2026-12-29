// SPDX-License-Identifier: GPL-3.0-or-later

package com.sarge.localflix.server

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.sarge.localflix.core.domain.Cue
import com.sarge.localflix.core.media.SubtitleSync
import com.sarge.localflix.core.media.SyncNoMatch
import com.sarge.localflix.core.media.SyncResult
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Fits a subtitle to the speech in a movie, on the phone. ffmpeg knows every sound format but this build of it can
 * only write compressed sound, so it writes a small AAC file, which the phone's own decoder turns back into samples.
 */
internal class PhoneSubtitleSync(
    private val ffmpeg: String,
    private val environment: Map<String, String>,
    private val cache: File,
) {
    @Synchronized
    fun run(input: String, cues: List<Cue>): SyncResult {
        val sound = File(cache, "listen.m4a")
        try {
            extract(input, sound)
            val levels = listen(sound)
            val fit = Zsync.align(
                levels,
                IntArray(cues.size) { (cues[it].start * 1000).toInt() },
                IntArray(cues.size) { (cues[it].end * 1000).toInt() },
                BooleanArray(cues.size) { SubtitleSync.spoken(cues[it].text) },
            )
            if (fit == null || fit.size != 3 + cues.size * 2) throw SyncNoMatch()
            return SubtitleSync.read(listOf("${fit[0]} ${fit[1]}") + cues.indices.map { "${fit[3 + it * 2]} ${fit[4 + it * 2]}" }, cues)
        } finally {
            sound.delete()
        }
    }

    private fun extract(input: String, to: File) {
        // aresample pads with silence when the sound starts after the picture, or has gaps.
        val command = listOf(ffmpeg, "-v", "error", "-nostdin", "-y", "-i", input, "-map", "0:a:0", "-vn", "-sn",
            "-af", "aresample=async=1:first_pts=0", "-ac", "1", "-ar", "16000", "-c:a", "aac", "-b:a", "48k", "-f", "ipod", to.path)
        val process = ProcessBuilder(command)
            .redirectOutput(File("/dev/null"))
            .redirectError(File("/dev/null"))
            .apply { environment().putAll(this@PhoneSubtitleSync.environment) }
            .start()
        if (!process.waitFor(20, TimeUnit.MINUTES)) {
            process.destroyForcibly()
            error("Listening to the video took too long.")
        }
        if (process.exitValue() != 0) error("Couldn't listen to this video's sound.")
    }

    private fun listen(sound: File): ByteArray {
        val extractor = MediaExtractor()
        val levels = java.io.ByteArrayOutputStream()
        val listener = Zsync.open()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(sound.path)
            val format = extractor.getTrackFormat(0)
            extractor.selectTrack(0)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            decoder.configure(format, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            var rate = 16_000
            var channels = 1
            var float = false
            var sent = false
            while (true) {
                if (!sent) {
                    val i = decoder.dequeueInputBuffer(0)
                    if (i >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(i)!!, 0)
                        sent = size < 0
                        decoder.queueInputBuffer(i, 0, size.coerceAtLeast(0), extractor.sampleTime.coerceAtLeast(0), if (sent) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        extractor.advance()
                    }
                }
                val o = decoder.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val now = decoder.outputFormat
                    rate = now.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = now.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = now.containsKey(MediaFormat.KEY_PCM_ENCODING) && now.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    if (info.size > 0 && !Zsync.feed(listener, decoder.getOutputBuffer(o)!!, info.offset, info.size, rate, channels, float)) {
                        error("Couldn't listen to this video's sound.")
                    }
                    decoder.releaseOutputBuffer(o, false)
                    Zsync.take(listener)?.let(levels::write)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            return levels.toByteArray()
        } finally {
            runCatching { codec?.stop() }
            codec?.release()
            extractor.release()
            Zsync.close(listener)
        }
    }
}
