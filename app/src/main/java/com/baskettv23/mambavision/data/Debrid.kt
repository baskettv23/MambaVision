package com.baskettv23.mambavision.data

import com.baskettv23.mambavision.core.Http
import com.baskettv23.mambavision.core.HttpError
import com.baskettv23.mambavision.core.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MultipartBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

/**
 * Real-Debrid y TorBox: convierten el torrent en un enlace directo (http)
 * que el reproductor abre al instante, sin usar el motor de torrents.
 */
object Debrid {
    private const val RD = "https://api.real-debrid.com/rest/1.0"
    private const val TB = "https://api.torbox.app/v1/api"
    private val videoExt = listOf("mkv", "mp4", "avi", "m4v", "mov", "webm", "ts", "wmv", "mpg", "mpeg")

    val active get() = Store.debrid != "off" && provider() != null

    /** Qué servicio usar según Ajustes. */
    fun provider(): String? = when (Store.debrid) {
        "rd" -> "rd".takeIf { Store.rdKey.isNotBlank() }
        "tb" -> "tb".takeIf { Store.tbKey.isNotBlank() }
        "off" -> null
        else -> when { Store.rdKey.isNotBlank() -> "rd"; Store.tbKey.isNotBlank() -> "tb"; else -> null }
    }

    fun label() = when (provider()) { "rd" -> "Real-Debrid"; "tb" -> "TorBox"; else -> "" }

    private fun hashOf(magnet: String) = Regex("btih:([0-9a-fA-F]{40})").find(magnet)?.groupValues?.get(1)?.lowercase()
    private fun idxOf(magnet: String) = Regex("[?&]mvidx=(\\d+)").find(magnet)?.groupValues?.get(1)?.toIntOrNull()
    private fun nameOf(magnet: String) = Regex("[?&]mvname=([^&]+)").find(magnet)?.groupValues?.get(1)?.let { URLDecoder.decode(it, "UTF-8") }
    fun clean(magnet: String) = magnet.replace(Regex("&mv(idx|name)=[^&]*"), "")
    private fun isVideo(n: String) = n.substringAfterLast('.').lowercase() in videoExt

    // ---------- HTTP ----------
    private suspend fun call(url: String, key: String, body: okhttp3.RequestBody? = null): String = withContext(Dispatchers.IO) {
        val b = Http.req(url, key)
        if (body != null) b.post(body)
        Http.client.newCall(b.build()).execute().use { r ->
            val t = r.body?.string() ?: ""
            if (!r.isSuccessful) {
                val msg = runCatching { JSONObject(t).let { it.optString("error").ifBlank { it.optString("detail") } } }.getOrNull()
                throw IllegalStateException(when (r.code) {
                    401, 403 -> "La API key no es válida o la cuenta no está activa"
                    else -> "Error ${r.code}${if (!msg.isNullOrBlank()) ": $msg" else ""}"
                })
            }
            t
        }
    }

    /** Valida la cuenta. Devuelve texto para mostrar. */
    suspend fun check(which: String): String = when (which) {
        "rd" -> {
            val u = JSONObject(call("$RD/user", Store.rdKey.trim()))
            "✅ ${u.optString("username")} · ${u.optString("type")} · vence ${u.optString("expiration").take(10)}"
        }
        else -> {
            val u = JSONObject(call("$TB/user/me", Store.tbKey.trim())).optJSONObject("data") ?: JSONObject()
            val plan = when (u.optInt("plan")) { 0 -> "Free"; 1 -> "Essential"; 2 -> "Pro"; 3 -> "Standard"; else -> "plan ${u.optInt("plan")}" }
            "✅ ${u.optString("email")} · $plan"
        }
    }

    /** Convierte el magnet en enlace directo. */
    /** Servicios con key puesta, el preferido primero. */
    fun available(): List<String> {
        val all = listOfNotNull("rd".takeIf { Store.rdKey.isNotBlank() }, "tb".takeIf { Store.tbKey.isNotBlank() })
        val first = provider()
        return if (first != null) listOf(first) + (all - first) else all
    }

    fun name(p: String) = if (p == "rd") "Real-Debrid" else "TorBox"

    suspend fun resolve(magnet: String, onStatus: (String) -> Unit): String = resolveWith(provider() ?: "", magnet, onStatus)

    suspend fun resolveWith(p: String, magnet: String, onStatus: (String) -> Unit): String = when (p) {
        "rd" -> realDebrid(magnet, onStatus)
        "tb" -> torBox(magnet, onStatus)
        else -> throw IllegalStateException("Configura Real-Debrid o TorBox en Ajustes")
    }

    // ---------- Real-Debrid ----------
    private suspend fun realDebrid(magnet: String, onStatus: (String) -> Unit): String {
        val key = Store.rdKey.trim()
        onStatus("Enviando a Real-Debrid…")
        val add = JSONObject(call("$RD/torrents/addMagnet", key, FormBody.Builder().add("magnet", clean(magnet)).build()))
        val id = add.getString("id")
        val wantIdx = idxOf(magnet); val wantName = nameOf(magnet)
        var selected = false
        val t0 = System.currentTimeMillis()
        while (true) {
            val info = JSONObject(call("$RD/torrents/info/$id", key))
            val status = info.optString("status")
            when (status) {
                "magnet_error", "error", "virus", "dead" -> throw IllegalStateException("Real-Debrid no pudo con este torrent ($status). Prueba otra versión.")
                "waiting_files_selection" -> if (!selected) {
                    val files = info.optJSONArray("files") ?: JSONArray()
                    val list = (0 until files.length()).map { files.getJSONObject(it) }
                    val pick = pickFile(list.map { Triple(it.optInt("id"), it.optString("path").substringAfterLast('/'), it.optLong("bytes")) },
                        wantIdx?.let { it + 1 }, wantName)
                    call("$RD/torrents/selectFiles/$id", key, FormBody.Builder().add("files", pick?.toString() ?: "all").build())
                    selected = true
                }
                "downloaded" -> {
                    val links = info.optJSONArray("links") ?: JSONArray()
                    if (links.length() == 0) throw IllegalStateException("Real-Debrid no dio enlaces")
                    onStatus("Preparando enlace…")
                    val un = JSONObject(call("$RD/unrestrict/link", key, FormBody.Builder().add("link", links.getString(0)).build()))
                    return un.getString("download")
                }
                else -> {
                    val p = info.optInt("progress"); val sp = info.optLong("speed") / 1024
                    onStatus(if (status == "downloading") "Real-Debrid lo está bajando: $p% · ${sp} KB/s\n(no estaba en caché)" else "Real-Debrid: $status…")
                }
            }
            if (System.currentTimeMillis() - t0 > 10 * 60_000) throw IllegalStateException("Real-Debrid se está tardando. Prueba otra versión (las de caché abren al instante).")
            delay(2000)
        }
    }

    // ---------- TorBox ----------
    private suspend fun torBox(magnet: String, onStatus: (String) -> Unit): String {
        val key = Store.tbKey.trim()
        val hash = hashOf(magnet) ?: throw IllegalStateException("Enlace magnet no válido")
        onStatus("Enviando a TorBox…")
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("magnet", clean(magnet)).build()
        val created = JSONObject(call("$TB/torrents/createtorrent", key, body))
        val data = created.optJSONObject("data")
        var id = data?.optInt("torrent_id", -1) ?: -1
        val wantIdx = idxOf(magnet); val wantName = nameOf(magnet)
        val t0 = System.currentTimeMillis()
        while (true) {
            val t = if (id >= 0) JSONObject(call("$TB/torrents/mylist?id=$id&bypass_cache=true", key)).optJSONObject("data")
            else {
                val arr = JSONObject(call("$TB/torrents/mylist?bypass_cache=true", key)).optJSONArray("data") ?: JSONArray()
                (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { it.optString("hash").lowercase() == hash }?.also { id = it.optInt("id") }
            }
            if (t != null) {
                val ready = t.optBoolean("download_present") || t.optBoolean("download_finished")
                val files = t.optJSONArray("files") ?: JSONArray()
                if (ready && files.length() > 0) {
                    val list = (0 until files.length()).map { files.getJSONObject(it) }
                    val fid = pickFile(list.map { Triple(it.optInt("id"), it.optString("short_name").ifBlank { it.optString("name").substringAfterLast('/') }, it.optLong("size")) },
                        wantIdx, wantName) ?: list.first().optInt("id")
                    onStatus("Preparando enlace…")
                    val dl = JSONObject(call("$TB/torrents/requestdl?token=$key&torrent_id=$id&file_id=$fid&redirect=false", key))
                    return dl.optString("data").ifBlank { throw IllegalStateException("TorBox no dio enlace") }
                }
                val state = t.optString("download_state")
                if (state.contains("error", true) || state.contains("stalled (no seeds)", true))
                    throw IllegalStateException("TorBox: $state. Prueba otra versión.")
                onStatus("TorBox lo está bajando: ${(t.optDouble("progress", 0.0) * 100).toInt()}% · ${t.optLong("download_speed") / 1024} KB/s\n(no estaba en caché)")
            } else onStatus("TorBox: preparando…")
            if (System.currentTimeMillis() - t0 > 10 * 60_000) throw IllegalStateException("TorBox se está tardando. Prueba otra versión (las de caché abren al instante).")
            delay(2000)
        }
    }

    /** Escoge el archivo: por índice del add-on, por nombre, o el video más grande. */
    private fun pickFile(files: List<Triple<Int, String, Long>>, wantId: Int?, wantName: String?): Int? {
        if (files.isEmpty()) return null
        if (wantName != null) files.firstOrNull { it.second.equals(wantName, true) }?.let { return it.first }
        if (wantId != null) files.firstOrNull { it.first == wantId && isVideo(it.second) }?.let { return it.first }
        return (files.filter { isVideo(it.second) }.ifEmpty { files }).maxByOrNull { it.third }?.first
    }
}
