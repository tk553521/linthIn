package com.linthin.pinyinime.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bounded T9 syllable-chain enumeration. Short inputs preserve their legal
 * alternatives; long ambiguous buffers must not enumerate exponential paths.
 */
class T9SyllableOptionsTest {

    private fun engine() = PinyinEngine(
        object : DictionaryLookup {
            private val index = PinyinIndex(listOf(
                DictEntry("wo", "我", 25000), DictEntry("wo", "握", 2000),
                DictEntry("bao", "包", 5000), DictEntry("bao", "报", 5500),
                DictEntry("cao", "草", 4000), DictEntry("wocao", "卧槽", 30000)
            ))
            override fun exact(pinyin: String) = index.exact(pinyin)
            override fun singles(pinyin: String) = index.singles(pinyin)
            override fun prefix(pinyin: String, limit: Int) = index.prefix(pinyin, limit)
            override val maxPinyinLength get() = index.maxPinyinLength
        },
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
    fun fallbackWordsConsumeOnlyTheFirstSyllable() {
        val e = engine()
        // wo'bao: committing 我 must preserve 226; 报 cannot skip 我.
        val fallback = e.t9ChainFallbackWords("wo'bao")
        val wo = fallback.firstOrNull { it.pinyin == "wo" }
        assertTrue("first syllable (我) must be present", wo != null)
        assertEquals(2, wo!!.matchedLength)
        assertTrue(fallback.none { it.pinyin == "bao" })
        assertTrue(fallback.all { it.matchedLength == 2 })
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

    @Test(timeout = 3000)
    fun maximumLengthAmbiguousBufferHasBoundedWork() {
        val input = "2".repeat(64)
        val results = options(input)
        assertEquals(24, results.size)
        assertTrue(results.all { T9Map.toDigits(it.replace("'", "")) == input })
    }

    @Test
    fun umlautAliasesDoNotUseTwoSyllableOptionSlots() {
        val results = options("583")
        assertTrue(results.contains("lve"))
        assertTrue(results.none { it.contains("lue") })
        assertEquals(results.distinct().size, results.size)
    }
}
