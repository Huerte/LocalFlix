package com.sarge.localflix.server

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
        root.addView(ScrollView(this).apply {
            isFillViewport = true
            addView(stage, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(ui.divider())
        moviesRow = ui.row("Movies", chevron = true, icon = R.drawable.ic_folder) { Folders.pick(this) }
        root.addView(moviesRow.view)
        root.addView(ui.divider())
        batteryRow = ui.row("Keep running with the screen off", chevron = true, icon = R.drawable.ic_battery) { askBattery() }
        root.addView(batteryRow.view)
        return root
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
                stage.addView(logo(72, false))
                stage.addView(ui.text("Where are your movies?", 24f, ui.color(R.color.text), medium = true).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(24), 0, ui.dp(6)) })
                stage.addView(ui.text("Choose the folder that holds them.", 15f, ui.color(R.color.muted)).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, ui.dp(28)) })
                stage.addView(ui.primary("Choose folder") { Folders.pick(this) })
            }
            "ready" -> {
                stage.addView(logo(176, true))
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

    /** The LocalFlix mark, or (when [start] is set) a round red Play button that starts sharing. */
    private fun logo(sizeDp: Int, start: Boolean) = ImageView(this).apply {
        setImageResource(if (start) R.drawable.ic_start else R.drawable.ic_logo)
        layoutParams = LinearLayout.LayoutParams(ui.dp(sizeDp), ui.dp(sizeDp))
        if (start) {
            contentDescription = "Start sharing"; isClickable = true
            setOnClickListener { ServerService.State.error = null; ServerService.start(this@MainActivity); shown = "" }
            setOnTouchListener { v, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.93f).scaleY(0.93f).setDuration(90).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                }
                false
            }
        }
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
