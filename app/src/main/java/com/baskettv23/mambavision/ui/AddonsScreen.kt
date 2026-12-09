package com.baskettv23.mambavision.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.baskettv23.mambavision.core.Store
import com.baskettv23.mambavision.data.Addon
import com.baskettv23.mambavision.data.AddonCatalog
import com.baskettv23.mambavision.data.AddonItem
import com.baskettv23.mambavision.data.Addons
import com.baskettv23.mambavision.data.Media
import com.baskettv23.mambavision.data.Tmdb
import kotlinx.coroutines.launch

@Composable
fun AddonsScreen(open: (Media) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<Addon?>(null) }
    var opening by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf<String?>(null) }
    var testResult by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun add() {
        if (url.isBlank()) return
        adding = true; error = null
        scope.launch {
            runCatching { Addons.install(url) }
                .onSuccess { url = ""; Toast.makeText(ctx, "Add-on \"${it.name}\" añadido", Toast.LENGTH_SHORT).show() }
                .onFailure { error = "No se pudo añadir: ${it.message}" }
            adding = false
        }
    }

    fun openItem(item: AddonItem) {
        if (Store.tmdbKey.isBlank()) { Toast.makeText(ctx, "Pega tu API key de TMDB en Perfil", Toast.LENGTH_SHORT).show(); return }
        opening = true
        scope.launch {
            val m = runCatching { Addons.resolve(item) }.getOrNull()
            opening = false
            if (m != null) open(m) else Toast.makeText(ctx, "No encontré la ficha de \"${item.name}\"", Toast.LENGTH_SHORT).show()
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 24.dp, bottom = 40.dp)) {
        item {
            Column(Modifier.padding(horizontal = 24.dp)) {
                Text("Add-ons", color = C.text, fontSize = 26.sp, fontWeight = FontWeight.Black)
                Text("Pega la dirección de un add-on (termina en .json, por ejemplo …/manifest.json). Sus catálogos salen aquí y sus enlaces se usan en Ver ahora.",
                    color = C.muted, fontSize = 13.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TvTextField(url, { url = it; error = null }, modifier = Modifier.weight(1f),
                        placeholder = "https://…/manifest.json", leadingIcon = { Icon(Icons.Outlined.Link, null) })
                    Spacer(Modifier.width(12.dp))
                    if (adding) CircularProgressIndicator(color = C.gold, modifier = Modifier.size(32.dp))
                    else MambaButton("Añadir", Icons.Filled.Add, primary = true) { add() }
                }
                error?.let { Text(it, color = C.red, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            }
        }

        item { CollectionsPanel() }

        if (Store.addons.isEmpty()) item { Message("Sin add-ons todavía", "Cuando añadas uno, aparece aquí con sus catálogos.") }

        items(Store.addons.toList(), key = { "a" + it.url }) { a ->
            Row(Modifier.padding(horizontal = 24.dp, vertical = 6.dp).fillMaxWidth().background(C.surface, RoundedCornerShape(16.dp))
                .border(1.dp, C.line, RoundedCornerShape(16.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(C.card), contentAlignment = Alignment.Center) {
                    if (a.logo != null) AsyncImage(a.logo, a.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(4.dp))
                    else Icon(Icons.Outlined.Extension, null, tint = C.gold)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.name, color = C.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    val caps = listOfNotNull(
                        if (a.catalogs.isNotEmpty()) "${a.catalogs.size} catálogo${if (a.catalogs.size > 1) "s" else ""}" else null,
                        if (a.searchCatalogs.isNotEmpty()) "búsqueda" else null,
                        if (a.hasStreams) "enlaces para Ver ahora" else null,
                    ).ifEmpty { listOf("solo información") }
                    Text(caps.joinToString(" · "), color = C.gold, fontSize = 12.sp)
                    if (a.description.isNotBlank()) Text(a.description, color = C.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(a.url, color = C.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (testing == a.url) CircularProgressIndicator(color = C.gold, modifier = Modifier.size(22.dp))
                else IconButton({
                    testing = a.url
                    scope.launch { val r = Addons.test(a); testing = null; testResult = a.name to r }
                }) { Icon(Icons.Outlined.NetworkCheck, "Probar", tint = C.gold) }
                if (a.catalogs.isNotEmpty()) IconButton({ Store.toggleHome(a.url) }) {
                    Icon(Icons.Outlined.Home, if (Store.onHome(a.url)) "Quitar de Inicio" else "Mostrar en Inicio",
                        tint = if (Store.onHome(a.url)) C.gold else C.muted.copy(alpha = .4f))
                }
                IconButton({ Store.moveAddon(a, true) }) { Icon(Icons.Outlined.KeyboardArrowUp, "Subir", tint = C.muted) }
                IconButton({ Store.moveAddon(a, false) }) { Icon(Icons.Outlined.KeyboardArrowDown, "Bajar", tint = C.muted) }
                IconButton({ remove = a }) { Icon(Icons.Outlined.Delete, "Quitar", tint = C.red) }
            }
        }

        Store.addons.toList().forEach { a ->
            a.catalogs.forEach { c -> item(key = "c${a.url}${c.type}${c.id}") { CatalogRow(a, c, ::openItem) } }
        }
    }

    if (opening) AlertDialog(onDismissRequest = {}, confirmButton = {}, containerColor = C.surface,
        text = { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(color = C.gold, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(14.dp)); Text("Abriendo…", color = C.muted) } })

    testResult?.let { (n, r) ->
        AlertDialog(onDismissRequest = { testResult = null }, containerColor = C.surface,
            title = { Text("Prueba: $n", color = C.text) }, text = { Text(r, color = C.muted) },
            confirmButton = { TextButton({ testResult = null }) { Text("OK", color = C.gold) } })
    }

    remove?.let { a ->
        AlertDialog(onDismissRequest = { remove = null }, containerColor = C.surface,
            title = { Text("Quitar add-on", color = C.text) }, text = { Text("¿Quitar \"${a.name}\"?", color = C.muted) },
            confirmButton = { TextButton({ Store.removeAddon(a); remove = null }) { Text("Quitar", color = C.red) } },
            dismissButton = { TextButton({ remove = null }) { Text("Cancelar", color = C.muted) } })
    }
}

@Composable
fun CatalogRow(a: Addon, c: AddonCatalog, onOpen: (AddonItem) -> Unit) {
    var items by remember { mutableStateOf<List<AddonItem>?>(null) }
    LaunchedEffect(a.url, c.id, c.type) { items = runCatching { Addons.catalog(a, c).distinctBy { it.id + it.type } }.getOrDefault(emptyList()) }
    val list = items
    if (list != null && list.isEmpty()) return
    SectionTitle("${c.name} · ${if (c.type == "series") "Series" else "Películas"} — ${a.name}")
    if (list == null) { Loading(); return }
    LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(list, key = { it.id + it.type }) { it2 ->
            Column(Modifier.width(118.dp)) {
                Box(Modifier.width(118.dp).aspectRatio(2f / 3f).focusClick { onOpen(it2) }.background(C.card)) {
                    AsyncImage(it2.poster, it2.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    if (it2.poster == null) Text(it2.name, color = C.muted, fontSize = 12.sp, modifier = Modifier.align(Alignment.Center).padding(8.dp))
                }
                Text(it2.name, color = C.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                if (it2.year.isNotBlank()) Text(it2.year, color = C.muted, fontSize = 11.sp)
            }
        }
    }
}

/** Importar colecciones al estilo Nuvio (.json): por dirección o desde un archivo del equipo. */
@Composable
private fun CollectionsPanel() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var remove by remember { mutableStateOf<com.baskettv23.mambavision.data.Collection?>(null) }
    var ownPicker by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    val tv = isTv()

    fun doImport(load: suspend () -> String) {
        busy = true; msg = null
        scope.launch {
            runCatching { com.baskettv23.mambavision.data.Collections.import(load()) }
                .onSuccess { n -> url = ""; clearHomeCache(); msg = true to "Listo: $n colección${if (n > 1) "es" else ""}. Salen en Inicio, al final." }
                .onFailure { msg = false to "No se pudo importar: ${it.message}" }
            busy = false
        }
    }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) doImport {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            }
        }
    }

    Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp).fillMaxWidth().background(C.surface, RoundedCornerShape(16.dp))
        .border(1.dp, C.line, RoundedCornerShape(16.dp)).padding(16.dp)) {
        Text("Colecciones", color = C.text, fontWeight = FontWeight.Black, fontSize = 18.sp)
        Text("Paquetes de filas temáticas (como los de Nuvio): Netflix, estrenos, décadas, anime… Usan TMDB, no traen videos.",
            color = C.muted, fontSize = 12.sp, lineHeight = 17.sp)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TvTextField(url, { url = it; msg = null }, modifier = Modifier.weight(1f),
                placeholder = "https://…/colecciones.json", leadingIcon = { Icon(Icons.Outlined.Link, null) })
            Spacer(Modifier.width(12.dp))
            if (busy) CircularProgressIndicator(color = C.gold, modifier = Modifier.size(32.dp))
            else MambaButton("Importar", Icons.Filled.Add, primary = true) { if (url.isNotBlank()) doImport { url } }
        }
        Spacer(Modifier.height(8.dp))
        if (!busy) MambaButton("Escoger archivo .json", Icons.Outlined.FolderOpen) {
            // en la TV no hay selector de archivos del sistema: usamos el nuestro
            if (tv) ownPicker = true
            else runCatching { picker.launch(arrayOf("application/json", "text/plain", "*/*")) }.onFailure { ownPicker = true }
        }
        if (ownPicker) JsonFilePicker(close = { ownPicker = false }) { f ->
            ownPicker = false
            doImport { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { f.readText() } }
        }
        msg?.let { (ok, t) -> Text(t, color = if (ok) C.green else C.red, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
        com.baskettv23.mambavision.data.Collections.list.toList().forEach { c ->
            Row(Modifier.padding(top = 10.dp).fillMaxWidth().background(C.card, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).focusClick { editing = c.id }.padding(4.dp)) {
                    Text(c.title, color = C.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${c.folders.size} filas · OK para ver y editar", color = C.muted, fontSize = 12.sp)
                }
                IconButton({ editing = c.id }) { Icon(Icons.Outlined.Edit, "Ver filas", tint = C.gold) }
                IconButton({ com.baskettv23.mambavision.data.Collections.moveCollection(c, true); clearHomeCache() }) { Icon(Icons.Outlined.KeyboardArrowUp, "Subir", tint = C.muted) }
                IconButton({ com.baskettv23.mambavision.data.Collections.moveCollection(c, false); clearHomeCache() }) { Icon(Icons.Outlined.KeyboardArrowDown, "Bajar", tint = C.muted) }
                IconButton({ remove = c }) { Icon(Icons.Outlined.Delete, "Quitar", tint = C.red) }
            }
        }
    }

    editing?.let { id ->
        val c = com.baskettv23.mambavision.data.Collections.list.firstOrNull { it.id == id }
        if (c == null) editing = null else FoldersDialog(c) { editing = null; clearHomeCache() }
    }
    remove?.let { c ->
        AlertDialog(onDismissRequest = { remove = null }, containerColor = C.surface,
            title = { Text("Quitar colección", color = C.text) }, text = { Text("¿Quitar \"${c.title}\"?", color = C.muted) },
            confirmButton = { TextButton({ com.baskettv23.mambavision.data.Collections.remove(c); clearHomeCache(); remove = null }) { Text("Quitar", color = C.red) } },
            dismissButton = { TextButton({ remove = null }) { Text("Cancelar", color = C.muted) } })
    }
}

/** Ver las filas de una colección: subir, bajar, renombrar y quitar las que no quieras. */
@Composable
private fun FoldersDialog(c: com.baskettv23.mambavision.data.Collection, close: () -> Unit) {
    val col = com.baskettv23.mambavision.data.Collections
    var renaming by remember { mutableStateOf<Int?>(null) }
    var newName by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, containerColor = C.surface,
        title = { Text("${c.title} · ${c.folders.size} filas", color = C.text) },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(c.folders.size, key = { c.folders[it].id + it }) { i ->
                    val f = c.folders[i]
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).background(C.card, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", color = C.gold, fontWeight = FontWeight.Black, fontSize = 14.sp, modifier = Modifier.width(30.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.title, color = C.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${f.sources.size} fuente(s)", color = C.muted, fontSize = 11.sp)
                        }
                        IconButton({ col.moveFolder(c, i, true) }) { Icon(Icons.Outlined.KeyboardArrowUp, "Subir", tint = C.text) }
                        IconButton({ col.moveFolder(c, i, false) }) { Icon(Icons.Outlined.KeyboardArrowDown, "Bajar", tint = C.text) }
                        IconButton({ renaming = i; newName = f.title }) { Icon(Icons.Outlined.Edit, "Renombrar", tint = C.gold) }
                        IconButton({ col.removeFolder(c, i) }) { Icon(Icons.Outlined.Delete, "Quitar", tint = C.red) }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Listo", color = C.gold) } })
    renaming?.let { i ->
        AlertDialog(onDismissRequest = { renaming = null }, containerColor = C.surface,
            title = { Text("Nombre de la fila", color = C.text) },
            text = { TvTextField(newName, { newName = it }, Modifier.fillMaxWidth(), label = "Nombre") },
            confirmButton = { TextButton({ col.renameFolder(c, i, newName); renaming = null }) { Text("Guardar", color = C.gold) } },
            dismissButton = { TextButton({ renaming = null }) { Text("Cancelar", color = C.muted) } })
    }
}
