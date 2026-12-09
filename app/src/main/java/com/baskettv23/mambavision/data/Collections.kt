package com.baskettv23.mambavision.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import com.baskettv23.mambavision.core.Http
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Colecciones al estilo Nuvio (el .json de "Collections" en nuvio): cada colección tiene carpetas
 * y cada carpeta junta uno o varios catálogos de TMDB (discover con filtros). Salen como filas en Inicio.
 */
data class ColSource(val type: String, val sortBy: String, val filters: JSONObject)
data class ColFolder(val id: String, val title: String, val sources: List<ColSource>)
data class Collection(val id: String, val title: String, val folders: List<ColFolder>)

object Collections {
    private lateinit var sp: SharedPreferences
    val list = mutableStateListOf<Collection>()
    private val cache = HashMap<String, List<Media>>()

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("mambavision_collections", Context.MODE_PRIVATE)
        runCatching { list += parse(sp.getString("raw", "[]") ?: "[]") }
    }

    /** Texto del .json o dirección (http…) donde está. Devuelve cuántas colecciones se añadieron. */
    suspend fun import(textOrUrl: String): Int {
        val t = textOrUrl.trim()
        val text = if (t.startsWith("http", true)) Http.text(t) else t
        val news = parse(text)
        if (news.isEmpty()) throw IllegalArgumentException("Ese archivo no tiene colecciones (¿es un add-on? Esos van arriba)")
        news.forEach { n -> list.removeAll { it.id == n.id }; list.add(n) }
        save(); cache.clear()
        return news.size
    }

    fun remove(c: Collection) { list.removeAll { it.id == c.id }; save() }

    // ---------- editar las filas de una colección ----------
    private fun update(c: Collection, change: (MutableList<ColFolder>) -> Unit) {
        val i = list.indexOfFirst { it.id == c.id }; if (i < 0) return
        val f = list[i].folders.toMutableList(); change(f)
        list[i] = list[i].copy(folders = f); save()
    }
    fun removeFolder(c: Collection, idx: Int) = update(c) { if (idx in it.indices) it.removeAt(idx) }
    fun moveFolder(c: Collection, idx: Int, up: Boolean) = update(c) {
        val j = if (up) idx - 1 else idx + 1
        if (idx in it.indices && j in it.indices) { val t = it[idx]; it[idx] = it[j]; it[j] = t }
    }
    fun renameFolder(c: Collection, idx: Int, title: String) = update(c) { if (idx in it.indices && title.isNotBlank()) it[idx] = it[idx].copy(title = title.trim()) }
    fun moveCollection(c: Collection, up: Boolean) {
        val i = list.indexOfFirst { it.id == c.id }; val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in list.indices) return
        val t = list[i]; list[i] = list[j]; list[j] = t; save()
    }
    fun clear() { list.clear(); save(); cache.clear() }

    /** Para "Pasar al TV". */
    fun exportRaw(): String = sp.getString("raw", "[]") ?: "[]"
    fun importRaw(raw: String) { runCatching { val p = parse(raw); list.clear(); list += p; save(); cache.clear() } }

    private fun save() {
        val a = JSONArray()
        list.forEach { c ->
            a.put(JSONObject().put("id", c.id).put("title", c.title).put("folders", JSONArray().also { fa ->
                c.folders.forEach { f ->
                    fa.put(JSONObject().put("id", f.id).put("title", f.title).put("sources", JSONArray().also { sa ->
                        f.sources.forEach { s -> sa.put(JSONObject().put("type", s.type).put("sortBy", s.sortBy).put("provider", "tmdb").put("filters", s.filters)) }
                    }))
                }
            }))
        }
        sp.edit().putString("raw", a.toString()).apply()
    }

    private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k).trim()

    fun parse(text: String): List<Collection> {
        val t = text.trim()
        val arr = when {
            t.startsWith("[") -> JSONArray(t)
            t.startsWith("{") -> JSONObject(t).let { o -> o.optJSONArray("collections") ?: if (o.has("folders")) JSONArray().put(o) else JSONArray() }
            else -> JSONArray()
        }
        return (0 until arr.length()).mapNotNull { i ->
            val c = arr.optJSONObject(i) ?: return@mapNotNull null
            val folders = c.optJSONArray("folders") ?: return@mapNotNull null
            val fs = (0 until folders.length()).mapNotNull { j ->
                val f = folders.optJSONObject(j) ?: return@mapNotNull null
                val srcs = f.optJSONArray("sources") ?: JSONArray()
                val ss = (0 until srcs.length()).mapNotNull { k ->
                    val s = srcs.optJSONObject(k) ?: return@mapNotNull null
                    if (s.str("provider").let { it.isNotEmpty() && !it.equals("tmdb", true) }) return@mapNotNull null
                    val filters = s.optJSONObject("filters") ?: JSONObject()
                    val sort = s.str("sortBy").ifEmpty { "popularity.desc" }
                    val type = when (s.str("type").lowercase()) {
                        "movie", "movies" -> "movie"
                        "tv", "series", "show", "shows" -> "tv"
                        else -> if (sort.startsWith("first_air_date") || filters.str("withNetworks").isNotEmpty()) "tv" else "movie"
                    }
                    ColSource(type, sort, filters)
                }
                if (ss.isEmpty()) null else ColFolder(f.str("id").ifEmpty { "f$j" }, f.str("title").ifEmpty { "Colección" }, ss)
            }
            if (fs.isEmpty()) null else Collection(c.str("id").ifEmpty { c.str("title") }, c.str("title").ifEmpty { "Colección" }, fs)
        }
    }

    /** Traduce los filtros de Nuvio a los parámetros de TMDB discover. */
    private fun query(s: ColSource): String {
        val f = s.filters
        val movie = s.type == "movie"
        val map = linkedMapOf(
            "withGenres" to "with_genres", "withoutGenres" to "without_genres",
            "watchRegion" to "watch_region", "voteCountGte" to "vote_count.gte",
            "withKeywords" to "with_keywords", "withoutKeywords" to "without_keywords",
            "withCompanies" to "with_companies", "withoutCompanies" to "without_companies",
            "voteAverageGte" to "vote_average.gte", "voteAverageLte" to "vote_average.lte",
            "withOriginCountry" to "with_origin_country", "withOriginalLanguage" to "with_original_language",
            "withWatchProviders" to "with_watch_providers", "withoutWatchProviders" to "without_watch_providers",
            "releaseDateGte" to if (movie) "primary_release_date.gte" else "first_air_date.gte",
            "releaseDateLte" to if (movie) "primary_release_date.lte" else "first_air_date.lte",
            "year" to if (movie) "primary_release_year" else "first_air_date_year",
        )
        if (!movie) map["withNetworks"] = "with_networks"
        val parts = mutableListOf("sort_by=${enc(s.sortBy)}", "include_adult=false")
        map.forEach { (k, p) -> f.str(k).takeIf { it.isNotEmpty() && it != "null" }?.let { parts += "$p=${enc(it)}" } }
        if (f.str("withWatchProviders").isNotEmpty() && f.str("watchRegion").isEmpty()) parts += "watch_region=US"
        return parts.joinToString("&")
    }

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("%7C", "|").replace("%2C", ",")

    /** Los títulos de una carpeta (junta sus catálogos, sin repetidos). */
    suspend fun items(f: ColFolder): List<Media> {
        val ck = f.id + "|" + f.title
        cache[ck]?.let { return it }
        val res = coroutineScope {
            f.sources.take(4).map { s -> async { runCatching { Tmdb.discoverQuery(s.type, query(s)) }.getOrDefault(emptyList()) } }.awaitAll()
        }.flatten().filter { it.poster != null }.distinctBy { it.type + it.id }.take(40)
        cache[ck] = res
        return res
    }
}
