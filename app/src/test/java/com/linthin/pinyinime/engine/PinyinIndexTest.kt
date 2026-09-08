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

    @Test
    fun spellingAliasesShareAllIndexesAndKeepExistingFrequency() {
        val index = PinyinIndex(listOf(
            DictEntry("lue", "略", 2000),
            DictEntry("lve", "略", 100),
            DictEntry("lve", "掠", 150),
            DictEntry("nve", "虐", 1000)
        ))
        assertEquals(listOf("略", "掠"), index.exact("lue").map { it.word })
        assertEquals(index.exact("lue"), index.exact("lve"))
        assertEquals(index.singles("lüe"), index.singles("lve"))
        assertEquals(2000, index.exact("lve").first().frequency)
        assertEquals(index.prefix("lve", 20), index.prefix("lue", 20))
        assertEquals(listOf("略", "掠"), index.exactDigits("583").map { it.word })
        assertEquals("虐", index.exact("nue").single().word)
    }

    @Test
    fun supplementaryHanCharactersRemainSingleCharacterFallbacks() {
        val nameCharacter = String(Character.toChars(0x20BB7)) // 𠮷
        val index = PinyinIndex(listOf(
            DictEntry("ji", nameCharacter, 100),
            DictEntry("jixiang", nameCharacter + "祥", 200)
        ))
        assertEquals(listOf(nameCharacter), index.singles("ji").map { it.word })
        assertTrue(index.singles("jixiang").isEmpty())
        assertEquals(nameCharacter, index.exactDigits("54").single().word)
    }

    // ---- T9 digit lookups ----

    private val t9Entries = listOf(
        DictEntry("zhong", "中", 10000),
        DictEntry("zhongguo", "中国", 9000),
        DictEntry("zong", "总", 7000),
        DictEntry("cuo", "错", 5000),
        DictEntry("ba", "八", 8000),
        DictEntry("a", "八", 1000)
    )

    @Test
    fun exactDigitsReturnsEntriesWhoseKeypadSequenceEqualsDigits() {
        val index = PinyinIndex(t9Entries)
        assertEquals(listOf("总"), index.exactDigits("9664").map { it.word })
        assertEquals(listOf("中"), index.exactDigits("94664").map { it.word })
        assertEquals(emptyList<DictEntry>(), index.exactDigits("999"))
    }

    @Test
    fun prefixDigitsScansAllKeysAndKeepsHighestFrequencyPerWord() {
        val index = PinyinIndex(t9Entries)
        // "94" is a prefix of zhong(94664) and zhongguo(94664486)
        val results = index.prefixDigits("94", 40)
        assertEquals(listOf("中", "中国"), results.map { it.word })
        // same word 八 under two pinyins (a->2, ba->22): dedup keeps the highest freq
        val ba = index.prefixDigits("2", 40)
        assertEquals(1, ba.count { it.word == "八" })
        assertEquals(8000, ba.first { it.word == "八" }.frequency)
    }

    @Test
    fun prefixDigitsEmptyInputOrNonPositiveLimitReturnsEmpty() {
        val index = PinyinIndex(t9Entries)
        assertTrue(index.prefixDigits("", 10).isEmpty())
        assertTrue(index.prefixDigits("9", 0).isEmpty())
        assertTrue(index.prefixDigits("9", -1).isEmpty())
    }

    @Test
    fun prefixDigitsRespectsLimit() {
        val index = PinyinIndex(t9Entries)
        val results = index.prefixDigits("9", 2)
        assertEquals(2, results.size)
        // highest first: 中(10000) then 中国(9000); 总(7000) falls outside
        assertEquals(listOf("中", "中国"), results.map { it.word })
    }
}
