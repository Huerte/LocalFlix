package com.sarge.localflix.presentation.view

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import com.sarge.localflix.R
import com.sarge.localflix.databinding.ActivityMainBinding
import com.sarge.localflix.presentation.dialog.TvInputOverlay

/**
 * Builds and manages the Netflix-style 6x6 split-screen D-pad keyboard on the Search tab,
 * with strict horizontal and vertical focus transitions to Top Bar and Live Poster Grid.
 */
class SearchKeyboardBinder(
    private val activity: Activity,
    private val b: ActivityMainBinding,
    private val onQueryChanged: (query: String, commitRecent: Boolean) -> Unit,
    private val onClearRecents: () -> Unit,
    private val onMoveUpToTopBar: () -> Boolean,
    private val onMoveRightToResults: () -> Boolean,
) {
    private val gridButtons = ArrayList<Button>(36)
    private var currentQuery: String = ""
    private var shownRecents: List<String> = emptyList()

    fun setup() {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val darkInk = ContextCompat.getColor(activity, R.color.bg)

        // Query box: opens system/voice TV keyboard dialog when pressed with OK
        b.searchQueryBox.setOnFocusChangeListener { _, has ->
            b.searchQueryBox.setTextColor(
                when {
                    has -> Color.WHITE
                    currentQuery.isEmpty() -> ContextCompat.getColor(activity, R.color.muted)
                    else -> Color.WHITE
                }
            )
        }
        b.searchQueryBox.setOnClickListener {
            TvInputOverlay.show(
                activity = activity,
                title = "Search",
                initialValue = currentQuery,
                hint = "Title, genre, or year",
                kind = "search",
                confirmLabel = "Search",
            ) { typed, submitted ->
                b.searchQueryBox.requestFocus()
                if (typed != null) {
                    onQueryChanged(typed, submitted)
                }
            }
        }
        b.searchQueryBox.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> onMoveUpToTopBar()
                KeyEvent.KEYCODE_DPAD_LEFT -> true
                KeyEvent.KEYCODE_DPAD_RIGHT -> onMoveRightToResults()
                KeyEvent.KEYCODE_DPAD_DOWN -> { b.keySpace.requestFocus(); true }
                else -> false
            }
        }

        val actionBtns = listOf(b.keySpace, b.keyBack, b.keyClear)
        actionBtns.forEachIndexed { idx, btn ->
            btn.setOnFocusChangeListener { _, has ->
                btn.setTextColor(if (has) darkInk else Color.WHITE)
            }
            btn.setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> { b.searchQueryBox.requestFocus(); true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        val col = (idx * 2).coerceAtMost(5)
                        gridButtons.getOrNull(col)?.requestFocus()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> if (idx == 0) true else { actionBtns[idx - 1].requestFocus(); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (idx == actionBtns.lastIndex) onMoveRightToResults()
                        else { actionBtns[idx + 1].requestFocus(); true }
                    }
                    else -> false
                }
            }
        }

        b.keySpace.setOnClickListener { onQueryChanged("$currentQuery ", false) }
        b.keyBack.setOnClickListener {
            if (currentQuery.isNotEmpty()) onQueryChanged(currentQuery.dropLast(1), false)
        }
        b.keyClear.setOnClickListener {
            if (currentQuery.isNotEmpty()) onQueryChanged("", false)
        }

        val chars = "abcdefghijklmnopqrstuvwxyz1234567890"
        b.keyGrid.removeAllViews()
        gridButtons.clear()

        for (row in 0 until 6) {
            val rowLayout = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (col in 0 until 6) {
                val index = row * 6 + col
                val ch = chars[index].toString()
                val keyBtn = Button(activity).apply {
                    text = ch
                    isAllCaps = false
                    gravity = Gravity.CENTER
                    minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                    setPadding(0, 0, 0, 0)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    setBackgroundResource(R.drawable.bg_key_btn)
                    stateListAnimator = null
                    setOnFocusChangeListener { _, has ->
                        setTextColor(if (has) darkInk else Color.WHITE)
                    }
                    setOnClickListener {
                        onQueryChanged(currentQuery + ch, false)
                    }
                    setOnKeyListener { _, keyCode, event ->
                        if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                        when (keyCode) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                if (col == 0) true else { gridButtons[index - 1].requestFocus(); true }
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (col == 5) onMoveRightToResults()
                                else { gridButtons[index + 1].requestFocus(); true }
                            }
                            KeyEvent.KEYCODE_DPAD_UP -> {
                                if (row == 0) {
                                    actionBtns[(col / 2).coerceIn(0, 2)].requestFocus()
                                    true
                                } else {
                                    gridButtons[index - 6].requestFocus()
                                    true
                                }
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                if (row < 5) {
                                    gridButtons[index + 6].requestFocus()
                                    true
                                } else if (b.recentBox.visibility == View.VISIBLE && b.recentBox.childCount > 0) {
                                    b.recentBox.getChildAt(0)?.requestFocus()
                                    true
                                } else {
                                    true
                                }
                            }
                            else -> false
                        }
                    }
                }
                gridButtons.add(keyBtn)
                rowLayout.addView(keyBtn, LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                    if (col < 5) marginEnd = dp(5)
                })
            }
            b.keyGrid.addView(rowLayout, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(5) })
        }
    }

    fun renderState(query: String, recents: List<String>) {
        currentQuery = query
        if (query.isEmpty()) {
            b.searchQueryBox.text = "Search"
            if (!b.searchQueryBox.isFocused) {
                b.searchQueryBox.setTextColor(ContextCompat.getColor(activity, R.color.muted))
            }
        } else {
            b.searchQueryBox.text = query
            b.searchQueryBox.setTextColor(Color.WHITE)
        }

        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val darkInk = ContextCompat.getColor(activity, R.color.bg)

        // Two fit under the keyboard. Rebuild only when they change, or a focused chip would vanish.
        val shown = recents.take(2)
        if (shown == shownRecents) return
        shownRecents = shown
        val hadFocus = b.recentBox.hasFocus()

        b.recentBox.removeAllViews()
        if (shown.isEmpty()) {
            b.recentBox.visibility = View.GONE
            if (hadFocus) focusDefaultKey()
            return
        }
        b.recentBox.visibility = View.VISIBLE
        shown.forEachIndexed { idx, term ->
            val chip = Button(activity).apply {
                text = term
                isAllCaps = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(Color.WHITE)
                setBackgroundResource(R.drawable.bg_filter_chip)
                stateListAnimator = null
                setOnFocusChangeListener { _, has ->
                    setTextColor(if (has) darkInk else Color.WHITE)
                }
                setOnClickListener { onQueryChanged(term, true) }
                setOnKeyListener { _, keyCode, event ->
                    if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> true
                        KeyEvent.KEYCODE_DPAD_RIGHT -> onMoveRightToResults()
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (idx == 0) gridButtons.getOrNull(30)?.requestFocus()
                            else b.recentBox.getChildAt(idx - 1)?.requestFocus()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (idx + 1 < b.recentBox.childCount) b.recentBox.getChildAt(idx + 1)?.requestFocus()
                            true
                        }
                        else -> false
                    }
                }
            }
            b.recentBox.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(34)
            ).apply { bottomMargin = dp(4) })
        }
        if (hadFocus) b.recentBox.getChildAt(0)?.requestFocus()
    }

    fun focusDefaultKey(): Boolean =
        gridButtons.firstOrNull()?.requestFocus() == true || b.searchQueryBox.requestFocus()

    fun focusRightEdgeKey(): Boolean =
        gridButtons.getOrNull(5)?.requestFocus() == true || focusDefaultKey()
}

