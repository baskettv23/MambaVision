package com.baskettv23.mambavision.core

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Código de acceso (token) que se crea en el panel web (carpeta docs/ del repo).
 *
 * ⬇️ Pega aquí los mismos datos de Supabase que pusiste en el panel
 * (Supabase → Project Settings → API). Si se quedan vacíos, la app abre sin pedir código.
 */
object License {
    const val SUPABASE_URL = "https://hshyakowvgmapijfvxis.supabase.co"
    const val SUPABASE_KEY = "sb_publishable_eqAgqs_9IIrNFnvgNO7mkA_gHerPIxo"

    val enabled get() = SUPABASE_URL.isNotBlank() && SUPABASE_KEY.isNotBlank()

    /** Cuánto tiempo deja entrar sin internet si el código ya se había comprobado. */
    private const val OFFLINE_GRACE = 3L * 24 * 3600 * 1000

    sealed interface State {
        data object Ok : State
        data object Checking : State
        data class Locked(val msg: String) : State
    }

    private lateinit var sp: SharedPreferences
    var state by mutableStateOf<State>(State.Ok); private set
    var token by mutableStateOf(""); private set
    var expires by mutableStateOf(0L); private set
    var demo by mutableStateOf(false); private set
    var message by mutableStateOf(""); private set
    private var lastOk = 0L

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("mambavision_license", Context.MODE_PRIVATE)
        token = sp.getString("token", "") ?: ""
        expires = sp.getLong("expires", 0)
        demo = sp.getBoolean("demo", false)
        message = sp.getString("message", "") ?: ""
        lastOk = sp.getLong("lastOk", 0)
        state = when {
            !enabled -> State.Ok
            token.isBlank() -> State.Locked("")
            cachedValid() -> State.Ok          // entra de una vez y se comprueba por detrás
            else -> State.Checking
        }
    }

    private fun cachedValid(): Boolean {
        val now = System.currentTimeMillis()
        return expires > now && now - lastOk < OFFLINE_GRACE
    }

    /** "Vence en 12 días", "Demo: quedan 5 h"… */
    val label: String get() {
        if (!enabled || expires == 0L) return ""
        val ms = expires - System.currentTimeMillis()
        if (ms <= 0) return "Código vencido"
        val h = ms / 3_600_000
        val t = if (h < 48) "$h h" else "${h / 24} días"
        return if (demo) "Demo: quedan $t" else "Vence en $t"
    }

    private suspend fun rpc(fn: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${SUPABASE_URL.trimEnd('/')}/rest/v1/rpc/$fn")
            .header("apikey", SUPABASE_KEY)
            .header("User-Agent", Http.UA)
            // las llaves viejas (anon, empiezan con eyJ) también van como Bearer; las nuevas sb_publishable_ no
            .apply { if (SUPABASE_KEY.startsWith("eyJ")) header("Authorization", "Bearer $SUPABASE_KEY") }
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        Http.client.newCall(req).execute().use { r ->
            val b = r.body?.string() ?: ""
            if (!r.isSuccessful) throw HttpError(r.code, b)
            JSONObject(b)
        }
    }

    private fun deviceName() = listOf(Build.MANUFACTURER, Build.MODEL).joinToString(" ").trim().take(60)

    private fun accept(o: JSONObject) {
        token = o.optString("token", token)
        expires = o.optLong("expires")
        demo = o.optBoolean("demo")
        message = o.optString("message")
        lastOk = System.currentTimeMillis()
        sp.edit().putString("token", token).putLong("expires", expires).putBoolean("demo", demo)
            .putString("message", message).putLong("lastOk", lastOk).apply()
        state = State.Ok
    }

    /** Comprueba el código guardado (al abrir y cada pocas horas). */
    suspend fun check() {
        if (!enabled) { state = State.Ok; return }
        if (token.isBlank()) { state = State.Locked(""); return }
        try {
            val o = rpc("validate_token", JSONObject().put("p_token", token).put("p_device", Store.deviceId).put("p_device_name", deviceName()))
            if (o.optBoolean("ok")) accept(o) else state = State.Locked(o.optString("msg", "Código no válido"))
        } catch (e: Exception) {
            state = if (cachedValid()) State.Ok
            else State.Locked("No se pudo comprobar tu código. Revisa la conexión a internet y vuelve a intentar.")
        }
    }

    /** Lo que el cliente escribe en la pantalla de activación. Devuelve el error o null si entró. */
    suspend fun activate(code: String): String? = try {
        val o = rpc("validate_token", JSONObject().put("p_token", code.trim()).put("p_device", Store.deviceId).put("p_device_name", deviceName()))
        if (o.optBoolean("ok")) { accept(o); null } else o.optString("msg", "Código no válido")
    } catch (e: Exception) { "Sin conexión con el servidor (${e.message?.take(80)})" }

    /** Botón "Probar gratis": una demo por equipo. */
    suspend fun requestDemo(): String? = try {
        val o = rpc("request_demo", JSONObject().put("p_device", Store.deviceId).put("p_device_name", deviceName()))
        if (o.optBoolean("ok")) { accept(o); null } else o.optString("msg", "No se pudo crear la prueba")
    } catch (e: Exception) { "Sin conexión con el servidor (${e.message?.take(80)})" }

    /** Para "Cambiar código" en Ajustes. */
    fun logout() {
        token = ""; expires = 0; lastOk = 0
        sp.edit().clear().apply()
        state = State.Locked("")
    }
}
