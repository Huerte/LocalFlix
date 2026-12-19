package com.sarge.localflix.desktop.platform

import com.sarge.localflix.core.domain.ServerConfigPort
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persistent JSON configuration for the Windows desktop app, supporting multiple movie folders/drives,
 * dedicated subtitle folders, sleep lock preferences, and automatic TV presence settings.
 */
class DesktopConfigStore(
    private val configFile: File = File(DesktopPaths.dataDir, "desktop_config.json"),
) : ServerConfigPort {

    private val lock = Any()
    private var state = JSONObject()

    init {
        synchronized(lock) {
            if (configFile.isFile) {
                state = runCatching { JSONObject(configFile.readText(Charsets.UTF_8)) }.getOrElse { JSONObject() }
            }
        }
    }

    var movieFolders: List<String>
        get() = synchronized(lock) {
            val arr = state.optJSONArray("movie_folders")
            if (arr == null) emptyList()
            else (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { p -> p.isNotEmpty() } }
        }
        set(value) = synchronized(lock) {
            val arr = JSONArray()
            value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { arr.put(it) }
            state.put("movie_folders", arr)
            saveLocked()
        }

    var subtitleFolder: String
        get() = synchronized(lock) { state.optString("subtitle_folder", "").trim() }
        set(value) = synchronized(lock) {
            state.put("subtitle_folder", value.trim())
            saveLocked()
        }

    override var tmdbKey: String?
        get() = synchronized(lock) { state.optString("tmdb_key", "").trim().ifEmpty { null } }
        set(value) = synchronized(lock) {
            state.put("tmdb_key", value?.trim().orEmpty())
            saveLocked()
        }

    override var remoteAdmin: Boolean
        get() = synchronized(lock) { state.optBoolean("remote_admin", false) }
        set(value) = synchronized(lock) {
            state.put("remote_admin", value)
            saveLocked()
        }

    override var port: Int
        get() = synchronized(lock) { state.optInt("port", 8080).coerceIn(1024, 65535) }
        set(value) = synchronized(lock) {
            state.put("port", value.coerceIn(1024, 65535))
            saveLocked()
        }

    var keepAwake: Boolean
        get() = synchronized(lock) { state.optBoolean("keep_awake", true) }
        set(value) = synchronized(lock) {
            state.put("keep_awake", value)
            saveLocked()
        }

    var minimizeToTray: Boolean
        get() = synchronized(lock) { state.optBoolean("minimize_to_tray", true) }
        set(value) = synchronized(lock) {
            state.put("minimize_to_tray", value)
            saveLocked()
        }

    var tvAutoStartEnabled: Boolean
        get() = synchronized(lock) { state.optBoolean("tv_autostart", false) }
        set(value) = synchronized(lock) {
            state.put("tv_autostart", value)
            saveLocked()
        }

    var homeSsids: List<String>
        get() = synchronized(lock) {
            val arr = state.optJSONArray("home_ssids") ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
        }
        set(value) = synchronized(lock) {
            val arr = JSONArray()
            value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { arr.put(it) }
            state.put("home_ssids", arr)
            saveLocked()
        }

    var homeGatewayMacs: List<String>
        get() = synchronized(lock) {
            val arr = state.optJSONArray("home_gateway_macs") ?: return emptyList()
            (0 until arr.length()).mapNotNull { TvPresenceMonitor.normalizeMac(arr.optString(it)).takeIf { m -> m.isNotEmpty() } }
        }
        set(value) = synchronized(lock) {
            val arr = JSONArray()
            value.map { TvPresenceMonitor.normalizeMac(it) }.filter { it.isNotEmpty() }.distinct().forEach { arr.put(it) }
            state.put("home_gateway_macs", arr)
            saveLocked()
        }

    var tvIp: String
        get() = synchronized(lock) { state.optString("tv_ip", "").trim() }
        set(value) = synchronized(lock) {
            state.put("tv_ip", value.trim())
            saveLocked()
        }

    var tvMac: String
        get() = synchronized(lock) { TvPresenceMonitor.normalizeMac(state.optString("tv_mac", "")) }
        set(value) = synchronized(lock) {
            state.put("tv_mac", TvPresenceMonitor.normalizeMac(value))
            saveLocked()
        }

    fun validMovieDirectories(): List<File> = movieFolders.map(::File).filter { it.isDirectory }

    fun effectiveSubtitleDirectory(): File? {
        val explicit = subtitleFolder.takeIf { it.isNotEmpty() }?.let(::File)
        if (explicit != null) return explicit.takeIf { it.isDirectory }
        return validMovieDirectories().firstOrNull()?.let { File(it, "subtitle") }?.takeIf { it.isDirectory }
    }

    override val hasConfiguredFolder: Boolean
        get() = validMovieDirectories().isNotEmpty()

    override val moviesDirDisplay: String
        get() = movieFolders.joinToString("; ")

    override val subtitleDirDisplay: String
        get() = subtitleFolder

    override val canEditFoldersFromWeb: Boolean = true

    override fun updateFoldersFromWeb(moviesDir: String?, subtitleDir: String?): String? {
        if (moviesDir != null) {
            val parts = moviesDir.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            val invalid = parts.firstOrNull { !File(it).isDirectory }
            if (invalid != null) return "That folder does not exist: $invalid"
            movieFolders = parts
        }
        if (subtitleDir != null) {
            val clean = subtitleDir.trim()
            if (clean.isNotEmpty() && !File(clean).isDirectory) {
                return "That folder does not exist: $clean"
            }
            subtitleFolder = clean
        }
        return null
    }

    private fun saveLocked() {
        runCatching {
            configFile.parentFile?.mkdirs()
            configFile.writeText(state.toString(2), Charsets.UTF_8)
        }
    }
}

