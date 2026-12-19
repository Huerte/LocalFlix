package com.sarge.localflix.server

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Change posters without leaving the app. Pick a movie, then pick a picture: matches from the internet,
 * frames from the movie itself, or a picture from this phone. It talks to the server on this phone.
 */
class PostersActivity : Activity() {
    private lateinit var ui: Ui
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(4)
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }
    private val base get() = "http://127.0.0.1:${ServerService.State.port}"

    private var movies = JSONArray()
    private var query = ""
    private var picking: JSONObject? = null
    private var order: List<JSONObject> = emptyList()   // the list the user tapped from, so swiping walks through it
    private val swipes by lazy {
        android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onFling(a: android.view.MotionEvent?, b: android.view.MotionEvent, vx: Float, vy: Float): Boolean {
                val dx = (b.x - (a?.x ?: return false)); val dy = b.y - a.y
                if (Math.abs(dx) < ui.dp(70) || Math.abs(dx) < Math.abs(dy) * 1.6f || Math.abs(vx) < 600) return false
                step(if (dx < 0) 1 else -1)
                return true
            }
        })
    }
    private val version = HashMap<String, Long>()   // bumped after a change so the new picture shows

    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTheme(R.style.AppTheme)
        ui = Ui(this)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(content)
        loadMovies()
    }

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (picking != null) swipes.onTouchEvent(e)
        return super.dispatchTouchEvent(e)
    }

    /** Swipe left for the next movie, right for the one before. */
    private fun step(by: Int) {
        val i = order.indexOfFirst { it.optString("id") == picking?.optString("id") } + by
        if (i !in order.indices) { Toast.makeText(this, if (by > 0) "That was the last one" else "That was the first one", Toast.LENGTH_SHORT).show(); return }
        picking = order[i]
        showPicker()
        content.translationX = (content.width * by).toFloat()
        content.animate().translationX(0f).setDuration(180).start()
    }

    override fun onDestroy() { pool.shutdownNow(); super.onDestroy() }

    @Deprecated("Fine for this screen")
    override fun onBackPressed() { if (picking != null) { picking = null; showList() } else super.onBackPressed() }

    // ------------------------------------------------------------------ network
    private fun io(work: () -> Unit) = pool.execute { try { work() } catch (_: Exception) { } }
    private fun ui(f: () -> Unit) = main.post { if (!isDestroyed) f() }

    private fun request(path: String, method: String = "GET", body: ByteArray? = null, type: String? = null): String {
        val c = URL(if (path.startsWith("http")) path else base + path).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 8000; c.readTimeout = 30000
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", type ?: "application/json"); c.outputStream.use { it.write(body) } }
        val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
        return stream.bufferedReader().use { it.readText() }
    }

    private fun image(url: String, into: ImageView) {
        into.tag = url
        cache.get(url)?.let { into.setImageBitmap(it); return }
        into.setImageDrawable(null)
        io {
            val c = URL(if (url.startsWith("http")) url else base + url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 20000; c.setRequestProperty("User-Agent", "LocalFlixServer/0.1")
            val bytes = c.inputStream.use { it.readBytes() }
            val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.let { bmp ->
                cache.put(url, bmp)
                ui { if (into.tag == url) into.setImageBitmap(bmp) }
            }
        }
    }

    // ------------------------------------------------------------------ list of movies
    private fun loadMovies() {
        showList()
        io { val a = JSONArray(request("/api/movies")); ui { movies = a; showList() } }
    }

    private fun showList() {
        content.removeAllViews()
        content.addView(ui.topBar("Posters", back = { finish() }))
        val search = field("Search your movies", query).apply {
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {}
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { query = s.toString(); fillList() }
            })
        }
        content.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(ui.dp(16), 0, ui.dp(16), ui.dp(8)) })
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(12), 0, ui.dp(12), ui.dp(24)) }
        content.addView(ScrollView(this).apply { addView(listBox) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        fillList()
    }

    private lateinit var listBox: LinearLayout

    private fun fillList() {
        listBox.removeAllViews()
        val q = query.trim().lowercase(Locale.ROOT)
        val shown = (0 until movies.length()).map { movies.getJSONObject(it) }.filter { q.isEmpty() || it.optString("title").lowercase(Locale.ROOT).contains(q) }
        order = shown
        if (shown.isEmpty()) {
            listBox.addView(ui.text(if (movies.length() == 0) "No movies yet." else "No match.", 15f, ui.color(R.color.muted)).apply { setPadding(ui.dp(8), ui.dp(24), 0, 0) })
            return
        }
        for (chunk in shown.chunked(3)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until 3) {
                val m = chunk.getOrNull(i)
                row.addView(if (m == null) View(this) else card(m), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            listBox.addView(row)
        }
    }

    private fun posterUrl(m: JSONObject, w: Int) = "/poster/${m.getString("id")}?w=$w&v=${version[m.getString("id")] ?: m.optLong("pv")}"

    private fun card(m: JSONObject): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(6)); isClickable = true }
        val img = poster(ui.dp(0))
        box.addView(img, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0).also { box.post { it.height = (box.width * 1.5f).toInt() - ui.dp(12); img.layoutParams = it } })
        image(posterUrl(m, 300), img)
        box.addView(ui.text(m.optString("title"), 13f, ui.color(R.color.text)).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, ui.dp(6), 0, 0) })
        box.setOnClickListener { picking = m; showPicker() }
        return box
    }

    private fun poster(@Suppress("UNUSED_PARAMETER") h: Int) = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
        background = GradientDrawable().apply { setColor(ui.color(R.color.surface2)); cornerRadius = ui.dp(10).toFloat() }
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, ui.dp(10).toFloat())
        }
    }

    private fun field(hint: String, value: String) = EditText(this).apply {
        setText(value); this.hint = hint; setSingleLine(); setTextColor(ui.color(R.color.text)); setHintTextColor(ui.color(R.color.muted)); textSize = 16f
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        background = GradientDrawable().apply { setColor(ui.color(R.color.surface2)); cornerRadius = ui.dp(12).toFloat() }
        setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
    }

    // ------------------------------------------------------------------ choosing one picture
    private lateinit var matchesBox: LinearLayout
    private lateinit var framesBox: LinearLayout
    private lateinit var hero: ImageView

    private fun showPicker() {
        val m = picking ?: return
        val id = m.getString("id")
        content.removeAllViews()
        content.addView(ui.topBar(m.optString("title"), back = { picking = null; showList() }))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(32)) }
        content.addView(ScrollView(this).apply { addView(col) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        hero = poster(0)
        col.addView(hero, LinearLayout.LayoutParams(ui.dp(150), ui.dp(225)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dp(14) })
        image(posterUrl(m, 450), hero)
        val at = order.indexOfFirst { it.optString("id") == id } + 1
        col.addView(ui.text("Tap a picture to use it", 15f, ui.color(R.color.text)).apply { gravity = Gravity.CENTER })
        col.addView(ui.text(if (order.size > 1) "$at of ${order.size}  ·  swipe for the next or previous movie" else "", 13f, ui.color(R.color.muted)).apply { gravity = Gravity.CENTER; setPadding(0, ui.dp(2), 0, ui.dp(14)) })

        val acts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        acts.addView(ui.outline("From this phone") { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 5) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = ui.dp(8) })
        acts.addView(ui.outline("Automatic") { apply(id, JSONObject().put("reset", true), "Back to automatic.") }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        col.addView(acts)

        col.addView(ui.text("From the internet", 13f, ui.color(R.color.muted), medium = true).apply { setPadding(0, ui.dp(24), 0, ui.dp(8)) })
        val q = field("Movie name", m.optString("title"))
        col.addView(q)
        q.setOnEditorActionListener { _, _, _ -> search(id, q.text.toString()); true }
        col.addView(ui.outline("Search") { search(id, q.text.toString()) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(8) })
        matchesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(matchesBox)

        col.addView(ui.text("From the movie", 13f, ui.color(R.color.muted), medium = true).apply { setPadding(0, ui.dp(24), 0, ui.dp(8)) })
        framesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(framesBox)

        search(id, "")
        frames(id)
    }

    private fun note(box: LinearLayout, t: String) { box.removeAllViews(); box.addView(ui.text(t, 14f, ui.color(R.color.muted)).apply { setPadding(0, ui.dp(10), 0, ui.dp(4)) }) }

    private fun search(id: String, q: String) {
        note(matchesBox, "Searching...")
        io {
            val r = JSONObject(request("/api/poster-search/$id" + if (q.isBlank()) "" else "?q=" + java.net.URLEncoder.encode(q, "UTF-8")))
            ui {
                if (picking?.optString("id") != id) return@ui
                val list = r.optJSONArray("results") ?: JSONArray()
                if (list.length() == 0) { note(matchesBox, if (r.isNull("error")) "Nothing found. Try another name." else r.optString("error")); return@ui }
                matchesBox.removeAllViews()
                grid(matchesBox, (0 until list.length()).map { list.getJSONObject(it) }, { it.getString("thumb") }, { "${it.optString("label")}  ·  ${it.optString("src")}" }) { c ->
                    apply(id, JSONObject().put("url", c.getString("full")).put("overview", c.optString("overview")).put("genres", c.optJSONArray("genres") ?: JSONArray()), "Poster changed.")
                }
            }
        }
    }

    private fun frames(id: String) {
        note(framesBox, "Loading...")
        io {
            val list = JSONObject(request("/api/poster-frames/$id")).optJSONArray("frames") ?: JSONArray()
            ui {
                if (picking?.optString("id") != id) return@ui
                if (list.length() == 0) { note(framesBox, "No pictures could be taken from this movie."); return@ui }
                framesBox.removeAllViews()
                grid(framesBox, (0 until list.length()).map { list.getJSONObject(it) }, { it.getString("url") }, { "" }) { f ->
                    apply(id, JSONObject().put("frame", f.getInt("n")), "Poster changed.")
                }
            }
        }
    }

    private fun <T> grid(box: LinearLayout, items: List<T>, thumb: (T) -> String, label: (T) -> String, pick: (T) -> Unit) {
        for (chunk in items.chunked(3)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until 3) {
                val it = chunk.getOrNull(i)
                if (it == null) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)); continue }
                val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(3), ui.dp(4), ui.dp(3), ui.dp(4)); isClickable = true }
                val img = poster(0)
                cell.addView(img, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0).also { lp -> cell.post { lp.height = (cell.width * 1.5f).toInt() - ui.dp(8); img.layoutParams = lp } })
                image(thumb(it), img)
                label(it).takeIf { l -> l.isNotBlank() }?.let { l -> cell.addView(ui.text(l, 11f, ui.color(R.color.muted)).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, ui.dp(4), 0, 0) }) }
                cell.setOnClickListener { _ -> pick(it) }
                row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            box.addView(row)
        }
    }

    private fun apply(id: String, body: JSONObject, done: String) {
        Toast.makeText(this, "Working...", Toast.LENGTH_SHORT).show()
        io {
            val r = JSONObject(request("/api/poster/$id", "POST", body.toString().toByteArray()))
            ui { finished(id, r, done) }
        }
    }

    private fun finished(id: String, r: JSONObject, done: String) {
        if (r.has("error")) { Toast.makeText(this, r.optString("error"), Toast.LENGTH_LONG).show(); return }
        Toast.makeText(this, done, Toast.LENGTH_SHORT).show()
        version[id] = System.currentTimeMillis()
        picking?.let { image(posterUrl(it, 450), hero) }
    }

    @Deprecated("Fine for this screen")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != 5 || resultCode != RESULT_OK) return
        val id = picking?.optString("id") ?: return
        io {
            val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val b = "----lf${System.nanoTime()}"
            val head = "--$b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"poster.jpg\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray()
            val r = JSONObject(request("/api/poster-upload/$id", "POST", head + bytes + "\r\n--$b--\r\n".toByteArray(), "multipart/form-data; boundary=$b"))
            ui { finished(id, r, "Poster changed.") }
        }
    }
}
