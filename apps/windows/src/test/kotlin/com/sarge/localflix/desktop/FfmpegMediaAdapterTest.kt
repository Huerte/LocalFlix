package com.sarge.localflix.desktop

import com.sarge.localflix.desktop.platform.FfmpegMediaAdapter
import org.junit.Assert.assertTrue
import org.junit.Test

class FfmpegMediaAdapterTest {
    @Test
    fun buildsFragmentedMp4TranscodeCommand() {
        val cmd = FfmpegMediaAdapter.buildTranscodeCommand(
            ffmpeg = "C:/ffmpeg/ffmpeg.exe",
            moviePath = "D:/Movies/Sample.mkv",
            startSec = 42.5,
            audioTrack = 1,
            copyVideo = false,
        )
        assertTrue(cmd.contains("-ss"))
        assertTrue(cmd.contains("42.50"))
        assertTrue(cmd.contains("0:a:1?"))
        assertTrue(cmd.contains("libx264"))
        assertTrue(cmd.contains("frag_keyframe+empty_moov+default_base_moof"))
    }

    @Test
    fun buildsVideoCopyTranscodeCommand() {
        val cmd = FfmpegMediaAdapter.buildTranscodeCommand(
            ffmpeg = "ffmpeg",
            moviePath = "D:/Movies/Sample.mkv",
            startSec = 0.0,
            audioTrack = 0,
            copyVideo = true,
        )
        assertTrue(!cmd.contains("-ss"))
        assertTrue(cmd.contains("copy"))
    }
}

