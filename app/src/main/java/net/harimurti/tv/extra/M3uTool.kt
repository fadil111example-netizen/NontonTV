package net.harimurti.tv.extra

import com.google.gson.JsonParser
import net.harimurti.tv.extension.isStreamUrl
import net.harimurti.tv.extension.normalize
import net.harimurti.tv.extension.toCRC32
import net.harimurti.tv.extension.toLogoUrl
import net.harimurti.tv.model.*
import net.harimurti.tv.nativelib.NativeEngine
import java.net.URLDecoder

/**
 * Parser playlist M3U / M3U8 (IPTV).
 * Mendukung: tvg-logo, tvg-id, tvg-name, group-title, #EXTGRP, #EXTVLCOPT (user-agent, referrer),
 * #KODIPROP (license_type, license_key, stream_headers), #EXTHTTP (JSON header),
 * dan opsi gaya Kodi di akhir url:  http://host/a.m3u8|User-Agent=xxx&Referer=yyy
 */
class M3uTool {
    private val attrRegex = Regex("([\\w-]+)\\s*=\\s*\"([^\"]*)\"")

    private companion object {
        // playlist sebesar ini ke atas diproses mesin C++ (jauh lebih cepat); yang kecil tetap Kotlin
        const val NATIVE_THRESHOLD = 200_000
    }

    /** Status pembuatan daftar: indeks kategori & penghitung nama kembar agar tetap cepat untuk puluhan ribu channel. */
    private class Builder(val result: Playlist) {
        val categories = HashMap<String?, Category>()
        val duplicates = HashMap<String?, HashMap<String, Int>>()
    }

    fun parse(content: String?): Playlist {
        if (content == null) throw Exception("Empty Content")
        if (content.length >= NATIVE_THRESHOLD) {
            val fast = parseNative(content)
            if (fast != null) return fast
        }
        return parseKotlin(content)
    }

    /** Jalur cepat: C++ membaca seluruh baris, Kotlin hanya merangkai hasilnya. */
    private fun parseNative(content: String): Playlist? {
        val bytes = NativeEngine.parseM3u(content) ?: return null
        val text = String(bytes, Charsets.UTF_8)
        val result = Playlist()
        val builder = Builder(result)
        var pos = 0
        var first = true
        while (pos < text.length) {
            val end = text.indexOf('\u0002', pos)
            if (end < 0) break
            if (first) {
                first = false
                if (end > pos) {
                    for (u in text.substring(pos, end).split('\u0001')) {
                        if (u.isNotEmpty() && !result.epgUrls.contains(u)) result.epgUrls.add(u)
                    }
                }
            } else {
                val f = text.substring(pos, end).split('\u0001')
                if (f.size >= 11) {
                    val raw = ChannelRaw()
                    raw.name = f[0].takeIf { it.isNotEmpty() }
                    raw.group = f[1].takeIf { it.isNotEmpty() }
                    raw.logoUrl = f[2]
                    raw.tvgId = f[3]
                    raw.drmType = f[5].takeIf { it.isNotEmpty() }
                    raw.drmKey = f[6].takeIf { it.isNotEmpty() }
                    raw.userAgent = f[7].takeIf { it.isNotEmpty() }
                    raw.referer = f[8].takeIf { it.isNotEmpty() }
                    raw.origin = f[9].takeIf { it.isNotEmpty() }
                    raw.cookie = f[10].takeIf { it.isNotEmpty() }
                    finishChannel(builder, raw, f[4])
                }
            }
            pos = end + 1
        }
        // aman: jika tidak ada hasil, biarkan parser Kotlin yang memutuskan
        return if (result.categories.isEmpty()) null else result
    }

    private fun parseKotlin(content: String): Playlist {
        val result = Playlist()
        val builder = Builder(result)
        var raw = ChannelRaw()

        content.lines().forEach { rawLine ->
            val line = rawLine.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) return@forEach

            when {
                line.startsWith("#EXTM3U", true) -> readHeader(line, result)
                line.startsWith("#EXTVLCOPT", true) -> readVlcOption(line, raw)
                line.startsWith("#EXTGRP", true) -> {
                    val group = line.substringAfter(":", "").trim()
                    if (group.isNotEmpty()) raw.group = group
                }
                line.startsWith("#KODIPROP", true) -> readKodiProp(line, raw)
                line.startsWith("#EXTHTTP", true) -> readExtHttp(line, raw)
                line.startsWith("#EXTINF", true) -> readInfo(line, raw)
                line.startsWith("#") -> { }
                line.isStreamUrl() -> {
                    addChannel(builder, raw, line)
                    raw = ChannelRaw()
                }
                else -> { }
            }
        }
        return result
    }

    /** Header: #EXTM3U url-tvg="http://.../epg.xml.gz,http://..."  (alamat panduan acara) */
    private fun readHeader(line: String, result: Playlist) {
        attrRegex.findAll(line).forEach { m ->
            val key = m.groupValues[1].lowercase()
            if (key == "url-tvg" || key == "x-tvg-url" || key == "tvg-url") {
                m.groupValues[2].split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { url ->
                    if (!result.epgUrls.contains(url)) result.epgUrls.add(url)
                }
            }
        }
    }

    private fun readInfo(line: String, raw: ChannelRaw) {
        val attrs = HashMap<String, String>()
        var lastAttrEnd = line.indexOf(':')
        attrRegex.findAll(line).forEach { m ->
            attrs[m.groupValues[1].lowercase()] = m.groupValues[2]
            lastAttrEnd = m.range.last
        }

        // nama channel = teks setelah koma pertama sesudah atribut terakhir
        val comma = line.indexOf(',', if (lastAttrEnd < 0) 0 else lastAttrEnd + 1)
        var name = if (comma >= 0) line.substring(comma + 1).trim() else ""
        if (name.isBlank()) name = attrs["tvg-name"]?.trim() ?: ""
        raw.name = if (name.isBlank()) "NO NAME" else name

        val group = attrs["group-title"]
        if (!group.isNullOrBlank()) raw.group = group.trim()

        raw.logoUrl = attrs["tvg-logo"] ?: attrs["tvg-logo-small"] ?: attrs["logo"]
        raw.tvgId = attrs["tvg-id"]

        attrs["http-user-agent"]?.let { applyHeader("user-agent", it, raw, true) }
        attrs["http-referrer"]?.let { applyHeader("referer", it, raw, true) }
    }

    private fun readVlcOption(line: String, raw: ChannelRaw) {
        val body = line.substringAfter(":", "")
        val key = body.substringBefore("=").trim().lowercase()
        val value = body.substringAfter("=", "").trim()
        if (value.isEmpty()) return
        applyHeader(key, value, raw, true)
    }

    private fun readKodiProp(line: String, raw: ChannelRaw) {
        val body = line.substringAfter(":", "")
        val key = body.substringBefore("=").trim().lowercase()
        val value = body.substringAfter("=", "").trim()
        if (value.isEmpty()) return
        when {
            key.endsWith("license_type") -> raw.drmType = value
            key.endsWith("license_key") ->
                raw.drmKey = if (value.startsWith("http", true)) value.substringBefore("|").trim() else value
            key.endsWith("stream_headers") || key.endsWith("manifest_headers") ->
                readHeaderString(value, raw, true)
        }
    }

    private fun readExtHttp(line: String, raw: ChannelRaw) {
        try {
            val json = JsonParser.parseString(line.substringAfter(":", "")).asJsonObject
            for (entry in json.entrySet()) {
                applyHeader(entry.key, entry.value.asString, raw, true)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** "User-Agent=xxx&Referer=yyy" atau dipisah "|" */
    private fun readHeaderString(text: String, raw: ChannelRaw, override: Boolean) {
        text.split("|", "&").forEach { part ->
            if (!part.contains("=")) return@forEach
            val key = part.substringBefore("=").trim().lowercase()
            val value = part.substringAfter("=").trim()
            if (value.isNotEmpty()) applyHeader(key, value, raw, override)
        }
    }

    private fun applyHeader(key: String, value: String, raw: ChannelRaw, override: Boolean) {
        val k = key.lowercase()
        val v = decodeIfNeeded(value.trim())
        if (v.isEmpty()) return
        when {
            k.contains("user-agent") -> if (override || raw.userAgent == null) raw.userAgent = v
            k.contains("referrer") || k.contains("referer") -> if (override || raw.referer == null) raw.referer = v
            k.contains("origin") -> if (override || raw.origin == null) raw.origin = v
            k.contains("cookie") -> if (override || raw.cookie == null) raw.cookie = v
        }
    }

    private fun decodeIfNeeded(value: String): String {
        if (!value.contains("%")) return value
        return try { URLDecoder.decode(value, "utf-8") } catch (e: Exception) { value }
    }

    private fun addChannel(builder: Builder, raw: ChannelRaw, line: String) {
        // pisahkan url dengan opsi header gaya Kodi
        val streamUrl = line.substringBefore("|").trim()
        val options = line.substringAfter("|", "")
        if (options.isNotEmpty()) readHeaderString(options, raw, false)
        finishChannel(builder, raw, streamUrl)
    }

    private fun finishChannel(builder: Builder, raw: ChannelRaw, streamUrl: String) {
        val result = builder.result

        // tentukan drm
        var drmType = raw.drmType
        val drmKey = raw.drmKey?.trim()
        if (!drmKey.isNullOrEmpty() && drmType.isNullOrBlank()) {
            drmType = if (drmKey.startsWith("http", true)) "widevine" else "clearkey"
        }
        val drmId = if (drmKey.isNullOrEmpty()) null else drmKey.toCRC32()
        if (drmId != null && result.drmLicenses.none { d -> d.id == drmId }) {
            result.drmLicenses.add(
                DrmLicense().apply {
                    id = drmId
                    key = drmKey.toString()
                    type = drmType ?: "clearkey"
                }
            )
        }

        val chName = raw.name.normalize() ?: "NO NAME"
        val channel = Channel().apply {
            name = chName
            logoUrl = raw.logoUrl.toLogoUrl()
            this.streamUrl = streamUrl
            this.drmId = drmId
            userAgent = raw.userAgent
            referer = raw.referer
            origin = raw.origin
            cookie = raw.cookie
            tvgId = raw.tvgId?.trim()?.takeIf { it.isNotEmpty() }
        }

        val catName = (raw.group?.takeIf { it.isNotBlank() } ?: "UNCATEGORIZED").normalize()
        val category = builder.categories[catName]
        val counter = builder.duplicates.getOrPut(catName) { HashMap() }
        if (category == null) {
            val created = Category().apply {
                name = catName
                channels = arrayListOf(channel)
            }
            builder.categories[catName] = created
            result.categories.add(created)
        } else {
            // nama kembar diberi nomor:  "CNN", "CNN #1", "CNN #2" ...
            val duplicate = counter[chName] ?: 0
            if (duplicate > 0) channel.name = "$chName #$duplicate"
            category.channels?.add(channel)
        }
        val base = (channel.name ?: chName).substringBefore(" #")
        counter[base] = (counter[base] ?: 0) + 1
    }
}
