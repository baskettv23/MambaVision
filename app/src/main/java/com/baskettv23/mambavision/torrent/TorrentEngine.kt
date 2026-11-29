package com.baskettv23.mambavision.torrent

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import android.util.Log
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import java.io.BufferedOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Motor de torrents. Corre en su propio proceso (TorrentService), así si la
 * librería nativa falla, la app no se cierra. Expone en http://127.0.0.1:PORT:
 *   /status  → estado en JSON
 *   /video/… → el archivo, con soporte de saltos (Range) para ExoPlayer
 */
object TorrentEngine {
    const val PORT = 48765
    private val videoExt = listOf("mkv", "mp4", "avi", "m4v", "mov", "webm", "ts", "wmv", "flv", "mpg", "mpeg")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var session: SessionManager? = null
    @Volatile private var handle: TorrentHandle? = null
    @Volatile private var server: ServerSocket? = null
    private var job: Job? = null
    @Volatile private var fileOffset = 0L
    @Volatile private var fileSize = 0L
    @Volatile private var pieceLen = 1
    @Volatile private var lastPiece = 0
    @Volatile private var file: File? = null
    @Volatile private var ext = "mp4"

    // estado que lee la app
    @Volatile var token = 0L; private set
    @Volatile private var state = "idle"   // idle | connecting | loading | ready | error
    @Volatile private var message = ""
    @Volatile private var fileName = ""

    fun stats(): String {
        val st = runCatching { handle?.status() }.getOrNull() ?: return ""
        val kb = st.downloadPayloadRate() / 1024
        val speed = if (kb > 1024) "%.1f MB/s".format(kb / 1024f) else "$kb KB/s"
        return "${st.numPeers()} peers · $speed · ${(st.progress() * 100).toInt()}%"
    }

    private fun statusJson(): String = JSONObject().put("app", "mambavision").put("token", token).put("state", state)
        .put("msg", message).put("file", fileName).put("stats", stats()).put("ext", ext)
        .put("dht", runCatching { session?.dhtNodes() ?: -1 }.getOrDefault(-2L))
        .put("listen", runCatching { session?.listenEndpoints()?.joinToString(",") ?: "" }.getOrDefault("?"))
        .put("log", synchronized(log) { log.joinToString("\n") })
        .toString()

    private val log = ArrayDeque<String>()
    private fun addLog(s: String) {
        Log.d("MVT", s)
        synchronized(log) { log.addLast(s.take(160)); while (log.size > 12) log.removeFirst() }
    }

    private fun session(): SessionManager = session ?: synchronized(this) {
        session ?: SessionManager().also { sm ->
            sm.addListener(object : AlertListener {
                override fun types(): IntArray? = null
                override fun alert(alert: Alert<*>) { runCatching { addLog("${alert.type()}: ${alert.message()}") } }
            })
            sm.start()
            // Android: quita filtros que bloquean a los peers (se veía "blocked peer [ip_filter]")
            runCatching { sm.swig()?.set_ip_filter(org.libtorrent4j.swig.ip_filter()) }.onFailure { addLog("ip_filter: ${it.message}") }
            runCatching { sm.swig()?.set_port_filter(org.libtorrent4j.swig.port_filter()) }.onFailure { addLog("port_filter: ${it.message}") }
            session = sm
        }
    }

    private fun pieceOf(pos: Long) = ((fileOffset + pos) / pieceLen).toInt()

    /** Arranca un torrent nuevo (cancela el anterior). */
    fun begin(ctx: Context, magnetUri: String, tok: Long) {
        ensureServer()
        stopInternal()
        token = tok; state = "connecting"; message = "Conectando al torrent…"; fileName = ""
        job = scope.launch {
            try {
                prepare(ctx.applicationContext, magnetUri, tok)
            } catch (e: Throwable) {
                if (token == tok && e !is kotlinx.coroutines.CancellationException) {
                    state = "error"; message = e.message ?: e.javaClass.simpleName
                    Crash.save(ctx, "torrent", e)
                }
            }
        }
    }

    val idle get() = state == "idle"

    fun stop(tok: Long) { if (tok == token || tok == 0L) { stopInternal(); state = "idle"; message = "" } }

    private fun stopInternal() {
        job?.cancel(); job = null
        val th = handle; handle = null; file = null
        if (th != null) runCatching { session?.remove(th, SessionHandle.DELETE_FILES) }
    }

    private suspend fun prepare(ctx: Context, magnetUri: String, tok: Long) {
        val wanted = Regex("[?&]mvidx=(\\d+)").find(magnetUri)?.groupValues?.get(1)?.toIntOrNull()
        val clean = magnetUri.replace(Regex("&mv(idx|name)=[^&]*"), "")
        val base = File(ctx.externalCacheDir ?: ctx.cacheDir, "torrents").apply { mkdirs() }
        base.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        val s = session()
        message = "Buscando peers…"
        val hash = Regex("btih:([0-9a-fA-F]{40})").find(clean)?.groupValues?.get(1)
            ?: throw IllegalStateException("Enlace magnet no válido")
        s.download(clean, base, TorrentFlags.SEQUENTIAL_DOWNLOAD)
        var found: TorrentHandle? = null
        var ti: TorrentInfo? = null
        val tm = System.currentTimeMillis()
        while (ti == null) {
            kotlin.coroutines.coroutineContext.ensureActive()
            if (token != tok) return
            val cur = found
            if (cur == null || !cur.isValid) found = s.find(Sha1Hash.parseHex(hash.lowercase()))
            ti = runCatching { found?.torrentFile() }.getOrNull()
            if (ti != null) break
            val peers = runCatching { found?.status()?.numPeers() ?: 0 }.getOrDefault(0)
            message = "Buscando peers… ($peers conectados · DHT ${runCatching { s.dhtNodes() }.getOrDefault(0)})"
            if (System.currentTimeMillis() - tm > 120_000) throw IllegalStateException("No se pudo conectar al torrent (sin peers). Prueba otra versión con más seeds.")
            delay(700)
        }
        val torrent = found!!
        handle = torrent
        val tinfo = ti!!
        val fs = tinfo.files()
        val all = 0 until fs.numFiles()
        val idx = wanted?.takeIf { it in all }
            ?: all.filter { fs.fileName(it).substringAfterLast('.').lowercase() in videoExt }.maxByOrNull { fs.fileSize(it) }
            ?: all.maxByOrNull { fs.fileSize(it) } ?: 0
        val prios = Array(fs.numFiles()) { if (it == idx) Priority.DEFAULT else Priority.IGNORE }
        val th = torrent
        th.prioritizeFiles(prios)
        th.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)

        fileOffset = fs.fileOffset(idx); fileSize = fs.fileSize(idx); pieceLen = tinfo.pieceLength()
        file = File(base, fs.filePath(idx))
        fileName = fs.fileName(idx)
        ext = fileName.substringAfterLast('.', "mp4").lowercase()
        lastPiece = pieceOf(fileSize - 1)
        state = "loading"

        val first = pieceOf(0)
        val head = (first..minOf(first + 5, lastPiece)).toList()
        head.forEachIndexed { i, p -> th.setPieceDeadline(p, 300 + i * 200) }
        (maxOf(first, lastPiece - 1)..lastPiece).forEach { th.setPieceDeadline(it, 800) }

        val need = (head.take(4) + lastPiece).distinct()
        val t0 = System.currentTimeMillis()
        while (need.any { !th.havePiece(it) }) {
            kotlin.coroutines.coroutineContext.ensureActive()
            message = "Cargando búfer ${need.count { th.havePiece(it) }}/${need.size}"
            if (System.currentTimeMillis() - t0 > 240_000) throw IllegalStateException("El torrent va muy lento (pocos peers). Prueba otra versión.")
            delay(600)
        }
        if (token == tok) { state = "ready"; message = "Listo" }
    }

    // ---------- servidor local ----------

    @Synchronized fun ensureServer() {
        if (server?.isClosed == false) return
        val ss = ServerSocket(PORT, 16, InetAddress.getByName("127.0.0.1")).apply { reuseAddress = true }
        server = ss
        thread(isDaemon = true, name = "torrent-http") {
            while (!ss.isClosed) {
                val sock = runCatching { ss.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { serve(sock) }; runCatching { sock.close() } }
            }
        }
    }

    private fun mime() = when (ext) {
        "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "avi" -> "video/x-msvideo"
        "ts" -> "video/mp2t"; "mov" -> "video/quicktime"; else -> "video/mp4"
    }

    private fun waitPiece(th: TorrentHandle, piece: Int): Boolean {
        var boosted = false
        while (!th.havePiece(piece)) {
            if (handle !== th) return false
            if (!boosted) {
                for (i in 0..8) { val p = piece + i; if (p <= lastPiece && !th.havePiece(p)) th.setPieceDeadline(p, 200 + i * 250) }
                boosted = true
            }
            Thread.sleep(120)
        }
        return true
    }

    private fun serve(sock: Socket) {
        val inp = sock.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val reqLine = inp.readLine() ?: return
        var range: String? = null
        while (true) {
            val l = inp.readLine() ?: break
            if (l.isEmpty()) break
            if (l.startsWith("Range:", true)) range = l.substringAfter(':').trim()
        }
        val out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
        val path = reqLine.split(' ').getOrNull(1) ?: "/"

        if (path.startsWith("/status")) {
            val body = statusJson().toByteArray()
            out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(body); out.flush(); return
        }
        val th = handle
        val f = file
        if (!path.startsWith("/video") || th == null || f == null || state != "ready") {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); out.flush(); return
        }

        var start = 0L; var end = fileSize - 1
        range?.removePrefix("bytes=")?.split("-")?.let { r ->
            start = r.getOrNull(0)?.toLongOrNull() ?: 0L
            r.getOrNull(1)?.toLongOrNull()?.let { end = minOf(it, fileSize - 1) }
        }
        if (start >= fileSize) {
            out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$fileSize\r\nConnection: close\r\n\r\n".toByteArray()); out.flush(); return
        }
        val len = end - start + 1
        val head = StringBuilder()
            .append(if (range != null) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            .append("Content-Type: ").append(mime()).append("\r\n")
            .append("Accept-Ranges: bytes\r\n")
            .append("Content-Length: ").append(len).append("\r\n")
        if (range != null) head.append("Content-Range: bytes $start-$end/$fileSize\r\n")
        head.append("Connection: close\r\n\r\n")
        out.write(head.toString().toByteArray()); out.flush()
        if (reqLine.startsWith("HEAD")) return

        var pos = start
        val buf = ByteArray(64 * 1024)
        var raf: RandomAccessFile? = null
        try {
            while (pos <= end) {
                val piece = pieceOf(pos)
                if (!waitPiece(th, piece)) return
                if (raf == null) {
                    var tries = 0
                    while (!f.exists()) { if (handle !== th || tries++ > 300) return; Thread.sleep(100) }
                    raf = RandomAccessFile(f, "r")
                }
                val pieceEnd = (piece + 1).toLong() * pieceLen - fileOffset
                val chunkEnd = minOf(end + 1, pieceEnd)
                raf.seek(pos)
                var stalls = 0
                while (pos < chunkEnd) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), chunkEnd - pos).toInt())
                    if (n <= 0) { if (stalls++ > 200 || handle !== th) return; Thread.sleep(50); continue }
                    out.write(buf, 0, n); pos += n
                }
            }
            out.flush()
        } finally {
            runCatching { raf?.close() }
        }
    }
}
