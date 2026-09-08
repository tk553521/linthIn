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

    private fun supplementaryEntries(): List<DictEntry> =
        RuntimeEnvironment.getApplication().assets.open("dict/unihan_chars.txt")
            .bufferedReader(Charsets.UTF_8).use { reader ->
                reader.lineSequence()
                    .filter { it.isNotBlank() && !it.startsWith("#") }
                    .map { line ->
                        val parts = line.split(' ')
                        DictEntry(parts[0], parts[1], parts[2].toInt())
                    }
                    .toList()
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
    fun all8105StandardCharactersHaveSingleCharacterCandidates() {
        val standard = checkNotNull(javaClass.getResourceAsStream("/dict/unihan_standard_chars.txt"))
            .bufferedReader(Charsets.UTF_8).use { reader ->
                reader.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.toSet()
            }
        assertEquals("the complete official standard inventory must be retained", 8105, standard.size)

        val d = dict()
        assertTrue("both dictionary assets must load successfully", d.loaded)
        val available = PinyinSyllables.ALL.flatMap { d.singles(it) }.map { it.word }.toSet()
        val missing = standard - available
        assertTrue("standard characters missing from single lookup: ${missing.take(30)}", missing.isEmpty())
        assertEquals("Unicode 17.0.0 character inventory", 44_357, available.size)
    }

    @Test
    fun everySupplementaryReadingIsReachableAsASingleAndThroughT9() {
        val entries = supplementaryEntries()
        val d = dict()
        for ((pinyin, readings) in entries.groupBy { it.pinyin }) {
            assertTrue("$pinyin must be available to segmentation and the T9 picker", PinyinSyllables.isValid(pinyin))
            val actualWords = d.singles(pinyin).map { it.word }.toSet()
            val digitWords = d.exactDigits(T9Map.toDigits(pinyin)).map { it.word }.toSet()
            for (entry in readings) {
                assertEquals("${entry.word} must be one Unicode character", 1,
                    entry.word.codePointCount(0, entry.word.length))
                assertTrue("${entry.word} ($pinyin) missing from single lookup", entry.word in actualWords)
                assertTrue("${entry.word} ($pinyin) missing from T9 lookup", entry.word in digitWords)
            }
        }
    }

    @Test
    fun everydayAndNameCharactersAreNoLongerPhraseOnlyOrMissing() {
        val d = dict()
        for ((pinyin, word) in listOf(
            "mao" to "猫", "ma" to "码", "you" to "邮", "xiang" to "箱",
            "jian" to "剪", "lv" to "吕", "nv" to "女", "en" to "嗯",
            "ting" to "婷", "xin" to "鑫", "yue" to "悦", "chen" to "辰",
            "yu" to "瑜", "cen" to "岑", "chuai" to "踹", "chuo" to "戳",
            "ei" to "诶", "lve" to "掠", "nve" to "疟", "biang" to "𰻝",
        )) {
            assertTrue("$word must be directly selectable for $pinyin", d.singles(pinyin).any { it.word == word })
        }
    }

    @Test
    fun commonPolyphonicCharactersKeepTheirModernReadings() {
        val d = dict()
        for ((word, readings) in listOf(
            "行" to listOf("hang", "xing"),
            "长" to listOf("chang", "zhang"),
            "重" to listOf("chong", "zhong"),
            "乐" to listOf("le", "yue"),
            "单" to listOf("chan", "dan", "shan"),
            "薄" to listOf("bao", "bo"),
        )) {
            for (pinyin in readings) {
                assertTrue("$word must retain its $pinyin reading", d.singles(pinyin).any { it.word == word })
            }
        }
    }

    @Test
    fun supplementaryFrequenciesDoNotReplaceCuratedEntries() {
        assertTrue(supplementaryEntries().all { it.frequency in 1..99 })
        val green = dict().exact("lv").single { it.word == "绿" }
        assertEquals("the curated frequency must win over imported data", 3000, green.frequency)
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
