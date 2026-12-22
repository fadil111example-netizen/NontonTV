package net.harimurti.tv.extra

/** Mengingat pola header yang berhasil untuk tiap server ("host:port" -> indeks HeaderPolicy.ALL). */
object PolicyStore {
    private const val MAX = 200

    private fun load(): LinkedHashMap<String, Int> {
        val map = LinkedHashMap<String, Int>()
        val raw = Preferences().headerPolicies
        if (raw.isEmpty()) return map
        for (line in raw.split('\n')) {
            val eq = line.lastIndexOf('=')
            if (eq <= 0) continue
            val idx = line.substring(eq + 1).toIntOrNull() ?: continue
            map[line.substring(0, eq)] = idx
        }
        return map
    }

    fun get(key: String?): Int {
        if (key == null) return 0
        val idx = load()[key] ?: return 0
        return idx.coerceIn(0, HeaderPolicy.ALL.size - 1)
    }

    fun save(key: String?, index: Int) {
        if (key == null || index < 0) return
        val map = load()
        map.remove(key)
        map[key] = index
        while (map.size > MAX) map.remove(map.keys.first())
        Preferences().headerPolicies = map.entries.joinToString("\n") { it.key + "=" + it.value }
    }
}
