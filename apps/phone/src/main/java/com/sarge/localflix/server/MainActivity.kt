package com.sarge.localflix.server

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * The only screen most people ever see. Three states: no folder yet, ready (a round red Play button starts sharing),
 * and sharing (address). Technical options are behind the sliders icon.
 */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var ui: Ui
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var stage: LinearLayout
    private lateinit var moviesRow: Row
    private lateinit var batteryRow: Row
    private var shown = ""

    private val tick = object : Runnable {
        override fun run() { refresh(); handler.postDelayed(this, 1000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTheme(R.style.AppTheme)
        prefs = Prefs(this)
        ui = Ui(this)
        setContentView(build())
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() { super.onResume(); shown = ""; handler.post(tick) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(tick) }

    @Deprecated("Fine for this screen")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (Folders.picked(this, prefs, requestCode, resultCode, data)) shown = ""
    }

    // ------------------------------------------------------------------ layout
    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ui.topBar("LocalFlix", actionIcon = R.drawable.ic_sliders, actionLabel = "Settings", action = {
            startActivity(Intent(this, SettingsActivity::class.java))
        }, extraIcon = R.drawable.ic_coffee, extraLabel = "Support on Ko-fi", extra = { Links.open(this, Links.KOFI) }, extraTint = ui.color(R.color.accent)))
        stage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(ui.dp(24), ui.dp(16), ui.dp(24), ui.dp(24)) }
        val stageScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(stage, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        moviesRow = ui.row("Movies", chevron = true, icon = R.drawable.ic_folder) { Folders.pick(this) }
        batteryRow = ui.row("Keep running with the screen off", chevron = true, icon = R.drawable.ic_battery) { askBattery() }

        if (landscape) {
            // Sideways: the Play button on the left, the two rows in a column on the right, so nothing covers the button.
            val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            body.addView(stageScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            body.addView(View(this).apply { setBackgroundColor(ui.color(R.color.line)) }, LinearLayout.LayoutParams(1, ViewGroup.LayoutParams.MATCH_PARENT))
            val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
            side.addView(moviesRow.view)
            side.addView(ui.divider())
            side.addView(batteryRow.view)
            body.addView(ScrollView(this).apply { isFillViewport = true; addView(side) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.85f))
            root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            root.addView(stageScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            root.addView(ui.divider())
            root.addView(moviesRow.view)
            root.addView(ui.divider())
            root.addView(batteryRow.view)
        }
        return root
    }

    private val landscape get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** The Play button's size: 176 dp, or smaller when the phone is sideways and the screen is short. */
    private fun startButtonSize(): Int {
        if (!landscape) return 176
        val room = resources.configuration.screenHeightDp - 56 - 40 - 56 // top bar, padding, the text under the button
        return room.coerceIn(112, 176)
    }

    // ------------------------------------------------------------------ state
    private fun refresh() {
        val st = ServerService.State
        val folder = Folders.label(prefs)
        val address = ServerService.addresses().firstOrNull()?.let { "http://$it:${st.port}" }
        val state = when {
            folder == null -> "none"
            st.running -> "sharing:$address:${st.error}"
            else -> "ready:${st.error}"
        }
        if (state != shown) { shown = state; renderStage(state.substringBefore(':'), address) }

        moviesRow.setSummary(
            when {
                folder == null -> "No folder chosen"
                !st.running -> folder
                st.movies < 0 -> "$folder  ·  counting..."
                else -> "$folder  ·  ${st.movies} movie${if (st.movies == 1) "" else "s"}" + if (st.withSubs > 0) "  ·  ${st.withSubs} with subtitles" else ""
            }
        )
        countView?.text = when { st.movies < 0 -> "Counting movies..."; st.movies == 0 -> "No movies found"; else -> "${st.movies} movie${if (st.movies == 1) "" else "s"}" }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val ok = pm.isIgnoringBatteryOptimizations(packageName)
        batteryRow.setSummary(if (ok) "Allowed" else "Not allowed yet. Tap to allow.")
    }

    private fun renderStage(kind: String, address: String?) {
        stage.removeAllViews()
        val st = ServerService.State
        st.error?.let { stage.addView(ui.text(it, 14f, 0xFFFF8A80.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, ui.dp(16)) }) }
        when (kind) {
            "none" -> {
                stage.addView(logo(72))
                stage.addView(ui.text("Where are your movies?", 24f, ui.color(R.color.text), medium = true).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(24), 0, ui.dp(6)) })
                stage.addView(ui.text("Choose the folder that holds them.", 15f, ui.color(R.color.muted)).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, ui.dp(28)) })
                stage.addView(ui.primary("Choose folder") { Folders.pick(this) })
            }
            "ready" -> {
                stage.addView(startButton(startButtonSize()))
                stage.addView(ui.text("Tap to start sharing", 18f, ui.color(R.color.text), medium = true).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(22), 0, 0) })
            }
            else -> {
                val full = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                val status = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                status.addView(View(this).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ui.color(R.color.ok)) }
                    layoutParams = LinearLayout.LayoutParams(ui.dp(10), ui.dp(10)).apply { rightMargin = ui.dp(10) }
                })
                status.addView(ui.text("Sharing", 16f, ui.color(R.color.text), medium = true))
                stage.addView(status)
                countView = ui.text("", 32f, ui.color(R.color.text), medium = true).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(14), 0, ui.dp(6)) }
                stage.addView(countView)
                val hint = if (address == null) "No Wi-Fi found. Connect this phone to Wi-Fi, or turn on its hotspot." else "Open LocalFlix on your TV. It finds this phone by itself."
                stage.addView(ui.text(hint, 15f, ui.color(R.color.muted)).apply { gravity = Gravity.CENTER; setPadding(ui.dp(8), 0, ui.dp(8), ui.dp(24)) })

                val tiles = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                tiles.addView(ui.tile(R.drawable.ic_film, "Library") { startActivity(Intent(this, LibraryActivity::class.java)) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = ui.dp(6) })
                tiles.addView(ui.tile(R.drawable.ic_image, "Posters") { startActivity(Intent(this, PostersActivity::class.java)) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = ui.dp(6) })
                stage.addView(tiles, full.let { LinearLayout.LayoutParams(it).apply { bottomMargin = ui.dp(16) } })

                val rows = ArrayList<View>()
                if (address != null) rows += ui.row("Connect another device", "Phone, tablet or computer", chevron = true, icon = R.drawable.ic_wifi) { showAddress(address) }.view
                else rows += ui.row("Network settings", chevron = true, icon = R.drawable.ic_wifi) { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }.view
                rows += ui.row("Stop sharing", icon = R.drawable.ic_stop, iconColor = 0xFFFF6B72.toInt()) { ServerService.stop(this) }.view
                stage.addView(ui.card(*rows.toTypedArray()), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
    }

    private var countView: TextView? = null

    /** The web address, for the rare device that cannot find the phone by itself. Kept out of the main screen on purpose. */
    private fun showAddress(address: String) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(24), ui.dp(8), ui.dp(24), 0) }
        box.addView(ui.text("On the other device, connected to the same Wi-Fi, open this in a browser:", 15f, ui.color(R.color.muted)))
        box.addView(ui.text(address, 20f, ui.color(R.color.text), medium = true).apply { setTextIsSelectable(true); setPadding(0, ui.dp(14), 0, ui.dp(4)) })
        android.app.AlertDialog.Builder(this, R.style.Dialog).setTitle("Connect another device").setView(box)
            .setPositiveButton("Copy") { _, _ -> copy(address) }.setNegativeButton("Close", null).show()
    }

    /** The LocalFlix mark. */
    private fun logo(sizeDp: Int) = ImageView(this).apply {
        setImageResource(R.drawable.ic_logo)
        layoutParams = LinearLayout.LayoutParams(ui.dp(sizeDp), ui.dp(sizeDp))
    }

    /**
     * The round red Play button that starts sharing. Its glow beats like a heart (two quick pulses, then a rest),
     * so the one thing to tap on this screen is obvious. The button is 75% of the box; the glow grows into the rest.
     */
    private fun startButton(sizeDp: Int): View {
        val box = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ui.dp(sizeDp), ui.dp(sizeDp))
            contentDescription = "Start sharing"; isClickable = true; isFocusable = true
            setOnClickListener { ServerService.State.error = null; ServerService.start(this@MainActivity); shown = "" }
            setOnTouchListener { v, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.93f).scaleY(0.93f).setDuration(90).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                }
                false
            }
        }
        val accent = ui.color(R.color.accent)
        val clear = accent and 0x00FFFFFF
        fun glow() = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = ui.dp(sizeDp) / 2f
                colors = intArrayOf(accent, accent, accent, accent, accent, clear) // solid to 80%, then fades out
            }
            alpha = 0f
        }
        val full = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val first = glow().also { box.addView(it, full) }
        val second = glow().also { box.addView(it, full) }
        val button = ImageView(this).apply { setImageResource(R.drawable.ic_start) }
        box.addView(button, full)

        // One beat every 1.4 s: "lub" at 0, "dub" at 0.2. Each pulse grows from the button's edge (0.75) to the box edge and fades.
        fun pulse(view: View, t: Float, start: Float, length: Float, strength: Float) {
            val p = (t - start) / length
            if (p < 0f || p > 1f) { view.alpha = 0f; return }
            val eased = 1f - (1f - p) * (1f - p)
            val scale = 0.75f + 0.25f * eased
            view.scaleX = scale; view.scaleY = scale
            view.alpha = strength * (1f - p)
        }
        fun bump(t: Float, start: Float, length: Float) =
            if (t < start || t > start + length) 0f else Math.sin(Math.PI * (t - start) / length).toFloat()

        val beat = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                pulse(first, t, 0f, 0.55f, 0.6f)
                pulse(second, t, 0.2f, 0.55f, 0.4f)
                val s = 1f + 0.04f * bump(t, 0f, 0.14f) + 0.025f * bump(t, 0.2f, 0.14f)
                button.scaleX = s; button.scaleY = s
            }
        }
        box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = beat.start()
            override fun onViewDetachedFromWindow(v: View) = beat.cancel()
        })
        return box
    }

    // ------------------------------------------------------------------ actions
    private fun copy(address: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("LocalFlix", address))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }

    private fun askBattery() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        try {
            startActivity(
                if (pm.isIgnoringBatteryOptimizations(packageName)) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

}
