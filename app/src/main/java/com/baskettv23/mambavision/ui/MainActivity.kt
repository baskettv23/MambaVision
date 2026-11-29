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

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Inicio", Icons.Outlined.Home),
    Movies("Películas", Icons.Outlined.Movie),
    Series("Series", Icons.Outlined.Tv),
    Search("Buscar", Icons.Outlined.Search),
    Addons("Add-ons", Icons.Outlined.Extension),
    Profile("", Icons.Outlined.Person),
    Settings("Ajustes", Icons.Outlined.Settings),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MambaTheme { Root(onExit = { finish() }) } }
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

    BackHandler(enabled = stack.isNotEmpty() || tab != Tab.Home) {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else tab = Tab.Home
    }

    Box(Modifier.fillMaxSize().background(C.bg)) {
        val detail = stack.lastOrNull()
        if (detail != null) {
            key(detail.type, detail.id) { DetailScreen(detail, player, open) { stack.removeAt(stack.lastIndex) } }
        } else {
            when (tab) {
                Tab.Home -> HomeScreen(player, open) { tab = Tab.Profile }
                Tab.Movies -> BrowseScreen("movie", open)
                Tab.Series -> BrowseScreen("tv", open)
                Tab.Search -> SearchScreen(open)
                Tab.Addons -> AddonsScreen(open)
                Tab.Profile -> ProfileScreen { tab = Tab.Settings }
                Tab.Settings -> SettingsScreen()
            }
            TopBar(tab, { tab = it }, onExit)
        }
        player.Dialogs()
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

@Composable
fun TopBar(tab: Tab, onTab: (Tab) -> Unit, onExit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xF2080B12), Color(0xA0080B12), Color.Transparent)))
            .statusBarsPadding().displayCutoutPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Logo()
        Spacer(Modifier.width(14.dp))
        Row(
            Modifier.clip(RoundedCornerShape(28.dp)).background(Color(0xB3111723)).border(1.dp, C.line, RoundedCornerShape(28.dp)).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tab.entries.filter { it != Tab.Settings }.forEach { t ->
                val sel = t == tab
                Row(
                    Modifier.then(if (sel) Modifier.background(Color(0xFF2A3244), RoundedCornerShape(24.dp)).border(1.dp, Color(0xFF3B465E), RoundedCornerShape(24.dp)) else Modifier)
                        .focusClick(RoundedCornerShape(24.dp)) { onTab(t) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(t.icon, t.label, tint = if (sel) C.text else C.muted, modifier = Modifier.size(20.dp))
                    if (t.label.isNotEmpty()) {
                        Spacer(Modifier.width(7.dp))
                        Text(t.label, color = if (sel) C.text else C.muted, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text("v${BuildConfig.VERSION_NAME}", color = C.muted, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Spacer(Modifier.width(6.dp))
        IconButton({ onTab(Tab.Settings) }, Modifier.then(if (tab == Tab.Settings) Modifier.background(Color(0xFF2A3244), RoundedCornerShape(50)) else Modifier)) {
            Icon(Icons.Outlined.Settings, "Ajustes", tint = if (tab == Tab.Settings) C.gold else C.muted)
        }
        IconButton(onExit) { Icon(Icons.Outlined.PowerSettingsNew, "Salir", tint = C.muted) }
    }
}

