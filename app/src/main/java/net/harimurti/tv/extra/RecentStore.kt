package net.harimurti.tv.extra

import net.harimurti.tv.model.Channel

/** Riwayat channel yang baru ditonton (terbaru di depan), disimpan berdasarkan alamat stream. */
object RecentStore {
    private const val MAX = 8

    class Entry(val url: String, val name: String)

    fun list(): List<Entry> {
        val raw = Preferences().recents
        if (raw.isEmpty()) return emptyList()
        val out = ArrayList<Entry>()
        for (line in raw.split('\n')) {
            val parts = line.split('\t')
            if (parts.size >= 2 && parts[0].isNotEmpty()) out.add(Entry(parts[0], parts[1]))
        }
        return out
    }

    fun push(channel: Channel) {
        val url = channel.streamUrl?.trim() ?: return
        if (url.isEmpty()) return
        val name = (channel.name ?: "").replace('\t', ' ').replace('\n', ' ')
        val entries = ArrayList(list())
        entries.removeAll { it.url == url }
        entries.add(0, Entry(url.replace('\t', ' ').replace('\n', ' '), name))
        while (entries.size > MAX) entries.removeAt(entries.size - 1)
        Preferences().recents = entries.joinToString("\n") { it.url + "\t" + it.name }
    }
}
