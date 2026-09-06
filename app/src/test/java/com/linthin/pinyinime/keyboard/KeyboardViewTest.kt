package com.linthin.pinyinime.keyboard

import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w360dp-h740dp-port")
@LooperMode(LooperMode.Mode.PAUSED)
class KeyboardViewTest {
    private class Recorder : KeyboardView.Listener {
        val keys = mutableListOf<KeyDef>()
        val cursorSteps = mutableListOf<Int>()
        override fun onKey(key: KeyDef) { keys += key }
        override fun onMoveCursor(delta: Int) { cursorSteps += delta }
    }

    private fun keyboard(): Pair<KeyboardView, Recorder> {
        val recorder = Recorder()
        val keyboard = KeyboardView(RuntimeEnvironment.getApplication()).apply {
            hapticEnabled = false
            soundEnabled = false
            listener = recorder
        }
        layout(keyboard)
        return keyboard to recorder
    }

    private fun layout(view: KeyboardView) {
        val width = (360 * view.resources.displayMetrics.density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun bounds(view: KeyboardView, label: String): Rect {
        val provider = view.accessibilityNodeProvider
        for (id in 1..70) {
            val node = provider.createAccessibilityNodeInfo(id) ?: continue
            if (node.text?.toString() == label) {
                return Rect().also { node.getBoundsInParent(it) }
            }
        }
        error("Missing accessible key: " + label)
    }

    private fun event(view: KeyboardView, action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        MotionEvent.obtain(now, now, action, x, y, 0).also {
            view.onTouchEvent(it)
            it.recycle()
        }
    }

    @Test
    fun holdingAnOrdinaryLetterStillEntersItOnceOnRelease() {
        val (view, recorder) = keyboard()
        val key = bounds(view, "a")
        event(view, MotionEvent.ACTION_DOWN, key.exactCenterX(), key.exactCenterY())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
        assertTrue(recorder.keys.isEmpty())
        event(view, MotionEvent.ACTION_UP, key.exactCenterX(), key.exactCenterY())
        assertEquals(listOf("a"), recorder.keys.map { it.output })
    }

    @Test
    fun holdingTopRowLetterEntersItsDigitWithoutAlsoEnteringTheLetter() {
        val (view, recorder) = keyboard()
        val key = bounds(view, "q")
        event(view, MotionEvent.ACTION_DOWN, key.exactCenterX(), key.exactCenterY())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        event(view, MotionEvent.ACTION_UP, key.exactCenterX(), key.exactCenterY())
        assertEquals(listOf("1"), recorder.keys.map { it.output })
        assertEquals(KeyType.CHAR, recorder.keys.single().type)
    }

    @Test
    fun endingAnEditorSessionCancelsHeldDeleteAndItsLaterRelease() {
        val (view, recorder) = keyboard()
        val key = bounds(view, "删除")
        event(view, MotionEvent.ACTION_DOWN, key.exactCenterX(), key.exactCenterY())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(410))
        assertTrue(recorder.keys.size > 1)
        val countAtCancellation = recorder.keys.size
        view.cancelPendingActions()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        event(view, MotionEvent.ACTION_UP, key.exactCenterX(), key.exactCenterY())
        assertEquals(countAtCancellation, recorder.keys.size)
    }

    @Test
    fun slidingSpaceMovesTheCursorWithoutInsertingAnUnwantedSpace() {
        val (view, recorder) = keyboard()
        val key = bounds(view, "空格")
        val distance = 36 * view.resources.displayMetrics.density
        event(view, MotionEvent.ACTION_DOWN, key.exactCenterX(), key.exactCenterY())
        event(view, MotionEvent.ACTION_MOVE, key.exactCenterX() + distance, key.exactCenterY())
        event(view, MotionEvent.ACTION_UP, key.exactCenterX() + distance, key.exactCenterY())
        assertEquals(3, recorder.cursorSteps.sum())
        assertTrue(recorder.keys.isEmpty())
    }

    @Test
    fun numberRowAndBoardChangesRemeasureAndRespectPadding() {
        val (view, _) = keyboard()
        view.setPadding(12, 8, 12, 8)
        layout(view)
        val ordinaryHeight = view.height
        view.numberRowEnabled = true
        assertTrue(view.isLayoutRequested)
        layout(view)
        assertTrue(view.height > ordinaryHeight)
        val firstDigit = bounds(view, "1")
        assertTrue(firstDigit.left >= view.paddingLeft)
        assertTrue(firstDigit.top >= view.paddingTop)
        view.board = KeyboardView.Board.T9
        assertTrue(view.isLayoutRequested)
        layout(view)
        assertEquals(ordinaryHeight, view.height)
    }

    @Test
    fun enterActionLabelIsAlsoTheAccessibleLabel() {
        val (view, _) = keyboard()
        view.enterLabel = "搜索"
        assertTrue(bounds(view, "搜索").width() > 0)
        view.enterLabel = "发送"
        assertTrue(bounds(view, "发送").width() > 0)
    }

    @Test
    fun returnLabelFollowsTheDestinationWithoutChangingTheKeyAction() {
        val (view, recorder) = keyboard()
        for ((board, label) in listOf(
            KeyboardView.Board.SYMBOLS1 to "123",
            KeyboardView.Board.SYMBOLS2 to "拼音",
            KeyboardView.Board.NUMBER to "符号",
            KeyboardView.Board.T9 to "ABC"
        )) {
            view.board = board
            view.returnLabel = label
            layout(view)
            val provider = view.accessibilityNodeProvider
            val node = (1..70).mapNotNull { provider.createAccessibilityNodeInfo(it) }
                .first { it.text?.toString() == label }
            assertEquals(label, node.contentDescription.toString())
            val key = bounds(view, label)
            event(view, MotionEvent.ACTION_DOWN, key.exactCenterX(), key.exactCenterY())
            event(view, MotionEvent.ACTION_UP, key.exactCenterX(), key.exactCenterY())
            assertEquals(KeyType.LETTER, recorder.keys.last().type)
        }
        assertEquals(4, recorder.keys.size)
    }
}
