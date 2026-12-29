package com.sarge.localflix.presentation.dialog

import com.sarge.localflix.presentation.view.useFocusInk
import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.sarge.localflix.FocusTrap
import com.sarge.localflix.R
import com.sarge.localflix.domain.model.InstalledSubtitleResult
import com.sarge.localflix.domain.model.RemoteSubtitleHit
import com.sarge.localflix.domain.repository.OnlineSubtitleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Online CC finder & downloader powered by OpenSubtitles + SubSource.
 * Shared across Movie Details and the active Video Player.
 */
object OnlineSubtitleOverlay {

    private val LANGUAGES = listOf(
        "en" to "EN",
        "all" to "ALL",
        "es" to "ES",
        "fr" to "FR",
        "ja" to "JA",
        "ko" to "KO",
        "tl" to "TL",
        "pt" to "PT",
        "de" to "DE",
        "zh" to "ZH",
    )

    fun show(
        activity: Activity,
        scope: CoroutineScope,
        repository: OnlineSubtitleRepository,
        serverBaseUrl: String,
        movieId: String,
        initialQuery: String,
        movieYear: Int?,
        onSubtitleInstalled: (InstalledSubtitleResult) -> Unit,
        onDismissed: (() -> Unit)? = null,
    ): Dialog? {
        if (activity.isFinishing || activity.isDestroyed) return null

        var searchJob: Job? = null
        var downloadJob: Job? = null
        var currentQuery = initialQuery
        var currentLang = "en"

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

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_panel)
            setPadding(dp(24), dp(20), dp(24), dp(20))
        }

        val topRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = TextView(activity).apply {
            text = "Online Subtitles"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(typeface, Typeface.BOLD)
        }
        topRow.addView(heading, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        lateinit var runSearch: () -> Unit

        val queryBtn = Button(activity).apply {
            text = currentQuery
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_filter_chip)
            setTextColor(Color.WHITE)
            setPadding(dp(16), 0, dp(16), 0)
            setOnFocusChangeListener { _, has ->
                setTextColor(if (has) ContextCompat.getColor(activity, R.color.bg) else Color.WHITE)
            }
            setOnClickListener {
                TvInputOverlay.show(
                    activity = activity,
                    title = "Search Subtitles",
                    initialValue = currentQuery,
                    hint = "Movie title",
                    kind = "search",
                    confirmLabel = "Search",
                ) { typed, submitted ->
                    requestFocus()
                    if (submitted && !typed.isNullOrBlank()) {
                        currentQuery = typed
                        text = currentQuery
                        runSearch()
                    }
                }
            }
        }
        val closeBtn = Button(activity).apply {
            text = "Close"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_netflix_glass)
            setTextColor(Color.WHITE)
            setPadding(dp(16), 0, dp(16), 0)
            setOnFocusChangeListener { _, has ->
                setTextColor(if (has) ContextCompat.getColor(activity, R.color.bg) else Color.WHITE)
            }
            setOnClickListener { d.dismiss() }
        }
        topRow.addView(queryBtn, LinearLayout.LayoutParams(dp(260), dp(40)).apply { marginEnd = dp(8) })
        topRow.addView(closeBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))
        root.addView(topRow, LinearLayout.LayoutParams(dp(660), ViewGroup.LayoutParams.WRAP_CONTENT))

        // Language chips strip
        val langScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
        }
        val langRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, dp(12))
        }
        val langButtons = ArrayList<Pair<String, Button>>()
        fun updateLangChips() {
            for ((code, btn) in langButtons) {
                btn.isSelected = code == currentLang
                if (!btn.isFocused) btn.setTextColor(Color.WHITE)
            }
        }
        for ((code, label) in LANGUAGES) {
            val chip = Button(activity).apply {
                text = label
                isAllCaps = false
                minWidth = 0; minimumWidth = dp(56)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(typeface, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_filter_chip)
                setTextColor(Color.WHITE)
                setPadding(dp(14), 0, dp(14), 0)
                setOnFocusChangeListener { _, has ->
                    setTextColor(if (has) ContextCompat.getColor(activity, R.color.bg) else Color.WHITE)
                }
                setOnClickListener {
                    if (currentLang != code) {
                        currentLang = code
                        updateLangChips()
                        runSearch()
                    }
                }
            }
            langButtons.add(code to chip)
            langRow.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply {
                marginEnd = dp(8)
            })
        }
        updateLangChips()
        langScroll.addView(langRow)
        root.addView(langScroll, LinearLayout.LayoutParams(dp(660), ViewGroup.LayoutParams.WRAP_CONTENT))

        val statusRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val spinner = ProgressBar(activity).apply { isIndeterminate = true }
        val statusText = TextView(activity).apply {
            setTextColor(ContextCompat.getColor(activity, R.color.muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(12), 0, 0, 0)
        }
        statusRow.addView(spinner, LinearLayout.LayoutParams(dp(24), dp(24)))
        statusRow.addView(statusText)
        root.addView(statusRow)

        val resultsScroll = ScrollView(activity).apply { isVerticalScrollBarEnabled = false }
        val resultsList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        resultsScroll.addView(resultsList)
        root.addView(resultsScroll, LinearLayout.LayoutParams(dp(660), dp(320)))

        fun pickHit(hit: RemoteSubtitleHit) {
            if (downloadJob?.isActive == true) return
            statusRow.visibility = View.VISIBLE
            spinner.visibility = View.VISIBLE
            statusText.text = "Downloading ${hit.languageLabel} CC..."
            downloadJob = scope.launch {
                try {
                    val installed = repository.downloadAndAttachSubtitle(serverBaseUrl, movieId, hit)
                    if (!d.isShowing || activity.isFinishing || activity.isDestroyed) return@launch
                    d.dismiss()
                    onSubtitleInstalled(installed)
                } catch (e: Exception) {
                    if (!d.isShowing || activity.isFinishing || activity.isDestroyed) return@launch
                    spinner.visibility = View.GONE
                    statusText.text = "Download failed. Try another release."
                }
            }
        }

        runSearch = {
            searchJob?.cancel()
            resultsList.removeAllViews()
            statusRow.visibility = View.VISIBLE
            spinner.visibility = View.VISIBLE
            statusText.text = "Searching OpenSubtitles & SubSource..."
            searchJob = scope.launch {
                val hits = runCatching {
                    repository.searchOnlineSubtitles(currentQuery, movieYear, currentLang)
                }.getOrElse { emptyList() }
                if (!d.isShowing || activity.isFinishing || activity.isDestroyed) return@launch
                if (hits.isEmpty()) {
                    spinner.visibility = View.GONE
                    statusText.text = "No subtitles found for \"$currentQuery\""
                    return@launch
                }
                statusRow.visibility = View.GONE
                for (hit in hits) {
                    val tags = buildList {
                        add(hit.languageLabel)
                        add(hit.provider.label)
                        if (hit.hearingImpaired) add("HI")
                        if (hit.downloadCount > 0) add("${hit.downloadCount} dl")
                    }.joinToString(" · ")

                    val rowBtn = Button(activity).apply {
                        text = "${hit.releaseName}\n$tags"
                        isAllCaps = false
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        useFocusInk()
                        setBackgroundResource(R.drawable.bg_menu_item)
                        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_download, 0, 0, 0)
                        compoundDrawablePadding = dp(12)
                        setPadding(dp(14), dp(8), dp(14), dp(8))
                        setOnClickListener { pickHit(hit) }
                    }
                    resultsList.addView(rowBtn, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(58)
                    ).apply { bottomMargin = dp(4) })
                }
                if (d.currentFocus == null) {
                    resultsList.getChildAt(0)?.requestFocus()
                }
            }
        }

        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.setOnDismissListener {
            searchJob?.cancel()
            downloadJob?.cancel()
            if (!activity.isFinishing && !activity.isDestroyed) {
                onDismissed?.invoke()
            }
        }
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
        }
        d.show()
        langButtons.firstOrNull()?.second?.requestFocus()
        runSearch()
        return d
    }
}

