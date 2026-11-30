package com.baskettv23.mambavision.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baskettv23.mambavision.core.Store
import com.baskettv23.mambavision.core.WatchEntry
import com.baskettv23.mambavision.data.Addons
import com.baskettv23.mambavision.data.Media
import com.baskettv23.mambavision.data.Playable
import com.baskettv23.mambavision.data.Source
import com.baskettv23.mambavision.data.Tmdb
import com.baskettv23.mambavision.player.PlayerActivity
import com.baskettv23.mambavision.core.Http
import com.baskettv23.mambavision.torrent.Crash
import com.baskettv23.mambavision.torrent.TorrentEngine
import com.baskettv23.mambavision.torrent.TorrentService
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Busca en tu fuente y abre el reproductor. */
class PlayController(private val ctx: Context, private val scope: CoroutineScope, private val goProfile: () -> Unit) {
    var busy by mutableStateOf<String?>(null)
    private var torrentJob: kotlinx.coroutines.Job? = null
    private var torrentToken = 0L
    var torrentError by mutableStateOf<String?>(null)
    var choices by mutableStateOf<List<Playable>>(emptyList())
    var notFound by mutableStateOf<Media?>(null)
    var noSource by mutableStateOf(false)
    private var template: WatchEntry? = null
    private var override: WatchEntry? = null

    fun playMovie(m: Media) = find(WatchEntry(m, url = "")) {
        collect({ Source.findMovie(m) }) { Addons.streams(m, Tmdb.imdbId(m)) }
    }

    fun playEpisode(show: Media, season: Int, ep: Int, title: String) =
        find(WatchEntry(show, season, ep, title, url = "")) {
            collect({ Source.findEpisode(show, season, ep) }) {
                Addons.streams(show, Tmdb.imdbId(show), season, ep)
            }
        }

    /** Primero tu Xtream/M3U, después los add-ons .json. */
    private suspend fun collect(source: suspend () -> List<Playable>, addons: suspend () -> List<Playable>): List<Playable> = coroutineScope {
        val a = async { if (Store.hasSource) runCatching { source() }.getOrDefault(emptyList()) else emptyList() }
        val b = async { if (Store.hasStreamAddons) runCatching { addons() }.getOrDefault(emptyList()) else emptyList() }
        (a.await() + b.await()).distinctBy { it.url }
    }

    fun resume(e: WatchEntry) = start(e)

    /** Reproduce directo un elemento de una lista M3U (canal, película…). */
    fun playDirect(name: String, url: String, headers: String) =
        launchPlayer(url, headers, name, "m3u:" + url.hashCode(), false)

    init { PlayerActivity.onEnded = { key -> Store.entry(key)?.let { playNext(it) } } }

    /** Siguiente episodio; si no existe, primer episodio de la próxima temporada. */
    fun playNext(e: WatchEntry) {
        val show = e.media
        find(WatchEntry(show, e.season, e.episode + 1, "", url = "")) {
            val same = collect({ Source.findEpisode(show, e.season, e.episode + 1) }) {
                Addons.streams(show, Tmdb.imdbId(show), e.season, e.episode + 1)
            }
            if (same.isNotEmpty()) same else {
                val next = collect({ Source.findEpisode(show, e.season + 1, 1) }) {
                    Addons.streams(show, Tmdb.imdbId(show), e.season + 1, 1)
                }
                if (next.isNotEmpty()) override = WatchEntry(show, e.season + 1, 1, "", url = "")
                next
            }
        }
    }

    private fun find(t: WatchEntry, search: suspend () -> List<Playable>) {
        if (!Store.hasSource && !Store.hasStreamAddons) { noSource = true; return }
        busy = if (t.media.isMovie) "Buscando ${t.media.title}…" else "Buscando ${t.media.title} ${t.label}…"
        scope.launch {
            val r = runCatching { search() }
            busy = null
            r.onFailure { Toast.makeText(ctx, it.message ?: "Error con tu fuente", Toast.LENGTH_LONG).show() }
            r.onSuccess { list ->
                template = override ?: t; override = null
                when {
                    list.isEmpty() -> notFound = t.media
                    list.size == 1 || Store.quality != "Auto" -> pick(list.first())
                    else -> choices = list
                }
            }
        }
    }

    fun pick(p: Playable) {
        choices = emptyList()
        val t = template ?: return
        val old = Store.entry(t.key)
        start(t.copy(url = p.url, headers = p.headers, position = if (old?.finished == false) old.position else 0, duration = old?.duration ?: 0))
    }

    private fun start(e: WatchEntry) {
        val entry = if (e.finished) e.copy(position = 0) else e
        Store.upsert(entry.copy(updated = System.currentTimeMillis()))
        val name = if (entry.media.isMovie) entry.media.title else "${entry.media.title} · ${entry.label} ${entry.epTitle}"
        if (entry.url.startsWith("magnet:") && com.baskettv23.mambavision.data.Debrid.active) {
            current = entry to name
            startDebrid(entry, name, com.baskettv23.mambavision.data.Debrid.available(), emptyList())
        } else if (entry.url.startsWith("magnet:")) {
            startEngine(entry, name)
        } else launchPlayer(entry.url, entry.headers, name, entry.key, false)
    }

    // ---------- Real-Debrid / TorBox, con cambio automático al otro si falla ----------
    var retry: Triple<WatchEntry, String, List<String>>? by mutableStateOf(null)   // (entrada, nombre, ya probados)
    var debridNow by mutableStateOf<String?>(null)

    fun startDebrid(entry: WatchEntry, name: String, queue: List<String>, tried: List<String>) {
        val d = com.baskettv23.mambavision.data.Debrid
        val p = queue.firstOrNull() ?: return
        debridNow = p
        busy = "Enviando a ${d.name(p)}…"
        torrentJob?.cancel()
        torrentJob = scope.launch {
            runCatching { d.resolveWith(p, entry.url) { s -> busy = s } }
                .onSuccess { link -> busy = null; debridNow = null; retry = null; launchPlayer(link, "", name, entry.key, false) }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) return@onFailure
                    val nowTried = tried + p
                    val rest = queue.drop(1)
                    if (rest.isNotEmpty()) {
                        // probar el siguiente solo
                        Toast.makeText(ctx, "${d.name(p)} falló, probando ${d.name(rest.first())}…", Toast.LENGTH_SHORT).show()
                        startDebrid(entry, name, rest, nowTried)
                    } else {
                        busy = null; debridNow = null
                        retry = Triple(entry, name, nowTried)
                        torrentError = nowTried.joinToString("\n") { t -> "${d.name(t)}: ${if (t == p) it.message else "no pudo"}" }
                    }
                }
        }
    }

    /** Cambiar de servicio mientras carga (si uno está lento). */
    fun switchDebrid(to: String, entry: WatchEntry, name: String) {
        torrentJob?.cancel(); startDebrid(entry, name, listOf(to), emptyList())
    }
    private var current: Pair<WatchEntry, String>? = null

    private fun startEngine(entry: WatchEntry, name: String) {
        run {
            busy = "Iniciando motor de torrents…"
            val tok = System.currentTimeMillis()
            torrentToken = tok
            Crash.take(ctx, "torrent")
            torrentJob = scope.launch {
                runCatching { TorrentService.start(ctx, entry.url, tok) }.onFailure { busy = null; torrentError = "No se pudo iniciar el motor: ${it.message}"; return@launch }
                val base = "http://127.0.0.1:${TorrentEngine.PORT}"
                var misses = 0
                var seen = false
                val t0 = System.currentTimeMillis()
                while (true) {
                    delay(800)
                    val st = runCatching { Http.obj("$base/status") }.getOrNull()
                    if (st == null || st.optLong("token") != tok) {
                        misses++
                        // el proceso del motor se cerró (fallo nativo)
                        if ((seen && st == null && misses > 4) || misses > 40) {
                            busy = null
                            val crash = Crash.take(ctx, "torrent")
                            torrentError = (if (seen) "El motor de torrents se cerró." else "El motor de torrents no respondió.") +
                                (st?.let { "\nÚltimo estado: ${it.optString("state")} · ${it.optString("msg")} · DHT ${it.optLong("dht")}" } ?: "") + (crash?.let { "\n\n" + it.take(1500) } ?: "") +
                                (Crash.exitReason(ctx)?.let { "\n\n$it" } ?: "")
                            return@launch
                        }
                        continue
                    }
                    seen = true; misses = 0
                    val stats = st.optString("stats")
                    busy = listOf(st.optString("msg"), st.optString("file"), stats).filter { it.isNotBlank() }.joinToString("\n")
                    when (st.optString("state")) {
                        "ready" -> { busy = null; launchPlayer("$base/video/$tok.${st.optString("ext", "mp4")}", "", name, entry.key, true, tok); return@launch }
                        "error" -> { busy = null; torrentError = st.optString("msg"); TorrentService.stop(ctx, tok); return@launch }
                    }
                    if (System.currentTimeMillis() - t0 > 300_000) { busy = null; torrentError = "Se tardó demasiado. Prueba otra versión con más seeds."; TorrentService.stop(ctx, tok); return@launch }
                }
            }
        }
    }

    private fun launchPlayer(url: String, headers: String, name: String, key: String, torrent: Boolean, token: Long = 0L) {
        ctx.startActivity(Intent(ctx, PlayerActivity::class.java)
            .putExtra("url", url).putExtra("headers", headers).putExtra("title", name).putExtra("key", key)
            .putExtra("torrent", torrent).putExtra("torrentToken", token)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun cancelTorrent() {
        torrentJob?.cancel(); torrentJob = null; busy = null
        if (debridNow != null) { debridNow = null; return }
        TorrentService.stop(ctx, torrentToken)
    }

    fun trailer(m: Media) {
        busy = "Buscando tráiler…"
        scope.launch {
            val key = runCatching { Tmdb.details(m).trailerKey }.getOrNull()
            busy = null
            if (key == null) { Toast.makeText(ctx, "No hay tráiler disponible", Toast.LENGTH_SHORT).show(); return@launch }
            openTrailer(ctx, key)
        }
    }

    @Composable
    fun Dialogs() {
        busy?.let {
            AlertDialog(onDismissRequest = {}, containerColor = C.surface,
                confirmButton = { if (torrentJob?.isActive == true) TextButton({ cancelTorrent() }) { Text("Cancelar", color = C.gold) } },
                dismissButton = {
                    val now = debridNow; val cur = current
                    val other = com.baskettv23.mambavision.data.Debrid.available().firstOrNull { it != now }
                    if (now != null && other != null && cur != null)
                        TextButton({ switchDebrid(other, cur.first, cur.second) }) { Text("Usar ${com.baskettv23.mambavision.data.Debrid.name(other)}", color = C.muted) }
                },
                title = { Text("Un momento", color = C.text) },
                text = { Row { CircularProgressIndicator(color = C.gold, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(14.dp)); Text(it, color = C.muted) } })
        }
        if (choices.isNotEmpty()) {
            AlertDialog(onDismissRequest = { choices = emptyList() }, containerColor = C.surface,
                confirmButton = { TextButton({ choices = emptyList() }) { Text("Cancelar", color = C.gold) } },
                title = {
                    val tor = choices.count { it.url.startsWith("magnet:") }
                    Text(if (tor > 0) "Elige una versión (${choices.size - tor} directos · $tor 🧲)" else "Elige una versión", color = C.text, fontSize = 18.sp)
                },
                text = {
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(choices) { p ->
                            Text(p.name, color = C.text, fontSize = 15.sp,
                                modifier = Modifier.fillMaxWidth().focusClick { pick(p) }.padding(vertical = 12.dp, horizontal = 6.dp))
                            HorizontalDivider(color = C.line)
                        }
                    }
                })
        }
        notFound?.let { m ->
            AlertDialog(onDismissRequest = { notFound = null }, containerColor = C.surface,
                title = { Text("No está en tu fuente", color = C.text) },
                text = {
                    val t = Addons.lastTorrents
                    Text("No encontré \"${m.title}\" en tu fuente ni en tus add-ons." +
                        (if (t > 0 && !Store.torrents) " Tus add-ons dieron $t torrent(s); activa \"Reproducir torrents\" en Ajustes." else "") +
                        (if (Addons.lastErrors.isNotEmpty()) "\n\nProblemas:\n" + Addons.lastErrors.joinToString("\n") else "") +
                        " Puedes ver el tráiler mientras tanto.", color = C.muted)
                },
                confirmButton = { TextButton({ notFound = null; trailer(m) }) { Text("Ver tráiler", color = C.gold) } },
                dismissButton = { TextButton({ notFound = null }) { Text("Cerrar", color = C.muted) } })
        }
        torrentError?.let { msg ->
            AlertDialog(onDismissRequest = { torrentError = null }, containerColor = C.surface,
                title = { Text("No se pudo abrir el torrent", color = C.text) },
                text = {
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        item { Text(msg, color = C.muted, fontSize = 13.sp) }
                        val r = retry
                        if (r != null) item {
                            Column(Modifier.padding(top = 12.dp)) {
                                Text("Probar con:", color = C.text, fontSize = 14.sp)
                                com.baskettv23.mambavision.data.Debrid.available().forEach { p ->
                                    TextButton({ torrentError = null; current = r.first to r.second; startDebrid(r.first, r.second, listOf(p), emptyList()) }) {
                                        Text("⚡ ${com.baskettv23.mambavision.data.Debrid.name(p)}", color = C.gold)
                                    }
                                }
                                TextButton({ torrentError = null; retry = null; startEngine(r.first, r.second) }) { Text("🧲 Motor propio", color = C.gold) }
                            }
                        }
                    }
                },
                confirmButton = { TextButton({ torrentError = null; retry = null }) { Text("Cerrar", color = C.muted) } })
        }
        if (noSource) {
            AlertDialog(onDismissRequest = { noSource = false }, containerColor = C.surface,
                title = { Text("Conecta tu fuente", color = C.text) },
                text = { Text("Para ver películas y series, añade tu cuenta Xtream o lista M3U en Perfil, o un add-on .json en la pestaña Add-ons.", color = C.muted) },
                confirmButton = { TextButton({ noSource = false; goProfile() }) { Text("Ir a Perfil", color = C.gold) } },
                dismissButton = { TextButton({ noSource = false }) { Text("Luego", color = C.muted) } })
        }
    }
}

fun openTrailer(ctx: Context, key: String) {
    val app = Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$key")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try { ctx.startActivity(app) } catch (e: ActivityNotFoundException) {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$key")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
