package com.linthin.pinyinime.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Integration test against the REAL shipped dictionary asset
 * (app/src/main/assets/dict/pinyin_dict.txt), driving the full
 * engine chain: PinyinDictionary -> PinyinIndex -> PinyinEngine
 * -> SentenceComposer (whole-sentence + T9).
 *
 * These pin the quality bar for 连打 (continuous typing): the whole
 * sentence must win as the top candidate, and the expanded multi-char
 * word list must be reachable by both full-pinyin and T9 paths.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class PinyinDictionaryTest {

    private fun dict(): PinyinDictionary =
        PinyinDictionary(RuntimeEnvironment.getApplication())

    private fun engine(): PinyinEngine {
        val d = dict()
        return PinyinEngine(d, object : UserScoreLookup {
            override fun score(word: String, pinyin: String): Int = 0
        })
    }

    private fun composer(): SentenceComposer {
        val d = dict()
        return SentenceComposer(d, object : UserScoreLookup {
            override fun score(word: String, pinyin: String): Int = 0
        })
    }

    @Test
    fun realDictionaryLoadsWithSubstantialVocabulary() {
        val e = engine()
        assertTrue("中国 must exist", e.search("zhongguo").any { it.word == "中国" })
        assertTrue("时间 must exist", e.search("shijian").any { it.word == "时间" })
        assertTrue("我们 must exist", e.search("women").any { it.word == "我们" })
        assertTrue("吃饭 must exist", e.search("chifan").any { it.word == "吃饭" })
    }

    @Test
    fun wholeSentenceWinsForTodayWeatherNice() {
        // 今天天气很好 = jin tian tian qi hen hao
        val s = composer().composePinyin("jintiantianqihenhao")
        assertTrue("composer must produce candidates", s.isNotEmpty())
        val top = s.first()
        assertEquals("今天天气很好", top.text)
        assertEquals("jintiantianqihenhao".length, top.matchedLength)
    }

    @Test
    fun wholeSentenceWinsForIWantToGoHome() {
        // 我想回家吃饭 = wo xiang hui jia chi fan
        val s = composer().composePinyin("woxianghuijiachifan")
        assertTrue("composer must produce candidates", s.isNotEmpty())
        val top = s.first()
        assertEquals("我想回家吃饭", top.text)
        assertEquals("woxianghuijiachifan".length, top.matchedLength)
    }

    @Test
    fun t9WholeSentenceMatchesSameAsFullPinyin() {
        // T9 digits of 我想回家吃饭: wo=96 xiang=94264 hui=484 jia=542 chi=244 fan=326
        val s = composer().composeT9("9694264484542244326")
        assertTrue("T9 composer must produce candidates", s.isNotEmpty())
        assertEquals("我想回家吃饭", s.first().text)
    }

    @Test
    fun t9FindsMultiCharWordByDigitSequence() {
        val e = engine()
        // 时间 = shijian -> s7 h4 i4 j5 i4 a2 n6 = 7445426
        val hits = e.searchT9("7445426")
        assertTrue("时间 via T9 must exist", hits.any { it.word == "时间" })
    }

    @Test
    fun progressivePrefixStillSurfacesWholeSentence() {
        // typing 今天天气很 (one syllable short) should still surface 今天天气很好 as
        // a progressive/partial candidate chain.
        val s = composer().composePinyin("jintiantianqihen")
        assertTrue(s.isNotEmpty())
        assertTrue(
            "partial buffer should surface prefix of the sentence",
            s.any { it.text == "今天天气很好" } || s.any { it.text == "今天天气很" }
        )
    }

    @Test
    fun colloquialSlangWocaoWinsBothPaths() {
        // 卧槽 — the user-reported miss. Full pinyin first candidate.
        val s = composer().composePinyin("wocao")
        assertTrue("composer must produce candidates", s.isNotEmpty())
        assertEquals("卧槽", s.first().text)
        // T9 digits: wo=96 cao=226 -> 96226
        val t = composer().composeT9("96226")
        assertTrue("T9 composer must produce candidates", t.isNotEmpty())
        assertEquals("卧槽", t.first().text)
    }

    @Test
    fun colloquialFrequentPhrasesReachable() {
        val e = engine()
        for ((word, py) in listOf(
            "牛逼" to "niubi",
            "厉害" to "lihai", "无语" to "wuyu",
            "好吧" to "haoba", "知道了" to "zhidaole",
            "吃瓜" to "chigua", "躺平" to "tangping",
            "哈哈" to "haha", "笑死了" to "xiaosile",
        )) {
            assertTrue("$word must exist in dict", e.search(py).any { it.word == word })
        }
    }
}
