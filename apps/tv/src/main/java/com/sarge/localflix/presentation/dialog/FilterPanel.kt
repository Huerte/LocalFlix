package com.sarge.localflix.presentation.dialog

import com.sarge.localflix.presentation.view.useFocusInk
import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.sarge.localflix.FocusTrap
import com.sarge.localflix.R
import com.sarge.localflix.domain.model.BrowseFilter
import com.sarge.localflix.domain.model.EraBucket
import com.sarge.localflix.domain.model.SortDirection
import com.sarge.localflix.domain.model.SortField
import com.sarge.localflix.domain.model.WatchStatusFilter

/** Side panel holding every Library sort and filter choice. Changes apply while it is open. */
object FilterPanel {

    fun show(
        activity: Activity,
        genres: List<Pair<String, Int>>,
        eras: List<Pair<EraBucket, Int>>,
        formats: List<Pair<String, Int>>,
        current: () -> BrowseFilter,
        update: ((BrowseFilter) -> BrowseFilter) -> Unit,
        onDismissed: () -> Unit,
    ): Dialog? {
        if (activity.isFinishing || activity.isDestroyed) return null

        val d = object : Dialog(activity) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                    if (event.action == KeyEvent.ACTION_UP) dismiss()
                    return true
                }
                val content = window?.decorView?.findViewById<View>(android.R.id.content)
                if (content != null && FocusTrap.blocks(event, currentFocus, content)) return true
                return super.dispatchKeyEvent(event)
            }
        }

        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val muted = ContextCompat.getColor(activity, R.color.muted)

        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }
        val refreshers = ArrayList<() -> Unit>()

        fun heading(text: String) {
            list.addView(TextView(activity).apply {
                this.text = text
                setTextColor(muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(14), dp(16), dp(14), dp(6))
            })
        }

        fun row(label: () -> String, checked: () -> Boolean, onClick: () -> Unit): Button {
            val btn = Button(activity).apply {
                isAllCaps = false
                stateListAnimator = null
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                useFocusInk(tintIcon = false)
                setBackgroundResource(R.drawable.bg_menu_item)
                compoundDrawablePadding = dp(12)
                setPadding(dp(14), 0, dp(14), 0)
                setOnClickListener {
                    onClick()
                    refreshers.forEach { it() }
                }
            }
            refreshers.add {
                btn.text = label()
                btn.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    if (checked()) R.drawable.ic_check_red else R.drawable.ic_check_blank, 0, 0, 0,
                )
            }
            list.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))
            return btn
        }

        fun <T> Set<T>.toggle(v: T): Set<T> = if (v in this) this - v else this + v

        heading("SORT")
        var first: Button? = null
        for (field in SortField.values()) {
            val btn = row(
                label = {
                    val f = current()
                    if (f.sortField != field) field.label
                    else field.label + if (f.sortDirection == SortDirection.ASC) "  ↑" else "  ↓"
                },
                checked = { current().sortField == field },
                // Picking the chosen sort again reverses it.
                onClick = {
                    update { f ->
                        val direction = when {
                            f.sortField != field -> if (field == SortField.TITLE) SortDirection.ASC else SortDirection.DESC
                            f.sortDirection == SortDirection.ASC -> SortDirection.DESC
                            else -> SortDirection.ASC
                        }
                        f.copy(sortField = field, sortDirection = direction)
                    }
                },
            )
            if (first == null) first = btn
        }

        heading("SHOW")
        for (status in WatchStatusFilter.values()) {
            row({ status.label }, { current().watchStatus == status }) { update { it.copy(watchStatus = status) } }
        }
        row({ "With subtitles" }, { current().subtitlesOnly }) { update { it.copy(subtitlesOnly = !it.subtitlesOnly) } }

        if (genres.isNotEmpty()) heading("GENRE")
        for ((genre, count) in genres) {
            row({ "$genre  ($count)" }, { genre in current().selectedGenres }) {
                update { it.copy(selectedGenres = it.selectedGenres.toggle(genre)) }
            }
        }
        if (eras.isNotEmpty()) heading("YEAR")
        for ((era, count) in eras) {
            row({ "${era.label}  ($count)" }, { era in current().selectedEras }) {
                update { it.copy(selectedEras = it.selectedEras.toggle(era)) }
            }
        }
        if (formats.isNotEmpty()) heading("FORMAT")
        for ((format, count) in formats) {
            row({ "$format  ($count)" }, { format in current().selectedFormats }) {
                update { it.copy(selectedFormats = it.selectedFormats.toggle(format)) }
            }
        }

        heading("")
        row({ "Clear filters" }, { false }) {
            update { BrowseFilter(sortField = it.sortField, sortDirection = it.sortDirection) }
        }
        refreshers.forEach { it() }

        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundColor(ContextCompat.getColor(activity, R.color.panel_solid))
            addView(list)
        }
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(scroll, ViewGroup.LayoutParams(dp(320), ViewGroup.LayoutParams.MATCH_PARENT))
        d.setOnDismissListener {
            if (!activity.isFinishing && !activity.isDestroyed) onDismissed()
        }
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.END)
            setLayout(dp(320), ViewGroup.LayoutParams.MATCH_PARENT)
        }
        d.show()
        first?.requestFocus()
        return d
    }
}
