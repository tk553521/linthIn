package com.linthin.pinyinime.engine

/**
 * Immutable in-memory pinyin index. Pure JVM — no Android dependencies — so
 * the lookup semantics can be unit-tested without constructing a Context.
 */
class PinyinIndex(entries: List<DictEntry>) {

    private val byPinyin: Map<String, List<DictEntry>> = entries
        .groupBy { it.pinyin }
        .mapValues { (_, list) -> list.sortedByDescending { it.frequency } }

    /** Single-character entries per pinyin, for fallback candidates. */
    private val singlesByPinyin: Map<String, List<DictEntry>> = entries
        .filter { it.word.length == 1 }
        .groupBy { it.pinyin }
        .mapValues { (_, list) -> list.sortedByDescending { it.frequency } }

    /** Length of the longest pinyin key. */
    val maxPinyinLength: Int = byPinyin.keys.maxOfOrNull { it.length } ?: 0

    /** Entries grouped by their T9 digit sequence (e.g. "zhongguo" -> "94664486"). */
    private val byDigits: Map<String, List<DictEntry>> = entries
        .groupBy { T9Map.toDigits(it.pinyin) }
        .mapValues { (_, list) -> list.sortedByDescending { it.frequency } }

    /** Length of the longest digit sequence. */
    val maxDigitLength: Int = byDigits.keys.maxOfOrNull { it.length } ?: 0

    fun exact(pinyin: String): List<DictEntry> = byPinyin[pinyin].orEmpty()

    fun singles(pinyin: String): List<DictEntry> = singlesByPinyin[pinyin].orEmpty()

    fun exactDigits(digits: String): List<DictEntry> = byDigits[digits].orEmpty()

    /**
     * Global top-K T9 prefix lookup over digit sequences: same semantics as
     * [prefix] (full scan, dedup by word keeping the highest frequency,
     * stable tie-breakers), but keyed on keypad digit strings.
     */
    fun prefixDigits(digits: String, limit: Int): List<DictEntry> {
        if (digits.isEmpty() || limit <= 0) return emptyList()
        val byWord = LinkedHashMap<String, DictEntry>()
        for (e in exactDigits(digits)) {
            val existing = byWord[e.word]
            if (existing == null || e.frequency > existing.frequency) byWord[e.word] = e
        }
        for ((key, list) in byDigits) {
            if (key == digits) continue
            if (!key.startsWith(digits)) continue
            for (e in list) {
                val existing = byWord[e.word]
                if (existing == null || e.frequency > existing.frequency) byWord[e.word] = e
            }
        }
        return byWord.values
            .sortedWith(
                compareByDescending<DictEntry> { it.frequency }
                    .thenBy { it.pinyin }
                    .thenBy { it.word }
            )
            .take(limit)
    }

    /**
     * Global top-K pinyin-prefix lookup: scans every key that starts with
     * [pinyin], keeps the highest-frequency entry per word, then returns the
     * top [limit] ordered by frequency desc, pinyin asc, word asc. The result
     * is independent of the input order and of map iteration order.
     */
    fun prefix(pinyin: String, limit: Int): List<DictEntry> {
        if (pinyin.isEmpty() || limit <= 0) return emptyList()
        val byWord = LinkedHashMap<String, DictEntry>()
        for (e in exact(pinyin)) {
            val existing = byWord[e.word]
            if (existing == null || e.frequency > existing.frequency) byWord[e.word] = e
        }
        for ((key, list) in byPinyin) {
            if (key == pinyin) continue
            if (!key.startsWith(pinyin)) continue
            for (e in list) {
                val existing = byWord[e.word]
                if (existing == null || e.frequency > existing.frequency) byWord[e.word] = e
            }
        }
        return byWord.values
            .sortedWith(
                compareByDescending<DictEntry> { it.frequency }
                    .thenBy { it.pinyin }
                    .thenBy { it.word }
            )
            .take(limit)
    }
}
