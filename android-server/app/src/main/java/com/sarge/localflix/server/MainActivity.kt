package com.sarge.localflix.server

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/**
 * One screen for everything a beginner needs: choose the movie folder, press the big button, scan the QR code.
 * Technical options will live in a separate Advanced screen.
 */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private val ui = Handler(Looper.getMainLooper())
    private val dp get() = resources.displayMetrics.density

    private lateinit var folderText: TextView
    private lateinit var countText: TextView
    private lateinit var allBtn: Button
    private lateinit var mainBtn: Button
    private lateinit var errorText: TextView
    private lateinit var shareCard: LinearLayout
    private lateinit var addrText: TextView
    private lateinit var qr: ImageView
    private lateinit var noNet: TextView
    private lateinit var batteryCard: LinearLayout
    private var shownQr: String? = null
    private var wantAll = false

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        setContentView(build())
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        if (wantAll && allFilesGranted()) useWholeStorage()
        ui.post(tick)
    }

    override fun onPause() { super.onPause(); ui.removeCallbacks(tick) }

    // ------------------------------------------------------------------ layout
    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20), px(36), px(20), px(28)) }
        root.addView(label("LocalFlix Server", 28f, WHITE, bold = true))
        root.addView(label("Share the movies on this phone with your TV and other devices.", 15f, MUTED).apply { setPadding(0, px(4), 0, px(18)) })

        // --- 1. movies
        val movies = card()
        movies.addView(label("1  Your movies", 13f, ACCENT, bold = true))
        folderText = label("", 18f, WHITE, bold = true).apply { setPadding(0, px(6), 0, 0) }
        movies.addView(folderText)
        countText = label("", 14f, MUTED).apply { setPadding(0, px(2), 0, px(10)) }
        movies.addView(countText)
        movies.addView(button("Choose movie folder", primary = false) {
            wantAll = false
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK)
        })
        allBtn = button("My movies are not in a folder (use all storage)", primary = false) { askAllFiles() }
        if (Build.VERSION.SDK_INT >= 30) {
            movies.addView(allBtn)
            movies.addView(label("Android will not let apps pick the very top of the storage. If your movies are spread around, use this one.", 12f, MUTED).apply { setPadding(0, px(6), 0, 0) })
        }
        root.addView(movies)

        // --- 2. start
        mainBtn = button("Start", primary = true) { toggle() }.apply { textSize = 20f; minimumHeight = px(64) }
        root.addView(mainBtn, lp(top = 16))
        errorText = label("", 14f, Color.parseColor("#FF8A80")).apply { gravity = Gravity.CENTER; setPadding(0, px(10), 0, 0) }
        root.addView(errorText)

        // --- 3. share
        shareCard = card().apply { visibility = View.GONE }
        shareCard.addView(label("2  Open it on your TV", 13f, ACCENT, bold = true))
        shareCard.addView(label("Use the LocalFlix TV app (it finds this phone by itself), or type this address in any browser on the same Wi-Fi.", 14f, MUTED).apply { setPadding(0, px(6), 0, px(10)) })
        addrText = label("", 22f, WHITE, bold = true).apply { gravity = Gravity.CENTER; setTextIsSelectable(true) }
        shareCard.addView(addrText)
        qr = ImageView(this).apply { setBackgroundColor(Color.WHITE); setPadding(px(10), px(10), px(10), px(10)) }
        shareCard.addView(qr, LinearLayout.LayoutParams(px(200), px(200)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(12) })
        noNet = label("No Wi-Fi found. Connect this phone to Wi-Fi, or turn on its hotspot.", 14f, Color.parseColor("#FFD180")).apply { gravity = Gravity.CENTER }
        shareCard.addView(noNet)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Copy address", false) { copyAddress() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = px(6) })
        row.addView(button("Open here", false) { openHere() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = px(6) })
        shareCard.addView(row, lp(top = 12))
        shareCard.addView(button("Wi-Fi / hotspot settings", false) { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) })
        root.addView(shareCard, lp(top = 16))

        // --- keep running
        batteryCard = card().apply { visibility = View.GONE }
        batteryCard.addView(label("Keep it running", 13f, ACCENT, bold = true))
        batteryCard.addView(label("Some phones stop apps when the screen is off, and the movie freezes. Allow LocalFlix to keep running.", 14f, MUTED).apply { setPadding(0, px(6), 0, px(10)) })
        batteryCard.addView(button("Allow", true) {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        })
        root.addView(batteryCard, lp(top = 16))

        // --- poster options
        val opts = card()
        opts.addView(label("Posters", 13f, ACCENT, bold = true))
        opts.addView(label("Posters are made from your videos. To pick a better one, open a movie and tap Choose poster.", 14f, MUTED).apply { setPadding(0, px(6), 0, px(8)) })
        val sw = android.widget.Switch(this).apply {
            text = "Let other devices (PC, tablet) change posters"; setTextColor(WHITE); textSize = 15f
            isChecked = prefs.remoteAdmin
            setOnCheckedChangeListener { _, on -> prefs.remoteAdmin = on }
        }
        opts.addView(sw)
        opts.addView(label("Optional: a free TMDB key gives more poster matches (themoviedb.org, Settings, API).", 13f, MUTED).apply { setPadding(0, px(12), 0, px(4)) })
        val key = android.widget.EditText(this).apply {
            hint = "TMDB key (optional)"; setHintTextColor(MUTED); setTextColor(WHITE); setSingleLine(true)
            setText(prefs.tmdbKey ?: "")
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) { prefs.tmdbKey = s?.toString() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        opts.addView(key)
        root.addView(opts, lp(top = 16))

        return ScrollView(this).apply { setBackgroundColor(BG); isFillViewport = true; addView(root) }
    }

    // ------------------------------------------------------------------ actions
    private fun toggle() {
        when {
            ServerService.State.running -> ServerService.stop(this)
            prefs.moviesTree == null && prefs.moviesPath == null -> Toast.makeText(this, "Choose your movie folder first", Toast.LENGTH_SHORT).show()
            else -> { ServerService.State.error = null; ServerService.start(this) }
        }
    }

    private fun allFilesGranted() = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

    private fun askAllFiles() {
        if (allFilesGranted()) { useWholeStorage(); return }
        wantAll = true
        Toast.makeText(this, "Turn on \"Allow access to all files\", then come back", Toast.LENGTH_LONG).show()
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    private fun useWholeStorage() {
        wantAll = false
        prefs.moviesTree = null
        prefs.moviesPath = Environment.getExternalStorageDirectory().absolutePath
        if (ServerService.State.running) { ServerService.stop(this) }
    }

    @Deprecated("Fine for this screen")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == PICK && resultCode == RESULT_OK && uri != null) {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            prefs.moviesTree = uri
            prefs.moviesPath = null
            if (ServerService.State.running) ServerService.stop(this)   // restart to read the new folder
        }
    }

    private fun address(): String? = ServerService.addresses().firstOrNull()?.let { "http://$it:${ServerService.State.port}" }

    private fun copyAddress() {
        val a = address() ?: return
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("LocalFlix", a))
        Toast.makeText(this, "Copied $a", Toast.LENGTH_SHORT).show()
    }

    private fun openHere() {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://localhost:${ServerService.State.port}")))
    }

    // ------------------------------------------------------------------ state
    private fun refresh() {
        val st = ServerService.State
        val tree = prefs.moviesTree
        val path = prefs.moviesPath
        folderText.text = when {
            path != null -> "All storage"
            tree != null -> DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifEmpty { "All storage" }
            else -> "No folder chosen yet"
        }
        countText.text = when {
            !st.running -> if (tree == null && path == null) "Pick the folder that holds your movies." else "Ready."
            st.movies < 0 -> "Counting movies..."
            else -> "${st.movies} movie${if (st.movies == 1) "" else "s"} found"
        }
        allBtn.visibility = if (path != null) View.GONE else View.VISIBLE
        mainBtn.text = if (st.running) "Stop" else "Start"
        styleButton(mainBtn, primary = !st.running)
        errorText.text = st.error ?: ""
        errorText.visibility = if (st.error != null) View.VISIBLE else View.GONE

        shareCard.visibility = if (st.running) View.VISIBLE else View.GONE
        if (st.running) {
            val a = address()
            noNet.visibility = if (a == null) View.VISIBLE else View.GONE
            addrText.visibility = if (a == null) View.GONE else View.VISIBLE
            qr.visibility = if (a == null) View.GONE else View.VISIBLE
            if (a != null) {
                addrText.text = a
                if (shownQr != a) { qr.setImageBitmap(qrBitmap(a)); shownQr = a }
            }
        }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        batteryCard.visibility = if (!pm.isIgnoringBatteryOptimizations(packageName)) View.VISIBLE else View.GONE
    }

    private fun qrBitmap(text: String): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
        val bmp = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
        for (x in 0 until m.width) for (y in 0 until m.height) bmp.setPixel(x, y, if (m.get(x, y)) Color.BLACK else Color.WHITE)
        return Bitmap.createScaledBitmap(bmp, 400, 400, false)
    }

    // ------------------------------------------------------------------ small view helpers
    private fun px(v: Int) = (v * dp).toInt()
    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(top) }

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(16), px(16), px(16), px(16))
        background = GradientDrawable().apply { setColor(CARD); cornerRadius = px(14).toFloat() }
        layoutParams = lp()
    }

    private fun button(t: String, primary: Boolean, onClick: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 16f; setOnClickListener { onClick() }
        stateListAnimator = null
        layoutParams = lp(top = 8)
        styleButton(this, primary)
    }

    private fun styleButton(b: Button, primary: Boolean) {
        b.setTextColor(WHITE)
        b.background = GradientDrawable().apply { setColor(if (primary) ACCENT else BTN); cornerRadius = px(12).toFloat() }
    }

    companion object {
        const val PICK = 7
        val BG = Color.parseColor("#0E1014")
        val CARD = Color.parseColor("#1A1E25")
        val BTN = Color.parseColor("#2B313B")
        val ACCENT = Color.parseColor("#E5484D")
        val WHITE = Color.parseColor("#F2F4F7")
        val MUTED = Color.parseColor("#9AA3B2")
    }
}
