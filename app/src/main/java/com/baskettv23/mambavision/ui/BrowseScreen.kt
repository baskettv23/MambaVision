package com.baskettv23.mambavision.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baskettv23.mambavision.core.Store
import com.baskettv23.mambavision.data.Media
import com.baskettv23.mambavision.data.Tmdb

private val sorts = listOf("popularity.desc" to "Populares", "vote_average.desc" to "Mejor valoradas", "primary_release_date.desc" to "Más recientes")

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Text(text, color = if (selected) Color.Black else C.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
        modifier = Modifier.then(if (selected) Modifier.background(C.gold, shape) else Modifier.background(C.surface, shape).border(1.dp, C.line, shape))
            .focusClick(shape, onClick).padding(horizontal = 14.dp, vertical = 8.dp))
}

@Composable
fun BrowseScreen(type: String, open: (Media) -> Unit) {
    if (Store.tmdbKey.isBlank()) { Box(Modifier.padding(top = 30.dp)) { Message("Falta TMDB", "Pega tu API key de TMDB en Perfil.") }; return }
    var genres by remember(type) { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var genre by remember(type) { mutableStateOf<Int?>(null) }
    var sort by remember(type) { mutableStateOf(sorts[0].first) }
    val items = remember(type) { mutableStateListOf<Media>() }
    var page by remember(type) { mutableIntStateOf(1) }
    var loading by remember(type) { mutableStateOf(false) }
    val grid = rememberLazyGridState()

    LaunchedEffect(type) { genres = runCatching { Tmdb.genres(type) }.getOrDefault(emptyList()) }
    LaunchedEffect(type, genre, sort, page) {
        loading = true
        val realSort = if (type == "tv" && sort.startsWith("primary_release")) "first_air_date.desc" else sort
        val r = runCatching { Tmdb.discover(type, genre, page, realSort) }.getOrDefault(emptyList())
        if (page == 1) items.clear()
        items.addAll(r.filter { n -> items.none { it.id == n.id } })
        loading = false
    }
    val nearEnd by remember { derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= grid.layoutInfo.totalItemsCount - 8 } }
    LaunchedEffect(nearEnd, loading) { if (nearEnd && !loading && items.isNotEmpty() && page < 50) page++ }

    LazyVerticalGrid(GridCells.Adaptive(118.dp), state = grid, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 30.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text(if (type == "movie") "Películas" else "Series", color = C.text, fontSize = 26.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(sorts) { (k, label) -> Chip(label, sort == k) { sort = k; page = 1 } }
                }
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Chip("Todos", genre == null) { genre = null; page = 1 } }
                    items(genres) { (id, name) -> Chip(name, genre == id) { genre = id; page = 1 } }
                }
            }
        }
        items(items, key = { it.id }) { Poster(it) { open(it) } }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
    }
}
