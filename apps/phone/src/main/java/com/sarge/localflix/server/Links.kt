package com.sarge.localflix.server

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.sarge.localflix.core.domain.BrandLinks

object Links {
    const val KOFI = BrandLinks.KOFI
    const val GITHUB = BrandLinks.GITHUB
    const val TMDB_KEY = BrandLinks.TMDB_KEY
    const val TMDB = BrandLinks.TMDB

    fun open(ctx: Context, url: String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(ctx, "No browser found", Toast.LENGTH_SHORT).show()
        }
    }
}
