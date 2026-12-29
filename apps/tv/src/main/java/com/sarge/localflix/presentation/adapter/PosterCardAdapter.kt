package com.sarge.localflix.presentation.adapter

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.sarge.localflix.R
import com.sarge.localflix.data.image.PosterLoader
import com.sarge.localflix.domain.model.TvMovie
import com.sarge.localflix.domain.model.WatchProgress
import kotlinx.coroutines.CoroutineScope

/**
 * 2:3 poster cards. At rest: artwork and a slim watch-progress bar. Focused: a small grow and a white frame.
 * Kept deliberately light (no shadows, no overlays at rest) so old TV boxes scroll smoothly.
 */
class PosterCardAdapter(
    private val scope: CoroutineScope,
    private val cardWidthDp: Int = 132,
    private val cardHeightDp: Int = 198,
    private val cardMarginDp: Int = 7,
    private val showCaption: Boolean = true,
    private val onMovieClicked: (TvMovie) -> Unit,
    private val onPlayKey: ((TvMovie) -> Unit)? = null,
    private val onMovieFocused: ((TvMovie, Int) -> Unit)? = null,
    private val onBoundaryKey: ((directionKeyCode: Int, position: Int, itemCount: Int) -> Boolean)? = null,
) : RecyclerView.Adapter<PosterCardAdapter.CardHolder>() {

    private var items: List<TvMovie> = emptyList()
    private var serverUrl: String = ""
    private var progressMap: Map<String, WatchProgress> = emptyMap()

    init {
        setHasStableIds(true)
    }

    fun submit(
        newItems: List<TvMovie>,
        newServerUrl: String,
        newProgress: Map<String, WatchProgress>,
        reset: Boolean = false,
    ) {
        val oldItems = items
        val oldProgress = progressMap
        val urlChanged = serverUrl != newServerUrl
        serverUrl = newServerUrl
        progressMap = newProgress
        items = newItems

        if (reset || urlChanged || oldItems.isEmpty() || newItems.isEmpty()) {
            notifyDataSetChanged()
            return
        }
        DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(o: Int, n: Int): Boolean = oldItems[o].id == newItems[n].id
            override fun areContentsTheSame(o: Int, n: Int): Boolean =
                oldItems[o] == newItems[n] && oldProgress[oldItems[o].id] == newProgress[newItems[n].id]
        }).dispatchUpdatesTo(this)
    }

    override fun getItemId(position: Int): Long = items[position].id.hashCode().toLong()

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardHolder {
        val ctx = parent.context
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val match = ViewGroup.LayoutParams.MATCH_PARENT

        val root = FrameLayout(ctx).apply {
            isFocusable = true
            isClickable = true
            clipToOutline = true
            layoutParams = RecyclerView.LayoutParams(dp(cardWidthDp), dp(cardHeightDp)).apply {
                setMargins(dp(cardMarginDp), dp(cardMarginDp), dp(cardMarginDp), dp(cardMarginDp))
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat()
                setColor(ContextCompat.getColor(ctx, R.color.surface2))
            }
        }

        // Shown only while there is no artwork.
        val fallbackTitle = TextView(ctx).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(12), dp(10), dp(12))
            setTextColor(ContextCompat.getColor(ctx, R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 5
            ellipsize = TextUtils.TruncateAt.END
        }
        root.addView(fallbackTitle, FrameLayout.LayoutParams(match, match))

        val posterImage = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(posterImage, FrameLayout.LayoutParams(match, match))

        val caption = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), dp(20), dp(8), dp(14))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.TRANSPARENT, 0xF20B0D10.toInt())
            )
            visibility = View.GONE
        }
        root.addView(caption, FrameLayout.LayoutParams(match, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        // Inset inside the card so it reads as part of the artwork, not as an underline.
        val progressBar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressDrawable = ContextCompat.getDrawable(ctx, R.drawable.progress_seek)?.constantState?.newDrawable()?.mutate()
            visibility = View.GONE
        }
        root.addView(progressBar, FrameLayout.LayoutParams(match, dp(3), Gravity.BOTTOM).apply {
            setMargins(dp(10), 0, dp(10), dp(8))
        })

        val frame = View(ctx).apply {
            setBackgroundResource(R.drawable.bg_card_frame)
            isDuplicateParentStateEnabled = true
        }
        root.addView(frame, FrameLayout.LayoutParams(match, match))

        val holder = CardHolder(root, posterImage, fallbackTitle, caption, progressBar)

        root.setOnFocusChangeListener { v, hasFocus ->
            val scale = if (hasFocus) FOCUS_SCALE else 1f
            v.animate().scaleX(scale).scaleY(scale).setDuration(140).start()
            v.translationZ = if (hasFocus) 1f else 0f
            holder.caption.visibility = if (hasFocus && showCaption) View.VISIBLE else View.GONE
            val pos = holder.bindingAdapterPosition
            if (hasFocus && pos != RecyclerView.NO_POSITION && pos < items.size) {
                onMovieFocused?.invoke(items[pos], pos)
            }
        }
        root.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION && pos < items.size) onMovieClicked(items[pos])
        }
        root.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val pos = holder.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION || pos >= items.size) return@setOnKeyListener false
            val play = onPlayKey
            if (play != null && (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) {
                if (event.repeatCount == 0) play(items[pos])
                return@setOnKeyListener true
            }
            onBoundaryKey?.invoke(keyCode, pos, items.size) == true
        }
        return holder
    }

    override fun onBindViewHolder(holder: CardHolder, position: Int) {
        val movie = items[position]
        holder.fallbackTitle.text = movie.title
        holder.fallbackTitle.visibility = View.GONE
        holder.caption.text = movie.title

        val focused = holder.itemView.isFocused
        holder.caption.visibility = if (focused && showCaption) View.VISIBLE else View.GONE
        holder.itemView.scaleX = if (focused) FOCUS_SCALE else 1f
        holder.itemView.scaleY = if (focused) FOCUS_SCALE else 1f
        holder.itemView.contentDescription = movie.title

        val frac = progressMap[movie.id]?.progressFraction ?: 0f
        if (frac > 0.02f) {
            holder.progressBar.visibility = View.VISIBLE
            holder.progressBar.progress = (frac * 1000).toInt().coerceIn(40, 1000)
        } else {
            holder.progressBar.visibility = View.GONE
        }

        // Decode at the size shown, not larger: this is what keeps low-memory TVs smooth.
        val density = holder.itemView.resources.displayMetrics.density
        val url = if (movie.posterReady && serverUrl.isNotEmpty()) movie.posterUrl(serverUrl, 360) else null
        PosterLoader.bindPoster(
            scope = scope,
            imageView = holder.posterImage,
            url = url,
            targetWidthPx = (cardWidthDp * density).toInt(),
            targetHeightPx = (cardHeightDp * density).toInt(),
            pending = movie.posterPending,
        ) { loaded ->
            if (!loaded && movie.posterPending && url == null) return@bindPoster
            holder.fallbackTitle.visibility = if (loaded) View.GONE else View.VISIBLE
        }
    }

    class CardHolder(
        root: FrameLayout,
        val posterImage: ImageView,
        val fallbackTitle: TextView,
        val caption: TextView,
        val progressBar: ProgressBar,
    ) : RecyclerView.ViewHolder(root) {
        override fun toString(): String = "Card(${itemView.contentDescription})"
    }

    private companion object {
        const val FOCUS_SCALE = 1.08f
    }
}
