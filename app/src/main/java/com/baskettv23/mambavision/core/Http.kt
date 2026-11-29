package com.baskettv23.mambavision.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class HttpError(val code: Int, body: String) : IOException("HTTP $code: ${body.take(160)}")

object Http {
    const val UA = "MambaVision/1.0 (Android)"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun req(url: String, bearer: String? = null): Request.Builder =
        Request.Builder().url(url).header("User-Agent", UA).also {
            if (bearer != null) it.header("Authorization", "Bearer $bearer")
        }

    suspend fun text(url: String, bearer: String? = null): String = withContext(Dispatchers.IO) {
        client.newCall(req(url, bearer).get().build()).execute().use { r ->
            val b = r.body?.string() ?: ""
            if (!r.isSuccessful) throw HttpError(r.code, b)
            b
        }
    }

    suspend fun obj(url: String, bearer: String? = null): JSONObject = JSONObject(text(url, bearer))

    suspend fun arr(url: String): JSONArray {
        val t = text(url).trim()
        return if (t.startsWith("[")) JSONArray(t) else JSONArray()
    }
}
