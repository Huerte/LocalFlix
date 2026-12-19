package com.sarge.localflix.server

import android.content.Context
import android.net.Uri
import com.sarge.localflix.core.domain.ServerConfigPort

/** Android SharedPreferences implementation of ServerConfigPort, preserving all existing preference keys. */
class Prefs(context: Context) : ServerConfigPort {
    private val sp = context.getSharedPreferences("localflix", Context.MODE_PRIVATE)

    var moviesTree: Uri?
        get() = sp.getString("movies_tree", null)?.let(Uri::parse)
        set(v) = sp.edit().putString("movies_tree", v?.toString()).apply()

    var moviesPath: String?
        get() = sp.getString("movies_path", null)?.takeIf { it.isNotBlank() }
        set(v) = sp.edit().putString("movies_path", v).apply()

    override var tmdbKey: String?
        get() = sp.getString("tmdb_key", null)?.takeIf { it.isNotBlank() }
        set(v) = sp.edit().putString("tmdb_key", v?.trim()).apply()

    override var remoteAdmin: Boolean
        get() = sp.getBoolean("remote_admin", false)
        set(v) = sp.edit().putBoolean("remote_admin", v).apply()

    override var port: Int
        get() = sp.getInt("port", 8080)
        set(v) = sp.edit().putInt("port", v).apply()

    override val hasConfiguredFolder: Boolean
        get() = moviesTree != null || moviesPath != null

    override val moviesDirDisplay: String = ""
    override val subtitleDirDisplay: String = ""
    override val canEditFoldersFromWeb: Boolean = false

    override fun updateFoldersFromWeb(moviesDir: String?, subtitleDir: String?): String =
        "Change the movie folder from the LocalFlix app on this phone."
}
