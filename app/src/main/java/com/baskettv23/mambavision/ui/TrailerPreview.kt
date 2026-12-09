package com.baskettv23.mambavision.ui

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTube(key: String, modifier: Modifier) {
    val html = """<html><body style="margin:0;background:#000"><iframe width="100%" height="100%" frameborder="0"
        allow="autoplay; encrypted-media" src="https://www.youtube.com/embed/$key?autoplay=1&controls=0&rel=0&playsinline=1&modestbranding=1&iv_load_policy=3&origin=https://mambavision.app"></iframe></body></html>"""
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                isFocusable = false; isFocusableInTouchMode = false   // el control sigue en los pósters
                settings.javaScriptEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.domStorageEnabled = true
                webChromeClient = WebChromeClient()
                setBackgroundColor(android.graphics.Color.BLACK)
                loadDataWithBaseURL("https://mambavision.app", html, "text/html", "utf-8", null)
            }
        },
        onRelease = { it.stopLoading(); it.loadUrl("about:blank"); it.destroy() },
    )
}
