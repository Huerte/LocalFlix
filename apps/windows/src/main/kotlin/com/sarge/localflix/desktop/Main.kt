package com.sarge.localflix.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import com.sarge.localflix.core.domain.BrandLinks
import com.sarge.localflix.desktop.domain.DesktopServerController
import com.sarge.localflix.desktop.platform.WindowsSystemIntegration
import com.sarge.localflix.desktop.platform.DesktopConfigStore
import com.sarge.localflix.desktop.ui.AppActions
import com.sarge.localflix.desktop.ui.AppShell
import com.sarge.localflix.desktop.ui.DesktopPosterHttp
import com.sarge.localflix.desktop.ui.HomeScreen
import com.sarge.localflix.desktop.ui.MovieSummaryUi
import com.sarge.localflix.desktop.ui.LfColors
import com.sarge.localflix.desktop.ui.LocalFlixTheme
import com.sarge.localflix.desktop.ui.NativeFileDialogs
import com.sarge.localflix.desktop.ui.Page
import com.sarge.localflix.desktop.ui.PostersScreen
import com.sarge.localflix.desktop.ui.filterMovies
import com.sarge.localflix.desktop.ui.SettingsScreen
import org.jetbrains.skia.Image
import java.awt.Dimension
import javax.swing.UIManager

private val PAGE_KEYS = listOf(Key.One, Key.Two, Key.Three)

fun main(args: Array<String>) {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    val startMinimized = "--minimized" in args
    val controller = DesktopServerController()
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { controller.close() } })

    application {
        val state by controller.state.collectAsState()
        var windowVisible by remember { mutableStateOf(!startMinimized) }
        var page by remember { mutableStateOf(Page.HOME) }
        val poster = remember { PosterStepper() }
        val appIcon = remember { loadAppIconPainter() }
        val windowState = rememberWindowState(
            size = DpSize(1120.dp, 740.dp),
            position = WindowPosition.Aligned(Alignment.Center),
        )
        val quit = {
            controller.close()
            exitApplication()
        }

        Tray(
            icon = appIcon,
            state = rememberTrayState(),
            tooltip = if (state.running) {
                "LocalFlix: sharing" + if (state.movieCount >= 0) " (${state.movieCount} movies)" else ""
            } else {
                "LocalFlix: stopped"
            },
            onAction = { windowVisible = true },
            menu = {
                Item("Open LocalFlix", onClick = { windowVisible = true })
                if (state.running) {
                    Item("Open library", onClick = { WindowsSystemIntegration.openWebPlayerWindow(state.localLoopbackUrl) })
                    Separator()
                    Item("Stop sharing", onClick = { controller.stopSharing() })
                } else if (state.hasFolder) {
                    Separator()
                    Item("Start sharing", onClick = { controller.startSharing() })
                }
                Separator()
                Item("Quit LocalFlix", onClick = { quit() })
            },
        )

        if (windowVisible) {
            Window(
                onPreviewKeyEvent = { ev ->
                    // Alt+Left / Alt+Right: previous / next movie in the poster picker (PgUp / PgDn are in the Posters menu).
                    val step = poster.step
                    if (step != null && ev.type == KeyEventType.KeyDown && ev.isAltPressed && (ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight)) {
                        step(if (ev.key == Key.DirectionLeft) -1 else 1)
                        true
                    } else false
                },
                onCloseRequest = {
                    if ((state.running || state.tvAutoStartEnabled) && state.minimizeToTray) windowVisible = false else quit()
                },
                state = windowState,
                title = "LocalFlix",
                icon = appIcon,
            ) {
                LaunchedEffect(Unit) { window.minimumSize = Dimension(900, 600) }

                val actions = remember(window) { ControllerActions(controller, window) }
                var selectedPoster by remember { mutableStateOf<String?>(null) }
                var posterQuery by remember { mutableStateOf("") }
                val posterVersions = remember { mutableStateMapOf<String, Long>() }

                // The movie list, shared by Home (shelf) and Posters. Reloaded when sharing starts or the count changes.
                var movies by remember { mutableStateOf<List<MovieSummaryUi>>(emptyList()) }
                var moviesLoading by remember { mutableStateOf(false) }
                LaunchedEffect(state.running, state.movieCount, state.localLoopbackUrl) {
                    if (!state.running) {
                        movies = emptyList()
                    } else if (state.movieCount >= 0) {
                        moviesLoading = movies.isEmpty()
                        movies = DesktopPosterHttp.fetchMovies(state.localLoopbackUrl)
                        moviesLoading = false
                    }
                }
                val posterUrl = { m: MovieSummaryUi, w: Int -> "${state.localLoopbackUrl}/poster/${m.id}?w=$w&v=${posterVersions[m.id] ?: m.pv}" }

                // Next / previous movie in the poster picker, from anywhere in the window (no need to move the mouse back to the list).
                val canStep = page == Page.POSTERS && selectedPoster != null
                val stepPoster = { d: Int ->
                    val list = filterMovies(movies, posterQuery)
                    val i = list.indexOfFirst { it.id == selectedPoster }
                    if (i >= 0) list.getOrNull(i + d)?.let { selectedPoster = it.id }
                    Unit
                }
                poster.step = if (canStep) stepPoster else null

                val toggleSharing = {
                    when {
                        state.running -> actions.stopSharing()
                        state.hasFolder -> actions.startSharing()
                        else -> actions.chooseMovieFolder()
                    }
                }

                MenuBar {
                    Menu("File", mnemonic = 'F') {
                        Item("Choose movie folder...", shortcut = KeyShortcut(Key.O, ctrl = true), onClick = actions::chooseMovieFolder)
                        Item("Add another folder...", onClick = actions::addMovieFolder)
                        Item("Rescan library", enabled = state.running, shortcut = KeyShortcut(Key.F5), onClick = actions::rescan)
                        Separator()
                        Item("Exit", onClick = { quit() })
                    }
                    Menu("View", mnemonic = 'V') {
                        Page.entries.forEachIndexed { i, p ->
                            Item(p.label, shortcut = KeyShortcut(PAGE_KEYS[i], ctrl = true), onClick = { page = p })
                        }
                        Separator()
                        Item("Open library", enabled = state.running, shortcut = KeyShortcut(Key.L, ctrl = true), onClick = actions::openLibrary)
                    }
                    Menu("Posters", mnemonic = 'P') {
                        Item("Previous movie", enabled = canStep, shortcut = KeyShortcut(Key.PageUp), onClick = { stepPoster(-1) })
                        Item("Next movie", enabled = canStep, shortcut = KeyShortcut(Key.PageDown), onClick = { stepPoster(1) })
                        Item("Close picker", enabled = canStep, onClick = { selectedPoster = null })
                    }
                    Menu("Sharing", mnemonic = 'S') {
                        Item(
                            if (state.running) "Stop sharing" else "Start sharing",
                            shortcut = KeyShortcut(Key.Enter, ctrl = true),
                            onClick = toggleSharing,
                        )
                        Item("Allow through Windows Firewall...", enabled = !state.firewallOk, onClick = actions::allowThroughFirewall)
                    }
                    Menu("Help", mnemonic = 'H') {
                        Item("How to use LocalFlix", onClick = { actions.openUrl(BrandLinks.GITHUB + "#how-to-use-it") })
                        Item("Report a problem", onClick = { actions.openUrl(BrandLinks.GITHUB + "/issues") })
                        Separator()
                        Item("Buy me a coffee", onClick = { actions.openUrl(BrandLinks.KOFI) })
                    }
                }

                LocalFlixTheme {
                    AppShell(state = state, page = page, onPage = { page = it }, actions = actions) {
                        when (page) {
                            Page.HOME -> HomeScreen(
                                state = state,
                                movies = movies,
                                posterUrl = { posterUrl(it, 300) },
                                actions = actions,
                                onOpenPoster = { selectedPoster = it; page = Page.POSTERS },
                                onSeeAllPosters = { page = Page.POSTERS },
                            )
                            Page.POSTERS -> PostersScreen(
                                running = state.running,
                                baseUrl = state.localLoopbackUrl,
                                movies = movies,
                                loading = moviesLoading,
                                query = posterQuery,
                                onQuery = { posterQuery = it },
                                selectedId = selectedPoster,
                                onSelect = { selectedPoster = it },
                                posterUrl = posterUrl,
                                onPosterChanged = { id ->
                                    DesktopPosterHttp.clearForMovie(id)
                                    posterVersions[id] = System.currentTimeMillis()
                                },
                                onStart = actions::startSharing,
                            )
                            Page.SETTINGS -> SettingsScreen(state, actions)
                        }
                    }
                }
            }
        }
    }
}

/** Lets the window-level key handler reach the poster page's "next / previous movie". Null when the picker is closed. */
private class PosterStepper { var step: ((Int) -> Unit)? = null }

/** Connects the screens to the server controller and to Windows (folder dialogs, clipboard, browser). */
private class ControllerActions(private val c: DesktopServerController, private val window: java.awt.Window) : AppActions {
    override fun startSharing() { c.startSharing() }
    override fun stopSharing() = c.stopSharing()
    override fun rescan() = c.rescanLibrary()
    override fun openLibrary() = WindowsSystemIntegration.openWebPlayerWindow(c.state.value.localLoopbackUrl)

    override fun chooseMovieFolder() {
        NativeFileDialogs.pickDirectory(window, "Choose your movies folder", c.state.value.movieFolders.firstOrNull())?.let(c::setPrimaryMovieFolder)
    }
    override fun addMovieFolder() {
        NativeFileDialogs.pickDirectory(window, "Add a movie folder")?.let(c::addMovieFolder)
    }
    override fun removeMovieFolder(path: String) = c.removeMovieFolder(path)
    override fun chooseSubtitleFolder() {
        NativeFileDialogs.pickDirectory(window, "Choose a subtitle folder", c.state.value.subtitleFolder.ifEmpty { null })
            ?.let { c.setSubtitleFolder(it.absolutePath) }
    }
    override fun resetSubtitleFolder() = c.setSubtitleFolder("")

    override fun setKeepAwake(on: Boolean) = c.setKeepAwake(on)
    override fun setMinimizeToTray(on: Boolean) = c.setMinimizeToTray(on)
    override fun setRemoteAdmin(on: Boolean) = c.setRemoteAdmin(on)
    override fun setRunAtStartup(on: Boolean) = c.setRunAtStartup(on)
    override fun allowThroughFirewall() = c.allowThroughFirewall()

    override fun currentTmdbKey() = c.config.tmdbKey.orEmpty()
    override fun setTmdbKey(key: String?) = c.setTmdbKey(key)
    override fun currentPort() = c.config.port
    override fun setPort(port: Int) = c.setPort(port)
    override fun tvSettings(): DesktopConfigStore = c.config
    override fun configureTvAutoStart(enabled: Boolean, ssids: List<String>, gatewayMacs: List<String>, tvIp: String, tvMac: String) =
        c.configureTvAutoStart(enabled, ssids, gatewayMacs, tvIp, tvMac)

    override fun copyToClipboard(text: String) = WindowsSystemIntegration.copyToClipboard(text)
    override fun openUrl(url: String) = WindowsSystemIntegration.openExternalUrl(url)
}

private fun loadAppIconPainter(): Painter {
    val bytes = runCatching {
        object {}.javaClass.classLoader.getResourceAsStream("icon.png")?.use { it.readBytes() }
    }.getOrNull()
    if (bytes != null) {
        val bitmap = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
        if (bitmap != null) return BitmapPainter(bitmap)
    }
    return object : Painter() {
        override val intrinsicSize: Size = Size(64f, 64f)
        override fun DrawScope.onDraw() {
            drawRoundRect(color = LfColors.Red, cornerRadius = CornerRadius(14f, 14f))
            val tri = Path().apply {
                moveTo(size.width * 0.34f, size.height * 0.24f)
                lineTo(size.width * 0.74f, size.height * 0.50f)
                lineTo(size.width * 0.34f, size.height * 0.76f)
                close()
            }
            drawPath(path = tri, color = Color.White)
        }
    }
}
