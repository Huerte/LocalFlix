package com.sarge.localflix.core.network

import com.sarge.localflix.core.domain.DISCOVERY_PORT
import org.json.JSONObject
import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.Collections

/**
 * Discovers real LAN IPv4 addresses (placing virtual adapters last) and answers Android TV UDP discovery broadcasts.
 */
object LanNetwork {
    private val VIRTUAL_PREFIXES = listOf("192.168.56.", "192.168.81.", "192.168.222.", "172.16.", "172.17.", "172.18.", "172.19.", "172.20.")
    private val VIRTUAL_ADAPTER_WORDS = listOf("virtual", "vmware", "vbox", "wsl", "hyper-v", "vethernet", "docker", "tailscale", "tun", "tap")

    fun ipv4Addresses(): List<String> {
        val primary = ArrayList<String>()
        val secondary = ArrayList<String>()
        val interfaces = runCatching { Collections.list(NetworkInterface.getNetworkInterfaces()) }.getOrDefault(emptyList())
        for (ni in interfaces) {
            val up = runCatching { ni.isUp && !ni.isLoopback }.getOrDefault(false)
            if (!up) continue
            val adapterLabel = (ni.name.orEmpty() + " " + ni.displayName.orEmpty()).lowercase()
            val looksVirtualAdapter = VIRTUAL_ADAPTER_WORDS.any { it in adapterLabel }
            for (addr in Collections.list(ni.inetAddresses)) {
                if (addr !is Inet4Address || addr.isLoopbackAddress || addr.isLinkLocalAddress) continue
                val host = addr.hostAddress ?: continue
                if (looksVirtualAdapter || VIRTUAL_PREFIXES.any { host.startsWith(it) }) {
                    secondary += host
                } else {
                    primary += host
                }
            }
        }
        return (primary + secondary).distinct()
    }
}

class UdpDiscoveryResponder(
    private val serverPort: Int,
    private val deviceName: String,
    private val discoveryPort: Int = DISCOVERY_PORT,
) : Closeable {
    @Volatile
    private var socket: DatagramSocket? = null

    fun start() {
        if (socket != null) return
        Thread({
            try {
                val s = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(discoveryPort))
                }
                socket = s
                val buf = ByteArray(256)
                while (!s.isClosed) {
                    val pkt = DatagramPacket(buf, buf.size)
                    s.receive(pkt)
                    if (String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim() == "LOCALFLIX_DISCOVER") {
                        val reply = JSONObject()
                            .put("app", "LocalFlix")
                            .put("port", serverPort)
                            .put("name", deviceName)
                            .toString()
                            .toByteArray(Charsets.UTF_8)
                        s.send(DatagramPacket(reply, reply.size, pkt.address, pkt.port))
                    }
                }
            } catch (_: Exception) {
                // Socket closed during shutdown or port already bound by another instance.
            }
        }, "localflix-udp-discovery").apply {
            isDaemon = true
            start()
        }
    }

    override fun close() {
        runCatching { socket?.close() }
        socket = null
    }
}

