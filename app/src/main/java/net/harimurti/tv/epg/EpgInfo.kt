package net.harimurti.tv.epg

/** Acara yang sedang tayang dan berikutnya untuk satu channel (waktu dalam detik epoch UTC). */
class EpgInfo(
    val nowTitle: String,
    val nowStart: Long,
    val nowStop: Long,
    val nextTitle: String,
    val nextStart: Long,
    val nextStop: Long
) {
    val hasNow: Boolean get() = nowTitle.isNotEmpty()
    val hasNext: Boolean get() = nextTitle.isNotEmpty()

    /** Persentase acara yang sudah berjalan (0..100). */
    fun progress(nowSec: Long): Int {
        if (!hasNow || nowStop <= nowStart) return 0
        return (((nowSec - nowStart) * 100) / (nowStop - nowStart)).toInt().coerceIn(0, 100)
    }
}

/** Format jam untuk tampilan (HH:mm, zona waktu perangkat). Hanya dipakai dari thread utama. */
object EpgFormat {
    private val format = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())

    fun time(epochSec: Long): String = format.format(java.util.Date(epochSec * 1000L))
}

/** Satu hasil pencarian acara: channel EPG, judul, waktu (detik epoch), dan apakah sedang tayang. */
class EpgHit(
    val channelId: String,
    val title: String,
    val start: Long,
    val stop: Long,
    val airing: Boolean
)

/** Satu baris jadwal acara. */
class EpgItem(val title: String, val start: Long, val stop: Long, val airing: Boolean)
