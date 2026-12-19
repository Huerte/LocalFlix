package com.sarge.localflix.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.sarge.localflix.core.domain.DISCOVERY_PORT
import com.sarge.localflix.core.domain.LOCALFLIX_VERSION
import com.sarge.localflix.core.http.LocalFlixHttpServer
import com.sarge.localflix.core.network.LanNetwork
import com.sarge.localflix.core.network.UdpDiscoveryResponder
import com.sarge.localflix.core.service.LibraryCatalog
import com.sarge.localflix.core.service.PosterRepository
import com.sarge.localflix.core.service.ProgressStore

const val VERSION = LOCALFLIX_VERSION

/** Runs the shared Kotlin HTTP server, UDP TV discovery responder, and Android wake locks. */
class ServerService : Service() {
    private var server: LocalFlixHttpServer? = null
    private var discovery: UdpDiscoveryResponder? = null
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
        val storage = AndroidStorageAdapter(contentResolver, prefs)
        val catalog = LibraryCatalog(storage, filesDir)
        val legacyCustom = getSharedPreferences("posters_custom", Context.MODE_PRIVATE).all
            .filterValues { it == true }
            .keys
        val posters = PosterRepository(
            dataDir = filesDir,
            cacheDir = cacheDir,
            catalog = catalog,
            storage = storage,
            imageCodec = AndroidImageCodec(),
            videoInspector = AndroidVideoInspector(this),
            initialCustomIds = legacyCustom,
            tmdbKey = { prefs.tmdbKey },
        )
        val progress = ProgressStore(filesDir)
        val assets = AndroidAssetAdapter(this)

        try {
            server = LocalFlixHttpServer(
                port = port,
                config = prefs,
                storage = storage,
                catalog = catalog,
                posters = posters,
                progressStore = progress,
                assets = assets,
                transcoder = PhoneFfmpeg.transcoder(this, port),
            ).also { it.start(300_000, false) }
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
            State.withSubs = try { server?.withSubtitlesCount() ?: 0 } catch (_: Exception) { 0 }
            State.movies = try { server?.movieCount() ?: 0 } catch (_: Exception) { 0 }
        }.start()

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "localflix:server").apply { acquire() }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "localflix:wifi").apply { acquire() }
        multicast = wm.createMulticastLock("localflix:discovery").apply { acquire() }
        discovery = UdpDiscoveryResponder(port, Build.MODEL, DISCOVERY_PORT).also { it.start() }
    }

    override fun onDestroy() {
        State.running = false
        server?.stop()
        server = null
        discovery?.close()
        discovery = null
        wake?.let { if (it.isHeld) it.release() }
        wifi?.let { if (it.isHeld) it.release() }
        multicast?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("server", "Server status", NotificationManager.IMPORTANCE_LOW))
        }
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
        @Volatile var movies = -1
    }

    companion object {
        const val ACTION_STOP = "com.sarge.localflix.server.STOP"

        fun start(ctx: Context) {
            val i = Intent(ctx, ServerService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) = ctx.startService(Intent(ctx, ServerService::class.java).setAction(ACTION_STOP))

        fun addresses(): List<String> = LanNetwork.ipv4Addresses()
    }
}
