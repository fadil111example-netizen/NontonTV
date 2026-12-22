package net.harimurti.tv.nativelib

/** Hasil deteksi jenis stream (dari mesin C++ atau fallback Kotlin). */
class StreamInfo(
    val kind: Int,
    val drmMask: Int,
    val live: Int,            // 1 = live, 0 = VOD, -1 = tidak diketahui
    val maxHeight: Int,
    val maxBitrateKbps: Int,
    val variants: Int
) {
    companion object {
        const val UNKNOWN = 0
        const val HLS = 1
        const val DASH = 2
        const val SMOOTH = 3
        const val MPEGTS = 4
        const val MP4 = 5
        const val FLV = 6
        const val MATROSKA = 7
        const val OGG = 8
        const val MP3 = 9
        const val AAC = 10
        const val WAV = 11
        const val ASF = 12
        const val MPEGPS = 13
        const val CHANNEL_PLAYLIST = 14
        const val HTML = 15
        const val JSON = 16
        const val XML = 17
        const val EMPTY = 18

        const val DRM_WIDEVINE = 1
        const val DRM_PLAYREADY = 2
        const val DRM_CLEARKEY = 4
        const val DRM_FAIRPLAY = 8
        const val DRM_AES128 = 16
        const val DRM_CENC_OTHER = 32

        fun labelOf(kind: Int): String {
            return when (kind) {
                HLS -> "HLS"
                DASH -> "DASH"
                SMOOTH -> "Smooth"
                MPEGTS -> "MPEG-TS"
                MP4 -> "MP4"
                FLV -> "FLV"
                MATROSKA -> "MKV/WebM"
                OGG -> "Ogg"
                MP3 -> "MP3"
                AAC -> "AAC"
                WAV -> "WAV"
                ASF -> "ASF"
                MPEGPS -> "MPEG-PS"
                CHANNEL_PLAYLIST -> "Playlist"
                HTML -> "HTML"
                JSON -> "JSON"
                XML -> "XML"
                else -> ""
            }
        }
    }

    /** Respons ini bukan stream media (halaman web, JSON, XML, atau kosong). */
    val isNotAStream: Boolean
        get() = kind == HTML || kind == JSON || kind == XML || kind == EMPTY

    val kindLabel: String get() = labelOf(kind)

    /** Nama sistem DRM / enkripsi yang terdeteksi, dipisah koma. */
    fun drmLabel(): String {
        val names = ArrayList<String>()
        if (drmMask and DRM_WIDEVINE != 0) names.add("Widevine")
        if (drmMask and DRM_PLAYREADY != 0) names.add("PlayReady")
        if (drmMask and DRM_CLEARKEY != 0) names.add("ClearKey")
        if (drmMask and DRM_FAIRPLAY != 0) names.add("FairPlay")
        if (drmMask and DRM_AES128 != 0) names.add("AES-128")
        if (drmMask and DRM_CENC_OTHER != 0) names.add("CENC")
        return names.joinToString(", ")
    }

    /** Butuh kunci/lisensi DRM (Widevine / PlayReady / ClearKey). */
    val needsLicense: Boolean
        get() = drmMask and (DRM_WIDEVINE or DRM_PLAYREADY or DRM_CLEARKEY) != 0
}
