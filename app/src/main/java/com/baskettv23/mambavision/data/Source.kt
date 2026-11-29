package com.baskettv23.mambavision.data

import com.baskettv23.mambavision.core.Http
import com.baskettv23.mambavision.core.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.text.Normalizer

/** Un enlace reproducible encontrado en tu fuente. */
data class Playable(val name: String, val url: String, val headers: String = "")

/**
 * Busca la película o el episodio en la fuente del usuario:
 *  - Xtream Codes (VOD + series), o
 *  - Lista M3U con películas/series.
 */
object Source {
    private class XtItem(val id: Int, val name: String, val norm: String, val tmdb: Int?, val ext: String, val year: String)
    private class M3uItem(val name: String, val norm: String, val group: String, val url: String)

    private val lock = Mutex()
    private var loadedFor = ""
    private var xtVod: List<XtItem> = emptyList()
    private var xtSeries: List<XtItem> = emptyList()
    private var m3u: List<M3uItem> = emptyList()

    val movieCount get() = if (Store.sourceType == "m3u") m3u.count { !isEpisode(it.name) } else xtVod.size
    val seriesCount get() = if (Store.sourceType == "m3u") m3u.count { isEpisode(it.name) } else xtSeries.size

    private val epRx = Regex("""[Ss](\d{1,2})\s*[EeXx](\d{1,3})""")
    private val yearRx = Regex("""\b(19|20)\d{2}\b""")
    private fun isEpisode(s: String) = epRx.containsMatchIn(s)

    fun norm(s: String): String {
        var t = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        t = t.replace(Regex("""\[[^]]*]|\([^)]*\)"""), " ")
        // prefijos típicos: "LAT - ", "|ES| ", "4K: "
        t = t.replace(Regex("""^\s*(\|[^|]{1,8}\||[a-z0-9]{2,4}\s*[-:|])\s*"""), "")
        t = t.replace("&", " y ").replace(Regex("[^a-z0-9]+"), " ").trim().replace(Regex("\\s+"), " ")
        return t
    }

    private fun host(): String {
        var h = Store.xtHost.trim().trimEnd('/')
        if (!h.startsWith("http")) h = "http://$h"
        return h.removeSuffix("/player_api.php").removeSuffix("/get.php")
    }

    private fun api(action: String, extra: String = ""): String {
        val u = URLEncoder.encode(Store.xtUser.trim(), "UTF-8")
        val p = URLEncoder.encode(Store.xtPass.trim(), "UTF-8")
        return "${host()}/player_api.php?username=$u&password=$p&action=$action$extra"
    }

    private fun signature() = if (Store.sourceType == "m3u") "m3u|${Store.m3uUrl}" else "xt|${Store.xtHost}|${Store.xtUser}|${Store.xtPass}"

    /** Carga (o recarga) el índice de la fuente. Devuelve un resumen. */
    suspend fun load(force: Boolean = false): String = lock.withLock {
        if (!Store.hasSource) throw IllegalStateException("Configura tu fuente en Perfil")
        if (!force && loadedFor == signature()) return@withLock summary()
        withContext(Dispatchers.IO) {
            if (Store.sourceType == "m3u") loadM3u() else loadXtream()
        }
        loadedFor = signature()
        summary()
    }

    private fun summary() = "$movieCount películas · $seriesCount ${if (Store.sourceType == "m3u") "episodios" else "series"}"

    private suspend fun loadXtream() {
        val auth = Http.obj(api("").removeSuffix("&action="))
        val ui = auth.optJSONObject("user_info")
        if (ui == null || ui.optInt("auth", 1) == 0) throw IllegalStateException("Usuario o contraseña incorrectos")
        fun parse(a: org.json.JSONArray, idKey: String): List<XtItem> =
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o ->
                val n = o.optString("name")
                XtItem(
                    id = o.optInt(idKey),
                    name = n,
                    norm = norm(n),
                    tmdb = o.optString("tmdb").toIntOrNull() ?: o.optString("tmdb_id").toIntOrNull(),
                    ext = o.optString("container_extension").ifBlank { "mp4" },
                    year = yearRx.find(n)?.value ?: o.optString("year").take(4).ifBlank { o.optString("releaseDate").take(4) },
                )
            }
        xtVod = parse(Http.arr(api("get_vod_streams")), "stream_id")
        xtSeries = parse(Http.arr(api("get_series")), "series_id")
    }

    private suspend fun loadM3u() {
        val text = Http.text(Store.m3uUrl.trim())
        val out = ArrayList<M3uItem>()
        var name = ""; var group = ""
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF", true) -> {
                    name = line.substringAfterLast(",").trim()
                    if (name.isBlank()) name = Regex("""tvg-name="([^"]*)"""").find(line)?.groupValues?.get(1) ?: ""
                    group = Regex("""group-title="([^"]*)"""").find(line)?.groupValues?.get(1) ?: ""
                }
                line.isNotEmpty() && !line.startsWith("#") && name.isNotEmpty() -> {
                    out += M3uItem(name, norm(epRx.replace(name, " ")), group, line)
                    name = ""
                }
            }
        }
        m3u = out
    }

    private fun titles(m: Media) = listOf(m.title, m.originalTitle).filter { it.isNotBlank() }.map { norm(it) }.distinct()

    /** 3 = igual, 2 = empieza igual, 1 = contiene el título completo. */
    private fun score(itemNorm: String, wanted: List<String>): Int = wanted.maxOf { w ->
        val clean = itemNorm.replace(yearRx, "").trim().replace(Regex("\\s+"), " ")
        when {
            w.isEmpty() -> 0
            clean == w -> 3
            clean.startsWith("$w ") -> 2
            w.length >= 4 && " $clean ".contains(" $w ") -> 1
            else -> 0
        }
    }

    private fun yearOk(itemYear: String, y: String): Boolean {
        val a = itemYear.toIntOrNull() ?: return true
        val b = y.toIntOrNull() ?: return true
        return kotlin.math.abs(a - b) <= 1
    }

    private fun byQuality(list: List<Playable>): List<Playable> {
        val tags = when (Store.quality) {
            "4K" -> listOf("4k", "2160", "uhd")
            "1080p" -> listOf("1080", "fhd", "full hd")
            "720p" -> listOf("720", "hd")
            else -> return list
        }
        return list.sortedByDescending { p -> tags.any { p.name.lowercase().contains(it) } }
    }

    suspend fun findMovie(m: Media): List<Playable> {
        load()
        val wanted = titles(m)
        val res = if (Store.sourceType == "m3u") {
            m3u.filter { !isEpisode(it.name) }
                .map { it to score(it.norm, wanted) }
                .filter { (x, s) -> s > 0 && yearOk(yearRx.find(x.name)?.value ?: "", m.year) }
                .sortedByDescending { it.second }
                .map { Playable(it.first.name, it.first.url) }
        } else {
            val byId = xtVod.filter { it.tmdb == m.id }
            val pool = byId.ifEmpty {
                xtVod.map { it to score(it.norm, wanted) }
                    .filter { (x, s) -> s > 0 && yearOk(x.year, m.year) }
                    .sortedByDescending { it.second }.map { it.first }
            }
            val u = URLEncoder.encode(Store.xtUser.trim(), "UTF-8"); val p = URLEncoder.encode(Store.xtPass.trim(), "UTF-8")
            pool.map { Playable(it.name, "${host()}/movie/$u/$p/${it.id}.${it.ext}") }
        }
        return byQuality(res.distinctBy { it.url }.take(12))
    }

    suspend fun findEpisode(show: Media, season: Int, ep: Int): List<Playable> {
        load()
        val wanted = titles(show)
        val res = if (Store.sourceType == "m3u") {
            m3u.filter { item ->
                val mt = epRx.find(item.name) ?: return@filter false
                mt.groupValues[1].toInt() == season && mt.groupValues[2].toInt() == ep && score(item.norm, wanted) > 0
            }.map { Playable(it.name, it.url) }
        } else {
            val shows = xtSeries.filter { it.tmdb == show.id }.ifEmpty {
                xtSeries.map { it to score(it.norm, wanted) }.filter { it.second > 0 }
                    .sortedByDescending { it.second }.map { it.first }
            }.take(4)
            val u = URLEncoder.encode(Store.xtUser.trim(), "UTF-8"); val p = URLEncoder.encode(Store.xtPass.trim(), "UTF-8")
            shows.flatMap { s ->
                runCatching {
                    val info = Http.obj(api("get_series_info", "&series_id=${s.id}"))
                    val eps = info.optJSONObject("episodes")?.optJSONArray(season.toString())
                    if (eps == null) emptyList() else
                        (0 until eps.length()).map { eps.getJSONObject(it) }
                            .filter { it.optString("episode_num").toIntOrNull() == ep }
                            .map {
                                val ext = it.optString("container_extension").ifBlank { "mp4" }
                                Playable("${s.name} · ${it.optString("title")}", "${host()}/series/$u/$p/${it.optString("id")}.$ext")
                            }
                }.getOrDefault(emptyList())
            }
        }
        return byQuality(res.distinctBy { it.url }.take(12))
    }
}
