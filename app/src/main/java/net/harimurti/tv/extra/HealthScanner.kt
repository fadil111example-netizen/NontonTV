package net.harimurti.tv.extra

import android.os.Handler
import android.os.Looper
import net.harimurti.tv.model.Channel
import net.harimurti.tv.model.Playlist
import net.harimurti.tv.nativelib.NativeEngine
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * Pemeriksa kesehatan server channel. Mengukur apakah server tiap channel bisa dijangkau (TCP) dan
 * seberapa cepat, memakai mesin C++ multi-thread. Server yang sama hanya diperiksa sekali.
 * Hasil: waktu sambung (ms) >= 0, atau kode negatif (-1 timeout, -2 DNS gagal, -3 ditolak/tak terjangkau).
 */
object HealthScanner {
    private const val CHUNK = 48
    private const val TIMEOUT_MS = 3000
    private const val WORKERS = 16

    private val results = ConcurrentHashMap<String, Int>()
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Runnable>()

    @Volatile var scanning = false
        private set
    @Volatile private var cancelRequested = false

    val hasData: Boolean get() = results.isNotEmpty()

    fun addListener(listener: Runnable) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: Runnable) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        mainHandler.post { for (l in listeners) l.run() }
    }

    /** "host:port" untuk protokol yang bisa diperiksa (http/https/rtmp/rtsp), selain itu null. */
    fun hostKey(url: String?): String? {
        if (url == null) return null
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return null
        val defaultPort = when (url.substring(0, schemeEnd).lowercase()) {
            "http" -> 80
            "https" -> 443
            "rtmp" -> 1935
            "rtsp" -> 554
            else -> return null
        }
        var authorityEnd = url.length
        for (i in schemeEnd + 3 until url.length) {
            val c = url[i]
            if (c == '/' || c == '?' || c == '#' || c == '|') {
                authorityEnd = i
                break
            }
        }
        var authority = url.substring(schemeEnd + 3, authorityEnd)
        val at = authority.lastIndexOf('@')
        if (at >= 0) authority = authority.substring(at + 1)
        if (authority.isEmpty()) return null

        val host: String
        var port = defaultPort
        if (authority.startsWith("[")) {
            val close = authority.indexOf(']')
            if (close < 0) return null
            host = authority.substring(1, close)
            if (close + 1 < authority.length && authority[close + 1] == ':') {
                port = authority.substring(close + 2).toIntOrNull() ?: return null
            }
        } else {
            val colon = authority.lastIndexOf(':')
            if (colon >= 0) {
                host = authority.substring(0, colon)
                port = authority.substring(colon + 1).toIntOrNull() ?: return null
            } else {
                host = authority
            }
        }
        if (host.isEmpty() || port !in 1..65535) return null
        return host.lowercase() + ":" + port
    }

    /** null = belum diperiksa / tidak bisa diperiksa. */
    fun statusOf(channel: Channel): Int? {
        if (results.isEmpty()) return null
        val key = hostKey(channel.streamUrl) ?: return null
        return results[key]
    }

    fun cancel() {
        cancelRequested = true
    }

    /**
     * Periksa semua server pada playlist. Callback dijalankan di thread utama.
     * onProgress(0..100) dipanggil tiap beberapa server; onDone(aktif, mati) di akhir.
     */
    fun scan(playlist: Playlist, onProgress: (Int) -> Unit, onDone: (Int, Int) -> Unit) {
        if (scanning) return
        scanning = true
        cancelRequested = false

        val keys = LinkedHashSet<String>()
        for (category in playlist.categories) {
            val channels = category.channels ?: continue
            for (ch in channels) hostKey(ch.streamUrl)?.let { keys.add(it) }
        }
        val list = ArrayList(keys)

        executor.execute {
            var done = 0
            try {
                var from = 0
                while (from < list.size && !cancelRequested) {
                    val to = minOf(from + CHUNK, list.size)
                    val part = list.subList(from, to)
                    val hosts = ArrayList<String>(part.size)
                    val ports = IntArray(part.size)
                    for (i in part.indices) {
                        val key = part[i]
                        val colon = key.lastIndexOf(':')
                        hosts.add(key.substring(0, colon))
                        ports[i] = key.substring(colon + 1).toIntOrNull() ?: 0
                    }
                    val res = NativeEngine.probeMany(hosts, ports, TIMEOUT_MS, WORKERS)
                    for (i in part.indices) results[part[i]] = if (i < res.size) res[i] else -4
                    done = to
                    val percent = if (list.isEmpty()) 100 else done * 100 / list.size
                    mainHandler.post { onProgress(percent) }
                    notifyListeners()
                    from = to
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            var alive = 0
            var dead = 0
            for (key in list) {
                val v = results[key] ?: continue
                if (v >= 0) alive++ else dead++
            }
            scanning = false
            mainHandler.post { onDone(alive, dead) }
            notifyListeners()
        }
    }
}
