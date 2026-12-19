package com.sarge.localflix.desktop.platform

import com.sarge.localflix.core.domain.StaticAssetPort
import java.io.File
import java.io.InputStream

/**
 * Loads the shared web player assets (/static/...) from bundled JAR resources,
 * with a fallback to the repo's web/ folder when running from an IDE working directory.
 */
class DesktopAssetAdapter : StaticAssetPort {
    override fun openAsset(relativePath: String): InputStream? {
        val clean = relativePath.trimStart('/')
        DesktopAssetAdapter::class.java.classLoader.getResourceAsStream(clean)?.let { return it }
        val inWeb = clean.removePrefix("static/")
        val devFallbacks = listOf(
            File("../../web", inWeb),
            File("web", inWeb),
        )
        return devFallbacks.firstOrNull { it.isFile }?.let { runCatching { it.inputStream() }.getOrNull() }
    }
}

