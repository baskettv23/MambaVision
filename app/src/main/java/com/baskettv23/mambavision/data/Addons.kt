package com.baskettv23.mambavision.data

import com.baskettv23.mambavision.core.Http
import com.baskettv23.mambavision.core.Store
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Add-on instalado a partir de una dirección .json (manifest estilo Stremio). */
data class Addon(
    val url: String,
    val name: String,
    val description: String = "",
    val logo: String? = null,
    val catalogs: List<AddonCatalog> = emptyList(),
    val hasStreams: Boolean = false,
    val types: List<String> = emptyList(),
) {
    val base get() = url.removeSuffix("/manifest.json").let { if (it.endsWith(".json")) it.substringBeforeLast('/') else it }.trimEnd('/')

    fun toJson(): JSONObject = JSONObject().put("url", url).put("name", name).put("d", description).put("logo", logo ?: "")
        .put("s", hasStreams).put("t", org.json.JSONArray(types))
        .put("c", org.json.JSONArray().also { a -> catalogs.forEach { a.put(JSONObject().put("type", it.type).put("id", it.id).put("name", it.name)) } })

    companion object {
        fun from(o: JSONObject): Addon {
            val c = o.optJSONArray("c")
            val t = o.optJSONArray("t")
            return Addon(
                o.getString("url"), o.optString("name"), o.optString("d"), o.optString("logo").ifBlank { null },
                c?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { AddonCatalog(it.optString("type"), it.optString("id"), it.optString("name")) } } ?: emptyList(),
                o.optBoolean("s"),
                t?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
            )
        }
    }
}

data class AddonCatalog(val type: String, val id: String, val name: String)

/** Lo que trae un catálogo de add-on: id IMDb (tt…) o propio. */
data class AddonItem(val id: String, val type: String, val name: String, val poster: String?, val year: String, val overview: String)

object Addons {
    /** Limpia la dirección: stremio:// → https://, y añade manifest.json si falta. */
    fun normalize(raw: String): String {
        var u = raw.trim()
        if (u.startsWith("stremio://")) u = "https://" + u.removePrefix("stremio://")
        if (!u.startsWith("http")) u = "https://$u"
        if (!u.endsWith(".json")) u = u.trimEnd('/') + "/manifest.json"
        return u
    }

    suspend fun install(raw: String): Addon {
        val url = normalize(raw)
        val m = Http.obj(url)
        val name = m.optString("name").ifBlank { throw IllegalStateException("Ese .json no es un add-on válido (falta \"name\")") }
        val res = m.optJSONArray("resources")
        val resNames = res?.let { a -> (0 until a.length()).map { i -> a.optJSONObject(i)?.optString("name") ?: a.optString(i) } } ?: emptyList()
        val cats = m.optJSONArray("catalogs")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                .filter { it.optString("type") in listOf("movie", "series") }
                .filter { o -> // solo catálogos que no exigen búsqueda/género obligatorio
                    val extra = o.optJSONArray("extra")
                    extra == null || (0 until extra.length()).none { extra.optJSONObject(it)?.optBoolean("isRequired") == true }
                }
                .map { AddonCatalog(it.optString("type"), it.optString("id"), it.optString("name", it.optString("id"))) }
        } ?: emptyList()
        val types = m.optJSONArray("types")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        val addon = Addon(url, name, m.optString("description"), m.optString("logo").takeIf { it.startsWith("http") },
            cats, "stream" in resNames, types)
        Store.addAddon(addon)
        return addon
    }

    suspend fun catalog(a: Addon, c: AddonCatalog): List<AddonItem> {
        val r = Http.obj("${a.base}/catalog/${c.type}/${c.id}.json").optJSONArray("metas") ?: return emptyList()
        return (0 until r.length()).mapNotNull { r.optJSONObject(it) }.map {
            AddonItem(
                id = it.optString("imdb_id").ifBlank { it.optString("id") },
                type = it.optString("type", c.type),
                name = it.optString("name"),
                poster = it.optString("poster").takeIf { p -> p.startsWith("http") },
                year = it.optString("releaseInfo", it.optString("year")).take(4),
                overview = it.optString("description"),
            )
        }
    }

    /** Busca enlaces reproducibles en todos los add-ons con streams. id: tt123 (película) o tt123:1:2 (episodio). */
    suspend fun streams(type: String, id: String): List<Playable> = coroutineScope {
        Store.addons.filter { it.hasStreams && (it.types.isEmpty() || type in it.types) }.map { a ->
            async {
                withTimeoutOrNull(25_000) {
                    runCatching {
                        val r = Http.obj("${a.base}/stream/$type/$id.json").optJSONArray("streams") ?: return@runCatching emptyList()
                        (0 until r.length()).mapNotNull { r.optJSONObject(it) }.mapNotNull { o ->
                            val url = o.optString("url").takeIf { it.startsWith("http") } ?: return@mapNotNull null
                            val label = listOf(o.optString("name"), o.optString("title", o.optString("description")))
                                .filter { it.isNotBlank() }.joinToString(" · ").replace('\n', ' ')
                            Playable("${a.name}: ${label.ifBlank { "Enlace" }}", url)
                        }
                    }.getOrDefault(emptyList())
                } ?: emptyList()
            }
        }.awaitAll().flatten()
    }
}
