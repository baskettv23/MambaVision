package com.baskettv23.mambavision.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.baskettv23.mambavision.core.WatchEntry
import com.baskettv23.mambavision.data.Media

/** ¿Es un televisor (Google TV / Android TV)? */
@Composable
fun isTv(): Boolean {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return remember { ctx.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK) }
}

/** Clic + borde dorado cuando tiene el foco (control remoto). */
@Composable
fun Modifier.focusClick(shape: RoundedCornerShape = RoundedCornerShape(10.dp), onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (focused) 1.04f else 1f, androidx.compose.animation.core.tween(120), label = "focus")
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clip(shape)
        .then(if (focused) Modifier.border(3.dp, C.gold, shape) else Modifier)
        .clickable(interactionSource = src, indication = LocalIndication.current, onClick = onClick)
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 24.dp, top = 18.dp, bottom = 10.dp))
}

@Composable
fun RatingChip(m: Media, modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xCC0B0F18)).padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Star, null, tint = C.gold, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(3.dp))
        Text(m.ratingText, color = C.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Poster(m: Media, width: Int = 118, onClick: () -> Unit) {
    Column(Modifier.width(width.dp)) {
        Box(Modifier.width(width.dp).aspectRatio(2f / 3f).onFocusChanged { TrailerPreview.onFocus(m, it.isFocused) }.focusClick(onClick = onClick).background(C.card)) {
            AsyncImage(m.poster, m.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (m.poster == null) Text(m.title, color = C.muted, fontSize = 12.sp, modifier = Modifier.align(Alignment.Center).padding(8.dp))
            RatingChip(m, Modifier.align(Alignment.TopEnd).padding(5.dp))
        }
        Text(m.title, color = C.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp))
        Text(listOf(m.year, m.typeLabel).filter { it.isNotBlank() }.joinToString(" · "), color = C.muted, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
fun PosterRow(title: String, items: List<Media>, onOpen: (Media) -> Unit) {
    if (items.isEmpty()) return
    SectionTitle(title)
    LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items, key = { "${it.type}${it.id}" }) { Poster(it) { onOpen(it) } }
    }
}

/** Fila Top 10 con números grandes, como la de Kronos. */
@Composable
fun Top10Row(title: String, items: List<Media>, onOpen: (Media) -> Unit) = NumberedRow(title, items.take(10), "TOP 10", onOpen)

/** Fila con números grandes (Top 10, Marvel en orden…). */
@Composable
fun NumberedRow(title: String, items: List<Media>, badge: String, onOpen: (Media) -> Unit) {
    if (items.isEmpty()) return
    SectionTitle(title)
    LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(items, key = { _, m -> "$badge${m.type}${m.id}" }) { i, m ->
            // con 2 cifras la tarjeta es más ancha para que el número no tape el póster
            val src = remember { MutableInteractionSource() }
            val focused by src.collectIsFocusedAsState()
            val shape = RoundedCornerShape(14.dp)
            val zoom by androidx.compose.animation.core.animateFloatAsState(if (focused) 1.06f else 1f, androidx.compose.animation.core.tween(120), label = "num")
            Box(Modifier.width(if (i >= 9) 250.dp else 196.dp).height(196.dp)
                .graphicsLayer { scaleX = zoom; scaleY = zoom }
                .clip(shape)
                .background(if (focused) C.gold.copy(alpha = .22f) else C.surface)
                .border(if (focused) 4.dp else 1.dp, if (focused) C.gold else C.line, shape)
                .onFocusChanged { TrailerPreview.onFocus(m, it.isFocused) }
                .clickable(interactionSource = src, indication = null) { onOpen(m) }) {
                Text("${i + 1}", color = if (focused) C.gold else C.number, fontSize = 118.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.align(Alignment.BottomStart).offset(x = 4.dp, y = 30.dp))
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).width(124.dp).height(182.dp).clip(RoundedCornerShape(10.dp)).background(C.card)) {
                    AsyncImage(m.poster, m.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(badge, color = C.gold, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xCC0B0F18)).padding(horizontal = 5.dp, vertical = 3.dp))
                        RatingChip(m)
                    }
                }
            }
        }
    }
}

@Composable
fun ContinueRow(items: List<WatchEntry>, onPlay: (WatchEntry) -> Unit) {
    if (items.isEmpty()) return
    SectionTitle("Seguir viendo")
    LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items, key = { it.key }) { e ->
            Column(Modifier.width(230.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).focusClick { onPlay(e) }.background(C.card)) {
                    AsyncImage(e.media.backdrop ?: e.media.poster, e.media.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Color(0x55000000)))
                    Text("▶", color = Color.White, fontSize = 30.sp, modifier = Modifier.align(Alignment.Center))
                    LinearProgressIndicator(
                        progress = { e.progress }, color = C.gold, trackColor = Color(0x66FFFFFF),
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                    )
                }
                Text(e.media.title, color = C.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                if (e.label.isNotEmpty()) Text("${e.label}  ${e.epTitle}", color = C.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun MambaButton(text: String, icon: ImageVector?, primary: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(if (primary) 50 else 12)
    Row(
        modifier.height(48.dp)
            .then(if (primary) Modifier.background(Color.White, shape) else Modifier.background(C.surface, shape).border(1.dp, C.line, shape))
            .focusClick(RoundedCornerShape(if (primary) 24.dp else 12.dp), onClick)
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = if (primary) Color.Black else C.text, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(10.dp)) }
        Text(text, color = if (primary) Color.Black else C.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

@Composable
fun GoldBadge(text: String) {
    Text(text, color = C.gold, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
        modifier = Modifier.border(BorderStroke(1.dp, C.gold.copy(alpha = .7f)), RoundedCornerShape(8.dp))
            .background(Color(0x66000000), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 5.dp))
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.gold) }
}

@Composable
fun Message(title: String, body: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(body, color = C.muted, fontSize = 14.sp)
        if (action != null) { Spacer(Modifier.height(16.dp)); MambaButton(action, null, true, onClick = onAction) }
    }
}
