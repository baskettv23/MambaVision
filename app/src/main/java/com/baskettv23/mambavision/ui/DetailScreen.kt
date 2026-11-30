package com.baskettv23.mambavision.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.baskettv23.mambavision.core.Store
import com.baskettv23.mambavision.data.Details
import com.baskettv23.mambavision.data.Episode
import com.baskettv23.mambavision.data.Media
import com.baskettv23.mambavision.data.Tmdb

@Composable
fun DetailScreen(start: Media, player: PlayController, open: (Media) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    var d by remember { mutableStateOf<Details?>(null) }
    var similar by remember { mutableStateOf<List<Media>>(emptyList()) }
    var season by remember { mutableIntStateOf(1) }
    var episodes by remember { mutableStateOf<List<Episode>>(emptyList()) }
    var epLoading by remember { mutableStateOf(false) }

    LaunchedEffect(start) {
        runCatching { Tmdb.details(start) }.onSuccess { det ->
            d = det
            val last = Store.history.firstOrNull { it.media.type == "tv" && it.media.id == start.id }
            season = last?.season ?: det.seasons.firstOrNull()?.number ?: 1
        }
        similar = runCatching { Tmdb.similar(start) }.getOrDefault(emptyList())
    }
    LaunchedEffect(season, d) {
        if (start.isMovie || d == null) return@LaunchedEffect
        epLoading = true
        episodes = runCatching { Tmdb.season(start.id, season) }.getOrDefault(emptyList())
        epLoading = false
    }

    val m = d?.media ?: start
    LazyColumn(Modifier.fillMaxSize().background(C.bg), contentPadding = PaddingValues(bottom = 40.dp)) {
        item {
            Box(Modifier.fillMaxWidth().heightIn(min = 380.dp)) {
                AsyncImage(m.backdrop ?: m.poster, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0xF5080B12), Color(0xB3080B12), Color(0x33080B12)))))
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to C.bg)))
                Row(Modifier.statusBarsPadding().displayCutoutPadding().padding(start = 20.dp, top = 10.dp, end = 32.dp, bottom = 20.dp)) {
                    Column {
                        IconButton(back, Modifier.clip(CircleShape).background(Color(0x99111723))) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = C.text)
                        }
                        Spacer(Modifier.height(12.dp))
                        Box(Modifier.padding(start = 12.dp).width(150.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(C.card)) {
                            AsyncImage(m.poster, m.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                    Spacer(Modifier.width(28.dp))
                    Column(Modifier.padding(top = 50.dp).weight(1f)) {
                        Text(m.title, color = C.text, fontSize = 34.sp, fontWeight = FontWeight.Black, lineHeight = 38.sp)
                        if (m.originalTitle.isNotBlank() && m.originalTitle != m.title)
                            Text(m.originalTitle, color = C.muted, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        val det = d
                        val meta = listOfNotNull(
                            "TMDB ${m.ratingText}", m.year.ifBlank { null }, m.typeLabel,
                            det?.certification?.ifBlank { null },
                            det?.runtime?.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60}h ${it % 60}min" else "${it}min" },
                            det?.seasons?.takeIf { !m.isMovie && it.isNotEmpty() }?.let { "${it.size} temporada${if (it.size > 1) "s" else ""}" },
                        )
                        Text(meta.joinToString("  ·  "), color = C.gold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        if (det != null && det.genres.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(det.genres.joinToString(" • "), color = C.muted, fontSize = 13.sp)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(m.overview.ifBlank { "Sin sinopsis en español." }, color = Color(0xFFD5DAE4), fontSize = 14.sp, lineHeight = 20.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (m.isMovie) {
                                val e = Store.entry("movie:${m.id}")
                                val fr = remember { androidx.compose.ui.focus.FocusRequester() }
                                val tv = isTv()
                                LaunchedEffect(Unit) { if (tv) { kotlinx.coroutines.delay(300); runCatching { fr.requestFocus() } } }
                                val resume = e != null && !e.finished && e.position > 0
                                MambaButton(if (resume) "Continuar" else "Ver ahora", Icons.Filled.PlayArrow, primary = true, modifier = Modifier.focusRequester(fr)) {
                                    if (resume) player.resume(e!!) else player.playMovie(m)
                                }
                                // con progreso guardado: también "Ver ahora" para buscar las versiones otra vez
                                if (resume) MambaButton("Ver ahora", Icons.Filled.Search) { player.playMovie(m) }
                            } else {
                                val last = Store.history.firstOrNull { it.media.type == "tv" && it.media.id == m.id }
                                MambaButton(if (last != null) "Continuar ${last.label}" else "Ver T1 · E1", Icons.Filled.PlayArrow, primary = true) {
                                    if (last != null && !last.finished) player.resume(last)
                                    else if (last != null) player.playEpisode(m, last.season, last.episode + 1, "")
                                    else player.playEpisode(m, d?.seasons?.firstOrNull()?.number ?: 1, 1, episodes.firstOrNull()?.name ?: "")
                                }
                                if (last != null && !last.finished)
                                    MambaButton("Ver ahora", Icons.Filled.Search) { player.playEpisode(m, last.season, last.episode, last.epTitle) }
                            }
                            det?.trailerKey?.let { k -> MambaButton("Tráiler", Icons.Filled.Movie) { openTrailer(ctx, k) } }
                            val inList = Store.inList(m)
                            MambaButton(if (inList) "En mi lista" else "Mi lista", if (inList) Icons.Filled.Check else Icons.Filled.Add) { Store.toggleList(m) }
                        }
                    }
                }
            }
        }

        val det = d
        if (det == null) item { Loading() }

        if (det != null && !m.isMovie && det.seasons.isNotEmpty()) {
            item {
                SectionTitle("Episodios")
                LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(det.seasons) { s -> Chip(s.name.ifBlank { "Temporada ${s.number}" }, s.number == season) { season = s.number } }
                }
                Spacer(Modifier.height(10.dp))
            }
            if (epLoading) item { Loading() }
            else items(episodes, key = { "ep${it.season}x${it.number}" }) { ep ->
                val watched = Store.history.firstOrNull { it.key == "tv:${m.id}:${ep.season}:${ep.number}" }
                Row(Modifier.padding(horizontal = 24.dp, vertical = 6.dp).fillMaxWidth()
                    .focusClick { player.playEpisode(m, ep.season, ep.number, ep.name) }
                    .background(C.surface).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(170.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(C.card)) {
                        AsyncImage(ep.still ?: m.backdrop, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        Icon(Icons.Filled.PlayCircle, null, tint = Color(0xE6FFFFFF), modifier = Modifier.align(Alignment.Center).size(36.dp))
                        if (watched != null) LinearProgressIndicator(progress = { if (watched.finished) 1f else watched.progress }, color = C.gold,
                            trackColor = Color(0x66FFFFFF), modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${ep.number}. ${ep.name}", color = C.text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (ep.runtime > 0) Text("${ep.runtime} min", color = C.muted, fontSize = 12.sp)
                        Text(ep.overview, color = C.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        if (det != null && det.cast.isNotEmpty()) item {
            SectionTitle("Reparto")
            LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(det.cast) { p ->
                    Column(Modifier.width(90.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(80.dp).clip(CircleShape).background(C.card), contentAlignment = Alignment.Center) {
                            if (p.photo != null) AsyncImage(p.photo, p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            else Icon(Icons.Filled.Person, null, tint = C.muted)
                        }
                        Text(p.name, color = C.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                        Text(p.role, color = C.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        item { PosterRow("Te puede gustar", similar, open) }
    }
}
