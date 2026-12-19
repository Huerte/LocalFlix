package com.sarge.localflix.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sarge.localflix.desktop.domain.DesktopUiState

/**
 * Home. Three states, like the phone app:
 * no folder yet -> where are your movies; ready -> the beating Play button; sharing -> what is shared and how to reach it.
 */
@Composable
fun HomeScreen(
    state: DesktopUiState,
    movies: List<MovieSummaryUi>,
    posterUrl: (MovieSummaryUi) -> String,
    actions: AppActions,
    onOpenPoster: (String) -> Unit,
    onSeeAllPosters: () -> Unit,
) {
    when {
        !state.hasFolder -> NoFolder(actions)
        !state.running -> Ready(state, actions)
        else -> Sharing(state, movies, posterUrl, actions, onOpenPoster, onSeeAllPosters)
    }
}

@Composable
private fun NoFolder(actions: AppActions) {
    Centered {
        Text("Where are your movies?", fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Text(
            "Choose the folder or drive that holds them. LocalFlix only reads your files. It never moves or changes them.",
            color = LfColors.Dim, fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 430.dp),
        )
        Spacer(Modifier.height(28.dp))
        LfButton("Choose folder", actions::chooseMovieFolder, style = LfButtonStyle.Primary)
        Spacer(Modifier.height(12.dp))
        Text("Ctrl+O", color = LfColors.Faint, fontSize = 12.sp)
    }
}

@Composable
private fun Ready(state: DesktopUiState, actions: AppActions) {
    Centered {
        BeatingPlayButton(size = 176.dp, onClick = actions::startSharing)
        Spacer(Modifier.height(20.dp))
        Text("Start sharing", fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        val first = state.movieFolders.firstOrNull().orEmpty()
        val more = state.movieFolders.size - 1
        Text(
            first + if (more > 0) "  and $more more" else "",
            color = LfColors.Dim, fontSize = 13.sp, fontFamily = LfType.mono, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 520.dp),
        )
        Spacer(Modifier.height(18.dp))
        Text("Your TV finds this PC by itself once sharing starts.   Ctrl+Enter", color = LfColors.Faint, fontSize = 12.sp)
    }
}

@Composable
private fun Sharing(
    state: DesktopUiState,
    movies: List<MovieSummaryUi>,
    posterUrl: (MovieSummaryUi) -> String,
    actions: AppActions,
    onOpenPoster: (String) -> Unit,
    onSeeAllPosters: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = LfSpace.xxl)) {
        // What is shared
        Row(Modifier.fillMaxWidth().padding(horizontal = LfSpace.page), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(LfColors.Green))
                    Spacer(Modifier.width(8.dp))
                    SectionLabel("Sharing on your network")
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    when (state.movieCount) {
                        -1 -> "Counting movies..."
                        0 -> "No movies found"
                        1 -> "1 movie"
                        else -> "${state.movieCount} movies"
                    },
                    fontSize = 40.sp, fontWeight = FontWeight.SemiBold, lineHeight = 44.sp,
                )
                Spacer(Modifier.height(6.dp))
                val bits = buildList {
                    if (state.movieCount > 0) add("${state.withSubsCount} with subtitles")
                    if (state.pendingPosters > 0) add("${state.pendingPosters} posters still loading")
                    add(if (state.ffmpegAvailable) "Converts MKV, HEVC and DTS on the fly" else "No ffmpeg: files play as they are")
                }
                Text(bits.joinToString("   ·   "), color = LfColors.Dim, fontSize = 13.5.sp)
            }
            LfButton("Rescan", actions::rescan)
            Spacer(Modifier.width(LfSpace.sm))
            LfButton("Open library", actions::openLibrary, style = LfButtonStyle.Primary)
        }

        Spacer(Modifier.height(36.dp))
        Hairline(Modifier.padding(horizontal = LfSpace.page))
        Spacer(Modifier.height(28.dp))

        // How to reach it
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = LfSpace.page)) {
            val tv = @Composable { m: Modifier ->
                Column(m) {
                    SectionLabel("On your TV")
                    Spacer(Modifier.height(10.dp))
                    Text("Open the LocalFlix app.", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text("It finds this PC by itself. Nothing to type.", color = LfColors.Dim, fontSize = 13.5.sp)
                }
            }
            val browser = @Composable { m: Modifier -> BrowserAddress(state, actions, m) }
            if (maxWidth > 760.dp) {
                Row { tv(Modifier.weight(1f)); Spacer(Modifier.width(LfSpace.xxl)); browser(Modifier.weight(1.4f)) }
            } else {
                Column { tv(Modifier); Spacer(Modifier.height(LfSpace.xl)); browser(Modifier) }
            }
        }

        Spacer(Modifier.height(36.dp))

        // The library itself
        Row(Modifier.fillMaxWidth().padding(start = LfSpace.page, end = LfSpace.page - 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("In your library", Modifier.weight(1f))
            if (movies.isNotEmpty()) LfButton("Change posters", onSeeAllPosters, style = LfButtonStyle.Quiet)
        }
        Spacer(Modifier.height(12.dp))
        if (movies.isEmpty()) {
            Text(
                if (state.movieCount == 0) "Add video files to your movie folder, then press Rescan (F5)." else "Loading...",
                color = LfColors.Dim, fontSize = 13.5.sp, modifier = Modifier.padding(horizontal = LfSpace.page),
            )
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = LfSpace.page),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(movies.take(40), key = { it.id }) { m -> ShelfPoster(m, posterUrl(m)) { onOpenPoster(m.id) } }
            }
        }
    }
}

@Composable
private fun BrowserAddress(state: DesktopUiState, actions: AppActions, modifier: Modifier) {
    var copied by remember { mutableStateOf(false) }
    Column(modifier) {
        SectionLabel("On a phone, tablet or computer")
        Spacer(Modifier.height(10.dp))
        val lan = state.primaryLanUrl
        if (lan == null) {
            Text("No network found.", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text("Connect this PC to your router or turn on its hotspot.", color = LfColors.Amber, fontSize = 13.5.sp)
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(lan.removePrefix("http://"), fontSize = 22.sp, fontFamily = LfType.mono)
            Spacer(Modifier.width(LfSpace.md))
            LfButton(if (copied) "Copied" else "Copy", { actions.copyToClipboard(lan); copied = true }, style = LfButtonStyle.Quiet)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Type it into a browser on the same Wi-Fi. On iPhone, Mac and Windows, ${state.mdnsUrl.removePrefix("http://")} works too.",
            color = LfColors.Dim, fontSize = 13.5.sp, lineHeight = 19.sp,
        )
    }
}

@Composable
private fun ShelfPoster(movie: MovieSummaryUi, url: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val lift by animateFloatAsState(if (hovered || focused) 1.03f else 1f, tween(140))
    Column(
        Modifier
            .width(128.dp)
            .hoverable(interaction)
            .focusable(interactionSource = interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interaction, indication = null, role = Role.Button, onClickLabel = "Change poster of ${movie.title}", onClick = onClick),
    ) {
        RemotePosterImage(
            url = url,
            contentDescription = movie.title,
            modifier = Modifier.width(128.dp).height(192.dp).scale(lift).focusRing(focused),
        )
        Spacer(Modifier.height(8.dp))
        Text(movie.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (hovered) LfColors.Text else LfColors.Dim)
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(LfSpace.page), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}
