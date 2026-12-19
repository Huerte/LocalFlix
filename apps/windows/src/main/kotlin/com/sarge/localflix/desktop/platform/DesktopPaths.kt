package com.sarge.localflix.desktop.platform

import java.io.File
import java.net.InetAddress

object DesktopPaths {
    val isWindows: Boolean = System.getProperty("os.name").orEmpty().lowercase().contains("win")

    val dataDir: File by lazy {
        val base = if (isWindows) {
            System.getenv("APPDATA")?.takeIf { it.isNotBlank() }?.let(::File)
                ?: File(System.getProperty("user.home"), "AppData/Roaming")
        } else {
            System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }?.let(::File)
                ?: File(System.getProperty("user.home"), ".local/share")
        }
        File(base, "LocalFlix").apply { mkdirs() }
    }

    val cacheDir: File by lazy {
        val base = if (isWindows) {
            System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let(::File)
                ?: File(System.getProperty("user.home"), "AppData/Local")
        } else {
            System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }?.let(::File)
                ?: File(System.getProperty("user.home"), ".cache")
        }
        File(File(base, "LocalFlix"), "cache").apply { mkdirs() }
    }

    val bundledResourcesDir: File?
        get() = System.getProperty("compose.application.resources.dir")?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isDirectory }

    fun computerName(): String =
        runCatching { System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() } ?: InetAddress.getLocalHost().hostName }
            .getOrDefault("Windows PC")
}

