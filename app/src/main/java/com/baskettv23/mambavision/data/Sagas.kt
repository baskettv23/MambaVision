package com.baskettv23.mambavision.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Una saga (colección de TMDB): Harry Potter, Star Wars, Rápidos y Furiosos… */
data class Saga(val id: Int, val name: String, val poster: String?, val backdrop: String?)
data class SagaDetail(val saga: Saga, val overview: String, val movies: List<Media>)

object Sagas {
    /** Se buscan por nombre en TMDB (así no hay que saber el número de cada una). */
    private val names = listOf(
        "Harry Potter", "Star Wars", "The Fast and the Furious", "The Lord of the Rings", "The Hobbit",
        "Jurassic Park", "Indiana Jones", "Back to the Future", "The Matrix", "John Wick",
        "Mission: Impossible", "Pirates of the Caribbean", "The Terminator", "Alien", "Predator",
        "Rocky", "Creed", "Rambo", "The Karate Kid", "Die Hard",
        "James Bond", "The Bourne", "Transformers", "The Hunger Games", "The Twilight",
        "X-Men", "Spider-Man", "The Dark Knight", "The Avengers", "Planet of the Apes",
        "Godzilla", "Avatar", "Dune", "Mad Max", "Kill Bill",
        "Toy Story", "Shrek", "Ice Age", "Despicable Me", "Kung Fu Panda",
        "Madagascar", "Cars", "Frozen", "How to Train Your Dragon", "Hotel Transylvania",
        "The Incredibles", "Finding Nemo", "Men in Black", "Home Alone", "Ghostbusters",
        "The Conjuring", "Saw", "Scream", "Halloween", "Final Destination",
        "Insidious", "The Purge", "Resident Evil", "Underworld", "Paranormal Activity",
        "The Expendables", "Taken", "The Equalizer", "Ocean's", "Deadpool",
    )

    var list by mutableStateOf<List<Saga>?>(null); private set
    private val details = HashMap<Int, SagaDetail>()

    /** La que se está viendo (pantalla de la saga). */
    var opened by mutableStateOf<Saga?>(null)

    suspend fun load(): List<Saga> {
        list?.let { return it }
        val sem = Semaphore(8)
        val res = coroutineScope {
            names.map { n -> async { sem.withPermit { runCatching { Tmdb.searchCollection(n) }.getOrNull() } } }.awaitAll()
        }.filterNotNull().distinctBy { it.id }
        if (res.size > 10) list = res
        return res
    }

    suspend fun detail(s: Saga): SagaDetail = details[s.id] ?: Tmdb.collection(s).also { details[s.id] = it }
}
