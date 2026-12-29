package com.sarge.localflix.server

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import kotlin.math.PI
import kotlin.math.cos

/** A rounded 2:3 poster. While [loading] it is a solid block that slowly brightens and dims. */
class PosterView(context: Context, private val radius: Float) : ImageView(context) {
    var loading = false
        set(value) { field = value; invalidate() }

    private val paint = Paint()

    init {
        scaleType = ScaleType.CENTER_CROP
        setBackgroundColor(context.getColor(R.color.surface2))
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, radius)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, w * 3 / 2)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!loading) return
        val phase = (SystemClock.uptimeMillis() % 1300L) / 1300f
        val t = (1f - cos(phase * 2f * PI.toFloat())) / 2f
        fun channel(from: Int, to: Int) = (from + (to - from) * t).toInt()
        paint.setARGB(255, channel(0x1C, 0x3A), channel(0x21, 0x42), channel(0x29, 0x50))
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        postInvalidateDelayed(33)
    }
}
