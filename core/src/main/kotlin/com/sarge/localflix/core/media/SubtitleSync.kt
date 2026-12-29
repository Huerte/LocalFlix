// The matching is ZPlayer's, https://github.com/Huerte/ZPlayer (GPL-3.0-or-later), in the native folder.

package com.sarge.localflix.core.media

import com.sarge.localflix.core.domain.Cue
import java.io.File
import java.util.concurrent.TimeUnit

/** [cues] have their new times. Lines whose scene the video doesn't have are left out and counted in [missing]. */
class SyncResult(val cues: List<Cue>, val parts: Int, val missing: Int)

/** The subtitle clearly belongs to something else, or there is too little speech to tell. */
class SyncNoMatch : Exception("This subtitle doesn't match what is said in the video. Try another one.")

object SubtitleSync {
    /** In hundredths. Right subtitles score above 270 and wrong ones below 135, measured on real films with scenes cut out. */
    private const val SURE = 170
    private val notes = Regex("""\[[^\]]*]|\([^)]*\)""")

    /** False for descriptions of sounds and for songs, which say nothing about when someone talks. */
    fun spoken(text: String): Boolean {
        if ('\u266a' in text || '\u266b' in text || text.trimStart().startsWith("#")) return false
        return notes.replace(text, "").count { it.isLetter() } > 1
    }

    /** ffmpeg decodes the sound and pipes it to zsync, which finds the speech and fits the lines to it. */
    fun run(ffmpeg: String, zsync: String, video: File, cues: List<Cue>): SyncResult {
        val list = File.createTempFile("cues", ".txt")
        val out = File.createTempFile("fit", ".txt")
        try {
            list.writeText(cues.joinToString("\n") { "${(it.start * 1000).toLong()} ${(it.end * 1000).toLong()} ${if (spoken(it.text)) 1 else 0}" })
            // aresample pads with silence when the sound starts after the picture, or has gaps.
            val decode = ProcessBuilder(ffmpeg, "-v", "error", "-nostdin", "-i", video.absolutePath, "-map", "0:a:0", "-vn", "-sn",
                "-af", "aresample=async=1:first_pts=0", "-ac", "1", "-ar", "16000", "-f", "s16le", "-")
                .redirectError(ProcessBuilder.Redirect.DISCARD)
            val match = ProcessBuilder(zsync, list.absolutePath).redirectOutput(out).redirectError(ProcessBuilder.Redirect.DISCARD)
            val running = ProcessBuilder.startPipeline(listOf(decode, match))
            if (!running.last().waitFor(20, TimeUnit.MINUTES)) {
                running.forEach { it.destroyForcibly() }
                error("Listening to the video took too long.")
            }
            running.first().destroy()
            if (running.last().exitValue() != 0) throw SyncNoMatch()
            return read(out.readLines(), cues)
        } finally {
            list.delete()
            out.delete()
        }
    }

    fun read(lines: List<String>, cues: List<Cue>): SyncResult {
        val head = lines.firstOrNull()?.split(' ')?.map { it.toInt() }
        if (head == null || head[0] < SURE || lines.size != cues.size + 1) throw SyncNoMatch()
        val fitted = cues.indices.mapNotNull { i ->
            val (a, b) = lines[i + 1].split(' ').map { it.toLong() }
            if (a < 0) null else Cue(a / 1000.0, b / 1000.0, cues[i].text)
        }.sortedBy { it.start }
        return SyncResult(fitted, head[1], cues.size - fitted.size)
    }
}
