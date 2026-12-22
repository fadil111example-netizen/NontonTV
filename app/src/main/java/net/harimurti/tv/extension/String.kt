package net.harimurti.tv.extension

import android.text.Html
import androidx.media3.common.C
import okhttp3.Request
import java.io.File
import java.net.URLDecoder
import java.util.*
import java.util.zip.CRC32

fun String?.isLinkUrl(): Boolean {
    if (this == null) return false
    return Regex("^https?://(?:[\\w.-]+\\.[a-zA-Z]{2,6}|\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3})(?::\\d+)?(?:/.*)?\$")
        .matches(this)
}

private val STREAM_URL_REGEX = Regex(
    "^(?:https?|rt[m|s]?p)://(?:[\\w.-]+\\.[a-zA-Z]{2,6}|\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3})(?::\\d+)?(?:/.*)?\$"
)

// multicast UDP / RTP (contoh: udp://@239.1.1.1:5000) tidak berbentuk domain biasa
private val MULTICAST_URL_REGEX = Regex(
    "^(?:udp|rtp)://@?[\\w.\\-\\[\\]:]+(?::\\d+)?(?:[/?].*)?\$",
    RegexOption.IGNORE_CASE
)

fun String?.isStreamUrl(): Boolean {
    if (this == null) return false
    if (MULTICAST_URL_REGEX.matches(this)) return true
    // file lokal (playlist lokal yang menunjuk ke file video/audio di perangkat)
    if (startsWith("file://", true) || startsWith("content://", true)) return true
    return STREAM_URL_REGEX.matches(this)
}

fun String?.isPathExist(): Boolean {
    return File(this.toString()).exists()
}

fun String?.toFile(): File {
    return File(this.toString())
}

fun String?.findPattern(pattern: String): String? {
    if (this == null) return null
    val result = Regex(pattern, RegexOption.IGNORE_CASE).matchEntire(this)
    return result?.groups?.get(1)?.value
}

@Suppress("DEPRECATION")
private val REPEATED_SYMBOLS = Regex("([~@#\$%&<>{}();_=])(?:\\1{2,})")

fun String?.normalize(): String? {
    if (this == null) return null
    // jalur cepat: teks biasa (tanpa entitas/tag HTML dan spasi aneh) tidak perlu lewat Html.fromHtml
    val plain = indexOf('&') < 0 && indexOf('<') < 0 && indexOf('\n') < 0 && indexOf('\r') < 0 &&
            indexOf('\t') < 0 && !contains("  ")
    val decoded = if (plain) this else Html.fromHtml(this).toString()
    return REPEATED_SYMBOLS.replace(decoded, "").trim()
}

fun String.toRequest(): Request {
    return Request.Builder().url(this).build()
}

fun String.toRequestBuilder(): Request.Builder {
    return Request.Builder().url(this)
}

fun String.decodeUrl(): String {
    // '+' dijaga tetap '+' (token/query), hanya %xx yang di-decode
    return try {
        URLDecoder.decode(this.replace("+", "%2B"), "utf-8")
    } catch (e: Exception) {
        this
    }
}

fun String.decodeHex(): ByteArray {
    val hex = this.trim()
    return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}

fun String.toClearKey(): ByteArray {
    val raw = this.trim()
    // sudah berbentuk JSON ClearKey, pakai apa adanya
    if (raw.startsWith("{")) return raw.toByteArray()

    // format "kid:key" atau beberapa pasang "kid1:key1,kid2:key2"
    val keys = StringBuilder()
    raw.split(",").map { it.trim() }.filter { it.contains(":") }.forEach { pair ->
        val keyId = pair.substringBefore(":").trim().decodeHex().toBase64Url()
        val keyValue = pair.substringAfter(":").trim().decodeHex().toBase64Url()
        if (keys.isNotEmpty()) keys.append(",")
        keys.append("""{"kty":"oct","k":"$keyValue","kid":"$keyId"}""")
    }
    return """{"keys":[$keys],"type":"temporary"}""".toByteArray()
}

fun String.toCRC32(): String {
    val bytes = this.toByteArray()
    return CRC32().apply { update(bytes) }.value.toString()
}

fun String.toUUID(): UUID {
    val type = this.lowercase()
    return when {
        type.contains("clearkey") -> C.CLEARKEY_UUID
        type.contains("widevine") -> C.WIDEVINE_UUID
        type.contains("playready") -> C.PLAYREADY_UUID
        else -> C.UUID_NIL
    }
}

/** Rapikan url logo: kosong -> null, "//host/x.png" -> "https://host/x.png" */
fun String?.toLogoUrl(): String? {
    val url = this?.trim()
    if (url.isNullOrEmpty()) return null
    return when {
        url.startsWith("//") -> "https:$url"
        url.startsWith("http://", true) || url.startsWith("https://", true) -> url
        else -> null
    }
}
