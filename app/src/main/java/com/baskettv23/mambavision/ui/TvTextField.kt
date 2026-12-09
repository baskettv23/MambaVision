package com.baskettv23.mambavision.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Campo de texto que en la TV NO abre el teclado solo al pasar con el control.
 * En la TV se ve como un botón: al darle OK se abre una ventanita para escribir.
 * En el teléfono es un campo normal.
 */
@Composable
fun TvTextField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    password: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val visual = if (password) PasswordVisualTransformation() else VisualTransformation.None
    val colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.gold, unfocusedBorderColor = C.line, cursorColor = C.gold, focusedLabelColor = C.gold)
    if (!isTv()) {
        OutlinedTextField(value, onChange, modifier = modifier, singleLine = true,
            label = label?.let { { Text(it) } }, placeholder = placeholder?.let { { Text(it) } }, leadingIcon = leadingIcon,
            visualTransformation = visual, keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard),
            shape = RoundedCornerShape(12.dp), colors = colors)
        return
    }
    var editing by remember { mutableStateOf(false) }
    val shown = when {
        value.isEmpty() -> placeholder ?: ""
        password -> "•".repeat(value.length.coerceAtMost(16))
        else -> value
    }
    Row(modifier.heightIn(min = 56.dp).background(C.bg, RoundedCornerShape(12.dp)).border(1.dp, C.line, RoundedCornerShape(12.dp))
        .focusClick(RoundedCornerShape(12.dp)) { editing = true }.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (leadingIcon != null) { leadingIcon(); Spacer(Modifier.width(10.dp)) }
        Column(Modifier.weight(1f)) {
            if (label != null) Text(label, color = C.muted, fontSize = 12.sp)
            Text(shown, color = if (value.isEmpty()) C.muted else C.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("OK para escribir", color = C.muted, fontSize = 11.sp)
    }
    if (editing) {
        var text by remember { mutableStateOf(value) }
        val fr = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(150); runCatching { fr.requestFocus() } }
        fun done() { onChange(text); editing = false }
        AlertDialog(onDismissRequest = { editing = false }, containerColor = C.surface,
            title = { Text(label ?: placeholder ?: "Escribir", color = C.text) },
            text = {
                OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(fr),
                    visualTransformation = visual,
                    keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { done() }),
                    shape = RoundedCornerShape(12.dp), colors = colors)
            },
            confirmButton = { TextButton({ done() }) { Text("Listo", color = C.gold) } },
            dismissButton = { TextButton({ editing = false }) { Text("Cancelar", color = C.muted) } })
    }
}
