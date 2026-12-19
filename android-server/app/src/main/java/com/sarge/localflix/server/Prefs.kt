package com.sarge.localflix.server

import android.content.Context
import android.net.Uri

/** Small wrapper around SharedPreferences. The chosen movie folder is a SAF tree address, never a file path. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("localflix", Context.MODE_PRIVATE)

    var moviesTree: Uri?
        get() = sp.getString("movies_tree", null)?.let(Uri::parse)
        set(v) = sp.edit().putString("movies_tree", v?.toString()).apply()

    /** Alternative to the picker: a real path (needs "All files access"). Lets people use the storage root, which the picker refuses. */
    var moviesPath: String?
        get() = sp.getString("movies_path", null)?.takeIf { it.isNotBlank() }
        set(v) = sp.edit().putString("movies_path", v).apply()

    /** Free TMDB key (optional). Gives more poster matches in the picker. */
    var tmdbKey: String?
        get() = sp.getString("tmdb_key", null)?.takeIf { it.isNotBlank() }
        set(v) = sp.edit().putString("tmdb_key", v?.trim()).apply()

    /** Let other devices (a PC, a tablet) change posters. Off by default: only this phone can. */
    var remoteAdmin: Boolean
        get() = sp.getBoolean("remote_admin", false)
        set(v) = sp.edit().putBoolean("remote_admin", v).apply()

    var port: Int
        get() = sp.getInt("port", 8080)
        set(v) = sp.edit().putInt("port", v).apply()
}
