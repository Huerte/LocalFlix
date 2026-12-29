package com.sarge.localflix.presentation.adapter

import android.graphics.Typeface
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sarge.localflix.R
import com.sarge.localflix.domain.model.HomeRow
import com.sarge.localflix.domain.model.SuggestedMovie
import com.sarge.localflix.domain.model.TvMovie
import com.sarge.localflix.domain.model.WatchProgress
import com.sarge.localflix.presentation.view.PinnedLayoutManager
import kotlinx.coroutines.CoroutineScope

/** The Home rows. The billboard above them follows whichever poster has the focus. */
class HomeRowsAdapter(
    private val scope: CoroutineScope,
    private val onPlayMovie: (TvMovie) -> Unit,
    private val onShowDetails: (TvMovie) -> Unit,
    private val onMovieFocused: (TvMovie, SuggestedMovie?) -> Unit,
    private val onNavigateToTopBar: () -> Boolean,
    private val onNavigateToRow: (position: Int) -> Boolean,
) : RecyclerView.Adapter<HomeRowsAdapter.RowHolder>() {

    private var rows: List<HomeRow> = emptyList()
    private var serverUrl: String = ""
    private var progressMap: Map<String, WatchProgress> = emptyMap()

    private val sharedPool = RecyclerView.RecycledViewPool().apply { setMaxRecycledViews(0, 24) }
    private val rowFocusedIndex = HashMap<String, Int>()

    /** Row the remote was last on, so lost focus can be put back where the user was. */
    var lastFocusedRowId: String? = null
        private set

    init {
        setHasStableIds(true)
    }

    /** Only rows that really changed are rebound, so background refreshes never move the cursor. */
    fun submit(newRows: List<HomeRow>, newServerUrl: String, newProgress: Map<String, WatchProgress>) {
        val dataChanged = serverUrl != newServerUrl || progressMap != newProgress
        if (!dataChanged && rows == newRows) return
        val old = rows
        rows = newRows
        serverUrl = newServerUrl
        progressMap = newProgress
        DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = old.size
            override fun getNewListSize(): Int = newRows.size
            override fun areItemsTheSame(o: Int, n: Int): Boolean = old[o].id == newRows[n].id
            override fun areContentsTheSame(o: Int, n: Int): Boolean = !dataChanged && old[o] == newRows[n]
        }).dispatchUpdatesTo(this)
    }

    fun positionOfRow(rowId: String?): Int = rows.indexOfFirst { it.id == rowId }.coerceAtLeast(0)

    fun preferredCardIndex(position: Int): Int {
        val row = rows.getOrNull(position) ?: return 0
        return (rowFocusedIndex[row.id] ?: 0).coerceIn(0, (row.movies.size - 1).coerceAtLeast(0))
    }

    override fun getItemCount(): Int = rows.size

    override fun getItemId(position: Int): Long = rows[position].id.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
        val ctx = parent.context
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val header = TextView(ctx).apply {
            setTextColor(ContextCompat.getColor(ctx, R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(typeface, Typeface.BOLD)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(48), dp(2), dp(48), dp(2))
        }
        val rowRv = RecyclerView(ctx).apply {
            layoutManager = PinnedLayoutManager(ctx, RecyclerView.HORIZONTAL)
            setRecycledViewPool(sharedPool)
            setHasFixedSize(true)
            setItemViewCacheSize(4)
            itemAnimator = null
            clipToPadding = false
            clipChildren = false
            overScrollMode = View.OVER_SCROLL_NEVER
            // Room after the last card so it can also glide to the left edge.
            val screen = resources.displayMetrics.widthPixels
            setPadding(dp(43), dp(5), screen - dp(43 + CARD_W + 10), dp(5))
        }
        box.addView(header)
        box.addView(rowRv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(CARD_H + 20)))
        return RowHolder(box, header, rowRv)
    }

    override fun onBindViewHolder(holder: RowHolder, position: Int) {
        val row = rows.getOrNull(position) ?: return
        holder.header.text = row.title
        // A recycled holder may be showing another row now.
        val rowChanged = holder.rowId != row.id
        holder.rowId = row.id
        holder.row = row

        val cards = holder.rowRv.adapter as? PosterCardAdapter ?: PosterCardAdapter(
            scope = scope,
            cardWidthDp = CARD_W,
            cardHeightDp = CARD_H,
            cardMarginDp = 5,
            showCaption = false,
            onMovieClicked = onShowDetails,
            onPlayKey = onPlayMovie,
            onMovieFocused = { movie, index ->
                rowFocusedIndex[holder.rowId] = index
                lastFocusedRowId = holder.rowId
                onMovieFocused(movie, holder.row?.suggestionMeta?.get(movie.id))
            },
            onBoundaryKey = { keyCode, cardPos, count ->
                val at = holder.bindingAdapterPosition
                if (at == RecyclerView.NO_POSITION) return@PosterCardAdapter false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> cardPos == 0
                    KeyEvent.KEYCODE_DPAD_RIGHT -> cardPos >= count - 1
                    KeyEvent.KEYCODE_DPAD_UP -> if (at == 0) onNavigateToTopBar() else onNavigateToRow(at - 1)
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (at >= itemCount - 1) true else onNavigateToRow(at + 1)
                    else -> false
                }
            },
        ).also { holder.rowRv.adapter = it }

        cards.submit(row.movies, serverUrl, progressMap, reset = rowChanged)
        if (rowChanged) {
            (holder.rowRv.layoutManager as LinearLayoutManager)
                .scrollToPositionWithOffset(rowFocusedIndex[row.id] ?: 0, 0)
        }
    }

    class RowHolder(
        root: LinearLayout,
        val header: TextView,
        val rowRv: RecyclerView,
    ) : RecyclerView.ViewHolder(root) {
        var rowId: String = ""
        var row: HomeRow? = null
    }

    private companion object {
        const val CARD_W = 122
        const val CARD_H = 183
    }
}
