package com.baskettv23.mambavision.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import com.baskettv23.mambavision.BuildConfig
import com.baskettv23.mambavision.core.Store
import com.baskettv23.mambavision.core.Updater
import com.baskettv23.mambavision.data.Source
import com.baskettv23.mambavision.data.Tmdb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val accents = listOf(
    "Dorado" to 0xFFE6B33EL, "Rojo" to 0xFFE5484DL, "Naranja" to 0xFFF08C2EL, "Verde" to 0xFF3CCB6AL,
    "Cian" to 0xFF2EC4D6L, "Azul" to 0xFF4C8DFFL, "Morado" to 0xFF9B6BFFL, "Rosa" to 0xFFFF5FA2L,
)
private val langs = listOf("es-MX" to "Español (Latino)", "es-ES" to "Español (España)", "en-US" to "English")

@Composable
private fun Label(t: String) = Text(t, color = C.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var checkingDebrid by remember { mutableStateOf(false) }
    var debridResult by remember { mutableStateOf<String?>(null) }
    var cacheMb by remember { mutableStateOf(0.0) }
    var update by remember { mutableStateOf<Updater.Release?>(null) }
    var progress by remember { mutableStateOf<Int?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    fun refreshCache() { scope.launch { cacheMb = withContext(Dispatchers.IO) { dirSize(ctx.cacheDir) } / 1048576.0 } }
    fun save() { Store.saveSettings() }
    LaunchedEffect(Unit) { refreshCache() }

    fun saveAndVerify() {
        save(); saving = true
        scope.launch {
            val tmdbOk = Store.tmdbKey.isNotBlank() && Tmdb.validate()
            val src = if (Store.hasSource) runCatching { Source.load(force = true) } else null
            saving = false
            toast(when {
                !tmdbOk -> "Guardado. Ojo: la API key de TMDB falta o no es válida"
                src == null -> "Guardado. TMDB OK"
                src.isFailure -> "Guardado. Fuente con error: ${src.exceptionOrNull()?.message}"
                else -> "Guardado. ${src.getOrNull()}"
            })
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 32.dp)) {
        Text("Ajustes", color = C.text, fontSize = 26.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(1f)) {
                Panel("FUENTE DE CONTENIDO", Icons.Outlined.Dns) {
                    Label("Catálogo (pósters, sinopsis, tráilers)")
                    Field("API key o token de TMDB", Store.tmdbKey) { Store.tmdbKey = it }
                    TextButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.themoviedb.org/settings/api"))) }) {
                        Text("Conseguir key gratis en themoviedb.org", color = C.gold)
                    }
                    Label("Video (tu proveedor)")
                    if (com.baskettv23.mambavision.core.License.managed) {
                        Text("Tu lista ya viene configurada con tu código. No tienes que poner nada.", color = C.green, fontSize = 14.sp,
                            modifier = Modifier.padding(vertical = 6.dp))
                    } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                        Chip("Xtream Codes", Store.sourceType == "xtream") { Store.sourceType = "xtream" }
                        Chip("Lista M3U", Store.sourceType == "m3u") { Store.sourceType = "m3u" }
                    }
                    if (Store.sourceType == "xtream") {
                        Field("Servidor (http://dominio:puerto)", Store.xtHost) { Store.xtHost = it }
                        Field("Usuario", Store.xtUser) { Store.xtUser = it }
                        Field("Contraseña", Store.xtPass, password = true) { Store.xtPass = it }
                    } else {
                        Field("URL de la lista M3U principal", Store.m3uUrl) { Store.m3uUrl = it }
                        Text("Puedes añadir todas las listas que quieras en la pestaña Listas.", color = C.muted, fontSize = 12.sp)
                    }
                    }
                    Text("Los add-ons .json se manejan en la pestaña Add-ons.", color = C.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(10.dp))
                    if (saving) CircularProgressIndicator(color = C.gold, modifier = Modifier.size(32.dp))
                    else MambaButton("Guardar y verificar", Icons.Filled.Save, primary = true) { saveAndVerify() }
                }
                if (com.baskettv23.mambavision.core.License.enabled) {
                    Spacer(Modifier.height(16.dp))
                    Panel("MI CÓDIGO", Icons.Outlined.Key) {
                        val lic = com.baskettv23.mambavision.core.License
                        Text(lic.token, color = C.gold, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                        Text(lic.label, color = C.muted, fontSize = 13.sp)
                        Spacer(Modifier.height(10.dp))
                        MambaButton("Cambiar código", Icons.Outlined.SwapHoriz) {
                            confirm = "¿Salir de este código? Vas a tener que escribir uno nuevo." to { lic.logout() }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                LinkPanel()
                Spacer(Modifier.height(16.dp))
                Panel("REAL-DEBRID Y TORBOX", Icons.Outlined.Bolt) {
                    Text("Convierten los torrents en enlaces directos: abren rápido y puedes saltar a cualquier parte.", color = C.muted, fontSize = 12.sp)
                    Field("API key de Real-Debrid", Store.rdKey, password = true) { Store.rdKey = it }
                    TextButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://real-debrid.com/apitoken"))) }) { Text("Sacar key en real-debrid.com/apitoken", color = C.gold) }
                    Field("API key de TorBox", Store.tbKey, password = true) { Store.tbKey = it }
                    TextButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://torbox.app/settings"))) }) { Text("Sacar key en torbox.app/settings", color = C.gold) }
                    Label("Usar para los torrents")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("auto" to "Auto", "rd" to "Real-Debrid", "tb" to "TorBox", "off" to "Motor propio").forEach { (k, n) ->
                            Chip(n, Store.debrid == k) { Store.debrid = k; save() }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (checkingDebrid) CircularProgressIndicator(color = C.gold, modifier = Modifier.size(28.dp))
                    else MambaButton("Guardar y probar", Icons.Filled.Save) {
                        save(); checkingDebrid = true
                        scope.launch {
                            val out = buildList {
                                if (Store.rdKey.isNotBlank()) add("Real-Debrid: " + runCatching { com.baskettv23.mambavision.data.Debrid.check("rd") }.getOrElse { "❌ ${it.message}" })
                                if (Store.tbKey.isNotBlank()) add("TorBox: " + runCatching { com.baskettv23.mambavision.data.Debrid.check("tb") }.getOrElse { "❌ ${it.message}" })
                            }
                            checkingDebrid = false
                            debridResult = out.ifEmpty { listOf("Pega al menos una API key") }.joinToString("\n")
                        }
                    }
                    debridResult?.let { Text(it, color = C.text, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
                }
                Spacer(Modifier.height(16.dp))
                Panel("COLORES", Icons.Outlined.Palette) {
                    Label("Color principal de la app")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        accents.take(4).forEach { (n, c) -> Swatch(n, c) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        accents.drop(4).forEach { (n, c) -> Swatch(n, c) }
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Panel("REPRODUCCIÓN", Icons.Outlined.PlayCircle) {
                    Label("Calidad preferida")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Store.qualities.forEach { q -> Chip(q, Store.quality == q) { Store.quality = q; save() } }
                    }
                    Label("Adelantar / retroceder")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15, 30).forEach { n -> Chip("$n seg", Store.seekSec == n) { Store.seekSec = n; save() } }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Pasar al siguiente episodio al terminar", color = C.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Switch(Store.autoNext, { Store.autoNext = it; save() },
                            colors = SwitchDefaults.colors(checkedTrackColor = C.gold, checkedThumbColor = Color.Black))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Reproducir torrents de los add-ons", color = C.text, fontSize = 15.sp)
                            Text("Se ven mientras descargan; usa datos y espacio temporal", color = C.muted, fontSize = 12.sp)
                        }
                        Switch(Store.torrents, { Store.torrents = it; save() },
                            colors = SwitchDefaults.colors(checkedTrackColor = C.gold, checkedThumbColor = Color.Black))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Tráiler al pararte en un póster", color = C.text, fontSize = 15.sp)
                            Text("Con el control: espera 1.5 s encima de una película y sale su tráiler", color = C.muted, fontSize = 12.sp)
                        }
                        Switch(Store.trailerPreview, { Store.trailerPreview = it; save() },
                            colors = SwitchDefaults.colors(checkedTrackColor = C.gold, checkedThumbColor = Color.Black))
                    }
                    Label("Idioma de títulos y sinopsis")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        langs.forEach { (k, n) -> Chip(n, Store.lang == k) { Store.lang = k; save(); clearHomeCache() } }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Panel("MANTENIMIENTO", Icons.Outlined.Build) {
                    ActionRow(Icons.Outlined.SystemUpdate, if (progress != null) "Descargando… ${progress}%" else "Buscar actualizaciones (OTA)") {
                        if (progress != null) return@ActionRow
                        scope.launch {
                            runCatching { Updater.check() }
                                .onSuccess { if (it == null) toast("Ya tienes la última versión (v${BuildConfig.VERSION_NAME})") else update = it }
                                .onFailure { toast("No se pudo buscar: ${it.message}") }
                        }
                    }
                    ActionRow(Icons.Outlined.Refresh, "Recargar catálogo de mi fuente") { saveAndVerify() }
                    ActionRow(Icons.Outlined.CleaningServices, "Limpiar caché (%.1f MB)".format(cacheMb)) {
                        scope.launch {
                            withContext(Dispatchers.IO) { ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() } }
                            ctx.imageLoader.memoryCache?.clear()
                            refreshCache(); toast("Caché limpia")
                        }
                    }
                    ActionRow(Icons.Outlined.History, "Borrar historial de reproducción") {
                        confirm = "¿Borrar todo el historial y el progreso?" to { Store.clearHistory(); toast("Historial borrado") }
                    }
                    ActionRow(Icons.Outlined.PlaylistRemove, "Vaciar Mi lista") {
                        confirm = "¿Vaciar Mi lista?" to { Store.clearList(); toast("Mi lista vacía") }
                    }
                    ActionRow(Icons.Outlined.RestartAlt, "Restablecer colores y preferencias") {
                        confirm = "¿Volver a los colores y preferencias de fábrica? (tu fuente y listas no se tocan)" to {
                            Store.accent = 0xFFE6B33EL; Store.quality = "Auto"; Store.seekSec = 10; Store.autoNext = true; Store.lang = "es-MX"
                            save(); clearHomeCache(); toast("Listo")
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("MambaVision v${BuildConfig.VERSION_NAME} · ID ${Store.deviceId}", color = C.muted, fontSize = 12.sp)
                Text("Usa la API de TMDB pero no está avalado ni certificado por TMDB.", color = C.muted, fontSize = 11.sp)
            }
        }
    }

    update?.let { r ->
        AlertDialog(onDismissRequest = { update = null }, containerColor = C.surface,
            title = { Text("Versión ${r.version} disponible", color = C.text) },
            text = { Text("¿Descargar e instalar ahora?", color = C.muted) },
            confirmButton = { TextButton({
                update = null; progress = 0
                scope.launch {
                    runCatching { Updater.install(ctx, r) { p -> progress = p } }.onFailure { toast(it.message ?: "Error") }
                    progress = null
                }
            }) { Text("Actualizar", color = C.gold) } },
            dismissButton = { TextButton({ update = null }) { Text("Luego", color = C.muted) } })
    }
    confirm?.let { (msg, action) ->
        AlertDialog(onDismissRequest = { confirm = null }, containerColor = C.surface,
            title = { Text("Confirmar", color = C.text) }, text = { Text(msg, color = C.muted) },
            confirmButton = { TextButton({ confirm = null; action() }) { Text("Sí", color = C.red) } },
            dismissButton = { TextButton({ confirm = null }) { Text("No", color = C.muted) } })
    }
}

@Composable
private fun Swatch(name: String, color: Long) {
    val sel = Store.accent == color
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp)) {
        Box(Modifier.size(42.dp).background(Color(color), CircleShape)
            .then(if (sel) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
            .focusClick(RoundedCornerShape(21.dp)) { Store.accent = color; Store.saveSettings() },
            contentAlignment = Alignment.Center) {
            if (sel) Icon(Icons.Filled.Check, null, tint = Color.Black)
        }
        Text(name, color = if (sel) C.text else C.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
    }
}
