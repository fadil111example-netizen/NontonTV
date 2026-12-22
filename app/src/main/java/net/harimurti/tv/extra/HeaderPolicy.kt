package net.harimurti.tv.extra

import android.os.Build
import net.harimurti.tv.BuildConfig
import net.harimurti.tv.model.Channel

/**
 * Pola header permintaan HTTP. Banyak server IPTV/CDN hanya menerima kombinasi header tertentu
 * (User-Agent, Referer, Origin, Accept, kompresi). Jika sebuah channel ditolak (HTTP 4xx/5xx),
 * pemutar mencoba pola berikutnya secara otomatis dan mengingat pola yang berhasil untuk server itu.
 */
class HeaderPolicy(
    val name: String,
    private val forcedUserAgent: String?,
    private val refererMode: Int,
    private val sendOrigin: Boolean,
    private val browserHeaders: Boolean,
    val gzip: Boolean
) {
    companion object {
        private const val REF_PLAYLIST = 0   // Referer dari playlist
        private const val REF_NONE = 1       // tanpa Referer / Origin
        private const val REF_SELF = 2       // Referer = alamat server stream itu sendiri

        private const val CHROME =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                    "Chrome/124.0.0.0 Safari/537.36"
        private const val ANDROID =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                    "Chrome/124.0.0.0 Mobile Safari/537.36"
        private const val VLC = "VLC/3.0.20 LibVLC/3.0.20"

        val ALL: List<HeaderPolicy> = listOf(
            HeaderPolicy("Default", null, REF_PLAYLIST, false, false, false),
            HeaderPolicy("Browser", null, REF_PLAYLIST, true, true, true),
            HeaderPolicy("Chrome", CHROME, REF_PLAYLIST, true, true, true),
            HeaderPolicy("Tanpa-Referer", CHROME, REF_NONE, false, true, true),
            HeaderPolicy("Referer-Sendiri", CHROME, REF_SELF, true, true, true),
            HeaderPolicy("VLC", VLC, REF_PLAYLIST, false, false, false),
            HeaderPolicy("Android", ANDROID, REF_PLAYLIST, true, true, true)
        )

        /** "https://host:port" dari sebuah url, atau null. */
        fun originOf(url: String?): String? {
            if (url == null) return null
            val schemeEnd = url.indexOf("://")
            if (schemeEnd <= 0) return null
            var end = url.length
            for (i in schemeEnd + 3 until url.length) {
                val c = url[i]
                if (c == '/' || c == '?' || c == '#') {
                    end = i
                    break
                }
            }
            if (end <= schemeEnd + 3) return null
            return url.substring(0, end)
        }
    }

    fun userAgent(channel: Channel): String {
        forcedUserAgent?.let { return it }
        channel.userAgent?.takeIf { it.isNotBlank() }?.let { return it }
        return "NontonTV/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE})"
    }

    fun headers(channel: Channel, streamUrl: String?): HashMap<String, String> {
        val headers = HashMap<String, String>()
        val playlistReferer = channel.referer?.takeIf { it.isNotBlank() }
        val referer: String? = when (refererMode) {
            REF_PLAYLIST -> playlistReferer
            REF_SELF -> originOf(streamUrl)?.let { "$it/" }
            else -> null
        }
        referer?.let { headers["Referer"] = it }

        if (sendOrigin) {
            val origin = channel.origin?.takeIf { it.isNotBlank() } ?: originOf(referer)
            origin?.let { headers["Origin"] = it }
        } else if (refererMode != REF_NONE) {
            channel.origin?.takeIf { it.isNotBlank() }?.let { headers["Origin"] = it }
        }

        channel.cookie?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }

        if (browserHeaders) {
            headers["Accept"] = "*/*"
            headers["Accept-Language"] = "en-US,en;q=0.9,id;q=0.8"
        }
        return headers
    }
}
