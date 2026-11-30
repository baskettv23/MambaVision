package com.baskettv23.mambavision.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baskettv23.mambavision.core.License
import com.baskettv23.mambavision.core.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Decide si se ve la app o la pantalla para poner el código. */
@Composable
fun Gate(onExit: () -> Unit) {
    LaunchedEffect(Unit) { while (true) { License.check(); delay(6L * 3600 * 1000) } }
    when (val s = License.state) {
        License.State.Ok -> Root(onExit)
        else -> TokenScreen(s, onExit)
    }
}

/** Pantalla de activación: el cliente escribe el código que le dio su vendedor. */
@Composable
fun TokenScreen(state: License.State, onExit: () -> Unit) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember(state) { mutableStateOf((state as? License.State.Locked)?.msg.orEmpty()) }

    fun activate() {
        if (busy) return
        if (code.filter { it.isLetterOrDigit() }.length < 8) { error = "Escribe el código completo"; return }
        busy = true
        scope.launch { error = License.activate(code).orEmpty(); busy = false }
    }
    fun demo() {
        if (busy) return
        busy = true
        scope.launch { error = License.requestDemo().orEmpty(); busy = false }
    }

    Box(Modifier.fillMaxSize().background(C.bg).systemBarsPadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Logo(40)
            Spacer(Modifier.height(28.dp))
            if (state is License.State.Checking) {
                CircularProgressIndicator(color = C.gold)
                Spacer(Modifier.height(12.dp))
                Text("Comprobando tu código…", color = C.muted)
            } else Column(
                Modifier.fillMaxWidth().background(C.surface, RoundedCornerShape(26.dp))
                    .border(1.dp, C.line, RoundedCornerShape(26.dp)).padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Activa MambaVision", color = C.text, fontSize = 22.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(6.dp))
                Text("Escribe el código que te dio tu vendedor.", color = C.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { v -> code = v.uppercase().filter { it.isLetterOrDigit() || it == '-' }.take(16); error = "" },
                    placeholder = { Text("XXXX-XXXX-XXXX", fontFamily = FontFamily.Monospace) },
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 20.sp, letterSpacing = 2.sp, textAlign = TextAlign.Center),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { activate() }),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.gold, unfocusedBorderColor = C.line, cursorColor = C.gold),
                )
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(error, color = C.red, fontSize = 14.sp, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(16.dp))
                if (busy) CircularProgressIndicator(color = C.gold, modifier = Modifier.size(36.dp))
                else {
                    MambaButton("Activar", Icons.Outlined.Key, primary = true, modifier = Modifier.fillMaxWidth()) { activate() }
                    Spacer(Modifier.height(10.dp))
                    MambaButton("Probar gratis", Icons.Outlined.CardGiftcard, modifier = Modifier.fillMaxWidth()) { demo() }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("ID de este equipo: ${Store.deviceId}", color = C.muted, fontSize = 12.sp)
            if (License.message.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(License.message, color = C.gold, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(12.dp))
            TextButton(onExit) {
                Icon(Icons.Outlined.PowerSettingsNew, null, tint = C.muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp)); Text("Salir", color = C.muted)
            }
        }
    }
}
