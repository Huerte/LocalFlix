package com.sarge.localflix.desktop.ui

import com.sarge.localflix.desktop.platform.DesktopConfigStore

/**
 * Everything the screens can ask the app to do. Screens get this instead of the server controller,
 * so they hold no logic of their own and can be drawn with fake data (see PreviewRender in the tests).
 * Main.kt connects it to DesktopServerController and the Windows file dialogs.
 */
interface AppActions {
    fun startSharing()
    fun stopSharing()
    fun rescan()
    fun openLibrary()

    /** Opens the folder dialog and makes the chosen folder the only movie folder. */
    fun chooseMovieFolder()
    fun addMovieFolder()
    fun removeMovieFolder(path: String)
    fun chooseSubtitleFolder()
    fun resetSubtitleFolder()

    fun setKeepAwake(on: Boolean)
    fun setMinimizeToTray(on: Boolean)
    fun setRemoteAdmin(on: Boolean)
    fun setRunAtStartup(on: Boolean)
    fun allowThroughFirewall()

    fun currentTmdbKey(): String
    fun setTmdbKey(key: String?)
    fun currentPort(): Int
    fun setPort(port: Int)
    fun tvSettings(): DesktopConfigStore
    fun configureTvAutoStart(enabled: Boolean, ssids: List<String>, gatewayMacs: List<String>, tvIp: String, tvMac: String)

    fun copyToClipboard(text: String)
    fun openUrl(url: String)
}
