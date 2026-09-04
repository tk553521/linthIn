package com.linthin.pinyinime.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinyinIndexTest {

    private val baseEntries = listOf(
        DictEntry("bu", "不", 20000),
        DictEntry("ba", "把", 8000),
        DictEntry("ba", "吧", 7000),
        DictEntry("bao", "包", 6000),
        DictEntry("bai", "白", 5000),
        DictEntry("ba", "爸", 4500),
        DictEntry("bi", "比", 7000)
    )

    @Test
    fun prefixIsGlobalTopK() {
        val index = PinyinIndex(baseEntries)
        val results = index.prefix("b", 40)

        assertTrue("bu/不 must be present", results.any { it.word == "不" && it.pinyin == "bu" })
        // Highest-frequency entries first
        assertEquals("不", results.first().word)
        assertEquals(20000, results.first().frequency)
    }

    @Test
    fun prefixResultIndependentOfInsertionOrder() {
        val shuffled = listOf(
            DictEntry("bi", "比", 7000),
            DictEntry("bai", "白", 5000),
            DictEntry("bu", "不", 20000),
            DictEntry("ba", "吧", 7000),
            DictEntry("bao", "包", 6000),
            DictEntry("ba", "把", 8000),
            DictEntry("ba", "爸", 4500)
        )
        val a = PinyinIndex(baseEntries).prefix("b", 40)
        val b = PinyinIndex(shuffled).prefix("b", 40)
        assertEquals(a, b)
    }

    @Test
    fun keepsHighestFrequencyEntryPerWord() {
        // Same word "巴" under two pinyin keys with different frequencies.
        val index = PinyinIndex(
            listOf(
                DictEntry("ba", "巴", 1000),
                DictEntry("b", "巴", 9000) // won't be found by prefix "ba", but included for dedup check
            ) + baseEntries
        )
        val results = index.prefix("ba", 40)
        // 巴 only appears once; via "ba" its freq is 1000.
        val baCount = results.count { it.word == "巴" }
        assertEquals(1, baCount)
        val baEntry = results.first { it.word == "巴" }
        assertEquals(1000, baEntry.frequency)
    }

    @Test
    fun emptyInputOrNonPositiveLimitReturnsEmpty() {
        val index = PinyinIndex(baseEntries)
        assertTrue(index.prefix("", 10).isEmpty())
        assertTrue(index.prefix("b", 0).isEmpty())
        assertTrue(index.prefix("b", -1).isEmpty())
    }

    @Test
    fun limitRespected() {
        val index = PinyinIndex(baseEntries)
        val results = index.prefix("b", 3)
        assertEquals(3, results.size)
        // Top 3 by frequency: bu(20000), ba/把(8000), then 吧 or 比 (7000)
        assertEquals("不", results[0].word)
    }

    @Test
    fun maxPinyinLengthIsLongestKey() {
        val index = PinyinIndex(baseEntries)
        assertEquals(3, index.maxPinyinLength) // "bao"/"bai"
    }

    @Test
    fun exactAndSinglesLookup() {
        val index = PinyinIndex(baseEntries)
        assertEquals(listOf("把", "吧", "爸"), index.exact("ba").map { it.word })
        // singles = single-character words only
        assertEquals(listOf("把", "吧", "爸"), index.singles("ba").map { it.word })
    }
}
