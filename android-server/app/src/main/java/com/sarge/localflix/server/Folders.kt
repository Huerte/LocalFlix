package com.sarge.localflix.server

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings

/** Choosing where the movies are. Used by both screens. */
object Folders {
    const val PICK = 7

    /** What to show as the current folder, or null when none is chosen. */
    fun label(prefs: Prefs): String? {
        if (prefs.moviesPath != null) return "All storage"
        val tree = prefs.moviesTree ?: return null
        return DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifEmpty { "All storage" }
    }

    fun pick(a: Activity) = a.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK)

    /** Call from onActivityResult. Returns true when a new folder was saved. */
    fun picked(a: Activity, prefs: Prefs, requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        val uri: Uri = data?.data ?: return false
        if (requestCode != PICK || resultCode != Activity.RESULT_OK) return false
        a.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        prefs.moviesTree = uri
        prefs.moviesPath = null
        if (ServerService.State.running) ServerService.stop(a)   // starts again from the new folder when the user presses start
        return true
    }

    fun allFilesGranted() = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

    /** Android 11+ will not let a picker choose the top of the storage. This asks for the "all files" permission instead. */
    fun askAllFiles(a: Activity) {
        try {
            a.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${a.packageName}")))
        } catch (_: Exception) {
            a.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    fun useAllStorage(a: Activity, prefs: Prefs) {
        prefs.moviesTree = null
        prefs.moviesPath = Environment.getExternalStorageDirectory().absolutePath
        if (ServerService.State.running) ServerService.stop(a)
    }
}
