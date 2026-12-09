package com.baskettv23.mambavision.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.launch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.baskettv23.mambavision.core.Store
import com.baskettv23.mambavision.data.Media
import com.baskettv23.mambavision.data.Tmdb
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

private class HomeData(
    val hero: List<Media>,
    val top: List<Media>,
    val acclaimed: List<Media>,
    val nowPlaying: List<Media>,
    val trendingTv: List<Media>,
    val popular: List<Media>,
    val upcoming: List<Media>,
    val topMovies: List<Media>,
)

private var cache: HomeData? = null

/** Al cambiar el idioma, Inicio vuelve a cargar. */
fun clearHomeCache() { cache = null }

@Composable
fun HomeScreen(player: PlayController, open: (Media) -> Unit, goProfile: () -> Unit) {
    if (Store.tmdbKey.isBlank()) {
        Box(Modifier.fillMaxSize().padding(top = 30.dp)) {
            Message("Bienvenido a MambaVision", "Para ver el catálogo, pega tu API key gratis de TMDB (themoviedb.org) en Perfil.", "Ir a Perfil", goProfile)
        }
        return
    }
    var data by remember { mutableStateOf(cache) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(reload, Store.tmdbKey, Store.lang) {
        if (cache != null && data != null && reload == 0) return@LaunchedEffect
        error = null
        runCatching {
            coroutineScope {
                val trend = async { Tmdb.trending("all", "day") }
                val topM = async { Tmdb.trending("movie", "week") }
                val acc = async { Tmdb.topRated("tv") }
                val now = async { Tmdb.nowPlaying() }
                val tv = async { Tmdb.trending("tv", "week") }
                val pop = async { Tmdb.popular("movie") }
                val up = async { Tmdb.upcoming() }
                val best = async { Tmdb.topRated("movie") }
                HomeData(trend.await().filter { it.backdrop != null }.take(8), topM.await(), acc.await(), now.await(),
                    tv.await(), pop.await(), up.await(), best.await())
            }
        }.onSuccess { data = it; cache = it }.onFailure { error = it.message }
    }

    val d = data
    val homeList = androidx.compose.foundation.lazy.rememberLazyListState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val openAddon: (com.baskettv23.mambavision.data.AddonItem) -> Unit = { item ->
        scope.launch {
            val m = runCatching { com.baskettv23.mambavision.data.Addons.resolve(item) }.getOrNull()
            if (m != null) open(m) else android.widget.Toast.makeText(ctx, "No encontré la ficha de \"${item.name}\"", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    when {
        d == null && error != null -> Box(Modifier.fillMaxSize().padding(top = 30.dp)) {
            Message("No se pudo cargar", "Revisa tu internet o tu API key de TMDB.\n${error ?: ""}", "Reintentar") { reload++ }
        }
        d == null -> Box(Modifier.fillMaxSize().padding(top = 60.dp)) { Loading() }
        else -> LazyColumn(Modifier.fillMaxSize(), state = homeList, contentPadding = PaddingValues(bottom = 40.dp)) {
            item { Hero(d.hero, player, open, homeList) }
            item { ContinueRow(Store.history.filter { !it.finished && it.position > 0 }.take(15), player::resume) }
            item { Top10Row("Top 10 películas de la semana", d.top, open) }
            item { MarvelRow(open) }
            item { SagasRow() }
            // catálogos de tus add-ons (se pueden quitar de Inicio con el ícono 🏠 en Add-ons)
            Store.addons.toList().filter { Store.onHome(it.url) }.forEach { a ->
                a.catalogs.forEach { c -> item(key = "home-${a.url}-${c.type}-${c.id}") { CatalogRow(a, c, openAddon) } }
            }
            item { PosterRow("Mi lista", Store.myList.toList(), open) }
            item { PosterRow("Series aclamadas", d.acclaimed, open) }
            item { PosterRow("Estrenos en cines", d.nowPlaying, open) }
            item { PosterRow("Series en tendencia", d.trendingTv, open) }
            item { PosterRow("Películas populares", d.popular, open) }
            item { PosterRow("Próximamente", d.upcoming, open) }
            item { PosterRow("Las mejor valoradas", d.topMovies, open) }
            com.baskettv23.mambavision.data.Collections.list.toList().forEach { c ->
                item(key = "col-" + c.id) {
                    Text(c.title, color = C.gold, fontSize = 22.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(start = 24.dp, top = 30.dp))
                }
                c.folders.forEachIndexed { i, f -> item(key = "colf-${c.id}-$i") { CollectionRow(f, open) } }
            }
        }
    }
}

@Composable
private fun Hero(items: List<Media>, player: PlayController, open: (Media) -> Unit, list: androidx.compose.foundation.lazy.LazyListState) {
    if (items.isEmpty()) return
    var idx by remember { mutableIntStateOf(0) }
    val tv = isTv()
    val scope = rememberCoroutineScope()
    val firstFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    // cambia solo cada 8 s (también en la TV: los botones no se rehacen, así el control no pierde el foco)
    LaunchedEffect(items) { while (true) { delay(8000); idx = (idx + 1) % items.size } }
    LaunchedEffect(Unit) { if (tv) { delay(400); runCatching { firstFocus.requestFocus() } } }
    val scale = androidx.compose.ui.platform.LocalDensity.current.density / androidx.compose.ui.platform.LocalContext.current.resources.displayMetrics.density
    val h = (LocalConfiguration.current.screenHeightDp / scale * (if (scale < 1f) 0.78f else 0.92f)).coerceIn(340f, 900f)
    val m = items[idx]
    // al subir con el control a los botones, enseña el póster grande completo
    val toTop = Modifier.onFocusChanged { if (it.hasFocus || it.isFocused) scope.launch { list.animateScrollToItem(0) } }
    Box(Modifier.fillMaxWidth().height(h.dp)) {
        Crossfade(m, animationSpec = tween(800), label = "hero") { cur ->
            Box(Modifier.fillMaxSize()) {
                AsyncImage(cur.backdrop, cur.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xF0080B12), Color(0x99080B12), Color(0x22080B12)))))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to C.bg)))
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 32.dp, bottom = 26.dp).fillMaxWidth(0.72f)) {
            GoldBadge("DESTACADO EN MAMBA")
            Spacer(Modifier.height(12.dp))
            Crossfade(m, animationSpec = tween(600), label = "heroText") { cur ->
                Column {
                    Text(cur.title, color = C.text, fontSize = 40.sp, fontWeight = FontWeight.Black, maxLines = 2, lineHeight = 44.sp, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    Text(listOf("TMDB ${cur.ratingText}", cur.year, cur.typeLabel).filter { it.isNotBlank() }.joinToString("  ·  "),
                        color = C.gold, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text(cur.overview, color = Color(0xFFD5DAE4), fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 21.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(toTop, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MambaButton("Ver ahora", Icons.Filled.PlayArrow, primary = true, modifier = Modifier.focusRequester(firstFocus)) { if (m.isMovie) player.playMovie(m) else open(m) }
                if (items.size > 1) MambaButton("Siguiente", Icons.Filled.SkipNext) { idx = (idx + 1) % items.size }
                MambaButton("Detalles", Icons.Filled.Info) { open(m) }
                val inList = Store.inList(m)
                MambaButton(if (inList) "En mi lista" else "Mi lista", if (inList) Icons.Filled.Check else Icons.Filled.Add) { Store.toggleList(m) }
            }
        }
        // puntitos: cuál destacado se está viendo
        Row(Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 30.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.indices.forEach { i ->
                Box(Modifier.size(if (i == idx) 22.dp else 8.dp, 8.dp).background(if (i == idx) C.gold else Color(0x66FFFFFF), androidx.compose.foundation.shape.RoundedCornerShape(4.dp)))
            }
        }
    }
}

/** Fila de una carpeta de colección: carga sus títulos cuando aparece en pantalla. */
@Composable
private fun CollectionRow(f: com.baskettv23.mambavision.data.ColFolder, open: (Media) -> Unit) {
    var items by remember(f) { mutableStateOf<List<Media>?>(null) }
    LaunchedEffect(f, Store.lang) { items = com.baskettv23.mambavision.data.Collections.items(f) }
    val list = items
    if (list == null) { SectionTitle(f.title); Box(Modifier.height(60.dp)) { Loading() }; return }
    PosterRow(f.title, list, open)
}

/** Todas las películas de Marvel (MCU) numeradas en orden cronológico de la historia. */
@Composable
private fun MarvelRow(open: (Media) -> Unit) {
    var list by remember { mutableStateOf(com.baskettv23.mambavision.data.Marvel.cached()) }
    LaunchedEffect(Unit) { if (list == null) list = runCatching { com.baskettv23.mambavision.data.Marvel.load() }.getOrNull() }
    list?.let { NumberedRow("Marvel en orden cronológico", it, "MCU", open) }
}
