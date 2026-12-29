package com.sarge.localflix.data.repository

import android.content.Context
import android.net.Uri
import com.sarge.localflix.Discovery
import com.sarge.localflix.Http
import com.sarge.localflix.ResumeStore
import com.sarge.localflix.data.network.LocalFlixApiClient
import com.sarge.localflix.domain.model.MovieDetails
import com.sarge.localflix.domain.model.ServerInfo
import com.sarge.localflix.domain.model.TvMovie
import com.sarge.localflix.domain.model.WatchProgress
import com.sarge.localflix.domain.repository.DiscoveredServer
import com.sarge.localflix.domain.repository.LibraryRepository
import com.sarge.localflix.domain.repository.ProgressRepository
import com.sarge.localflix.domain.repository.ServerRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

class ServerRepositoryImpl(
    private val appContext: Context,
    private val api: LocalFlixApiClient,
) : ServerRepository {

    private val prefs by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    override fun getSavedServerUrl(): String = prefs.getString(KEY_SERVER_URL, "") ?: ""

    override fun saveServerUrl(url: String) {
        prefs.edit().putString(KEY_SERVER_URL, url).apply()
    }

    override fun normalizeManualAddress(raw: String): String? = Http.normalizeServer(raw)

    override fun networkAddressHint(): String = Discovery.networkHint()

    override suspend fun verifyServer(url: String): Boolean = api.pingServer(url)

    override suspend fun findActiveServer(): DiscoveredServer? = coroutineScope {
        val saved = getSavedServerUrl()
        val winner = CompletableDeferred<DiscoveredServer?>()
        val remaining = AtomicInteger(3)

        fun completeBranch(candidate: DiscoveredServer?) {
            if (candidate != null) {
                winner.complete(candidate)
            } else if (remaining.decrementAndGet() == 0) {
                winner.complete(null)
            }
        }

        val port = saved.takeIf { it.isNotEmpty() }
            ?.let { runCatching { Uri.parse(it).port }.getOrNull() }
            ?.takeIf { it > 0 } ?: 8080

        val jobs = listOf(
            launch(Dispatchers.IO) {
                val ok = saved.isNotEmpty() && api.pingServer(saved)
                val hostLabel = if (ok) Uri.parse(saved).host ?: saved else ""
                completeBranch(if (ok) DiscoveredServer(saved, hostLabel) else null)
            },
            launch(Dispatchers.IO) {
                val found = Discovery.find(appContext)
                completeBranch(
                    found?.let {
                        val name = it.name.ifBlank { Uri.parse(it.url).host ?: it.url }
                        DiscoveredServer(it.url, name)
                    }
                )
            },
            launch(Dispatchers.IO) {
                delay(1100)
                val found = Discovery.findByTcp(port) { url -> api.pingServer(url) }
                completeBranch(
                    found?.let {
                        DiscoveredServer(it.url, Uri.parse(it.url).host ?: it.url)
                    }
                )
            },
        )
        val res = winner.await()
        jobs.forEach { it.cancel() }
        res
    }

    override fun getRecentSearches(): List<String> {
        val raw = prefs.getString(KEY_RECENT_SEARCHES, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> arr.optString(i, "").trim().ifEmpty { null } }
        } catch (e: Exception) {
            emptyList()
        }
    }

    override fun addRecentSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        val updated = listOf(trimmed) + getRecentSearches().filterNot { it.equals(trimmed, ignoreCase = true) }
        val arr = JSONArray()
        updated.take(8).forEach { arr.put(it) }
        prefs.edit().putString(KEY_RECENT_SEARCHES, arr.toString()).apply()
    }

    override fun clearRecentSearches() {
        prefs.edit().remove(KEY_RECENT_SEARCHES).apply()
    }

    companion object {
        // Keep exact legacy prefs keys so existing saved TV server IP survives upgrades
        private const val PREFS_NAME = "localflix_prefs"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_RECENT_SEARCHES = "recent_searches_v2"
    }
}

class LibraryRepositoryImpl(
    private val api: LocalFlixApiClient,
) : LibraryRepository {

    override suspend fun fetchLibrary(serverUrl: String): Pair<List<TvMovie>, ServerInfo> = coroutineScope {
        val moviesDeferred = launchResult { api.getMovies(serverUrl) }
        val infoDeferred = launchResult { api.getServerInfo(serverUrl) }
        moviesDeferred.await() to infoDeferred.await()
    }

    override suspend fun fetchMovieDetails(
        serverUrl: String,
        movie: TvMovie,
        ffmpegAvailable: Boolean,
    ): MovieDetails = api.getMovieDetails(serverUrl, movie)

    override suspend fun triggerRescan(serverUrl: String): Int = api.postRescan(serverUrl)

    private fun <T> CoroutineScope.launchResult(block: suspend () -> T): CompletableDeferred<T> {
        val def = CompletableDeferred<T>()
        launch {
            try {
                def.complete(block())
            } catch (e: Throwable) {
                def.completeExceptionally(e)
            }
        }
        return def
    }
}

class ProgressRepositoryImpl(
    private val appContext: Context,
    private val api: LocalFlixApiClient,
) : ProgressRepository {

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun loadLocalProgress(): Map<String, WatchProgress> {
        val out = HashMap<String, WatchProgress>()
        try {
            val json = JSONObject(ResumeStore.toJson(appContext))
            val keys = json.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val o = json.optJSONObject(id) ?: continue
                out[id] = WatchProgress(
                    movieId = id,
                    positionSeconds = o.optDouble("t", 0.0),
                    durationSeconds = o.optDouble("d", 0.0),
                    watched = o.optBoolean("w", false),
                    updatedAtMs = o.optLong("ts", 0L),
                )
            }
        } catch (e: Exception) {
            // Return valid entries collected so far
        }
        return out
    }

    override suspend fun syncWithServer(serverUrl: String): Map<String, WatchProgress> {
        val merged = HashMap(loadLocalProgress())
        try {
            val remoteList = api.getProgressList(serverUrl)
            for (remote in remoteList) {
                val local = merged[remote.movieId]
                if (local == null || remote.updatedAtMs > local.updatedAtMs) {
                    merged[remote.movieId] = remote
                    ResumeStore.save(
                        appContext,
                        remote.movieId,
                        remote.positionSeconds,
                        remote.durationSeconds,
                        remote.watched,
                        remote.updatedAtMs,
                    )
                } else if (local.updatedAtMs > remote.updatedAtMs) {
                    bgScope.launch {
                        runCatching { api.postProgress(serverUrl, local) }
                    }
                }
            }
        } catch (e: Exception) {
            // Keep local progress when server endpoint is offline
        }
        return merged
    }

    override fun recordProgress(
        serverUrl: String,
        movieId: String,
        positionSeconds: Double,
        durationSeconds: Double,
        finished: Boolean,
    ): Map<String, WatchProgress> {
        val watched = finished || (durationSeconds > 0.0 && positionSeconds > durationSeconds - 45.0)
        if (watched || positionSeconds >= 5.0) {
            val now = System.currentTimeMillis()
            val pos = if (watched) 0.0 else positionSeconds
            ResumeStore.save(appContext, movieId, pos, durationSeconds, watched, now)
            if (serverUrl.isNotEmpty()) {
                val record = WatchProgress(movieId, pos, durationSeconds, watched, now)
                bgScope.launch {
                    runCatching { api.postProgress(serverUrl, record) }
                }
            }
        }
        return loadLocalProgress()
    }
}

