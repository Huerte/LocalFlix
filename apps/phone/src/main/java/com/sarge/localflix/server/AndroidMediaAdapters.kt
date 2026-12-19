package com.sarge.localflix.server

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.sarge.localflix.core.domain.ImageCodecPort
import com.sarge.localflix.core.domain.InspectedVideo
import com.sarge.localflix.core.domain.MovieItem
import com.sarge.localflix.core.domain.StaticAssetPort
import com.sarge.localflix.core.domain.VideoInspectorPort
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlin.math.abs

class AndroidImageCodec : ImageCodecPort {
    override fun resizeToJpeg(raw: ByteArray, maxWidth: Int, quality: Int): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        if (decoded.width < 60 || decoded.height < 60) return null
        val scaled = if (decoded.width <= maxWidth) {
            decoded
        } else {
            val targetH = (decoded.height * maxWidth.toFloat() / decoded.width).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, maxWidth, targetH, true)
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }

    override fun readImageWidth(file: File): Int {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, opts)
        return opts.outWidth
    }

    override fun scoreLuminance(jpegBytes: ByteArray): Double {
        val bmp = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size) ?: return 0.0
        val s = Bitmap.createScaledBitmap(bmp, 64, 36, true)
        val lum = DoubleArray(64 * 36) { i ->
            val p = s.getPixel(i % 64, i / 64)
            0.299 * (p shr 16 and 255) + 0.587 * (p shr 8 and 255) + 0.114 * (p and 255)
        }
        val mean = lum.average()
        if (mean < 28 || mean > 225) return 0.0
        var grad = 0.0
        for (y in 0 until 35) {
            for (x in 0 until 63) {
                grad += abs(lum[y * 64 + x] - lum[y * 64 + x + 1]) + abs(lum[y * 64 + x] - lum[(y + 1) * 64 + x])
            }
        }
        return grad / lum.size * (1.0 - abs(mean - 120.0) / 240.0)
    }
}

class AndroidVideoInspector(private val ctx: Context) : VideoInspectorPort {
    override fun open(movie: MovieItem): InspectedVideo? {
        val retriever = MediaMetadataRetriever()
        val opened = try {
            if (movie.localFile != null) {
                retriever.setDataSource(movie.localFile!!.path)
            } else {
                retriever.setDataSource(ctx, Uri.parse(movie.storageKey))
            }
            true
        } catch (_: Exception) {
            runCatching { retriever.release() }
            false
        }
        if (!opened) return null

        return object : InspectedVideo {
            override val durationSeconds: Double? =
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { it / 1000.0 }

            override fun extractEmbeddedCover(): ByteArray? = retriever.embeddedPicture

            override fun extractFrameJpeg(timeSeconds: Double, maxWidth: Int): ByteArray? {
                val us = (timeSeconds * 1_000_000.0).toLong().coerceAtLeast(0L)
                val frame = retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
                val scaled = if (frame.width <= maxWidth) {
                    frame
                } else {
                    val h = (frame.height * maxWidth.toFloat() / frame.width).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(frame, maxWidth, h, true)
                }
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
                return out.toByteArray()
            }

            override fun close() {
                runCatching { retriever.release() }
            }
        }
    }
}

class AndroidAssetAdapter(private val ctx: Context) : StaticAssetPort {
    override fun openAsset(relativePath: String): InputStream? =
        runCatching { ctx.assets.open(relativePath) }.getOrNull()
}

