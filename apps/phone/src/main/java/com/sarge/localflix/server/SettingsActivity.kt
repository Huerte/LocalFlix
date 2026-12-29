package com.sarge.localflix.server

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast

/** Everything that is not "start and watch": folder, posters, who can change things, port. */
class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var ui: Ui
    private lateinit var folder: Row
    private lateinit var tmdb: Row
    private lateinit var port: Row

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTheme(R.style.AppTheme)
        prefs = Prefs(this)
        ui = Ui(this)

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), 0, ui.dp(16), 0) }
        list.addView(ui.sectionLabel("Movies"))
        folder = ui.row("Movie folder", chevron = true, icon = R.drawable.ic_folder) { Folders.pick(this) }
        val all = if (Folders.label(prefs) == "All storage") null
            else ui.row("Use all storage", "For movies spread over several folders.", chevron = true, icon = R.drawable.ic_film) { useAll() }.view
        list.addView(ui.card(*listOfNotNull(folder.view, all).toTypedArray()))

        list.addView(ui.sectionLabel("Posters"))
        tmdb = ui.row("TMDB key", chevron = true, icon = R.drawable.ic_key) { askTmdb() }
        list.addView(ui.card(tmdb.view))

        list.addView(ui.sectionLabel("Other devices"))
        val sw = Switch(this).apply { isChecked = prefs.remoteAdmin }
        val remote = ui.row("Let them change posters", "", trailing = sw, icon = R.drawable.ic_users) { sw.toggle() }
        fun remoteText() = remote.setSummary(if (prefs.remoteAdmin) "On: anyone on your Wi-Fi can." else "Off: only this phone can.")
        sw.setOnCheckedChangeListener { _, on -> prefs.remoteAdmin = on; remoteText() }
        remoteText()
        list.addView(ui.card(remote.view))

        list.addView(ui.sectionLabel("Advanced"))
        port = ui.row("Port", chevron = true, icon = R.drawable.ic_wifi) { askPort() }
        list.addView(ui.card(port.view))

        list.addView(ui.sectionLabel("About"))
        val coffee = ui.row("Buy me a coffee", "Support LocalFlix on Ko-fi", icon = R.drawable.ic_coffee, trailing = ui.icon(R.drawable.ic_external)) { Links.open(this, Links.KOFI) }.view
        val source = ui.row("Made by Huerte", "Open source on GitHub", icon = R.drawable.ic_code, trailing = ui.icon(R.drawable.ic_external)) { Links.open(this, Links.GITHUB) }.view
        val about = ui.row("About LocalFlix", "Version $VERSION  ·  Credits and licences", chevron = true, icon = R.drawable.ic_info) { showCredits() }.view
        list.addView(ui.card(coffee, source, about))
        list.addView(android.view.View(this), LinearLayout.LayoutParams(1, ui.dp(24)))

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ui.topBar("Settings", back = { finish() }))
        root.addView(ScrollView(this).apply { addView(list, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        show()
    }

    private fun show() {
        folder.setSummary(Folders.label(prefs) ?: "None chosen")
        tmdb.setSummary(if (prefs.tmdbKey == null) "Not set. Posters still come from IMDb." else "Set")
        port.setSummary("${prefs.port}" + if (ServerService.State.running) "  ·  applies after you stop and start" else "")
    }

    @Deprecated("Fine for this screen")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (Folders.picked(this, prefs, requestCode, resultCode, data)) recreate()
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the "All files access" screen.
        if (wantAll && Folders.allFilesGranted()) { wantAll = false; Folders.useAllStorage(this, prefs); recreate() }
        show()
    }

    private var wantAll = false
    private fun useAll() {
        if (Folders.allFilesGranted()) { Folders.useAllStorage(this, prefs); recreate() }
        else { wantAll = true; Folders.askAllFiles(this) }
    }

    /** The full credits, out of the way until asked for. */
    private fun showCredits() {
        AlertDialog.Builder(this, R.style.Dialog).setTitle("LocalFlix Server $VERSION").setMessage(
            """
            Made by Huerte. Free software under the GNU GPL v3.

            SUBTITLES
            OpenSubtitles.com and SubSource.net

            POSTERS AND MOVIE DETAILS
            TMDB and IMDb. This product uses the TMDB API but is not endorsed or certified by TMDB.

            SOFTWARE INCLUDED
            FFmpeg (ffmpeg.org, GPL), converts videos a TV cannot play
            Subtitle auto-sync from ZPlayer (GPL), with earshot speech detection (MIT or Apache 2.0)
            NanoHTTPD (BSD), Kotlin and AndroidX (Apache 2.0)

            The full list is in NOTICE.md on GitHub.
            """.trimIndent())
            .setPositiveButton("Close", null).setNeutralButton("All credits") { _, _ -> Links.open(this, "${Links.GITHUB}/blob/main/NOTICE.md") }.show()
    }

    private fun input(hint: String, value: String, numeric: Boolean = false) = EditText(this).apply {
        setText(value); this.hint = hint; setSingleLine(); setTextColor(ui.color(R.color.text)); setHintTextColor(ui.color(R.color.muted))
        inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        setPadding(ui.dp(24), ui.dp(16), ui.dp(24), ui.dp(8))
    }

    private fun askTmdb() {
        val e = input("Paste your key", prefs.tmdbKey ?: "")
        AlertDialog.Builder(this, R.style.Dialog).setTitle("TMDB key").setMessage("Optional. A free personal key adds more poster choices. It stays on this phone.").setView(e)
            .setPositiveButton("Save") { _, _ -> prefs.tmdbKey = e.text.toString(); show() }
            .setNegativeButton("Cancel", null).setNeutralButton("Get a free key") { _, _ -> Links.open(this, Links.TMDB_KEY) }.show()
    }

    private fun askPort() {
        val e = input("8080", prefs.port.toString(), numeric = true)
        AlertDialog.Builder(this, R.style.Dialog).setTitle("Port").setView(e)
            .setPositiveButton("Save") { _, _ ->
                val p = e.text.toString().toIntOrNull()
                if (p == null || p !in 1024..65535) Toast.makeText(this, "Use a number from 1024 to 65535", Toast.LENGTH_LONG).show()
                else { prefs.port = p; show() }
            }.setNegativeButton("Cancel", null).show()
    }
}
