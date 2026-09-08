package com.linthin.pinyinime.engine

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Offline pinyin dictionary combining the curated vocabulary with the
 * Unicode Unihan character dictionary in `assets/dict`.
 * Lookup logic lives in the JVM-pure [PinyinIndex] so it can be unit-tested.
 */
class PinyinDictionary(context: Context) : DictionaryLookup {

    @Volatile
    private var index: PinyinIndex? = null

    @Volatile
    var loaded: Boolean = false
        private set

    override val maxPinyinLength: Int
        get() = index?.maxPinyinLength ?: 0

    init {
        load(context)
    }

    private fun load(context: Context) {
        try {
            val entries = mutableListOf<DictEntry>()
            for (asset in DICTIONARY_ASSETS) {
                context.assets.open(asset).use { input ->
                    BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val raw = line?.trim() ?: continue
                            if (raw.isEmpty() || raw.startsWith("#") || raw.startsWith("//")) continue
                            val parts = raw.split(WHITESPACE)
                            if (parts.size < 2) continue
                            val pinyin = parts[0].lowercase()
                            val word = parts[1]
                            val freq = parts.getOrNull(2)?.toIntOrNull() ?: 1
                            if (!pinyin.all { it in 'a'..'z' }) continue
                            if (word.isEmpty()) continue
                            entries += DictEntry(pinyin, word, freq)
                        }
                    }
                }
            }
            index = PinyinIndex(entries)
            loaded = true
        } catch (e: Exception) {
            // Without the dictionary the IME silently produces no candidates; make it visible in logcat.
            Log.e(TAG, "Failed to load pinyin dictionary", e)
            loaded = false
        }
    }

    override fun exact(pinyin: String): List<DictEntry> = index?.exact(pinyin).orEmpty()

    override fun prefix(pinyin: String, limit: Int): List<DictEntry> =
        index?.prefix(pinyin, limit).orEmpty()

    override fun singles(pinyin: String): List<DictEntry> = index?.singles(pinyin).orEmpty()

    override fun exactDigits(digits: String): List<DictEntry> =
        index?.exactDigits(digits).orEmpty()

    override fun prefixDigits(digits: String, limit: Int): List<DictEntry> =
        index?.prefixDigits(digits, limit).orEmpty()

    override val maxDigitLength: Int
        get() = index?.maxDigitLength ?: 0

    companion object {
        private const val TAG = "PinyinDictionary"
        private val WHITESPACE = Regex("\\s+")
        private val DICTIONARY_ASSETS = listOf("dict/pinyin_dict.txt", "dict/unihan_chars.txt")
    }
}
