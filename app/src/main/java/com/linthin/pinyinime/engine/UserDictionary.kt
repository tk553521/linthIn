package com.linthin.pinyinime.engine

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/**
 * Learns user word selection frequency and stores it locally.
 *
 * Thread safety: all mutating operations are synchronized on [lock], and a
 * single shared instance is owned by the whole process so a "clear" from the
 * settings screen and the running IME always observe the same map.
 *
 * Debounce: boosts are batched into one write 500 ms after the last change;
 * [flush] (used on shutdown) writes synchronously and cancels the pending job.
 * A generation counter invalidates stale debounced jobs so cleared data can
 * never be resurrected by a previously scheduled write.
 */
class UserDictionary internal constructor(context: Context) : UserScoreLookup {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val freqMap: HashMap<String, Int> = HashMap()
    private val lock = Any()

    private val handler = Handler(Looper.getMainLooper())
    private var pendingPersist: Runnable? = null
    private val generation = AtomicLong(0)

    init {
        val raw = prefs.getString(KEY, "{}") ?: "{}"
        try {
            val json = JSONObject(raw)
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                freqMap[k] = json.optInt(k, 0)
            }
        } catch (_: Exception) {
        }
    }

    fun boost(word: String, pinyin: String = "") {
        val key = if (pinyin.isNotEmpty()) "$pinyin|$word" else word
        synchronized(lock) {
            freqMap[key] = (freqMap[key] ?: 0) + 3
            // also boost bare word
            freqMap[word] = (freqMap[word] ?: 0) + 1
        }
        schedulePersist()
    }

    override fun score(word: String, pinyin: String): Int {
        val key = if (pinyin.isNotEmpty()) "$pinyin|$word" else word
        synchronized(lock) {
            return (freqMap[key] ?: 0) + (freqMap[word] ?: 0)
        }
    }

    /**
     * Clears both memory and persisted data synchronously, and invalidates any
     * pending debounced write so it cannot resurrect old data.
     */
    @SuppressLint("ApplySharedPref")
    fun clear() {
        handler.removeCallbacksAndMessages(null)
        pendingPersist = null
        generation.incrementAndGet()
        synchronized(lock) {
            freqMap.clear()
            // Synchronous commit barrier: nothing old survives after this returns.
            prefs.edit().remove(KEY).commit()
        }
    }

    /** Writes pending changes synchronously and cancels the debounced job. */
    fun flush() {
        handler.removeCallbacksAndMessages(null)
        pendingPersist = null
        val g = generation.get()
        synchronized(lock) {
            // Never write back data that a concurrent clear() already removed.
            if (g == generation.get()) {
                persistLocked()
            }
        }
    }

    private fun schedulePersist() {
        val g = generation.get()
        val job = Runnable {
            synchronized(lock) {
                // Ignore stale jobs scheduled before a clear().
                if (g != generation.get()) return@Runnable
                pendingPersist = null
                persistLocked()
            }
        }
        handler.removeCallbacksAndMessages(null)
        pendingPersist = job
        handler.postDelayed(job, DEBOUNCE_MS)
    }

    @SuppressLint("ApplySharedPref")
    private fun persistLocked() {
        val json = JSONObject()
        // Keep map bounded: keep the top MAX_ENTRIES by frequency.
        val entries = freqMap.entries.sortedByDescending { it.value }.take(MAX_ENTRIES)
        freqMap.clear()
        entries.forEach {
            freqMap[it.key] = it.value
            json.put(it.key, it.value)
        }
        // Synchronous write barrier for flush(); apply() would race a later clear().
        prefs.edit().putString(KEY, json.toString()).commit()
    }

    companion object {
        private const val PREFS = "user_dict"
        private const val KEY = "freq"
        private const val MAX_ENTRIES = 2000
        private const val DEBOUNCE_MS = 500L

        @Volatile
        private var instance: UserDictionary? = null

        /** Process-wide shared instance; keeps only the application context. */
        fun get(context: Context): UserDictionary =
            instance ?: synchronized(this) {
                instance ?: UserDictionary(context.applicationContext)
                    .also { instance = it }
            }
    }
}
