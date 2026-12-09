package com.baskettv23.mambavision.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.baskettv23.mambavision.data.Media
import com.baskettv23.mambavision.data.Saga
import com.baskettv23.mambavision.data.SagaDetail
import com.baskettv23.mambavision.data.Sagas

/** Fila de Inicio con todas las sagas. */
@Composable
fun SagasRow() {
    var list by remember { mutableStateOf(Sagas.list) }
    LaunchedEffect(Unit) { if (list == null) list = runCatching { Sagas.load() }.getOrNull() }
    val l = list ?: return
    if (l.isEmpty()) return
    SectionTitle("Sagas · películas en orden")
    LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(l, key = { "saga${it.id}" }) { s ->
            Column(Modifier.width(260.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).focusClick(RoundedCornerShape(12.dp)) { Sagas.opened = s }.background(C.card)) {
                    AsyncImage(s.backdrop ?: s.poster, s.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xE6000000))))
                    Text(s.name.replace(Regex("(?i)\\s*[-–—]?\\s*(colecci[oó]n|collection|saga)\\s*"), " ").trim(), color = Color.White,
                        fontWeight = FontWeight.Black, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
                    Text("SAGA", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(C.gold, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
    }
}

/** Pantalla de una saga: sus películas numeradas en orden de estreno. */
@Composable
fun SagaScreen(s: Saga, open: (Media) -> Unit, back: () -> Unit) {
    var d by remember(s.id) { mutableStateOf<SagaDetail?>(null) }
    var err by remember(s.id) { mutableStateOf(false) }
    LaunchedEffect(s.id) { runCatching { Sagas.detail(s) }.onSuccess { d = it }.onFailure { err = true } }
    val tv = isTv()
    val firstFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(d) { if (tv && d != null) { kotlinx.coroutines.delay(300); runCatching { firstFocus.requestFocus() } } }

    LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize().background(C.bg),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().height(300.dp)) {
                AsyncImage(d?.saga?.backdrop ?: s.backdrop, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0xF0080B12), Color(0x66080B12)))))
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to C.bg)))
                IconButton(back, Modifier.padding(12.dp).clip(CircleShape).background(Color(0x99111723))) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = C.text)
                }
                Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 16.dp).fillMaxWidth(0.75f)) {
                    GoldBadge("SAGA")
                    Spacer(Modifier.height(8.dp))
                    Text(d?.saga?.name ?: s.name, color = C.text, fontSize = 34.sp, fontWeight = FontWeight.Black)
                    d?.let { Text("${it.movies.size} películas · en orden de estreno", color = C.gold, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                    d?.overview?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = Color(0xFFD5DAE4), fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
        if (d == null && !err) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
        if (err) item(span = { GridItemSpan(maxLineSpan) }) { Message("No se pudo cargar", "Revisa tu internet o tu API key de TMDB.") }
        itemsIndexed(d?.movies.orEmpty(), key = { _, m -> m.id }) { i, m ->
            Column(Modifier.then(if (i == 0) Modifier.focusRequester(firstFocus) else Modifier)) {
                Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).focusClick(RoundedCornerShape(10.dp)) { open(m) }.background(C.card)) {
                    AsyncImage(m.poster, m.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Text("${i + 1}", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                            .background(Color(0xCC000000), RoundedCornerShape(8.dp)).border(2.dp, C.gold, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 2.dp))
                    RatingChip(m, Modifier.align(Alignment.TopEnd).padding(5.dp))
                }
                Text(m.title, color = C.text, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                Text(m.year.ifBlank { "Próximamente" }, color = C.muted, fontSize = 11.sp)
            }
        }
    }
}
