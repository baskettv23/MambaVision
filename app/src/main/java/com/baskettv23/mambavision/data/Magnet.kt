package com.baskettv23.mambavision.data

import java.net.URLEncoder

/** Arma enlaces magnet (sin tocar el motor de torrents). */
object Magnet {
    val trackers = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://open.demonii.com:1337/announce",
        "udp://tracker.openbittorrent.com:6969/announce",
        "udp://explodie.org:6969/announce",
        "udp://tracker.tiny-vps.com:6969/announce",
    )

    fun build(infoHash: String, name: String, sources: List<String>, fileIdx: Int?, fileName: String? = null): String {
        val tr = (sources.filter { it.startsWith("tracker:") }.map { it.removePrefix("tracker:") } + trackers).distinct()
        val sb = StringBuilder("magnet:?xt=urn:btih:").append(infoHash.lowercase())
        if (name.isNotBlank()) sb.append("&dn=").append(URLEncoder.encode(name.take(80), "UTF-8"))
        tr.forEach { sb.append("&tr=").append(URLEncoder.encode(it, "UTF-8")) }
        if (fileIdx != null) sb.append("&mvidx=").append(fileIdx)
        if (!fileName.isNullOrBlank()) sb.append("&mvname=").append(URLEncoder.encode(fileName, "UTF-8"))
        return sb.toString()
    }
}
