package com.sarge.localflix.desktop.platform

import java.io.Closeable
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class LanNeighbor(val ip: String, val mac: String)

data class HomeNetworkSnapshot(
    val ssids: List<String>,
    val gatewayIp: String?,
    val gatewayMac: String,
    val ownIp: String?,
)

/**
 * Pure Kotlin port of server/tv_monitor.py.
 * Watches the current Wi-Fi / router gateway MAC and pings/ARPs the user's TV while running in the background.
 * Starts sharing automatically when at home and the TV turns on; stops sharing if the TV leaves for ~2 minutes
 * (never stopping a server that the user started manually).
 */
class TvPresenceMonitor(
    private val config: DesktopConfigStore,
    private val isServerRunning: () -> Boolean,
    private val onAutoStartRequested: () -> Boolean,
    private val onAutoStopRequested: () -> Unit,
) : Closeable {

    @Volatile
    private var running = false
    @Volatile
    private var startedByMonitor = false
    @Volatile
    private var worker: Thread? = null
    private var lastSweepMs = 0L

    fun start() {
        if (!DesktopPaths.isWindows || running) return
        running = true
        worker = Thread({ loop() }, "localflix-tv-monitor").apply {
            isDaemon = true
            start()
        }
    }

    fun notifyManualStart() {
        startedByMonitor = false
    }

    fun notifyManualStop() {
        startedByMonitor = false
    }

    override fun close() {
        running = false
        worker?.interrupt()
        worker = null
    }

    private fun loop() {
        var missingCount = 0
        while (running && !Thread.currentThread().isInterrupted) {
            try {
                if (config.tvAutoStartEnabled && config.hasConfiguredFolder) {
                    val atHome = isAtHome()
                    val tvOnline = atHome && isTvPresent()
                    if (tvOnline) {
                        missingCount = 0
                        if (!isServerRunning()) {
                            if (onAutoStartRequested()) {
                                startedByMonitor = true
                            }
                        }
                    } else if (startedByMonitor && isServerRunning()) {
                        missingCount++
                        if (missingCount >= STOP_MISS_LIMIT) {
                            startedByMonitor = false
                            missingCount = 0
                            onAutoStopRequested()
                        }
                    } else {
                        missingCount = 0
                    }
                } else {
                    missingCount = 0
                }
                Thread.sleep(POLL_INTERVAL_MS)
            } catch (_: InterruptedException) {
                break
            } catch (_: Exception) {
                // Keep monitoring across transient network adapter resets.
            }
        }
    }

    fun isAtHome(): Boolean {
        val homeSsids = config.homeSsids.map { it.lowercase(Locale.ROOT) }
        val homeGws = config.homeGatewayMacs
        if (homeSsids.isEmpty() && homeGws.isEmpty()) return false
        val snap = detectCurrentNetwork()
        if (homeSsids.isNotEmpty() && snap.ssids.none { it.lowercase(Locale.ROOT) in homeSsids }) return false
        if (homeGws.isNotEmpty() && snap.gatewayMac !in homeGws) return false
        return true
    }

    fun isTvPresent(): Boolean {
        val ip = config.tvIp
        val mac = config.tvMac
        if (ip.isEmpty() && mac.isEmpty()) return false

        if (ip.isNotEmpty() && pingHost(ip, 700)) {
            val seenMac = readArpTable()[ip].orEmpty()
            if (mac.isEmpty() || seenMac == mac) return true
        }
        if (mac.isEmpty()) return false

        for (attempt in 0..1) {
            for ((foundIp, foundMac) in readArpTable()) {
                if (foundMac == mac && pingHost(foundIp, 700)) {
                    if (foundIp != ip) config.tvIp = foundIp
                    return true
                }
            }
            val now = System.currentTimeMillis()
            if (attempt == 0 && now - lastSweepMs >= SWEEP_GAP_MS) {
                lastSweepMs = now
                sweepSubnet()
            } else {
                break
            }
        }
        return false
    }

    companion object {
        private const val POLL_INTERVAL_MS = 30_000L
        private const val SWEEP_GAP_MS = 120_000L
        private const val STOP_MISS_LIMIT = 4

        private val SSID_REGEX = Regex("^\\s*SSID\\s*:\\s*(.+?)\\s*$", RegexOption.MULTILINE)
        private val ARP_REGEX = Regex("^\\s*(\\d+\\.\\d+\\.\\d+\\.\\d+)\\s+([0-9a-fA-F]{2}(?:-[0-9a-fA-F]{2}){5})\\s+\\w+", RegexOption.MULTILINE)
        private val ROUTE_REGEX = Regex("^\\s*0\\.0\\.0\\.0\\s+0\\.0\\.0\\.0\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)\\s+(\\d+)", RegexOption.MULTILINE)

        fun normalizeMac(raw: String?): String {
            val hex = raw.orEmpty().replace(Regex("[^0-9a-fA-F]"), "").lowercase(Locale.ROOT)
            if (hex.length != 12) return ""
            return (0 until 12 step 2).joinToString("-") { hex.substring(it, it + 2) }
        }

        fun parseSsids(netshOutput: String): List<String> =
            SSID_REGEX.findAll(netshOutput).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()

        fun parseArp(arpOutput: String): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            for (m in ARP_REGEX.findAll(arpOutput)) {
                val ip = m.groupValues[1]
                val mac = normalizeMac(m.groupValues[2])
                val firstOctet = ip.substringBefore('.').toIntOrNull() ?: 255
                if (firstOctet >= 224 || mac.isEmpty() || mac == "ff-ff-ff-ff-ff-ff" || mac.startsWith("01-00-5e")) continue
                out[ip] = mac
            }
            return out
        }

        fun parseDefaultRoute(routeOutput: String): Pair<String?, String?> {
            var bestMetric = Int.MAX_VALUE
            var bestPair: Pair<String?, String?> = null to null
            for (m in ROUTE_REGEX.findAll(routeOutput)) {
                val metric = m.groupValues[3].toIntOrNull() ?: continue
                if (metric < bestMetric) {
                    bestMetric = metric
                    bestPair = m.groupValues[1] to m.groupValues[2]
                }
            }
            return bestPair
        }

        fun detectCurrentNetwork(): HomeNetworkSnapshot {
            if (!DesktopPaths.isWindows) return HomeNetworkSnapshot(emptyList(), null, "", null)
            val ssids = parseSsids(runCommand(listOf("netsh", "wlan", "show", "interfaces"), 5))
            val (gw, own) = parseDefaultRoute(runCommand(listOf("route", "print", "-4", "0.0.0.0"), 5))
            var gwMac = ""
            if (gw != null) {
                gwMac = readArpTable()[gw].orEmpty()
                if (gwMac.isEmpty()) {
                    pingHost(gw, 500)
                    gwMac = readArpTable()[gw].orEmpty()
                }
            }
            return HomeNetworkSnapshot(ssids, gw, gwMac, own)
        }

        fun discoverNeighbors(sweepFirst: Boolean = false): List<LanNeighbor> {
            if (!DesktopPaths.isWindows) return emptyList()
            if (sweepFirst) sweepSubnet()
            val (gw, own) = parseDefaultRoute(runCommand(listOf("route", "print", "-4", "0.0.0.0"), 5))
            return readArpTable()
                .filterKeys { it != gw && it != own && !it.endsWith(".255") }
                .map { (ip, mac) -> LanNeighbor(ip, mac) }
                .sortedBy { it.ip.substringAfterLast('.').toIntOrNull() ?: 999 }
        }

        private fun readArpTable(): Map<String, String> =
            parseArp(runCommand(listOf("arp", "-a"), 5))

        private fun pingHost(ip: String, waitMs: Int): Boolean {
            val out = runCommand(listOf("ping", "-n", "1", "-w", waitMs.toString(), ip), 4)
            return "TTL=" in out.uppercase(Locale.ROOT)
        }

        private fun sweepSubnet() {
            val (_, own) = parseDefaultRoute(runCommand(listOf("route", "print", "-4", "0.0.0.0"), 5))
            val prefix = own?.substringBeforeLast('.') ?: return
            val pool = Executors.newFixedThreadPool(24)
            try {
                val futures = (1..254).map { host -> pool.submit { pingHost("$prefix.$host", 250) } }
                futures.forEach { runCatching { it.get(3, TimeUnit.SECONDS) } }
            } finally {
                pool.shutdownNow()
            }
        }

        private fun runCommand(cmd: List<String>, timeoutSec: Long): String {
            val proc = runCatching {
                ProcessBuilder(cmd)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
            }.getOrNull() ?: return ""
            return try {
                val bytes = proc.inputStream.use { it.readBytes() }
                if (proc.waitFor(timeoutSec, TimeUnit.SECONDS)) String(bytes, Charsets.UTF_8) else ""
            } catch (_: Exception) {
                runCatching { proc.destroyForcibly() }
                ""
            }
        }
    }
}

