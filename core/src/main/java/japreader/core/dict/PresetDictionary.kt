package japreader.core.dict

/**
 * Builds a deflate preset dictionary from sample glossaries: their most frequent
 * fragments, up to 8 KB. Each glossary is tiny (a few hundred bytes) but repeats
 * the same structured-content boilerplate, so compressing against a preset halves
 * the stored size (JMdict: 71 MB → 34 MB).
 */
object PresetDictionary {
    private const val MAX_BYTES = 8 * 1024 // 8 KB: most of the gain of 32 KB at a third of the import time
    private val LENGTHS = intArrayOf(24, 40, 64)
    private const val STRIDE = 8

    fun build(samples: List<String>): ByteArray {
        val counts = HashMap<String, Int>()
        for (s in samples.take(5000)) {
            for (n in LENGTHS) {
                var i = 0
                while (i + n <= s.length) {
                    val frag = s.substring(i, i + n)
                    counts[frag] = (counts[frag] ?: 0) + 1
                    i += STRIDE
                }
            }
        }
        val chosen = mutableListOf<String>()
        val joined = StringBuilder()
        var size = 0
        for ((frag, count) in counts.entries.sortedByDescending { it.value }) {
            if (count < 2 || size >= MAX_BYTES) break
            if (joined.contains(frag)) continue
            chosen += frag
            joined.append(frag)
            size += frag.encodeToByteArray().size
        }
        // Most frequent last: deflate refers to the end of the preset most cheaply.
        val bytes = chosen.asReversed().joinToString("").encodeToByteArray()
        return if (bytes.size <= MAX_BYTES) bytes else bytes.copyOfRange(bytes.size - MAX_BYTES, bytes.size)
    }
}
