package com.linthin.pinyinime.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinyinEngineTest {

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

    private fun candidate(results: List<Candidate>, word: String): Candidate? =
        results.firstOrNull { it.word == word }

    private val commonDict = dict(
        Triple("nihao", "你好", 9000),
        Triple("ni", "你", 9000),
        Triple("hao", "好", 8000),
        Triple("ma", "吗", 6000),
        Triple("women", "我们", 8000),
        Triple("wo", "我", 10000),
        Triple("men", "们", 6000),
        Triple("a", "啊", 5000),
        Triple("zhongguo", "中国", 9000),
        Triple("zhong", "中", 10000),
        Triple("guo", "国", 8000),
        Triple("ren", "人", 9000)
    )

    @Test
    fun sameWordSameScoreKeepsLongestMatchedLength() {
        // "你好" first enters via progressive prefix("ni") with len 2, then via
        // exact("nihao") with len 5. The 5-length version must win.
        val engine = PinyinEngine(commonDict, noUserScore)
        val hello = candidate(engine.search("nihaoma"), "你好")
        assertEquals(5, hello?.matchedLength)
    }

    @Test
    fun progressivePhrasesConsumeExactPrefixes() {
        val engine = PinyinEngine(commonDict, noUserScore)

        // nihaoma -> "你好" consumes "nihao" (5 chars)
        assertEquals(5, candidate(engine.search("nihaoma"), "你好")?.matchedLength)

        // womena -> "我们" consumes "women" (5 chars)
        assertEquals(5, candidate(engine.search("womena"), "我们")?.matchedLength)

        // zhongguoren -> "中国" consumes "zhongguo" (8 chars)
        assertEquals(8, candidate(engine.search("zhongguoren"), "中国")?.matchedLength)
    }

    @Test
    fun fuzzyCandidateMapsBackToRawInputLength() {
        val engine = PinyinEngine(
            dict(
                Triple("zhongguo", "中国", 9000),
                Triple("zhong", "中", 10000),
                Triple("guo", "国", 8000),
                Triple("zong", "总", 7000)
            ),
            noUserScore
        )
        engine.fuzzyEnabled = true

        // zongguo: first="zong" (4), fuzzy alt="zhong", suffix="guo" matches rest -> 4 + 3
        val r1 = engine.search("zongguo")
        assertEquals(7, candidate(r1, "中国")?.matchedLength)

        // zongguoren: same first syllable, "中国" still consumes 7 raw chars
        val r2 = engine.search("zongguoren")
        assertEquals(7, candidate(r2, "中国")?.matchedLength)
    }

    @Test
    fun allCandidatesWithinInputLengthBounds() {
        val engine = PinyinEngine(commonDict, noUserScore)
        for (input in listOf("a", "ni", "nihaoma", "zhongguoren", "xian")) {
            val results = engine.search(input)
            assertTrue(
                "out-of-bounds matchedLength for input=$input: $results",
                results.all { it.matchedLength in 1..input.length }
            )
        }
    }

    /** Counts the longest pinyin key actually queried. */
    private class CountingLookup(entries: List<DictEntry>) : DictionaryLookup {
        private val index = PinyinIndex(entries)
        var maxQueriedKeyLength = 0
            private set

        override fun exact(pinyin: String): List<DictEntry> {
            maxQueriedKeyLength = maxOf(maxQueriedKeyLength, pinyin.length)
            return index.exact(pinyin)
        }

        override fun prefix(pinyin: String, limit: Int): List<DictEntry> {
            maxQueriedKeyLength = maxOf(maxQueriedKeyLength, pinyin.length)
            return index.prefix(pinyin, limit)
        }

        override fun singles(pinyin: String): List<DictEntry> = index.singles(pinyin)

        override val maxPinyinLength: Int get() = index.maxPinyinLength
    }

    @Test
    fun progressiveQueryNeverExceedsDictMaxKey() {
        // Longest key in this fake dict is "hao" (3 chars).
        val counting = CountingLookup(
            listOf(
                DictEntry("ni", "你", 9000),
                DictEntry("hao", "好", 8000),
                DictEntry("ma", "吗", 6000)
            )
        )
        assertEquals(3, counting.maxPinyinLength)

        val engine = PinyinEngine(counting, noUserScore)
        engine.search("nihaoma")

        assertTrue(
            "queried key length ${counting.maxQueriedKeyLength} exceeds dict max ${counting.maxPinyinLength}",
            counting.maxQueriedKeyLength <= counting.maxPinyinLength
        )
    }

    // ---- T9 keypad search ----

    private val t9Dict = dict(
        Triple("nihao", "你好", 9000),
        Triple("ni", "你", 9000),
        Triple("hao", "好", 8000),
        Triple("zhong", "中", 10000),
        Triple("zhongguo", "中国", 9000),
        Triple("zong", "总", 7000),
        Triple("cuo", "错", 5000)
    )

    @Test
    fun t9FindsExactWordsByDigitSequence() {
        val engine = PinyinEngine(t9Dict, noUserScore)
        // nihao -> 64426
        val hello = candidate(engine.searchT9("64426"), "你好")
        assertEquals(5, hello?.matchedLength)
        // zhongguo -> 94664486
        val china = candidate(engine.searchT9("94664486"), "中国")
        assertEquals(8, china?.matchedLength)
    }

    @Test
    fun t9PrefixMatchConsumesOnlyTypedDigits() {
        val engine = PinyinEngine(t9Dict, noUserScore)
        // typed "644" is a digit-prefix of nihao(64426): consumes 3 digits
        val hello = candidate(engine.searchT9("644"), "你好")
        assertEquals(3, hello?.matchedLength)
    }

    @Test
    fun t9SameWordKeepsLongestMatchedLength() {
        val engine = PinyinEngine(t9Dict, noUserScore)
        // "94" is a prefix of zhong(94664) AND zhongguo(94664486); 中国 keeps 2,
        // then typing "94664486" upgrades 中国 to 8.
        assertEquals(2, candidate(engine.searchT9("94"), "中国")?.matchedLength)
        assertEquals(8, candidate(engine.searchT9("94664486"), "中国")?.matchedLength)
    }

    @Test
    fun t9AllCandidatesWithinInputBounds() {
        val engine = PinyinEngine(t9Dict, noUserScore)
        for (input in listOf("9", "94", "644", "64426", "94664486")) {
            val results = engine.searchT9(input)
            assertTrue(
                "out-of-bounds matchedLength for digits=$input: $results",
                results.all { it.matchedLength in 1..input.length }
            )
        }
    }

    @Test
    fun t9EmptyOrNonDigitInputReturnsEmpty() {
        val engine = PinyinEngine(t9Dict, noUserScore)
        assertTrue(engine.searchT9("").isEmpty())
        assertTrue(engine.searchT9("a?c").isEmpty())
    }

    @Test
    fun completeSyllableCandidatesSurviveFrequentPrefixCompletions() {
        val entries = listOf(
            Triple("xi", "系", 200), Triple("xi", "喜", 100)
        ) + (0 until 40).map { Triple("xiang", "联想词$it", 10000 - it) }
        val engine = PinyinEngine(dict(*entries.toTypedArray()), noUserScore)

        assertEquals(listOf("系", "喜"), engine.search("xi").take(2).map { it.word })
        assertEquals(listOf("系", "喜"), engine.searchT9("94").take(2).map { it.word })
    }

    @Test
    fun ambiguousSyllablesKeepTheWholeDictionaryPrefixConsumption() {
        val engine = PinyinEngine(dict(
            Triple("nang", "囊", 3000), Triple("nanguo", "难过", 2000),
            Triple("qun", "群", 3000), Triple("qunian", "去年", 2000),
            Triple("bing", "并", 3000), Triple("binguan", "宾馆", 2000),
            Triple("bang", "帮", 3000), Triple("bangongshi", "办公室", 2000)
        ), noUserScore)

        for ((input, word, consumed) in listOf(
            Triple("nanguole", "难过", 6), Triple("qunianle", "去年", 6),
            Triple("binguanle", "宾馆", 7), Triple("bangongshile", "办公室", 10)
        )) {
            val result = candidate(engine.search(input), word)
            assertEquals("wrong consumption for $word in $input", consumed, result?.matchedLength)
            assertEquals("le", input.substring(result!!.matchedLength))
        }
    }

    @Test
    fun completeSegmentationBacktracksFromADeadEnd() {
        val engine = PinyinEngine(commonDict, noUserScore)
        assertEquals(listOf("nan", "guo"), engine.segment("nanguo"))
        assertEquals(listOf("qu", "nian"), engine.segment("qunian"))
        assertEquals(listOf("bin", "guan"), engine.segment("binguan"))
    }

    @Test
    fun validRemaindersRankAheadOfLongerPrefixesThatStealTheNextInitial() {
        val engine = PinyinEngine(dict(
            Triple("xing", "行", 10000), Triple("xin", "新", 5000), Triple("xin", "信", 4000),
            Triple("qun", "群", 10000), Triple("qu", "去", 5000),
            Triple("ying", "应", 10000), Triple("yin", "银", 5000)
        ), noUserScore)
        assertEquals(listOf("新", "信"), engine.search("xinguan").take(2).map { it.word })
        assertEquals("去", engine.search("quniao").first().word)
        assertEquals("银", engine.search("yinguo").first().word)
        assertTrue("A fallback stays reachable for correcting input",
            engine.search("xinguan").any { it.word == "行" && it.matchedLength == 4 })
    }

    @Test
    fun anIncompleteFinalSyllableIsStillAUsableRemainder() {
        val engine = PinyinEngine(dict(
            Triple("xin", "新", 100), Triple("xi", "西", 10000)
        ), noUserScore)
        val result = engine.search("xing").first()
        assertEquals("新", result.word)
        assertEquals(3, result.matchedLength)
    }

    @Test
    fun growingLimitReachesEveryExactAndIncompletePrefixCandidate() {
        val entries = (0 until 95).map { Triple("shi", (0x4e00 + it).toChar().toString(), 1000 - it) }
        val engine = PinyinEngine(dict(*entries.toTypedArray()), noUserScore)
        for (input in listOf("shi", "sh")) {
            assertEquals(30, engine.search(input, 30).size)
            val expanded = engine.search(input, 120)
            assertEquals(95, expanded.size)
            assertEquals(engine.search(input, 30), expanded.take(30))
        }
        assertEquals(95, engine.searchT9("744", 120).size)
        assertEquals(95, engine.searchT9Chain("744", "shi", 120).size)
    }

    @Test
    fun deduplicationKeepsTheLongestInputCoverageBeforeFrequency() {
        val engine = PinyinEngine(dict(
            Triple("a", "啊", 10000), Triple("ai", "啊", 10)
        ), noUserScore)
        assertEquals(2, candidate(engine.search("aile"), "啊")?.matchedLength)
    }

    @Test
    fun t9UnknownWholeWordStillOffersWordsAtTheBeginning() {
        val engine = PinyinEngine(dict(
            Triple("wo", "我", 1000), Triple("bao", "包", 9000)
        ), noUserScore)
        val results = engine.searchT9("96226")
        assertEquals(listOf("我"), results.map { it.word })
        assertEquals(2, results.single().matchedLength)
    }

    @Test
    fun lockedT9ChainLooksUpWordsBeforeTheGlobalCandidateLimit() {
        val entries = listOf(Triple("bao", "包", 1)) +
            (0 until 40).map { Triple("cao", (0x4e00 + it).toChar().toString(), 10000 - it) }
        val engine = PinyinEngine(dict(*entries.toTypedArray()), noUserScore)
        assertTrue(engine.searchT9("226").none { it.word == "包" })
        assertEquals(listOf("包"), engine.searchT9Chain("226", "bao").map { it.word })
    }

    @Test
    fun lockedT9ChainNeverOffersAnUnconsumedLaterSyllable() {
        val engine = PinyinEngine(dict(
            Triple("wo", "我", 1000), Triple("bao", "包", 9000), Triple("cao", "草", 10000)
        ), noUserScore)
        val first = engine.searchT9Chain("96226", "wo'bao")
        assertEquals(listOf("我"), first.map { it.word })
        assertEquals(2, first.single().matchedLength)
        assertEquals(listOf("包"), engine.searchT9Chain("226", "bao").map { it.word })
        assertTrue(engine.searchT9Chain("96226", "bao").isEmpty())
        assertEquals(listOf("我"), engine.t9ChainFallbackWords("wo'bao").map { it.word })
    }

    @Test
    fun lockedT9ChainHonorsSyllableCountAndCompletePrefixWords() {
        val engine = PinyinEngine(dict(
            Triple("xi", "西", 1000), Triple("xian", "先", 9000),
            Triple("xian", "西安", 2000), Triple("an", "安", 1000)
        ), noUserScore)
        val results = engine.searchT9Chain("9426", "xi'an")
        assertEquals(listOf("西安", "西"), results.map { it.word })
        assertEquals(listOf(4, 2), results.map { it.matchedLength })
    }

    @Test
    fun lockedT9ChainPreservesBoundariesEvenWhenTheCharacterCountMatches() {
        val engine = PinyinEngine(dict(
            Triple("wa", "挖", 500), Triple("nan", "难", 500),
            Triple("wan", "晚", 1000), Triple("an", "安", 1000),
            Triple("wanan", "晚安", 9000)
        ), noUserScore)
        val digits = T9Map.toDigits("wanan")
        assertEquals(listOf("挖"), engine.searchT9Chain(digits, "wa'nan").map { it.word })
        assertTrue(engine.matchesSyllableChain("晚安", "wan'an"))
        assertTrue(!engine.matchesSyllableChain("晚安", "wa'nan"))
        assertEquals("晚安", engine.searchT9Chain(digits, "wan'an").first().word)
    }
}
