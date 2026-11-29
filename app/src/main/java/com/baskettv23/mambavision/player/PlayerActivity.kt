package com.baskettv23.mambavision.player

import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.baskettv23.mambavision.core.Http
import com.baskettv23.mambavision.core.Store

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private var key = ""
    private var mode = 0
    private var isTorrent = false
    private var torrentToken = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val url = intent.getStringExtra("url") ?: return finish()
        val title = intent.getStringExtra("title") ?: ""
        key = intent.getStringExtra("key") ?: ""

        view = PlayerView(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            setShowNextButton(false); setShowPreviousButton(false)
            setShowSubtitleButton(true)
            controllerShowTimeoutMs = 3500
            setFullscreenButtonClickListener {
                mode = (mode + 1) % 3
                this.resizeMode = listOf(AspectRatioFrameLayout.RESIZE_MODE_FIT, AspectRatioFrameLayout.RESIZE_MODE_ZOOM, AspectRatioFrameLayout.RESIZE_MODE_FILL)[mode]
                Toast.makeText(context, listOf("Ajustar", "Zoom", "Estirar")[mode], Toast.LENGTH_SHORT).show()
            }
        }
        val torrent = intent.getBooleanExtra("torrent", false)
        val root = android.widget.FrameLayout(this)
        root.addView(view)
        if (torrent) {
            val tv = android.widget.TextView(this).apply {
                setTextColor(android.graphics.Color.WHITE); textSize = 12f
                setBackgroundColor(0x88000000.toInt()); setPadding(18, 8, 18, 8)
            }
            root.addView(tv, android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.END).apply { setMargins(0, 24, 24, 0) })
            val statusUrl = "http://127.0.0.1:${com.baskettv23.mambavision.torrent.TorrentEngine.PORT}/status"
            Thread {
                while (!isFinishing && !isDestroyed) {
                    val s = runCatching { org.json.JSONObject(java.net.URL(statusUrl).readText()).optString("stats") }.getOrDefault("motor sin respuesta")
                    runOnUiThread { tv.text = "🧲 $s" }
                    Thread.sleep(1000)
                }
            }.apply { isDaemon = true }.start()
        }
        isTorrent = torrent
        torrentToken = intent.getLongExtra("torrentToken", 0L)
        setContentView(root)
        view.isFocusable = true
        view.requestFocus()

        val headers = runCatching {
            val o = org.json.JSONObject(intent.getStringExtra("headers") ?: "")
            o.keys().asSequence().associateWith { o.optString(it) }
        }.getOrDefault(emptyMap())
        val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: Http.UA
        val http = DefaultHttpDataSource.Factory().setUserAgent(ua).setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers.filterKeys { !it.equals("User-Agent", true) })
            .setConnectTimeoutMs(20000).setReadTimeoutMs(if (isTorrent) 300000 else 30000)
        val p = ExoPlayer.Builder(this).setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(http))
            .setSeekBackIncrementMs(Store.seekSec * 1000L).setSeekForwardIncrementMs(Store.seekSec * 1000L).build()
        player = p
        view.player = p

        val item = MediaItem.Builder().setUri(url).setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
        if (url.contains(".m3u8", true)) item.setMimeType(MimeTypes.APPLICATION_M3U8)
        p.setMediaItem(item.build())
        val start = Store.entry(key)?.position ?: 0L
        if (start > 5000) p.seekTo(start - 3000)
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(this@PlayerActivity, "No se pudo reproducir: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    save(); finish()
                    if (Store.autoNext && key.startsWith("tv:")) onEnded?.invoke(key)
                }
            }
        })
        p.playWhenReady = true
        p.prepare()
        if (title.isNotBlank()) Toast.makeText(this, title, Toast.LENGTH_SHORT).show()
    }

    companion object {
        /** Lo pone PlayController para pasar al siguiente episodio. */
        var onEnded: ((String) -> Unit)? = null
    }

    /** Control remoto: ◀ ▶ saltan, OK pausa/muestra controles, botones multimedia. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val p = player
        if (p != null && event.action == android.view.KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, android.view.KeyEvent.KEYCODE_MEDIA_PLAY, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    p.playWhenReady = !p.playWhenReady; view.showController(); return true
                }
                android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { p.seekForward(); view.showController(); return true }
                android.view.KeyEvent.KEYCODE_MEDIA_REWIND -> { p.seekBack(); view.showController(); return true }
            }
            if (!view.isControllerFullyVisible) {
                when (event.keyCode) {
                    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { p.seekBack(); view.showController(); return true }
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { p.seekForward(); view.showController(); return true }
                    android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER -> {
                        p.playWhenReady = !p.playWhenReady; view.showController(); return true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN -> { view.showController(); return true }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun save() {
        val p = player ?: return
        if (key.isNotEmpty() && p.duration > 0) Store.progress(key, p.currentPosition, p.duration)
    }

    override fun onPause() { super.onPause(); save(); player?.pause() }

    override fun onDestroy() {
        save()
        player?.release(); player = null
        if (isTorrent) com.baskettv23.mambavision.torrent.TorrentService.stop(this, torrentToken)
        super.onDestroy()
    }
}
