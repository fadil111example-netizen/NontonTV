package net.harimurti.tv.epg

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import net.harimurti.tv.App
import net.harimurti.tv.extra.HttpClient
import net.harimurti.tv.extra.Preferences
import net.harimurti.tv.model.Playlist
import net.harimurti.tv.nativelib.NativeEngine
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

/**
 * Panduan acara (EPG, XMLTV). Dimuat di latar belakang setelah playlist siap.
 * - Sumber: atribut url-tvg pada header M3U dan/atau URL EPG buatan sendiri di Pengaturan.
 * - Cocokkan channel lewat tvg-id; jika tidak ada, lewat nama channel.
 * - Memakai parser C++ (bertahap) jika tersedia, jika tidak memakai parser Kotlin.
 * - Tidak diunduh saat memakai jaringan berbayar/seluler (metered).
 */
object EpgManager {
    private const val TAG = "EPG"
    private const val MAX_BYTES = 200L * 1024L * 1024L

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Runnable>()

    @Volatile private var generation = 0
    @Volatile private var usingNative = false
    @Volatile private var fallback: EpgFallbackStore? = null

    @Volatile var ready = false
        private set

    fun addListener(listener: Runnable) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: Runnable) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        mainHandler.post { for (l in listeners) l.run() }
    }

    private fun cleanName(name: String?): String {
        val n = name ?: return ""
        val idx = n.lastIndexOf(" #")
        if (idx > 0 && idx + 2 < n.length && n.substring(idx + 2).all { it in '0'..'9' }) {
            return n.substring(0, idx)
        }
        return n
    }

    private fun isMetered(): Boolean {
        return try {
            val cm = App.context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.isActiveNetworkMetered
        } catch (e: Exception) {
            false
        }
    }

    /** Muat (ulang) EPG untuk playlist ini. Aman dipanggil berkali-kali. */
    fun load(playlist: Playlist) {
        val preferences = Preferences()
        val myGeneration = ++generation
        ready = false

        if (!preferences.epgEnabled) {
            notifyListeners()
            return
        }

        val urls = LinkedHashSet<String>()
        for (u in playlist.epgUrls) {
            val t = u.trim()
            if (t.startsWith("http://", true) || t.startsWith("https://", true)) urls.add(t)
        }
        val custom = preferences.epgUrl.trim()
        if (custom.startsWith("http://", true) || custom.startsWith("https://", true)) urls.add(custom)
        if (urls.isEmpty() || isMetered()) {
            notifyListeners()
            return
        }

        // kumpulkan tvg-id dan nama channel
        val ids = HashSet<String>()
        val names = HashSet<String>()
        for (category in playlist.categories) {
            val channels = category.channels ?: continue
            for (ch in channels) {
                val id = ch.tvgId
                if (!id.isNullOrBlank()) ids.add(id)
                val n = cleanName(ch.name)
                if (n.isNotBlank()) names.add(n)
            }
        }
        val idList = ArrayList(ids)
        val nameList = ArrayList(names)

        executor.execute { run(myGeneration, ArrayList(urls), idList, nameList) }
    }

    private fun run(myGeneration: Int, urls: List<String>, ids: List<String>, names: List<String>) {
        if (myGeneration != generation) return
        val now = System.currentTimeMillis() / 1000L
        val native = NativeEngine.epgBegin(ids, names, now)
        val store = if (native) null else EpgFallbackStore(ids, names, now)
        var total = 0

        try {
            for (url in urls) {
                if (myGeneration != generation) return
                try {
                    download(url) { stream ->
                        if (native) {
                            val buffer = ByteArray(64 * 1024)
                            var read: Int
                            while (true) {
                                if (myGeneration != generation) return@download
                                read = stream.read(buffer)
                                if (read < 0) break
                                NativeEngine.epgFeed(buffer, read)
                            }
                        } else {
                            store?.parse(stream) { myGeneration != generation }
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Gagal memuat EPG: $url", e)
                }
            }
            if (myGeneration != generation) return

            total = if (native) NativeEngine.epgEnd() else (store?.count ?: 0)
            usingNative = native
            fallback = store
        } catch (e: Throwable) {
            Log.e(TAG, "EPG error", e)
            total = 0
        }

        if (myGeneration != generation) return
        ready = total > 0
        Log.i(TAG, "EPG siap: $total acara (native=$native)")
        notifyListeners()
    }

    private fun download(url: String, consume: (InputStream) -> Unit) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "NontonTV-EPG")
            .build()
        HttpClient(false).create(request).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("HTTP ${response.code()}")
            val body = response.body() ?: throw java.io.IOException("Body kosong")
            val buffered = BufferedInputStream(body.byteStream(), 64 * 1024)
            buffered.mark(4)
            val b0 = buffered.read()
            val b1 = buffered.read()
            buffered.reset()
            val raw: InputStream =
                if (b0 == 0x1f && b1 == 0x8b) GZIPInputStream(buffered, 64 * 1024) else buffered
            consume(LimitedInputStream(raw, MAX_BYTES))
        }
    }

    /** Acara sekarang/berikutnya untuk channel, atau null jika tidak ada data. */
    fun query(tvgId: String?, channelName: String?): EpgInfo? {
        if (!ready) return null
        val now = System.currentTimeMillis() / 1000L
        val id = tvgId ?: ""
        val name = cleanName(channelName)
        val r = if (usingNative) NativeEngine.epgQuery(id, name, now) else fallback?.query(id, name, now)
        if (r == null || r.size < 6) return null
        val info = EpgInfo(
            r[0], r[1].toLongOrNull() ?: 0L, r[2].toLongOrNull() ?: 0L,
            r[3], r[4].toLongOrNull() ?: 0L, r[5].toLongOrNull() ?: 0L
        )
        return if (info.hasNow || info.hasNext) info else null
    }

    /** Jadwal channel: yang sedang tayang lalu berikutnya (maks [limit]). */
    fun schedule(tvgId: String?, channelName: String?, limit: Int = 15): List<EpgItem> {
        if (!ready) return emptyList()
        val now = System.currentTimeMillis() / 1000L
        val id = tvgId ?: ""
        val name = cleanName(channelName)
        val r = if (usingNative) NativeEngine.epgSchedule(id, name, now, limit)
        else fallback?.schedule(id, name, now, limit)
        if (r == null) return emptyList()
        val list = ArrayList<EpgItem>(r.size / 4)
        var i = 0
        while (i + 3 < r.size) {
            list.add(EpgItem(r[i], r[i + 1].toLongOrNull() ?: 0L, r[i + 2].toLongOrNull() ?: 0L, r[i + 3] == "1"))
            i += 4
        }
        return list
    }

    /** Cari acara (yang sedang tayang atau dimulai dalam 12 jam ke depan) berdasarkan judul. */
    fun search(query: String, limit: Int = 200): List<EpgHit> {
        if (!ready || query.isBlank()) return emptyList()
        val now = System.currentTimeMillis() / 1000L
        val horizon = 12L * 3600L
        val r = if (usingNative) NativeEngine.epgSearch(query, now, horizon, limit)
        else fallback?.search(query, now, horizon, limit)
        if (r == null) return emptyList()
        val hits = ArrayList<EpgHit>(r.size / 5)
        var i = 0
        while (i + 4 < r.size) {
            hits.add(
                EpgHit(
                    r[i], r[i + 1], r[i + 2].toLongOrNull() ?: 0L,
                    r[i + 3].toLongOrNull() ?: 0L, r[i + 4] == "1"
                )
            )
            i += 5
        }
        return hits
    }

    /** Pembatas ukuran supaya file EPG yang sangat besar tidak menghabiskan memori/waktu. */
    private class LimitedInputStream(private val inner: InputStream, private val limit: Long) : InputStream() {
        private var count = 0L

        override fun read(): Int {
            if (count >= limit) return -1
            val v = inner.read()
            if (v >= 0) count++
            return v
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (count >= limit) return -1
            val max = minOf(len.toLong(), limit - count).toInt()
            val n = inner.read(b, off, max)
            if (n > 0) count += n
            return n
        }

        override fun close() {
            inner.close()
        }
    }
}
