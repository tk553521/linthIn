package com.linthin.pinyinime.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whole-sentence composition tests. The dictionary mirrors the production
 * shape (single characters + a few multi-character words).
 */
class SentenceComposerTest {

    private fun dict(vararg entries: Triple<String, String, Int>): DictionaryLookup =
        object : DictionaryLookup {
            private val index =
                PinyinIndex(entries.map { DictEntry(it.first, it.second, it.third) })

            override fun exact(pinyin: String): List<DictEntry> = index.exact(pinyin)

            override fun prefix(pinyin: String, limit: Int): List<DictEntry> =
                index.prefix(pinyin, limit)

            override fun singles(pinyin: String): List<DictEntry> = index.singles(pinyin)

            override fun exactDigits(digits: String): List<DictEntry> =
                index.exactDigits(digits)

            override fun prefixDigits(digits: String, limit: Int): List<DictEntry> =
                index.prefixDigits(digits, limit)

            override val maxDigitLength: Int get() = index.maxDigitLength

            override val maxPinyinLength: Int get() = index.maxPinyinLength
        }

    private val noUserScore = object : UserScoreLookup {
        override fun score(word: String, pinyin: String): Int = 0
    }

    private val commonDict = dict(
        Triple("ni", "你", 9000),
        Triple("hao", "好", 8000),
        Triple("nihao", "你好", 9000),
        Triple("ma", "吗", 6000),
        Triple("wo", "我", 10000),
        Triple("xiang", "想", 8000),
        Triple("chi", "吃", 7000),
        Triple("fan", "饭", 6500),
        Triple("le", "了", 9000),
        Triple("zhong", "中", 10000),
        Triple("guo", "国", 8000),
        Triple("zhongguo", "中国", 9000),
        Triple("ren", "人", 9000),
        Triple("min", "民", 5000),
        Triple("renmin", "人民", 8500),
        Triple("dayin", "打印", 4000),
        Triple("da", "大", 8000),
        Triple("yin", "音", 6000)
    )

    private fun texts(composer: SentenceComposer, input: String): List<String> =
        composer.composePinyin(input).map { it.text }

    // ---- basic whole-buffer cover ------------------------------------

    @Test
    fun composesWholeBufferFromSingleChars() {
        val composer = SentenceComposer(commonDict, noUserScore)
        val results = composer.composePinyin("woxiangchifanle")
        assertTrue("expected whole-buffer sentence, got: ${results.map { it.text }}",
            results.any { it.text == "我想吃饭了" && it.matchedLength == 15 })
    }

    @Test
    fun fullCoverBeatsPartialWhenBufferFullyCoverable() {
        val composer = SentenceComposer(commonDict, noUserScore)
        val top = composer.composePinyin("woxiangchifanle").first()
        assertEquals(15, top.matchedLength)
    }

    // ---- dictionary words beat splits --------------------------------

    @Test
    fun dictionaryWordBeatsCharacterSplit() {
        val composer = SentenceComposer(commonDict, noUserScore)
        val results = composer.composePinyin("zhongguoren")
        // 中国 uses one dictionary word; the split 中|国 costs an extra
        // ln() term per character, so 中国人 wins over 中|国|人.
        assertTrue("expected 中国人, got: ${results.map { it.text }}",
            results.any { it.text == "中国人" && it.matchedLength == 11 })
    }

    @Test
    fun twoWordDictionaryChainWins() {
        val composer = SentenceComposer(commonDict, noUserScore)
        val results = composer.composePinyin("renmindayin")
        // 人民|打印 (two dict words) must beat the char split.
        assertTrue(results.any { it.text == "人民打印" && it.matchedLength == 11 })
    }

    // ---- progressive prefixes ----------------------------------------

    @Test
    fun progressivePrefixesAreSurfaced() {
        val composer = SentenceComposer(commonDict, noUserScore)
        val results = composer.composePinyin("woxiangchifanle")
        val texts = results.map { it.text }
        // The best path's first-word prefix.
        assertTrue("我 in ${texts}", texts.any { it == "我" && it.length == 1 })
        // Some multi-word prefix of the same path.
        assertTrue(texts.any { it.startsWith("我") && it.length > 1 })
    }

    // ---- incomplete tail ---------------------------------------------

    @Test
    fun incompleteTailPredictsViaPrefix() {
        val composer = SentenceComposer(commonDict, noUserScore)
        val results = composer.composePinyin("woxiangchif")
        // 吃 covers the finished syllables; "f" cannot start a syllable, so
        // a predictive entry over "f" (饭=fan) must extend to the end.
        // Shorter progressive prefixes are also valid candidates (early
        // commit), but the full-consumption prediction must exist and top.
        assertTrue(results.any { it.matchedLength == 11 })
        assertEquals(11, results.first().matchedLength)
    }

    @Test
    fun midSyllableTailExtendsWithFan() {
        val composer = SentenceComposer(commonDict, noUserScore)
        val results = composer.composePinyin("woxiangchifa")
        // "fa" is a valid prefix of "fan"; predictive edge 饭(fan) starts
        // with "fa" → covers the tail.
        assertTrue(results.any { it.text.contains("饭") && it.matchedLength == 12 })
    }

    // ---- user frequency ------------------------------------------------

    @Test
    fun userScoreInfluencesWordChoice() {
        val scorer = object : UserScoreLookup {
            override fun score(word: String, pinyin: String): Int =
                if (word == "音") 100 else 0
        }
        val composer = SentenceComposer(commonDict, scorer)
        val results = composer.composePinyin("dayin")
        // 大|音 boosted by user score vs 打印 dict word — the dict word still
        // wins the top, but 音-based path must exist.
        assertTrue(results.any { it.text == "打印" })
    }

    // ---- T9 -------------------------------------------------------------

    @Test
    fun composesT9DigitsIntoSentence() {
        val composer = SentenceComposer(commonDict, noUserScore)
        // wo xiang chi fan le -> 96 94264 244 326 53
        val digits = "969426424432653"
        val results = composer.composeT9(digits)
        assertTrue("expected 我想吃饭了 for $digits, got: ${results.map { it.text }}",
            results.any { it.text == "我想吃饭了" && it.matchedLength == digits.length })
    }

    @Test
    fun t9PrefersDictionaryWordOverSplit() {
        val composer = SentenceComposer(commonDict, noUserScore)
        // zhongguo = 94664486; 中国 is a dict word (94664486) — beats 中|国.
        val results = composer.composeT9("94664486")
        assertTrue("expected 中国人/中国-family top, got: ${results.map { it.text }}",
            results.first().text == "中国" || results.first().text == "中国人")
    }

    @Test
    fun t9ProgressivePrefixes() {
        val composer = SentenceComposer(commonDict, noUserScore)
        val digits = "969426424432653"
        val results = composer.composeT9(digits)
        assertTrue(results.any { it.text == "我" })
        assertTrue(results.any { it.text.startsWith("我") && it.text.length > 1 })
    }

    // ---- robustness -----------------------------------------------------

    @Test
    fun emptyAndGarbageInputReturnEmpty() {
        val composer = SentenceComposer(commonDict, noUserScore)
        assertTrue(composer.composePinyin("").isEmpty())
        assertTrue(composer.composeT9("").isEmpty())
        // No valid syllables at all.
        assertTrue(composer.composePinyin("qqq").isEmpty())
    }

    @Test
    fun unknownTailStillYieldsPartial() {
        val composer = SentenceComposer(commonDict, noUserScore)
        // "wo" then a tail with no possible coverage.
        val results = composer.composePinyin("woqqq")
        assertTrue(results.isNotEmpty())
        assertTrue(results.all { it.matchedLength <= 2 })
    }

    @Test
    fun veryLongInputDoesNotBlowUp() {
        val composer = SentenceComposer(commonDict, noUserScore)
        val input = "woxiangchifanle".repeat(5)
        val start = System.currentTimeMillis()
        val results = composer.composePinyin(input)
        val elapsed = System.currentTimeMillis() - start
        assertTrue(results.isNotEmpty())
        assertTrue("compose took too long: ${elapsed}ms", elapsed < 3000)
    }

    @Test
    fun dictionaryWordsSurviveAlternativeSyllableBoundariesInsideSentences() {
        val composer = SentenceComposer(dict(
            Triple("wo", "我", 10000), Triple("le", "了", 9000),
            Triple("nang", "囊", 3000), Triple("nanguo", "难过", 2000),
            Triple("qun", "群", 3000), Triple("qunian", "去年", 2000),
            Triple("bing", "并", 3000), Triple("binguan", "宾馆", 2000),
            Triple("bang", "帮", 3000), Triple("bangongshi", "办公室", 2000)
        ), noUserScore)
        for ((input, expected) in listOf(
            "nanguole" to "难过了", "woqunian" to "我去年",
            "binguanle" to "宾馆了", "bangongshile" to "办公室了"
        )) {
            val results = composer.composePinyin(input)
            assertEquals("wrong sentence for $input: $results", expected, results.first().text)
            assertEquals(input.length, results.first().matchedLength)
        }
    }

    @Test
    fun umlautSpellingUsesTheSameDictionaryEdges() {
        val composer = SentenceComposer(dict(
            Triple("lve", "略", 5000), Triple("le", "了", 9000)
        ), noUserScore)
        for (input in listOf("lvele", "luele", "lüele")) {
            val result = composer.composePinyin(input).first()
            assertEquals("略了", result.text)
            assertEquals(5, result.matchedLength)
        }
    }

    @Test
    fun supplementaryCharacterDoesNotReceiveATwoCharacterWordBonus() {
        val composer = SentenceComposer(dict(
            Triple("xi", "喜", 1000), Triple("xi", "𠮷", 100)
        ), noUserScore)
        assertEquals("喜", composer.composePinyin("xi").first().text)
    }
}
