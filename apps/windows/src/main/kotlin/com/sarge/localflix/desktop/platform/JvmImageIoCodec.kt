package com.sarge.localflix.desktop.platform

import com.sarge.localflix.core.domain.ImageCodecPort
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.abs

/**
 * Pure JVM ImageIO implementation of ImageCodecPort.
 * Flattens RGBA images onto an opaque RGB canvas before JPEG compression so PNG posters never corrupt color channels.
 */
class JvmImageIoCodec : ImageCodecPort {

    override fun resizeToJpeg(raw: ByteArray, maxWidth: Int, quality: Int): ByteArray? {
        val src = runCatching { ImageIO.read(ByteArrayInputStream(raw)) }.getOrNull() ?: return null
        if (src.width < 60 || src.height < 60) return null
        val targetW = minOf(src.width, maxWidth)
        val targetH = (src.height * targetW.toDouble() / src.width).toInt().coerceAtLeast(1)

        val rgb = BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB)
        val g = rgb.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.color = Color.BLACK
            g.fillRect(0, 0, targetW, targetH)
            g.drawImage(src, 0, 0, targetW, targetH, null)
        } finally {
            g.dispose()
        }

        val writers = ImageIO.getImageWritersByFormatName("jpeg")
        if (!writers.hasNext()) return null
        val writer = writers.next()
        val out = ByteArrayOutputStream()
        return try {
            val param = writer.defaultWriteParam.apply {
                if (canWriteCompressed()) {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = (quality.coerceIn(10, 100) / 100f)
                }
            }
            ImageIO.createImageOutputStream(out).use { ios ->
                writer.output = ios
                writer.write(null, IIOImage(rgb, null, null), param)
            }
            out.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            writer.dispose()
        }
    }

    override fun readImageWidth(file: File): Int {
        if (!file.isFile) return 0
        return runCatching {
            ImageIO.createImageInputStream(file).use { stream ->
                val readers = ImageIO.getImageReaders(stream)
                if (!readers.hasNext()) return 0
                val reader = readers.next()
                try {
                    reader.input = stream
                    reader.getWidth(0)
                } finally {
                    reader.dispose()
                }
            }
        }.getOrDefault(0)
    }

    override fun scoreLuminance(jpegBytes: ByteArray): Double {
        val src = runCatching { ImageIO.read(ByteArrayInputStream(jpegBytes)) }.getOrNull() ?: return 0.0
        val w = 64
        val h = 36
        val small = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = small.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(src, 0, 0, w, h, null)
        } finally {
            g.dispose()
        }

        val lum = DoubleArray(w * h) { idx ->
            val p = small.getRGB(idx % w, idx / w)
            0.299 * (p shr 16 and 255) + 0.587 * (p shr 8 and 255) + 0.114 * (p and 255)
        }
        val mean = lum.average()
        if (mean < 28.0 || mean > 225.0) return 0.0
        var grad = 0.0
        for (y in 0 until (h - 1)) {
            for (x in 0 until (w - 1)) {
                grad += abs(lum[y * w + x] - lum[y * w + x + 1]) + abs(lum[y * w + x] - lum[(y + 1) * w + x])
            }
        }
        return (grad / lum.size) * (1.0 - abs(mean - 120.0) / 240.0)
    }
}

