package com.baskettv23.mambavision.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import java.io.File

private fun dirSize(f: File): Long = if (f.isDirectory) (f.listFiles() ?: emptyArray()).sumOf { dirSize(it) } else f.length()

@Composable
private fun Panel(title: String, icon: ImageVector, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.background(C.surface, RoundedCornerShape(26.dp)).border(1.dp, C.line, RoundedCornerShape(26.dp)).padding(22.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = C.text, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(12.dp))
            Text(title, color = C.text, fontWeight = FontWeight.Black, fontSize = 19.sp, modifier = Modifier.weight(1f))
            trailing()
        }
        Spacer(Modifier.height(14.dp))
        content()
    }
}

@Composable
private fun ActionRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).background(C.card, RoundedCornerShape(14.dp))
        .focusClick(RoundedCornerShape(14.dp), onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = C.text, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(text, color = C.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

@Composable
private fun Stat(value: String, label: String, color: Color, modifier: Modifier) {
    Column(modifier.background(C.surface, RoundedCornerShape(20.dp)).border(1.dp, C.line, RoundedCornerShape(20.dp)).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color, fontSize = 30.sp, fontWeight = FontWeight.Black)
        Text(label, color = C.muted, fontSize = 12.sp)
    }
}

@Composable
private fun Field(label: String, value: String, password: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Uri),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.gold, unfocusedBorderColor = C.line, cursorColor = C.gold, focusedLabelColor = C.gold))
}

@Composable
fun ProfileScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var checking by remember { mutableStateOf(false) }
    var cacheMb by remember { mutableStateOf(0.0) }
    var update by remember { mutableStateOf<Updater.Release?>(null) }
    var progress by remember { mutableStateOf<Int?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    fun refreshCache() { scope.launch { cacheMb = withContext(Dispatchers.IO) { dirSize(ctx.cacheDir) } / 1048576.0 } }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    fun verify() {
        Store.saveSettings()
        checking = true
        scope.launch {
            val tmdbOk = Store.tmdbKey.isNotBlank() && Tmdb.validate()
            val src = if (Store.hasSource) runCatching { Source.load(force = true) } else null
            checking = false
            status = when {
                !tmdbOk -> false to "Falta la API key de TMDB o no es válida"
                src == null && Store.hasStreamAddons -> true to "Cuenta Activa · ${Store.addons.count { it.hasStreams }} add-on(s) con enlaces"
                src == null -> true to "Catálogo activo · Sin fuente de video"
                src.isFailure -> false to "Fuente: ${src.exceptionOrNull()?.message ?: "error"}"
                else -> true to "Cuenta Activa · ${src.getOrNull()}"
            }
        }
    }
    LaunchedEffect(Unit) { refreshCache(); if (Store.tmdbKey.isNotBlank()) verify() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 32.dp, end = 32.dp, top = 80.dp, bottom = 32.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(1f)) {
                Panel("CUENTA Y DISPOSITIVO", Icons.Filled.Person, trailing = {
                    Text("v${BuildConfig.VERSION_NAME}", color = C.gold, fontWeight = FontWeight.Bold,
                        modifier = Modifier.border(1.dp, C.muted, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val st = status
                        when {
                            checking -> { CircularProgressIndicator(color = C.gold, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(12.dp)); Text("Verificando…", color = C.muted) }
                            st == null -> Text("Sin verificar", color = C.muted, fontSize = 16.sp)
                            else -> {
                                Icon(if (st.first) Icons.Filled.Check else Icons.Filled.Close, null, tint = if (st.first) C.green else C.red, modifier = Modifier.size(28.dp))
                                Spacer(Modifier.width(12.dp))
                                Text(st.second, color = if (st.first) C.green else C.red, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Column(Modifier.fillMaxWidth().background(C.bg, RoundedCornerShape(14.dp)).border(1.dp, C.line, RoundedCornerShape(14.dp)).padding(14.dp)) {
                        Text("ID Dispositivo:", color = C.gold, fontFamily = FontFamily.Monospace, fontSize = 18.sp)
                        Text(Store.deviceId, color = C.gold, fontFamily = FontFamily.Monospace, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) { ActionRow(Icons.Outlined.ContentCopy, "Copiar ID") {
                            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("ID", Store.deviceId))
                            toast("ID copiado")
                        } }
                        Box(Modifier.weight(1f)) { ActionRow(Icons.Outlined.Sync, "Verificar Estado") { verify() } }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Stat("${Store.myList.size}", "En mi lista", C.gold, Modifier.weight(1f))
                    Stat("${Store.history.size}", "Vistos", C.gold, Modifier.weight(1f))
                    Stat("%.1f MB".format(cacheMb), "Caché", C.green, Modifier.weight(1f))
                }
                Spacer(Modifier.height(16.dp))
                Panel("FUENTE DE CONTENIDO", Icons.Outlined.Dns) {
                    Text("Catálogo (pósters, sinopsis, tráilers)", color = C.muted, fontSize = 13.sp)
                    Field("API key o token de TMDB", Store.tmdbKey) { Store.tmdbKey = it }
                    TextButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.themoviedb.org/settings/api"))) }) {
                        Text("Conseguir key gratis en themoviedb.org", color = C.gold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Video (tu proveedor)", color = C.muted, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        Chip("Xtream Codes", Store.sourceType == "xtream") { Store.sourceType = "xtream" }
                        Chip("Lista M3U", Store.sourceType == "m3u") { Store.sourceType = "m3u" }
                    }
                    if (Store.sourceType == "xtream") {
                        Field("Servidor (http://dominio:puerto)", Store.xtHost) { Store.xtHost = it }
                        Field("Usuario", Store.xtUser) { Store.xtUser = it }
                        Field("Contraseña", Store.xtPass, password = true) { Store.xtPass = it }
                    } else {
                        Field("URL de la lista M3U (películas/series)", Store.m3uUrl) { Store.m3uUrl = it }
                    }
                    Spacer(Modifier.height(10.dp))
                    MambaButton("Guardar y verificar", Icons.Filled.Save, primary = true) { verify() }
                }
            }
            Column(Modifier.weight(1f)) {
                Panel("PREFERENCIAS Y MANTENIMIENTO", Icons.Outlined.Tune) {
                    ActionRow(Icons.Outlined.HighQuality, "Calidad Preferida: ${Store.quality}") {
                        val i = Store.qualities.indexOf(Store.quality)
                        Store.quality = Store.qualities[(i + 1) % Store.qualities.size]
                        Store.saveSettings()
                    }
                    ActionRow(Icons.Outlined.SystemUpdate, if (progress != null) "Descargando… ${progress}%" else "Buscar Actualizaciones (OTA)") {
                        if (progress != null) return@ActionRow
                        scope.launch {
                            runCatching { Updater.check() }
                                .onSuccess { if (it == null) toast("Ya tienes la última versión") else update = it }
                                .onFailure { toast("No se pudo buscar: ${it.message}") }
                        }
                    }
                    ActionRow(Icons.Outlined.CleaningServices, "Limpiar Caché de Video (%.1f MB)".format(cacheMb)) {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                            }
                            ctx.imageLoader.memoryCache?.clear()
                            refreshCache(); toast("Caché limpia")
                        }
                    }
                    ActionRow(Icons.Outlined.History, "Borrar Historial de Reproducción") {
                        confirm = "¿Borrar todo el historial y el progreso?" to { Store.clearHistory(); toast("Historial borrado") }
                    }
                    ActionRow(Icons.Outlined.PlaylistRemove, "Vaciar Mi Lista") {
                        confirm = "¿Vaciar Mi lista?" to { Store.clearList(); toast("Mi lista vacía") }
                    }
                    ActionRow(Icons.Outlined.Refresh, "Recargar catálogo de mi fuente") { verify() }
                }
                Spacer(Modifier.height(16.dp))
                Text("MambaVision usa TMDB para la información de películas y series. Este producto usa la API de TMDB pero no está avalado ni certificado por TMDB. El video se reproduce desde la fuente que configures.",
                    color = C.muted, fontSize = 11.sp, lineHeight = 15.sp)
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
