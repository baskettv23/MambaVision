package com.baskettv23.mambavision.data

import com.baskettv23.mambavision.core.Http
import com.baskettv23.mambavision.core.Store
import org.json.JSONObject
import java.net.URLEncoder

/** type: "movie" o "tv" */
data class Media(
    val id: Int,
    val type: String,
    val title: String,
    val originalTitle: String = "",
    val year: String = "",
    val rating: Double = 0.0,
    val poster: String? = null,
    val backdrop: String? = null,
    val overview: String = "",
) {
    val isMovie get() = type == "movie"
    val typeLabel get() = if (isMovie) "Película" else "Serie"
    val ratingText get() = if (rating > 0) "%.1f".format(rating) else "—"

    fun toJson(): JSONObject = JSONObject().put("id", id).put("type", type).put("title", title)
        .put("ot", originalTitle).put("y", year).put("r", rating).put("p", poster ?: "")
        .put("b", backdrop ?: "").put("o", overview)

    companion object {
        fun from(o: JSONObject) = Media(
            o.getInt("id"), o.getString("type"), o.optString("title"), o.optString("ot"), o.optString("y"),
            o.optDouble("r", 0.0), o.optString("p").ifBlank { null }, o.optString("b").ifBlank { null }, o.optString("o"),
        )
    }
}

data class Person(val name: String, val role: String, val photo: String?)
data class Season(val number: Int, val name: String, val episodes: Int)
data class Episode(val season: Int, val number: Int, val name: String, val overview: String, val still: String?, val runtime: Int)

data class Details(
    val media: Media,
    val genres: List<String>,
    val runtime: Int,
    val tagline: String,
    val cast: List<Person>,
    val trailerKey: String?,
    val seasons: List<Season>,
    val certification: String,
    val imdbId: String? = null,
)

object Tmdb {
    private const val B = "https://api.themoviedb.org/3"
    private val LANG get() = Store.lang

    /** Acepta la API key (v3) o el token de lectura (v4, empieza con "eyJ"). */
    private val key get() = Store.tmdbKey.trim()
    private val bearer get() = key.takeIf { it.length > 60 }

    private fun url(path: String, q: String = ""): String {
        val auth = if (bearer == null) "api_key=$key&" else ""
        return "$B$path?${auth}language=$LANG" + if (q.isNotEmpty()) "&$q" else ""
    }

    private suspend fun get(path: String, q: String = "") = Http.obj(url(path, q), bearer)

    fun img(p: String?, size: String): String? =
        p?.takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/$size$it" }

    private fun parse(o: JSONObject, forced: String? = null): Media? {
        val type = forced ?: when (o.optString("media_type")) { "movie" -> "movie"; "tv" -> "tv"; else -> return null }
        val movie = type == "movie"
        val title = o.optString(if (movie) "title" else "name")
        if (title.isBlank()) return null
        return Media(
            id = o.optInt("id"),
            type = type,
            title = title,
            originalTitle = o.optString(if (movie) "original_title" else "original_name"),
            year = o.optString(if (movie) "release_date" else "first_air_date").take(4),
            rating = o.optDouble("vote_average", 0.0),
            poster = img(o.optString("poster_path"), "w342"),
            backdrop = img(o.optString("backdrop_path"), "w1280"),
            overview = o.optString("overview"),
        )
    }

    private suspend fun list(path: String, forced: String?, q: String = ""): List<Media> {
        val r = get(path, q).optJSONArray("results") ?: return emptyList()
        return (0 until r.length()).mapNotNull { parse(r.getJSONObject(it), forced) }
    }

    suspend fun validate(): Boolean = runCatching { get("/configuration") }.isSuccess

    suspend fun trending(type: String = "all", window: String = "week"): List<Media> =
        list("/trending/$type/$window", if (type == "all") null else type).filter { it.backdrop != null || it.poster != null }

    suspend fun nowPlaying() = list("/movie/now_playing", "movie", "region=US")
    suspend fun upcoming() = list("/movie/upcoming", "movie", "region=US")
    suspend fun topRated(type: String) = list("/$type/top_rated", type)
    suspend fun popular(type: String) = list("/$type/popular", type)
    suspend fun airing() = list("/tv/on_the_air", "tv")

    suspend fun discover(type: String, genre: Int?, page: Int, sort: String = "popularity.desc"): List<Media> {
        val g = if (genre != null) "&with_genres=$genre" else ""
        val extra = if (type == "movie") "&with_release_type=4|5|6|3" else ""
        return list("/discover/$type", type, "sort_by=$sort&page=$page&vote_count.gte=40$g$extra")
    }

    /** Discover con parámetros ya armados (lo usan las colecciones). */
    suspend fun discoverQuery(type: String, q: String): List<Media> = list("/discover/$type", type, q)

    suspend fun search(q: String, page: Int = 1): List<Media> =
        list("/search/multi", null, "query=${URLEncoder.encode(q, "UTF-8")}&page=$page&include_adult=false")

    suspend fun genres(type: String): List<Pair<Int, String>> {
        val a = get("/genre/$type/list").optJSONArray("genres") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.map { it.optInt("id") to it.optString("name") }
    }

    suspend fun similar(m: Media): List<Media> = list("/${m.type}/${m.id}/recommendations", m.type)

    suspend fun details(m: Media): Details {
        val append = if (m.isMovie) "credits,videos,release_dates,external_ids" else "credits,videos,content_ratings,external_ids"
        val d = get("/${m.type}/${m.id}", "append_to_response=$append&include_video_language=es,en")
        val media = parse(d, m.type) ?: m
        val genres = d.optJSONArray("genres")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("name") } } ?: emptyList()
        val runtime = if (m.isMovie) d.optInt("runtime") else
            d.optJSONArray("episode_run_time")?.let { if (it.length() > 0) it.optInt(0) else 0 } ?: 0
        val cast = d.optJSONObject("credits")?.optJSONArray("cast")?.let { a ->
            (0 until minOf(a.length(), 15)).map { a.getJSONObject(it) }
                .map { Person(it.optString("name"), it.optString("character"), img(it.optString("profile_path"), "w185")) }
        } ?: emptyList()
        val vids = d.optJSONObject("videos")?.optJSONArray("results")
        val trailer = vids?.let { a ->
            val all = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("site") == "YouTube" }
            (all.firstOrNull { it.optString("type") == "Trailer" && it.optString("iso_639_1") == "es" }
                ?: all.firstOrNull { it.optString("type") == "Trailer" }
                ?: all.firstOrNull())?.optString("key")
        }
        val seasons = d.optJSONArray("seasons")?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optInt("season_number") > 0 }
                .map { Season(it.optInt("season_number"), it.optString("name"), it.optInt("episode_count")) }
        } ?: emptyList()
        val cert = runCatching {
            if (m.isMovie) {
                val r = d.getJSONObject("release_dates").getJSONArray("results")
                val us = (0 until r.length()).map { r.getJSONObject(it) }.first { it.optString("iso_3166_1") == "US" }
                val rd = us.getJSONArray("release_dates")
                (0 until rd.length()).map { rd.getJSONObject(it).optString("certification") }.first { it.isNotBlank() }
            } else {
                val r = d.getJSONObject("content_ratings").getJSONArray("results")
                (0 until r.length()).map { r.getJSONObject(it) }.first { it.optString("iso_3166_1") == "US" }.optString("rating")
            }
        }.getOrDefault("")
        val imdb = d.optJSONObject("external_ids")?.optString("imdb_id")?.takeIf { it.startsWith("tt") }
        return Details(media, genres, runtime, d.optString("tagline"), cast, trailer, seasons, cert, imdb)
    }

    suspend fun byId(id: Int, type: String): Media? = runCatching { parse(get("/$type/$id"), type) }.getOrNull()

    /** Busca una saga (colección) por nombre: la primera cuyo nombre contenga lo buscado. */
    suspend fun searchCollection(name: String): Saga? {
        val enc = URLEncoder.encode(name, "UTF-8")
        val r = get("/search/collection", "query=$enc").optJSONArray("results") ?: return null
        val all = (0 until r.length()).map { r.getJSONObject(it) }
        val o = all.firstOrNull { it.optString("original_name").contains(name, true) || it.optString("name").contains(name, true) } ?: all.firstOrNull() ?: return null
        return Saga(o.optInt("id"), o.optString("name"), img(o.optString("poster_path"), "w342"), img(o.optString("backdrop_path"), "w780"))
    }

    /** Películas de la saga en orden de estreno. */
    suspend fun collection(s: Saga): SagaDetail {
        val o = get("/collection/${s.id}")
        val parts = o.optJSONArray("parts")
        val movies = parts?.let { a -> (0 until a.length()).mapNotNull { parse(a.getJSONObject(it), "movie") } } ?: emptyList()
        val sorted = movies.sortedWith(compareBy({ it.year.ifBlank { "9999" } }, { it.title }))
        return SagaDetail(s.copy(name = o.optString("name", s.name), backdrop = img(o.optString("backdrop_path"), "w1280") ?: s.backdrop),
            o.optString("overview"), sorted)
    }

    suspend fun imdbId(m: Media): String? = runCatching {
        get("/${m.type}/${m.id}/external_ids").optString("imdb_id").takeIf { it.startsWith("tt") }
    }.getOrNull()

    /** Convierte un id IMDb (de un add-on) a la ficha de TMDB. */
    suspend fun findImdb(imdb: String, type: String): Media? {
        val o = get("/find/$imdb", "external_source=imdb_id")
        val order = if (type == "series") listOf("tv_results" to "tv", "movie_results" to "movie")
                    else listOf("movie_results" to "movie", "tv_results" to "tv")
        for ((k, t) in order) {
            val arr = o.optJSONArray(k)
            if (arr != null && arr.length() > 0) return parse(arr.getJSONObject(0), t)
        }
        return null
    }

    suspend fun season(tvId: Int, n: Int): List<Episode> {
        val a = get("/tv/$tvId/season/$n").optJSONArray("episodes") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            Episode(n, it.optInt("episode_number"), it.optString("name"), it.optString("overview"),
                img(it.optString("still_path"), "w300"), it.optInt("runtime"))
        }
    }
}
