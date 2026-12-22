package net.harimurti.tv.nativelib

/** Fallback Kotlin untuk pendeteksi stream (aturan disamakan dengan stream_sniff.h). */
object StreamSniffKotlin {
    private fun at(d: ByteArray, i: Int): Int = d[i].toInt() and 0xFF

    private fun tag(d: ByteArray, off: Int, text: String): Boolean {
        if (off + text.length > d.size) return false
        for (k in text.indices) if (at(d, off + k) != text[k].code) return false
        return true
    }

    private fun looksLikeTs(d: ByteArray, n: Int): Boolean {
        for (sz in intArrayOf(188, 192)) {
            val maxOffset = minOf(sz - 1, if (n > sz) n - 1 else 0)
            for (off in 0..maxOffset) {
                if (at(d, off) != 0x47) continue
                var hits = 1
                for (k in 1..5) {
                    val idx = off + k * sz
                    if (idx >= n) break
                    if (at(d, idx) == 0x47) hits++ else {
                        hits = 0
                        break
                    }
                }
                if (hits >= 3) return true
                if (hits == 2 && n < off + 3 * sz) return true
            }
        }
        return false
    }

    private fun isMpegAudioFrame(d: ByteArray, n: Int): Boolean {
        if (n < 4 || at(d, 0) != 0xFF || (at(d, 1) and 0xE0) != 0xE0) return false
        val version = (at(d, 1) shr 3) and 3
        val layer = (at(d, 1) shr 1) and 3
        val bitrate = (at(d, 2) shr 4) and 15
        val rate = (at(d, 2) shr 2) and 3
        return version != 1 && layer != 0 && bitrate != 15 && bitrate != 0 && rate != 3
    }

    private fun isAdts(d: ByteArray, n: Int): Boolean {
        return n >= 7 && at(d, 0) == 0xFF && (at(d, 1) and 0xF6) == 0xF0 && ((at(d, 2) shr 2) and 15) < 13
    }

    fun sniff(d: ByteArray, len: Int, truncated: Boolean): StreamInfo {
        val n = minOf(len, d.size)
        if (n <= 0) return StreamInfo(StreamInfo.EMPTY, 0, -1, 0, 0, 0)
        fun simple(kind: Int) = StreamInfo(kind, 0, -1, 0, 0, 0)

        if (n >= 4 && tag(d, 0, "FLV") && at(d, 3) == 0x01) return simple(StreamInfo.FLV)
        if (n >= 4 && at(d, 0) == 0x1A && at(d, 1) == 0x45 && at(d, 2) == 0xDF && at(d, 3) == 0xA3) {
            return simple(StreamInfo.MATROSKA)
        }
        if (n >= 4 && tag(d, 0, "OggS")) return simple(StreamInfo.OGG)
        if (n >= 12 && tag(d, 0, "RIFF") && tag(d, 8, "WAVE")) return simple(StreamInfo.WAV)
        if (n >= 8 && at(d, 0) == 0x30 && at(d, 1) == 0x26 && at(d, 2) == 0xB2 && at(d, 3) == 0x75 &&
            at(d, 4) == 0x8E && at(d, 5) == 0x66 && at(d, 6) == 0xCF && at(d, 7) == 0x11
        ) return simple(StreamInfo.ASF)
        if (n >= 4 && at(d, 0) == 0 && at(d, 1) == 0 && at(d, 2) == 1 && at(d, 3) == 0xBA) {
            return simple(StreamInfo.MPEGPS)
        }
        if (n >= 8) {
            for (t in arrayOf("ftyp", "styp", "moov", "moof", "mdat", "free", "wide")) {
                if (tag(d, 4, t)) return simple(StreamInfo.MP4)
            }
        }
        if (n >= 3 && tag(d, 0, "ID3")) return simple(StreamInfo.MP3)
        if (isAdts(d, n)) return simple(StreamInfo.AAC)
        if (isMpegAudioFrame(d, n)) return simple(StreamInfo.MP3)
        if (looksLikeTs(d, n)) return simple(StreamInfo.MPEGTS)

        // ---- teks ----
        var start = 0
        if (n >= 3 && at(d, 0) == 0xEF && at(d, 1) == 0xBB && at(d, 2) == 0xBF) start = 3
        while (start < n && (at(d, start) == 0x20 || at(d, start) == 0x09 || at(d, start) == 0x0D || at(d, start) == 0x0A)) {
            start++
        }
        if (start >= n) return simple(StreamInfo.EMPTY)

        val textLen = minOf(n - start, 64 * 1024)
        val text = String(d, start, textLen, Charsets.ISO_8859_1)
        val cut = truncated || (n - start) > textLen
        return when (text[0]) {
            '#' -> when {
                !text.startsWith("#EXTM3U") -> simple(StreamInfo.UNKNOWN)
                text.contains("#EXT-X-") -> analyzeHls(text, cut)
                else -> simple(StreamInfo.CHANNEL_PLAYLIST)
            }
            '<' -> {
                val lower = text.lowercase()
                val head = lower.take(2048)
                when {
                    lower.contains("<mpd") -> analyzeDash(lower)
                    lower.contains("<smoothstreamingmedia") -> analyzeSmooth(lower)
                    head.contains("<html") || head.contains("<!doctype html") ||
                            head.contains("<body") || head.contains("<head") -> simple(StreamInfo.HTML)
                    else -> simple(StreamInfo.XML)
                }
            }
            '{', '[' -> simple(StreamInfo.JSON)
            else -> simple(StreamInfo.UNKNOWN)
        }
    }

    private fun drmBit(scheme: String): Int {
        return when {
            scheme.contains("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed") || scheme.contains("widevine") -> StreamInfo.DRM_WIDEVINE
            scheme.contains("9a04f079-9840-4286-ab92-e65be0885f95") || scheme.contains("playready") ||
                    scheme.contains("mspr") -> StreamInfo.DRM_PLAYREADY
            scheme.contains("e2719d58-a985-b3c9-781a-b030af78d30e") ||
                    scheme.contains("1077efec-c0b2-4d02-ace3-3c1e52e2fb4b") || scheme.contains("clearkey") -> StreamInfo.DRM_CLEARKEY
            scheme.contains("94ce86fb-07ff-4f43-adb8-93d2fa968ca2") || scheme.contains("streamingkeydelivery") ||
                    scheme.contains("fairplay") -> StreamInfo.DRM_FAIRPLAY
            else -> 0
        }
    }

    private fun hlsAttr(line: String, name: String): String? {
        val key = "$name="
        var pos = 0
        while (true) {
            pos = line.indexOf(key, pos)
            if (pos < 0) return null
            if (pos > 0 && line[pos - 1] != ':' && line[pos - 1] != ',') {
                pos += key.length
                continue
            }
            val i = pos + key.length
            if (i < line.length && line[i] == '"') {
                val end = line.indexOf('"', i + 1)
                return if (end < 0) line.substring(i + 1) else line.substring(i + 1, end)
            }
            val end = line.indexOf(',', i)
            return if (end < 0) line.substring(i) else line.substring(i, end)
        }
    }

    private fun analyzeHls(text: String, truncated: Boolean): StreamInfo {
        var variants = 0
        var maxHeight = 0
        var maxKbps = 0
        var drm = 0
        var hasEnd = false
        var vod = false
        var event = false
        for (raw in text.split('\n')) {
            val line = raw.trimEnd('\r')
            if (line.isEmpty() || line[0] != '#') continue
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                variants++
                val bw = hlsAttr(line, "BANDWIDTH")?.toLongOrNull() ?: 0L
                if (bw > 0) maxKbps = maxOf(maxKbps, (bw / 1000).toInt())
                val res = hlsAttr(line, "RESOLUTION")
                val h = res?.substringAfter('x', "")?.toIntOrNull() ?: 0
                if (h > 0) maxHeight = maxOf(maxHeight, h)
            } else if (line.startsWith("#EXT-X-KEY") || line.startsWith("#EXT-X-SESSION-KEY")) {
                val method = (hlsAttr(line, "METHOD") ?: "").lowercase()
                val scheme = drmBit((hlsAttr(line, "KEYFORMAT") ?: "").lowercase())
                if (method == "none") {
                    // tanpa enkripsi
                } else if (scheme != 0) drm = drm or scheme
                else if (method == "aes-128") drm = drm or StreamInfo.DRM_AES128
                else if (method.isNotEmpty()) drm = drm or StreamInfo.DRM_CENC_OTHER
            } else if (line.startsWith("#EXT-X-ENDLIST")) hasEnd = true
            else if (line.startsWith("#EXT-X-PLAYLIST-TYPE")) {
                if (line.contains("VOD")) vod = true
                if (line.contains("EVENT")) event = true
            }
        }
        val live = when {
            variants > 0 -> -1
            hasEnd || vod -> 0
            event || !truncated -> 1
            else -> -1
        }
        return StreamInfo(StreamInfo.HLS, drm, live, maxHeight, maxKbps, variants)
    }

    private fun analyzeDash(lower: String): StreamInfo {
        val live = when {
            lower.contains("type=\"dynamic\"") -> 1
            lower.contains("type=\"static\"") -> 0
            else -> -1
        }
        var drm = 0
        var generic = false
        for (m in Regex("<contentprotection[^>]*>").findAll(lower)) {
            val s = Regex("schemeiduri=\"([^\"]*)\"").find(m.value)?.groupValues?.get(1) ?: continue
            val bit = drmBit(s)
            if (bit != 0) drm = drm or bit
            else if (s.contains("mp4protection")) generic = true
            else drm = drm or StreamInfo.DRM_CENC_OTHER
        }
        if (generic && drm == 0) drm = StreamInfo.DRM_CENC_OTHER
        var maxHeight = 0
        for (m in Regex(" height=\"(\\d+)\"").findAll(lower)) {
            maxHeight = maxOf(maxHeight, m.groupValues[1].toIntOrNull() ?: 0)
        }
        var maxKbps = 0
        for (m in Regex(" bandwidth=\"(\\d+)\"").findAll(lower)) {
            maxKbps = maxOf(maxKbps, ((m.groupValues[1].toLongOrNull() ?: 0L) / 1000).toInt())
        }
        val variants = Regex("<representation").findAll(lower).count()
        return StreamInfo(StreamInfo.DASH, drm, live, maxHeight, maxKbps, variants)
    }

    private fun analyzeSmooth(lower: String): StreamInfo {
        val live = if (lower.contains("islive=\"true\"")) 1 else 0
        val drm = if (lower.contains("protectionheader")) StreamInfo.DRM_PLAYREADY else 0
        val variants = Regex("<qualitylevel").findAll(lower).count()
        val h = Regex("maxheight=\"(\\d+)\"").find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return StreamInfo(StreamInfo.SMOOTH, drm, live, h, 0, variants)
    }
}
