package com.baskettv23.mambavision.ui

import android.annotation.SuppressLint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.baskettv23.mambavision.core.Store
import com.baskettv23.mambavision.data.Media
import com.baskettv23.mambavision.data.Tmdb
import kotlinx.coroutines.delay

/**
 * Tráiler al pararte encima de un póster con el control (se puede apagar en Ajustes).
 * Tras 1.5 s sobre el mismo póster aparece una ventanita con el tráiler; al moverte se cierra.
 */
object TrailerPreview {
    var focused by mutableStateOf<Media?>(null)
    private val keys = HashMap<String, String?>()

    fun onFocus(m: Media, has: Boolean) {
        if (has) focused = m else if (focused?.id == m.id && focused?.type == m.type) focused = null
    }

    suspend fun key(m: Media): String? {
        val k = "${m.type}${m.id}"
        if (keys.containsKey(k)) return keys[k]
        val v = runCatching { Tmdb.details(m).trailerKey }.getOrNull()
        keys[k] = v
        return v
    }
}

@Composable
fun TrailerPreviewOverlay() {
    val m = TrailerPreview.focused
    var playing by remember { mutableStateOf<Pair<Media, String>?>(null) }
    LaunchedEffect(m, Store.trailerPreview) {
        playing = null
        if (m == null || !Store.trailerPreview) return@LaunchedEffect
        delay(1500)
        val k = TrailerPreview.key(m) ?: return@LaunchedEffect
        if (TrailerPreview.focused == m) playing = m to k
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        AnimatedVisibility(playing != null, enter = fadeIn(), exit = fadeOut()) {
            val p = playing ?: return@AnimatedVisibility
            Column(Modifier.padding(top = 12.dp, end = 20.dp).width(520.dp).clip(RoundedCornerShape(16.dp))
                .background(Color(0xF0080B12)).border(2.dp, C.gold, RoundedCornerShape(16.dp))) {
                key(p.second) { YouTube(p.second, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) }
                Text(p.first.title, color = C.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
    }
}

/** Reproduce el tráiler con ExoPlayer (TextureView: se ve bien dentro de la ventanita redondeada). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun YouTube(key: String, modifier: Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var failed by remember { mutableStateOf(false) }
    val player = remember {
        androidx.media3.exoplayer.ExoPlayer.Builder(ctx).build().apply { playWhenReady = true; volume = 1f }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(key) {
        val st = com.baskettv23.mambavision.data.YouTube.streams(key)
        if (st == null) { failed = true; return@LaunchedEffect }
        val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(com.baskettv23.mambavision.core.Http.client)
            .setUserAgent(com.baskettv23.mambavision.data.YouTube.UA)
        val f = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(http)
        val v = f.createMediaSource(androidx.media3.common.MediaItem.fromUri(st.video))
        val src = if (st.audio != null)
            androidx.media3.exoplayer.source.MergingMediaSource(v, f.createMediaSource(androidx.media3.common.MediaItem.fromUri(st.audio)))
        else v
        player.setMediaSource(src); player.prepare()
    }
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(factory = { c -> android.view.TextureView(c).also { player.setVideoTextureView(it) } }, modifier = Modifier.fillMaxSize())
        if (failed) Text("Tráiler no disponible", color = C.muted, fontSize = 13.sp)
    }
}
