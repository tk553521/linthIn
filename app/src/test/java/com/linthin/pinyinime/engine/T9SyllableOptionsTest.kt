package com.linthin.pinyinime.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T9 syllable-chain enumeration: every legal pinyin split of a digit
 * string (each digit key holds 3-4 letters — 96226 covers wo'cao,
 * wo'bao, yo'cao, yo'bao...). These power the "show all available
 * pinyin choices" chips on the T9 board.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class T9SyllableOptionsTest {

    private fun engine() = PinyinEngine(
        PinyinDictionary(RuntimeEnvironment.getApplication()),
        object : UserScoreLookup {
            override fun score(word: String, pinyin: String): Int = 0
        }
    )

    private fun options(digits: String) = engine().t9SyllableOptions(digits)

    @Test
    fun wocaoChainEnumeratesAllLegalSplits() {
        // 96 -> wo/yo, 226 -> cao/bao/ban/can. All eight two-syllable chains.
        val opts = options("96226")
        assertTrue("wo'cao must be listed", opts.contains("wo'cao"))
        assertTrue("wo'bao must be listed", opts.contains("wo'bao"))
        assertTrue("yo'cao must be listed", opts.contains("yo'cao"))
        assertTrue("yo'bao must be listed", opts.contains("yo'bao"))
        // the full two-syllable family (ban/can map to 226 as well)
        assertTrue(opts.containsAll(setOf("wo'ban", "wo'can", "yo'ban", "yo'can")))
    }

    @Test
    fun preferredChainSortsFirst() {
        // The DP-best chain (the one the composer would pick) leads.
        val opts = options("96226")
        assertEquals("wo'cao", opts.first())
    }

    @Test
    fun partialBuffersListIncompleteChains() {
        // 96 + 22 (mid-syllable): wo'ba / wo'ca / yo'ba / yo'ca (ba/ca are
        // legal 2-digit syllables; 'bo' is not finished and must be absent).
        val opts = options("9622")
        assertTrue(opts.contains("wo'ba"))
        assertTrue(opts.contains("wo'ca"))
        assertTrue(!opts.contains("wo'bo"))
    }

    @Test
    fun fallbackWordsUseDigitLengthsPerSyllable() {
        val e = engine()
        // wo'bao chain: first-syllable words (我) consume 2 digits (96),
        // later-syllable words (保/报) consume the FULL digit buffer (5)
        // — never 0 or a wrong mid-buffer offset.
        val fallback = e.t9ChainFallbackWords("wo'bao")
        val wo = fallback.firstOrNull { it.pinyin == "wo" }
        assertTrue("first syllable (我) must be present", wo != null)
        assertEquals(2, wo!!.matchedLength)
        val bao = fallback.firstOrNull { it.pinyin == "bao" }
        assertTrue("second syllable (包/宝/报) must be present", bao != null)
        assertEquals(5, bao!!.matchedLength)
    }

    @Test
    fun invalidDigitsReturnEmpty() {
        assertTrue(options("").isEmpty())
        assertTrue(options("11").isEmpty()) // no syllable maps to 11
        // 1 is not a letter key, but a chain like wo+ba with a stray 1
        assertTrue(options("96221").isEmpty())
    }

    @Test
    fun optionsAreDedupedAndBounded() {
        val many = options("9694")
        // 9694 -> wo'xi / wo'yi / wo'zi / yo'xi / ... (xi/yi/zi all legal)
        assertTrue(many.isNotEmpty())
        assertEquals(many.map { it.replace("'", "") }.toSet().size, many.size)
        assertTrue(many.size <= 16)
    }
}
