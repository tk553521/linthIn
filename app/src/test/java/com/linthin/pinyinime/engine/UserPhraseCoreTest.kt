package com.linthin.pinyinime.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserPhraseCoreTest {

    private fun core() = UserPhraseCore()

    // ---- learn & lookup -------------------------------------------------

    @Test
    fun learnThenLookupReturnsSentence() {
        val c = core()
        c.learn("64426", "nihao", "你好")
        val hits = c.lookup("64426")
        assertEquals(1, hits.size)
        assertEquals("你好", hits[0].text)
        assertEquals("nihao", hits[0].pinyin)
        assertTrue(hits[0].weight > 0)
    }

    @Test
    fun repeatedLearnRanksSameSentenceHigherThanOther() {
        val c = core()
        c.learn("64426", "nihao", "你好")
        c.learn("64426", "nihao", "你好")
        c.learn("64426", "nihao", "你豪")
        val hits = c.lookup("64426")
        assertEquals("你好", hits.first().text)
        assertTrue(hits.size >= 2)
    }

    @Test
    fun decayKeepsFreshUsageOnTop() {
        val c = core()
        // "你好" learned 3 times, then "你豪" learned once (fresher).
        repeat(3) { c.learn("64426", "nihao", "你好") }
        c.learn("64426", "nihao", "你豪")
        // old: 5 -> 10 -> 15 (each /2 + 5); fresh 你豪: 5. 15 > 5, still top.
        assertEquals("你好", c.lookup("64426").first().text)
    }

    @Test
    fun lookupUnknownDigitsIsEmpty() {
        val c = core()
        c.learn("64426", "nihao", "你好")
        assertTrue(c.lookup("966").isEmpty())
    }

    @Test
    fun digitsAreExactMatchNotPrefix() {
        val c = core()
        c.learn("64426", "nihao", "你好")
        // Same prefix but different length must NOT match.
        assertTrue(c.lookup("6442").isEmpty())
        assertTrue(c.lookup("644266").isEmpty())
    }

    // ---- keyWeight ------------------------------------------------------

    @Test
    fun keyWeightTracksLearnedSentenceKey() {
        val c = core()
        assertEquals(0, c.keyWeight("969426424432653"))
        c.learn("969426424432653", "woxiangchifanle", "我想吃饭了")
        assertTrue(c.keyWeight("969426424432653") > 0)
        assertEquals(0, c.keyWeight("969426424432654"))
    }

    // ---- validation -----------------------------------------------------

    @Test
    fun rejectsInvalidInput() {
        val c = core()
        c.learn("", "nihao", "你好")          // empty digits
        c.learn("6442a6", "nihao", "你好")    // non-digit
        c.learn("64426", "", "你好")          // empty pinyin
        c.learn("64426", "nihao", "")         // empty text
        c.learn("64426", "nihao", "你|好")     // '|' breaks the key format
        c.learn("6", "n", "你")               // key too short
        assertEquals(0, c.size)
        assertTrue(c.lookup("64426").isEmpty())
    }

    @Test
    fun rejectsOversizedPhrase() {
        val c = UserPhraseCore(maxPhraseChars = 4, maxPhraseDigits = 8)
        c.learn("12345678", "abcdefgh", "四个字啦")
        c.learn("12345678", "abcdefgh", "五个字啦啊")
        // First accepted (4 chars), second rejected (5 chars > cap).
        assertEquals(1, c.lookup("12345678").size)
        assertEquals("四个字啦", c.lookup("12345678")[0].text)
    }

    // ---- eviction -------------------------------------------------------

    @Test
    fun perKeyEvictionKeepsStrongest() {
        val c = UserPhraseCore(maxEntries = 3)
        repeat(5) { c.learn("64426", "nihao", "你好") }      // weight high
        c.learn("64426", "nihao", "你豪")
        c.learn("64426", "尼豪", "尼豪")
        c.learn("64426", "nihaoma", "你好吗")
        // 4 sentences for one key with cap 3 → weakest evicted.
        assertTrue(c.lookup("64426").size <= 3)
        assertEquals("你好", c.lookup("64426").first().text)
    }

    @Test
    fun snapshotDropsWeakEntriesBeyondCap() {
        val c = UserPhraseCore(maxEntries = 2)
        c.learn("64426", "nihao", "你好")
        c.learn("64426", "nihao", "你豪")
        c.learn("64426", "nihao", "尼豪")
        val snap = c.snapshot()
        assertEquals(2, snap.phrases["64426"]!!.size)
    }

    // ---- snapshot / restore ---------------------------------------------

    @Test
    fun snapshotRestoreRoundTrip() {
        val c = core()
        c.learn("64426", "nihao", "你好")
        c.learn("969426424432653", "woxiangchifanle", "我想吃饭了")
        val snap = c.snapshot()
        assertFalse(snap.phrases.isEmpty())

        val restored = core()
        assertTrue(restored.lookup("64426").isEmpty())
        restored.restore(snap.phrases, snap.keyWeights)
        assertEquals("你好", restored.lookup("64426").first().text)
        assertTrue(restored.keyWeight("969426424432653") > 0)
    }

    @Test
    fun restoreRejectsMalformedKeys() {
        val c = core()
        c.restore(
            phrases = mapOf(
                "64426" to mapOf(
                    "nihao|你好" to 5,
                    "no-separator" to 5   // malformed pair key
                ),
                "abc" to mapOf("x|y" to 5),   // non-digit digits
                "6" to mapOf("n|你" to 5)     // too short
            ),
            keyWeights = mapOf("64426" to 5, "zzz" to 9)
        )
        val hits = c.lookup("64426")
        assertEquals(1, hits.size)
        assertEquals("你好", hits[0].text)
        assertEquals(5, c.keyWeight("64426"))
        assertEquals(0, c.keyWeight("zzz"))
    }

    @Test
    fun restoreSkipsOversizedWeights() {
        val c = core()
        c.restore(
            phrases = mapOf("64426" to mapOf("nihao|你好" to 999999)),
            keyWeights = emptyMap()
        )
        assertEquals(UserPhraseCore.MAX_WEIGHT, c.lookup("64426")[0].weight)
    }

    // ---- clear ----------------------------------------------------------

    @Test
    fun clearWipesEverything() {
        val c = core()
        c.learn("64426", "nihao", "你好")
        c.clear()
        assertEquals(0, c.size)
        assertTrue(c.lookup("64426").isEmpty())
        assertEquals(0, c.keyWeight("64426"))
    }

    // ---- dirty flag ------------------------------------------------------

    @Test
    fun dirtyFlagLifecycle() {
        val c = core()
        assertFalse(c.isDirty())
        c.learn("64426", "nihao", "你好")
        assertTrue(c.isDirty())
        c.snapshot()
        assertFalse(c.isDirty())
    }

    @Test
    fun restoreDoesNotMarkDirty() {
        val c = core()
        c.restore(
            phrases = mapOf("64426" to mapOf("nihao|你好" to 5)),
            keyWeights = emptyMap()
        )
        // A load from persistence is not a change: no immediate write-back.
        assertFalse(c.isDirty())
        assertEquals("你好", c.lookup("64426").first().text)
    }

    @Test
    fun keyWeightsStayBoundedInRam() {
        val c = UserPhraseCore(maxEntries = 3)
        // far more distinct keys than the RAM cap (maxEntries * 4 = 12)
        for (d in 10..99) {
            val digits = "9$d"
            c.learn(digits, "syll", "词")
        }
        val snap = c.snapshot()
        assertTrue("keyWeights should be capped: ${snap.keyWeights.size}",
            snap.keyWeights.size <= 12)
    }
}
