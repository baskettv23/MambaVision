package com.baskettv23.mambavision.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baskettv23.mambavision.core.Link
import kotlinx.coroutines.launch

/** Ajustes → Teléfono y TV: recibir (en la TV) o enviar (desde el teléfono). */
@Composable
fun LinkPanel() {
    val tv = isTv()
    var receiving by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    Panel("TELÉFONO Y TV", Icons.Outlined.CastConnected) {
        Text("Pasa todo (keys, fuente, add-ons, Mi lista, Seguir viendo) del teléfono a la TV por el Wi-Fi de la casa.",
            color = C.muted, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MambaButton("Recibir del teléfono", Icons.Outlined.Tv, primary = tv) { receiving = true }
            MambaButton("Enviar a la TV", Icons.Outlined.PhoneAndroid, primary = !tv) { sending = true }
        }
    }
    if (receiving) ReceiveDialog { receiving = false }
    if (sending) SendDialog { sending = false }
}

@Composable
private fun ReceiveDialog(close: () -> Unit) {
    val ctx = LocalContext.current
    var started by remember { mutableStateOf<String?>(null) }
    var received by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        started = runCatching { Link.startReceiver(ctx.applicationContext); "ok" }.getOrElse { "error: ${it.message}" }
        Link.onReceived = { done -> received = "✅ Recibido: " + done.joinToString(", ") }
        onDispose { Link.onReceived = null; Link.stopReceiver(ctx.applicationContext) }
    }
    val ip = remember { Link.ip() }
    AlertDialog(onDismissRequest = close, containerColor = C.surface,
        title = { Text("Recibir del teléfono", color = C.text) },
        text = {
            Column {
                if (started?.startsWith("error") == true) Text("No se pudo abrir: $started", color = C.red)
                Text("Código", color = C.muted, fontSize = 13.sp)
                Text(Link.pin, color = C.gold, fontSize = 44.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.height(8.dp))
                Text("En el teléfono: MambaVision → Ajustes → Enviar a la TV, y escribe el código.", color = C.text, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Text("O abre en el navegador del teléfono:", color = C.muted, fontSize = 13.sp)
                Text(if (ip != null) "http://$ip:${Link.PORT}" else "(conecta la TV al Wi-Fi)", color = C.gold, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("El teléfono y la TV tienen que estar en el mismo Wi-Fi. Deja esta ventana abierta.", color = C.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                received?.let { Text(it, color = C.green, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp)) }
            }
        },
        confirmButton = { TextButton(close) { Text(if (received != null) "Listo" else "Cerrar", color = C.gold) } })
}

@Composable
private fun SendDialog(close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tvs = remember { mutableStateListOf<Link.Tv>() }
    var host by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        val stop = Link.discover(ctx.applicationContext) { t ->
            if (tvs.none { it.host == t.host }) tvs += t
            if (host.isBlank()) host = t.host
        }
        onDispose { stop() }
    }
    AlertDialog(onDismissRequest = close, containerColor = C.surface,
        title = { Text("Enviar a la TV", color = C.text) },
        text = {
            Column {
                Text("1. En la TV: Ajustes → Recibir del teléfono.", color = C.muted, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                if (tvs.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = C.gold, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(10.dp))
                    Text("Buscando TVs en tu Wi-Fi…", color = C.muted, fontSize = 13.sp)
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tvs.forEach { t -> Chip(t.name.removePrefix("MambaVision "), host == t.host) { host = t.host } }
                }
                Field("IP de la TV (si no aparece)", host) { host = it }
                Field("Código que sale en la TV", pin) { pin = it.filter(Char::isDigit).take(4) }
                result?.let { Text(it, color = if (it.startsWith("✅")) C.green else C.red, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            if (busy) CircularProgressIndicator(color = C.gold, modifier = Modifier.size(24.dp))
            else TextButton({
                if (host.isBlank() || pin.length != 4) { result = "❌ Falta la TV o el código"; return@TextButton }
                busy = true
                scope.launch { result = runCatching { Link.send(host.trim(), pin) }.getOrElse { "❌ No conecta con la TV: ${it.message}" }; busy = false }
            }) { Text("Enviar todo", color = C.gold) }
        },
        dismissButton = { TextButton(close) { Text("Cerrar", color = C.muted) } })
}
