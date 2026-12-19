package com.sarge.localflix.desktop

import com.sarge.localflix.desktop.platform.JvmImageIoCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import javax.imageio.ImageIO

class JvmImageIoCodecTest {
    private val codec = JvmImageIoCodec()

    @Test
    fun resizesRgbaPngToJpegAndScoresFrames() {
        val img = BufferedImage(800, 1200, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        for (y in 0 until 1200 step 40) {
            g.color = if ((y / 40) % 2 == 0) Color(190, 60, 70, 220) else Color(40, 80, 160, 255)
            g.fillRect(0, y, 800, 40)
        }
        g.dispose()

        val pngBytes = ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
        val resized = codec.resizeToJpeg(pngBytes, maxWidth = 300, quality = 85)
        assertNotNull(resized)

        val temp = Files.createTempFile("poster", ".jpg").toFile()
        try {
            temp.writeBytes(resized!!)
            assertEquals(300, codec.readImageWidth(temp))
            assertTrue("Textured frame should score > 0", codec.scoreLuminance(resized) > 0.5)
        } finally {
            temp.delete()
        }

        val black = BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB)
        val blackJpeg = ByteArrayOutputStream().also { ImageIO.write(black, "jpeg", it) }.toByteArray()
        assertEquals(0.0, codec.scoreLuminance(blackJpeg), 0.001)
    }
}

