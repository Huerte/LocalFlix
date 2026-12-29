package com.sarge.localflix.presentation.dialog

import com.sarge.localflix.presentation.view.useFocusInk
import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sarge.localflix.FocusTrap
import com.sarge.localflix.R
import com.sarge.localflix.data.image.PosterLoader
import com.sarge.localflix.domain.model.MovieDetails
import com.sarge.localflix.domain.model.TvMovie
import com.sarge.localflix.domain.model.WatchProgress
import com.sarge.localflix.presentation.adapter.PosterCardAdapter
import com.sarge.localflix.presentation.viewmodel.TvMainController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Sleek Netflix Title Detail Sheet:
 *   - Blurred cinema backdrop + crisp 2:3 poster
 *   - Concise metadata chips (Year · Duration · Resolution · Format · CC)
 *   - Play / Resume + Start Over + Download CC (OpenSubtitles / SubSource)
 *   - "More Like This" smart suggestions strip
 */
object MovieDetailOverlay {

    fun show(
        activity: Activity,
        scope: CoroutineScope,
        controller: TvMainController,
        initialMovie: TvMovie,
        onStartPlayback: (TvMovie, Double?, MovieDetails?) -> Unit,
        onToast: (String) -> Unit,
        onDismissed: (() -> Unit)? = null,
    ): Dialog? {
        if (activity.isFinishing || activity.isDestroyed) return null

        var detailJob: Job? = null
        var loadedDetails: MovieDetails? = null
        val state = controller.state.value
        val serverUrl = state.serverUrl
        val prog: WatchProgress? = state.progressMap[initialMovie.id]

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

        // A full-screen title page, like Netflix on TV.
        val card = FrameLayout(activity).apply {
            setBackgroundColor(ContextCompat.getColor(activity, R.color.bg))
        }

        val backdrop = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        card.addView(backdrop, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        card.addView(View(activity).apply { setBackgroundResource(R.drawable.bg_hero_vignette) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val outerCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(40), dp(48), dp(20))
        }

        val topSplit = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }

        val posterBox = FrameLayout(activity).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(ContextCompat.getColor(activity, R.color.surface2))
            }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        val posterImg = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        posterBox.addView(posterImg, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topSplit.addView(posterBox, LinearLayout.LayoutParams(dp(152), dp(228)).apply { marginEnd = dp(24) })

        val infoCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        val titleView = TextView(activity).apply {
            text = initialMovie.title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        infoCol.addView(titleView)

        val metaView = TextView(activity).apply {
            setTextColor(ContextCompat.getColor(activity, R.color.muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        fun renderMeta(details: MovieDetails?) {
            val durSec = details?.durationSeconds?.takeIf { it > 0 } ?: initialMovie.durationSeconds
            val subCount = details?.subtitles?.size ?: initialMovie.subtitleCount
            metaView.text = listOfNotNull(
                initialMovie.year?.toString(),
                if (durSec > 0) formatDuration(durSec) else null,
                details?.videoHeight?.takeIf { it > 0 }?.let { "${it}p" },
                initialMovie.ext.ifBlank { null },
                if (subCount > 0) "CC ($subCount)" else null,
                initialMovie.allGenres.take(3).joinToString(" / ").ifBlank { null },
            ).joinToString("  ·  ")
        }
        renderMeta(null)
        infoCol.addView(metaView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        val overviewView = TextView(activity).apply {
            setTextColor(ContextCompat.getColor(activity, R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setLineSpacing(dp(3).toFloat(), 1f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        infoCol.addView(overviewView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })

        val actionRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val isResumable = prog?.isResumable == true
        val playLabel = if (isResumable) "Resume ${formatClock(prog!!.positionSeconds)}" else "Play"

        val playBtn = Button(activity).apply {
            text = playLabel
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_netflix_play)
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_play, 0, 0, 0)
            useFocusInk()
            compoundDrawablePadding = dp(8)
            setPadding(dp(20), 0, dp(24), 0)
            setOnClickListener {
                val startAt = if (isResumable) prog?.positionSeconds else 0.0
                d.dismiss()
                onStartPlayback(initialMovie, startAt, loadedDetails)
            }
        }
        actionRow.addView(playBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)).apply {
            marginEnd = dp(10)
        })

        fun glassBtn(label: String, iconRes: Int, onClick: (Button) -> Unit): Button =
            Button(activity).apply {
                text = label
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(typeface, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_netflix_glass)
                setCompoundDrawablesRelativeWithIntrinsicBounds(iconRes, 0, 0, 0)
                compoundDrawablePadding = dp(8)
                setPadding(dp(16), 0, dp(18), 0)
                useFocusInk()
                setOnClickListener { onClick(this) }
            }

        if (isResumable) {
            val restartBtn = glassBtn("Start Over", R.drawable.ic_restart) {
                d.dismiss()
                onStartPlayback(initialMovie, 0.0, loadedDetails)
            }
            actionRow.addView(restartBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)).apply {
                marginEnd = dp(10)
            })
        }

        val ccBtn = glassBtn("Get CC", R.drawable.ic_cc) { selfBtn ->
            OnlineSubtitleOverlay.show(
                activity = activity,
                scope = scope,
                repository = controller.onlineSubtitleRepo,
                serverBaseUrl = serverUrl,
                movieId = initialMovie.id,
                initialQuery = initialMovie.title,
                movieYear = initialMovie.year,
                onSubtitleInstalled = { res ->
                    onToast("Added CC: ${res.displayLabel}")
                    detailJob?.cancel()
                    detailJob = scope.launch {
                        loadedDetails = runCatching {
                            controller.libraryRepo.fetchMovieDetails(serverUrl, initialMovie, true)
                        }.getOrNull()
                        renderMeta(loadedDetails)
                        controller.refreshLibrary(silent = true)
                    }
                },
                onDismissed = { selfBtn.requestFocus() },
            )
        }
        actionRow.addView(ccBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)))

        infoCol.addView(actionRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(18) })

        topSplit.addView(infoCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        outerCol.addView(topSplit)

        // "More Like This" smart recommendations strip
        val related = controller.moreLikeThis(initialMovie)
        if (related.isNotEmpty()) {
            val relTitle = TextView(activity).apply {
                text = "More Like This"
                setTextColor(ContextCompat.getColor(activity, R.color.text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTypeface(typeface, Typeface.BOLD)
            }
            outerCol.addView(relTitle, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18); bottomMargin = dp(4) })

            val relRv = RecyclerView(activity).apply {
                layoutManager = LinearLayoutManager(activity, LinearLayoutManager.HORIZONTAL, false)
                itemAnimator = null
                overScrollMode = View.OVER_SCROLL_NEVER
                clipChildren = false
                clipToPadding = false
            }
            val relAdapter = PosterCardAdapter(
                scope = scope,
                cardWidthDp = 108,
                cardHeightDp = 162,
                cardMarginDp = 6,
                onMovieClicked = { picked ->
                    d.dismiss()
                    show(activity, scope, controller, picked, onStartPlayback, onToast, onDismissed)
                },
            )
            relRv.adapter = relAdapter
            relAdapter.submit(related, serverUrl, state.progressMap)
            outerCol.addView(relRv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(178)))
        }

        card.addView(outerCol, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val posterUrl = if (initialMovie.posterReady && serverUrl.isNotEmpty()) initialMovie.posterUrl(serverUrl, 420) else null
        PosterLoader.bindBackdrop(scope, backdrop, posterUrl)
        PosterLoader.bindPoster(scope, posterImg, posterUrl, 360, 540, pending = initialMovie.posterPending)

        detailJob = scope.launch {
            val det = runCatching {
                controller.libraryRepo.fetchMovieDetails(serverUrl, initialMovie, state.serverInfo?.ffmpegAvailable == true)
            }.getOrNull() ?: return@launch
            if (!d.isShowing || activity.isFinishing || activity.isDestroyed) return@launch
            loadedDetails = det
            renderMeta(det)
            if (det.overview.isNotBlank()) {
                overviewView.text = det.overview
                overviewView.visibility = View.VISIBLE
            }
        }

        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(card)
        d.setOnDismissListener {
            detailJob?.cancel()
            if (!activity.isFinishing && !activity.isDestroyed) {
                onDismissed?.invoke()
            }
        }
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
        }
        d.show()
        d.window?.apply {
            decorView.setPadding(0, 0, 0, 0)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        playBtn.requestFocus()
        return d
    }

    private fun formatDuration(seconds: Double): String {
        val mins = (seconds / 60.0).toInt()
        if (mins <= 0) return ""
        val h = mins / 60
        val m = mins % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    private fun formatClock(seconds: Double): String {
        val s = seconds.toLong().coerceAtLeast(0L)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
        else String.format(Locale.US, "%d:%02d", m, sec)
    }
}

