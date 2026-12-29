package com.sarge.localflix.server

import android.content.Context
import com.sarge.localflix.core.domain.Cue
import com.sarge.localflix.core.domain.MovieItem
import com.sarge.localflix.core.domain.NoOpTranscoder
import com.sarge.localflix.core.domain.TranscoderPort
import com.sarge.localflix.core.media.FfmpegCommands
import com.sarge.localflix.core.media.FfmpegTranscoder
import java.io.File

/**
 * ffmpeg on the phone, used only as a guard: the TV plays files directly, and asks for a conversion only when it
 * cannot (unusual format, damaged file). See docs/phone-server.md.
 *
 * ffmpeg ships inside the APK as native libraries (built by .github/workflows/ffmpeg-android.yml from the official
 * ffmpeg source). Android unpacks them to nativeLibraryDir, the one app folder it allows programs to run from.
 * The programs are named libffmpeg.so and libffprobe.so only so that Android unpacks them; they are executables.
 * On a phone without them (for example a 32-bit-only build, or a build made without internet) the server simply
 * plays files as they are, like before.
 */
object PhoneFfmpeg {

    fun transcoder(context: Context, port: Int): TranscoderPort {
        val dir = File(context.applicationInfo.nativeLibraryDir ?: return NoOpTranscoder)
        val ffmpeg = File(dir, "libffmpeg.so").takeIf { it.isFile } ?: return NoOpTranscoder
        val ffprobe = File(dir, "libffprobe.so").takeIf { it.isFile }
        val environment = mapOf("LD_LIBRARY_PATH" to dir.absolutePath)
        // A real path when Android lets us read it; otherwise ffmpeg reads the movie from this server itself.
        val inputFor = { movie: MovieItem -> movie.localFile?.takeIf { it.canRead() }?.absolutePath ?: "http://127.0.0.1:$port/media/${movie.id}" }
        val converter = FfmpegTranscoder(
            ffmpegPath = ffmpeg.absolutePath,
            ffprobePath = ffprobe?.absolutePath,
            inputFor = inputFor,
            environment = environment,
            profile = FfmpegCommands.PHONE,
            oneAtATime = true,
        )
        if (!Zsync.ready) return converter
        val sync = PhoneSubtitleSync(ffmpeg.absolutePath, environment, context.cacheDir)
        return object : TranscoderPort by converter {
            override val canSyncSubtitles = true
            override fun syncSubtitle(movie: MovieItem, cues: List<Cue>) = sync.run(inputFor(movie), cues)
        }
    }
}
