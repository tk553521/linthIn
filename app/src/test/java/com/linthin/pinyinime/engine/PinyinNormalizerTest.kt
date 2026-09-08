package com.linthin.pinyinime.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class PinyinNormalizerTest {
    @Test
    fun acceptsKeyboardAndUmlautSpellingsWithoutChangingAsciiConsumption() {
        for (raw in listOf("lue", "lve", "LÜE")) {
            assertEquals("lve", PinyinNormalizer.normalizeLetters(raw))
        }
        for (raw in listOf("nue", "nve", "NÜE")) {
            assertEquals("nve", PinyinNormalizer.normalizeLetters(raw))
        }
        assertEquals("lv", PinyinNormalizer.normalizeLetters("LÜ"))
        assertEquals("nv", PinyinNormalizer.normalizeLetters("NÜ"))
        val raw = "nueledelue"
        assertEquals(raw.length, PinyinNormalizer.normalizeLetters(raw).length)
    }

    @Test
    fun normalizesDictionaryAndRememberedPhraseKeysConsistently() {
        assertEquals("zhanlve", PinyinNormalizer.normalizeLetters("ZHAN'LUE"))
        assertEquals("nvhai", PinyinNormalizer.normalizeLetters("nü hai"))
        assertEquals("lve", PinyinNormalizer.normalizeLetters(PinyinNormalizer.normalizeLetters("lüe")))
    }
}
