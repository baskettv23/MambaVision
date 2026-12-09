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

/** Una lista M3U guardada por el usuario. */
data class M3uList(val name: String, val url: String)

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
    var trailerPreview by mutableStateOf(true)
    var rdKey by mutableStateOf("")
    var tbKey by mutableStateOf("")
    var debrid by mutableStateOf("auto") // auto | rd | tb | off

    val myList = mutableStateListOf<Media>()
    val history = mutableStateListOf<WatchEntry>()
    val m3uLists = mutableStateListOf<M3uList>()
    /** Add-ons cuyos catálogos NO se enseñan en Inicio. */
    val addonsOffHome = mutableStateListOf<String>()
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
        trailerPreview = sp.getBoolean("trailerPreview", true)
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
        runCatching {
            val a = JSONArray(sp.getString("m3uLists", "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let { m3uLists += M3uList(it.optString("name"), it.optString("url")) }
        }
        runCatching {
            val a = JSONArray(sp.getString("addonsOffHome", "[]"))
            for (i in 0 until a.length()) addonsOffHome += a.optString(i)
        }
        val raw = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "mamba"
        val h = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            .joinToString("") { "%02X".format(it) }
        deviceId = "MBV-${h.substring(0, 4)}-${h.substring(4, 8)}"
    }

    /** Xtream o M3U configurado. */
    val xtreamOn get() = sourceType == "xtream" && xtHost.isNotBlank() && xtUser.isNotBlank()

    /** Todas las listas M3U: las de la pestaña Listas + la principal de Ajustes. */
    fun m3uUrls(): List<String> = (m3uLists.map { it.url } + listOfNotNull(m3uUrl.trim().takeIf { sourceType == "m3u" && it.isNotBlank() })).distinct()

    val hasSource get() = xtreamOn || m3uUrls().isNotEmpty()

    fun addM3u(l: M3uList) { m3uLists.removeAll { it.url == l.url }; m3uLists.add(l); saveM3u() }
    fun removeM3u(l: M3uList) { m3uLists.removeAll { it.url == l.url }; saveM3u() }
    private fun saveM3u() {
        val a = JSONArray(); m3uLists.forEach { a.put(JSONObject().put("name", it.name).put("url", it.url)) }
        sp.edit().putString("m3uLists", a.toString()).apply()
    }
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
            .putLong("accent", accent).putString("lang", lang).putInt("seek", seekSec).putBoolean("autoNext", autoNext).putBoolean("torrents", torrents).putBoolean("trailerPreview", trailerPreview)
            .putString("rdKey", rdKey.trim()).putString("tbKey", tbKey.trim()).putString("debrid", debrid).apply()
    }

    fun inList(m: Media) = myList.any { it.type == m.type && it.id == m.id }
    fun toggleList(m: Media) {
        val i = myList.indexOfFirst { it.type == m.type && it.id == m.id }
        if (i >= 0) myList.removeAt(i) else myList.add(0, m)
        saveList()
    }
    fun clearList() { myList.clear(); saveList() }

    fun onHome(url: String) = url !in addonsOffHome
    fun toggleHome(url: String) {
        if (url in addonsOffHome) addonsOffHome.remove(url) else addonsOffHome.add(url)
        sp.edit().putString("addonsOffHome", JSONArray(addonsOffHome.toList()).toString()).apply()
    }

    /** true solo la primera vez que se pregunta por esa clave (para hacer algo una sola vez). */
    fun once(key: String): Boolean {
        if (sp.getBoolean("once_$key", false)) return false
        sp.edit().putBoolean("once_$key", true).apply(); return true
    }
    fun forgetOnce(key: String) { sp.edit().remove("once_$key").apply() }

    // ---------- Pasar todo al TV ----------
    fun exportAll(): JSONObject = JSONObject()
        .put("tmdb", tmdbKey).put("srcType", sourceType).put("xtHost", xtHost).put("xtUser", xtUser).put("xtPass", xtPass)
        .put("m3u", m3uUrl).put("m3uLists", JSONArray().also { a -> m3uLists.forEach { a.put(JSONObject().put("name", it.name).put("url", it.url)) } }).put("quality", quality).put("accent", accent).put("lang", lang).put("seek", seekSec)
        .put("autoNext", autoNext).put("torrents", torrents).put("rdKey", rdKey).put("tbKey", tbKey).put("debrid", debrid)
        .put("addons", JSONArray().also { a -> addons.forEach { a.put(it.toJson()) } })
        .put("myList", JSONArray().also { a -> myList.forEach { a.put(it.toJson()) } })
        .put("history", JSONArray().also { a -> history.take(60).forEach { a.put(it.toJson()) } })
        .put("collections", com.baskettv23.mambavision.data.Collections.exportRaw())

    /** Aplica lo que llega del teléfono (solo los campos que vengan con valor). Llamar en el hilo principal. */
    fun importAll(o: JSONObject): List<String> {
        val done = mutableListOf<String>()
        fun str(k: String, set: (String) -> Unit) { o.optString(k).takeIf { o.has(k) && it.isNotBlank() }?.let { set(it.trim()); done += k } }
        str("tmdb") { tmdbKey = it }; str("srcType") { sourceType = it }; str("xtHost") { xtHost = it }
        str("xtUser") { xtUser = it }; str("xtPass") { xtPass = it }; str("m3u") { m3uUrl = it }
        str("quality") { quality = it }; str("lang") { lang = it }; str("rdKey") { rdKey = it }; str("tbKey") { tbKey = it }
        str("debrid") { debrid = it }
        if (o.has("accent")) accent = o.optLong("accent", accent)
        if (o.has("seek")) seekSec = o.optInt("seek", seekSec)
        if (o.has("autoNext")) autoNext = o.optBoolean("autoNext", autoNext)
        if (o.has("torrents")) torrents = o.optBoolean("torrents", torrents)
        o.optJSONArray("m3uLists")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { l -> if (l.optString("url").isNotBlank()) addM3u(M3uList(l.optString("name").ifBlank { "Lista" }, l.optString("url"))) }
            done += "listas M3U"
        }
        o.optString("m3uUrls").lines().map { it.trim() }.filter { it.startsWith("http") }.forEachIndexed { i, u ->
            addM3u(M3uList("Lista ${m3uLists.size + 1}", u)); if (i == 0) done += "listas M3U"
        }
        o.optJSONArray("addons")?.let { a ->
            for (i in 0 until a.length()) runCatching { val ad = Addon.from(a.getJSONObject(i)); addons.removeAll { it.url == ad.url }; addons.add(ad) }
            saveAddons(); done += "addons"
        }
        o.optString("collections").takeIf { it.startsWith("[") && it.length > 2 }?.let {
            com.baskettv23.mambavision.data.Collections.importRaw(it); done += "colecciones"
        }
        o.optJSONArray("myList")?.let { a ->
            for (i in 0 until a.length()) runCatching { val m = Media.from(a.getJSONObject(i)); if (!inList(m)) myList.add(m) }
            saveList(); done += "myList"
        }
        o.optJSONArray("history")?.let { a ->
            for (i in a.length() - 1 downTo 0) runCatching { val e = WatchEntry.from(a.getJSONObject(i)); if (entry(e.key) == null) history.add(e) }
            history.sortByDescending { it.updated }; saveHistory(); done += "history"
        }
        saveSettings()
        return done
    }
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
    fun saveHistory() {
        val a = JSONArray(); history.forEach { a.put(it.toJson()) }
        sp.edit().putString("history", a.toString()).apply()
    }
}
