package com.linthin.pinyinime.engine

/**
 * Read-only dictionary access used by [PinyinEngine].
 * Implemented by the real offline dictionary and by in-memory fakes in tests.
 */
interface DictionaryLookup {
    fun exact(pinyin: String): List<DictEntry>

    fun prefix(pinyin: String, limit: Int): List<DictEntry>

    fun singles(pinyin: String): List<DictEntry>

    /** Length of the longest pinyin key in the dictionary. */
    val maxPinyinLength: Int
}
