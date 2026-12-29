package com.sarge.localflix.domain.model

import com.sarge.localflix.Cue
import com.sarge.localflix.SubTrack

enum class SubtitleProvider(val label: String) {
    OPENSUBTITLES("OpenSubtitles"),
    SUBSOURCE("SubSource"),
}

data class RemoteSubtitleHit(
    val provider: SubtitleProvider,
    val remoteId: String,
    val fileName: String,
    val releaseName: String,
    val languageCode: String,
    val languageLabel: String,
    val downloadCount: Int,
    val hearingImpaired: Boolean,
)

data class InstalledSubtitleResult(
    val track: SubTrack?,
    val fallbackCues: List<Cue>,
    val displayLabel: String,
)

