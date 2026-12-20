package com.sarge.localflix

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.sarge.localflix.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale

/**
 * The whole app UI is the LocalFlix web page (static/) shown in a WebView, so the TV looks exactly like the browser.
 * Only two things are native: this connect screen (find / type the laptop address) and the ExoPlayer (PlayerActivity).
 *
 * There is NO mouse cursor: a WebView does not draw one, and we never add pointer emulation. The page's own
 * keydown handler (LF.moveFocus in static/app.js) moves the blue focus ring, so we do not touch arrow keys here.
 */
class MainActivity : FragmentActivity() {

    private lateinit var b: ActivityMainBinding
    private var webView: WebView? = null

    private var serverUrl = ""               // e.g. http://192.168.1.10:8080 (the page that is / will be loaded)
    private var webLoaded = false            // the page loaded at least once without error
    private var pageFailed = false           // main frame failed -> the native connect screen is shown
    @Volatile private var pageAtRoot = true  // reported by the page through LocalFlixTV.atRoot()
    private var startJob: Job? = null
    private var autoJob: Job? = null         // silent retry while the connect screen is up
    private var rescanJob: Job? = null       // silent re-discovery requested by the page (laptop not answering)
    private var lastRescanAt = 0L
    private var playerOpen = false

    // The native player returns the final position here; we hand it to the page (see LF.onNativePlayerClosed).
    private val playerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        playerOpen = false
        webView?.onResume()
        val d = res.data
        if (d == null) {
            // Activity was killed or closed without an intent bundle: sync stored progress from ResumeStore
            webView?.evaluateJavascript("window.LF && LF.importNativeProgress && LF.importNativeProgress(${ResumeStore.toJson(this)})", null)
            webView?.requestFocus()
            return@registerForActivityResult
        }
        val id = d.getStringExtra(PlayerActivity.RESULT_ID) ?: return@registerForActivityResult
        val secs = String.format(Locale.US, "%.1f", d.getDoubleExtra(PlayerActivity.RESULT_SECONDS, 0.0))
        val finished = d.getBooleanExtra(PlayerActivity.RESULT_FINISHED, false)
        val next = d.getStringExtra(PlayerActivity.RESULT_NEXT_ID)
        val nextJs = if (next == null) "null" else JSONObject.quote(next)
        webView?.evaluateJavascript("window.LF && LF.onNativePlayerClosed(${JSONObject.quote(id)}, $secs, $finished, $nextJs)", null)
        webView?.requestFocus()
    }

    // ── lifecycle ─────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)   // keep the TV awake while the app is open
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.connVersion.text = "v${BuildConfig.VERSION_NAME}"

        b.connRetry.setOnClickListener { startFlow() }
        b.connManualLink.setOnClickListener { showAddressDialog() }

        webView = createWebView().also { b.webHolder.addView(it) }
        startFlow()
    }

    override fun onDestroy() {
        startJob?.cancel()
        autoJob?.cancel()
        rescanJob?.cancel()
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    // ── connecting to the laptop ──────────────────────────────────────────────

    /**
     * Runs the saved-URL check and UDP discovery simultaneously.
     * Whichever responds first wins — no sequential timeout penalty when the saved IP is stale.
     */
    private fun startFlow() {
        startJob?.cancel()
        autoJob?.cancel()
        startJob = lifecycleScope.launch {
            showConnect("Looking for LocalFlix on your Wi-Fi ...", busy = true)

            // Race the saved address against both automatic searches. The first one that really answers wins.
            val winner = findServer()
            val winnerUrl: String? = winner?.first
            val winnerName: String? = winner?.second

            if (winnerUrl != null) {
                saveUrl(winnerUrl)
                val label = winnerName ?: Uri.parse(winnerUrl).host ?: winnerUrl
                showConnect("Connected to $label", busy = true)
                openWeb(winnerUrl)
                return@launch
            }

            showConnect(notFoundMessage(), busy = false, searching = true)
            startAutoRetry()
        }
    }

    /**
     * Looks for the server two ways at the same time and returns the first that answers: the address we saved last time,
     * and the automatic search on the Wi-Fi. Neither waits for the other, so a stale saved address costs nothing.
     * Returns the address and, when the search found it, the computer's name.
     */
    private suspend fun findServer(): Pair<String, String?>? = coroutineScope {
        val saved = savedUrl()
        val result = CompletableDeferred<Pair<String, String?>?>()
        val pending = AtomicInteger(3)
        fun finish(r: Pair<String, String?>?) {
            if (r != null) result.complete(r) else if (pending.decrementAndGet() == 0) result.complete(null)
        }
        val port = saved.takeIf { it.isNotEmpty() }?.let { Uri.parse(it).port }?.takeIf { it > 0 } ?: 8080
        val jobs = listOf(
            launch(Dispatchers.IO) {
                finish(if (saved.isNotEmpty() && checkServerQuick(saved)) saved to null else null)
            },
            // Fallback for when the UDP answer is blocked: knocks on the web port of the Wi-Fi addresses. It waits a moment
            // first, so a normal start never floods the TV's Wi-Fi with it.
            launch(Dispatchers.IO) {
                delay(1200)
                val found = Discovery.findByTcp(port) { checkServerQuick(it) }
                finish(found?.let { it.url to null })
            },
            launch(Dispatchers.IO) {
                // The answer is LocalFlix's own JSON, so it is trusted as it is: no second check that could time out.
                val found = Discovery.find(applicationContext)
                finish(found?.let { it.url to it.name.takeIf { n -> n.isNotEmpty() } })
            },
        )
        val r = result.await()
        jobs.forEach { it.cancel() }
        r
    }

    /** Same search, without touching the screen. */
    private suspend fun quietFind(): String? = findServer()?.first

    /**
     * The connect screen is already showing: keep looking for the laptop in the background and open LocalFlix by itself
     * the moment it answers. Nothing is shown or changed while it tries, so the user is never interrupted.
     */
    private fun startAutoRetry() {
        autoJob?.cancel()
        autoJob = lifecycleScope.launch {
            var wait = 2_000L
            while (true) {
                delay(wait)
                val url = quietFind()
                if (url != null) { saveUrl(url); openWeb(url); return@launch }
                wait = (wait * 3 / 2).coerceAtMost(6_000L)     // keeps looking for as long as this screen is open
            }
        }
    }

    /**
     * Called by the page (LocalFlixTV.rescan) while the laptop does not answer: look for it again in the background.
     * Only does something when the laptop came back on a NEW address (e.g. the router gave it another IP).
     * Never shows a dialog or the connect screen; throttled so it cannot run more than every 20 seconds.
     */
    private fun backgroundRescan() {
        val now = System.currentTimeMillis()
        if (rescanJob?.isActive == true || now - lastRescanAt < 20_000L) return
        lastRescanAt = now
        rescanJob = lifecycleScope.launch {
            val found = Discovery.find(applicationContext) ?: return@launch
            if (found.url == serverUrl || !checkServer(found.url)) return@launch
            saveUrl(found.url)
            if (!playerOpen && b.connectPanel.visibility != View.VISIBLE) openWeb(found.url)
        }
    }

    private fun connectManual(typed: String) {
        val url = Http.normalizeServer(typed)
        if (url == null) {
            showConnect("That does not look like an address.\nExample: http://192.168.1.10:8080", busy = false)
            return
        }
        startJob?.cancel()
        autoJob?.cancel()
        startJob = lifecycleScope.launch {
            showConnect("Checking $url ...", busy = true)
            if (checkServer(url)) {
                saveUrl(url)
                openWeb(url)
            } else {
                showConnect("No LocalFlix server answered at $url.\nCheck the address and that LocalFlix is running.", busy = false)
                manualPrefill = url
            }
        }
    }

    /** Preflight: GET /api/info. Used for manual address entry where we want a clear error on wrong URL. */
    private suspend fun checkServer(url: String): Boolean = withContext(Dispatchers.IO) {
        try {
            JSONObject(Http.getText("$url/api/info", 3500, 4000)).optString("name") == "LocalFlix"
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Lightweight liveness check using /api/ping (no library scan).
     * Used for the parallel connection flow where both saved-URL and discovery race each other.
     * Falls back to /api/info if the server is older and doesn't have /api/ping yet.
     */
    private suspend fun checkServerQuick(url: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val text = Http.getText("$url/api/ping", 2500, 4000)
            JSONObject(text).optString("name") == "LocalFlix"
        } catch (e: Exception) {
            // Older server without /api/ping — fall back to /api/info
            try {
                JSONObject(Http.getText("$url/api/info", 2500, 4000)).optString("name") == "LocalFlix"
            } catch (e2: Exception) {
                false
            }
        }
    }

    /** Menu key, or the web Settings > "Change TV server..." button. */
    private fun showChangeServer() {
        startJob?.cancel()
        autoJob?.cancel()
        showConnect("Press Retry to look for LocalFlix again,\nor enter its address yourself.", busy = false)
        showAddressDialog()
    }

    private fun notFoundMessage(): String =
        "We cannot find LocalFlix yet.\nOpen LocalFlix on your PC or phone and press Start sharing.\nThis screen keeps looking by itself."

    /** What the address pop-up starts with: the last address that failed, else the saved one, else our network. */
    private var manualPrefill = ""

    /** The address is typed in a pop-up in the middle of the screen (the TV keyboard needs a real, visible field). */
    private fun showAddressDialog() {
        val start = manualPrefill.ifEmpty { savedUrl() }.ifEmpty { Discovery.networkHint() }
        showInputDialog("Enter the address", start, "http://192.168.1.10:8080", "url", "Connect",
            "Open LocalFlix on your PC or phone. The address is on its first screen.") { text, submit ->
            if (submit && text != null) { manualPrefill = text; connectManual(text) }
        }
    }

    /**
     * [busy]: working on something now (spinner). [searching]: nothing found yet, but the screen keeps looking by itself
     * (spinner too, and Retry stays the focused button).
     */
    private fun showConnect(status: String, busy: Boolean, searching: Boolean = false) {
        b.webHolder.visibility = View.GONE
        b.connectPanel.visibility = View.VISIBLE
        b.connStatus.text = status
        b.connProgress.visibility = if (busy || searching) View.VISIBLE else View.GONE
        // Focus something right away so the remote always has a target.
        if (!b.connManualLink.isFocused) b.connRetry.requestFocus()
    }

    private fun showWeb() {
        b.connectPanel.visibility = View.GONE
        b.webHolder.visibility = View.VISIBLE
        webView?.requestFocus()
    }

    private fun openWeb(url: String) {
        autoJob?.cancel()
        serverUrl = url
        pageFailed = false
        showWeb()
        webView?.clearHistory()
        webView?.loadUrl(url)
    }

    // ── WebView ───────────────────────────────────────────────────────────────

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView {
        val wv = WebView(this)
        wv.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        wv.setBackgroundColor(ContextCompat.getColor(this, R.color.bg))
        // Focusable so D-pad key events reach the page; the page's own handler moves focus (no native arrow handling).
        wv.isFocusable = true
        wv.isFocusableInTouchMode = true
        wv.isVerticalScrollBarEnabled = false
        wv.isHorizontalScrollBarEnabled = false
        wv.overScrollMode = View.OVER_SCROLL_NEVER
        wv.setLayerType(View.LAYER_TYPE_HARDWARE, null)   // GPU compositing: much smoother focus zoom / scrolling on TVs

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true                    // localStorage: resume positions, preferences
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            textZoom = 100
            cacheMode = WebSettings.LOAD_DEFAULT
            // The page detects the app by this suffix (and by window.LocalFlixTV).
            userAgentString = userAgentString + " LocalFlixTV/1.0"
        }
        wv.addJavascriptInterface(Bridge(), "LocalFlixTV")

        wv.webViewClient = object : WebViewClient() {
            // Stay on the LocalFlix server: any other address is ignored.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                !sameServer(request.url)

            // Also refuse sub-requests to other hosts (keeps the TV app talking only to your laptop).
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (serverUrl.isNotEmpty() && !sameServer(request.url)) {
                    return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
                return null
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (!pageFailed) {
                    webLoaded = true
                    view.requestFocus()
                }
            }

            // Never show Android's raw error page: show our friendly screen instead.
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) pageError("Cannot load the LocalFlix page.\nMake sure LocalFlix is running on the network.")
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                    pageError("LocalFlix server ran into a problem.\nPlease try again in a moment.")
                }
            }

            // The WebView's renderer was killed (low memory on cheap TVs): rebuild it instead of crashing.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                rebuildWebView()
                return true
            }
        }
        return wv
    }

    private fun sameServer(u: Uri): Boolean {
        val s = Uri.parse(serverUrl)
        return u.scheme == s.scheme && u.host == s.host && u.port == s.port
    }

    private fun pageError(message: String) {
        pageFailed = true
        showConnect("$message\nThis screen keeps looking by itself.", busy = false, searching = true)
        startAutoRetry()
    }

    private fun rebuildWebView() {
        webView?.let { b.webHolder.removeView(it); it.destroy() }
        webView = createWebView().also { b.webHolder.addView(it) }
        if (serverUrl.isNotEmpty()) openWeb(serverUrl)
    }

    // ── JavaScript bridge: window.LocalFlixTV (called from static/*.js) ───────

    inner class Bridge {
        @JavascriptInterface fun isTv(): Boolean = true

        /** The page tells us whether Back would have nothing left to close (home screen). */
        @JavascriptInterface fun atRoot(root: Boolean) { pageAtRoot = root }

        /**
         * Text entry for the page's search box and settings fields. The WebView's own keyboard does not come up on
         * many TVs, so the page asks us instead: we show a native box (whose keyboard works, like on the server
         * screen) and hand the text back through LF.onNativeText.
         */
        @JavascriptInterface fun editText(title: String, value: String, hint: String, kind: String) = runOnUiThread { showTextInput(title, value, hint, kind) }

        /** Watch positions saved by the native player (see ResumeStore). The page merges them into its own list. */
        @JavascriptInterface fun getResume(): String = ResumeStore.toJson(this@MainActivity)

        /** Play a movie in the native player. [json] is described in PlayRequest.kt. */
        @JavascriptInterface fun play(json: String) = runOnUiThread { launchPlayer(json) }

        /** Settings > "Change TV server..." */
        @JavascriptInterface fun changeServer() = runOnUiThread { showChangeServer() }

        /** The page cannot reach the laptop: look for it again quietly (see backgroundRescan). */
        @JavascriptInterface fun rescan() = runOnUiThread { backgroundRescan() }

        /** The page keeps text fields silent until OK is pressed, then asks for the on-screen keyboard. */
        @JavascriptInterface fun showKeyboard() = runOnUiThread {
            val wv = webView ?: return@runOnUiThread
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            // The page switches inputmode and re-focuses the field just before calling us; the browser process learns
            // about that a moment later. So: make sure the WebView owns focus, rebuild its input connection, then ask
            // for the keyboard, and ask once more shortly after in case the first request came too early.
            val show = Runnable {
                if (!wv.hasFocus()) wv.requestFocus()
                imm.restartInput(wv)
                if (!imm.showSoftInput(wv, InputMethodManager.SHOW_IMPLICIT)) imm.showSoftInput(wv, 0)
            }
            wv.postDelayed(show, 80)
            wv.postDelayed({ if (wv.hasFocus()) imm.showSoftInput(wv, 0) }, 350)
        }

        @JavascriptInterface fun hideKeyboard() = runOnUiThread {
            val wv = webView ?: return@runOnUiThread
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(wv.windowToken, 0)
        }
    }

    private var textDialog: Dialog? = null

    private fun showTextInput(title: String, value: String, hint: String, kind: String) =
        showInputDialog(title, value, hint, kind, if (kind == "search") "Search" else "OK", null) { text, submit ->
            val arg = if (text == null) "null" else JSONObject.quote(text)
            webView?.evaluateJavascript("window.LF && LF.onNativeText && LF.onNativeText($arg, $submit)", null)
            webView?.requestFocus()
        }

    /** A box in the middle of the screen with a text field, the TV keyboard, and OK / Cancel. */
    private fun showInputDialog(title: String, value: String, hint: String, kind: String, okLabel: String, note: String?,
                                onResult: (String?, Boolean) -> Unit) {
        textDialog?.dismiss()
        val d = Dialog(this)
        var done = false
        fun finishWith(text: String?, submit: Boolean) {
            if (done) return
            done = true
            d.dismiss()
            onResult(text, submit)
        }
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val shownAt = SystemClock.uptimeMillis()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_panel)
            setPadding(px(28), px(24), px(28), px(24))
        }
        box.addView(TextView(this).apply {
            text = title; textSize = 22f; setTextColor(Color.WHITE); setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        if (note != null) box.addView(TextView(this).apply {
            text = note; textSize = 15f; setTextColor(ContextCompat.getColor(this@MainActivity, R.color.muted))
        }, LinearLayout.LayoutParams(px(560), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(6) })
        val edit = EditText(this).apply {
            setText(value); setSelection(value.length)
            this.hint = hint
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.muted))
            setTextColor(Color.WHITE); textSize = 20f
            setBackgroundResource(R.drawable.bg_input)
            setPadding(px(16), 0, px(16), 0)
            setSingleLine()
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            inputType = when (kind) {
                "password" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                "url" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                "email" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                "tel" -> InputType.TYPE_CLASS_PHONE
                else -> InputType.TYPE_CLASS_TEXT
            }
            imeOptions = if (kind == "search") EditorInfo.IME_ACTION_SEARCH else EditorInfo.IME_ACTION_DONE
            // The remote's OK / Enter key that opened this box is often still held down (key repeat) and lands in this
            // field as an "Enter" action, which used to close the box again at once, so the keyboard never showed.
            // Ignore key-driven actions for the first moments and any repeats; real keyboard actions still submit.
            setOnEditorActionListener { _, _, ev ->
                if (ev != null && (ev.repeatCount > 0 || SystemClock.uptimeMillis() - shownAt < 700)) return@setOnEditorActionListener true
                finishWith(text.toString(), true); true
            }
        }
        box.addView(edit, LinearLayout.LayoutParams(px(560), px(56)).apply { topMargin = px(18) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun btn(label: String, onClick: () -> Unit) = Button(this, null, 0, R.style.PlayerBtn).apply {
            text = label; setOnClickListener { onClick() }
        }
        row.addView(btn(okLabel) { finishWith(edit.text.toString(), true) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52)).apply { marginEnd = px(10) })
        row.addView(btn("Cancel") { finishWith(null, false) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52)))
        box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(18) })

        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(box)
        d.setOnCancelListener { finishWith(null, false) }    // Back
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
        }
        textDialog = d
        d.show()
        edit.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        edit.postDelayed({ imm.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT) }, 150)
        edit.postDelayed({ if (d.isShowing && edit.hasFocus()) imm.showSoftInput(edit, 0) }, 500)   // second try if the first came too early
    }

    private fun launchPlayer(json: String) {
        if (playerOpen) return
        val req = try { PlayRequest.parse(json) } catch (e: Exception) { return }   // refuse broken requests early
        // Security check: validate that streamUrl matches the current serverUrl host
        try {
            val reqUri = Uri.parse(req.streamUrl)
            val serverUri = Uri.parse(serverUrl)
            if (reqUri.host != serverUri.host) return
        } catch (e: Exception) {
            return
        }
        playerOpen = true
        webView?.onPause()
        playerLauncher.launch(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_REQUEST, json))
    }

    // ── remote keys ───────────────────────────────────────────────────────────

    /**
     * Back goes to the PAGE first (it closes search suggestions, modals and screens itself).
     * Only when the page says it is already at the home screen do we exit the app.
     * Menu opens the server screen. Arrow keys are NOT handled here: they belong to the page.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Connect screen: keep the D-pad inside its own panel; never let it bleed into the WebView behind.
        if (b.connectPanel.visibility == View.VISIBLE &&
            FocusTrap.blocks(event, currentFocus, b.connectPanel)) return true
        when (event.keyCode) {
            KeyEvent.KEYCODE_BACK -> {
                if (event.action == KeyEvent.ACTION_UP) handleBack()
                return true       // swallow DOWN and UP so the WebView never sees them
            }
            KeyEvent.KEYCODE_MENU -> {
                if (event.action == KeyEvent.ACTION_UP) showChangeServer()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleBack() {
        if (b.connectPanel.visibility == View.VISIBLE) {
            // From "Change server": go back to the page if it is fine, otherwise leave the app.
            if (webLoaded && !pageFailed) { startJob?.cancel(); autoJob?.cancel(); showWeb() } else finish()
            return
        }
        val wv = webView ?: run { finish(); return }
        // LF.onNativeBack() returns true when the page used the key, false when it is at home (see static/app.js).
        wv.evaluateJavascript("(window.LF && LF.onNativeBack) ? LF.onNativeBack() : null") { r ->
            when (r) {
                "true" -> Unit
                "false" -> finish()
                else -> if (pageAtRoot) finish() else wv.requestFocus()   // page not ready: trust the last atRoot()
            }
        }
    }

    // ── saved server address ──────────────────────────────────────────────────

    private fun savedUrl(): String =
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_URL, "") ?: ""

    private fun saveUrl(url: String) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_URL, url).apply()
    }

    companion object {
        const val PREFS = "localflix_prefs"   // same names as the old app, so an existing address is reused
        const val KEY_URL = "server_url"
    }
}
