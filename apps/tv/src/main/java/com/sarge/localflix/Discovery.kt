package com.sarge.localflix

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlin.coroutines.coroutineContext

/** A LocalFlix server that answered the discovery broadcast. */
data class FoundServer(val url: String, val name: String)

/**
 * Finds the laptop automatically.
 *
 * The server (the Windows app, the phone app, or the Python server) listens on UDP port 50505. We send the text
 * LOCALFLIX_DISCOVER and it answers the sender with {"app":"LocalFlix","port":8080,"name":"<pc>"}.
 * The server's address is simply the address the answer came from.
 *
 * Broadcasts alone are not reliable: many routers, Wi-Fi power saving and Wi-Fi/Ethernet bridges drop them.
 * So we ALSO send the same message straight to every address on our own network (a "sweep", about 254 tiny
 * packets). A direct packet is never filtered like a broadcast, so the server is found either way.
 */
@OptIn(ExperimentalCoroutinesApi::class)
object Discovery {
    private const val PORT = 50505
    private const val MESSAGE = "LOCALFLIX_DISCOVER"
    private const val TOTAL_MS = 3000L      // how long we wait for an answer
    private const val RESEND_MS = 700L      // UDP can be lost, so ask again a few times

    suspend fun find(context: Context): FoundServer? = withContext(Dispatchers.IO) {
        // Many Android TVs drop broadcast/multicast packets unless an app holds this lock.
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = try {
            wifi?.createMulticastLock("localflix-discovery")?.apply { setReferenceCounted(false); acquire() }
        } catch (e: Exception) {
            null
        }
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 300
                val targets = broadcastTargets() + sweepTargets()
                val data = MESSAGE.toByteArray()
                val buf = ByteArray(512)
                val end = System.currentTimeMillis() + TOTAL_MS
                var lastSend = 0L
                while (System.currentTimeMillis() < end) {
                    coroutineContext.ensureActive()        // stop quickly when the user presses Retry/Back
                    val now = System.currentTimeMillis()
                    if (now - lastSend >= RESEND_MS) {
                        lastSend = now
                        for (t in targets) {
                            try { socket.send(DatagramPacket(data, data.size, t, PORT)) } catch (e: Exception) { /* try the next one */ }
                        }
                    }
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        socket.receive(p)
                        val json = JSONObject(String(p.data, 0, p.length))
                        if (json.optString("app") == "LocalFlix") {
                            val port = json.optInt("port", 8080)
                            return@withContext FoundServer("http://${p.address.hostAddress}:$port", json.optString("name"))
                        }
                    } catch (e: SocketTimeoutException) {
                        // nothing yet, loop again
                    } catch (e: Exception) {
                        // not our JSON, ignore
                    }
                }
            }
            null
        } catch (e: Exception) {
            null
        } finally {
            try { lock?.release() } catch (e: Exception) { /* already released */ }
        }
    }

    /**
     * Second way to find the laptop, for when the UDP answer never arrives (Windows firewall, router client isolation
     * of broadcasts ...). We simply knock on the web port of every address on our network at once; the first one that
     * accepts a connection AND passes [confirm] (it really is LocalFlix) wins.
     * A few seconds at most on a home network.
     */
    suspend fun findByTcp(port: Int, confirm: suspend (String) -> Boolean): FoundServer? = coroutineScope {
        val hosts = sweepTargets()
        if (hosts.isEmpty()) return@coroutineScope null
        val result = CompletableDeferred<FoundServer?>()
        val left = AtomicInteger(hosts.size)
        val pool = Dispatchers.IO.limitedParallelism(48)
        val jobs = hosts.map { host ->
            launch(pool) {
                var hit = false
                try {
                    Socket().use { s ->
                        s.connect(InetSocketAddress(host, port), 900)
                        hit = true
                    }
                } catch (e: Exception) {
                    // closed or silent: not the laptop
                }
                val url = "http://${host.hostAddress}:$port"
                if (hit && confirm(url)) result.complete(FoundServer(url, ""))
                else if (left.decrementAndGet() == 0) result.complete(null)
            }
        }
        val r = result.await()
        jobs.forEach { it.cancel() }
        r
    }

    /** "http://192.168.1." for the network we are on, so a typed address only needs its last number. */
    fun networkHint(): String {
        val first = sweepTargets().firstOrNull() ?: return "http://"
        val o = first.address
        return "http://${o[0].toInt() and 0xFF}.${o[1].toInt() and 0xFF}.${o[2].toInt() and 0xFF}."
    }

    /**
     * Every other address on our own IPv4 network(s). Networks bigger than a /24 are cut to the /24 around us,
     * so this is never more than 254 addresses per network.
     */
    private fun sweepTargets(): List<InetAddress> {
        val out = LinkedHashSet<InetAddress>()
        try {
            for (nic in NetworkInterface.getNetworkInterfaces()) {
                if (!nic.isUp || nic.isLoopback) continue
                for (ia in nic.interfaceAddresses) {
                    val me = ia.address as? Inet4Address ?: continue
                    if (me.isLinkLocalAddress) continue
                    val prefix = ia.networkPrefixLength.toInt().coerceIn(24, 30)
                    val mask = (-1 shl (32 - prefix))
                    val ip = me.address.fold(0) { acc, byte -> (acc shl 8) or (byte.toInt() and 0xFF) }
                    val network = ip and mask
                    val last = network or mask.inv()
                    for (host in (network + 1) until last) {
                        if (host == ip) continue
                        val octets = byteArrayOf((host ushr 24).toByte(), (host ushr 16).toByte(), (host ushr 8).toByte(), host.toByte())
                        out.add(InetAddress.getByAddress(octets))
                    }
                }
            }
        } catch (e: Exception) {
            // keep whatever we have
        }
        return out.toList()
    }

    /** 255.255.255.255 plus the directed broadcast address of every active IPv4 network (Wi-Fi or Ethernet). */
    private fun broadcastTargets(): List<InetAddress> {
        val out = LinkedHashSet<InetAddress>()
        try {
            out.add(InetAddress.getByName("255.255.255.255"))
            for (nic in NetworkInterface.getNetworkInterfaces()) {
                if (!nic.isUp || nic.isLoopback) continue
                for (ia in nic.interfaceAddresses) {
                    val b = ia.broadcast
                    if (b is Inet4Address) out.add(b)
                }
            }
        } catch (e: Exception) {
            // keep whatever we have
        }
        return out.toList()
    }
}
