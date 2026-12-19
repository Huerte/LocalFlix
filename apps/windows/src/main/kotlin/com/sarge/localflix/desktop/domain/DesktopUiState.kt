package com.sarge.localflix.desktop.domain

import com.sarge.localflix.core.network.LanNetwork
import com.sarge.localflix.core.service.LibraryCatalog
import com.sarge.localflix.core.service.PosterRepository
import com.sarge.localflix.desktop.platform.DesktopConfigStore
import com.sarge.localflix.desktop.platform.WindowsSystemIntegration

data class DesktopUiState(
    val movieFolders: List<String> = emptyList(),
    val subtitleFolder: String = "",
    val hasFolder: Boolean = false,
    val running: Boolean = false,
    val port: Int = 8080,
    val lanAddresses: List<String> = emptyList(),
    val movieCount: Int = -1,
    val withSubsCount: Int = 0,
    val pendingPosters: Int = 0,
    val ffmpegAvailable: Boolean = false,
    val keepAwake: Boolean = true,
    val minimizeToTray: Boolean = true,
    val remoteAdmin: Boolean = false,
    val tmdbKeySet: Boolean = false,
    val firewallOk: Boolean = true,
    val runAtStartupSupported: Boolean = false,
    val runAtStartupEnabled: Boolean = false,
    val tvAutoStartEnabled: Boolean = false,
    val tvSummary: String = "",
    val error: String? = null,
) {
    val primaryLanUrl: String?
        get() = lanAddresses.firstOrNull()?.let { "http://$it:$port" }

    val localLoopbackUrl: String
        get() = "http://127.0.0.1:$port"

    val mdnsUrl: String
        get() = "http://localflix.local:$port"

    companion object {
        fun from(
            config: DesktopConfigStore,
            running: Boolean,
            activePort: Int,
            catalog: LibraryCatalog,
            posters: PosterRepository,
            ffmpegAvailable: Boolean,
            firewallOk: Boolean,
            error: String?,
        ): DesktopUiState {
            val tvText = when {
                !config.tvAutoStartEnabled -> "Off"
                config.tvIp.isNotEmpty() -> "On (${config.tvIp})"
                config.tvMac.isNotEmpty() -> "On (${config.tvMac})"
                else -> "Needs TV selection"
            }
            val list = if (running) catalog.all() else emptyList()
            return DesktopUiState(
                movieFolders = config.movieFolders,
                subtitleFolder = config.subtitleFolder,
                hasFolder = config.hasConfiguredFolder,
                running = running,
                port = activePort,
                lanAddresses = LanNetwork.ipv4Addresses(),
                movieCount = list.size,
                withSubsCount = list.count { it.subs > 0 },
                pendingPosters = posters.pendingCount(),
                ffmpegAvailable = ffmpegAvailable,
                keepAwake = config.keepAwake,
                minimizeToTray = config.minimizeToTray,
                remoteAdmin = config.remoteAdmin,
                tmdbKeySet = config.tmdbKey != null,
                firewallOk = firewallOk,
                runAtStartupSupported = WindowsSystemIntegration.isRunAtStartupSupported(),
                runAtStartupEnabled = WindowsSystemIntegration.isRunAtStartupEnabled(),
                tvAutoStartEnabled = config.tvAutoStartEnabled,
                tvSummary = tvText,
                error = error,
            )
        }
    }
}
