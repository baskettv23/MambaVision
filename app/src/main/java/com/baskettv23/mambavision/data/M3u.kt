package com.baskettv23.mambavision.data

import com.baskettv23.mambavision.core.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Un canal / película / episodio de una lista M3U. headers = JSON para el reproductor. */
class M3uEntry(val name: String, val group: String, val url: String, val logo: String?, val headers: String) {
    val norm: String by lazy { Source.norm(Regex("""[Ss](\d{1,2})\s*[EeXx](\d{1,3})""").replace(name, " ")) }
}

/**
 * Lee cualquier lista M3U / M3U8 (IPTV, VOD, series):
 * con o sin #EXTM3U, atributos tvg-*, group-title, #EXTGRP, #EXTVLCOPT (user-agent/referer),
 * #EXTHTTP, y enlaces con "|User-Agent=…&Referer=…" al final.
 */
object M3u {
    const val VLC_UA = "VLC/3.0.20 LibVLC/3.0.20"
    private val cache = ConcurrentHashMap<String, List<M3uEntry>>()
    private val attrRx = Regex("""([\w-]+)="([^"]*)"""")

    fun cached(url: String) = cache[url]

    suspend fun load(url: String, force: Boolean = false): List<M3uEntry> {
        if (!force) cache[url]?.let { return it }
        val text = withContext(Dispatchers.IO) {
            // muchos servidores IPTV solo aceptan reproductores conocidos
            val r = Http.client.newCall(Http.req(url).header("User-Agent", VLC_UA).build()).execute()
            r.use {
                if (!it.isSuccessful) throw IllegalStateException("La lista respondió ${it.code}")
                it.body?.string() ?: ""
            }
        }
        val list = parse(text)
        if (list.isEmpty()) throw IllegalStateException("La dirección no tiene una lista M3U válida")
        cache[url] = list
        return list
    }

    fun parse(raw: String): List<M3uEntry> {
        val out = ArrayList<M3uEntry>()
        var name = ""; var group = ""; var logo: String? = null
        val hdr = HashMap<String, String>()
        var grpLine = ""
        raw.removePrefix("﻿").lineSequence().forEach { r ->
            val line = r.trim()
            when {
                line.isEmpty() -> {}
                line.startsWith("#EXTINF", true) -> {
                    val attrs = attrRx.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    // el nombre va después de la última coma que no está dentro de comillas
                    var inQ = false; var cut = -1
                    line.forEachIndexed { i, c -> if (c == '"') inQ = !inQ else if (c == ',' && !inQ) cut = i }
                    name = (if (cut >= 0) line.substring(cut + 1) else "").trim().ifBlank { attrs["tvg-name"] ?: "" }
                    group = attrs["group-title"] ?: grpLine
                    logo = attrs["tvg-logo"]?.takeIf { it.startsWith("http") }
                    attrs["http-user-agent"]?.let { hdr["User-Agent"] = it }
                    attrs["http-referrer"]?.let { hdr["Referer"] = it }
                }
                line.startsWith("#EXTGRP:", true) -> { grpLine = line.substringAfter(':').trim(); if (group.isBlank()) group = grpLine }
                line.startsWith("#EXTVLCOPT", true) -> {
                    val v = line.substringAfter(':')
                    when {
                        v.startsWith("http-user-agent=", true) -> hdr["User-Agent"] = v.substringAfter('=')
                        v.startsWith("http-referrer=", true) || v.startsWith("http-referer=", true) -> hdr["Referer"] = v.substringAfter('=')
                        v.startsWith("http-origin=", true) -> hdr["Origin"] = v.substringAfter('=')
                    }
                }
                line.startsWith("#EXTHTTP:", true) -> runCatching {
                    val o = JSONObject(line.substringAfter(':')); o.keys().forEach { k -> hdr[k] = o.optString(k) }
                }
                line.startsWith("#") -> {}
                else -> {
                    var url = line
                    // "http://…|User-Agent=xx&Referer=yy"
                    if ('|' in url) {
                        url.substringAfter('|').split('&').forEach { kv ->
                            val k = kv.substringBefore('='); val v = kv.substringAfter('=', "")
                            if (k.isNotBlank() && v.isNotBlank()) hdr[k] = java.net.URLDecoder.decode(v, "UTF-8")
                        }
                        url = url.substringBefore('|')
                    }
                    if (url.contains("://")) {
                        if (!hdr.keys.any { it.equals("User-Agent", true) }) hdr["User-Agent"] = VLC_UA
                        val h = JSONObject(hdr as Map<*, *>).toString()
                        out += M3uEntry(name.ifBlank { url.substringAfterLast('/').substringBefore('?') }, group.ifBlank { "Sin grupo" }, url, logo, h)
                    }
                    name = ""; group = ""; logo = null; hdr.clear()
                }
            }
        }
        return out
    }
}
