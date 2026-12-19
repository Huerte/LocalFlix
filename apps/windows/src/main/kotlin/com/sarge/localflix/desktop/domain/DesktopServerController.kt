package com.sarge.localflix.desktop.domain

import com.sarge.localflix.core.domain.DISCOVERY_PORT
import com.sarge.localflix.core.http.LocalFlixHttpServer
import com.sarge.localflix.core.network.LanNetwork
import com.sarge.localflix.core.network.UdpDiscoveryResponder
import com.sarge.localflix.core.service.LibraryCatalog
import com.sarge.localflix.core.service.PosterRepository
import com.sarge.localflix.core.service.ProgressStore
import com.sarge.localflix.core.storage.FileSystemStorageAdapter
import com.sarge.localflix.desktop.platform.DesktopAssetAdapter
import com.sarge.localflix.desktop.platform.DesktopConfigStore
import com.sarge.localflix.desktop.platform.DesktopPaths
import com.sarge.localflix.desktop.platform.FfmpegMediaAdapter
import com.sarge.localflix.desktop.platform.JmDnsAdvertiser
import com.sarge.localflix.desktop.platform.JvmImageIoCodec
import com.sarge.localflix.desktop.platform.TvPresenceMonitor
import com.sarge.localflix.desktop.platform.WindowsSystemIntegration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.Closeable
import java.io.File

/**
 * Domain controller coordinating the HTTP server, library scanning, UDP & mDNS discovery,
 * Windows sleep lock, firewall checks, and automatic TV presence monitoring.
 */
class DesktopServerController(
    val config: DesktopConfigStore = DesktopConfigStore(),
) : Closeable {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val storage = FileSystemStorageAdapter(
        movieRootsProvider = { config.validMovieDirectories() },
        subtitleRootProvider = { config.effectiveSubtitleDirectory() },
    )
    val catalog = LibraryCatalog(storage, DesktopPaths.dataDir)
    val ffmpeg = FfmpegMediaAdapter()
    val posters = PosterRepository(
        dataDir = DesktopPaths.dataDir,
        cacheDir = DesktopPaths.cacheDir,
        catalog = catalog,
        storage = storage,
        imageCodec = JvmImageIoCodec(),
        videoInspector = ffmpeg,
        tmdbKey = { config.tmdbKey },
    )
    private val progressStore = ProgressStore(DesktopPaths.dataDir)
    private val assets = DesktopAssetAdapter()

    private var server: LocalFlixHttpServer? = null
    private var discovery: UdpDiscoveryResponder? = null
    private var mdns: JmDnsAdvertiser? = null
    private val lock = Any()

    private val _state = MutableStateFlow(buildSnapshot(error = null))
    val state: StateFlow<DesktopUiState> = _state.asStateFlow()

    private val tvMonitor = TvPresenceMonitor(
        config = config,
        isServerRunning = { synchronized(lock) { server != null } },
        onAutoStartRequested = { startSharing(fromTvMonitor = true) },
        onAutoStopRequested = { stopSharing(fromTvMonitor = true) },
    )

    init {
        tvMonitor.start()
        scope.launch {
            refreshFirewallStatus()
            while (isActive) {
                delay(1500)
                refreshRuntimeCounts()
            }
        }
    }

    fun startSharing(fromTvMonitor: Boolean = false): Boolean {
        synchronized(lock) {
            if (server != null) return true
            if (!config.hasConfiguredFolder) {
                _state.update { buildSnapshot(error = "Choose a movie folder before starting.") }
                return false
            }
            val bindPort = config.port
            val http = LocalFlixHttpServer(
                port = bindPort,
                config = config,
                storage = storage,
                catalog = catalog,
                posters = posters,
                progressStore = progressStore,
                assets = assets,
                transcoder = ffmpeg,
            )
            try {
                http.start(300_000, false)
            } catch (e: Exception) {
                _state.update { buildSnapshot(error = "Could not start on port $bindPort: ${e.message}") }
                return false
            }
            server = http
            discovery = UdpDiscoveryResponder(bindPort, DesktopPaths.computerName(), DISCOVERY_PORT).also { it.start() }
            mdns = JmDnsAdvertiser(bindPort).also { it.startAsync() }
            if (!fromTvMonitor) tvMonitor.notifyManualStart()
            syncSleepLock(isRunning = true)
            _state.update { buildSnapshot(error = null).copy(movieCount = -1, withSubsCount = 0) }
        }

        scope.launch {
            val count = runCatching { catalog.all(force = true).also { posters.schedule(it) }.size }.getOrDefault(0)
            val subsCount = runCatching { catalog.all().count { it.subs > 0 } }.getOrDefault(0)
            _state.update { it.copy(movieCount = count, withSubsCount = subsCount, pendingPosters = posters.pendingCount()) }
            refreshFirewallStatus()
        }
        return true
    }

    fun stopSharing(fromTvMonitor: Boolean = false) {
        synchronized(lock) {
            runCatching { server?.stop() }
            server = null
            discovery?.close()
            discovery = null
            mdns?.close()
            mdns = null
            if (!fromTvMonitor) tvMonitor.notifyManualStop()
            syncSleepLock(isRunning = false)
            _state.update { buildSnapshot(error = null) }
        }
    }

    fun rescanLibrary() {
        scope.launch {
            val list = runCatching { catalog.all(force = true) }.getOrDefault(emptyList())
            posters.schedule(list)
            _state.update {
                it.copy(
                    movieCount = list.size,
                    withSubsCount = list.count { m -> m.subs > 0 },
                    pendingPosters = posters.pendingCount(),
                )
            }
        }
    }

    fun setPrimaryMovieFolder(folder: File) {
        if (!folder.isDirectory) return
        val wasRunning = synchronized(lock) { server != null }
        if (wasRunning) stopSharing()
        config.movieFolders = listOf(folder.absolutePath)
        _state.update { buildSnapshot(error = null) }
    }

    fun addMovieFolder(folder: File) {
        if (!folder.isDirectory) return
        config.movieFolders = (config.movieFolders + folder.absolutePath).distinct()
        _state.update { buildSnapshot(error = null) }
        if (synchronized(lock) { server != null }) rescanLibrary()
    }

    fun removeMovieFolder(path: String) {
        val updated = config.movieFolders.filterNot { it == path }
        config.movieFolders = updated
        if (updated.isEmpty() && synchronized(lock) { server != null }) {
            stopSharing()
        } else {
            _state.update { buildSnapshot(error = null) }
            if (synchronized(lock) { server != null }) rescanLibrary()
        }
    }

    fun setSubtitleFolder(path: String) {
        config.subtitleFolder = path
        _state.update { buildSnapshot(error = it.error) }
        if (synchronized(lock) { server != null }) rescanLibrary()
    }

    fun setKeepAwake(enabled: Boolean) {
        config.keepAwake = enabled
        val isRunning = synchronized(lock) { server != null }
        syncSleepLock(isRunning)
        _state.update { buildSnapshot(error = it.error) }
    }

    fun setMinimizeToTray(enabled: Boolean) {
        config.minimizeToTray = enabled
        _state.update { buildSnapshot(error = it.error) }
    }

    fun setRemoteAdmin(enabled: Boolean) {
        config.remoteAdmin = enabled
        _state.update { buildSnapshot(error = it.error) }
    }

    fun setTmdbKey(key: String?) {
        config.tmdbKey = key
        _state.update { buildSnapshot(error = it.error) }
    }

    fun setPort(newPort: Int) {
        config.port = newPort.coerceIn(1024, 65535)
        _state.update { buildSnapshot(error = it.error) }
        scope.launch { refreshFirewallStatus() }
    }

    fun setRunAtStartup(enabled: Boolean) {
        WindowsSystemIntegration.setRunAtStartup(enabled)
        _state.update { buildSnapshot(error = it.error) }
    }

    fun configureTvAutoStart(enabled: Boolean, ssids: List<String>, gatewayMacs: List<String>, tvIp: String, tvMac: String) {
        config.homeSsids = ssids
        config.homeGatewayMacs = gatewayMacs
        config.tvIp = tvIp
        config.tvMac = tvMac
        config.tvAutoStartEnabled = enabled
        _state.update { buildSnapshot(error = it.error) }
    }

    fun allowThroughFirewall() {
        val targetPort = synchronized(lock) { server?.listeningPort ?: config.port }
        scope.launch {
            WindowsSystemIntegration.requestFirewallElevation(targetPort)
            delay(1800)
            refreshFirewallStatus()
        }
    }

    private fun refreshFirewallStatus() {
        val targetPort = synchronized(lock) { server?.listeningPort ?: config.port }
        val ok = WindowsSystemIntegration.areFirewallRulesPresent(targetPort)
        _state.update { it.copy(firewallOk = ok) }
    }

    private fun refreshRuntimeCounts() {
        val active = synchronized(lock) { server != null }
        val ips = LanNetwork.ipv4Addresses()
        if (!active) {
            _state.update { it.copy(lanAddresses = ips) }
            return
        }
        val movies = catalog.all()
        _state.update {
            it.copy(
                lanAddresses = ips,
                movieCount = if (it.movieCount < 0 && movies.isEmpty()) -1 else movies.size,
                withSubsCount = movies.count { m -> m.subs > 0 },
                pendingPosters = posters.pendingCount(),
            )
        }
    }

    private fun syncSleepLock(isRunning: Boolean) {
        WindowsSystemIntegration.setKeepSystemAwake(isRunning && config.keepAwake)
    }

    private fun buildSnapshot(error: String?): DesktopUiState = DesktopUiState.from(
        config = config,
        running = server != null,
        activePort = server?.listeningPort ?: config.port,
        catalog = catalog,
        posters = posters,
        ffmpegAvailable = ffmpeg.isAvailable,
        firewallOk = runCatching { _state.value.firewallOk }.getOrDefault(true),
        error = error,
    )

    override fun close() {
        tvMonitor.close()
        stopSharing()
        WindowsSystemIntegration.setKeepSystemAwake(false)
        scope.cancel()
    }
}

