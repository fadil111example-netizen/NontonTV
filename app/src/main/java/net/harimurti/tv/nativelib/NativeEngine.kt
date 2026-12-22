package net.harimurti.tv.nativelib

import android.graphics.Bitmap
import net.harimurti.tv.BuildConfig
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.Normalizer
import java.util.concurrent.Executors

/**
 * Mesin pencarian channel.
 * - Jika library native C++ (NDK 28 + CMake) berhasil dimuat, pencarian fuzzy berjalan di C++.
 * - Jika tidak (NDK tidak terpasang / ABI tidak didukung), otomatis memakai implementasi Kotlin
 *   dengan aturan skor yang sama, sehingga aplikasi tetap berfungsi normal.
 */
object NativeEngine {
    private var loaded = false

    // data untuk fallback Kotlin (sudah dinormalisasi)
    private var corpusNorm: List<String> = emptyList()
    private var lastNames: List<String> = emptyList()

    init {
        loaded = if (BuildConfig.NATIVE_ENABLED) {
            try {
                System.loadLibrary("nontontv_native")
                true
            } catch (t: Throwable) {
                false
            }
        } else false
    }

    @JvmStatic private external fun nativeSetCorpus(names: Array<String>): Int
    @JvmStatic private external fun nativeSearch(query: String, limit: Int): IntArray
    @JvmStatic private external fun nativeInfo(): String
    @JvmStatic private external fun nativeNaturalOrder(names: Array<String>): IntArray
    @JvmStatic private external fun nativeEpgReset(ids: Array<String>, names: Array<String>, nowSec: Long)
    @JvmStatic private external fun nativeEpgFeed(data: ByteArray, length: Int)
    @JvmStatic private external fun nativeEpgFinish(): Int
    @JvmStatic private external fun nativeEpgQuery(id: String, name: String, nowSec: Long): Array<String>?
    @JvmStatic private external fun nativeDominantColor(bitmap: Bitmap): Int
    @JvmStatic private external fun nativeProbe(host: String, port: Int, timeoutMs: Int): Int
    @JvmStatic private external fun nativeSniff(data: ByteArray, length: Int, truncated: Boolean): IntArray
    @JvmStatic private external fun nativeEpgSchedule(id: String, name: String, nowSec: Long, limit: Int): Array<String>?
    @JvmStatic private external fun nativeParseM3u(data: ByteArray, length: Int): ByteArray?
    @JvmStatic private external fun nativeProbeMany(hosts: Array<String>, ports: IntArray, timeoutMs: Int, workers: Int): IntArray
    @JvmStatic private external fun nativeEpgSearch(query: String, nowSec: Long, horizonSec: Long, limit: Int): Array<String>?

    val isNative: Boolean
        @Synchronized get() = loaded

    @Synchronized
    fun info(): String {
        if (loaded) {
            try {
                return nativeInfo()
            } catch (t: Throwable) {
                loaded = false
            }
        }
        return "Kotlin fallback"
    }

    /** Daftarkan seluruh nama channel. Indeks hasil pencarian merujuk ke urutan list ini. */
    @Synchronized
    fun setCorpus(names: List<String>) {
        lastNames = names
        if (loaded) {
            try {
                nativeSetCorpus(names.toTypedArray())
                corpusNorm = emptyList()
                return
            } catch (t: Throwable) {
                loaded = false
            }
        }
        corpusNorm = names.map { normalize(it) }
    }

    /** Hasil: indeks channel dari yang paling cocok. Query kosong = semua channel berurutan. */
    @Synchronized
    fun search(query: String, limit: Int = 0): IntArray {
        if (loaded) {
            try {
                return nativeSearch(query, limit)
            } catch (t: Throwable) {
                loaded = false
            }
        }
        return searchKotlin(query, limit)
    }

    // ------------------------------------------------------------------------------------------
    // Urutan alami (CH 2 sebelum CH 10)
    // ------------------------------------------------------------------------------------------
    @Synchronized
    fun naturalOrder(names: List<String>): IntArray {
        if (loaded) {
            try {
                return nativeNaturalOrder(names.toTypedArray())
            } catch (t: Throwable) {
                loaded = false
            }
        }
        // sortedWith bersifat stabil -> seri tetap mengikuti urutan asli
        val order = (0 until names.size).sortedWith { a, b -> naturalCompare(names[a], names[b]) }
        return order.toIntArray()
    }

    /** Normalisasi nama (huruf kecil, tanpa aksen/tanda baca) yang sama dengan mesin pencarian. */
    fun normalizeName(input: String): String = normalize(input)

    fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        var tie = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca in '0'..'9' && cb in '0'..'9') {
                var ei = i
                var ej = j
                while (ei < a.length && a[ei] in '0'..'9') ei++
                while (ej < b.length && b[ej] in '0'..'9') ej++
                var si = i
                var sj = j
                while (si + 1 < ei && a[si] == '0') si++
                while (sj + 1 < ej && b[sj] == '0') sj++
                val li = ei - si
                val lj = ej - sj
                if (li != lj) return if (li < lj) -1 else 1
                val c = a.substring(si, ei).compareTo(b.substring(sj, ej))
                if (c != 0) return if (c < 0) -1 else 1
                val zi = si - i
                val zj = sj - j
                if (tie == 0 && zi != zj) tie = if (zi < zj) -1 else 1
                i = ei
                j = ej
                continue
            }
            val la = if (ca in 'A'..'Z') ca + 32 else ca
            val lb = if (cb in 'A'..'Z') cb + 32 else cb
            if (la != lb) return if (la < lb) -1 else 1
            i++
            j++
        }
        val ra = a.length - i
        val rb = b.length - j
        if (ra != rb) return if (ra < rb) -1 else 1
        return tie
    }

    // ------------------------------------------------------------------------------------------
    // EPG (XMLTV): hanya untuk jalur native. Jalur Kotlin ada di EpgFallbackStore.
    // ------------------------------------------------------------------------------------------
    /** Mulai sesi EPG native. Mengembalikan false jika native tidak tersedia. */
    @Synchronized
    fun epgBegin(ids: List<String>, names: List<String>, nowSec: Long): Boolean {
        if (!loaded) return false
        return try {
            nativeEpgReset(ids.toTypedArray(), names.toTypedArray(), nowSec)
            true
        } catch (t: Throwable) {
            loaded = false
            false
        }
    }

    @Synchronized
    fun epgFeed(data: ByteArray, length: Int) {
        if (!loaded) return
        try {
            nativeEpgFeed(data, length)
        } catch (t: Throwable) {
            loaded = false
        }
    }

    @Synchronized
    fun epgEnd(): Int {
        if (!loaded) return 0
        return try {
            nativeEpgFinish()
        } catch (t: Throwable) {
            loaded = false
            0
        }
    }

    /** [judulSekarang, mulai, selesai, judulBerikut, mulai, selesai] (detik epoch) atau null. */
    @Synchronized
    fun epgQuery(id: String, name: String, nowSec: Long): Array<String>? {
        if (!loaded) return null
        return try {
            val r = nativeEpgQuery(id, name, nowSec)
            if (r == null || r.size < 6) null else r
        } catch (t: Throwable) {
            loaded = false
            null
        }
    }

    // ------------------------------------------------------------------------------------------
    // Warna dominan dari logo
    // ------------------------------------------------------------------------------------------
    /** Warna 0xAARRGGBB (opak), atau 0 jika tidak bisa ditentukan. */
    fun dominantColor(bitmap: Bitmap): Int {
        if (isNative) {
            try {
                val c = nativeDominantColor(bitmap)
                if (c != 0) return c
            } catch (t: Throwable) {
                synchronized(this) { loaded = false }
            }
        }
        return dominantColorKotlin(bitmap)
    }

    private fun dominantColorKotlin(source: Bitmap): Int {
        return try {
            val small = Bitmap.createScaledBitmap(source, 32, 32, true)
            val pixels = IntArray(32 * 32)
            small.getPixels(pixels, 0, 32, 0, 0, 32, 32)
            if (small !== source) small.recycle()
            for (pass in 0..1) {
                val weight = LongArray(4096)
                val sr = LongArray(4096)
                val sg = LongArray(4096)
                val sb = LongArray(4096)
                var any = false
                for (p in pixels) {
                    val a = (p ushr 24) and 0xFF
                    if (a < 128) continue
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    val mx = maxOf(r, maxOf(g, b))
                    val mn = minOf(r, minOf(g, b))
                    if (pass == 0 && (mn > 235 || mx < 28)) continue
                    val w = 4 + (mx - mn) * 12 / 255
                    val bucket = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
                    weight[bucket] += w.toLong()
                    sr[bucket] += r.toLong() * w
                    sg[bucket] += g.toLong() * w
                    sb[bucket] += b.toLong() * w
                    any = true
                }
                if (!any) continue
                var best = 0
                for (i in 1 until 4096) if (weight[i] > weight[best]) best = i
                val w = weight[best]
                if (w == 0L) continue
                val r = (sr[best] / w).toInt()
                val g = (sg[best] / w).toInt()
                val b = (sb[best] / w).toInt()
                return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            0
        } catch (t: Throwable) {
            0
        }
    }

    // ------------------------------------------------------------------------------------------
    // Cek keterjangkauan server. Panggil dari thread latar belakang!
    // Hasil >= 0 : ms | -1 timeout | -2 DNS gagal | -3 ditolak/tak terjangkau | -4 parameter salah
    // ------------------------------------------------------------------------------------------
    fun probe(host: String, port: Int, timeoutMs: Int): Int {
        if (host.isBlank() || port !in 1..65535 || timeoutMs <= 0) return -4
        if (isNative) {
            try {
                return nativeProbe(host, port, timeoutMs)
            } catch (t: Throwable) {
                synchronized(this) { loaded = false }
            }
        }
        val begin = System.nanoTime()
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            }
            ((System.nanoTime() - begin) / 1_000_000L).toInt()
        } catch (e: UnknownHostException) {
            -2
        } catch (e: SocketTimeoutException) {
            -1
        } catch (e: Exception) {
            -3
        }
    }

    // ------------------------------------------------------------------------------------------
    // Parser M3U berkecepatan tinggi (C++). Mengembalikan null jika native tidak tersedia/gagal.
    // Format: rekaman dipisah \u0002, kolom dipisah \u0001 (lihat m3u_core.h).
    // ------------------------------------------------------------------------------------------
    fun parseM3u(content: String): ByteArray? {
        if (!isNative) return null
        return try {
            val bytes = content.toByteArray(Charsets.UTF_8)
            nativeParseM3u(bytes, bytes.size)
        } catch (e: OutOfMemoryError) {
            null
        } catch (t: Throwable) {
            synchronized(this) { loaded = false }
            null
        }
    }

    // ------------------------------------------------------------------------------------------
    // Pemeriksaan banyak server sekaligus (multi-thread). Panggil dari thread latar belakang!
    // ------------------------------------------------------------------------------------------
    fun probeMany(hosts: List<String>, ports: IntArray, timeoutMs: Int, workers: Int): IntArray {
        if (isNative) {
            try {
                return nativeProbeMany(hosts.toTypedArray(), ports, timeoutMs, workers)
            } catch (t: Throwable) {
                synchronized(this) { loaded = false }
            }
        }
        val results = IntArray(hosts.size) { -4 }
        val pool = Executors.newFixedThreadPool(workers.coerceIn(1, 32))
        val futures = hosts.indices.map { i ->
            pool.submit(Runnable { results[i] = probe(hosts[i], ports.getOrElse(i) { 0 }, timeoutMs) })
        }
        for (f in futures) {
            try {
                f.get()
            } catch (e: Exception) {
                // abaikan: hasil tetap -4
            }
        }
        pool.shutdown()
        return results
    }

    /** Jadwal satu channel (4 string per acara) atau null jika native tidak tersedia. */
    @Synchronized
    fun epgSchedule(id: String, name: String, nowSec: Long, limit: Int): Array<String>? {
        if (!loaded) return null
        return try {
            nativeEpgSchedule(id, name, nowSec, limit)
        } catch (t: Throwable) {
            loaded = false
            null
        }
    }

    /** Cari acara EPG (5 string per hasil) atau null jika native tidak tersedia. */
    @Synchronized
    fun epgSearch(query: String, nowSec: Long, horizonSec: Long, limit: Int): Array<String>? {
        if (!loaded) return null
        return try {
            nativeEpgSearch(query, nowSec, horizonSec, limit)
        } catch (t: Throwable) {
            loaded = false
            null
        }
    }

    // ------------------------------------------------------------------------------------------
    // Deteksi jenis stream dari byte awal respons (HLS/DASH/TS/MP4/..., DRM, live/VOD)
    // ------------------------------------------------------------------------------------------
    fun sniff(data: ByteArray, length: Int, truncated: Boolean): StreamInfo {
        if (isNative) {
            try {
                val r = nativeSniff(data, length, truncated)
                if (r.size >= 6) return StreamInfo(r[0], r[1], r[2], r[3], r[4], r[5])
            } catch (t: Throwable) {
                synchronized(this) { loaded = false }
            }
        }
        return StreamSniffKotlin.sniff(data, length, truncated)
    }

    // ------------------------------------------------------------------------------------------
    // Fallback Kotlin (aturan skor disamakan dengan engine_core.h)
    // ------------------------------------------------------------------------------------------
    private fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        var pendingSpace = false
        for (ch in decomposed) {
            val type = Character.getType(ch)
            if (type == Character.NON_SPACING_MARK.toInt()) continue
            if (Character.isLetterOrDigit(ch)) {
                if (pendingSpace) {
                    sb.append(' ')
                    pendingSpace = false
                }
                sb.append(Character.toLowerCase(ch))
            } else {
                pendingSpace = sb.isNotEmpty()
            }
        }
        return sb.toString()
    }

    private fun score(q: String, tokens: List<String>, t: String): Int {
        if (q.isEmpty()) return 0
        if (t.isEmpty()) return -1
        if (t == q) return 1000

        val pos = t.indexOf(q)
        if (pos >= 0) {
            if (pos == 0) return 900 - minOf(t.length - q.length, 150)
            val wordStart = t[pos - 1] == ' '
            return (if (wordStart) 800 else 600) - minOf(pos, 150)
        }

        if (tokens.size > 1) {
            var bonus = 0
            var all = true
            for (tok in tokens) {
                val p = t.indexOf(tok)
                if (p < 0) {
                    all = false
                    break
                }
                if (p == 0 || t[p - 1] == ' ') bonus += 30
            }
            if (all) return 400 + bonus - minOf(t.length / 4, 100)
        }

        val compact = q.replace(" ", "")
        if (compact.length >= 3) {
            var ti = 0
            var gaps = 0
            var ok = true
            for (c in compact) {
                val found = t.indexOf(c, ti)
                if (found < 0) {
                    ok = false
                    break
                }
                gaps += found - ti
                ti = found + 1
            }
            if (ok) return maxOf(1, 250 - gaps * 4)
        }
        return -1
    }

    private fun searchKotlin(query: String, limit: Int): IntArray {
        if (corpusNorm.size != lastNames.size) corpusNorm = lastNames.map { normalize(it) }
        val q = normalize(query)
        val total = corpusNorm.size
        if (q.isEmpty()) {
            val n = if (limit > 0 && limit < total) limit else total
            return IntArray(n) { it }
        }
        val tokens = q.split(' ').filter { it.isNotEmpty() }
        val scored = ArrayList<Pair<Int, Int>>()
        for (i in 0 until total) {
            val s = score(q, tokens, corpusNorm[i])
            if (s >= 0) scored.add(Pair(s, i))
        }
        // sortedByDescending stabil -> seri tetap mengikuti urutan asli
        val sorted = scored.sortedByDescending { it.first }
        val n = if (limit > 0 && limit < sorted.size) limit else sorted.size
        return IntArray(n) { sorted[it].second }
    }
}
