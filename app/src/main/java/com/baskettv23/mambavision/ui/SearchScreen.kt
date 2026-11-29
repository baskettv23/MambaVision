package com.baskettv23.mambavision.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.baskettv23.mambavision.data.Media
import com.baskettv23.mambavision.data.Tmdb
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(open: (Media) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Media>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var trending by remember { mutableStateOf<List<Media>>(emptyList()) }

    LaunchedEffect(Unit) { trending = runCatching { Tmdb.trending("all", "week") }.getOrDefault(emptyList()) }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(450)
        loading = true
        results = runCatching { Tmdb.search(q.trim()) }.getOrDefault(emptyList()).filter { it.poster != null }.distinctBy { "${it.type}${it.id}" }
        loading = false
    }
    val shown = if (q.trim().length < 2) trending else results

    LazyVerticalGrid(GridCells.Adaptive(118.dp), modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 30.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                OutlinedTextField(q, { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Busca películas, series o actores…") },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) }, shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.gold, unfocusedBorderColor = C.line, cursorColor = C.gold))
                Spacer(Modifier.height(6.dp))
                Text(if (q.trim().length < 2) "Tendencias" else "Resultados", color = C.muted)
            }
        }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
        items(shown, key = { "${it.type}${it.id}" }) { Poster(it) { open(it) } }
        if (!loading && q.trim().length >= 2 && results.isEmpty())
            item(span = { GridItemSpan(maxLineSpan) }) { Message("Sin resultados", "Prueba con otro nombre.") }
    }
}
