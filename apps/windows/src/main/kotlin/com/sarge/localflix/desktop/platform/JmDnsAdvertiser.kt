package com.sarge.localflix.desktop.platform

import com.sarge.localflix.core.domain.LOCALFLIX_VERSION
import com.sarge.localflix.core.network.LanNetwork
import java.io.Closeable
import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.ServiceInfo

/**
 * Publishes localflix.local via mDNS so iOS, macOS, Windows 10+, and modern browsers can connect without typing an IP.
 */
class JmDnsAdvertiser(private val port: Int) : Closeable {
    @Volatile
    private var jmdns: JmDNS? = null

    fun startAsync() {
        Thread({
            try {
                val primaryIp = LanNetwork.ipv4Addresses().firstOrNull() ?: return@Thread
                val addr = InetAddress.getByName(primaryIp)
                val instance = JmDNS.create(addr, "localflix")
                val props = mapOf("path" to "/", "app" to "LocalFlix", "version" to LOCALFLIX_VERSION)
                val service = ServiceInfo.create("_http._tcp.local.", "LocalFlix", port, 0, 0, props)
                instance.registerService(service)
                jmdns = instance
            } catch (_: Exception) {
                // Non-fatal: LAN IP and UDP discovery still operate when mDNS multicast is blocked.
            }
        }, "localflix-mdns").apply {
            isDaemon = true
            start()
        }
    }

    override fun close() {
        val current = jmdns ?: return
        jmdns = null
        Thread({
            runCatching {
                current.unregisterAllServices()
                current.close()
            }
        }, "localflix-mdns-stop").apply {
            isDaemon = true
            start()
        }
    }
}

