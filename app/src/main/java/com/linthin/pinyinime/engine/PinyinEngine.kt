package com.linthin.pinyinime.engine

import java.util.PriorityQueue
import kotlin.math.ln

/** Dictionary-backed full-pinyin and T9 decoding, with prefix completion. */
class PinyinEngine(
    private val dictionary: DictionaryLookup,
    private val userDictionary: UserScoreLookup
) {

    @Volatile
    var fuzzyEnabled: Boolean = false

    private val charactersBySyllable = HashMap<String, Set<String>>()

    fun search(raw: String, limit: Int = 30): List<Candidate> {
        val input = PinyinNormalizer.normalizeLetters(raw)
        if (input.isEmpty() || limit <= 0) return emptyList()
        val collected = CandidateCollector(input.length, continuableTails(input))

        fun collect(spelling: String, fuzzyPrefixLength: Int = 0, rawPrefixLength: Int = 0) {
            val fuzzy = fuzzyPrefixLength > 0
            fun consumed(length: Int): Int = length - fuzzyPrefixLength + rawPrefixLength

            // Dictionary keys, rather than one greedy syllable split, determine
            // word boundaries. nan'guo must remain reachable in "nanguole" even
            // though "nang" is also a legal syllable.
            for (length in maxOf(1, fuzzyPrefixLength)..minOf(spelling.length, dictionary.maxPinyinLength)) {
                collected.addAll(
                    dictionary.exact(spelling.substring(0, length)),
                    consumed(length), exact = true, fuzzy = fuzzy
                )
            }
            if (spelling.length <= dictionary.maxPinyinLength) {
                for (entry in dictionary.prefix(spelling, limit)) {
                    collected.addAll(
                        listOf(entry), input.length,
                        exact = entry.pinyin == spelling, fuzzy = fuzzy
                    )
                }
            }
        }

        collect(input)
        if (fuzzyEnabled) {
            val first = longestSyllablePrefix(input)
            if (first != null) {
                for (alternative in FuzzyPinyin.expand(first)) {
                    if (alternative == first) continue
                    collect(alternative + input.substring(first.length), alternative.length, first.length)
                }
            }
        }
        return collected.results(limit)
    }

    /** T9 words may consume any exact dictionary prefix of the digit buffer. */
    fun searchT9(digits: String, limit: Int = 30): List<Candidate> {
        val input = digits.filter { it in '0'..'9' }
        if (input.isEmpty() || limit <= 0) return emptyList()
        val collected = CandidateCollector(input.length)
        for (length in 1..minOf(input.length, dictionary.maxDigitLength)) {
            collected.addAll(dictionary.exactDigits(input.substring(0, length)), length, exact = true)
        }
        if (input.length <= dictionary.maxDigitLength) {
            for (entry in dictionary.prefixDigits(input, limit)) {
                collected.addAll(
                    listOf(entry), input.length,
                    exact = T9Map.toDigits(entry.pinyin) == input
                )
            }
        }
        return collected.results(limit)
    }

    /**
     * Decode a selected syllable chain directly, before any candidate limit.
     * Only words covering complete syllables at the START of the chain are
     * offered. For wo'bao, choosing 我 consumes 96 and leaves 226 for 包/报.
     */
    fun searchT9Chain(digits: String, chain: String, limit: Int = 30): List<Candidate> {
        val input = digits.filter { it in '0'..'9' }
        val syllables = chain.split('\'').map { PinyinNormalizer.normalizeLetters(it) }
        if (input.isEmpty() || limit <= 0 || syllables.any { it.isEmpty() }) return emptyList()
        val spelling = syllables.joinToString("")
        if (T9Map.toDigits(spelling) != input) return emptyList()

        val collected = CandidateCollector(input.length)
        val prefix = StringBuilder()
        for ((index, syllable) in syllables.withIndex()) {
            prefix.append(syllable)
            if (prefix.length > dictionary.maxPinyinLength) break
            // Flattened keys alone lose boundaries: wa'nan must not accept
            // wan'an (晚安), even though both contain two characters.
            val entries = dictionary.exact(prefix.toString()).filter {
                matchesSyllables(it.word, syllables.take(index + 1))
            }
            collected.addAll(entries, prefix.length, exact = true)
        }
        return collected.results(limit)
    }

    /** All candidate layers must respect the exact syllables selected in T9. */
    fun matchesSyllableChain(word: String, chain: String): Boolean =
        matchesSyllables(word, chain.split('\'').map(PinyinNormalizer::normalizeLetters))

    private fun matchesSyllables(word: String, syllables: List<String>): Boolean {
        if (syllables.any { it.isEmpty() } || word.codePointCount(0, word.length) != syllables.size) return false
        var offset = 0
        for (syllable in syllables) {
            val codePoint = word.codePointAt(offset)
            val character = String(Character.toChars(codePoint))
            val choices = charactersBySyllable.getOrPut(syllable) {
                dictionary.singles(syllable).mapTo(HashSet()) { it.word }
            }
            if (character !in choices) return false
            offset += Character.charCount(codePoint)
        }
        return true
    }

    private data class RankedCandidate(
        val candidate: Candidate,
        val exact: Boolean,
        val fuzzy: Boolean,
        val usableTail: Boolean
    )

    private val candidateOrder = compareByDescending<RankedCandidate> { it.usableTail }
        .thenByDescending { it.candidate.matchedLength }
        .thenByDescending { it.exact }
        .thenBy { it.fuzzy }
        .thenByDescending { it.candidate.frequency }
        .thenBy { it.candidate.word.codePointCount(0, it.candidate.word.length) }
        .thenBy { it.candidate.pinyin }
        .thenBy { it.candidate.word }

    private inner class CandidateCollector(
        private val inputLength: Int,
        private val usableTails: BooleanArray? = null
    ) {
        private val byWord = LinkedHashMap<String, RankedCandidate>()

        fun addAll(entries: List<DictEntry>, matchedLength: Int, exact: Boolean, fuzzy: Boolean = false) {
            if (matchedLength !in 1..inputLength) return
            for (entry in entries) {
                val boosted = (entry.frequency.toLong() + userDictionary.score(entry.word, entry.pinyin).toLong() * 50)
                    .coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
                val ranked = RankedCandidate(
                    Candidate(entry.word, entry.pinyin, boosted, matchedLength), exact, fuzzy,
                    usableTails?.get(matchedLength) ?: true
                )
                val existing = byWord[entry.word]
                if (existing == null || candidateOrder.compare(ranked, existing) < 0) {
                    byWord[entry.word] = ranked
                }
            }
        }

        fun results(limit: Int): List<Candidate> = byWord.values
            .sortedWith(candidateOrder)
            .take(limit)
            .map { it.candidate }
    }

    /**
     * A longer prefix must not steal the next syllable's initial: xing + uan
     * should rank below xin + guan. Keep unfinished final syllables usable,
     * and retain invalid-tail candidates as fallbacks rather than hiding them.
     */
    private fun continuableTails(input: String): BooleanArray {
        val usable = BooleanArray(input.length + 1)
        usable[input.length] = true
        for (start in input.indices.reversed()) {
            for (length in 1..minOf(PinyinSyllables.MAX_LEN, input.length - start)) {
                val end = start + length
                val syllable = input.substring(start, end)
                if ((PinyinSyllables.isValid(syllable) && usable[end]) ||
                    (end == input.length && syllable in SYLLABLE_PREFIXES)) {
                    usable[start] = true
                    break
                }
            }
        }
        return usable
    }

    /**
     * A bounded set of legal T9 syllable chains. Each digit position retains
     * at most [MAX_CHAIN_BEAM] states; the limit is enforced while expanding,
     * rather than after enumerating an exponential number of complete chains.
     */
    fun t9SyllableOptions(digits: String, limit: Int = 24): List<String> {
        val input = digits.filter { it in '0'..'9' }
        if (input.isEmpty() || limit <= 0 || input.any { it !in '2'..'9' }) return emptyList()
        data class Chain(val text: String, val spelling: String, val count: Int, val wordFrequency: Int, val syllableScore: Double)

        val frequencyCache = HashMap<String, Int>()
        fun frequency(spelling: String): Int = frequencyCache.getOrPut(spelling) {
            if (spelling.length > dictionary.maxPinyinLength) 0
            else dictionary.exact(spelling).maxOfOrNull { it.frequency } ?: 0
        }
        val order = compareBy<Chain> { it.count }
            .thenByDescending { it.wordFrequency }
            .thenByDescending { it.syllableScore }
            .thenBy { it.text }
        val beamWidth = (limit.coerceAtMost(MAX_CHAIN_BEAM / 4) * 4).coerceAtLeast(32)
        val chainsAt = Array(input.length + 1) { PriorityQueue(beamWidth, order.reversed()) }
        chainsAt[0].add(Chain("", "", 0, 0, 0.0))

        for (position in input.indices) {
            val prefixes = chainsAt[position]
            if (prefixes.isEmpty()) continue
            for (length in 1..minOf(T9SyllableIndex.MAX_SYLLABLE_DIGITS, input.length - position)) {
                val syllables = T9SyllableIndex.syllablesFor(input.substring(position, position + length))
                    .map { PinyinNormalizer.normalizeLetters(it) }.distinct()
                val destination = chainsAt[position + length]
                for (syllable in syllables) {
                    val syllableWeight = ln(frequency(syllable).coerceAtLeast(0) + 1.0)
                    for (prefix in prefixes) {
                        val spelling = prefix.spelling + syllable
                        val next = Chain(
                            if (prefix.text.isEmpty()) syllable else "${prefix.text}'$syllable",
                            spelling, prefix.count + 1, frequency(spelling), prefix.syllableScore + syllableWeight
                        )
                        if (destination.size < beamWidth) destination.add(next)
                        else if (order.compare(next, destination.peek()) < 0) {
                            destination.poll()
                            destination.add(next)
                        }
                    }
                }
            }
            prefixes.clear()
        }
        return chainsAt[input.length].sortedWith(order).map { it.text }.distinct().take(limit)
    }

    /** First-syllable character choices; a later syllable cannot skip typed input. */
    fun t9ChainFallbackWords(chain: String, limit: Int = 30): List<Candidate> {
        val first = PinyinNormalizer.normalizeLetters(chain.substringBefore('\''))
        if (first.isEmpty() || limit <= 0) return emptyList()
        val collected = CandidateCollector(first.length)
        collected.addAll(dictionary.singles(first), first.length, exact = true)
        return collected.results(limit)
    }

    /**
     * Prefer a complete syllable split, then the longest readable prefix.
     * Greedy longest-syllable matching alone strands tails such as qun'ian.
     */
    fun segment(input: String): List<String> {
        if (input.isEmpty()) return emptyList()
        val paths = arrayOfNulls<List<String>>(input.length + 1)
        paths[0] = emptyList()
        for (position in input.indices) {
            val prefix = paths[position] ?: continue
            for (length in minOf(PinyinSyllables.MAX_LEN, input.length - position) downTo 1) {
                val syllable = input.substring(position, position + length)
                if (!PinyinSyllables.isValid(syllable)) continue
                val end = position + length
                val candidate = prefix + syllable
                val existing = paths[end]
                if (existing == null || candidate.size < existing.size ||
                    (candidate.size == existing.size && prefersLongerFirst(candidate, existing))) {
                    paths[end] = candidate
                }
            }
        }
        for (end in input.length downTo 1) {
            val path = paths[end] ?: continue
            return if (end == input.length) path else path + input.substring(end)
        }
        return listOf(input)
    }

    private fun prefersLongerFirst(left: List<String>, right: List<String>): Boolean {
        for (index in left.indices) {
            if (left[index].length != right[index].length) return left[index].length > right[index].length
        }
        return false
    }

    fun formatComposing(input: String): String = segment(input).joinToString("'")

    private fun longestSyllablePrefix(input: String): String? {
        for (length in minOf(PinyinSyllables.MAX_LEN, input.length) downTo 1) {
            val sub = input.substring(0, length)
            if (PinyinSyllables.isValid(sub)) return sub
        }
        return null
    }

    companion object {
        private const val MAX_CHAIN_BEAM = 256
        private val SYLLABLE_PREFIXES = PinyinSyllables.ALL.flatMap { syllable ->
            (1..syllable.length).map { syllable.take(it) }
        }.toSet()
    }
}
