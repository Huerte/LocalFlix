package com.sarge.localflix.domain.repository

import com.sarge.localflix.domain.model.InstalledSubtitleResult
import com.sarge.localflix.domain.model.MovieDetails
import com.sarge.localflix.domain.model.RemoteSubtitleHit
import com.sarge.localflix.domain.model.ServerInfo
import com.sarge.localflix.domain.model.TvMovie
import com.sarge.localflix.domain.model.WatchProgress

data class DiscoveredServer(
    val url: String,
    val displayName: String,
)

interface ServerRepository {
    fun getSavedServerUrl(): String
    fun saveServerUrl(url: String)
    fun normalizeManualAddress(raw: String): String?
    fun networkAddressHint(): String
    suspend fun findActiveServer(): DiscoveredServer?
    suspend fun verifyServer(url: String): Boolean
    fun getRecentSearches(): List<String>
    fun addRecentSearch(query: String)
    fun clearRecentSearches()
}

interface LibraryRepository {
    suspend fun fetchLibrary(serverUrl: String): Pair<List<TvMovie>, ServerInfo>
    suspend fun fetchMovieDetails(serverUrl: String, movie: TvMovie, ffmpegAvailable: Boolean): MovieDetails
    suspend fun triggerRescan(serverUrl: String): Int
}

interface ProgressRepository {
    fun loadLocalProgress(): Map<String, WatchProgress>
    suspend fun syncWithServer(serverUrl: String): Map<String, WatchProgress>
    fun recordProgress(
        serverUrl: String,
        movieId: String,
        positionSeconds: Double,
        durationSeconds: Double,
        finished: Boolean,
    ): Map<String, WatchProgress>
}

interface OnlineSubtitleRepository {
    suspend fun searchOnlineSubtitles(
        query: String,
        year: Int?,
        languageCode: String,
    ): List<RemoteSubtitleHit>

    suspend fun downloadAndAttachSubtitle(
        serverBaseUrl: String,
        movieId: String,
        hit: RemoteSubtitleHit,
    ): InstalledSubtitleResult
}
