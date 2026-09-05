package com.linthin.pinyinime.engine

/**
 * Reverse T9 index: digit substring -> every legal pinyin syllable that
 * maps to it (e.g. "96" -> [wo, yo]; "226" -> [bao, cao]).
 *
 * Built once per process from [PinyinSyllables.ALL]; the set is small
 * (a few hundred), so a lazy LinearScan is far cheaper than any custom
 * index. Thread-safe: the map is immutable after construction.
 */
object T9SyllableIndex {

    /** Longest number of keypad digits any legal syllable needs (4: zhuang? no — zhuang=948264, 6 digits!). */
    const val MAX_SYLLABLE_DIGITS = 6

    private val BY_DIGITS: Map<String, List<String>> by lazy {
        PinyinSyllables.ALL
            .map { T9Map.toDigits(it) to it }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, v) -> v.sorted() }
    }

    /** All legal syllables whose keypad digit sequence equals [digits]. */
    fun syllablesFor(digits: String): List<String> =
        BY_DIGITS[digits] ?: emptyList()
}
