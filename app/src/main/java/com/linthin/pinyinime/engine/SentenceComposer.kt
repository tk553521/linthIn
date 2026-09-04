package com.linthin.pinyinime.engine

import kotlin.math.ln

/**
 * Continuous (whole-sentence) pinyin composition over a word lattice.
 *
 * The input buffer (full pinyin letters, or T9 digits) is treated as a
 * character sequence; dictionary words whose pinyin key — or, on the T9
 * board, whose key mapped to keypad digits — exactly covers
 * `input[i, j)` become lattice edges. A dynamic program over positions
 * finds the best word chain covering the whole buffer, plus the best
 * chain up to every word boundary of that chain, so the candidate bar can
 * offer the full sentence as well as its progressive prefixes.
 *
 * Scoring is additive so the DP stays optimal, but *not* purely in log
 * space: a per-word penalty [WORD_PENALTY] (larger than any realistic
 * `ln(freq)` gain from splitting) makes paths with fewer, more complete
 * dictionary words strictly beat char-by-char splits:
 *
 *     weight(word) = ln(freq' + 1) + WORD_BONUS * (word.length - 1)
 *     path  cost   = Σ weight(word) − WORD_PENALTY * wordCount
 *     freq'        = entry.frequency + userScore(word, pinyin) * 50
 *
 * The per-character bonus [WORD_BONUS] is retained so a longer word wins
 * over a chain of shorter words with equal coverage. T9 digit-space edges
 * additionally take a mismatch penalty per re-divided digit (see
 * [edgeWeight]).
 *
 * Incomplete tails (the user is mid-syllable) are handled with
 * *predictive* edges: a dictionary prefix match over the remaining tail
 * consuming it to the end of input. Predictive edges never take part in
 * the best-path DP; they only extend the best reachable path when the
 * buffer cannot be fully covered yet.
 */
class SentenceComposer(
    private val dictionary: DictionaryLookup,
    private val userScore: UserScoreLookup,
    private val maxWords: Int = MAX_WORDS,
    private val maxEdgeCandidates: Int = MAX_EDGE_CANDIDATES
) {

    /** One lattice edge: covers input[from, end) with a dictionary word. */
    internal data class Edge(
        val from: Int,
        val end: Int,
        val entry: DictEntry,
        val weight: Double
    )

    /** A composed sentence candidate (a chain of dictionary words). */
    data class Sentence(
        val text: String,
        val pinyin: String,
        val score: Double,
        val matchedLength: Int,
        val wordCount: Int
    )

    /**
     * Whole-sentence composition for full-pinyin input. The buffer is
     * segmented on the fly into valid syllable prefixes; dictionary words
     * are matched against accumulated syllable strings.
     */
    fun composePinyin(raw: String, limit: Int = DEFAULT_LIMIT): List<Sentence> {
        val input = raw.lowercase().filter { it in 'a'..'z' }
        if (input.isEmpty()) return emptyList()

        val edges = buildPinyinEdges(input)
        return compose(input, edges, limit) { tail ->
            dictionary.prefix(tail, maxEdgeCandidates)
        }
    }

    /**
     * Whole-sentence composition for T9 digit input. Dictionary keys are
     * matched through their keypad digit sequences.
     */
    fun composeT9(digits: String, limit: Int = DEFAULT_LIMIT): List<Sentence> {
        val input = digits.filter { it in '0'..'9' }
        if (input.isEmpty()) return emptyList()

        val edges = buildT9Edges(input)
        return compose(input, edges, limit) { tail ->
            dictionary.prefixDigits(tail, maxEdgeCandidates)
        }
    }

    // ------------------------------------------------------------------
    // Edge construction
    // ------------------------------------------------------------------

    private fun buildPinyinEdges(input: String): Array<MutableList<Edge>> {
        val edges = Array(input.length + 1) { mutableListOf<Edge>() }
        val maxKey = dictionary.maxPinyinLength
        for (i in input.indices) {
            val acc = StringBuilder()
            var j = i
            while (j < input.length && acc.length < maxKey) {
                val syllable = longestSyllablePrefix(input, j) ?: break
                acc.append(syllable)
                j += syllable.length
                if (acc.length > maxKey) break
                addExactEdges(edges[i], input, i, j, acc.toString()) { it.pinyin }
            }
        }
        return edges
    }

    private fun buildT9Edges(input: String): Array<MutableList<Edge>> {
        val edges = Array(input.length + 1) { mutableListOf<Edge>() }
        val maxKey = dictionary.maxDigitLength
        for (i in input.indices) {
            val acc = StringBuilder()
            var j = i
            while (j < input.length && acc.length < maxKey) {
                acc.append(input[j])
                j++
                if (acc.length > maxKey) break
                addExactEdges(edges[i], input, i, j, acc.toString()) { it.pinyin }
            }
        }
        return edges
    }

    /**
     * Adds DP edges for dictionary entries whose key (pinyin or digits)
     * equals [key], covering input[from, to). Entries are capped to the
     * strongest [maxEdgeCandidates] per span to bound the lattice.
     */
    private fun addExactEdges(
        into: MutableList<Edge>,
        input: String,
        from: Int,
        to: Int,
        key: String,
        digitsOf: (DictEntry) -> String
    ) {
        val entries = if (key.first() in '0'..'9' && input[from] in '0'..'9') {
            dictionary.exactDigits(key)
        } else {
            dictionary.exact(key)
        }
        if (entries.isEmpty()) return
        val top = entries.asSequence()
            .sortedByDescending { edgeWeight(it, input, from, to) }
            .take(maxEdgeCandidates)
        for (e in top) {
            into += Edge(from, to, e, edgeWeight(e, input, from, to))
        }
    }

    // ------------------------------------------------------------------
    // Dynamic program
    // ------------------------------------------------------------------

    /**
     * Runs the best-path DP over [edges] and assembles the candidate
     * sentences: the best full cover (if any), the progressive prefixes of
     * the anchor path, and — when the buffer cannot be fully covered — the
     * best partial path extended by one predictive [tailLookup] edge.
     */
    private fun compose(
        input: String,
        edges: Array<MutableList<Edge>>,
        limit: Int,
        tailLookup: (String) -> List<DictEntry>
    ): List<Sentence> {
        val n = input.length
        // best[pos][words] = best total weight ending exactly at pos using
        // `words` words; NEGATIVE_INFINITY means unreachable (scores may be
        // negative because of the per-word penalty). back stores the chain.
        val best = Array(n + 1) { DoubleArray(maxWords + 1) { Double.NEGATIVE_INFINITY } }
        val back = Array(n + 1) { arrayOfNulls<Edge>(maxWords + 1) }
        val prevPos = Array(n + 1) { IntArray(maxWords + 1) { -1 } }
        best[0][0] = 0.0

        for (pos in 0 until n) {
            for (k in 0..maxWords) {
                val w = best[pos][k]
                if (w.isInfinite()) continue
                for (e in edges[pos]) {
                    val nk = k + 1
                    if (nk > maxWords) continue
                    // Per-word penalty: fewer, more complete words win.
                    val cand = w + e.weight - WORD_PENALTY
                    if (cand > best[e.end][nk]) {
                        best[e.end][nk] = cand
                        back[e.end][nk] = e
                        prevPos[e.end][nk] = pos
                    }
                }
            }
        }

        val results = LinkedHashMap<String, Sentence>()

        // Full cover: pick the best word count at n.
        var fullK = -1
        var fullW = Double.NEGATIVE_INFINITY
        for (k in 0..maxWords) {
            if (best[n][k] > fullW) {
                fullW = best[n][k]
                fullK = k
            }
        }

        // Anchor = the path the progressive prefixes are derived from:
        // the best full cover, or (when the buffer is not yet fully
        // coverable) the best partial path.
        val fullCover = fullK > 0
        val anchorPos = if (fullCover) n else bestPartialPos(best, n)
        val anchorK = if (anchorPos in 0..n) bestPartialK(best, anchorPos) else -1
        if (anchorK > 0 && !best[anchorPos][anchorK].isInfinite()) {
            // The anchor path itself, consuming everything it covers.
            addPath(results, input, anchorPos, anchorK, best, back, prevPos,
                matchedLength = anchorPos)

            // Progressive prefixes: every word boundary along the anchor.
            var pos = anchorPos
            var k = anchorK
            while (k > 0) {
                val e = back[pos][k] ?: break
                val start = prevPos[pos][k]
                if (start > 0 && !best[start][k - 1].isInfinite()) {
                    addPath(results, input, start, k - 1, best, back, prevPos,
                        matchedLength = start)
                }
                pos = start
                k -= 1
            }
        }

        // Incomplete buffer: extend the best partial path with one
        // predictive edge over the remaining characters.
        if (!fullCover && anchorPos in 1 until n) {
            val tail = input.substring(anchorPos)
            val predictive = tailLookup(tail)
                .filter { tailKeyMatches(it, input, anchorPos) }
                .maxByOrNull { weightOf(it) }
            if (predictive != null) {
                val base = buildPathText(input, anchorPos, anchorK, best, back, prevPos)
                if (base != null) {
                    val text = base.text + predictive.word
                    val pinyin = if (base.pinyin.isEmpty()) {
                        predictive.pinyin
                    } else {
                        base.pinyin + "'" + predictive.pinyin
                    }
                    val existing = results[text]
                    if (existing == null || existing.matchedLength < n) {
                        results[text] = Sentence(
                            text = text,
                            pinyin = pinyin,
                            score = base.score + weightOf(predictive) - WORD_PENALTY,
                            matchedLength = n,
                            wordCount = base.wordCount + 1
                        )
                    }
                }
            }
        }

        return results.values
            .sortedWith(
                compareByDescending<Sentence> { it.matchedLength }
                    .thenByDescending { it.score }
                    .thenBy { it.wordCount }
                    .thenBy { it.pinyin }
            )
            .take(limit)
    }

    /**
     * Best partial anchor: the LONGEST reachable position (any word count).
     * Length wins over weight because every complete syllable the user
     * typed so far is deliberate input; the predictive tail then only
     * covers the genuinely unfinished part.
     */
    private fun bestPartialPos(best: Array<DoubleArray>, n: Int): Int {
        for (p in n downTo 1) {
            val k = bestPartialK(best, p)
            if (k > 0 && !best[p][k].isInfinite()) return p
        }
        return -1
    }

    private fun bestPartialK(best: Array<DoubleArray>, pos: Int): Int {
        if (pos < 0 || pos >= best.size) return -1
        var bestK = -1
        var bestW = Double.NEGATIVE_INFINITY
        for (k in 0..maxWords) {
            if (best[pos][k] > bestW) {
                bestW = best[pos][k]
                bestK = k
            }
        }
        return bestK
    }

    /** Registers the best chain ending at (pos, k) as a candidate. */
    private fun addPath(
        results: LinkedHashMap<String, Sentence>,
        input: String,
        pos: Int,
        k: Int,
        best: Array<DoubleArray>,
        back: Array<Array<Edge?>>,
        prevPos: Array<IntArray>,
        matchedLength: Int
    ) {
        val path = buildPathText(input, pos, k, best, back, prevPos) ?: return
        // Keep the strongest occurrence of the same text.
        val existing = results[path.text]
        if (existing == null || path.score > existing.score) {
            results[path.text] = path.copy(matchedLength = matchedLength)
        }
    }

    /** Reconstructs the best chain ending at (pos, k) from backpointers. */
    private fun buildPathText(
        input: String,
        pos: Int,
        k: Int,
        best: Array<DoubleArray>,
        back: Array<Array<Edge?>>,
        prevPos: Array<IntArray>
    ): Sentence? {
        if (k <= 0 || pos <= 0 || best[pos][k].isInfinite()) return null
        val words = ArrayList<DictEntry>(k)
        var p = pos
        var kk = k
        while (kk > 0) {
            val e = back[p][kk] ?: return null
            words += e.entry
            p = prevPos[p][kk]
            if (p < 0) return null
            kk -= 1
        }
        if (p != 0) return null
        words.reverse()
        val text = words.joinToString("") { it.word }
        val pinyin = words.joinToString("'") { it.pinyin }
        return Sentence(
            text = text,
            pinyin = pinyin,
            score = best[pos][k],
            matchedLength = pos,
            wordCount = k
        )
    }

    /**
     * A predictive entry may only be used when its key actually covers the
     * remaining input — otherwise `prefix` matches could shorten or
     * overshoot the typed tail.
     */
    private fun tailKeyMatches(entry: DictEntry, input: String, from: Int): Boolean {
        val tail = input.substring(from)
        val key = if (input[from] in '0'..'9') {
            T9Map.toDigits(entry.pinyin)
        } else {
            entry.pinyin
        }
        return key.startsWith(tail)
    }

    private fun longestSyllablePrefix(input: String, from: Int): String? {
        val max = minOf(PinyinSyllables.MAX_LEN, input.length - from)
        for (len in max downTo 1) {
            val sub = input.substring(from, from + len)
            if (PinyinSyllables.isValid(sub)) return sub
        }
        return null
    }

    private fun weightOf(entry: DictEntry): Double {
        val boosted = entry.frequency + userScore.score(entry.word, entry.pinyin) * 50
        return ln((boosted + 1).toDouble()) + WORD_BONUS * (entry.word.length - 1)
    }

    /**
     * On the T9 board several syllables share one digit sequence (the
     * keypad digit for a longer syllable always starts with the digit of
     * each prefix of that syllable — e.g. 音 yin=946 is a digit-prefix of
     * 中 zhong=94664), so an edge may cover only part of what the user
     * actually typed on that syllable. Such digit-prefix mismatches are
     * scored as suspect: they subtract a per-character penalty so that a
     * real dictionary word (中国, exact 8 digits) beats the pseudo split
     * 音|你|国 (exact over a 3/2/3-digit re-division). Full-pinyin edges
     * are always exact syllable alignments and take no penalty.
     */
    private fun edgeWeight(entry: DictEntry, input: String, from: Int, to: Int): Double {
        val w = weightOf(entry)
        if (input[from] !in '0'..'9') return w
        val typed = input.substring(from, to)
        val digits = T9Map.toDigits(entry.pinyin)
        if (digits == typed) return w
        // Digit-prefix match (digits longer than the span) or digit
        // containment mismatch: penalize per mismatched digit.
        val overlap = minOf(digits.length, typed.length)
        val mismatch = (maxOf(digits.length, typed.length) - overlap)
            .coerceAtLeast(if (typed.startsWith(digits) || digits.startsWith(typed)) 0 else 1)
        return w - DIGIT_MISMATCH_PENALTY * mismatch
    }

    companion object {
        /** Upper bound on words in one composed sentence. */
        const val MAX_WORDS = 8

        /** Per-word penalty: paths with fewer, more complete words win. */
        const val WORD_PENALTY = 12.0

        /** Per-character bonus favouring existing multi-char dictionary words. */
        const val WORD_BONUS = 5.0

        /** Penalty per mismatched digit on suspect T9 re-division edges. */
        const val DIGIT_MISMATCH_PENALTY = 3.0

        /** Default number of sentence candidates returned. */
        const val DEFAULT_LIMIT = 8

        private const val MAX_EDGE_CANDIDATES = 10
    }
}
