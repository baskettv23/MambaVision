package com.baskettv23.mambavision.torrent

import android.content.Context
import java.io.File

/** Guarda el último error para mostrarlo (no se pierde aunque se cierre la app). */
object Crash {
    fun file(ctx: Context, kind: String) = File(ctx.filesDir, "crash_$kind.txt")

    fun save(ctx: Context, kind: String, e: Throwable) {
        runCatching {
            file(ctx, kind).writeText("${java.util.Date()}\n${e.javaClass.name}: ${e.message}\n" +
                e.stackTrace.take(25).joinToString("\n") { "  at $it" } +
                (e.cause?.let { "\nCausa: ${it.javaClass.name}: ${it.message}" } ?: ""))
        }
    }

    /** Lee y borra el error guardado. */
    fun take(ctx: Context, kind: String): String? {
        val f = file(ctx, kind)
        if (!f.exists()) return null
        val t = runCatching { f.readText() }.getOrNull()
        f.delete()
        return t
    }
}
