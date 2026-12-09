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
    // Se abre la página del reproductor de YouTube directamente (sin iframe), a pantalla completa
    // de la ventanita y con "Referer": sin eso YouTube deja el reproductor en negro.
    val url = "https://www.youtube.com/embed/$key?autoplay=1&mute=0&controls=0&rel=0&playsinline=1" +
        "&modestbranding=1&iv_load_policy=3&fs=0&enablejsapi=1&origin=https://www.mambavision.app"
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                isFocusable = false; isFocusableInTouchMode = false   // el control sigue en los pósters
                setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                // algunos WebView de TV se identifican raro y YouTube no da video: usa el de Chrome en Android
                settings.userAgentString = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                webChromeClient = WebChromeClient()
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun onPageFinished(view: WebView, u: String?) {
                        // por si el navegador bloqueó el sonido: arrancar el video y quitar el silencio
                        view.evaluateJavascript(
                            "(function(){var v=document.querySelector('video');if(v){v.muted=false;v.play();}" +
                                "setTimeout(function(){var b=document.querySelector('.ytp-large-play-button');if(b)b.click();var v2=document.querySelector('video');if(v2){v2.muted=false;v2.play();}},1500);})()", null)
                    }
                }
                setBackgroundColor(android.graphics.Color.BLACK)
                loadUrl(url, mapOf("Referer" to "https://www.mambavision.app/"))
            }
        },
        onRelease = { it.stopLoading(); it.loadUrl("about:blank"); it.destroy() },
    )
}
