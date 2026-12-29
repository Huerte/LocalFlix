package com.sarge.localflix.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sarge.localflix.core.domain.BrandLinks
import com.sarge.localflix.core.domain.LOCALFLIX_VERSION
import com.sarge.localflix.desktop.domain.DesktopUiState

/** Every option, in the Windows Settings layout: what it is on the left, the control on the right. */
@Composable
fun SettingsScreen(state: DesktopUiState, actions: AppActions) {
    var dialog by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = LfSpace.page, vertical = LfSpace.xl)) {
        Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 760.dp).fillMaxWidth()) {
            Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(LfSpace.xl))

            Group("Library") {
                if (state.movieFolders.isEmpty()) {
                    Setting("Movie folder", "None chosen yet.") { LfButton("Choose...", actions::chooseMovieFolder, style = LfButtonStyle.Primary) }
                }
                state.movieFolders.forEachIndexed { i, folder ->
                    if (i > 0) Hairline()
                    Setting(if (i == 0) "Movie folder" else "Also from", folder, mono = true) {
                        if (state.movieFolders.size > 1) {
                            LfButton("Remove", { actions.removeMovieFolder(folder) })
                        } else {
                            LfButton("Change...", actions::chooseMovieFolder)
                        }
                    }
                }
                Hairline()
                Setting("Another drive or folder", "Show movies from more than one place as one library.") {
                    LfButton("Add...", actions::addMovieFolder)
                }
                Hairline()
                Setting(
                    "Subtitle folder",
                    state.subtitleFolder.ifEmpty { "Automatic: next to each movie, and in a folder named subtitle." },
                    mono = state.subtitleFolder.isNotEmpty(),
                ) {
                    if (state.subtitleFolder.isNotEmpty()) LfButton("Automatic", actions::resetSubtitleFolder)
                    LfButton("Choose...", actions::chooseSubtitleFolder)
                }
            }

            Group("Posters") {
                Setting("TMDB key", if (state.tmdbKeySet) "Set. Posters are matched on TMDB first, and the picker shows them too." else "Optional. Without it, automatic posters come from the movie itself.") {
                    LfButton(if (state.tmdbKeySet) "Change..." else "Add key...", { dialog = "tmdb" })
                }
                Hairline()
                Setting("Other devices can change posters", if (state.remoteAdmin) "Anyone on your home Wi-Fi can." else "Only this PC can.") {
                    LfToggle(state.remoteAdmin, actions::setRemoteAdmin, "Other devices can change posters")
                }
            }

            Group("Windows") {
                Setting("Keep this PC awake while sharing", "Stops Windows from sleeping in the middle of a movie.") {
                    LfToggle(state.keepAwake, actions::setKeepAwake, "Keep this PC awake while sharing")
                }
                Hairline()
                Setting("Keep running when the window is closed", if (state.minimizeToTray) "LocalFlix stays in the tray, next to the clock." else "Closing the window stops sharing.") {
                    LfToggle(state.minimizeToTray, actions::setMinimizeToTray, "Keep running when the window is closed")
                }
                if (state.runAtStartupSupported) {
                    Hairline()
                    Setting("Start with Windows", "Opens quietly in the tray when you sign in.") {
                        LfToggle(state.runAtStartupEnabled, actions::setRunAtStartup, "Start with Windows")
                    }
                }
                Hairline()
                Setting("Start sharing when the TV turns on", if (state.tvAutoStartEnabled) state.tvSummary else "Off. Only on your home Wi-Fi when on.") {
                    LfButton("Set up...", { dialog = "tv" })
                }
                Hairline()
                Setting("Windows Firewall", if (state.firewallOk) "Allowed: TVs and phones can reach port ${state.port}." else "Not allowed yet. TVs and phones may not find this PC.") {
                    if (!state.firewallOk) LfButton("Allow...", actions::allowThroughFirewall)
                }
                Hairline()
                Setting("Port", "${state.port}" + if (state.running) ". A change applies the next time you start sharing." else "", mono = !state.running) {
                    LfButton("Change...", { dialog = "port" })
                }
            }

            Group("About") {
                Setting("LocalFlix $LOCALFLIX_VERSION", "Free and open source. Made by Huerte.") {
                    LfButton("GitHub", { actions.openUrl(BrandLinks.GITHUB) })
                    LfButton("Buy me a coffee", { actions.openUrl(BrandLinks.KOFI) })
                }
                Hairline()
                Text(
                    "Subtitles from OpenSubtitles.com and SubSource.net. Posters and movie details from IMDb and TMDB. This product uses the TMDB API but is not endorsed or certified by TMDB. Videos are converted with FFmpeg. Subtitle auto-sync comes from ZPlayer, with earshot speech detection. Every library used is listed in NOTICE.md on GitHub.",
                    color = LfColors.Faint, fontSize = 12.sp, lineHeight = 17.sp,
                    modifier = Modifier.padding(horizontal = LfSpace.lg, vertical = LfSpace.md),
                )
            }
        }
    }

    when (dialog) {
        "tmdb" -> TmdbKeyDialog(actions.currentTmdbKey(), onSave = { actions.setTmdbKey(it); dialog = null }, onDismiss = { dialog = null }, openUrl = actions::openUrl)
        "port" -> PortDialog(actions.currentPort(), onSave = { actions.setPort(it); dialog = null }, onDismiss = { dialog = null })
        "tv" -> TvAutoStartDialog(
            config = actions.tvSettings(),
            onSave = { enabled, ssids, gws, ip, mac -> actions.configureTvAutoStart(enabled, ssids, gws, ip, mac); dialog = null },
            onDismiss = { dialog = null },
        )
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    SectionLabel(title, Modifier.padding(bottom = 10.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(LfColors.Panel), content = content)
    Spacer(Modifier.height(28.dp))
}

@Composable
private fun Setting(title: String, detail: String, mono: Boolean = false, control: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = LfSpace.lg, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp)
            Spacer(Modifier.height(2.dp))
            Text(
                detail, color = LfColors.Dim, fontSize = 12.5.sp, lineHeight = 17.sp,
                fontFamily = if (mono) LfType.mono else LfType.family,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(LfSpace.xl))
        Row(horizontalArrangement = Arrangement.spacedBy(LfSpace.sm), verticalAlignment = Alignment.CenterVertically) { control() }
    }
}
