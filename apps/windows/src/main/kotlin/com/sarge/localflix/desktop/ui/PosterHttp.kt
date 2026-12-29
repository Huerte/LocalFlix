package com.sarge.localflix.desktop.ui

import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

class MovieSummaryUi(
    val id: String,
    val title: String,
    val year: Int?,
    val pv: Long,
)

/** Talks to the local server over HTTP, the same API the TV app and the web page use. */
object DesktopPosterHttp {
    /** The movie list from /api/movies, or an empty list if the server cannot be reached. */
    suspend fun fetchMovies(baseUrl: String): List<MovieSummaryUi> = runCatching {
        val arr = JSONArray(fetchText("$baseUrl/api/movies"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            MovieSummaryUi(o.getString("id"), o.optString("title"), if (o.isNull("year")) null else o.optInt("year"), o.optLong("pv", 0L))
        }
    }.getOrDefault(emptyList())

    private val bmpCache = ConcurrentHashMap<String, ImageBitmap>()

    fun clearForMovie(movieId: String) {
        bmpCache.keys.removeIf { it.contains("/poster/$movieId") }
    }

    suspend fun fetchText(url: String, method: String = "GET", body: ByteArray? = null, contentType: String = "application/json"): String =
        withContext(Dispatchers.IO) {
            val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 8000
                readTimeout = 30000
                setRequestProperty("User-Agent", "LocalFlixDesktop/2.3")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", contentType)
                    outputStream.use { it.write(body) }
                }
            }
            try {
                val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
                stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            } finally {
                conn.disconnect()
            }
        }

    suspend fun loadBitmap(url: String): ImageBitmap? {
        bmpCache[url]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 20000
                    setRequestProperty("User-Agent", "LocalFlixDesktop/2.3")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val bytes = conn.inputStream.use { it.readBytes() }
                    Image.makeFromEncoded(bytes).toComposeImageBitmap().also { bmpCache[url] = it }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }
    }
}

/** A poster or video frame from the local server. Until it loads (or if it cannot), shows [title] on a dark tile. */
@Composable
fun RemotePosterImage(url: String, contentDescription: String?, modifier: Modifier = Modifier, title: String? = null) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(url) { mutableStateOf(true) }
    LaunchedEffect(url) {
        bitmap = DesktopPosterHttp.loadBitmap(url)
        loading = false
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(LfColors.Raised),
        contentAlignment = Alignment.BottomStart,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(bitmap = bmp, contentDescription = contentDescription, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (loading) {
            Skeleton()
        } else if (title != null) {
            Text(title, fontSize = 12.sp, color = LfColors.Faint, lineHeight = 15.sp, maxLines = 3, modifier = Modifier.padding(10.dp))
        }
    }
}

/** Stands in for a poster while it loads: a solid block that slowly brightens and dims. */
@Composable
private fun Skeleton() {
    val t = rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse))
    Canvas(Modifier.fillMaxSize()) { drawRect(lerp(LfColors.Raised, LfColors.Skeleton, t.value)) }
}
