package com.sarge.localflix.presentation.view

import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import com.sarge.localflix.R

/** White text (and icon) that turns dark while the remote is on the button, to match its white background. */
fun TextView.useFocusInk(tintIcon: Boolean = true) {
    val ink = ContextCompat.getColorStateList(context, R.color.focus_ink) ?: return
    setTextColor(ink)
    if (tintIcon) TextViewCompat.setCompoundDrawableTintList(this, ink)
}
