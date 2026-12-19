package com.sarge.localflix.desktop.platform

import com.sarge.localflix.core.domain.DISCOVERY_PORT
import com.sun.jna.Native
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Shell32
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.win32.StdCallLibrary
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Windows native OS integrations:
 * 1. SetThreadExecutionState sleep prevention while movies stream
 * 2. Windows Defender Firewall rule detection and one-click UAC elevation
 * 3. User-level Run-at-Startup registry toggle (no admin rights needed)
 * 4. Chromeless app-window launcher for the embedded web player
 */
object WindowsSystemIntegration {

    private interface WinKernel32 : StdCallLibrary {
        fun SetThreadExecutionState(esFlags: Int): Int

        companion object {
            const val ES_SYSTEM_REQUIRED = 0x00000001
            const val ES_CONTINUOUS = -0x80000000 // 0x80000000
        }
    }

    private val kernel32: WinKernel32? by lazy {
        if (!DesktopPaths.isWindows) null
        else runCatching { Native.load("kernel32", WinKernel32::class.java) }.getOrNull()
    }

    private const val RUN_REG_PATH = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val RUN_REG_NAME = "LocalFlix"

    fun setKeepSystemAwake(keepAwake: Boolean) {
        val k = kernel32 ?: return
        val flags = if (keepAwake) {
            WinKernel32.ES_CONTINUOUS or WinKernel32.ES_SYSTEM_REQUIRED
        } else {
            WinKernel32.ES_CONTINUOUS
        }
        runCatching { k.SetThreadExecutionState(flags) }
    }

    fun areFirewallRulesPresent(port: Int): Boolean {
        if (!DesktopPaths.isWindows) return true
        val tcpOk = checkNetshRule("LocalFlix $port")
        val udpOk = checkNetshRule("LocalFlix discovery")
        return tcpOk && udpOk
    }

    private fun checkNetshRule(ruleName: String): Boolean {
        val proc = runCatching {
            ProcessBuilder("netsh", "advfirewall", "firewall", "show", "rule", "name=$ruleName")
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        }.getOrNull() ?: return false
        return try {
            proc.inputStream.use { it.readBytes() }
            proc.waitFor(5, TimeUnit.SECONDS) && proc.exitValue() == 0
        } catch (_: Exception) {
            runCatching { proc.destroyForcibly() }
            false
        }
    }

    /** Triggers standard Windows UAC consent to open inbound TCP server port and UDP 50505 TV discovery. */
    fun requestFirewallElevation(port: Int): Boolean {
        if (!DesktopPaths.isWindows) return true
        val validPort = port.coerceIn(1024, 65535)
        val cmdArgs = "/c netsh advfirewall firewall add rule name=\"LocalFlix $validPort\" dir=in action=allow protocol=TCP localport=$validPort profile=any " +
            "& netsh advfirewall firewall add rule name=\"LocalFlix discovery\" dir=in action=allow protocol=UDP localport=$DISCOVERY_PORT profile=any"
        return try {
            val res = Shell32.INSTANCE.ShellExecute(null, "runas", "cmd.exe", cmdArgs, null, 0)
            res.toLong() > 32L
        } catch (_: Throwable) {
            false
        }
    }

    fun packagedExecutablePath(): File? {
        if (!DesktopPaths.isWindows) return null
        val cmd = ProcessHandle.current().info().command().orElse(null) ?: return null
        val exe = File(cmd)
        val lower = exe.name.lowercase()
        if (lower == "java.exe" || lower == "javaw.exe") return null
        return exe.takeIf { it.isFile }
    }

    fun isRunAtStartupSupported(): Boolean = packagedExecutablePath() != null

    fun isRunAtStartupEnabled(): Boolean {
        if (!DesktopPaths.isWindows) return false
        return runCatching {
            Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN_REG_PATH, RUN_REG_NAME)
        }.getOrDefault(false)
    }

    fun setRunAtStartup(enabled: Boolean): Boolean {
        val exe = packagedExecutablePath() ?: return false
        return runCatching {
            if (enabled) {
                Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, RUN_REG_PATH, RUN_REG_NAME, "\"${exe.absolutePath}\" --minimized")
            } else if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN_REG_PATH, RUN_REG_NAME)) {
                Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, RUN_REG_PATH, RUN_REG_NAME)
            }
            true
        }.getOrDefault(false)
    }

    /** Opens the web library in a dedicated chromeless desktop window when Edge/Chrome is present, or the default browser. */
    fun openWebPlayerWindow(url: String) {
        if (DesktopPaths.isWindows) {
            val browsers = listOfNotNull(
                System.getenv("ProgramFiles(x86)")?.let { File(it, "Microsoft/Edge/Application/msedge.exe") },
                System.getenv("ProgramFiles")?.let { File(it, "Microsoft/Edge/Application/msedge.exe") },
                System.getenv("ProgramFiles")?.let { File(it, "Google/Chrome/Application/chrome.exe") },
                System.getenv("LOCALAPPDATA")?.let { File(it, "Google/Chrome/Application/chrome.exe") },
            )
            val appBrowser = browsers.firstOrNull { it.isFile }
            if (appBrowser != null) {
                val launched = runCatching {
                    ProcessBuilder(appBrowser.absolutePath, "--app=$url").start()
                    true
                }.getOrDefault(false)
                if (launched) return
            }
        }
        openExternalUrl(url)
    }

    fun openExternalUrl(url: String) {
        runCatching {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(URI(url))
            }
        }
    }

    fun copyToClipboard(text: String) {
        runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        }
    }
}

