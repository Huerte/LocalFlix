package com.sarge.localflix.desktop.ui

import java.awt.Window
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

/**
 * Native Windows Explorer folder and image file dialogs.
 */
object NativeFileDialogs {
    fun pickDirectory(parent: Window?, title: String, initialPath: String? = null): File? {
        val chooser = JFileChooser().apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isAcceptAllFileFilterUsed = false
            val start = initialPath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
            if (start != null) currentDirectory = if (start.isDirectory) start else start.parentFile
        }
        return if (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    fun pickImageFile(parent: Window?, title: String = "Choose poster image"): File? {
        val chooser = JFileChooser().apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.FILES_ONLY
            fileFilter = FileNameExtensionFilter("Images (JPG, PNG, WEBP)", "jpg", "jpeg", "png", "webp")
        }
        return if (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }
}

