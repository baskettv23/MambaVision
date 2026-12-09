package com.baskettv23.mambavision.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Películas del Universo Cinematográfico de Marvel (MCU) en orden cronológico
 * de la historia (no de estreno). id = TMDB (0 = se busca por nombre y año).
 */
object Marvel {
    private data class Film(val id: Int, val title: String, val year: String)

    private val chrono = listOf(
        Film(1771, "Captain America: The First Avenger", "2011"),
        Film(299537, "Captain Marvel", "2019"),
        Film(1726, "Iron Man", "2008"),
        Film(10138, "Iron Man 2", "2010"),
        Film(1724, "The Incredible Hulk", "2008"),
        Film(10195, "Thor", "2011"),
        Film(24428, "The Avengers", "2012"),
        Film(68721, "Iron Man 3", "2013"),
        Film(76338, "Thor: The Dark World", "2013"),
        Film(100402, "Captain America: The Winter Soldier", "2014"),
        Film(118340, "Guardians of the Galaxy", "2014"),
        Film(283995, "Guardians of the Galaxy Vol. 2", "2017"),
        Film(99861, "Avengers: Age of Ultron", "2015"),
        Film(102899, "Ant-Man", "2015"),
        Film(271110, "Captain America: Civil War", "2016"),
        Film(497698, "Black Widow", "2021"),
        Film(284054, "Black Panther", "2018"),
        Film(315635, "Spider-Man: Homecoming", "2017"),
        Film(284052, "Doctor Strange", "2016"),
        Film(284053, "Thor: Ragnarok", "2017"),
        Film(363088, "Ant-Man and the Wasp", "2018"),
        Film(299536, "Avengers: Infinity War", "2018"),
        Film(299534, "Avengers: Endgame", "2019"),
        Film(566525, "Shang-Chi and the Legend of the Ten Rings", "2021"),
        Film(524434, "Eternals", "2021"),
        Film(429617, "Spider-Man: Far From Home", "2019"),
        Film(634649, "Spider-Man: No Way Home", "2021"),
        Film(453395, "Doctor Strange in the Multiverse of Madness", "2022"),
        Film(616037, "Thor: Love and Thunder", "2022"),
        Film(505642, "Black Panther: Wakanda Forever", "2022"),
        Film(640146, "Ant-Man and the Wasp: Quantumania", "2023"),
        Film(447365, "Guardians of the Galaxy Vol. 3", "2023"),
        Film(609681, "The Marvels", "2023"),
        Film(533535, "Deadpool & Wolverine", "2024"),
        Film(822119, "Captain America: Brave New World", "2025"),
        Film(986056, "Thunderbolts*", "2025"),
        Film(0, "Spider-Man: Brand New Day", "2026"),
        Film(617126, "The Fantastic Four: First Steps", "2025"),
        Film(0, "Avengers: Doomsday", "2026"),
    )

    @Volatile private var cache: List<Media>? = null
    fun cached() = cache

    suspend fun load(): List<Media> = cache ?: coroutineScope {
        chrono.map { f ->
            async {
                runCatching {
                    (if (f.id > 0) Tmdb.byId(f.id, "movie") else null)
                        ?: Tmdb.search(f.title).firstOrNull { it.isMovie && it.year == f.year }
                        ?: Tmdb.search(f.title).firstOrNull { it.isMovie }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull().distinctBy { it.id }
    }.also { if (it.size > 30) cache = it }
}
