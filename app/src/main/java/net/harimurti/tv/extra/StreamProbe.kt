package net.harimurti.tv.extra

import net.harimurti.tv.App
import net.harimurti.tv.nativelib.NativeEngine
import net.harimurti.tv.nativelib.StreamInfo
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Mengambil byte awal sebuah stream (maks 64 KB) lalu meminta mesin C++ menentukan jenisnya.
 * Dipakai saat pemutaran gagal agar aplikasi tahu penyebab sebenarnya dan memperbaikinya sendiri.
 * Panggil dari thread latar belakang!
 */
object StreamProbe {
    class Result(
        val info: StreamInfo?,
        val httpCode: Int,
        val contentType: String?,
        val text: String?   // isi (untuk playlist kecil), null jika bukan teks
    )

    private fun looksTextual(d: ByteArray, n: Int): Boolean {
        var i = 0
        if (n >= 3 && (d[0].toInt() and 0xFF) == 0xEF) i = 3
        while (i < n && (d[i].toInt() == 0x20 || d[i].toInt() == 0x09 || d[i].toInt() == 0x0D || d[i].toInt() == 0x0A)) i++
        if (i >= n) return true
        val c = d[i].toInt().toChar()
        return c == '#' || c == '<' || c == '{' || c == '['
    }

    fun probe(url: String, userAgent: String, headers: Map<String, String>, maxBytes: Int = 64 * 1024): Result {
        return try {
            val client = OkHttpClient.Builder()
                .followRedirects(true)
                .followSslRedirects(true)
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .sslSocketFactory(App.sslSocketFactory, HttpsTrustManager())
                .build()
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Range", "bytes=0-" + (maxBytes - 1))
            for ((k, v) in headers) builder.header(k, v)

            client.newCall(builder.build()).execute().use { response ->
                val code = response.code()
                val contentType = response.header("Content-Type")
                if (code >= 400) return Result(null, code, contentType, null)

                val body = response.body() ?: return Result(null, code, contentType, null)
                val stream = body.byteStream()
                val buffer = ByteArray(maxBytes)
                var total = 0
                var eof = false
                while (total < maxBytes) {
                    val n = stream.read(buffer, total, maxBytes - total)
                    if (n < 0) {
                        eof = true
                        break
                    }
                    total += n
                    // stream biner (TS/MP4/...) cukup beberapa KB; manifest teks dibaca sampai habis
                    if (total >= 4096 && !looksTextual(buffer, total)) break
                }
                val info = NativeEngine.sniff(buffer, total, !eof)
                val text = if (looksTextual(buffer, total)) String(buffer, 0, total, Charsets.UTF_8) else null
                Result(info, code, contentType, text)
            }
        } catch (e: Exception) {
            Result(null, -1, null, null)
        }
    }

    /** URL stream pertama pada playlist kecil (contoh: tautan channel yang mengembalikan M3U satu baris). */
    fun firstStreamUrl(playlistText: String?): String? {
        if (playlistText == null) return null
        for (raw in playlistText.lines()) {
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty() || line.startsWith("#")) continue
            val url = line.substringBefore("|").trim()
            if (url.contains("://")) return url
        }
        return null
    }
}
