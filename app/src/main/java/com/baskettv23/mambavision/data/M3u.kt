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
    // acepta tvg-logo="x", tvg-logo='x' y tvg-logo=x
    private val attrRx = Regex("""([\w-]+)=(?:"([^"]*)"|'([^']*)'|([^\s,"']+))""")

    fun cached(url: String) = cache[url]

    private fun xtreamParts(url: String): Triple<String, String, String>? {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        if (u.path?.endsWith("get.php") != true) return null
        val q = (u.rawQuery ?: "").split('&').associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
        val user = q["username"] ?: return null; val pass = q["password"] ?: return null
        val host = "${u.scheme}://${u.host}${if (u.port > 0) ":${u.port}" else ""}"
        return Triple(host, user, pass)
    }

    private suspend fun loadXtream(host: String, user: String, pass: String): List<M3uEntry> {
        val u = java.net.URLEncoder.encode(user, "UTF-8"); val p = java.net.URLEncoder.encode(pass, "UTF-8")
        val api = "$host/player_api.php?username=$u&password=$p"
        val hdr = JSONObject().put("User-Agent", VLC_UA).toString()
        suspend fun cats(action: String): Map<String, String> = runCatching {
            val a = Http.arr("$api&action=$action")
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.associate { it.optString("category_id") to it.optString("category_name") }
        }.getOrDefault(emptyMap())
        val out = ArrayList<M3uEntry>()
        val liveCats = cats("get_live_categories")
        runCatching {
            val a = Http.arr("$api&action=get_live_streams")
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { o ->
                out += M3uEntry(o.optString("name"), liveCats[o.optString("category_id")] ?: "En vivo",
                    "$host/live/$u/$p/${o.optString("stream_id")}.ts", o.optString("stream_icon").takeIf { it.startsWith("http") }, hdr)
            }
        }
        val vodCats = cats("get_vod_categories")
        runCatching {
            val a = Http.arr("$api&action=get_vod_streams")
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { o ->
                val ext = o.optString("container_extension").ifBlank { "mp4" }
                out += M3uEntry(o.optString("name"), "🎬 " + (vodCats[o.optString("category_id")] ?: "Películas"),
                    "$host/movie/$u/$p/${o.optString("stream_id")}.$ext", o.optString("stream_icon").takeIf { it.startsWith("http") }, hdr)
            }
        }
        return out
    }

    suspend fun load(url: String, force: Boolean = false): List<M3uEntry> {
        if (!force) cache[url]?.let { return it }
        // Enlaces de IPTV (get.php?username=…&password=…): la API trae logos y categorías siempre
        xtreamParts(url)?.let { (host, user, pass) ->
            runCatching { loadXtream(host, user, pass) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { cache[url] = it; return it }
        }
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

    /** Posición de la coma que separa atributos y nombre (la última fuera de comillas). */
    private fun lastNameComma(line: String): String {
        var inQ = false; var cut = -1
        line.forEachIndexed { i, c -> if (c == '"') inQ = !inQ else if (c == ',' && !inQ) cut = i }
        return if (cut >= 0) line.substring(cut) else "\u0000"
    }

    /** Sin group-title: usa el prefijo del nombre ("US: CNN", "ES | Antena 3", "[MX] Azteca"). */
    private fun guessGroup(name: String): String {
        Regex("""^\s*[\[(]([^\])]{1,14})[\])]""").find(name)?.let { return it.groupValues[1].trim() }
        Regex("""^\s*([A-Za-z0-9 +]{2,14})\s*[:|]""").find(name)?.let { return it.groupValues[1].trim() }
        return "Otros"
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
                    val attrs = attrRx.findAll(line.substringBefore(lastNameComma(line))).associate { m ->
                        m.groupValues[1].lowercase() to (m.groupValues[2].ifEmpty { m.groupValues[3].ifEmpty { m.groupValues[4] } })
                    }
                    // el nombre va después de la última coma que no está dentro de comillas
                    var inQ = false; var cut = -1
                    line.forEachIndexed { i, c -> if (c == '"') inQ = !inQ else if (c == ',' && !inQ) cut = i }
                    name = (if (cut >= 0) line.substring(cut + 1) else "").trim().ifBlank { attrs["tvg-name"] ?: "" }
                    group = attrs["group-title"] ?: attrs["tvg-group"] ?: grpLine
                    logo = (attrs["tvg-logo"] ?: attrs["logo"] ?: attrs["tvg-logo-small"])?.trim()?.takeIf { it.startsWith("http") }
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
                        val n = name.ifBlank { url.substringAfterLast('/').substringBefore('?') }
                        out += M3uEntry(n, group.ifBlank { guessGroup(n) }, url, logo, h)
                    }
                    name = ""; group = ""; logo = null; hdr.clear()
                }
            }
        }
        return out
    }
}
