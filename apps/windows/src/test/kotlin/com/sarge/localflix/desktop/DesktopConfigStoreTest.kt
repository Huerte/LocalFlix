package com.sarge.localflix.desktop

import com.sarge.localflix.desktop.platform.DesktopConfigStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DesktopConfigStoreTest {
    @Test
    fun persistsMultipleFoldersAndValidatesWebEdits() {
        val temp = Files.createTempDirectory("localflix-cfg").toFile()
        try {
            val dirA = File(temp, "FilmsA").apply { mkdirs() }
            val dirB = File(temp, "FilmsB").apply { mkdirs() }
            val cfgFile = File(temp, "config.json")

            val store = DesktopConfigStore(cfgFile)
            store.movieFolders = listOf(dirA.absolutePath, dirB.absolutePath)
            store.port = 9090
            store.tvMac = "AA:BB:CC:11:22:33"

            val reloaded = DesktopConfigStore(cfgFile)
            assertEquals(2, reloaded.validMovieDirectories().size)
            assertEquals(9090, reloaded.port)
            assertEquals("aa-bb-cc-11-22-33", reloaded.tvMac)
            assertTrue(reloaded.hasConfiguredFolder)

            assertNotNull(reloaded.updateFoldersFromWeb("C:/definitely_missing_folder_xyz", null))
            assertNull(reloaded.updateFoldersFromWeb(dirA.absolutePath, ""))
            assertEquals(listOf(dirA.absolutePath), reloaded.movieFolders)
        } finally {
            temp.deleteRecursively()
        }
    }
}

