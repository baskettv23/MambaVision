package com.baskettv23.mambavision.data

import com.baskettv23.mambavision.core.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo

/**
 * Saca el enlace directo del video de un tráiler de YouTube (como NewPipe)
 * para reproducirlo con nuestro propio reproductor, sin WebView.
 */
object YouTube {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

    /** video = enlace del video; audio = enlace del audio aparte (si el video viene sin sonido). */
    data class Streams(val video: String, val audio: String?)

    private val cache = HashMap<String, Streams?>()
    @Volatile private var ready = false

    private object Dl : Downloader() {
        override fun execute(request: Request): Response {
            val body = request.dataToSend()?.toRequestBody()
            val b = okhttp3.Request.Builder().url(request.url()).method(request.httpMethod(), body).header("User-Agent", UA)
            request.headers().forEach { (k, vs) -> b.removeHeader(k); vs.forEach { v -> b.addHeader(k, v) } }
            Http.client.newCall(b.build()).execute().use { r ->
                if (r.code == 429) throw ReCaptchaException("reCaptcha", request.url())
                return Response(r.code, r.message, r.headers.toMultimap(), r.body?.string(), r.request.url.toString())
            }
        }
    }

    private fun init() {
        if (ready) return
        synchronized(this) { if (!ready) { NewPipe.init(Dl, Localization("es", "US")); ready = true } }
    }

    suspend fun streams(key: String): Streams? = withContext(Dispatchers.IO) {
        cache[key]?.let { return@withContext it }
        val s = runCatching {
            init()
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$key")
            val prog = { d: DeliveryMethod -> d == DeliveryMethod.PROGRESSIVE_HTTP }
            // mejor: video hasta 720p (sin audio) + audio aparte; si no, el video con sonido (360p)
            val videoOnly = info.videoOnlyStreams.filter { prog(it.deliveryMethod) && it.isUrl && it.height in 1..720 && it.format?.name?.contains("MPEG", true) == true }
                .maxByOrNull { it.height }
            val audio = info.audioStreams.filter { prog(it.deliveryMethod) && it.isUrl && it.format?.name?.contains("m4a", true) == true }
                .maxByOrNull { it.averageBitrate }
            val muxed = info.videoStreams.filter { prog(it.deliveryMethod) && it.isUrl }.maxByOrNull { it.height }
            when {
                videoOnly != null && audio != null -> Streams(videoOnly.content, audio.content)
                muxed != null -> Streams(muxed.content, null)
                info.hlsUrl.isNotBlank() -> Streams(info.hlsUrl, null)
                else -> null
            }
        }.getOrNull()
        cache[key] = s
        s
    }
}
