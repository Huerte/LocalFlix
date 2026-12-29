package com.sarge.localflix.domain.model

import com.sarge.localflix.AudioInfo
import com.sarge.localflix.SubTrack

data class TvMovie(
    val id: String,
    val title: String,
    val year: Int?,
    val ext: String,
    val sizeBytes: Long,
    val sizeDisplay: String,
    val folder: String,
    val categoryId: String,
    val categoryLabel: String,
    val genres: List<String>,
    val addedEpochSec: Long,
    val posterReady: Boolean,
    val posterPending: Boolean = false,
    val posterVersion: Int,
    val subtitleCount: Int,
    val durationSeconds: Double,
) {
    /** All genre and category labels normalized for display and filtering. */
    val allGenres: List<String>
        get() {
            if (genres.isNotEmpty()) return genres
            return if (categoryId != "other" && categoryLabel.isNotBlank()) listOf(categoryLabel) else emptyList()
        }

    fun posterUrl(serverUrl: String, widthPx: Int = 420): String =
        "$serverUrl/poster/$id?v=$posterVersion&w=$widthPx"
}

data class MovieDetails(
    val movie: TvMovie,
    val overview: String,
    val videoHeight: Int,
    val durationSeconds: Double,
    val subtitles: List<SubTrack>,
    val audioTracks: List<AudioInfo>,
    val nextMovieId: String?,
)

data class ServerInfo(
    val name: String,
    val version: String,
    val movieCount: Int,
    val ffmpegAvailable: Boolean,
    val posterPendingCount: Int,
)

data class WatchProgress(
    val movieId: String,
    val positionSeconds: Double,
    val durationSeconds: Double,
    val watched: Boolean,
    val updatedAtMs: Long,
) {
    val isResumable: Boolean
        get() = !watched && positionSeconds > 10.0 &&
            (durationSeconds <= 0.0 || positionSeconds < durationSeconds - 30.0)

    val progressFraction: Float
        get() = if (durationSeconds > 0.0 && !watched) {
            (positionSeconds / durationSeconds).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
}

enum class SuggestionBadgeKind {
    RESUME,
    NEXT_EPISODE,
    MATCH,
    NEW_RELEASE,
}

data class SuggestedMovie(
    val movie: TvMovie,
    val matchPercent: Int,
    val badgeText: String,
    val badgeKind: SuggestionBadgeKind,
    val reasonTag: String,
)

data class HomeRow(
    val id: String,
    val title: String,
    val movies: List<TvMovie>,
    val suggestionMeta: Map<String, SuggestedMovie> = emptyMap(),
)

data class HomeFeed(
    val spotlight: List<SuggestedMovie>,
    val rows: List<HomeRow>,
)

