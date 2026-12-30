package com.sarge.localflix.presentation.viewmodel

import com.sarge.localflix.AudioInfo
import com.sarge.localflix.PlayRequest
import com.sarge.localflix.SubTrack
import com.sarge.localflix.domain.model.BrowseFilter
import com.sarge.localflix.domain.model.EraBucket
import com.sarge.localflix.domain.model.MovieDetails
import com.sarge.localflix.domain.model.SortDirection
import com.sarge.localflix.domain.model.SortField
import com.sarge.localflix.domain.model.TvMovie
import com.sarge.localflix.domain.model.WatchProgress
import com.sarge.localflix.domain.model.WatchStatusFilter
import com.sarge.localflix.domain.repository.LibraryRepository
import com.sarge.localflix.domain.repository.OnlineSubtitleRepository
import com.sarge.localflix.domain.repository.ProgressRepository
import com.sarge.localflix.domain.repository.ServerRepository
import com.sarge.localflix.domain.usecase.FilterMoviesUseCase
import com.sarge.localflix.domain.usecase.SmartSuggestionEngine
import com.sarge.localflix.presentation.state.ConnectionPhase
import com.sarge.localflix.presentation.state.TvTab
import com.sarge.localflix.presentation.state.TvUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class TvMainController(
    private val scope: CoroutineScope,
    val serverRepo: ServerRepository,
    val libraryRepo: LibraryRepository,
    val progressRepo: ProgressRepository,
    val onlineSubtitleRepo: OnlineSubtitleRepository,
    private val suggestionEngine: SmartSuggestionEngine = SmartSuggestionEngine(),
    private val filterUseCase: FilterMoviesUseCase = FilterMoviesUseCase(),
) {
    private val _state = MutableStateFlow(
        TvUiState(
            progressMap = progressRepo.loadLocalProgress(),
            recentSearches = serverRepo.getRecentSearches(),
        )
    )
    val state: StateFlow<TvUiState> = _state.asStateFlow()

    private var connectJob: Job? = null
    private var autoRetryJob: Job? = null
    private var pollJob: Job? = null

    fun startDiscovery() {
        connectJob?.cancel()
        autoRetryJob?.cancel()
        connectJob = scope.launch {
            _state.update {
                it.copy(phase = ConnectionPhase.SEARCHING, statusMessage = "Searching Wi-Fi...")
            }
            val found = serverRepo.findActiveServer()
            if (found != null) {
                onServerConnected(found.url, found.displayName)
            } else {
                _state.update {
                    it.copy(
                        phase = ConnectionPhase.NOT_FOUND,
                        statusMessage = "Start LocalFlix on your PC or phone",
                    )
                }
                startSilentAutoRetry()
            }
        }
    }

    fun connectManual(rawInput: String) {
        val normalized = serverRepo.normalizeManualAddress(rawInput)
        if (normalized == null) {
            _state.update {
                it.copy(
                    phase = ConnectionPhase.MANUAL_ERROR,
                    statusMessage = "Invalid address (example: 192.168.1.10:8080)",
                )
            }
            return
        }
        connectJob?.cancel()
        autoRetryJob?.cancel()
        connectJob = scope.launch {
            _state.update {
                it.copy(phase = ConnectionPhase.SEARCHING, statusMessage = "Connecting to $normalized...")
            }
            if (serverRepo.verifyServer(normalized)) {
                onServerConnected(normalized, normalized.removePrefix("http://").removePrefix("https://"))
            } else {
                _state.update {
                    it.copy(
                        phase = ConnectionPhase.MANUAL_ERROR,
                        statusMessage = "No server responded at $normalized",
                    )
                }
            }
        }
    }

    private suspend fun onServerConnected(url: String, label: String) {
        serverRepo.saveServerUrl(url)
        _state.update {
            it.copy(
                phase = ConnectionPhase.CONNECTED,
                serverUrl = url,
                serverLabel = label,
                isOfflineBannerVisible = false,
                isLoadingLibrary = it.movies.isEmpty(),
            )
        }
        refreshLibrary(silent = false)
        startBackgroundPoll()
    }

    private fun startSilentAutoRetry() {
        autoRetryJob?.cancel()
        autoRetryJob = scope.launch {
            var waitMs = 2500L
            while (true) {
                delay(waitMs)
                val found = serverRepo.findActiveServer()
                if (found != null) {
                    onServerConnected(found.url, found.displayName)
                    return@launch
                }
                waitMs = (waitMs * 3 / 2).coerceAtMost(7000L)
            }
        }
    }

    /**
     * Cheap liveness ping every few seconds (the old loop only looked every 40 s, which is why a dead server
     * took so long to notice). Two misses in a row means the server is gone: show the banner and hunt for a new one.
     * A server that still answers is never replaced, so a flaky ping cannot make the TV flip between servers.
     */
    private fun startBackgroundPoll() {
        pollJob?.cancel()
        pollJob = scope.launch {
            var misses = 0
            var sinceFullRefreshMs = 0L
            while (true) {
                val offline = _state.value.isOfflineBannerVisible
                val waitMs = if (offline || misses > 0) 3_000L else 6_000L
                delay(waitMs)
                sinceFullRefreshMs += waitMs
                val url = _state.value.serverUrl
                if (url.isEmpty()) continue

                if (serverRepo.verifyServer(url)) {
                    misses = 0
                    val pendingPosters = (_state.value.serverInfo?.posterPendingCount ?: 0) > 0
                    val due = if (pendingPosters) 4_000L else 40_000L
                    if (_state.value.isOfflineBannerVisible || sinceFullRefreshMs >= due) {
                        sinceFullRefreshMs = 0L
                        refreshLibrary(silent = true)
                    }
                } else {
                    misses++
                    if (misses >= 2) {
                        _state.update { it.copy(isOfflineBannerVisible = true) }
                        if (rediscoverServer()) {
                            misses = 0
                            sinceFullRefreshMs = 0L
                        }
                    }
                }
            }
        }
    }

    private var rediscovering = false

    /**
     * Looks for a server again (saved address, Wi-Fi broadcast, port sweep) and moves to it when one answers.
     * Returns true when the TV is now talking to a working server. Safe to call from the poll and the refresh button.
     */
    private suspend fun rediscoverServer(): Boolean {
        if (rediscovering) return false
        rediscovering = true
        try {
            val found = serverRepo.findActiveServer() ?: return false
            serverRepo.saveServerUrl(found.url)
            _state.update { it.copy(serverUrl = found.url, serverLabel = found.displayName) }
            return refreshLibrary(silent = true)
        } finally {
            rediscovering = false
        }
    }

    suspend fun refreshLibrary(silent: Boolean): Boolean {
        val url = _state.value.serverUrl
        if (url.isEmpty()) return false
        if (!silent) {
            _state.update { it.copy(isLoadingLibrary = it.movies.isEmpty()) }
        }
        return try {
            val (movies, info) = libraryRepo.fetchLibrary(url)
            val syncedProgress = progressRepo.syncWithServer(url)
            applyLibraryAndProgress(movies, syncedProgress, info)
            true
        } catch (e: Exception) {
            _state.update {
                it.copy(isLoadingLibrary = false, isOfflineBannerVisible = true)
            }
            false
        }
    }

    fun triggerServerRescan(onMessage: (String) -> Unit) {
        val url = _state.value.serverUrl
        if (url.isEmpty()) return
        scope.launch {
            onMessage("Syncing library...")
            val ok = try {
                libraryRepo.triggerRescan(url)
                refreshLibrary(silent = true)
            } catch (e: Exception) {
                false
            }
            if (ok) {
                onMessage("Synced ${_state.value.movies.size} titles")
                return@launch
            }
            // The current server did not answer: this button now also looks for a different one.
            onMessage("Looking for a server...")
            if (rediscoverServer()) {
                onMessage("Connected to ${_state.value.serverLabel}")
            } else {
                onMessage("No server found. Start LocalFlix on your PC or phone.")
            }
        }
    }

    fun selectTab(tab: TvTab) {
        _state.update { cur ->
            val defaultSearch = if (tab == TvTab.SEARCH && cur.searchQuery.isBlank()) {
                cur.homeFeed.rows.firstOrNull()?.movies ?: cur.movies.take(24)
            } else {
                cur.searchResults
            }
            cur.copy(activeTab = tab, searchResults = defaultSearch)
        }
    }

    fun setSpotlightIndex(index: Int) {
        _state.update { cur ->
            val max = cur.homeFeed.spotlight.size
            if (max == 0) cur else cur.copy(spotlightIndex = index.coerceIn(0, max - 1))
        }
    }

    fun updateBrowseFilter(transform: (BrowseFilter) -> BrowseFilter) {
        _state.update { cur ->
            val nextFilter = transform(cur.browseFilter)
            val results = filterUseCase.execute(cur.movies, nextFilter, cur.progressMap)
            cur.copy(browseFilter = nextFilter, browseResults = results)
        }
    }

    fun resetBrowseFilters() {
        updateBrowseFilter { BrowseFilter(sortField = it.sortField, sortDirection = it.sortDirection) }
    }

    fun updateSearchQuery(query: String, commitRecent: Boolean = false) {
        if (commitRecent && query.trim().length >= 2) {
            serverRepo.addRecentSearch(query.trim())
        }
        _state.update { cur ->
            val results = if (query.isBlank()) {
                cur.homeFeed.rows.firstOrNull()?.movies ?: cur.movies.take(24)
            } else {
                filterUseCase.execute(cur.movies, BrowseFilter(query = query), cur.progressMap)
            }
            cur.copy(
                searchQuery = query,
                searchResults = results,
                recentSearches = if (commitRecent) serverRepo.getRecentSearches() else cur.recentSearches,
            )
        }
    }

    fun clearRecentSearches() {
        serverRepo.clearRecentSearches()
        _state.update { it.copy(recentSearches = emptyList()) }
    }

    fun moreLikeThis(movie: TvMovie): List<TvMovie> {
        val cur = _state.value
        return suggestionEngine.moreLikeThis(movie, cur.movies, cur.progressMap, limit = 6)
    }

    fun onPlayerClosed(movieId: String, positionSeconds: Double, finished: Boolean) {
        val cur = _state.value
        val dur = cur.movies.firstOrNull { it.id == movieId }?.durationSeconds ?: 0.0
        val updatedProgress = progressRepo.recordProgress(cur.serverUrl, movieId, positionSeconds, dur, finished)
        applyLibraryAndProgress(cur.movies, updatedProgress, cur.serverInfo)
    }

    suspend fun buildPlayRequest(
        movie: TvMovie,
        explicitStartSeconds: Double? = null,
        preloadedDetails: MovieDetails? = null,
    ): PlayRequest? {
        val cur = _state.value
        val baseUrl = cur.serverUrl.ifEmpty { return null }
        val details = preloadedDetails ?: runCatching {
            libraryRepo.fetchMovieDetails(baseUrl, movie, cur.serverInfo?.ffmpegAvailable == true)
        }.getOrNull()

        val prog = cur.progressMap[movie.id]
        val startSec = when {
            explicitStartSeconds != null -> explicitStartSeconds
            prog?.isResumable == true -> prog.positionSeconds
            else -> 0.0
        }
        val askResume = explicitStartSeconds == null && prog?.isResumable == true
        val nextId = details?.nextMovieId
        val nextTitle = nextId?.let { nid -> cur.movies.firstOrNull { it.id == nid }?.title }

        return PlayRequest(
            id = movie.id,
            title = movie.title,
            streamUrl = "$baseUrl/media/${movie.id}",
            transcodeUrl = "$baseUrl/transcode/${movie.id}",
            startSeconds = startSec,
            durationSeconds = details?.durationSeconds ?: movie.durationSeconds,
            subtitles = details?.subtitles ?: emptyList<SubTrack>(),
            audio = details?.audioTracks ?: emptyList<AudioInfo>(),
            nextId = nextId,
            nextTitle = nextTitle,
            ffmpeg = cur.serverInfo?.ffmpegAvailable == true,
            year = movie.year ?: 0,
            ext = movie.ext,
            height = details?.videoHeight ?: 0,
            askResume = askResume,
        )
    }

    private fun applyLibraryAndProgress(
        movies: List<TvMovie>,
        progress: Map<String, WatchProgress>,
        info: com.sarge.localflix.domain.model.ServerInfo?,
    ) {
        _state.update { cur ->
            val feed = suggestionEngine.buildHomeFeed(movies, progress)
            val facets = filterUseCase.extractFacets(movies)
            val validGenres = facets.genres.map { it.first }.toSet()
            val cleanFilter = cur.browseFilter.copy(
                selectedGenres = cur.browseFilter.selectedGenres.intersect(validGenres),
            )
            val browseRes = filterUseCase.execute(movies, cleanFilter, progress)
            val searchRes = if (cur.searchQuery.isBlank()) {
                feed.rows.firstOrNull()?.movies ?: movies.take(24)
            } else {
                filterUseCase.execute(movies, BrowseFilter(query = cur.searchQuery), progress)
            }
            val safeSpotIdx = if (feed.spotlight.isEmpty()) 0 else cur.spotlightIndex.coerceIn(0, feed.spotlight.lastIndex)
            cur.copy(
                movies = movies,
                serverInfo = info ?: cur.serverInfo,
                progressMap = progress,
                homeFeed = feed,
                spotlightIndex = safeSpotIdx,
                browseFilter = cleanFilter,
                browseResults = browseRes,
                facets = facets,
                searchResults = searchRes,
                isLoadingLibrary = false,
                isOfflineBannerVisible = false,
            )
        }
    }
}

