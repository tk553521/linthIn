package com.linthin.pinyinime.engine

/**
 * Read-only user-frequency score source used by [PinyinEngine].
 * Implemented by the learning user dictionary and by fakes in tests.
 */
interface UserScoreLookup {
    fun score(word: String, pinyin: String = ""): Int
}
