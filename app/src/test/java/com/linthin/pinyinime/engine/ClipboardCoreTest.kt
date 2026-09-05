package com.linthin.pinyinime.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for clipboard suggestion/paste gating logic. The IME
 * service calls into [ClipboardCore] with the raw system clipboard text;
 * these tests pin the privacy and UX rules:
 *  - preview is truncated for the chip
 *  - sensitive fields never suggest
 *  - the user setting can disable suggestions entirely
 *  - just-pasted / just-copied (self-sourced) content is not re-suggested
 *  - oversized clips are rejected (paste bomb guard)
 *  - dismissing a suggestion suppresses only that clip, not future ones
 */
class ClipboardCoreTest {

    private fun core() = ClipboardCore()

    @Test
    fun previewTruncatesLongTextWithEllipsis() {
        val long = "abcdefghij" + "klmnopqrst" // 20 chars
        val p = ClipboardCore.preview(long, max = 12)
        assertEquals(12, p.length)
        assertTrue(p.endsWith("…"))
        assertTrue(p.startsWith("abcdefghij"))
    }

    @Test
    fun previewKeepsShortTextAsIs() {
        assertEquals("你好", ClipboardCore.preview("你好", max = 12))
        assertEquals("", ClipboardCore.preview("", max = 12))
    }

    @Test
    fun suggestsClipboardTextOnNormalField() {
        val c = core()
        val s = c.suggestion(clip = "今天天气很好", enabled = true, sensitiveInput = false)
        assertEquals("今天天气很好", s)
    }

    @Test
    fun sensitiveFieldNeverSuggests() {
        val c = core()
        assertNull(c.suggestion(clip = "secret text", enabled = true, sensitiveInput = true))
    }

    @Test
    fun disabledSettingSuppressesSuggestion() {
        val c = core()
        assertNull(c.suggestion(clip = "hello", enabled = false, sensitiveInput = false))
    }

    @Test
    fun emptyOrNullClipNeverSuggests() {
        val c = core()
        assertNull(c.suggestion(clip = null, enabled = true, sensitiveInput = false))
        assertNull(c.suggestion(clip = "", enabled = true, sensitiveInput = false))
    }

    @Test
    fun oversizedClipIsRejected() {
        val c = core()
        val big = "x".repeat(ClipboardCore.MAX_CLIP_CHARS + 1)
        assertNull(c.suggestion(clip = big, enabled = true, sensitiveInput = false))
        // exactly at the limit passes
        val atLimit = "x".repeat(ClipboardCore.MAX_CLIP_CHARS)
        assertEquals(atLimit, c.suggestion(clip = atLimit, enabled = true, sensitiveInput = false))
    }

    @Test
    fun pastedContentIsNotReSuggested() {
        val c = core()
        c.markSelfSourced("hello")
        assertNull(c.suggestion(clip = "hello", enabled = true, sensitiveInput = false))
        // a different clip is still suggested
        assertEquals("world", c.suggestion(clip = "world", enabled = true, sensitiveInput = false))
    }

    @Test
    fun copiedContentIsNotSuggestedRightAway() {
        val c = core()
        c.markSelfSourced("already visible text")
        assertNull(c.suggestion(clip = "already visible text", enabled = true, sensitiveInput = false))
    }

    @Test
    fun pasteOfFilteredTextStillSuppressesOriginalClip() {
        // Pasting "abc123" into a NUMBER field commits "123", but the clip is
        // still self-sourced: re-suggesting the full original would nag.
        val c = core()
        c.markSelfSourced("abc123")
        assertNull(c.suggestion(clip = "abc123", enabled = true, sensitiveInput = false))
    }

    @Test
    fun dismissedClipSuppressesOnlyItself() {
        val c = core()
        c.dismiss("clip one")
        assertNull(c.suggestion(clip = "clip one", enabled = true, sensitiveInput = false))
        assertEquals("clip two", c.suggestion(clip = "clip two", enabled = true, sensitiveInput = false))
        // once the clip changes, the dismissed one may come back
        c.dismiss("clip two")
        assertEquals("clip one", c.suggestion(clip = "clip one", enabled = true, sensitiveInput = false))
    }

    @Test
    fun selfSourcedBeatsDismissedAndViceVersa() {
        val c = core()
        c.markSelfSourced("same")
        c.dismiss("same")
        assertNull(c.suggestion(clip = "same", enabled = true, sensitiveInput = false))
    }

    @Test
    fun resetClearsSessionState() {
        val c = core()
        c.markSelfSourced("hello")
        c.dismiss("world")
        c.reset()
        assertEquals("hello", c.suggestion(clip = "hello", enabled = true, sensitiveInput = false))
        assertEquals("world", c.suggestion(clip = "world", enabled = true, sensitiveInput = false))
    }

    @Test
    fun persistentDismissSurvivesReset() {
        // The ✕ button must mean "never show me this clip again (for a
        // day)" — it survives editor/window resets, unlike self-sourced.
        val c = core()
        c.dismissPersistent("clip x", hashOf = { "h:$it" })
        c.reset()
        assertNull(
            c.suggestion(clip = "clip x", enabled = true, sensitiveInput = false, hashOf = { "h:$it" })
        )
        // other clips still suggest
        assertEquals(
            "clip y",
            c.suggestion(clip = "clip y", enabled = true, sensitiveInput = false, hashOf = { "h:$it" })
        )
    }

    @Test
    fun persistentDismissIgnoresStaleRecord() {
        val c = core()
        c.loadPersistentDismiss(hash = "h:old", at = 1_000L)
        // same hash but older than the retention window -> suggestion OK
        assertNullIfStale(
            c.suggestion(
                clip = "old", enabled = true, sensitiveInput = false,
                now = 1_000L + ClipboardCore.PERSISTENT_DISMISS_MS + 1
            ),
            expected = "old"
        )
    }

    /** assertEquals with a clearer failure message for the stale case. */
    private fun assertNullIfStale(actual: String?, expected: String) {
        assertEquals(expected, actual)
    }

    @Test
    fun previewMaxIsSane() {
        // Guard the constant itself: the chip must stay one line-ish.
        assertTrue(ClipboardCore.PREVIEW_MAX_CHARS in 8..24)
        assertTrue(ClipboardCore.MAX_CLIP_CHARS >= ClipboardCore.PREVIEW_MAX_CHARS)
        assertFalse(ClipboardCore.preview("a".repeat(50), max = ClipboardCore.PREVIEW_MAX_CHARS)
            .contains("a".repeat(30)))
    }
}
