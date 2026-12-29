package com.sarge.localflix.server

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** One list row: a title, a quieter line under it, and something on the right. */
class Row(val view: LinearLayout, val title: TextView, val summary: TextView, val trailing: View?) {
    fun setSummary(t: String) { summary.text = t; summary.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE }
}

/** Small set of building blocks so both screens look the same. Colours come from the same palette as the web page and TV app. */
class Ui(private val ctx: Context) {
    private val density = ctx.resources.displayMetrics.density
    fun dp(v: Int) = (v * density).toInt()
    fun color(id: Int) = ctx.getColor(id)

    fun text(t: String, sp: Float, color: Int, medium: Boolean = false) = TextView(ctx).apply {
        text = t; textSize = sp; setTextColor(color)
        typeface = if (medium) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
        setLineSpacing(0f, 1.15f)
    }

    private fun ripple(content: android.graphics.drawable.Drawable?) =
        RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), content, if (content == null) ColorDrawable(Color.WHITE) else null)

    private fun shape(fill: Int, stroke: Int = 0, radius: Int = 12) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(radius).toFloat(); if (stroke != 0) setStroke(dp(1), stroke)
    }

    /** Filled red button for the one thing to do on a screen. */
    fun primary(t: String, onClick: () -> Unit) = TextView(ctx).apply {
        text = t; textSize = 16f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        minHeight = dp(52); setPadding(dp(28), 0, dp(28), 0)
        background = ripple(shape(color(R.color.accent)))
        isClickable = true; setOnClickListener { onClick() }
    }

    /** Quiet bordered button. */
    fun outline(t: String, danger: Boolean = false, onClick: () -> Unit) = TextView(ctx).apply {
        text = t; textSize = 15f; gravity = Gravity.CENTER
        setTextColor(if (danger) 0xFFFF6B72.toInt() else color(R.color.text))
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        minHeight = dp(48); setPadding(dp(22), 0, dp(22), 0)
        background = ripple(shape(Color.TRANSPARENT, color(R.color.line)))
        isClickable = true; setOnClickListener { onClick() }
    }

    /** A big square button with an icon over a label. */
    fun tile(icon: Int, label: String, onClick: () -> Unit) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        minimumHeight = dp(116); setPadding(dp(12), dp(16), dp(12), dp(16))
        background = ripple(shape(color(R.color.surface2), color(R.color.line), 16))
        isClickable = true; setOnClickListener { onClick() }
        addView(ImageView(ctx).apply {
            setImageResource(icon); imageTintList = ColorStateList.valueOf(color(R.color.accent))
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { bottomMargin = dp(10) }
        })
        addView(text(label, 16f, color(R.color.text), medium = true).apply { gravity = Gravity.CENTER })
    }

    /** Rows grouped in one rounded card. */
    fun card(vararg rows: View) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        clipToOutline = true // the touch ripple follows the rounded corners
        background = shape(color(R.color.surface2), color(R.color.line), 16)
        rows.forEachIndexed { i, r -> if (i > 0) addView(divider()); addView(r) }
    }

    fun icon(res: Int) = ImageView(ctx).apply {
        setImageResource(res); imageTintList = ColorStateList.valueOf(color(R.color.muted)); layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
    }

    fun divider() = View(ctx).apply {
        setBackgroundColor(color(R.color.line))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }

    fun sectionLabel(t: String) = text(t, 13f, color(R.color.muted), medium = true).apply { setPadding(dp(16), dp(24), dp(16), dp(8)) }

    /** A list row. [trailing] is a switch, or null for a plain chevron when [chevron] is set. */
    fun row(title: String, summary: String = "", trailing: View? = null, chevron: Boolean = false, icon: Int = 0, iconColor: Int = 0, onClick: (() -> Unit)? = null): Row {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64); setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        if (icon != 0) box.addView(ImageView(ctx).apply {
            setImageResource(icon); imageTintList = ColorStateList.valueOf(if (iconColor != 0) iconColor else color(R.color.muted))
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(16) }
        })
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val t = text(title, 16f, color(R.color.text))
        val s = text(summary, 14f, color(R.color.muted)).apply { visibility = if (summary.isEmpty()) View.GONE else View.VISIBLE }
        col.addView(t); col.addView(s)
        box.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val end: View? = trailing ?: if (chevron) ImageView(ctx).apply {
            setImageResource(R.drawable.ic_chevron); imageTintList = ColorStateList.valueOf(color(R.color.muted))
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
        } else null
        if (end != null) box.addView(end, (end.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)).apply { leftMargin = dp(12) })
        if (onClick != null) { box.background = ripple(null); box.isClickable = true; box.setOnClickListener { onClick() } }
        return Row(box, t, s, trailing)
    }

    /** Top bar. With [back], a back arrow and the title; otherwise the logo and name, and an optional icon on the right. */
    fun topBar(title: String, back: (() -> Unit)? = null, actionIcon: Int = 0, actionLabel: String = "", action: (() -> Unit)? = null,
               extraIcon: Int = 0, extraLabel: String = "", extra: (() -> Unit)? = null, extraTint: Int = 0): View {
        val bar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(64); setPadding(dp(4), 0, dp(4), 0) }
        fun iconButton(res: Int, label: String, tint: Int = 0, click: () -> Unit) = ImageView(ctx).apply {
            setImageResource(res); imageTintList = ColorStateList.valueOf(if (tint != 0) tint else color(R.color.text)); contentDescription = label
            setPadding(dp(12), dp(12), dp(12), dp(12)); background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, ColorDrawable(Color.WHITE))
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)); isClickable = true; setOnClickListener { click() }
        }
        if (back != null) {
            bar.addView(iconButton(R.drawable.ic_back, "Back", click = back))
            bar.addView(text(title, 20f, color(R.color.text), medium = true).apply { setPadding(dp(4), 0, dp(12), 0); setLineSpacing(0f, 1f); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        } else {
            bar.addView(ImageView(ctx).apply { setImageResource(R.drawable.ic_logo); layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { leftMargin = dp(12); rightMargin = dp(10) } })
            bar.addView(text(title, 20f, color(R.color.text), medium = true).apply { setLineSpacing(0f, 1f) })
            bar.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        }
        if (extraIcon != 0 && extra != null) bar.addView(iconButton(extraIcon, extraLabel, extraTint, extra))
        if (actionIcon != 0 && action != null) bar.addView(iconButton(actionIcon, actionLabel, click = action))
        return bar
    }
}
