package com.baskettv23.mambavision.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baskettv23.mambavision.BuildConfig
import com.baskettv23.mambavision.R
import com.baskettv23.mambavision.data.Media

/** Cada sección del menú con su propio color. */
enum class Tab(val title: String, val icon: ImageVector, val color: Color) {
    Home("Inicio", Icons.Outlined.Home, Color(0xFFFFB020)),
    Movies("Películas", Icons.Outlined.Movie, Color(0xFFFF4D5E)),
    Series("Series", Icons.Outlined.Tv, Color(0xFF4C8DFF)),
    Search("Buscar", Icons.Outlined.Search, Color(0xFF22D3EE)),
    Lists("Listas", Icons.Outlined.PlaylistPlay, Color(0xFF3CCB6A)),
    Addons("Add-ons", Icons.Outlined.Extension, Color(0xFFA472FF)),
    Profile("Perfil", Icons.Outlined.Person, Color(0xFFFF6FB5)),
    Settings("Ajustes", Icons.Outlined.Settings, Color(0xFFB8C4D9)),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MambaTheme { TvFit { Gate(onExit = { finish() }) } } }
    }
}

@Composable
fun Root(onExit: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val stack = remember { mutableStateListOf<Media>() }
    val player = remember { PlayController(ctx.applicationContext, scope) { stack.clear(); tab = Tab.Profile } }
    val open: (Media) -> Unit = { stack.add(it) }

    val saga = com.baskettv23.mambavision.data.Sagas.opened
    BackHandler(enabled = stack.isNotEmpty() || saga != null || tab != Tab.Home) {
        when {
            stack.isNotEmpty() -> stack.removeAt(stack.lastIndex)
            saga != null -> com.baskettv23.mambavision.data.Sagas.opened = null
            else -> tab = Tab.Home
        }
    }

    var menuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { com.baskettv23.mambavision.data.Addons.refreshAll() } }
    // add-ons que vienen puestos de fábrica (se añaden una sola vez; si lo quitas, no vuelve)
    LaunchedEffect(Unit) {
        val url = "https://mg.homelabx.qzz.io/manifest.json"
        val st = com.baskettv23.mambavision.core.Store
        if (st.addons.none { it.url == url } && st.once("addon_mg"))
            runCatching { com.baskettv23.mambavision.data.Addons.install(url) }.onFailure { st.forgetOnce("addon_mg") }
    }
    // carga tu Xtream/listas al abrir la app, así "Ver ahora" no tiene que esperar
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (com.baskettv23.mambavision.core.Store.hasSource) runCatching { com.baskettv23.mambavision.data.Source.load() }
        }
    }
    var lastCrash by remember { mutableStateOf(com.baskettv23.mambavision.torrent.Crash.take(ctx, "app")) }
    Box(Modifier.fillMaxSize().background(C.bg)) {
        val detail = stack.lastOrNull()
        if (detail != null) {
            key(detail.type, detail.id) { DetailScreen(detail, player, open) { stack.removeAt(stack.lastIndex) } }
        } else if (saga != null) {
            key(saga.id) { SagaScreen(saga, open) { com.baskettv23.mambavision.data.Sagas.opened = null } }
        } else {
            Box(Modifier.fillMaxSize().padding(start = RAIL_W.dp)) {
                when (tab) {
                    Tab.Home -> HomeScreen(player, open) { tab = Tab.Profile }
                    Tab.Movies -> BrowseScreen("movie", open)
                    Tab.Series -> BrowseScreen("tv", open)
                    Tab.Search -> SearchScreen(open)
                    Tab.Lists -> ListsScreen(player)
                    Tab.Addons -> AddonsScreen(open)
                    Tab.Profile -> ProfileScreen { tab = Tab.Settings }
                    Tab.Settings -> SettingsScreen()
                }
            }
            SideMenu(tab, menuOpen, { menuOpen = it }, { tab = it; menuOpen = false }, onExit)
        }
        if (detail == null) TrailerPreviewOverlay()
        player.Dialogs()
        lastCrash?.let { c ->
            AlertDialog(onDismissRequest = { lastCrash = null }, containerColor = C.surface,
                title = { Text("La app se cerró la última vez", color = C.text) },
                text = { Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) { Text(c.take(2000), color = C.muted, fontSize = 12.sp) } },
                confirmButton = { TextButton({ lastCrash = null }) { Text("OK", color = C.gold) } },
                dismissButton = { TextButton({
                    (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("error", c))
                    lastCrash = null
                }) { Text("Copiar", color = C.muted) } })
        }
    }
}

const val RAIL_W = 76

/**
 * Cómo se mueven las filas con el control en la TV.
 * Antes cada flecha hacía un pequeño scroll en las dos direcciones y la pantalla "temblaba".
 * Ahora: si el póster ya se ve completo, no se mueve nada; si no, salta de una vez a una
 * posición fija (como Netflix/Google TV), con una animación suave y sin rebote.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private val TvScrollSpec = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    @Suppress("OVERRIDE_DEPRECATION")
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
        androidx.compose.animation.core.tween(durationMillis = 260, easing = androidx.compose.animation.core.FastOutSlowInEasing)

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val margin = containerSize * 0.06f
        val visible = offset >= margin && offset + size <= containerSize - margin
        if (visible) return 0f
        // lleva el elemento a ~12% del inicio (deja ver el anterior)
        val target = containerSize * 0.12f
        return if (size > containerSize - target) offset else offset - target
    }
}

/**
 * En la TV todo se veía muy grande y pegado a los bordes:
 * achica la interfaz (caben más pósters) y deja margen para el "overscan" del televisor.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TvFit(content: @Composable () -> Unit) {
    if (!isTv()) { content(); return }
    val d = androidx.compose.ui.platform.LocalDensity.current
    Box(Modifier.fillMaxSize().background(C.bg)) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * 0.72f, d.fontScale),
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides TvScrollSpec,
        ) {
            Box(Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 18.dp)) { content() }
        }
    }
}

/**
 * Menú en la esquina izquierda al estilo Nuvio: una barra de íconos flotante
 * que se abre con nombres al tocar el logo o al moverte con el control remoto.
 */
@Composable
fun SideMenu(tab: Tab, open: Boolean, setOpen: (Boolean) -> Unit, onTab: (Tab) -> Unit, onExit: () -> Unit) {
    var focusCount by remember { mutableIntStateOf(0) }
    val expanded = open || focusCount > 0
    val width by animateDpAsState(if (expanded) 232.dp else 60.dp, label = "rail")

    if (open) Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(
        interactionSource = remember { MutableInteractionSource() }, indication = null) { setOpen(false) })

    Column(
        Modifier.fillMaxHeight().displayCutoutPadding().statusBarsPadding().navigationBarsPadding()
            .padding(start = 8.dp, top = 10.dp, bottom = 10.dp)
            .width(width)
            .clip(RoundedCornerShape(30.dp))
            .background(Brush.verticalGradient(listOf(Color(0xF2131A28), Color(0xF20B0F18))))
            .border(1.dp, C.line, RoundedCornerShape(30.dp))
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable { setOpen(!open) }.padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(R.drawable.ic_logo), "Menú", Modifier.size(36.dp))
            if (expanded) {
                Spacer(Modifier.width(10.dp))
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(color = C.text)) { append("MAMBA") }
                    withStyle(SpanStyle(color = C.gold)) { append("VISION") }
                }, fontSize = 17.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
            }
        }
        Spacer(Modifier.height(10.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Tab.entries.forEach { t -> MenuItem(t.icon, t.title, t == tab, expanded, { focusCount += if (it) 1 else -1 }, t.color) { onTab(t) } }
        }
        MenuItem(Icons.Outlined.PowerSettingsNew, "Salir", false, expanded, { focusCount += if (it) 1 else -1 }, Color(0xFFFF4D5E), onExit)
        if (expanded) Text("v${BuildConfig.VERSION_NAME}", color = C.muted, fontSize = 11.sp, modifier = Modifier.padding(start = 14.dp, top = 4.dp))
        val lic = com.baskettv23.mambavision.core.License.label
        if (expanded && lic.isNotBlank()) Text(lic, color = C.gold, fontSize = 11.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 14.dp, top = 2.dp))
    }
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, selected: Boolean, expanded: Boolean, onFocus: (Boolean) -> Unit, color: Color, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().height(46.dp)
            .onFocusChanged { if (it.isFocused != focused) { focused = it.isFocused; onFocus(it.isFocused) } }
            .clip(shape)
            .background(when { selected -> color.copy(alpha = .22f); focused -> color.copy(alpha = .14f); else -> Color.Transparent })
            .then(if (focused) Modifier.border(1.5.dp, color, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, label, tint = if (selected || focused) color else color.copy(alpha = .75f), modifier = Modifier.size(24.dp))
        if (expanded) {
            Spacer(Modifier.width(14.dp))
            Text(label, color = if (selected || focused) color else C.muted, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 15.sp, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
fun Logo(size: Int = 34) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.ic_logo), null, Modifier.size(size.dp))
        Spacer(Modifier.width(10.dp))
        Text(buildAnnotatedString {
            withStyle(SpanStyle(color = C.text)) { append("MAMBA") }
            withStyle(SpanStyle(color = C.gold)) { append("VISION") }
        }, fontSize = (size * 0.66).sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
    }
}
