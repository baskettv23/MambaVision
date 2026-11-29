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
import com.baskettv23.mambavision.torrent.TorrentEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Busca en tu fuente y abre el reproductor. */
class PlayController(private val ctx: Context, private val scope: CoroutineScope, private val goProfile: () -> Unit) {
    var busy by mutableStateOf<String?>(null)
    private var torrentJob: kotlinx.coroutines.Job? = null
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
        if (entry.url.startsWith("magnet:")) {
            busy = "Conectando al torrent…"
            torrentJob = scope.launch {
                runCatching { TorrentEngine.prepare(ctx, entry.url) { s -> busy = s } }
                    .onSuccess { local -> busy = null; launchPlayer(local, "", name, entry.key, true) }
                    .onFailure {
                        busy = null
                        if (it !is kotlinx.coroutines.CancellationException) Toast.makeText(ctx, it.message ?: "Error con el torrent", Toast.LENGTH_LONG).show()
                        TorrentEngine.stop()
                    }
            }
        } else launchPlayer(entry.url, entry.headers, name, entry.key, false)
    }

    private fun launchPlayer(url: String, headers: String, name: String, key: String, torrent: Boolean) {
        ctx.startActivity(Intent(ctx, PlayerActivity::class.java)
            .putExtra("url", url).putExtra("headers", headers).putExtra("title", name).putExtra("key", key)
            .putExtra("torrent", torrent)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun cancelTorrent() {
        torrentJob?.cancel(); torrentJob = null; busy = null
        Thread { TorrentEngine.stop() }.start()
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
                                modifier = Modifier.fillMaxWidth().clickable { pick(p) }.padding(vertical = 12.dp))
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
