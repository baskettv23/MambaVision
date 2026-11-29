package com.baskettv23.mambavision.data

import com.baskettv23.mambavision.core.Http
import com.baskettv23.mambavision.core.Store
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** Add-on instalado a partir de una dirección .json (manifest estilo Stremio). */
data class Addon(
    val url: String,
    val name: String,
    val description: String = "",
    val logo: String? = null,
    val catalogs: List<AddonCatalog> = emptyList(),
    val hasStreams: Boolean = false,
    val types: List<String> = emptyList(),
    val searchCatalogs: List<AddonCatalog> = emptyList(),
    val idPrefixes: List<String> = emptyList(),
    val hasMeta: Boolean = false,
) {
    val base get() = url.removeSuffix("/manifest.json").let { if (it.endsWith(".json")) it.substringBeforeLast('/') else it }.trimEnd('/')

    /** ¿Entiende ids de IMDb (tt…)? Si no declara prefijos, asumimos que sí. */
    val takesImdb get() = idPrefixes.isEmpty() || idPrefixes.any { it.startsWith("tt") }
    val takesTmdb get() = idPrefixes.any { it.startsWith("tmdb") }

    fun toJson(): JSONObject = JSONObject().put("url", url).put("name", name).put("d", description).put("logo", logo ?: "")
        .put("s", hasStreams).put("t", JSONArray(types)).put("p", JSONArray(idPrefixes)).put("m", hasMeta)
        .put("c", cats(catalogs)).put("sc", cats(searchCatalogs))

    companion object {
        private fun cats(l: List<AddonCatalog>) = JSONArray().also { a -> l.forEach { a.put(JSONObject().put("type", it.type).put("id", it.id).put("name", it.name)) } }
        private fun cats(a: JSONArray?) = a?.let { (0 until it.length()).map { i -> it.getJSONObject(i) }.map { o -> AddonCatalog(o.optString("type"), o.optString("id"), o.optString("name")) } } ?: emptyList()
        private fun strs(a: JSONArray?) = a?.let { (0 until it.length()).map { i -> it.optString(i) } } ?: emptyList()

        fun from(o: JSONObject) = Addon(
            o.getString("url"), o.optString("name"), o.optString("d"), o.optString("logo").ifBlank { null },
            cats(o.optJSONArray("c")), o.optBoolean("s"), strs(o.optJSONArray("t")),
            cats(o.optJSONArray("sc")), strs(o.optJSONArray("p")), o.optBoolean("m"),
        )
    }
}

data class AddonCatalog(val type: String, val id: String, val name: String)

/** Lo que trae un catálogo de add-on. */
data class AddonItem(
    val id: String, val type: String, val name: String, val poster: String?, val year: String, val overview: String,
    val addonUrl: String = "",
)

/** Resultado de buscar enlaces: lo reproducible y cuántos eran torrents (no reproducibles aquí). */
data class StreamResult(val playable: List<Playable>, val torrents: Int)

object Addons {
    /** Títulos abiertos desde un add-on con id propio (no IMDb): "movie:123" → (urlAddon, idPropio). */
    private val customIds = HashMap<String, Pair<String, String>>()
    var lastTorrents = 0; private set
    /** Errores de la última búsqueda, para mostrarlos. */
    var lastErrors: List<String> = emptyList(); private set

    fun normalize(raw: String): String {
        var u = raw.trim()
        if (u.startsWith("stremio://")) u = "https://" + u.removePrefix("stremio://")
        if (!u.startsWith("http")) u = "https://$u"
        if (!u.endsWith(".json")) u = u.trimEnd('/') + "/manifest.json"
        return u
    }

    private fun parseManifest(url: String, m: JSONObject): Addon {
        val name = m.optString("name").ifBlank { throw IllegalStateException("Ese .json no es un add-on válido (falta \"name\")") }
        val res = m.optJSONArray("resources")
        val resObjs = res?.let { a -> (0 until a.length()).map { i -> a.optJSONObject(i) ?: JSONObject().put("name", a.optString(i)) } } ?: emptyList()
        val resNames = resObjs.map { it.optString("name") }
        val prefixes = mutableSetOf<String>()
        m.optJSONArray("idPrefixes")?.let { a -> for (i in 0 until a.length()) prefixes += a.optString(i) }
        resObjs.forEach { r -> r.optJSONArray("idPrefixes")?.let { a -> for (i in 0 until a.length()) prefixes += a.optString(i) } }
        val all = m.optJSONArray("catalogs")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()
        fun extras(o: JSONObject): List<JSONObject> = o.optJSONArray("extra")?.let { e -> (0 until e.length()).mapNotNull { e.optJSONObject(it) } } ?: emptyList()
        fun canSearch(o: JSONObject) = extras(o).any { it.optString("name") == "search" } ||
            (o.optJSONArray("extraSupported")?.toString()?.contains("\"search\"") == true)
        fun cat(o: JSONObject) = AddonCatalog(o.optString("type"), o.optString("id"), o.optString("name", o.optString("id")))
        val browse = all.filter { o -> extras(o).none { it.optBoolean("isRequired") } && o.optJSONArray("extraRequired")?.length()?.let { it == 0 } != false }
            .map(::cat)
        val search = all.filter(::canSearch).map(::cat)
        val types = m.optJSONArray("types")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        return Addon(url, name, m.optString("description"), m.optString("logo").takeIf { it.startsWith("http") },
            browse, "stream" in resNames, types, search, prefixes.filter { it.isNotBlank() }, "meta" in resNames)
    }

    suspend fun install(raw: String): Addon {
        val url = normalize(raw)
        val addon = parseManifest(url, Http.obj(url))
        Store.addAddon(addon)
        return addon
    }

    /** Vuelve a leer los manifest (por si el add-on cambió). */
    suspend fun refreshAll() = coroutineScope {
        Store.addons.toList().map { a -> async { runCatching { parseManifest(a.url, Http.obj(a.url)) }.getOrNull() } }
            .awaitAll().filterNotNull().forEach { Store.replaceAddon(it) }
    }

    private fun items(r: JSONArray?, type: String, addon: Addon): List<AddonItem> =
        if (r == null) emptyList() else (0 until r.length()).mapNotNull { r.optJSONObject(it) }.map {
            AddonItem(
                id = it.optString("imdb_id").ifBlank { it.optString("id") },
                type = it.optString("type", type),
                name = it.optString("name"),
                poster = it.optString("poster").takeIf { p -> p.startsWith("http") },
                year = it.optString("releaseInfo", it.optString("year")).take(4),
                overview = it.optString("description"),
                addonUrl = addon.url,
            )
        }

    suspend fun catalog(a: Addon, c: AddonCatalog): List<AddonItem> =
        items(Http.obj("${a.base}/catalog/${c.type}/${c.id}.json").optJSONArray("metas"), c.type, a)

    /** Busca en todos los catálogos de add-ons que permiten búsqueda. */
    suspend fun search(q: String): List<AddonItem> = coroutineScope {
        val enc = URLEncoder.encode(q, "UTF-8").replace("+", "%20")
        Store.addons.flatMap { a -> a.searchCatalogs.map { a to it } }.map { (a, c) ->
            async {
                withTimeoutOrNull(20_000) {
                    runCatching { items(Http.obj("${a.base}/catalog/${c.type}/${c.id}/search=$enc.json").optJSONArray("metas"), c.type, a) }.getOrNull()
                } ?: emptyList()
            }
        }.awaitAll().flatten().distinctBy { it.type + it.id }
    }

    /** Convierte un título de add-on en su ficha de TMDB (por IMDb, TMDB o nombre + año). */
    suspend fun resolve(item: AddonItem): Media? {
        val type = if (item.type == "series") "tv" else "movie"
        val id = item.id
        val m = when {
            id.startsWith("tt") -> Tmdb.findImdb(id.substringBefore(':'), item.type)
            id.startsWith("tmdb:") -> id.removePrefix("tmdb:").substringBefore(':').toIntOrNull()?.let { Tmdb.byId(it, type) }
            else -> null
        } ?: Tmdb.search(item.name).firstOrNull { it.type == type && (item.year.isBlank() || it.year == item.year) }
            ?: Tmdb.search(item.name).firstOrNull { it.type == type }
        if (m != null && !id.startsWith("tt") && !id.startsWith("tmdb:")) customIds["${m.type}:${m.id}"] = item.addonUrl to id
        return m
    }

    /** Busca enlaces en todos los add-ons con streams. */
    suspend fun streams(m: Media, imdb: String?, season: Int = 0, episode: Int = 0): List<Playable> = coroutineScope {
        val stype = if (m.isMovie) "movie" else "series"
        val suffix = if (m.isMovie) "" else ":$season:$episode"
        val custom = customIds["${m.type}:${m.id}"]
        val jobs = Store.addons.filter { it.hasStreams && (it.types.isEmpty() || stype in it.types || it.url == custom?.first) }.flatMap { a ->
            val ids = buildList {
                if (custom != null && custom.first == a.url) {
                    if (m.isMovie) add(custom.second) else episodeId(a, custom.second, season, episode)?.let { add(it) }
                }
                if (imdb != null && a.takesImdb) add(imdb + suffix)
                if (a.takesTmdb) add("tmdb:${m.id}$suffix")
            }.distinct()
            ids.map { a to it }
        }
        val errors = java.util.Collections.synchronizedList(mutableListOf<String>())
        val res = jobs.map { (a, id) ->
            async {
                val r = withTimeoutOrNull(45_000) {
                    runCatching { fetchStreams(a, stype, id) }.onFailure { errors += "${a.name}: ${it.message ?: it.javaClass.simpleName}" }.getOrNull()
                }
                if (r == null && errors.none { it.startsWith(a.name) }) errors += "${a.name}: no contestó a tiempo"
                r ?: StreamResult(emptyList(), 0)
            }
        }.awaitAll()
        lastTorrents = res.sumOf { it.torrents }
        lastErrors = errors.toList()
        // primero enlaces directos; los torrents por más seeds
        val all = res.flatMap { it.playable }
        all.filter { !it.url.startsWith("magnet:") } + all.filter { it.url.startsWith("magnet:") }.sortedByDescending { seeds(it.name) }
    }

    private fun seeds(name: String) = Regex("""👤\s*(\d+)""").find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /** Prueba rápida: pide enlaces de una película conocida. */
    suspend fun test(a: Addon): String {
        if (!a.hasStreams) return "Este add-on no da enlaces (solo catálogos)."
        val id = if (a.takesImdb) "tt0111161" else return "Este add-on usa ids propios; pruébalo desde una ficha."
        return runCatching {
            val r = withTimeoutOrNull(45_000) { fetchStreams(a, "movie", id) } ?: return "No contestó a tiempo (45 s)."
            val direct = r.playable.count { !it.url.startsWith("magnet:") }
            "Funciona ✅  ${direct} directos · ${r.torrents} torrents" + if (r.torrents > 0 && !Store.torrents) " (torrents apagados en Ajustes)" else ""
        }.getOrElse { "Error: ${it.message ?: it.javaClass.simpleName}" }
    }

    /** Para add-ons con ids propios: busca el id del episodio en su "meta". */
    private suspend fun episodeId(a: Addon, showId: String, season: Int, episode: Int): String? = runCatching {
        val enc = URLEncoder.encode(showId, "UTF-8")
        val v = Http.obj("${a.base}/meta/series/$enc.json").optJSONObject("meta")?.optJSONArray("videos") ?: return null
        (0 until v.length()).map { v.getJSONObject(it) }
            .firstOrNull { it.optInt("season") == season && it.optInt("episode", it.optInt("number")) == episode }
            ?.optString("id")
    }.getOrNull() ?: "$showId:$season:$episode"

    private suspend fun fetchStreams(a: Addon, type: String, id: String): StreamResult {
        val enc = URLEncoder.encode(id, "UTF-8").replace("%3A", ":")
        val r = Http.obj("${a.base}/stream/$type/$enc.json").optJSONArray("streams") ?: return StreamResult(emptyList(), 0)
        var torrents = 0
        val list = (0 until r.length()).mapNotNull { r.optJSONObject(it) }.mapNotNull { o ->
            val label = listOf(o.optString("name"), o.optString("title", o.optString("description")))
                .filter { it.isNotBlank() }.joinToString(" · ").replace('\n', ' ')
            val url = o.optString("url").takeIf { it.startsWith("http") }
            if (url == null) {
                val hash = o.optString("infoHash").takeIf { it.length >= 32 } ?: return@mapNotNull null
                torrents++
                if (!Store.torrents) return@mapNotNull null
                val sources = o.optJSONArray("sources")?.let { s -> (0 until s.length()).map { s.optString(it) } } ?: emptyList()
                val idx = if (o.has("fileIdx") && !o.isNull("fileIdx")) o.optInt("fileIdx") else null
                return@mapNotNull Playable("🧲 ${a.name}: ${label.ifBlank { "Torrent" }}", Magnet.build(hash, label, sources, idx, o.optJSONObject("behaviorHints")?.optString("filename")))
            }
            val headers = o.optJSONObject("behaviorHints")?.optJSONObject("proxyHeaders")?.optJSONObject("request")
            Playable("${a.name}: ${label.ifBlank { "Enlace" }}", url, headers?.toString() ?: "")
        }
        return StreamResult(list, torrents)
    }
}
