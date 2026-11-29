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

    /** Por qué se cerró el proceso del motor (Android 11+), incluido fallo nativo. */
    fun exitReason(ctx: Context): String? {
        if (android.os.Build.VERSION.SDK_INT < 30) return null
        return runCatching {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.getHistoricalProcessExitReasons(ctx.packageName, 0, 10)
                .firstOrNull { it.processName.endsWith(":torrent") && System.currentTimeMillis() - it.timestamp < 10 * 60_000 }
                ?.let {
                    val why = when (it.reason) {
                        2 -> "Android lo terminó (señal ${it.status})"; 3 -> "Poca memoria"; 4 -> "Error de Java"
                        5 -> "Fallo nativo (señal ${it.status})"; 6 -> "No respondía (ANR)"; 10 -> "Cerrado por el usuario"
                        13 -> "Cerrado por el sistema"; else -> "código ${it.reason}"
                    }
                    "Motivo: $why ${it.description ?: ""}"
                }
        }.getOrNull()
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
