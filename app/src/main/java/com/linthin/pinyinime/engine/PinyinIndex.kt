package com.linthin.pinyinime.engine

/**
 * Immutable in-memory pinyin index. Pure JVM — no Android dependencies — so
 * the lookup semantics can be unit-tested without constructing a Context.
 */
class PinyinIndex(entries: List<DictEntry>) {

    // Merge spelling aliases before building either index. A bundled fallback
    // must not duplicate or lower the frequency of an existing entry.
    private val normalizedEntries = buildMap<Pair<String, String>, DictEntry> {
        for (entry in entries) {
            val pinyin = PinyinNormalizer.normalizeLetters(entry.pinyin)
            if (pinyin.isEmpty() || entry.word.isEmpty()) continue
            val key = pinyin to entry.word
            val existing = get(key)
            if (existing == null || entry.frequency > existing.frequency) {
                put(key, entry.copy(pinyin = pinyin))
            }
        }
    }.values.toList()

    private val byPinyin: Map<String, List<DictEntry>> = normalizedEntries
        .groupBy { it.pinyin }
        .mapValues { (_, list) -> list.sortedByDescending { it.frequency } }

    /** Single-character entries per pinyin, for fallback candidates. */
    private val singlesByPinyin: Map<String, List<DictEntry>> = normalizedEntries
        .filter { it.word.codePointCount(0, it.word.length) == 1 }
        .groupBy { it.pinyin }
        .mapValues { (_, list) -> list.sortedByDescending { it.frequency } }

    /** Length of the longest pinyin key. */
    val maxPinyinLength: Int = byPinyin.keys.maxOfOrNull { it.length } ?: 0

    /** Entries grouped by their T9 digit sequence (e.g. "zhongguo" -> "94664486"). */
    private val byDigits: Map<String, List<DictEntry>> = normalizedEntries
        .groupBy { T9Map.toDigits(it.pinyin) }
        .mapValues { (_, list) -> list.sortedByDescending { it.frequency } }

    /** Length of the longest digit sequence. */
    val maxDigitLength: Int = byDigits.keys.maxOfOrNull { it.length } ?: 0

    fun exact(pinyin: String): List<DictEntry> = byPinyin[PinyinNormalizer.normalizeLetters(pinyin)].orEmpty()

    fun singles(pinyin: String): List<DictEntry> = singlesByPinyin[PinyinNormalizer.normalizeLetters(pinyin)].orEmpty()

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
        val normalized = PinyinNormalizer.normalizeLetters(pinyin)
        if (normalized.isEmpty() || limit <= 0) return emptyList()
        val byWord = LinkedHashMap<String, DictEntry>()
        for (e in exact(normalized)) {
            val existing = byWord[e.word]
            if (existing == null || e.frequency > existing.frequency) byWord[e.word] = e
        }
        for ((key, list) in byPinyin) {
            if (key == normalized) continue
            if (!key.startsWith(normalized)) continue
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
