package com.baskettv23.mambavision.torrent

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.libtorrent4j.Priority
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
import java.net.URLEncoder
import kotlin.concurrent.thread

/**
 * Motor de torrents: baja el archivo en orden (secuencial) y lo sirve por
 * http://127.0.0.1 para que ExoPlayer lo reproduzca mientras descarga.
 */
object TorrentEngine {
    private val trackers = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://open.demonii.com:1337/announce",
        "udp://tracker.openbittorrent.com:6969/announce",
        "udp://explodie.org:6969/announce",
        "udp://tracker.tiny-vps.com:6969/announce",
    )
    private val videoExt = listOf("mkv", "mp4", "avi", "m4v", "mov", "webm", "ts", "wmv", "flv", "mpg", "mpeg")

    @Volatile private var session: SessionManager? = null
    @Volatile private var handle: TorrentHandle? = null
    @Volatile private var server: ServerSocket? = null
    private var info: TorrentInfo? = null
    private var fileIdx = 0
    private var fileOffset = 0L
    private var fileSize = 0L
    private var pieceLen = 1
    private var lastPiece = 0
    private var file: File? = null
    private var dir: File? = null
    private var ext = "mp4"

    val active get() = handle != null
    @Volatile var token = 0; private set

    /** Para solo si sigue siendo el mismo torrent (evita cortar el siguiente episodio). */
    fun stopIf(t: Int) { if (t == token) stop() }

    /** Crea el enlace magnet a partir de lo que da el add-on. */
    fun magnet(infoHash: String, name: String, sources: List<String>, fileIdx: Int?): String {
        val tr = (sources.filter { it.startsWith("tracker:") }.map { it.removePrefix("tracker:") } + trackers).distinct()
        val sb = StringBuilder("magnet:?xt=urn:btih:").append(infoHash.lowercase())
        if (name.isNotBlank()) sb.append("&dn=").append(URLEncoder.encode(name.take(80), "UTF-8"))
        tr.forEach { sb.append("&tr=").append(URLEncoder.encode(it, "UTF-8")) }
        if (fileIdx != null) sb.append("&mvidx=").append(fileIdx)
        return sb.toString()
    }

    fun stats(): String {
        val st = runCatching { handle?.status() }.getOrNull() ?: return ""
        val kb = st.downloadPayloadRate() / 1024
        val speed = if (kb > 1024) "%.1f MB/s".format(kb / 1024f) else "$kb KB/s"
        return "${st.numPeers()} peers · $speed · ${(st.progress() * 100).toInt()}%"
    }

    private fun session(): SessionManager = session ?: synchronized(this) {
        session ?: SessionManager().also { it.start(); session = it }
    }

    private fun pieceOf(pos: Long) = ((fileOffset + pos) / pieceLen).toInt()

    /** Prepara el torrent y devuelve la dirección local para el reproductor. */
    suspend fun prepare(ctx: Context, magnetUri: String, onStatus: (String) -> Unit): String = withContext(Dispatchers.IO) {
        stop()
        token++
        val wanted = Regex("[?&]mvidx=(\\d+)").find(magnetUri)?.groupValues?.get(1)?.toIntOrNull()
        val clean = magnetUri.replace(Regex("&mvidx=\\d+"), "")
        val base = File(ctx.externalCacheDir ?: ctx.cacheDir, "torrents").apply { mkdirs() }
        base.listFiles()?.forEach { runCatching { it.deleteRecursively() } } // borra restos de antes
        val s = session()
        onStatus("Conectando al torrent…")
        val data = s.fetchMagnet(clean, 90, base)
            ?: throw IllegalStateException("No se pudo conectar al torrent (sin peers). Prueba otra versión.")
        ensureActive()
        val ti = TorrentInfo.bdecode(data)
        val fs = ti.files()
        val all = 0 until fs.numFiles()
        val idx = wanted?.takeIf { it in all }
            ?: all.filter { fs.fileName(it).substringAfterLast('.').lowercase() in videoExt }.maxByOrNull { fs.fileSize(it) }
            ?: all.maxByOrNull { fs.fileSize(it) } ?: 0
        val prios = Array(fs.numFiles()) { if (it == idx) Priority.DEFAULT else Priority.IGNORE }
        s.download(ti, base, null, prios, emptyList(), TorrentFlags.SEQUENTIAL_DOWNLOAD)
        val th = s.find(ti.infoHash()) ?: throw IllegalStateException("No se pudo iniciar el torrent")
        th.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)

        info = ti; handle = th; fileIdx = idx; dir = base
        fileOffset = fs.fileOffset(idx); fileSize = fs.fileSize(idx); pieceLen = ti.pieceLength()
        file = File(base, fs.filePath(idx))
        ext = fs.fileName(idx).substringAfterLast('.', "mp4").lowercase()
        lastPiece = pieceOf(fileSize - 1)

        val first = pieceOf(0)
        val head = (first..minOf(first + 5, lastPiece)).toList()
        head.forEachIndexed { i, p -> th.setPieceDeadline(p, 300 + i * 200) }
        // el final del archivo suele tener el índice (mkv/mp4)
        (maxOf(first, lastPiece - 1)..lastPiece).forEach { th.setPieceDeadline(it, 800) }

        val need = (head.take(4) + lastPiece).distinct()
        val t0 = System.currentTimeMillis()
        while (need.any { !th.havePiece(it) }) {
            ensureActive()
            val done = need.count { th.havePiece(it) }
            onStatus("Cargando ${fs.fileName(idx)}\n${stats()} · búfer $done/${need.size}")
            if (System.currentTimeMillis() - t0 > 240_000) throw IllegalStateException("El torrent va muy lento (pocos peers). Prueba otra versión.")
            delay(700)
        }
        startServer()
        "http://127.0.0.1:${server!!.localPort}/video.$ext"
    }

    fun stop() {
        runCatching { server?.close() }; server = null
        val th = handle; handle = null
        if (th != null) runCatching { session?.remove(th, SessionHandle.DELETE_FILES) }
        info = null; file = null
    }

    private fun startServer() {
        val ss = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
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

    private fun waitPiece(th: TorrentHandle, piece: Int, ss: ServerSocket): Boolean {
        var boosted = false
        while (!th.havePiece(piece)) {
            if (ss.isClosed || handle !== th) return false
            if (!boosted) {
                for (i in 0..8) { val p = piece + i; if (p <= lastPiece && !th.havePiece(p)) th.setPieceDeadline(p, 200 + i * 250) }
                boosted = true
            }
            Thread.sleep(120)
        }
        return true
    }

    private fun serve(sock: Socket) {
        val th = handle ?: return
        val ss = server ?: return
        val inp = sock.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val reqLine = inp.readLine() ?: return
        var range: String? = null
        while (true) {
            val l = inp.readLine() ?: break
            if (l.isEmpty()) break
            if (l.startsWith("Range:", true)) range = l.substringAfter(':').trim()
        }
        var start = 0L; var end = fileSize - 1
        range?.removePrefix("bytes=")?.split("-")?.let { r ->
            start = r.getOrNull(0)?.toLongOrNull() ?: 0L
            r.getOrNull(1)?.toLongOrNull()?.let { end = minOf(it, fileSize - 1) }
        }
        val out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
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

        val f = file ?: return
        var pos = start
        val buf = ByteArray(64 * 1024)
        var raf: RandomAccessFile? = null
        try {
            while (pos <= end) {
                val piece = pieceOf(pos)
                if (!waitPiece(th, piece, ss)) return
                if (raf == null) {
                    while (!f.exists()) { if (ss.isClosed) return; Thread.sleep(100) }
                    raf = RandomAccessFile(f, "r")
                }
                val pieceEnd = (piece + 1).toLong() * pieceLen - fileOffset // fin de la pieza dentro del archivo
                val chunkEnd = minOf(end + 1, pieceEnd)
                raf.seek(pos)
                while (pos < chunkEnd) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), chunkEnd - pos).toInt())
                    if (n <= 0) { Thread.sleep(50); continue }
                    out.write(buf, 0, n); pos += n
                }
            }
            out.flush()
        } finally {
            runCatching { raf?.close() }
        }
    }
}
