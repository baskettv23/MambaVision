package com.baskettv23.mambavision.core

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.baskettv23.mambavision.data.Addons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Teléfono → TV por la red de la casa (Wi-Fi).
 * La TV abre un servidor con un código de 4 números; el teléfono lo encuentra
 * solo (o por IP) y le manda todo: keys, fuente, add-ons, Mi lista…
 * También se puede abrir http://IP:48770 en el navegador del teléfono.
 */
object Link {
    const val PORT = 48770
    private const val TYPE = "_mambavision._tcp."
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var server: ServerSocket? = null
    private var nsdReg: NsdManager.RegistrationListener? = null
    var pin = ""; private set
    var onReceived: ((List<String>) -> Unit)? = null

    fun ip(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
            .map { it.hostAddress }.firstOrNull { it.startsWith("192.168.") || it.startsWith("10.") || it.startsWith("172.") }
    }.getOrNull()

    // ---------- lado TV: recibir ----------
    fun startReceiver(ctx: Context) {
        if (server != null) return
        pin = (1000..9999).random().toString()
        val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(PORT)) }
        server = ss
        thread(isDaemon = true, name = "link") {
            while (!ss.isClosed) {
                val sock = runCatching { ss.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { handle(ctx, sock) }; runCatching { sock.close() } }
            }
        }
        runCatching {
            val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
            val info = NsdServiceInfo().apply { serviceName = "MambaVision ${Build.MODEL}"; serviceType = TYPE; port = PORT }
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo) {}
                override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) {}
                override fun onServiceUnregistered(i: NsdServiceInfo) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
            }
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l); nsdReg = l
        }
    }

    fun stopReceiver(ctx: Context) {
        runCatching { server?.close() }; server = null
        nsdReg?.let { l -> runCatching { (ctx.getSystemService(Context.NSD_SERVICE) as NsdManager).unregisterService(l) } }
        nsdReg = null
    }

    private fun handle(ctx: Context, sock: Socket) {
        sock.soTimeout = 15000
        val inp = sock.getInputStream()
        // cabecera
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) { val c = inp.read(); if (c < 0) break; head.append(c.toChar()); if (head.length > 16000) break }
        val lines = head.lines()
        val req = lines.firstOrNull() ?: return
        val len = lines.firstOrNull { it.startsWith("Content-Length:", true) }?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
        val body = if (len > 0) ByteArray(len).also { b -> var r = 0; while (r < len) { val n = inp.read(b, r, len - r); if (n < 0) break; r += n } }.toString(Charsets.UTF_8) else ""
        val out = BufferedOutputStream(sock.getOutputStream())
        fun send(code: String, type: String, text: String) {
            val bytes = text.toByteArray()
            out.write("HTTP/1.1 $code\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(bytes); out.flush()
        }
        val path = req.split(' ').getOrNull(1) ?: "/"
        when {
            path.startsWith("/ping") -> send("200 OK", "application/json", JSONObject().put("app", "mambavision").put("name", Build.MODEL).toString())
            req.startsWith("POST") && path.startsWith("/import") -> {
                val q = Regex("pin=(\\d+)").find(path)?.groupValues?.get(1)
                if (q != pin) { send("403 Forbidden", "application/json", """{"ok":false,"error":"Código incorrecto"}"""); return }
                val o = runCatching { JSONObject(body) }.getOrNull() ?: run { send("400 Bad Request", "application/json", """{"ok":false}"""); return }
                // add-ons escritos como direcciones (desde el navegador)
                val urls = o.optString("addonUrls").lines().map { it.trim() }.filter { it.isNotBlank() }
                main.post {
                    val done = Store.importAll(o)
                    onReceived?.invoke(done + if (urls.isNotEmpty()) listOf("${urls.size} add-on(s)") else emptyList())
                }
                if (urls.isNotEmpty()) scope.launch { urls.forEach { u -> runCatching { withContext(Dispatchers.Main) { Addons.install(u) } } } }
                send("200 OK", "application/json", """{"ok":true}""")
            }
            else -> send("200 OK", "text/html", page())
        }
    }

    private fun page() = """<!doctype html><html><head><meta name=viewport content="width=device-width,initial-scale=1">
<title>MambaVision → TV</title><style>
body{background:#080B12;color:#F2F4F8;font-family:sans-serif;margin:0;padding:18px}h1{color:#E6B33E;font-size:22px}
label{display:block;margin:12px 0 4px;color:#8E9AB0;font-size:13px}input,textarea,select{width:100%;box-sizing:border-box;padding:11px;border-radius:10px;border:1px solid #263045;background:#111723;color:#fff;font-size:15px}
button{margin-top:18px;width:100%;padding:14px;border:0;border-radius:24px;background:#E6B33E;color:#000;font-weight:bold;font-size:16px}#r{margin-top:12px;text-align:center}</style></head><body>
<h1>MambaVision · Enviar a la TV</h1><p style="color:#8E9AB0">Llena solo lo que quieras cambiar. El código aparece en la TV.</p>
<label>Código de la TV</label><input id=pin inputmode=numeric maxlength=4>
<label>API key de TMDB</label><input id=tmdb>
<label>Fuente de video</label><select id=srcType><option value="">(sin cambio)</option><option value=xtream>Xtream Codes</option><option value=m3u>Lista M3U</option></select>
<label>Servidor Xtream</label><input id=xtHost placeholder="http://dominio:puerto"><label>Usuario</label><input id=xtUser><label>Contraseña</label><input id=xtPass>
<label>URL lista M3U</label><input id=m3u>
<label>API key Real-Debrid</label><input id=rdKey><label>API key TorBox</label><input id=tbKey>
<label>Add-ons (.json), uno por línea</label><textarea id=addonUrls rows=3></textarea>
<button onclick="go()">Enviar a la TV</button><div id=r></div>
<script>function go(){var o={};['tmdb','srcType','xtHost','xtUser','xtPass','m3u','rdKey','tbKey','addonUrls'].forEach(function(k){var v=document.getElementById(k).value.trim();if(v)o[k]=v});
fetch('/import?pin='+document.getElementById('pin').value,{method:'POST',body:JSON.stringify(o)}).then(function(r){return r.json()}).then(function(j){document.getElementById('r').textContent=j.ok?'✅ Listo, ya está en la TV':'❌ '+(j.error||'Error')}).catch(function(){document.getElementById('r').textContent='❌ No conecta'})}</script></body></html>"""

    // ---------- lado teléfono: enviar ----------
    data class Tv(val name: String, val host: String)

    /** Busca TVs con MambaVision en la red. Llama a onFound por cada una. Devuelve función para parar. */
    fun discover(ctx: Context, onFound: (Tv) -> Unit): () -> Unit {
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) {}
            override fun onServiceFound(i: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                runCatching {
                    nsd.resolveService(i, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(s: NsdServiceInfo, e: Int) {}
                        override fun onServiceResolved(s: NsdServiceInfo) {
                            val h = s.host?.hostAddress ?: return
                            main.post { onFound(Tv(s.serviceName, h)) }
                        }
                    })
                }
            }
        }
        runCatching { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l) }
        return { runCatching { nsd.stopServiceDiscovery(l) } }
    }

    suspend fun send(host: String, pin: String): String = withContext(Dispatchers.IO) {
        val url = "http://${host.removePrefix("http://").substringBefore('/').let { if (':' in it) it else "$it:$PORT" }}/import?pin=$pin"
        val body = Store.exportAll().toString().toRequestBody("application/json".toMediaType())
        Http.client.newCall(Http.req(url).post(body).build()).execute().use { r ->
            val j = runCatching { JSONObject(r.body?.string() ?: "") }.getOrNull()
            if (j?.optBoolean("ok") == true) "✅ Listo: se pasó todo a la TV"
            else "❌ ${j?.optString("error")?.ifBlank { null } ?: "Error ${r.code}"}"
        }
    }
}
