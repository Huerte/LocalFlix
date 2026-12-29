package com.sarge.localflix.presentation.state

import com.sarge.localflix.domain.model.BrowseFilter
import com.sarge.localflix.domain.model.HomeFeed
import com.sarge.localflix.domain.model.ServerInfo
import com.sarge.localflix.domain.model.TvMovie
import com.sarge.localflix.domain.model.WatchProgress
import com.sarge.localflix.domain.usecase.AvailableFacets

enum class TvTab {
    SEARCH,
    HOME,
    BROWSE,
}

enum class ConnectionPhase {
    SEARCHING,
    CONNECTED,
    NOT_FOUND,
    MANUAL_ERROR,
}

data class TvUiState(
    val phase: ConnectionPhase = ConnectionPhase.SEARCHING,
    val statusMessage: String = "Finding server...",
    val serverUrl: String = "",
    val serverLabel: String = "",
    val isOfflineBannerVisible: Boolean = false,
    val activeTab: TvTab = TvTab.HOME,
    val movies: List<TvMovie> = emptyList(),
    val serverInfo: ServerInfo? = null,
    val progressMap: Map<String, WatchProgress> = emptyMap(),
    val homeFeed: HomeFeed = HomeFeed(emptyList(), emptyList()),
    val spotlightIndex: Int = 0,
    val browseFilter: BrowseFilter = BrowseFilter(),
    val browseResults: List<TvMovie> = emptyList(),
    val facets: AvailableFacets = AvailableFacets(emptyList(), emptyList(), emptyList()),
    val searchQuery: String = "",
    val searchResults: List<TvMovie> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val isLoadingLibrary: Boolean = false,
)

