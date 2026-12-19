package com.sarge.localflix.server

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

object Links {
    const val KOFI = "https://ko-fi.com/huerte"
    const val GITHUB = "https://github.com/Huerte/LocalFlix"
    const val TMDB_KEY = "https://www.themoviedb.org/settings/api"
    const val TMDB = "https://www.themoviedb.org"

    fun open(ctx: Context, url: String) {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { Toast.makeText(ctx, "No browser found", Toast.LENGTH_SHORT).show() }
    }
}
