package com.baskettv23.mambavision.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.baskettv23.mambavision.core.Store
import com.baskettv23.mambavision.data.AddonItem
import com.baskettv23.mambavision.data.Addons
import com.baskettv23.mambavision.data.Media
import com.baskettv23.mambavision.data.Tmdb
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(open: (Media) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var q by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Media>>(emptyList()) }
    var addonResults by remember { mutableStateOf<List<AddonItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    var trending by remember { mutableStateOf<List<Media>>(emptyList()) }
    val searchable = Store.addons.any { it.searchCatalogs.isNotEmpty() }

    LaunchedEffect(Unit) { trending = runCatching { Tmdb.trending("all", "week") }.getOrDefault(emptyList()) }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { results = emptyList(); addonResults = emptyList(); return@LaunchedEffect }
        delay(500)
        loading = true
        coroutineScope {
            val t = async { if (Store.tmdbKey.isBlank()) emptyList() else runCatching { Tmdb.search(q.trim()) }.getOrDefault(emptyList()) }
            val a = async { if (searchable) runCatching { Addons.search(q.trim()) }.getOrDefault(emptyList()) else emptyList() }
            results = t.await().filter { it.poster != null }.distinctBy { "${it.type}${it.id}" }
            addonResults = a.await()
        }
        loading = false
    }

    fun openAddon(item: AddonItem) {
        opening = true
        scope.launch {
            val m = runCatching { Addons.resolve(item) }.getOrNull()
            opening = false
            if (m != null) open(m) else Toast.makeText(ctx, "No encontré la ficha de \"${item.name}\"", Toast.LENGTH_SHORT).show()
        }
    }

    val searching = q.trim().length >= 2
    LazyVerticalGrid(GridCells.Adaptive(118.dp), modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 30.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                OutlinedTextField(q, { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Busca películas o series…") },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) }, shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.gold, unfocusedBorderColor = C.line, cursorColor = C.gold))
                Spacer(Modifier.height(6.dp))
                Text(when {
                    !searching -> "Tendencias"
                    searchable -> "Buscando en TMDB y en tus add-ons"
                    else -> "Resultados"
                }, color = C.muted)
            }
        }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }

        if (searching && addonResults.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Icon(Icons.Outlined.Extension, null, tint = C.gold, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("En tus add-ons (${addonResults.size})", color = C.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
            }
            items(addonResults, key = { "ad${it.type}${it.id}" }) { it2 ->
                Column(Modifier.width(118.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).focusClick { openAddon(it2) }.background(C.card)) {
                        AsyncImage(it2.poster, it2.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        if (it2.poster == null) Text(it2.name, color = C.muted, fontSize = 12.sp, modifier = Modifier.align(Alignment.Center).padding(8.dp))
                    }
                    Text(it2.name, color = C.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                    Text(listOf(it2.year, if (it2.type == "series") "Serie" else "Película").filter { it.isNotBlank() }.joinToString(" · "), color = C.muted, fontSize = 11.sp)
                }
            }
            if (results.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("En TMDB", color = C.text, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 10.dp))
            }
        }

        items(if (searching) results else trending, key = { "${it.type}${it.id}" }) { Poster(it) { open(it) } }
        if (!loading && searching && results.isEmpty() && addonResults.isEmpty())
            item(span = { GridItemSpan(maxLineSpan) }) { Message("Sin resultados", "Prueba con otro nombre.") }
    }

    if (opening) AlertDialog(onDismissRequest = {}, confirmButton = {}, containerColor = C.surface,
        text = { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(color = C.gold, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(14.dp)); Text("Abriendo…", color = C.muted) } })
}
