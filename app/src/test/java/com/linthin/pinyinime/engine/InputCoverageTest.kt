package com.linthin.pinyinime.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Verify selectable candidates, not just presence in the source dictionary. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class InputCoverageTest {
    @Test
    fun everyBundledSingleCharacterCanBeReachedInBothLayouts() {
        val dictionary = PinyinDictionary(RuntimeEnvironment.getApplication())
        assertTrue(dictionary.loaded)
        val engine = PinyinEngine(dictionary, object : UserScoreLookup {
            override fun score(word: String, pinyin: String) = 0
        })
        val syllables = PinyinSyllables.ALL.map(PinyinNormalizer::normalizeLetters).distinct()
        for (pinyin in syllables) {
            val expected = dictionary.singles(pinyin).map { it.word }.toSet()
            if (expected.isEmpty()) continue

            // The service raises the limit as either candidate list is scrolled.
            val fullPinyin = engine.search(pinyin, Int.MAX_VALUE)
            val fullWords = fullPinyin.filter {
                it.pinyin == pinyin && it.matchedLength == pinyin.length
            }.map { it.word }.toSet()
            assertEquals("Unreachable full-pinyin characters for $pinyin", emptySet<String>(), expected - fullWords)

            // Choosing a nine-key syllable must query that spelling directly,
            // even when thousands of other spellings share its digit prefix.
            val digits = T9Map.toDigits(pinyin)
            val lockedT9 = engine.searchT9Chain(digits, pinyin, Int.MAX_VALUE)
            val t9Words = lockedT9.filter {
                it.pinyin == pinyin && it.matchedLength == digits.length
            }.map { it.word }.toSet()
            assertEquals("Unreachable T9 characters for $pinyin", emptySet<String>(), expected - t9Words)
        }
    }
}
