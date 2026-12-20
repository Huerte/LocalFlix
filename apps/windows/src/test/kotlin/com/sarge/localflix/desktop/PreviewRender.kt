package com.sarge.localflix.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.sarge.localflix.desktop.domain.DesktopUiState
import com.sarge.localflix.desktop.platform.DesktopConfigStore
import com.sarge.localflix.desktop.ui.AppActions
import com.sarge.localflix.desktop.ui.AppShell
import com.sarge.localflix.desktop.ui.HomeScreen
import com.sarge.localflix.desktop.ui.LocalFlixTheme
import com.sarge.localflix.desktop.ui.MovieSummaryUi
import com.sarge.localflix.desktop.ui.Page
import com.sarge.localflix.desktop.ui.PostersScreen
import com.sarge.localflix.desktop.ui.SettingsScreen
import com.sun.net.httpserver.HttpServer
import org.jetbrains.skia.Color as SkColor
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Point
import org.jetbrains.skia.Shader
import org.jetbrains.skia.Surface
import java.io.File
import java.net.InetSocketAddress

/**
 * Draws each screen with made-up data into PNG files, with no window and no server.
 * Run: .\gradlew.bat :windows:renderPreviews   (pictures land in apps/windows/build/previews)
 * Use it to check a UI change by eye, or to show it in a pull request.
 */
fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "build/previews").apply { mkdirs() }
    val base = DesktopUiState(movieFolders = listOf("D:\\Films", "E:\\More films"), hasFolder = true, lanAddresses = listOf("192.168.1.24"))
    val sharing = base.copy(running = true, movieCount = 128, withSubsCount = 41, pendingPosters = 3, ffmpegAvailable = true, keepAwake = true, firewallOk = true)
    val titles = listOf(
        "Spider-Man: No Way Home" to 2021, "Interstellar" to 2014, "Doctor Strange" to 2016, "Luca" to 2021, "The Lion, the Witch and the Wardrobe" to 2005,
        "Percy Jackson: The Lightning Thief" to 2010, "Shang-Chi" to 2021, "I Am Legend" to 2007, "Train to Busan" to 2016, "Deadpool & Wolverine" to 2024,
        "Project Hail Mary" to 2026, "Doctor Strange 2" to 2022,
    )
    val movies = titles.mapIndexed { i, (t, y) -> MovieSummaryUi("m$i", t, y, 0L) }
    val server = FakePosterServer(titles.map { it.first })
    base0 = "http://127.0.0.1:${server.port}"

    shot(out, "1-home-no-folder", 0) { Screen(DesktopUiState(), Page.HOME, movies = emptyList()) }
    shot(out, "2-home-ready", 280) { Screen(base, Page.HOME, movies = emptyList()) }
    shot(out, "3-home-sharing", 0) { Screen(sharing, Page.HOME, movies) }
    shot(out, "4-home-firewall", 0) { Screen(sharing.copy(firewallOk = false), Page.HOME, movies) }
    shot(out, "5-posters", 0) { Screen(sharing, Page.POSTERS, movies) }
    shot(out, "5b-posters-picker", 0) { Screen(sharing, Page.POSTERS, movies, selected = "m2") }
    shot(out, "6-settings", 0) { Screen(sharing, Page.SETTINGS, movies) }
    server.stop()
    println("Previews written to ${out.absolutePath}")
}

private var base0 = "http://127.0.0.1:1"

@Composable
private fun Screen(state: DesktopUiState, page: Page, movies: List<MovieSummaryUi>, selected: String? = null) {
    LocalFlixTheme {
        AppShell(state, page, {}, FakeActions) {
            when (page) {
                Page.HOME -> HomeScreen(state, movies, { "$base0/poster/${it.id}" }, FakeActions, {}, {})
                Page.POSTERS -> PostersScreen(true, base0, movies, false, "", {}, selected, {}, { m, _ -> "$base0/poster/${m.id}" }, {}, {})
                Page.SETTINGS -> SettingsScreen(state, FakeActions)
            }
        }
    }
}

private fun shot(dir: File, name: String, atMillis: Long, content: @Composable () -> Unit) {
    val scene = ImageComposeScene(width = 1120, height = 740, density = Density(1f), content = content)
    // Several frames with pauses, so pictures and search results from the fake server arrive before the shot.
    repeat(12) { i ->
        scene.render(i * 100_000_000L)
        Thread.sleep(120)
    }
    val image = scene.render(atMillis * 1_000_000 + 1_400_000_000L * 10)
    File(dir, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    scene.close()
}

private object FakeActions : AppActions {
    override fun startSharing() {}
    override fun stopSharing() {}
    override fun rescan() {}
    override fun openLibrary() {}
    override fun chooseMovieFolder() {}
    override fun addMovieFolder() {}
    override fun removeMovieFolder(path: String) {}
    override fun chooseSubtitleFolder() {}
    override fun resetSubtitleFolder() {}
    override fun setKeepAwake(on: Boolean) {}
    override fun setMinimizeToTray(on: Boolean) {}
    override fun setRemoteAdmin(on: Boolean) {}
    override fun setRunAtStartup(on: Boolean) {}
    override fun allowThroughFirewall() {}
    override fun currentTmdbKey() = ""
    override fun setTmdbKey(key: String?) {}
    override fun currentPort() = 8080
    override fun setPort(port: Int) {}
    override fun tvSettings(): DesktopConfigStore = error("Not used in previews")
    override fun configureTvAutoStart(enabled: Boolean, ssids: List<String>, gatewayMacs: List<String>, tvIp: String, tvMac: String) {}
    override fun copyToClipboard(text: String) {}
    override fun openUrl(url: String) {}
}

/** Serves made-up posters (a coloured gradient with the title) and poster-picker results, like the real server's API. */
private class FakePosterServer(private val titles: List<String>) {
    private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val port: Int get() = http.address.port

    init {
        http.createContext("/") { ex ->
            val path = ex.requestURI.path
            val (type, body) = when {
                path.startsWith("/api/poster-search/") -> "application/json" to
                    ("{\"results\":[" + (0 until 6).joinToString(",") { "{\"label\":\"${titles[(it + 2) % titles.size]}\",\"src\":\"IMDb\",\"thumb\":\"http://127.0.0.1:$port/poster/m${(it + 2) % titles.size}\",\"full\":\"x\"}" } + "],\"error\":null}").toByteArray()
                path.startsWith("/api/poster-frames/") -> "application/json" to
                    ("{\"frames\":[" + (0 until 4).joinToString(",") { "{\"n\":$it,\"url\":\"/frame/$it\"}" } + "]}").toByteArray()
                path.startsWith("/frame/") -> "image/png" to picture(path.substringAfterLast('/').toInt() + 5, "", 480, 270)
                else -> {
                    val i = path.substringAfterLast("/m").toIntOrNull() ?: 0
                    // LOCALFLIX_PREVIEW_POSTERS: a folder with m0.jpg, m1.jpg ... (real posters). Not part of the repo.
                    val real = System.getenv("LOCALFLIX_PREVIEW_POSTERS")?.let { File(it, "m$i.jpg") }?.takeIf { it.isFile }
                    if (real != null) "image/jpeg" to real.readBytes() else "image/png" to picture(i, titles.getOrElse(i) { "" }, 300, 450)
                }
            }
            ex.responseHeaders.add("Content-Type", type)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        http.start()
    }

    fun stop() = http.stop(0)

    private fun picture(seed: Int, title: String, w: Int, h: Int): ByteArray {
        val hues = listOf(
            0xFF3A1C2E.toInt() to 0xFFB5523B.toInt(), 0xFF0F2A3D.toInt() to 0xFF4F8FA8.toInt(), 0xFF1E2B1A.toInt() to 0xFF8FA35A.toInt(),
            0xFF2B1B3F.toInt() to 0xFFC08A4F.toInt(), 0xFF111827.toInt() to 0xFF6B7FA8.toInt(), 0xFF3B2A12.toInt() to 0xFFD9A441.toInt(),
            0xFF102A2A.toInt() to 0xFF3FA39A.toInt(),
        )
        val (a, b) = hues[seed % hues.size]
        val surface = Surface.makeRasterN32Premul(w, h)
        val c = surface.canvas
        c.drawRect(org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()), Paint().apply {
            shader = Shader.makeLinearGradient(Point(0f, 0f), Point(w * 0.4f, h.toFloat()), intArrayOf(b, a))
        })
        c.drawCircle(w * 0.7f, h * 0.3f, w * 0.28f, Paint().apply { color = SkColor.makeARGB(40, 255, 255, 255) })
        if (title.isNotEmpty()) {
            val tf = FontMgr.default.matchFamilyStyle("Segoe UI", FontStyle.BOLD)
            val font = Font(tf, 30f)
            var y = h - 70f
            title.uppercase().split(" ").chunked(2).forEach { line ->
                c.drawString(line.joinToString(" "), 22f, y, font, Paint().apply { color = SkColor.WHITE })
                y += 34f
            }
        }
        return surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
    }
}
