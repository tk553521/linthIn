package com.linthin.pinyinime.engine

/**
 * Core pinyin decoder:
 * - full pinyin matching
 * - prefix matching
 * - multi-syllable segmentation (greedy + first-syllable)
 * - optional fuzzy pinyin
 * - user frequency re-ranking
 */
class PinyinEngine(
    private val dictionary: DictionaryLookup,
    private val userDictionary: UserScoreLookup
) {

    @Volatile
    var fuzzyEnabled: Boolean = false

    fun search(raw: String, limit: Int = 30): List<Candidate> {
        val input = raw.lowercase().filter { it in 'a'..'z' }
        if (input.isEmpty()) return emptyList()

        val collected = LinkedHashMap<String, Candidate>()

        fun addAll(entries: List<DictEntry>, matchedLen: Int) {
            // Invariant: consumed length is bounded by the raw input length.
            val len = matchedLen.coerceIn(1, input.length)
            for (e in entries) {
                val score = e.frequency + userDictionary.score(e.word, e.pinyin) * 50
                val existing = collected[e.word]
                val shouldReplace = existing == null ||
                    score > existing.frequency ||
                    (score == existing.frequency && len > existing.matchedLength)
                if (shouldReplace) {
                    collected[e.word] = Candidate(e.word, e.pinyin, score, len)
                }
            }
        }

        // 1) Exact phrase / word match (only meaningful while the input can still fit a dict key)
        if (input.length <= dictionary.maxPinyinLength) {
            addAll(dictionary.exact(input), input.length)
        }

        // 2) Prefix match
        if (input.length <= dictionary.maxPinyinLength) {
            addAll(dictionary.prefix(input, limit), input.length)
        }

        // 3) Segment syllables and match progressive phrases / first syllable
        val segments = segment(input)
        if (segments.isNotEmpty()) {
            // progressive: first N complete-looking syllables as key
            var acc = ""
            for (s in segments) {
                acc += s
                // No key longer than the dictionary's longest pinyin can hit anything.
                if (acc.length > dictionary.maxPinyinLength) break
                addAll(dictionary.exact(acc), acc.length)
                addAll(dictionary.prefix(acc, 20), acc.length)
            }
            // first syllable chars / words (most common path while typing)
            val first = longestSyllablePrefix(input) ?: segments.first()
            val firstLen = first.length
            addAll(dictionary.singles(first), firstLen)
            addAll(dictionary.exact(first), firstLen)
            addAll(dictionary.prefix(first, 20), firstLen)
            if (fuzzyEnabled) {
                // Map each fuzzy candidate back to the number of raw input chars it covers.
                val rest = input.substring(first.length)
                for (alt in FuzzyPinyin.expand(first)) {
                    val entries =
                        dictionary.singles(alt) + dictionary.exact(alt) + dictionary.prefix(alt, 10)
                    for (e in entries) {
                        if (!e.pinyin.startsWith(alt)) continue
                        val suffix = e.pinyin.removePrefix(alt)
                        val matchedLen = when {
                            // candidate keeps typing (e.g. "zhongguo" for input "zongguo")
                            rest.startsWith(suffix) -> first.length + suffix.length
                            // candidate completes the unfinished tail
                            suffix.startsWith(rest) -> input.length
                            else -> null
                        } ?: continue
                        addAll(listOf(e), matchedLen)
                    }
                }
            }

            // simple 2-syllable compose: char1+char2 top combos already in dict;
            // also surface second syllable singles with lower priority via lower matched length
            if (segments.size >= 2 && PinyinSyllables.isValid(segments[0])) {
                val s0 = segments[0]
                val rest = input.substring(s0.length)
                val restPrefix = longestSyllablePrefix(rest) ?: rest.take(PinyinSyllables.MAX_LEN)
                val key = s0 + restPrefix
                if (key.length <= dictionary.maxPinyinLength) {
                    addAll(dictionary.prefix(key, 15), key.length.coerceAtMost(input.length))
                }
            }
        }

        // 4) If still empty, try every valid syllable prefix of input
        if (collected.isEmpty()) {
            for (len in minOf(input.length, PinyinSyllables.MAX_LEN) downTo 1) {
                val sub = input.substring(0, len)
                if (PinyinSyllables.isValid(sub)) {
                    addAll(dictionary.exact(sub), len)
                    addAll(dictionary.singles(sub), len)
                    break
                }
                // incomplete syllable prefix e.g. "zh", "sh"
                addAll(dictionary.prefix(sub, 15), len)
            }
        }

        // 5) Fuzzy full-input variants for short input
        if (fuzzyEnabled && input.length <= 6) {
            val firstSyl = longestSyllablePrefix(input)
            if (firstSyl != null) {
                for (alt in FuzzyPinyin.expand(firstSyl)) {
                    if (alt != firstSyl) {
                        addAll(dictionary.exact(alt), firstSyl.length)
                        addAll(dictionary.singles(alt), firstSyl.length)
                    }
                }
            }
        }

        return collected.values
            .sortedWith(
                compareByDescending<Candidate> { it.matchedLength }
                    .thenByDescending { it.frequency }
                    .thenBy { it.word.length }
            )
            .take(limit)
    }

    /**
     * T9 keypad prediction: matches the typed digit sequence against the
     * digit mapping of every dictionary key (exact + prefix). matchedLength
     * is the number of consumed digits. User frequency boosts apply with the
     * real pinyin of the hit entry.
     */
    fun searchT9(digits: String, limit: Int = 30): List<Candidate> {
        val input = digits.filter { it in '0'..'9' }
        if (input.isEmpty()) return emptyList()

        val collected = LinkedHashMap<String, Candidate>()

        fun addAll(entries: List<DictEntry>, matchedLen: Int) {
            val len = matchedLen.coerceIn(1, input.length)
            for (e in entries) {
                val score = e.frequency + userDictionary.score(e.word, e.pinyin) * 50
                val existing = collected[e.word]
                val shouldReplace = existing == null ||
                    score > existing.frequency ||
                    (score == existing.frequency && len > existing.matchedLength)
                if (shouldReplace) {
                    collected[e.word] = Candidate(e.word, e.pinyin, score, len)
                }
            }
        }

        addAll(dictionary.exactDigits(input), input.length)
        addAll(dictionary.prefixDigits(input, limit), input.length)

        return collected.values
            .sortedWith(
                compareByDescending<Candidate> { it.matchedLength }
                    .thenByDescending { it.frequency }
                    .thenBy { it.word.length }
            )
            .take(limit)
    }

    /**
     * Enumerates EVERY legal pinyin syllable chain the digit string can
     * spell (each keypad digit carries 3-4 letters, so 96226 covers
     * wo'cao / wo'bao / yo'cao / yo'bao). Chains are returned sorted: the
     * strongest chain (the one the whole-sentence composer prefers) first,
     * the rest lexicographically. Used by the T9 board to show all reachable
     * pinyin choices before the word list.
     */
    fun t9SyllableOptions(digits: String, limit: Int = 24): List<String> {
        val input = digits.filter { it in '0'..'9' }
        if (input.isEmpty()) return emptyList()
        val n = input.length
        // positions -> chains ending at that position
        val chainsAt: Array<MutableList<String>> = Array(n + 1) { mutableListOf() }
        chainsAt[0] = mutableListOf("")
        for (i in 0 until n) {
            if (chainsAt[i].isEmpty()) continue
            for (len in 1..T9SyllableIndex.MAX_SYLLABLE_DIGITS) {
                if (i + len > n) break
                val sub = input.substring(i, i + len)
                val syls = T9SyllableIndex.syllablesFor(sub)
                for (s in syls) {
                    for (prefix in chainsAt[i]) {
                        chainsAt[i + len] += if (prefix.isEmpty()) s else "$prefix'$s"
                    }
                }
            }
        }
        val all = chainsAt[n].toMutableList()
        if (all.isEmpty()) return emptyList()
        // Fewer syllables first (wo'cao beats wo'ca'o), then chains whose
        // pinyin spells a dictionary word (卧槽 30000 → wo'cao leads over
        // the wo'bao family), then lexicographic for stability.
        all.sortWith(
            compareBy<String> { it.count { c -> c == '\'' } }
                .thenByDescending { chainScore(it) }
                .thenBy { it }
        )
        return all.distinct().take(limit)
    }

    /**
     * Best dictionary frequency for the exact pinyin of [chain]. Only
     * exact key matches count; a chain that spells no dictionary word
     * scores 0 (wo'bao), keeping true word chains on top.
     */
    private fun chainScore(chain: String): Int =
        runCatching {
            dictionary.exact(chain.replace("'", ""))
                .maxOfOrNull { it.frequency }
                ?: 0
        }.getOrDefault(0)

    /**
     * Words/single chars for each syllable of a locked T9 chain (wo'bao ->
     * 我 + 保/报/包/宝...). Used when the chain itself spells no dictionary
     * word, so the user still gets all per-syllable choices to tap.
     *
     * [Candidate.matchedLength] is the digit prefix consumed on commit:
     * the first syllable keeps its own digit length (my + 226 stays to
     * keep typing 报), any other syllable consumes the WHOLE chain (报
     * commits the full buffer — a wrong partial prefix would delete e.g.
     * "962" and corrupt the remainder).
     */
    fun t9ChainFallbackWords(chain: String, limit: Int = 30): List<Candidate> {
        val sylls = chain.split('\'')
        if (sylls.isEmpty()) return emptyList()
        // chain is a PINYIN chain (wo'bao); its full digit length is the
        // T9 digit count of the whole pinyin (96226 -> 5), not a literal
        // digit count of the chain string (which is 0).
        val fullDigits = T9Map.toDigits(chain.replace("'", "")).length
        val firstDigits = T9Map.toDigits(sylls.first()).length
        val seen = LinkedHashMap<String, Candidate>()
        for (sy in sylls) {
            val matched = if (sy == sylls.first()) firstDigits else fullDigits
            for (e in dictionary.exact(sy)) {
                val prev = seen[e.word]
                if (prev == null || e.frequency > prev.frequency) {
                    seen[e.word] = Candidate(e.word, e.pinyin, e.frequency, matched)
                }
            }
        }
        return seen.values
            .sortedByDescending { it.frequency }
            .take(limit)
    }

    /**
     * Greedy left-to-right segmentation into valid syllables.
     * For incomplete trailing letters, keep them as a remainder prefix.
     */
    fun segment(input: String): List<String> {
        val result = mutableListOf<String>()
        var i = 0
        while (i < input.length) {
            var matched: String? = null
            val max = minOf(PinyinSyllables.MAX_LEN, input.length - i)
            for (len in max downTo 1) {
                val sub = input.substring(i, i + len)
                if (PinyinSyllables.isValid(sub)) {
                    matched = sub
                    break
                }
            }
            if (matched != null) {
                result += matched
                i += matched.length
            } else {
                // incomplete tail: attach remaining as last "syllable" if we already have some
                if (result.isEmpty()) {
                    // take longest prefix that could become a syllable
                    val rest = input.substring(i)
                    result += rest
                } else {
                    result[result.lastIndex] = result.last() + input.substring(i)
                }
                break
            }
        }
        return result
    }

    fun formatComposing(input: String): String {
        if (input.isEmpty()) return ""
        val segs = segment(input)
        return if (segs.isEmpty()) input else segs.joinToString("'")
    }

    private fun longestSyllablePrefix(input: String): String? {
        val max = minOf(PinyinSyllables.MAX_LEN, input.length)
        for (len in max downTo 1) {
            val sub = input.substring(0, len)
            if (PinyinSyllables.isValid(sub)) return sub
        }
        return null
    }
}
