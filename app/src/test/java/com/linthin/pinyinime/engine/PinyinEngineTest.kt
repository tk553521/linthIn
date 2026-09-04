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
}
