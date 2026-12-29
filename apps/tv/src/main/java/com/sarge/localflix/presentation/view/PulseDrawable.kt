package com.sarge.localflix.presentation.view

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.cos

/**
 * A poster-sized skeleton that slowly breathes while the picture loads. It takes its brightness from
 * the clock, so every card pulses together, and redraws about 12 times a second to stay cheap on a TV.
 */
class PulseDrawable(private val radius: Float) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val area = RectF()
    private val nextFrame = Runnable { invalidateSelf() }

    override fun draw(canvas: Canvas) {
        paint.color = Pulse.color()
        area.set(bounds)
        canvas.drawRoundRect(area, radius, radius, paint)
        unscheduleSelf(nextFrame)
        scheduleSelf(nextFrame, SystemClock.uptimeMillis() + Pulse.FRAME_MS)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** The shared skeleton colour, breathing between dark and lighter grey. */
internal object Pulse {
    const val FRAME_MS = 80L
    private const val PERIOD_MS = 1300L

    fun color(): Int {
        val phase = (SystemClock.uptimeMillis() % PERIOD_MS) / PERIOD_MS.toFloat()
        val t = (1f - cos(phase * 2f * PI.toFloat())) / 2f
        fun channel(from: Int, to: Int) = (from + (to - from) * t).toInt()
        return Color.rgb(channel(0x1C, 0x42), channel(0x21, 0x4A), channel(0x29, 0x57))
    }
}
