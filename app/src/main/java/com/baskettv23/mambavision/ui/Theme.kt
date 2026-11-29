package com.baskettv23.mambavision.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object C {
    val bg = Color(0xFF080B12)
    val surface = Color(0xFF111723)
    val card = Color(0xFF161D2B)
    val line = Color(0xFF263045)
    val gold = Color(0xFFE6B33E)
    val text = Color(0xFFF2F4F8)
    val muted = Color(0xFF8E9AB0)
    val green = Color(0xFF3CCB6A)
    val red = Color(0xFFE5534B)
    val number = Color(0xFF34415A)
}

@Composable
fun MambaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.gold, onPrimary = Color.Black, background = C.bg, surface = C.surface,
            onBackground = C.text, onSurface = C.text, surfaceVariant = C.card, onSurfaceVariant = C.muted,
            secondary = C.gold, outline = C.line,
        ),
        content = content,
    )
}
