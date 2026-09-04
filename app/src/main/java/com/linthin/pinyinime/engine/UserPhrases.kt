package com.linthin.pinyinime.engine

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/**
 * Android wrapper around the pure-JVM [UserPhraseCore]: persistence into
 * SharedPreferences (same generation/barrier discipline as
 * [UserDictionary]) and process-wide sharing.
 *
 * Thread safety: all state lives inside [core], which synchronizes every
 * accessor. Persistence is debounced 500 ms; [flush] writes synchronously;
 * a generation counter prevents a stale debounced write from resurrecting
 * data removed by [clear].
 */
class UserPhrases internal constructor(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val core = UserPhraseCore()
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val generation = AtomicLong(0)

    init {
        try {
            val raw = prefs.getString(KEY, null)
            if (raw != null) {
            val json = JSONObject(raw)
            val phrases = LinkedHashMap<String, Map<String, Int>>()
            val phrasesJson = json.optJSONObject(PHRASES) ?: JSONObject()
            for (digits in phrasesJson.keys()) {
                val bucketJson = phrasesJson.optJSONObject(digits) ?: continue
                val bucket = LinkedHashMap<String, Int>()
                for (key in bucketJson.keys()) {
                    bucket[key] = bucketJson.optInt(key, 0)
                }
                phrases[digits] = bucket
            }
            val keysJson = json.optJSONObject(KEY_WEIGHTS) ?: JSONObject()
            val keyWeights = LinkedHashMap<String, Int>()
            for (digits in keysJson.keys()) {
                keyWeights[digits] = keysJson.optInt(digits, 0)
            }
            core.restore(phrases, keyWeights)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load user phrases", e)
        }
    }

    /** Memorizes a committed sentence under its digit sequence. */
    fun learn(digits: String, pinyin: String, text: String) = core.learn(digits, pinyin, text)

    /** Ranked remembered sentences for [digits], best first. */
    fun lookup(digits: String, limit: Int = 5) = core.lookup(digits, limit)

    /** How strongly [digits] itself was learned as a sentence key. */
    fun keyWeight(digits: String): Int = core.keyWeight(digits)

    /** Schedules a debounced persistence run. */
    fun schedulePersist() {
        if (!core.isDirty()) return
        val g = generation.get()
        val job = Runnable {
            if (g != generation.get()) return@Runnable
            persistNow(g)
        }
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(job, DEBOUNCE_MS)
    }

    /** Writes pending changes synchronously; cancels the pending debounced job. */
    fun flush() {
        handler.removeCallbacksAndMessages(null)
        persistNow(generation.get())
    }

    /** Clears memory and persisted data synchronously (settings screen). */
    fun clear() {
        handler.removeCallbacksAndMessages(null)
        generation.incrementAndGet()
        core.clear()
        prefs.edit().remove(KEY).commit()
    }

    private fun persistNow(g: Long) {
        if (g != generation.get()) return
        try {
            val snap = core.snapshot()
            val root = JSONObject()
            val phrasesJson = JSONObject()
            for ((digits, bucket) in snap.phrases) {
                val bucketJson = JSONObject()
                for ((key, weight) in bucket) bucketJson.put(key, weight)
                phrasesJson.put(digits, bucketJson)
            }
            root.put(PHRASES, phrasesJson)
            val keysJson = JSONObject()
            for ((digits, weight) in snap.keyWeights) keysJson.put(digits, weight)
            root.put(KEY_WEIGHTS, keysJson)
            prefs.edit().putString(KEY, root.toString()).commit()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to persist user phrases", e)
        }
    }

    companion object {
        private const val TAG = "UserPhrases"
        private const val PREFS = "user_phrases"
        private const val KEY = "data"
        private const val PHRASES = "phrases"
        private const val KEY_WEIGHTS = "keyWeights"
        private const val DEBOUNCE_MS = 500L

        @Volatile
        private var instance: UserPhrases? = null

        /** Process-wide shared instance; keeps only the application context. */
        fun get(context: Context): UserPhrases =
            instance ?: synchronized(this) {
                instance ?: UserPhrases(context.applicationContext)
                    .also { instance = it }
            }
    }
}
