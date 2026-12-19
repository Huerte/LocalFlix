package com.sarge.localflix.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

private class OnlineCandidateUi(val label: String, val src: String, val thumb: String, val full: String, val overview: String = "", val genres: List<String> = emptyList())
private class FrameCandidateUi(val n: Int, val url: String)

@Composable
fun PosterPickerView(
    baseUrl: String,
    movie: MovieSummaryUi,
    currentPosterUrl: String,
    positionLabel: String,
    onClose: () -> Unit,
    onStep: (Int) -> Unit,
    onPosterUpdated: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var searchQuery by remember(movie.id) { mutableStateOf(movie.title) }
    var onlineResults by remember(movie.id) { mutableStateOf<List<OnlineCandidateUi>>(emptyList()) }
    var onlineStatus by remember(movie.id) { mutableStateOf("Searching...") }
    var frameResults by remember(movie.id) { mutableStateOf<List<FrameCandidateUi>>(emptyList()) }
    var frameStatus by remember(movie.id) { mutableStateOf("Loading frames from the movie...") }
    var statusBanner by remember(movie.id) { mutableStateOf<String?>(null) }

    fun runSearch(q: String) {
        onlineStatus = "Searching..."
        scope.launch {
            val suffix = if (q.isBlank()) "" else "?q=" + URLEncoder.encode(q.trim(), "UTF-8")
            val obj = runCatching { JSONObject(DesktopPosterHttp.fetchText("$baseUrl/api/poster-search/${movie.id}$suffix")) }.getOrNull()
            if (obj == null) {
                onlineResults = emptyList()
                onlineStatus = "Could not reach poster search."
                return@launch
            }
            val arr = obj.optJSONArray("results") ?: JSONArray()
            val list = (0 until arr.length()).map { idx ->
                val item = arr.getJSONObject(idx)
                OnlineCandidateUi(item.optString("label"), item.optString("src"), item.getString("thumb"), item.getString("full"), item.optString("overview"), item.optJSONArray("genres")?.let { g -> (0 until g.length()).map { g.optString(it) } }.orEmpty())
            }
            onlineResults = list
            onlineStatus = if (list.isEmpty()) {
                if (obj.isNull("error")) "Nothing found. Try another movie name." else obj.optString("error")
            } else ""
        }
    }

    fun applyChange(body: JSONObject, successMessage: String) {
        statusBanner = "Applying poster..."
        scope.launch {
            val resp = runCatching {
                JSONObject(DesktopPosterHttp.fetchText("$baseUrl/api/poster/${movie.id}", "POST", body.toString().toByteArray(Charsets.UTF_8)))
            }.getOrNull()
            if (resp != null && !resp.has("error")) {
                statusBanner = successMessage
                onPosterUpdated(movie.id)
            } else {
                statusBanner = resp?.optString("error") ?: "Failed to update poster."
            }
        }
    }

    fun uploadLocalPoster() {
        val file = NativeFileDialogs.pickImageFile(null, "Choose poster for ${movie.title}") ?: return
        statusBanner = "Uploading image..."
        scope.launch {
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@launch
            val boundary = "----lf${System.nanoTime()}"
            val head = "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${file.name}\"\r\nContent-Type: application/octet-stream\r\n\r\n"
                .toByteArray(Charsets.UTF_8)
            val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
            val resp = runCatching {
                JSONObject(
                    DesktopPosterHttp.fetchText(
                        url = "$baseUrl/api/poster-upload/${movie.id}",
                        method = "POST",
                        body = head + bytes + tail,
                        contentType = "multipart/form-data; boundary=$boundary",
                    ),
                )
            }.getOrNull()
            if (resp != null && !resp.has("error")) {
                statusBanner = "Poster updated from local file."
                onPosterUpdated(movie.id)
            } else {
                statusBanner = resp?.optString("error") ?: "That file could not be used as a poster."
            }
        }
    }

    LaunchedEffect(movie.id) {
        runSearch("")
        frameStatus = "Loading video frames..."
        val framesObj = runCatching { JSONObject(DesktopPosterHttp.fetchText("$baseUrl/api/poster-frames/${movie.id}")) }.getOrNull()
        val arr = framesObj?.optJSONArray("frames") ?: JSONArray()
        val loaded = (0 until arr.length()).map { idx ->
            val f = arr.getJSONObject(idx)
            FrameCandidateUi(f.getInt("n"), "$baseUrl${f.getString("url")}")
        }
        frameResults = loaded
        frameStatus = if (loaded.isEmpty()) "No frames could be extracted from this video." else ""
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                    onClose()
                    true
                } else false
            },
    ) {
        Row(Modifier.fillMaxWidth().padding(start = LfSpace.xl, end = LfSpace.md, top = LfSpace.md, bottom = LfSpace.md), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(movie.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (positionLabel.isNotEmpty()) Text("$positionLabel   ·   PgUp / PgDn or Alt+← →", fontSize = 12.sp, color = LfColors.Faint)
            }
            if (positionLabel.isNotEmpty()) {
                LfIconButton(LucideIcons.ChevronLeft, "Previous movie", { onStep(-1) })
                LfIconButton(LucideIcons.ChevronRight, "Next movie", { onStep(1) })
                Spacer(Modifier.width(LfSpace.xs))
            }
            LfIconButton(LucideIcons.Close, "Close (Esc)", onClose)
        }
        Hairline()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = LfSpace.xl, vertical = LfSpace.lg),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(LfSpace.lg)) {
                RemotePosterImage(url = currentPosterUrl, contentDescription = movie.title, title = movie.title, modifier = Modifier.width(112.dp).height(168.dp))
                Column(Modifier.weight(1f).height(168.dp)) {
                    Text("Now showing", fontSize = 12.sp, color = LfColors.Faint)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        statusBanner ?: "Click any picture below to use it. It changes on every device at once.",
                        fontSize = 13.sp, lineHeight = 18.sp,
                        color = if (statusBanner == null) LfColors.Dim else LfColors.Text,
                    )
                    Spacer(Modifier.weight(1f))
                    LfButton("Image on this PC...", ::uploadLocalPoster, icon = LucideIcons.Upload, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(LfSpace.sm))
                    LfButton(
                        "Back to automatic",
                        { applyChange(JSONObject().put("reset", true), "Back to the automatic poster.") },
                        style = LfButtonStyle.Quiet,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.height(28.dp))
            SectionLabel("From the internet")
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(LfSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                LfTextField(searchQuery, { searchQuery = it }, "Movie title", Modifier.weight(1f), onSubmit = { runSearch(searchQuery) })
                LfButton("Search", { runSearch(searchQuery) })
            }
            Spacer(Modifier.height(LfSpace.md))
            if (onlineStatus.isNotEmpty()) {
                Text(onlineStatus, fontSize = 13.sp, color = LfColors.Dim)
            } else {
                ChunkedCandidateGrid(
                    items = onlineResults,
                    columns = 3,
                    aspect = 2f / 3f,
                    imageUrl = { it.thumb },
                    caption = { it.label + if (it.src.isNotEmpty()) "  ·  ${it.src}" else "" },
                    onPick = { c -> applyChange(JSONObject().put("url", c.full).put("overview", c.overview).put("genres", JSONArray(c.genres)), "Poster changed.") },
                )
            }

            Spacer(Modifier.height(28.dp))
            SectionLabel("From the movie")
            Spacer(Modifier.height(10.dp))
            if (frameStatus.isNotEmpty()) {
                Text(frameStatus, fontSize = 13.sp, color = LfColors.Dim)
            } else {
                ChunkedCandidateGrid(
                    items = frameResults,
                    columns = 2,
                    aspect = 16f / 9f,
                    imageUrl = { it.url },
                    caption = { "" },
                    onPick = { f -> applyChange(JSONObject().put("frame", f.n), "Poster set from a frame of the movie.") },
                )
            }
            Spacer(Modifier.height(LfSpace.xl))
        }
    }
}
