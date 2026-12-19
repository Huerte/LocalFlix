package com.sarge.localflix.server

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import kotlin.math.abs

/**
 * Poster pipeline: cover inside the video, then a picture next to it, then the best-looking video frame.
 * The user can always replace it by hand (online match, another frame, an uploaded image or a link).
 */
class Posters(private val ctx: Context, private val lib: Library) {
    private val dir = File(ctx.filesDir, "posters").apply { mkdirs() }
    private val frameDir = File(ctx.cacheDir, "frames").apply { mkdirs() }
    private val custom = ctx.getSharedPreferences("posters_custom", Context.MODE_PRIVATE)
    private val failed = ConcurrentHashMap.newKeySet<String>()
    private val queued = ConcurrentHashMap.newKeySet<String>()
    private val queue = LinkedBlockingQueue<Movie>()
    private val durations = ConcurrentHashMap<String, Double>()

    init {
        Thread({ while (true) { val m = queue.take(); try { process(m) } catch (_: Throwable) { failed += m.id } finally { queued -= m.id } } },
            "posters").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    fun file(id: String) = File(dir, "$id.jpg")
    fun frameFile(id: String, n: Int) = File(File(frameDir, id), "$n.jpg")
    fun pending() = queued.size
    fun duration(id: String): Double? = durations[id]

    /** ("ready", version) | ("pending", 0) | ("none", 0) */
    fun state(m: Movie): Pair<String, Long> {
        val f = file(m.id)
        if (f.isFile) return "ready" to f.lastModified() / 1000
        return if (m.id in queued) "pending" to 0L else "none" to 0L
    }

    fun schedule(movies: List<Movie>, refresh: Boolean = false) {
        for (m in movies) {
            if (m.id in queued) continue
            if (refresh && !custom.getBoolean(m.id, false)) { file(m.id).delete(); failed -= m.id; clearThumbs(m.id) }
            if (file(m.id).isFile || m.id in failed) continue
            queued += m.id
            queue.add(m)
        }
    }

    // ---- storing a chosen image
    /** Decodes, shrinks and stores an image as the poster. Returns false when the bytes are not a usable picture. */
    fun setImage(id: String, bytes: ByteArray, byHand: Boolean): Boolean {
        val bmp = decodeScaled(bytes, 600) ?: return false
        if (bmp.width < 60 || bmp.height < 60) return false
        val tmp = File(dir, "$id.tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        if (!tmp.renameTo(file(id))) { file(id).delete(); tmp.renameTo(file(id)) }
        clearThumbs(id)
        custom.edit().putBoolean(id, byHand).apply()
        failed -= id
        return true
    }

    /** Back to the automatic poster. */
    fun reset(id: String) {
        file(id).delete(); clearThumbs(id)
        custom.edit().remove(id).apply()
        failed -= id
        lib.get(id)?.let { schedule(listOf(it)) }
    }

    fun thumb(id: String, width: Int): File? {
        val src = file(id).takeIf { it.isFile } ?: return null
        val w = width.coerceIn(120, 1080)
        val out = File(dir, "$id.t$w.jpg")
        if (out.isFile && out.lastModified() >= src.lastModified()) return out
        val bmp = decodeScaled(src.readBytes(), w) ?: return src
        if (bmp.width >= (BitmapFactory.Options().also { o -> o.inJustDecodeBounds = true; BitmapFactory.decodeFile(src.path, o) }.outWidth)) return src
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        return out
    }

    private fun clearThumbs(id: String) { dir.listFiles { f -> f.name.startsWith("$id.t") }?.forEach { it.delete() } }

    // ---- frame candidates for the picker
    /** A handful of different frames from the video (cached), for the user to choose from. */
    fun frames(m: Movie, count: Int = 8): List<File> {
        val d = File(frameDir, m.id).apply { mkdirs() }
        val have = (0 until count).map { File(d, "$it.jpg") }
        if (have.all { it.isFile }) return have
        val r = open(m) ?: return emptyList()
        try {
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return emptyList()
            durations[m.id] = dur / 1000.0
            for (i in 0 until count) {
                val f = have[i]
                if (f.isFile) continue
                val t = (dur * (0.06 + 0.88 * i / (count - 1).coerceAtLeast(1))).toLong() * 1000
                val bmp = r.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { shrink(it, 640) } ?: continue
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            }
        } finally { try { r.release() } catch (_: Exception) {} }
        return have.filter { it.isFile }
    }

    // ---- automatic poster
    private fun process(m: Movie) {
        val r = open(m)
        try {
            r?.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { durations[m.id] = it / 1000.0 }
            // 1. cover art inside the video
            r?.embeddedPicture?.let { if (setImage(m.id, it, false)) return }
            // 2. a picture next to the video
            sidecar(m)?.let { if (setImage(m.id, it.readBytes(), false)) return }
            // 3. the best of a few frames
            if (r != null) {
                val dur = durations[m.id]?.let { (it * 1000).toLong() }
                var best: Bitmap? = null
                var bestScore = -1.0
                for (p in doubleArrayOf(0.10, 0.22, 0.35, 0.5, 0.65)) {
                    val t = ((dur ?: 600_000L) * p).toLong() * 1000
                    val bmp = r.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { shrink(it, 640) } ?: continue
                    val s = score(bmp)
                    if (s > bestScore) { bestScore = s; best = bmp }
                }
                val b = best
                if (b != null) {
                    val tmp = File(dir, "${m.id}.tmp")
                    tmp.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                    tmp.renameTo(file(m.id))
                    return
                }
            }
            failed += m.id
        } finally { try { r?.release() } catch (_: Exception) {} }
    }

    private fun open(m: Movie): MediaMetadataRetriever? {
        val r = MediaMetadataRetriever()
        return try {
            if (m.file != null) r.setDataSource(m.file.path) else r.setDataSource(ctx, m.uri)
            r
        } catch (_: Exception) { try { r.release() } catch (_: Exception) {}; null }
    }

    private fun sidecar(m: Movie): File? {
        val dirf = m.file?.parentFile ?: return null
        val names = listOf(m.name, m.name + "-poster", m.name + ".poster", "poster", "folder", "cover", "movie", "front")
        for (n in names) for (e in arrayOf("jpg", "jpeg", "png", "webp")) File(dirf, "$n.$e").takeIf { it.isFile }?.let { return it }
        return null
    }

    /** Higher = more detail, and not a black or washed-out frame. */
    private fun score(b: Bitmap): Double {
        val s = Bitmap.createScaledBitmap(b, 64, 36, true)
        val lum = DoubleArray(64 * 36) { i -> val p = s.getPixel(i % 64, i / 64); 0.299 * (p shr 16 and 255) + 0.587 * (p shr 8 and 255) + 0.114 * (p and 255) }
        val mean = lum.average()
        if (mean < 28 || mean > 225) return 0.0
        var g = 0.0
        for (y in 0 until 35) for (x in 0 until 63) g += abs(lum[y * 64 + x] - lum[y * 64 + x + 1]) + abs(lum[y * 64 + x] - lum[(y + 1) * 64 + x])
        return g / (lum.size) * (1.0 - abs(mean - 120) / 240.0)
    }

    private fun shrink(b: Bitmap, maxW: Int): Bitmap =
        if (b.width <= maxW) b else Bitmap.createScaledBitmap(b, maxW, (b.height * maxW.toFloat() / b.width).toInt(), true)

    private fun decodeScaled(bytes: ByteArray, maxW: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (o.outWidth / (sample * 2) >= maxW) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return shrink(bmp, maxW)
    }
}
