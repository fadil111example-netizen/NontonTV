package net.harimurti.tv.epg

import android.util.Xml
import net.harimurti.tv.nativelib.NativeEngine
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream

/**
 * Parser XMLTV versi Kotlin (XmlPullParser, streaming). Dipakai otomatis bila mesin native C++
 * tidak tersedia. Aturannya disamakan dengan epg_core.h.
 */
class EpgFallbackStore(ids: Collection<String>, names: Collection<String>, private val nowSec: Long) {
    private class Prog(val start: Long, val stop: Long, val title: String)

    private val wantedIds = HashSet<String>()
    private val wantedNames = HashSet<String>()
    private val nameToId = HashMap<String, String>()
    private val programmes = HashMap<String, ArrayList<Prog>>()
    var count = 0
        private set

    init {
        for (id in ids) if (id.isNotEmpty()) wantedIds.add(id)
        for (n in names) {
            val norm = NativeEngine.normalizeName(n)
            if (norm.isNotEmpty()) wantedNames.add(norm)
        }
    }

    fun parse(input: InputStream, isCancelled: () -> Boolean) {
        val parser = Xml.newPullParser()
        parser.setInput(input, null)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (isCancelled()) return
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "channel" -> readChannel(parser)
                    "programme" -> readProgramme(parser)
                }
            }
            event = parser.next()
        }
        for (list in programmes.values) list.sortBy { it.start }
    }

    private fun readChannel(parser: XmlPullParser) {
        val id = parser.getAttributeValue(null, "id") ?: ""
        var event = parser.next()
        while (event != XmlPullParser.END_DOCUMENT &&
            !(event == XmlPullParser.END_TAG && parser.name == "channel")
        ) {
            if (event == XmlPullParser.START_TAG && parser.name == "display-name") {
                val norm = NativeEngine.normalizeName(parser.nextText() ?: "")
                if (id.isNotEmpty() && norm.isNotEmpty() && wantedNames.contains(norm)) {
                    wantedIds.add(id)
                    if (!nameToId.containsKey(norm)) nameToId[norm] = id
                }
            }
            event = parser.next()
        }
    }

    private fun readProgramme(parser: XmlPullParser) {
        val channel = parser.getAttributeValue(null, "channel") ?: ""
        val startText = parser.getAttributeValue(null, "start") ?: ""
        val stopText = parser.getAttributeValue(null, "stop") ?: ""
        var title = ""
        var event = parser.next()
        while (event != XmlPullParser.END_DOCUMENT &&
            !(event == XmlPullParser.END_TAG && parser.name == "programme")
        ) {
            if (event == XmlPullParser.START_TAG && parser.name == "title" && title.isEmpty()) {
                title = (parser.nextText() ?: "").trim()
            }
            event = parser.next()
        }

        if (!wantedIds.contains(channel) || title.isEmpty()) return
        val start = parseTime(startText) ?: return
        val stop = parseTime(stopText) ?: return
        if (stop <= start) return
        if (stop <= nowSec - 1800 || start >= nowSec + 2 * 86400) return
        programmes.getOrPut(channel) { ArrayList() }.add(Prog(start, stop, title))
        count++
    }

    /** [judulSekarang, mulai, selesai, judulBerikut, mulai, selesai] atau null. */
    fun query(id: String, name: String, now: Long): Array<String>? {
        var list: ArrayList<Prog>? = if (id.isNotEmpty()) programmes[id] else null
        if (list == null && name.isNotEmpty()) {
            val mapped = nameToId[NativeEngine.normalizeName(name)]
            if (mapped != null) list = programmes[mapped]
        }
        if (list == null) return null

        for (i in list.indices) {
            val p = list[i]
            if (p.start <= now && now < p.stop) {
                var next: Prog? = null
                for (k in i + 1 until list.size) {
                    if (list[k].start >= p.stop) {
                        next = list[k]
                        break
                    }
                }
                return arrayOf(
                    p.title, p.start.toString(), p.stop.toString(),
                    next?.title ?: "", next?.start?.toString() ?: "", next?.stop?.toString() ?: ""
                )
            }
            if (p.start > now) {
                return arrayOf("", "", "", p.title, p.start.toString(), p.stop.toString())
            }
        }
        return null
    }

    /** Jadwal satu channel: acara yang sedang tayang dan berikutnya (4 string per acara). */
    fun schedule(id: String, name: String, now: Long, limit: Int): Array<String> {
        var list: ArrayList<Prog>? = if (id.isNotEmpty()) programmes[id] else null
        if (list == null && name.isNotEmpty()) {
            val mapped = nameToId[NativeEngine.normalizeName(name)]
            if (mapped != null) list = programmes[mapped]
        }
        if (list == null) return emptyArray()
        val out = ArrayList<String>()
        var count = 0
        for (p in list) {
            if (p.stop <= now) continue
            out.add(p.title)
            out.add(p.start.toString())
            out.add(p.stop.toString())
            out.add(if (p.start <= now) "1" else "0")
            count++
            if (limit > 0 && count >= limit) break
        }
        return out.toTypedArray()
    }

    /** Cari acara berdasarkan judul (semua kata harus ada). 5 string per hasil, sama dengan mesin C++. */
    fun search(query: String, now: Long, horizonSec: Long, limit: Int): Array<String> {
        val q = NativeEngine.normalizeName(query)
        val tokens = q.split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyArray()

        class Hit(val id: String, val p: Prog, val airing: Boolean)
        val hits = ArrayList<Hit>()
        for ((id, list) in programmes) {
            for (p in list) {
                if (p.stop <= now || p.start >= now + horizonSec) continue
                val title = NativeEngine.normalizeName(p.title)
                if (tokens.all { title.contains(it) }) hits.add(Hit(id, p, p.start <= now))
            }
        }
        hits.sortWith { a, b ->
            when {
                a.airing != b.airing -> if (a.airing) -1 else 1
                a.p.start != b.p.start -> a.p.start.compareTo(b.p.start)
                a.p.title != b.p.title -> a.p.title.compareTo(b.p.title)
                else -> a.id.compareTo(b.id)
            }
        }
        val n = if (limit > 0 && limit < hits.size) limit else hits.size
        val out = ArrayList<String>(n * 5)
        for (i in 0 until n) {
            val h = hits[i]
            out.add(h.id)
            out.add(h.p.title)
            out.add(h.p.start.toString())
            out.add(h.p.stop.toString())
            out.add(if (h.airing) "1" else "0")
        }
        return out.toTypedArray()
    }

    companion object {
        private fun daysFromCivil(yearIn: Long, m: Int, d: Int): Long {
            val y = if (m <= 2) yearIn - 1 else yearIn
            val era = (if (y >= 0) y else y - 399) / 400
            val yoe = y - era * 400
            val mp = if (m > 2) m - 3 else m + 9
            val doy = (153 * mp + 2) / 5 + d - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * 146097 + doe - 719468
        }

        /** Format XMLTV: "YYYYMMDDHHMMSS [+-HHMM]" (detik dan zona waktu boleh tidak ada). */
        fun parseTime(text: String): Long? {
            var i = 0
            while (i < text.length && text[i] == ' ') i++
            val digits = StringBuilder()
            while (i < text.length && text[i] in '0'..'9') digits.append(text[i++])
            val n = digits.length
            if (n != 8 && n != 10 && n != 12 && n != 14) return null
            fun num(pos: Int, len: Int): Int = digits.substring(pos, pos + len).toInt()
            val year = num(0, 4)
            val month = num(4, 2)
            val day = num(6, 2)
            val hour = if (n >= 10) num(8, 2) else 0
            val minute = if (n >= 12) num(10, 2) else 0
            val second = if (n >= 14) num(12, 2) else 0
            if (month < 1 || month > 12 || day < 1 || day > 31 || hour > 23 || minute > 59 || second > 60) {
                return null
            }

            var offset = 0L
            while (i < text.length && text[i] == ' ') i++
            if (i < text.length && (text[i] == '+' || text[i] == '-')) {
                val sign = if (text[i] == '-') -1 else 1
                i++
                val tz = StringBuilder()
                while (i < text.length && text[i] in '0'..'9' && tz.length < 4) tz.append(text[i++])
                if (tz.length == 4) {
                    val hh = tz.substring(0, 2).toInt()
                    val mm = tz.substring(2, 4).toInt()
                    offset = (sign * (hh * 3600 + mm * 60)).toLong()
                }
            }
            return daysFromCivil(year.toLong(), month, day) * 86400 +
                    hour * 3600L + minute * 60L + second - offset
        }
    }
}
