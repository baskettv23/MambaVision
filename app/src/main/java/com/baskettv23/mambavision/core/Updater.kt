package com.baskettv23.mambavision.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.core.content.FileProvider
import com.baskettv23.mambavision.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

object Updater {
    const val REPO = "baskettv23/MambaVision"

    data class Release(val version: String, val apkUrl: String, val shaUrl: String?)

    private fun cmp(a: String, b: String): Int {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /** Versión nueva si la hay; null si estás al día. */
    suspend fun check(): Release? {
        val o = Http.obj("https://api.github.com/repos/$REPO/releases/latest")
        val v = o.optString("tag_name").removePrefix("v")
        val assets = o.optJSONArray("assets") ?: return null
        val list = (0 until assets.length()).map { assets.getJSONObject(it) }
        val apk = list.firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
        val sha = list.firstOrNull { it.optString("name").endsWith(".sha256") }
        return if (cmp(v, BuildConfig.VERSION_NAME) > 0)
            Release(v, apk.getString("browser_download_url"), sha?.optString("browser_download_url")) else null
    }

    suspend fun install(ctx: Context, r: Release, onProgress: (Int) -> Unit) {
        val f = File(ctx.cacheDir, "update.apk")
        withContext(Dispatchers.IO) {
            Http.client.newCall(Http.req(r.apkUrl).build()).execute().use { resp ->
                if (!resp.isSuccessful) throw HttpError(resp.code, "")
                val body = resp.body ?: throw IllegalStateException("Descarga vacía")
                val len = body.contentLength()
                val md = MessageDigest.getInstance("SHA-256")
                f.outputStream().use { o ->
                    val inp = body.byteStream(); val buf = ByteArray(64 * 1024); var got = 0L
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        o.write(buf, 0, n); md.update(buf, 0, n); got += n
                        if (len > 0) onProgress((got * 100 / len).toInt())
                    }
                }
                val hash = md.digest().joinToString("") { "%02x".format(it) }
                if (r.shaUrl != null) {
                    val expected = Http.text(r.shaUrl).trim().take(64).lowercase()
                    if (expected != hash) { f.delete(); throw IllegalStateException("La descarga llegó dañada, intenta otra vez") }
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            throw IllegalStateException("Permite instalar apps de esta fuente y vuelve a intentar")
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
