package com.sarge.localflix

import com.sarge.localflix.presentation.view.useFocusInk
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sarge.localflix.data.network.LocalFlixApiClient
import com.sarge.localflix.data.repository.LibraryRepositoryImpl
import com.sarge.localflix.data.repository.ProgressRepositoryImpl
import com.sarge.localflix.data.repository.ServerRepositoryImpl
import com.sarge.localflix.data.subtitle.OnlineSubtitleRepositoryImpl
import com.sarge.localflix.databinding.ActivityMainBinding
import com.sarge.localflix.domain.model.BrowseFilter
import com.sarge.localflix.domain.model.EraBucket
import com.sarge.localflix.domain.model.SuggestedMovie
import com.sarge.localflix.data.image.PosterLoader
import com.sarge.localflix.presentation.view.PinnedLayoutManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import com.sarge.localflix.domain.model.MovieDetails
import com.sarge.localflix.domain.model.SortDirection
import com.sarge.localflix.domain.model.TvMovie
import com.sarge.localflix.domain.model.WatchStatusFilter
import com.sarge.localflix.presentation.adapter.HomeRowsAdapter
import com.sarge.localflix.presentation.adapter.PosterCardAdapter
import com.sarge.localflix.presentation.dialog.MovieDetailOverlay
import com.sarge.localflix.presentation.dialog.FilterPanel
import com.sarge.localflix.presentation.dialog.TvInputOverlay
import com.sarge.localflix.presentation.state.ConnectionPhase
import com.sarge.localflix.presentation.state.TvTab
import com.sarge.localflix.presentation.state.TvUiState
import com.sarge.localflix.presentation.view.SearchKeyboardBinder
import com.sarge.localflix.presentation.viewmodel.TvMainController
import kotlinx.coroutines.launch

/**
 * Pure Native Android TV MainActivity (zero WebView).
 * Implements deterministic Netflix-style D-pad zone navigation, Smart Suggestion Hero & rows,
 * Multi-Filter Browse grid, Split-Screen Search Keyboard, and native ExoPlayer handoff.
 */
class MainActivity : FragmentActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var controller: TvMainController
    private lateinit var homeAdapter: HomeRowsAdapter
    private lateinit var browseAdapter: PosterCardAdapter
    private lateinit var searchAdapter: PosterCardAdapter
    private lateinit var keyboardBinder: SearchKeyboardBinder

    private val uiHandler = Handler(Looper.getMainLooper())
    private var initialHomeFocused = false
    private var playerOpen = false
    private var lastDpadRepeatAt = 0L
    private var lastManualAddress = ""
    private var shownFilter: BrowseFilter? = null
    private var shownQuery = ""
    private var billboardId = ""
    private var pendingTab: TvTab? = null
    private var billboardJob: Job? = null
    private val overviews = HashMap<String, String>()

    private val playerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        playerOpen = false
        val d = res.data
        if (d != null) {
            val id = d.getStringExtra(PlayerActivity.RESULT_ID)
            val secs = d.getDoubleExtra(PlayerActivity.RESULT_SECONDS, 0.0)
            val finished = d.getBooleanExtra(PlayerActivity.RESULT_FINISHED, false)
            val nextId = d.getStringExtra(PlayerActivity.RESULT_NEXT_ID)
            if (!id.isNullOrEmpty()) {
                controller.onPlayerClosed(id, secs, finished)
            }
            if (!nextId.isNullOrEmpty()) {
                val nextMovie = controller.state.value.movies.firstOrNull { it.id == nextId }
                if (nextMovie != null) {
                    startPlayback(nextMovie, 0.0, null)
                }
            }
        } else {
            lifecycleScope.launch { controller.refreshLibrary(silent = true) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.connVersion.text = "v${BuildConfig.VERSION_NAME}"
        b.bootVersion.text = b.connVersion.text

        val api = LocalFlixApiClient()
        controller = TvMainController(
            scope = lifecycleScope,
            serverRepo = ServerRepositoryImpl(applicationContext, api),
            libraryRepo = LibraryRepositoryImpl(api),
            progressRepo = ProgressRepositoryImpl(applicationContext, api),
            onlineSubtitleRepo = OnlineSubtitleRepositoryImpl(),
        )

        setupConnectScreen()
        setupTopBar()
        setupHomeRecycler()
        setupBrowseSection()
        setupSearchSection()

        lifecycleScope.launch {
            controller.state.collect { render(it) }
        }
        controller.startDiscovery()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun setupConnectScreen() {
        b.connRetry.setOnClickListener { controller.startDiscovery() }
        b.connManualBtn.setOnClickListener { openServerDialog() }
        b.btnEmptyRescan.setOnClickListener { controller.triggerServerRescan(::showToast) }
        b.btnEmptyServer.setOnClickListener { openServerDialog() }
    }

    private fun setupTopBar() {
        val navButtons = listOf<View>(b.navSearch, b.navHome, b.navBrowse, b.btnRescan, b.btnServer)

        for (ib in listOf<ImageButton>(b.btnRescan, b.btnServer)) {
            ib.stateListAnimator = android.animation.AnimatorInflater.loadStateListAnimator(this, R.animator.focus_scale)
        }

        b.navSearch.setOnClickListener {
            controller.selectTab(TvTab.SEARCH)
            b.rvSearch.post { keyboardBinder.focusDefaultKey() }
        }
        b.navHome.setOnClickListener { controller.selectTab(TvTab.HOME) }
        b.navBrowse.setOnClickListener { controller.selectTab(TvTab.BROWSE) }
        b.btnRescan.setOnClickListener { controller.triggerServerRescan(::showToast) }
        b.btnServer.setOnClickListener { openServerDialog() }

        // Strict D-pad clamping inside Top Bar: Left/Right never wrap or jump; Down enters active page's primary zone!
        navButtons.forEachIndexed { idx, view ->
            view.setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> true
                    KeyEvent.KEYCODE_DPAD_LEFT -> { if (idx > 0) moveAlongTopBar(navButtons[idx - 1]); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { if (idx < navButtons.lastIndex) moveAlongTopBar(navButtons[idx + 1]); true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        showPendingTab()
                        focusPrimaryContentZone()
                    }
                    else -> false
                }
            }
        }
    }

    /**
     * The page follows the highlighted tab, so the two never disagree. It waits a moment so that passing
     * over a tab does not build its page. Only remote moves along the bar switch pages: focus that Android
     * drops onto a tab by itself must not.
     */
    private fun moveAlongTopBar(target: View) {
        uiHandler.removeCallbacks(tabSwitch)
        pendingTab = when (target.id) {
            R.id.navSearch -> TvTab.SEARCH
            R.id.navHome -> TvTab.HOME
            R.id.navBrowse -> TvTab.BROWSE
            else -> null
        }
        target.requestFocus()
        if (pendingTab != null) uiHandler.postDelayed(tabSwitch, 220)
    }

    private fun showPendingTab() {
        uiHandler.removeCallbacks(tabSwitch)
        tabSwitch.run()
    }

    private val tabSwitch = Runnable {
        pendingTab?.let { controller.selectTab(it) }
        pendingTab = null
    }

    private fun setupHomeRecycler() {
        b.rvHome.layoutManager = PinnedLayoutManager(this, RecyclerView.VERTICAL)
        b.rvHome.itemAnimator = null
        b.rvHome.setItemViewCacheSize(3)
        // Room below the last row so it can also glide to the top.
        b.rvHome.addOnLayoutChangeListener { v, _, top, _, bottom, _, _, _, _ ->
            val pad = (bottom - top - (244 * resources.displayMetrics.density).toInt()).coerceAtLeast(0)
            if (v.paddingBottom != pad) v.post { v.setPadding(0, 0, 0, pad) }
        }

        homeAdapter = HomeRowsAdapter(
            scope = lifecycleScope,
            onPlayMovie = { movie -> startPlayback(movie, null, null) },
            onShowDetails = { movie -> openMovieDetails(movie) },
            onMovieFocused = ::showInBillboard,
            onNavigateToTopBar = { b.navHome.requestFocus() },
            onNavigateToRow = ::focusHomeRow,
        )
        b.rvHome.adapter = homeAdapter
    }

    private fun focusHomeRow(targetAdapterPos: Int): Boolean {
        if (targetAdapterPos < 0 || targetAdapterPos >= homeAdapter.itemCount) return true
        // A row already on screen glides into place when focused; otherwise jump to it first.
        if (b.rvHome.findViewHolderForAdapterPosition(targetAdapterPos) == null) {
            (b.rvHome.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(targetAdapterPos, 0)
        }
        whenLaidOut(b.rvHome, targetAdapterPos) { vh ->
            if (vh is HomeRowsAdapter.RowHolder) {
                val targetCard = homeAdapter.preferredCardIndex(targetAdapterPos)
                whenLaidOut(vh.rowRv, targetCard) { card -> card.itemView.requestFocus() }
            }
        }
        return true
    }

    /** Title and facts change at once; artwork and synopsis wait until the cursor rests. */
    private fun showInBillboard(movie: TvMovie, suggestion: SuggestedMovie?) {
        if (billboardId == movie.id && billboardJob?.isCancelled == false) return
        billboardId = movie.id
        billboardJob?.cancel()
        billboardJob = lifecycleScope.launch {
            // Nothing above the rows changes while the cursor is still moving: text layout is costly.
            if (b.billTitle.text.isNotEmpty()) delay(160)
            updateBillboard(movie, suggestion)
        }
    }

    private suspend fun updateBillboard(movie: TvMovie, suggestion: SuggestedMovie?) {
        b.billTitle.text = movie.title

        val progress = controller.state.value.progressMap[movie.id]
        val left = if (progress?.isResumable == true && progress.durationSeconds > 0) {
            "${minutesText(progress.durationSeconds - progress.positionSeconds)} left"
        } else null
        val facts = listOfNotNull(
            suggestion?.badgeText?.takeIf { it != "Resume" },
            left,
            movie.year?.toString(),
            movie.durationSeconds.takeIf { it >= 60 && left == null }?.let(::minutesText),
            movie.allGenres.take(2).joinToString(", ").ifEmpty { null },
            if (movie.subtitleCount > 0) "CC" else null,
        ).joinToString("  ·  ")
        b.billMeta.text = facts
        b.billOverview.text = overviews[movie.id].orEmpty()

        delay(150)
        val url = controller.state.value.serverUrl
        if (url.isEmpty()) return
        PosterLoader.bindBackdrop(
            lifecycleScope,
            b.homeBackdrop,
            if (movie.posterReady) movie.posterUrl(url, 540) else null,
            fadeToPage = true,
        )
        if (movie.id !in overviews) {
            val details = runCatching { controller.libraryRepo.fetchMovieDetails(url, movie, false) }.getOrNull()
                ?: return
            overviews[movie.id] = details.overview
            if (billboardId == movie.id) b.billOverview.text = details.overview
        }
    }

    private fun minutesText(seconds: Double): String {
        val minutes = (seconds / 60).toInt().coerceAtLeast(1)
        return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
    }

    /** Runs [action] once the item at [position] exists on screen, scrolling to it if needed. */
    private fun whenLaidOut(
        rv: RecyclerView,
        position: Int,
        triesLeft: Int = 4,
        action: (RecyclerView.ViewHolder) -> Unit,
    ) {
        val vh = rv.findViewHolderForAdapterPosition(position)
        if (vh != null && !rv.isLayoutRequested) {
            action(vh)
            return
        }
        if (triesLeft <= 0) return
        if (vh == null && !rv.isLayoutRequested) rv.scrollToPosition(position)
        rv.post { whenLaidOut(rv, position, triesLeft - 1, action) }
    }

    /** A remote with nothing focused is stuck: put the focus back near where the user was. */
    private fun restoreFocusIfLost() {
        if (!hasWindowFocus() || controller.state.value.phase != ConnectionPhase.CONNECTED) return
        if (currentFocus?.isShown == true) return
        if (b.emptyLibraryPanel.visibility == View.VISIBLE) {
            b.btnEmptyRescan.requestFocus()
            return
        }
        when (controller.state.value.activeTab) {
            TvTab.HOME -> focusHomeRow(homeAdapter.positionOfRow(homeAdapter.lastFocusedRowId))
            TvTab.BROWSE -> if (b.rvBrowse.getChildAt(0)?.requestFocus() != true) b.navBrowse.requestFocus()
            TvTab.SEARCH -> keyboardBinder.focusDefaultKey()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) b.root.post { restoreFocusIfLost() }
    }

    private fun setupBrowseSection() {
        val cols = 6
        b.rvBrowse.layoutManager = preloadingGrid(cols)
        b.rvBrowse.itemAnimator = null
        b.rvBrowse.setItemViewCacheSize(18)

        browseAdapter = PosterCardAdapter(
            scope = lifecycleScope,
            cardWidthDp = 132,
            cardHeightDp = 198,
            cardMarginDp = 7,
            onMovieClicked = { movie -> openMovieDetails(movie) },
            onPlayKey = { movie -> startPlayback(movie, null, null) },
            onBoundaryKey = { keyCode, pos, count ->
                val col = pos % cols
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> col == 0
                    KeyEvent.KEYCODE_DPAD_RIGHT -> col == cols - 1 || pos >= count - 1
                    KeyEvent.KEYCODE_DPAD_UP -> if (pos < cols) { b.btnFilter.requestFocus(); true } else false
                    KeyEvent.KEYCODE_DPAD_DOWN -> clampGridDown(b.rvBrowse, pos, count, cols)
                    else -> false
                }
            }
        )
        b.rvBrowse.adapter = browseAdapter

        b.btnFilter.useFocusInk()
        b.btnFilter.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> b.navBrowse.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> focusFirstBrowseGridItem()
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                else -> false
            }
        }
        b.btnFilter.setOnClickListener {
            val facets = controller.state.value.facets
            FilterPanel.show(
                activity = this,
                genres = facets.genres.map { it.first to it.second },
                eras = facets.eras.map { it.first to it.second },
                formats = facets.formats.map { it.first to it.second },
                current = { controller.state.value.browseFilter },
                update = controller::updateBrowseFilter,
                onDismissed = { b.btnFilter.requestFocus() },
            )
        }
        b.btnBrowseClearEmpty.setOnClickListener {
            controller.resetBrowseFilters()
            b.btnFilter.requestFocus()
        }
        // The header only shows while you are on the top row, so the posters get the whole screen below it.
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, focused ->
            if (focused != null && focused.parent === b.rvBrowse) {
                val deep = b.rvBrowse.getChildAdapterPosition(focused) >= cols
                b.filterBar.visibility = if (deep) View.GONE else View.VISIBLE
            } else if (focused != null) {
                b.filterBar.visibility = View.VISIBLE
            }
        }
    }

    /** Down with nothing directly below: go to the last card of a short bottom row, never out of the grid. */
    private fun clampGridDown(rv: RecyclerView, pos: Int, count: Int, cols: Int): Boolean {
        if (pos + cols < count) return false
        if (pos / cols < (count - 1) / cols) {
            whenLaidOut(rv, count - 1) { it.itemView.requestFocus() }
        }
        return true
    }

    private fun focusFirstBrowseGridItem(): Boolean {
        if (b.browseEmptyPanel.visibility == View.VISIBLE) {
            return b.btnBrowseClearEmpty.requestFocus()
        }
        val vh = b.rvBrowse.findViewHolderForAdapterPosition(0)
        if (vh != null) return vh.itemView.requestFocus()
        if (browseAdapter.itemCount > 0) {
            b.rvBrowse.scrollToPosition(0)
            b.rvBrowse.post { b.rvBrowse.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus() }
            return true
        }
        return true
    }

    /** A grid that keeps the next row ready, so posters do not appear only after the cursor lands. */
    private fun preloadingGrid(cols: Int) = object : GridLayoutManager(this, cols) {
        override fun calculateExtraLayoutSpace(state: RecyclerView.State, extraLayoutSpace: IntArray) {
            extraLayoutSpace[0] = 0
            extraLayoutSpace[1] = height / 2
        }
    }

    private fun setupSearchSection() {
        val searchCols = 4
        b.rvSearch.layoutManager = preloadingGrid(searchCols)
        b.rvSearch.itemAnimator = null
        b.rvSearch.setItemViewCacheSize(12)

        searchAdapter = PosterCardAdapter(
            scope = lifecycleScope,
            cardWidthDp = 128,
            cardHeightDp = 192,
            cardMarginDp = 6,
            onMovieClicked = { movie ->
                if (controller.state.value.searchQuery.isNotBlank()) {
                    controller.updateSearchQuery(controller.state.value.searchQuery, commitRecent = true)
                }
                openMovieDetails(movie)
            },
            onBoundaryKey = { keyCode, pos, count ->
                val col = pos % searchCols
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> if (col == 0) keyboardBinder.focusRightEdgeKey() else false
                    KeyEvent.KEYCODE_DPAD_RIGHT -> col == searchCols - 1 || pos >= count - 1
                    KeyEvent.KEYCODE_DPAD_UP -> if (pos < searchCols) b.navSearch.requestFocus() else false
                    KeyEvent.KEYCODE_DPAD_DOWN -> clampGridDown(b.rvSearch, pos, count, searchCols)
                    else -> false
                }
            }
        )
        b.rvSearch.adapter = searchAdapter

        keyboardBinder = SearchKeyboardBinder(
            activity = this,
            b = b,
            onQueryChanged = { q, commit -> controller.updateSearchQuery(q, commit) },
            onClearRecents = { controller.clearRecentSearches() },
            onMoveUpToTopBar = { b.navSearch.requestFocus() },
            onMoveRightToResults = {
                if (searchAdapter.itemCount == 0) true
                else {
                    val first = b.rvSearch.findViewHolderForAdapterPosition(0)?.itemView ?: b.rvSearch.getChildAt(0)
                    first?.requestFocus() ?: true
                }
            },
        )
        keyboardBinder.setup()
    }

    private fun focusPrimaryContentZone(): Boolean {
        val st = controller.state.value
        if (b.emptyLibraryPanel.visibility == View.VISIBLE) {
            return b.btnEmptyRescan.requestFocus()
        }
        return when (st.activeTab) {
            TvTab.HOME -> focusHomeRow(0)
            TvTab.BROWSE -> b.btnFilter.requestFocus()
            TvTab.SEARCH -> keyboardBinder.focusDefaultKey()
        }
    }

    private fun render(st: TvUiState) {
        val onConnectScreen = st.phase != ConnectionPhase.CONNECTED
        val searching = st.phase == ConnectionPhase.SEARCHING
        val loading = searching || (!onConnectScreen && st.isLoadingLibrary && st.movies.isEmpty())
        b.bootSkeleton.visibility = if (loading) View.VISIBLE else View.GONE
        b.bootStatus.text = if (searching) st.statusMessage else ""
        b.connectPanel.visibility = if (onConnectScreen && !searching) View.VISIBLE else View.GONE
        b.appShell.visibility = if (onConnectScreen || loading) View.INVISIBLE else View.VISIBLE

        if (onConnectScreen) {
            initialHomeFocused = false
            b.homeArt.visibility = View.GONE
            b.connStatus.text = st.statusMessage
            if (searching) return
            if (currentFocus == null || !FocusTrap.inside(currentFocus, b.connectPanel)) {
                b.connRetry.requestFocus()
            }
            return
        }

        b.offlinePill.visibility = if (st.isOfflineBannerVisible) View.VISIBLE else View.GONE

        b.navSearch.isSelected = st.activeTab == TvTab.SEARCH
        b.navHome.isSelected = st.activeTab == TvTab.HOME
        b.navBrowse.isSelected = st.activeTab == TvTab.BROWSE

        val isEmptyLib = !st.isLoadingLibrary && st.movies.isEmpty()
        b.emptyLibraryPanel.visibility = if (isEmptyLib) View.VISIBLE else View.GONE
        val showHome = !isEmptyLib && st.activeTab == TvTab.HOME && st.movies.isNotEmpty()
        b.homeContainer.visibility = if (showHome) View.VISIBLE else View.GONE
        b.homeArt.visibility = b.homeContainer.visibility
        b.browseContainer.visibility = if (!isEmptyLib && st.activeTab == TvTab.BROWSE) View.VISIBLE else View.GONE
        b.searchContainer.visibility = if (!isEmptyLib && st.activeTab == TvTab.SEARCH) View.VISIBLE else View.GONE

        homeAdapter.submit(st.homeFeed.rows, st.serverUrl, st.progressMap)
        renderBrowse(st)
        renderSearch(st)

        // Start on the first poster of the first row.
        if (!initialHomeFocused && !isEmptyLib && st.homeFeed.rows.isNotEmpty()) {
            initialHomeFocused = true
            b.rvHome.post { focusHomeRow(0) }
        }
        b.root.post { restoreFocusIfLost() }
    }

    private fun renderBrowse(st: TvUiState) {
        val f = st.browseFilter
        val active = f.selectedGenres.toList() +
            f.selectedEras.map { it.label } +
            f.selectedFormats +
            listOfNotNull(
                f.watchStatus.label.takeIf { f.watchStatus != WatchStatusFilter.ALL },
                "Subtitles".takeIf { f.subtitlesOnly },
            )
        b.browseSummary.text = active.joinToString("  ·  ")
        val n = st.browseResults.size
        b.browseCount.text = if (n == 1) "1 movie" else "$n movies"
        browseAdapter.submit(st.browseResults, st.serverUrl, st.progressMap)
        if (shownFilter != st.browseFilter) {
            shownFilter = st.browseFilter
            b.rvBrowse.scrollToPosition(0)
        }
        b.browseEmptyPanel.visibility = if (st.browseResults.isEmpty() && st.movies.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun renderSearch(st: TvUiState) {
        keyboardBinder.renderState(st.searchQuery, st.recentSearches)
        b.searchResultsHeader.text = when {
            st.searchQuery.isBlank() -> "Top Picks"
            st.searchResults.isEmpty() -> "No matches"
            else -> "Results (${st.searchResults.size})"
        }
        searchAdapter.submit(st.searchResults, st.serverUrl, st.progressMap)
        if (shownQuery != st.searchQuery) {
            shownQuery = st.searchQuery
            b.rvSearch.scrollToPosition(0)
        }
    }

    private fun openMovieDetails(movie: TvMovie) {
        val previousFocus = currentFocus
        MovieDetailOverlay.show(
            activity = this,
            scope = lifecycleScope,
            controller = controller,
            initialMovie = movie,
            onStartPlayback = { target, startSec, details -> startPlayback(target, startSec, details) },
            onToast = ::showToast,
            onDismissed = {
                if (previousFocus?.isShown != true || !previousFocus.requestFocus()) {
                    b.root.post { restoreFocusIfLost() }
                }
            },
        )
    }

    private fun startPlayback(movie: TvMovie, explicitStartSec: Double?, preloadedDetails: MovieDetails?) {
        if (playerOpen) return
        val serverUrl = controller.state.value.serverUrl
        if (serverUrl.isEmpty()) return
        playerOpen = true
        lifecycleScope.launch {
            b.startingNote.visibility = View.VISIBLE
            val req = controller.buildPlayRequest(movie, explicitStartSec, preloadedDetails)
            b.startingNote.visibility = View.GONE
            if (req == null || isFinishing || isDestroyed) {
                playerOpen = false
                return@launch
            }
            val serverHost = runCatching { Uri.parse(serverUrl).host }.getOrNull()
            val streamHost = runCatching { Uri.parse(req.streamUrl).host }.getOrNull()
            if (serverHost == null || serverHost != streamHost) {
                playerOpen = false
                return@launch
            }
            val intent = Intent(this@MainActivity, PlayerActivity::class.java)
                .putExtra(PlayerActivity.EXTRA_REQUEST, req.toJsonString())
            playerLauncher.launch(intent)
        }
    }

    private fun openServerDialog() {
        val restore = currentFocus
        val prefill = lastManualAddress
            .ifEmpty { controller.serverRepo.getSavedServerUrl() }
            .ifEmpty { controller.serverRepo.networkAddressHint() }
        TvInputOverlay.show(
            activity = this,
            title = "Server Address",
            initialValue = prefill,
            hint = "http://192.168.1.10:8080",
            kind = "url",
            confirmLabel = "Connect",
        ) { typed, submitted ->
            restore?.requestFocus()
            if (submitted && !typed.isNullOrBlank()) {
                lastManualAddress = typed
                controller.connectManual(typed)
            }
        }
    }

    private fun showToast(msg: String) {
        b.toastBanner.text = msg
        b.toastBanner.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideToastRunnable)
        uiHandler.postDelayed(hideToastRunnable, 2800)
    }

    private val hideToastRunnable = Runnable {
        b.toastBanner.visibility = View.GONE
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (b.connectPanel.visibility == View.VISIBLE &&
            FocusTrap.blocks(event, currentFocus, b.connectPanel)) {
            return true
        }

        // Smooth 60fps D-pad repeat throttle so held arrow keys never flood layout passes
        val isArrow = event.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
        if (isArrow && event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) {
            val now = SystemClock.uptimeMillis()
            // A held arrow moves at a pace slow TVs can still draw.
            if (now - lastDpadRepeatAt < 130L) return true
            lastDpadRepeatAt = now
        }

        when (event.keyCode) {
            KeyEvent.KEYCODE_MENU -> {
                if (event.action == KeyEvent.ACTION_UP) openServerDialog()
                return true
            }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                if (event.action == KeyEvent.ACTION_UP) handleBackPress()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleBackPress() {
        val st = controller.state.value
        if (st.phase != ConnectionPhase.CONNECTED) {
            finish()
            return
        }
        if (st.activeTab != TvTab.HOME) {
            controller.selectTab(TvTab.HOME)
            b.navHome.requestFocus()
            return
        }
        if (!FocusTrap.inside(currentFocus, b.topBar)) {
            b.navHome.requestFocus()
            return
        }
        finish()
    }
}
