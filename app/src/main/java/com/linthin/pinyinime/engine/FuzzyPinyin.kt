package com.linthin.pinyinime.engine

/**
 * Common fuzzy pinyin expansions used by Chinese IMEs.
 */
object FuzzyPinyin {

    private val INITIAL_PAIRS = listOf(
        "zh" to "z", "z" to "zh",
        "ch" to "c", "c" to "ch",
        "sh" to "s", "s" to "sh",
        "n" to "l", "l" to "n",
        "f" to "h", "h" to "f",
        "r" to "l"
    )

    private val FINAL_PAIRS = listOf(
        "an" to "ang", "ang" to "an",
        "en" to "eng", "eng" to "en",
        "in" to "ing", "ing" to "in",
        "ian" to "iang", "iang" to "ian",
        "uan" to "uang", "uang" to "uan"
    )

    fun expand(syllable: String): Set<String> {
        val result = linkedSetOf(syllable)
        for ((from, to) in INITIAL_PAIRS) {
            if (!syllable.startsWith(from)) continue
            // Don't re-map zh/ch/sh syllables through single z/c/s (would produce invalid
            // double-replacement forms like "zh" -> "zhzh").
            if (from.length == 1 &&
                (syllable.startsWith("zh") || syllable.startsWith("ch") || syllable.startsWith("sh"))
            ) {
                continue
            }
            result += to + syllable.removePrefix(from)
        }
        for ((from, to) in FINAL_PAIRS) {
            if (syllable.endsWith(from)) {
                result += syllable.removeSuffix(from) + to
            }
        }
        return result.filter { PinyinSyllables.isValid(it) || it == syllable }.toSet()
    }
}
