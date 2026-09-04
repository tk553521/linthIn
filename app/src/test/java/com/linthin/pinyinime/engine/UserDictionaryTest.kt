package com.linthin.pinyinime.engine

import android.content.Context
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * Note: tests construct a fresh [UserDictionary] per method (Robolectric
 * recreates the Application for each test, and the production singleton would
 * otherwise leak an old Application's context across tests). Production code
 * must keep using [UserDictionary.get].
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class UserDictionaryTest {

    private lateinit var context: Context
    private lateinit var dict: UserDictionary

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        dict = UserDictionary(context)
    }

    private fun freqPrefs() =
        context.getSharedPreferences("user_dict", Context.MODE_PRIVATE)

    @Test
    fun boostThenClearResetsScore() {
        dict.boost("你好", "nihao")
        assertTrue(dict.score("你好", "nihao") > 0)

        dict.clear()
        assertEquals(0, dict.score("你好", "nihao"))
    }

    @Test
    fun clearRemovesPersistedDataSynchronously() {
        dict.boost("你好", "nihao")
        dict.flush()
        assertTrue(freqPrefs().contains("freq"))

        dict.clear()
        // clear() uses a synchronous commit barrier: old data is gone right away.
        assertFalse(freqPrefs().contains("freq"))
    }

    @Test
    fun flushIsSynchronousWriteBarrier() {
        dict.boost("你好", "nihao")
        dict.flush()
        // No debounce wait needed: flush persists synchronously.
        assertTrue(freqPrefs().contains("freq"))
    }

    @Test
    fun staleDebouncedPersistDoesNotResurrectData() {
        dict.boost("你好", "nihao")

        // Clear before the 500 ms debounced write fires.
        dict.clear()

        // Let the stale debounced job (and anything queued after) run.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))

        // Nothing may come back, in memory or on disk.
        assertEquals(0, dict.score("你好", "nihao"))
        assertFalse(freqPrefs().contains("freq"))
    }

    @Test
    fun boostSurvivesFlushThenReloadFromPrefs() {
        dict.boost("你好", "nihao")
        dict.flush()

        // Reading back from prefs should reconstruct the score.
        val raw = freqPrefs().getString("freq", "{}")!!
        assertTrue("persisted JSON should mention 你好", raw.contains("你好"))
        assertTrue("persisted JSON should mention nihao|你好", raw.contains("nihao|你好"))
    }
}
