package com.sarge.localflix.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.LruCache
import android.widget.ImageView
import com.sarge.localflix.presentation.view.PulseDrawable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Memory + disk poster loader tuned for 60fps Android TV RecyclerView scrolling.
 * Also synthesizes smooth blurred cinema backdrops for the Netflix Hero Spotlight.
 */
object PosterLoader {

    private val maxMemKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
    private val cacheSizeKb = (maxMemKb / 6).coerceAtLeast(8 * 1024)
    private val networkSemaphore = Semaphore(4)

    // Decoding on every core at once starves the UI thread on TV boxes.
    private val decodeSemaphore = Semaphore(2)

    private val memCache = object : LruCache<String, Bitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun bindPoster(
        scope: CoroutineScope,
        imageView: ImageView,
        url: String?,
        targetWidthPx: Int = 320,
        targetHeightPx: Int = 480,
        pending: Boolean = false,
        onLoaded: ((Boolean) -> Unit)? = null,
    ) {
        (imageView.tag as? Job)?.cancel()
        if (url.isNullOrBlank()) {
            imageView.setImageDrawable(null)
            // Still being made on the server: keep the skeleton. No poster at all: leave the card to its title.
            imageView.background = if (pending) skeletonFor(imageView) else null
            onLoaded?.invoke(false)
            return
        }
        val cacheKey = "$url@$targetWidthPx"
        val cached = memCache.get(cacheKey)
        if (cached != null && !cached.isRecycled) {
            imageView.background = null
            imageView.setImageBitmap(cached)
            imageView.alpha = 1f
            onLoaded?.invoke(true)
            return
        }

        imageView.setImageDrawable(null)
        imageView.alpha = 1f
        imageView.background = skeletonFor(imageView)
        val appContext = imageView.context.applicationContext
        val job = scope.launch {
            val bmp = fetchBitmap(appContext, url, cacheKey, targetWidthPx, targetHeightPx)
            imageView.background = null
            if (bmp != null) {
                imageView.setImageBitmap(bmp)
                onLoaded?.invoke(true)
            } else {
                onLoaded?.invoke(false)
            }
        }
        imageView.tag = job
    }

    private fun skeletonFor(view: ImageView) = PulseDrawable(4f * view.resources.displayMetrics.density)

    fun bindBackdrop(
        scope: CoroutineScope,
        imageView: ImageView,
        url: String?,
        fadeToPage: Boolean = false,
    ) {
        (imageView.tag as? Job)?.cancel()
        if (url.isNullOrBlank()) {
            imageView.setImageDrawable(null)
            return
        }
        val blurKey = "backdrop:$fadeToPage:$url"
        val cached = memCache.get(blurKey)
        if (cached != null && !cached.isRecycled) {
            imageView.setImageBitmap(cached)
            imageView.alpha = 1f
            return
        }

        val appContext = imageView.context.applicationContext
        val job = scope.launch {
            val source = fetchBitmap(appContext, url, "$url@360", 360, 540)
            if (source == null) {
                imageView.setImageDrawable(null)
                return@launch
            }
            val blurred = withContext(Dispatchers.Default) {
                memCache.get(blurKey) ?: createCinemaBackdrop(source, fadeToPage).also {
                    memCache.put(blurKey, it)
                }
            }
            imageView.setImageBitmap(blurred)
            imageView.alpha = 1f
        }
        imageView.tag = job
    }

    private suspend fun fetchBitmap(
        context: Context,
        url: String,
        cacheKey: String,
        reqW: Int,
        reqH: Int,
    ): Bitmap? = withContext(Dispatchers.IO) {
        memCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return@withContext it }

        val dir = File(context.cacheDir, "posters_v2").apply { mkdirs() }
        val diskFile = File(dir, sha1(url) + ".img")

        if (!diskFile.isFile || diskFile.length() == 0L) {
            networkSemaphore.withPermit {
                if (!diskFile.isFile || diskFile.length() == 0L) {
                    downloadToFile(url, diskFile)
                }
            }
        }
        if (!diskFile.isFile || diskFile.length() == 0L) return@withContext null

        val decoded = decodeSemaphore.withPermit { decodeSampled(diskFile, reqW, reqH) }
        if (decoded != null) {
            decoded.prepareToDraw() // upload to the GPU ahead of the first draw
            memCache.put(cacheKey, decoded)
        } else {
            diskFile.delete() // damaged or not an image: fetch it again next time
        }
        decoded
    }

    private fun downloadToFile(url: String, target: File) {
        // Unique name: two views can ask for the same poster at once.
        val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 7000
                instanceFollowRedirects = true
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out) }
                }
                if (tmp.length() > 64L) {
                    tmp.renameTo(target)
                } else {
                    tmp.delete()
                }
            }
        } catch (e: Exception) {
            tmp.delete()
        } finally {
            conn?.disconnect()
        }
    }

    private fun decodeSampled(file: File, reqW: Int, reqH: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while (bounds.outWidth / (sample * 2) >= reqW && bounds.outHeight / (sample * 2) >= reqH) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            memCache.evictAll()
            null
        }
    }

    /**
     * Fast low-res multi-pass box blur + dark cinema tint so any vertical poster turns into
     * a silky widescreen Netflix atmospheric backdrop with zero GPU shader cost while scrolling.
     */
    private fun createCinemaBackdrop(src: Bitmap, fadeToPage: Boolean): Bitmap {
        val w = 96
        val h = 54
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(small)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        // Crop the upper-middle 16:9 slice of the poster for rich colors
        val cropH = (src.width * 9 / 16).coerceAtLeast(1).coerceAtMost(src.height)
        val top = ((src.height - cropH) / 4).coerceAtLeast(0)
        val srcRect = android.graphics.Rect(0, top, src.width, (top + cropH).coerceAtMost(src.height))
        val dstRect = android.graphics.Rect(0, 0, w, h)
        canvas.drawBitmap(src, srcRect, dstRect, paint)
        canvas.drawColor(Color.argb(115, 11, 13, 16))

        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        boxBlur(pixels, w, h, radius = 5)
        boxBlur(pixels, w, h, radius = 5)
        small.setPixels(pixels, 0, w, 0, 0, w, h)
        // Painted into the picture once, so the TV does not blend two full-width gradients every frame.
        if (fadeToPage) {
            val shade = Paint()
            fun fade(x1: Float, y1: Float, x2: Float, y2: Float, colors: IntArray) {
                shade.shader = LinearGradient(x1, y1, x2, y2, colors, null, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), shade)
            }
            fade(0f, 0f, w.toFloat(), 0f, intArrayOf(0xF20B0D10.toInt(), 0xA60B0D10.toInt(), 0x1A0B0D10))
            fade(0f, h - 1f, 0f, 0f, intArrayOf(0xFF0B0D10.toInt(), 0x330B0D10, 0x660B0D10))
        }
        return small
    }

    private fun boxBlur(px: IntArray, w: Int, h: Int, radius: Int) {
        val tmp = IntArray(px.size)
        val div = radius * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var r = 0; var g = 0; var b = 0
                for (k in -radius..radius) {
                    val c = px[row + (x + k).coerceIn(0, w - 1)]
                    r += (c shr 16) and 0xFF
                    g += (c shr 8) and 0xFF
                    b += c and 0xFF
                }
                tmp[row + x] = (0xFF shl 24) or ((r / div) shl 16) or ((g / div) shl 8) or (b / div)
            }
        }
        for (x in 0 until w) {
            for (y in 0 until h) {
                var r = 0; var g = 0; var b = 0
                for (k in -radius..radius) {
                    val c = tmp[(y + k).coerceIn(0, h - 1) * w + x]
                    r += (c shr 16) and 0xFF
                    g += (c shr 8) and 0xFF
                    b += c and 0xFF
                }
                px[y * w + x] = (0xFF shl 24) or ((r / div) shl 16) or ((g / div) shl 8) or (b / div)
            }
        }
    }

    private fun sha1(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}

