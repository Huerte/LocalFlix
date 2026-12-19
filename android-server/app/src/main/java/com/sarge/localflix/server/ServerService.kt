package com.sarge.localflix.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.NetworkInterface

/** Runs the HTTP server and the "who is the server?" answer for the TV app, and keeps the phone awake. */
class ServerService : Service() {
    private var server: LocalFlixServer? = null
    private var discovery: DatagramSocket? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var multicast: WifiManager.MulticastLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(1, notification())
        if (server == null) start()
        return START_STICKY
    }

    private fun start() {
        val prefs = Prefs(this)
        val port = prefs.port
        try {
            server = LocalFlixServer(this, prefs, port).also { it.start(300_000, false) }
        } catch (e: Exception) {
            State.error = "Could not start on port $port: ${e.message}"
            stopSelf()
            return
        }
        State.error = null
        State.running = true
        State.port = port
        State.movies = -1
        State.withSubs = 0
        Thread {
            State.withSubs = try { server?.withSubtitles() ?: 0 } catch (_: Exception) { 0 }
            State.movies = try { server?.movieCount() ?: 0 } catch (_: Exception) { 0 }
        }.start()

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "localflix:server").apply { acquire() }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "localflix:wifi").apply { acquire() }
        multicast = wm.createMulticastLock("localflix:discovery").apply { acquire() }
        startDiscovery(port)
    }

    private fun startDiscovery(port: Int) {
        Thread {
            try {
                val s = DatagramSocket(null).apply { reuseAddress = true; bind(java.net.InetSocketAddress(DISCOVERY_PORT)) }
                discovery = s
                val buf = ByteArray(256)
                while (!s.isClosed) {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    if (String(p.data, 0, p.length).trim() == "LOCALFLIX_DISCOVER") {
                        val reply = JSONObject().put("app", "LocalFlix").put("port", port).put("name", Build.MODEL).toString().toByteArray()
                        s.send(DatagramPacket(reply, reply.size, p.address, p.port))
                    }
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true }.start()
    }

    override fun onDestroy() {
        State.running = false
        server?.stop()
        server = null
        discovery?.close()
        wake?.let { if (it.isHeld) it.release() }
        wifi?.let { if (it.isHeld) it.release() }
        multicast?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("server", "Server status", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ServerService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val ip = addresses().firstOrNull()
        return Notification.Builder(this, "server")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("LocalFlix is running")
            .setContentText(if (ip != null) "Open http://$ip:${Prefs(this).port} on your TV" else "Connect to Wi-Fi or turn on the hotspot")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .setOngoing(true)
            .build()
    }

    object State {
        @Volatile var running = false
        @Volatile var port = 8080
        @Volatile var error: String? = null
        @Volatile var withSubs = 0
        @Volatile var movies = -1   // -1 = still counting
    }

    companion object {
        const val ACTION_STOP = "com.sarge.localflix.server.STOP"
        const val DISCOVERY_PORT = 50505

        fun start(ctx: Context) {
            val i = Intent(ctx, ServerService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) = ctx.startService(Intent(ctx, ServerService::class.java).setAction(ACTION_STOP))

        /** Wi-Fi and hotspot addresses of this phone, the ones other devices can reach. */
        fun addresses(): List<String> = try {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
                .filter { it.isSiteLocalAddress }.map { it.hostAddress!! }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
