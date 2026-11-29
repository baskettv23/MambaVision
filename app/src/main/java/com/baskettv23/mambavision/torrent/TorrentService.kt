package com.baskettv23.mambavision.torrent

import android.app.Service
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
                TorrentEngine.begin(this, intent.getStringExtra("magnet") ?: return START_NOT_STICKY, intent.getLongExtra("token", 0L))
            }.onFailure { Crash.save(this, "torrent", it) }
            ACTION_STOP -> TorrentEngine.stop(intent.getLongExtra("token", 0L))
        }
        return START_NOT_STICKY
    }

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
