package com.baskettv23.mambavision.torrent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.os.Build
import android.os.PowerManager
import android.content.Context
import android.content.Intent
import android.os.IBinder

/** Servicio en proceso aparte (":torrent") que maneja el motor de torrents. */
class TorrentService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e -> Crash.save(this, "torrent", e); prev?.uncaughtException(t, e) }
        runCatching { TorrentEngine.ensureServer() }.onFailure { Crash.save(this, "torrent", it) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> runCatching {
                goForeground()
                TorrentEngine.begin(this, intent.getStringExtra("magnet") ?: return START_NOT_STICKY, intent.getLongExtra("token", 0L))
            }.onFailure { Crash.save(this, "torrent", it) }
            ACTION_STOP -> {
                TorrentEngine.stop(intent.getLongExtra("token", 0L))
                if (TorrentEngine.idle) { runCatching { wake?.release() }; wake = null; stopForeground(true); stopSelf() }
            }
        }
        return START_NOT_STICKY
    }

    private var wake: PowerManager.WakeLock? = null

    /** En primer plano (con notificación) para que Android no mate el motor mientras descarga. */
    private fun goForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel("torrent") == null)
            nm.createNotificationChannel(NotificationChannel("torrent", "Torrents", NotificationManager.IMPORTANCE_LOW))
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "torrent") else @Suppress("DEPRECATION") Notification.Builder(this)
        val n = b.setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("MambaVision")
            .setContentText("Reproduciendo torrent")
            .setOngoing(true)
            .build()
        startForeground(7, n)
        if (wake == null) runCatching {
            wake = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mambavision:torrent").apply { acquire(4 * 60 * 60 * 1000L) }
        }
    }

    override fun onDestroy() { runCatching { wake?.release() }; super.onDestroy() }

    companion object {
        const val ACTION_START = "mambavision.torrent.START"
        const val ACTION_STOP = "mambavision.torrent.STOP"

        fun start(ctx: Context, magnet: String, token: Long) {
            ctx.startService(Intent(ctx, TorrentService::class.java).setAction(ACTION_START).putExtra("magnet", magnet).putExtra("token", token))
        }

        fun stop(ctx: Context, token: Long) {
            runCatching { ctx.startService(Intent(ctx, TorrentService::class.java).setAction(ACTION_STOP).putExtra("token", token)) }
        }
    }
}
