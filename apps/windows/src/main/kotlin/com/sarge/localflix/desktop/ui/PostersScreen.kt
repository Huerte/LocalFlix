package com.sarge.localflix.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/** All covers in a grid. Click one to open the picker beside it. Esc closes the picker. */
@Composable
fun PostersScreen(
    running: Boolean,
    baseUrl: String,
    movies: List<MovieSummaryUi>,
    loading: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    selectedId: String?,
    onSelect: (String?) -> Unit,
    posterUrl: (MovieSummaryUi, Int) -> String,
    onPosterChanged: (String) -> Unit,
    onStart: () -> Unit,
) {
    if (!running) {
        Box(Modifier.fillMaxSize().padding(LfSpace.page), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Posters need the server running", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Start sharing, then pick covers from the internet, a frame of the movie, or an image on this PC.",
                    color = LfColors.Dim, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.width(420.dp),
                )
                Spacer(Modifier.height(24.dp))
                LfButton("Start sharing", onStart, style = LfButtonStyle.Primary)
            }
        }
        return
    }

    val filtered = remember(movies, query) { filterMovies(movies, query) }
    val gridState = rememberLazyGridState()
    // Stepping with the keyboard keeps the selected poster in view.
    LaunchedEffect(selectedId) {
        val i = filtered.indexOfFirst { it.id == selectedId }
        if (i >= 0 && gridState.layoutInfo.visibleItemsInfo.none { it.index == i }) gridState.animateScrollToItem(i)
    }
    val active = selectedId?.let { id -> movies.firstOrNull { it.id == id } }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(
                Modifier.fillMaxWidth().padding(start = LfSpace.page, end = LfSpace.xl, top = LfSpace.xl, bottom = LfSpace.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Posters", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(LfSpace.md))
                Text(
                    if (loading) "loading..." else if (query.isBlank()) "${movies.size} movies" else "${filtered.size} of ${movies.size}",
                    color = LfColors.Faint, fontSize = 13.sp,
                )
                Spacer(Modifier.weight(1f))
                LfTextField(query, onQuery, "Find a movie", Modifier.width(260.dp), leading = LucideIcons.Search)
            }
            when {
                loading -> Unit
                filtered.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (movies.isEmpty()) "No movies yet. Add files to your movie folder, then Rescan (F5)." else "Nothing matches \"$query\".",
                        color = LfColors.Dim, fontSize = 14.sp,
                    )
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 136.dp),
                    contentPadding = PaddingValues(start = LfSpace.page, end = LfSpace.xl, bottom = LfSpace.page, top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filtered, key = { it.id }) { m ->
                        PosterTile(m, posterUrl(m, 300), selected = m.id == selectedId) { onSelect(m.id) }
                    }
                }
            }
        }
        if (active != null) {
            Box(Modifier.width(1.dp).fillMaxHeight().background(LfColors.Line))
            Box(Modifier.width(430.dp).fillMaxHeight().background(LfColors.Panel)) {
                val idx = filtered.indexOfFirst { it.id == active.id }
                PosterPickerView(
                    baseUrl = baseUrl,
                    movie = active,
                    currentPosterUrl = posterUrl(active, 450),
                    positionLabel = if (idx >= 0 && filtered.size > 1) "${idx + 1} of ${filtered.size}" else "",
                    onClose = { onSelect(null) },
                    onStep = { d -> filtered.getOrNull(idx + d)?.let { onSelect(it.id) } },
                    onPosterUpdated = onPosterChanged,
                )
            }
        }
    }
}

@Composable
private fun PosterTile(movie: MovieSummaryUi, url: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val lift by animateFloatAsState(if (hovered && !selected) 1.03f else 1f, tween(140))
    Column(
        Modifier
            .hoverable(interaction)
            .focusable(interactionSource = interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interaction, indication = null, role = Role.Button, onClickLabel = "Change poster of ${movie.title}", onClick = onClick),
    ) {
        RemotePosterImage(
            url = url,
            contentDescription = movie.title,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .scale(lift)
                .focusRing(focused)
                .then(if (selected) Modifier.border(2.dp, LfColors.Red, RoundedCornerShape(6.dp)) else Modifier),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            movie.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected || hovered) LfColors.Text else LfColors.Dim,
        )
        if (movie.year != null) Text(movie.year.toString(), fontSize = 12.sp, color = LfColors.Faint)
    }
}

/** The movies whose title contains [query] (ignoring case). Shared by the grid and the next/previous shortcuts. */
fun filterMovies(movies: List<MovieSummaryUi>, query: String): List<MovieSummaryUi> {
    val q = query.trim().lowercase(Locale.ROOT)
    return if (q.isEmpty()) movies else movies.filter { it.title.lowercase(Locale.ROOT).contains(q) }
}
