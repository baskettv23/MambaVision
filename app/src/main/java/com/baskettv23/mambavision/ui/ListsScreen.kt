package com.baskettv23.mambavision.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.baskettv23.mambavision.core.M3uList
import com.baskettv23.mambavision.core.Store
import com.baskettv23.mambavision.data.M3u
import com.baskettv23.mambavision.data.M3uEntry
import kotlinx.coroutines.launch

/** Pestaña Listas: añade cualquier lista M3U y mira sus canales/películas por grupo. */
@Composable
fun ListsScreen(player: PlayController) {
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(Store.m3uLists.firstOrNull()?.url) }
    var entries by remember { mutableStateOf<List<M3uEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var group by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<M3uList?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(selected, reload) {
        val u = selected ?: return@LaunchedEffect
        entries = M3u.cached(u).takeIf { reload == 0 }; error = null; group = null
        if (entries == null) runCatching { M3u.load(u, force = reload > 0) }.onSuccess { entries = it }.onFailure { error = it.message; entries = emptyList() }
    }
    val groups = remember(entries) { entries.orEmpty().map { it.group }.distinct() }
    val shown = remember(entries, group, query) {
        val q = query.trim().lowercase()
        entries.orEmpty().asSequence()
            .filter { group == null || it.group == group }
            .filter { q.isEmpty() || it.name.lowercase().contains(q) }
            .take(3000).toList()
    }

    LazyVerticalGrid(GridCells.Adaptive(150.dp), modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 30.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Listas M3U", color = C.text, fontSize = 26.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                    MambaButton("Añadir lista", Icons.Filled.Add, primary = true) { adding = true }
                }
                Text("Pega cualquier lista M3U (canales, películas o series). También se usan para Ver ahora en las fichas.",
                    color = C.muted, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                if (Store.m3uLists.isEmpty()) Message("Sin listas todavía", "Dale a Añadir lista y pega la dirección (http://…m3u o get.php?…).")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(Store.m3uLists.toList(), key = { it.url }) { l ->
                        Chip(l.name, selected == l.url) { selected = l.url; query = "" }
                    }
                }
                val cur = Store.m3uLists.firstOrNull { it.url == selected }
                if (cur != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Text("${entries?.size ?: 0} elementos · ${groups.size} grupos", color = C.muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    IconButton({ reload++ }) { Icon(Icons.Outlined.Refresh, "Actualizar", tint = C.gold) }
                    IconButton({ removing = cur }) { Icon(Icons.Outlined.Delete, "Quitar", tint = C.red) }
                }
                error?.let { Text("No se pudo leer: $it", color = C.red, fontSize = 13.sp) }
                if (cur != null && entries != null && entries!!.isNotEmpty()) {
                    OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        placeholder = { Text("Buscar en la lista…") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.gold, unfocusedBorderColor = C.line, cursorColor = C.gold))
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Chip("Todos", group == null) { group = null } }
                        items(groups) { g -> Chip(g, group == g) { group = g } }
                    }
                }
            }
        }
        if (selected != null && entries == null) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
        items(shown, key = { it.url + it.name }) { e ->
            Column(Modifier.focusClick { player.playDirect(e.name, e.url, e.headers) }.background(C.surface).padding(8.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(8.dp)).background(C.card), contentAlignment = Alignment.Center) {
                    if (e.logo != null) AsyncImage(e.logo, e.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp))
                    else Text(e.name.take(2).uppercase(), color = C.gold, fontSize = 26.sp, fontWeight = FontWeight.Black)
                }
                Text(e.name, color = C.text, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start,
                    modifier = Modifier.padding(top = 6.dp))
                Text(e.group, color = C.muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (shown.size >= 3000) item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Mostrando 3000. Usa el buscador o los grupos para ver el resto.", color = C.muted, fontSize = 12.sp)
        }
    }

    if (adding) AddListDialog(close = { adding = false }) { l -> Store.addM3u(l); selected = l.url; reload = 0; adding = false }
    removing?.let { l ->
        AlertDialog(onDismissRequest = { removing = null }, containerColor = C.surface,
            title = { Text("Quitar lista", color = C.text) }, text = { Text("¿Quitar \"${l.name}\"?", color = C.muted) },
            confirmButton = { TextButton({ Store.removeM3u(l); if (selected == l.url) selected = Store.m3uLists.firstOrNull()?.url; removing = null }) { Text("Quitar", color = C.red) } },
            dismissButton = { TextButton({ removing = null }) { Text("Cancelar", color = C.muted) } })
    }
}

@Composable
private fun AddListDialog(close: () -> Unit, onAdd: (M3uList) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = close, containerColor = C.surface,
        title = { Text("Añadir lista M3U", color = C.text) },
        text = {
            Column {
                Field("Nombre (ej. Canales, Películas)", name) { name = it }
                Field("Dirección de la lista (http://…)", url) { url = it.trim() }
                Text("Funciona con .m3u, .m3u8 y enlaces get.php?username=…&type=m3u_plus", color = C.muted, fontSize = 12.sp)
                err?.let { Text(it, color = C.red, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            }
        },
        confirmButton = {
            if (busy) CircularProgressIndicator(color = C.gold, modifier = Modifier.size(24.dp))
            else TextButton({
                val u = url.trim().let { if (it.startsWith("http")) it else "http://$it" }
                if (url.isBlank()) { err = "Pega la dirección"; return@TextButton }
                busy = true; err = null
                scope.launch {
                    runCatching { M3u.load(u, force = true) }
                        .onSuccess { onAdd(M3uList(name.ifBlank { "Lista ${Store.m3uLists.size + 1}" }, u)) }
                        .onFailure { err = "No se pudo leer: ${it.message}" }
                    busy = false
                }
            }) { Text("Añadir", color = C.gold) }
        },
        dismissButton = { TextButton(close) { Text("Cancelar", color = C.muted) } })
}
