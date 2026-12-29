package com.sarge.localflix.presentation.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/**
 * Loading placeholder shaped like the Home screen: title, details and two rows of posters.
 * One view draws every block and pulses them together about 12 times a second, which stays cheap on a slow TV.
 */
class SkeletonView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val block = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        block.color = Pulse.color()
        if (isShown) postInvalidateDelayed(Pulse.FRAME_MS)
        fun box(x: Int, y: Int, w: Int, h: Int, radius: Int = 4) {
            canvas.drawRoundRect(
                x * density, y * density, (x + w) * density, (y + h) * density,
                radius * density, radius * density, block,
            )
        }
        // Positions are measured from the top of the area below the header.
        box(48, 40, 300, 30)
        box(48, 84, 220, 12)
        box(48, 112, 430, 12)
        box(48, 132, 360, 12)
        val screen = (width / density).toInt()
        for (rowTop in intArrayOf(176, 400)) {
            box(48, rowTop, 140, 16)
            var x = 48
            while (x < screen) {
                box(x, rowTop + 28, 122, 183, 6)
                x += 132
            }
        }
    }
}
