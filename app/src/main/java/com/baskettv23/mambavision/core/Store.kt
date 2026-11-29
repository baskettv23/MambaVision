package com.baskettv23.mambavision.core

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.baskettv23.mambavision.data.Addon
import com.baskettv23.mambavision.data.Media
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Lo que estás viendo: película o episodio, con la posición para continuar. */
data class WatchEntry(
    val media: Media,
    val season: Int = 0,
    val episode: Int = 0,
    val epTitle: String = "",
    val url: String,
    val headers: String = "",
    val position: Long = 0,
    val duration: Long = 0,
    val updated: Long = System.currentTimeMillis(),
) {
    val key get() = if (media.type == "tv") "tv:${media.id}:$season:$episode" else "movie:${media.id}"
    val label get() = if (media.type == "tv") "T$season · E$episode" else ""
    val progress get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val finished get() = duration > 0 && position >= duration * 0.93

    fun toJson() = JSONObject().put("m", media.toJson()).put("s", season).put("e", episode).put("t", epTitle)
        .put("u", url).put("h", headers).put("p", position).put("d", duration).put("ts", updated)

    companion object {
        fun from(o: JSONObject) = WatchEntry(
            Media.from(o.getJSONObject("m")), o.optInt("s"), o.optInt("e"), o.optString("t"),
            o.optString("u"), o.optString("h"), o.optLong("p"), o.optLong("d"), o.optLong("ts"),
        )
    }
}

object Store {
    private lateinit var sp: SharedPreferences
    lateinit var deviceId: String; private set

    var tmdbKey by mutableStateOf("")
    var sourceType by mutableStateOf("xtream") // xtream | m3u
    var xtHost by mutableStateOf("")
    var xtUser by mutableStateOf("")
    var xtPass by mutableStateOf("")
    var m3uUrl by mutableStateOf("")
    var quality by mutableStateOf("Auto")
    var accent by mutableStateOf(0xFFE6B33EL)
    var lang by mutableStateOf("es-MX")
    var seekSec by mutableStateOf(10)
    var autoNext by mutableStateOf(true)
    var torrents by mutableStateOf(true)
    var rdKey by mutableStateOf("")
    var tbKey by mutableStateOf("")
    var debrid by mutableStateOf("auto") // auto | rd | tb | off

    val myList = mutableStateListOf<Media>()
    val history = mutableStateListOf<WatchEntry>()
    val addons = mutableStateListOf<Addon>()

    val qualities = listOf("Auto", "4K", "1080p", "720p")

    @SuppressLint("HardwareIds")
    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("mambavision", Context.MODE_PRIVATE)
        tmdbKey = sp.getString("tmdb", "") ?: ""
        sourceType = sp.getString("srcType", "xtream") ?: "xtream"
        xtHost = sp.getString("xtHost", "") ?: ""
        xtUser = sp.getString("xtUser", "") ?: ""
        xtPass = sp.getString("xtPass", "") ?: ""
        m3uUrl = sp.getString("m3u", "") ?: ""
        quality = sp.getString("quality", "Auto") ?: "Auto"
        accent = sp.getLong("accent", 0xFFE6B33EL)
        lang = sp.getString("lang", "es-MX") ?: "es-MX"
        seekSec = sp.getInt("seek", 10)
        autoNext = sp.getBoolean("autoNext", true)
        torrents = sp.getBoolean("torrents", true)
        rdKey = sp.getString("rdKey", "") ?: ""
        tbKey = sp.getString("tbKey", "") ?: ""
        debrid = sp.getString("debrid", "auto") ?: "auto"
        runCatching {
            val a = JSONArray(sp.getString("myList", "[]"))
            for (i in 0 until a.length()) myList += Media.from(a.getJSONObject(i))
        }
        runCatching {
            val a = JSONArray(sp.getString("history", "[]"))
            for (i in 0 until a.length()) history += WatchEntry.from(a.getJSONObject(i))
        }
        runCatching {
            val a = JSONArray(sp.getString("addons", "[]"))
            for (i in 0 until a.length()) addons += Addon.from(a.getJSONObject(i))
        }
        val raw = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "mamba"
        val h = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            .joinToString("") { "%02X".format(it) }
        deviceId = "MBV-${h.substring(0, 4)}-${h.substring(4, 8)}"
    }

    /** Xtream o M3U configurado. */
    val hasSource get() = if (sourceType == "m3u") m3uUrl.isNotBlank() else xtHost.isNotBlank() && xtUser.isNotBlank()
    val hasStreamAddons get() = addons.any { it.hasStreams }

    fun addAddon(a: Addon) {
        addons.removeAll { it.url == a.url }
        addons.add(a); saveAddons()
    }
    fun replaceAddon(a: Addon) {
        val i = addons.indexOfFirst { it.url == a.url }
        if (i >= 0 && addons[i] != a) { addons[i] = a; saveAddons() }
    }
    fun removeAddon(a: Addon) { addons.removeAll { it.url == a.url }; saveAddons() }
    fun moveAddon(a: Addon, up: Boolean) {
        val i = addons.indexOfFirst { it.url == a.url }; val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in addons.indices) return
        val t = addons[i]; addons[i] = addons[j]; addons[j] = t; saveAddons()
    }
    private fun saveAddons() {
        val a = JSONArray(); addons.forEach { a.put(it.toJson()) }
        sp.edit().putString("addons", a.toString()).apply()
    }

    fun saveSettings() {
        sp.edit().putString("tmdb", tmdbKey.trim()).putString("srcType", sourceType)
            .putString("xtHost", xtHost.trim()).putString("xtUser", xtUser.trim()).putString("xtPass", xtPass.trim())
            .putString("m3u", m3uUrl.trim()).putString("quality", quality)
            .putLong("accent", accent).putString("lang", lang).putInt("seek", seekSec).putBoolean("autoNext", autoNext).putBoolean("torrents", torrents)
            .putString("rdKey", rdKey.trim()).putString("tbKey", tbKey.trim()).putString("debrid", debrid).apply()
    }

    fun inList(m: Media) = myList.any { it.type == m.type && it.id == m.id }
    fun toggleList(m: Media) {
        val i = myList.indexOfFirst { it.type == m.type && it.id == m.id }
        if (i >= 0) myList.removeAt(i) else myList.add(0, m)
        saveList()
    }
    fun clearList() { myList.clear(); saveList() }
    private fun saveList() {
        val a = JSONArray(); myList.forEach { a.put(it.toJson()) }
        sp.edit().putString("myList", a.toString()).apply()
    }

    fun entry(key: String) = history.firstOrNull { it.key == key }

    /** Guarda o actualiza lo que se va a reproducir. En series deja solo el último episodio. */
    fun upsert(e: WatchEntry) {
        history.removeAll { it.key == e.key || (e.media.type == "tv" && it.media.type == "tv" && it.media.id == e.media.id) }
        history.add(0, e)
        while (history.size > 200) history.removeAt(history.size - 1)
        saveHistory()
    }

    fun progress(key: String, pos: Long, dur: Long) {
        val i = history.indexOfFirst { it.key == key }
        if (i < 0) return
        history[i] = history[i].copy(position = pos, duration = if (dur > 0) dur else history[i].duration, updated = System.currentTimeMillis())
        saveHistory()
    }

    fun clearHistory() { history.clear(); saveHistory() }
    private fun saveHistory() {
        val a = JSONArray(); history.forEach { a.put(it.toJson()) }
        sp.edit().putString("history", a.toString()).apply()
    }
}
