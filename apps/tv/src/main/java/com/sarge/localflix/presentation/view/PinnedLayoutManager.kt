package com.sarge.localflix.presentation.view

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Netflix TV scrolling: the focused item always glides to the same spot (left edge of a row, top of the
 * page), so the eye never has to chase the cursor. Give the list enough end padding for the last item.
 */
class PinnedLayoutManager(context: Context, orientation: Int) :
    LinearLayoutManager(context, orientation, false) {

    override fun requestChildRectangleOnScreen(
        parent: RecyclerView,
        child: View,
        rect: Rect,
        immediate: Boolean,
        focusedChildVisible: Boolean,
    ): Boolean {
        val horizontal = orientation == RecyclerView.HORIZONTAL
        val params = child.layoutParams as RecyclerView.LayoutParams
        val delta = if (horizontal) {
            getDecoratedLeft(child) - params.leftMargin - paddingLeft
        } else {
            getDecoratedTop(child) - params.topMargin - paddingTop
        }
        if (delta == 0) return false
        val dx = if (horizontal) delta else 0
        val dy = if (horizontal) 0 else delta
        // Ease-out: with a held arrow each new glide starts at full speed instead of from a standstill.
        if (immediate) parent.scrollBy(dx, dy) else parent.smoothScrollBy(dx, dy, EASE_OUT, SCROLL_MS)
        return true
    }

    /** Lay out a few items before they are reached, so posters are ready when the cursor gets there. */
    override fun calculateExtraLayoutSpace(state: RecyclerView.State, extraLayoutSpace: IntArray) {
        val size = if (orientation == RecyclerView.HORIZONTAL) width else height
        extraLayoutSpace[0] = 0
        extraLayoutSpace[1] = size / if (orientation == RecyclerView.HORIZONTAL) 3 else 2
    }

    private companion object {
        const val SCROLL_MS = 150
        val EASE_OUT = DecelerateInterpolator(1.4f)
    }
}
