package com.linthin.pinyinime.engine

/**
 * User phrase memory, pure JVM (no Android imports) so it is unit-testable.
 *
 * Stores sentences the user actually committed, keyed by the digit sequence
 * that produced them (T9 board) or by the digits derived from the typed
 * pinyin (letter board). Two retrieval paths:
 *
 *  - [lookup]: exact key match, ranked by weight — feeds sentence
 *    candidates so a remembered sentence comes back first next time.
 *  - [keyWeight]: how strongly this exact digit sequence was learned —
 *    used as a weight bonus when the whole buffer exactly equals a
 *    learned sentence.
 *
 * Weights decay by half on each re-learn of the same sentence, so fresh
 * usage outranks stale history while the cap [maxEntries] bounds memory.
 */
class UserPhraseCore(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxPhraseChars: Int = MAX_PHRASE_CHARS,
    private val maxPhraseDigits: Int = MAX_PHRASE_DIGITS
) {

    /** A remembered sentence. */
    data class UserPhrase(
        val text: String,
        val pinyin: String,
        val digits: String,
        val weight: Int
    )

    /** digits -> ("pinyin|text" -> weight). */
    private val buckets = HashMap<String, LinkedHashMap<String, Int>>()

    /** digits -> raw key weight (sentence itself learned as a key). */
    private val keyWeights = HashMap<String, Int>()

    private var dirty = false

    /** Number of stored (digits, sentence) pairs. */
    val size: Int get() = buckets.values.sumOf { it.size }

    fun learn(digits: String, pinyin: String, text: String) {
        if (!isValidKey(digits) || !isValidPhrase(pinyin, text)) return
        val key = "$pinyin|$text"
        synchronized(this) {
            val bucket = buckets.getOrPut(digits) { LinkedHashMap() }
            // Half-life decay: rewrite = old/2 + base, so recent use wins.
            val next = ((bucket[key] ?: 0) / 2 + LEARN_BASE).coerceAtMost(MAX_WEIGHT)
            bucket[key] = next
            keyWeights[digits] = (((keyWeights[digits] ?: 0) / 2 + LEARN_BASE)
                .coerceAtMost(MAX_WEIGHT))
            dirty = true
            evictIfNeeded(digits, bucket)
            evictKeyWeights(digits)
        }
    }

    /** Ranked remembered sentences for an exact digit key (best first). */
    fun lookup(digits: String, limit: Int = DEFAULT_LOOKUP_LIMIT): List<UserPhrase> {
        if (!isValidKey(digits)) return emptyList()
        synchronized(this) {
            val bucket = buckets[digits] ?: return emptyList()
            return bucket.entries.asSequence()
                .map { (key, weight) ->
                    val sep = key.indexOf('|')
                    if (sep <= 0) return@map null
                    val pinyin = key.substring(0, sep)
                    val text = key.substring(sep + 1)
                    if (text.isEmpty()) null else UserPhrase(text, pinyin, digits, weight)
                }
                .filterNotNull()
                .sortedWith(compareByDescending<UserPhrase> { it.weight }.thenBy { it.text })
                .take(limit)
                .toList()
        }
    }

    /** Raw key weight: how strongly this digit sequence was learned. */
    fun keyWeight(digits: String): Int {
        if (!isValidKey(digits)) return 0
        synchronized(this) {
            return keyWeights[digits] ?: 0
        }
    }

    fun isDirty(): Boolean = synchronized(this) { dirty }

    /** Deterministic snapshot for persistence (top entries only). */
    fun snapshot(): Snapshot {
        synchronized(this) {
            dirty = false
            val phraseEntries = LinkedHashMap<String, LinkedHashMap<String, Int>>()
            for ((digits, bucket) in buckets) {
                val ranked = bucket.entries
                    .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                    .take(maxEntries.coerceAtLeast(1))
                    .toList()
                if (ranked.isEmpty()) continue
                val out = LinkedHashMap<String, Int>()
                for ((k, v) in ranked) out[k] = v
                phraseEntries[digits] = out
            }
            val keys = keyWeights.entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(maxEntries)
                .toList()
            val keyOut = LinkedHashMap<String, Int>()
            for ((k, v) in keys) keyOut[k] = v
            return Snapshot(phraseEntries, keyOut)
        }
    }

    data class Snapshot(
        val phrases: Map<String, Map<String, Int>>,
        val keyWeights: Map<String, Int>
    )

    /** Restores a snapshot (e.g. from persisted JSON), applying limits. */
    fun restore(phrases: Map<String, Map<String, Int>>, keyWeights: Map<String, Int>) {
        synchronized(this) {
            buckets.clear()
            this.keyWeights.clear()
            for ((digits, bucket) in phrases) {
                if (!isValidKey(digits)) continue
                val out = LinkedHashMap<String, Int>()
                for ((key, weight) in bucket.entries.sortedByDescending { it.value }.take(maxEntries)) {
                    val sep = key.indexOf('|')
                    if (sep <= 0) continue
                    val pinyin = key.substring(0, sep)
                    val text = key.substring(sep + 1)
                    if (!isValidPhrase(pinyin, text)) continue
                    out[key] = weight.coerceIn(1, MAX_WEIGHT)
                }
                if (out.isNotEmpty()) {
                    buckets[digits] = out
                    evictIfNeeded(digits, out)
                }
            }
            for ((digits, weight) in keyWeights.entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(maxEntries * 4)
            ) {
                if (isValidKey(digits)) {
                    this.keyWeights[digits] = weight.coerceIn(1, MAX_WEIGHT)
                }
            }
            // Loading persisted data is not a change: no write-back until
            // the next learn() marks the store dirty.
            dirty = false
        }
    }

    fun clear() {
        synchronized(this) {
            buckets.clear()
            keyWeights.clear()
            dirty = false
        }
    }

    private fun evictIfNeeded(digits: String, bucket: LinkedHashMap<String, Int>) {
        val cap = maxEntries.coerceAtLeast(1)
        // Also bound buckets that are not the top users of memory.
        while (bucket.size > cap) {
            val weakest = bucket.entries.minWithOrNull(
                compareBy<Map.Entry<String, Int>> { it.value }.thenBy { it.key }
            ) ?: break
            bucket.remove(weakest.key)
        }
        if (buckets.size > cap * 4) {
            // Too many distinct digit keys: drop the weakest bucket heads.
            val order = buckets.entries.sortedWith(
                compareBy<Map.Entry<String, LinkedHashMap<String, Int>>> { it.value.values.maxOrNull() ?: 0 }
                    .thenBy { it.key }
            )
            for (e in order) {
                if (buckets.size <= cap * 4) break
                if (e.key != digits) buckets.remove(e.key)
            }
        }
    }

    /** RAM bound for keyWeights: mirrors the bucket-head cap. */
    private fun evictKeyWeights(digits: String) {
        val cap = maxEntries.coerceAtLeast(1) * 4
        if (keyWeights.size <= cap) return
        val order = keyWeights.entries.sortedWith(
            compareBy<Map.Entry<String, Int>> { it.value }.thenBy { it.key }
        )
        for (e in order) {
            if (keyWeights.size <= cap) break
            if (e.key != digits) keyWeights.remove(e.key)
        }
    }

    private fun isValidKey(digits: String): Boolean =
        digits.length in MIN_KEY_DIGITS..maxPhraseDigits && digits.all { it in '0'..'9' }

    private fun isValidPhrase(pinyin: String, text: String): Boolean =
        text.isNotEmpty() &&
            text.length <= maxPhraseChars &&
            pinyin.isNotEmpty() &&
            pinyin.length <= maxPhraseDigits &&
            pinyin.all { it in 'a'..'z' } &&
            text.all { it != '|' }

    companion object {
        /** Default cap on stored sentences per digit key / in snapshots. */
        const val DEFAULT_MAX_ENTRIES = 200

        /** Longest memorized sentence (characters). */
        const val MAX_PHRASE_CHARS = 12

        /** Longest digit key / pinyin key accepted. */
        const val MAX_PHRASE_DIGITS = 24

        /** Minimum digit key length (single chars stay with the word engine). */
        const val MIN_KEY_DIGITS = 2

        /** Base weight added on each learn (after halving the old value). */
        const val LEARN_BASE = 5

        /** Weight cap. */
        const val MAX_WEIGHT = 400

        /** Default lookup result count. */
        const val DEFAULT_LOOKUP_LIMIT = 5
    }
}
