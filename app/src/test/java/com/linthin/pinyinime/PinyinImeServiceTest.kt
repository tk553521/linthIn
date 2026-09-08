package com.linthin.pinyinime

import android.app.Activity
import android.text.Editable
import android.text.InputType
import android.text.Selection
import android.text.SpannableStringBuilder
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.LinearLayoutManager
import com.linthin.pinyinime.engine.Candidate
import com.linthin.pinyinime.engine.DictEntry
import com.linthin.pinyinime.engine.DictionaryLookup
import com.linthin.pinyinime.engine.PinyinEngine
import com.linthin.pinyinime.engine.PinyinIndex
import com.linthin.pinyinime.engine.SentenceComposer
import com.linthin.pinyinime.engine.T9Map
import com.linthin.pinyinime.engine.UserDictionary
import com.linthin.pinyinime.engine.UserPhrases
import com.linthin.pinyinime.engine.UserScoreLookup
import com.linthin.pinyinime.keyboard.CandidateAdapter
import com.linthin.pinyinime.keyboard.KeyDef
import com.linthin.pinyinime.keyboard.KeyType
import com.linthin.pinyinime.keyboard.KeyboardView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.util.concurrent.TimeUnit
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w360dp-h740dp-port")
@LooperMode(LooperMode.Mode.PAUSED)
class PinyinImeServiceTest {
    private var controller: ServiceController<PinyinImeService>? = null
    private var activityController: ActivityController<Activity>? = null

    private data class Session(
        val service: PinyinImeService,
        val connection: EditorConnection,
        val view: View,
        val editorInfo: EditorInfo,
        val engine: PinyinEngine,
        val phrases: UserPhrases
    )

    /** Real composing spans plus editor selection callbacks, including nested batch edits. */
    private class EditorConnection(view: View, val service: PinyinImeService) : BaseInputConnection(view, true) {
        private val text = SpannableStringBuilder().also { Selection.setSelection(it, 0) }
        private var batchDepth = 0
        private var reportingSelection = false
        var composingUpdates = 0
            private set
        var reportSelectionInsideBatch = false
        val commits = mutableListOf<String>()

        override fun getEditable(): Editable = text

        override fun beginBatchEdit(): Boolean {
            batchDepth++
            return true
        }

        override fun endBatchEdit(): Boolean {
            batchDepth--
            if (batchDepth == 0) reportSelection()
            return true
        }

        override fun setComposingText(value: CharSequence?, newCursorPosition: Int): Boolean {
            composingUpdates++
            return super.setComposingText(value, newCursorPosition)
        }

        override fun commitText(value: CharSequence?, newCursorPosition: Int): Boolean {
            commits += value.toString()
            val committed = super.commitText(value, newCursorPosition)
            if (reportSelectionInsideBatch) reportSelection()
            return committed
        }

        private fun reportSelection() {
            if (reportingSelection) return
            reportingSelection = true
            val cursor = Selection.getSelectionEnd(text)
            try {
                service.onUpdateSelection(cursor, cursor, cursor, cursor,
                    getComposingSpanStart(text), getComposingSpanEnd(text))
            } finally {
                reportingSelection = false
            }
        }

        override fun toString(): String = text.toString()
    }

    private fun session(entries: List<DictEntry>, t9: Boolean = false, learning: Boolean = false,
                        wholeSentences: Boolean = false): Session {
        val serviceController = Robolectric.buildService(PinyinImeService::class.java).create()
        controller = serviceController
        val service = serviceController.get()
        val index = PinyinIndex(entries)
        val dictionary = object : DictionaryLookup {
            override fun exact(pinyin: String) = index.exact(pinyin)
            override fun singles(pinyin: String) = index.singles(pinyin)
            override fun prefix(pinyin: String, limit: Int) = index.prefix(pinyin, limit)
            override fun exactDigits(digits: String) = index.exactDigits(digits)
            override fun prefixDigits(digits: String, limit: Int) = index.prefixDigits(digits, limit)
            override val maxPinyinLength get() = index.maxPinyinLength
            override val maxDigitLength get() = index.maxDigitLength
        }
        val noUserScore = object : UserScoreLookup {
            override fun score(word: String, pinyin: String) = 0
        }
        val engine = PinyinEngine(dictionary, noUserScore)
        val phrases = UserPhrases(service).also { it.clear() }
        ReflectionHelpers.setField(service, "engine", engine)
        ReflectionHelpers.setField(service, "sentenceComposer",
            if (wholeSentences) SentenceComposer(dictionary, noUserScore) else null)
        ReflectionHelpers.setField(service, "userDictionary", UserDictionary(service).also { it.clear() })
        ReflectionHelpers.setField(service, "userPhrases", phrases)
        val editorInfo = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = if (learning) 0 else EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        val connection = EditorConnection(View(service), service)
        ReflectionHelpers.setField(service, "mInputEditorInfo", editorInfo)
        ReflectionHelpers.setField(service, "mStartedInputConnection", connection)
        service.onStartInput(editorInfo, false)
        val view = service.onCreateInputView()
        service.onStartInputView(editorInfo, false)
        view.findViewById<KeyboardView>(R.id.keyboard_view).board =
            if (t9) KeyboardView.Board.T9 else KeyboardView.Board.LETTERS
        return Session(service, connection, view, editorInfo, engine, phrases)
    }

    @After
    fun tearDown() {
        activityController?.pause()?.stop()?.destroy()
        controller?.destroy()
    }

    private fun type(session: Session, raw: String) {
        for (char in raw) {
            val type = if (char in '2'..'9') KeyType.T9_DIGIT else KeyType.CHAR
            session.service.onKey(KeyDef(type, char.toString()))
        }
    }

    private fun candidates(session: Session): List<Candidate> =
        ReflectionHelpers.getField(session.service, "candidates")

    private fun raw(session: Session): String =
        ReflectionHelpers.getField<StringBuilder>(session.service, "composing").toString()

    private fun lock(session: Session, chain: String) {
        ReflectionHelpers.callInstanceMethod<Unit>(session.service, "onT9ChainSelected",
            ClassParameter.from(String::class.java, chain))
    }

    private fun selectedChain(session: Session): String? =
        ReflectionHelpers.getField(session.service, "selectedT9Chain")

    private fun more(session: Session) {
        ReflectionHelpers.callInstanceMethod<Unit>(session.service, "loadMoreCandidates")
    }

    private fun select(session: Session, word: String) {
        val candidate = candidates(session).first { it.word == word }
        ReflectionHelpers.callInstanceMethod<Unit>(session.service, "commitCandidate",
            ClassParameter.from(Candidate::class.java, candidate))
    }

    private fun homophones(pinyin: String, count: Int = 135, offset: Int = 0): List<DictEntry> =
        (0 until count).map { DictEntry(pinyin, (0x5200 + offset + it).toChar().toString(), 5000 - it) }

    private fun layout(view: View) {
        val width = (360 * view.resources.displayMetrics.density).toInt()
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    /** AsyncListDiffer computes on its own executor; a main-looper idle alone cannot await it. */
    private fun awaitAdapterItems(session: Session, recyclerView: RecyclerView, count: Int) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (recyclerView.adapter?.itemCount != count && System.nanoTime() < deadline) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            layout(session.view)
            Thread.sleep(1)
        }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        layout(session.view)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
        layout(session.view)
        assertEquals("Visible adapter must finish its asynchronous diff", count, recyclerView.adapter?.itemCount)
    }

    @Test
    fun scrollingCandidateStripLoadsRareHomophonesWithoutRecomposing() {
        val entries = homophones("a")
        val session = session(entries)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().also { activityController = it }.get()
        activity.setContentView(session.view)
        type(session, "a")
        val strip = session.view.findViewById<RecyclerView>(R.id.candidate_list)
        awaitAdapterItems(session, strip, 60)
        assertEquals(60, candidates(session).size)
        assertFalse(candidates(session).any { it.word == entries[100].word })
        val composingUpdates = session.connection.composingUpdates
        strip.scrollBy(10000, 0)
        layout(session.view)
        val manager = strip.layoutManager as LinearLayoutManager
        val anchor = manager.findFirstVisibleItemPosition()
        val anchorLeft = manager.findViewByPosition(anchor)!!.left
        awaitAdapterItems(session, strip, 120)
        assertEquals(120, candidates(session).size)
        assertEquals(anchor, manager.findFirstVisibleItemPosition())
        assertEquals(anchorLeft, manager.findViewByPosition(anchor)!!.left)
        assertEquals(composingUpdates, session.connection.composingUpdates)
        assertEquals("a", raw(session))
        val adapter = strip.adapter as CandidateAdapter
        assertEquals(entries[100].word, adapter.currentList[100].word)
        strip.scrollToPosition(100)
        layout(session.view)
        val holder = strip.findViewHolderForAdapterPosition(100)
        assertNotNull("A rare candidate must have a clickable visible ViewHolder", holder)
        assertTrue(holder!!.itemView.performClick())
        assertEquals(entries[100].word, session.connection.toString())
        assertEquals("", raw(session))
    }

    @Test
    fun expandedCandidateGridAlsoLoadsTheNextPage() {
        val session = session(homophones("a"))
        val activity = Robolectric.buildActivity(Activity::class.java).setup().also { activityController = it }.get()
        activity.setContentView(session.view)
        type(session, "a")
        session.view.findViewById<View>(R.id.btn_expand_candidates).performClick()
        val grid = session.view.findViewById<RecyclerView>(R.id.candidate_grid)
        awaitAdapterItems(session, grid, 60)
        assertEquals(View.VISIBLE, grid.visibility)
        val composingUpdates = session.connection.composingUpdates
        grid.scrollBy(0, 10000)
        layout(session.view)
        val manager = grid.layoutManager as LinearLayoutManager
        val anchor = manager.findFirstVisibleItemPosition()
        val anchorTop = manager.findViewByPosition(anchor)!!.top
        val heightBefore = grid.height
        awaitAdapterItems(session, grid, 120)
        assertEquals(120, (grid.adapter as CandidateAdapter).currentList.size)
        assertEquals("Grid height $heightBefore -> ${grid.height}; anchor top $anchorTop -> ${manager.findViewByPosition(anchor)?.top}",
            anchor, manager.findFirstVisibleItemPosition())
        assertEquals(anchorTop, manager.findViewByPosition(anchor)!!.top)
        assertEquals(composingUpdates, session.connection.composingUpdates)
    }

    @Test
    fun pagingLockedT9KeepsItsPinyinAndResetsForANewChain() {
        val entries = homophones("qi") + homophones("si", offset = 200).map { it.copy(frequency = it.frequency + 10000) }
        val session = session(entries, t9 = true)
        type(session, "74")
        lock(session, "qi")
        assertEquals(60, candidates(session).size)
        assertTrue(candidates(session).all { it.pinyin == "qi" })
        val composingUpdates = session.connection.composingUpdates
        more(session)
        assertEquals(120, candidates(session).size)
        assertEquals(composingUpdates, session.connection.composingUpdates)
        assertEquals("qi", selectedChain(session))
        assertTrue(candidates(session).all { it.pinyin == "qi" })
        session.service.onStartInputView(session.editorInfo, true)
        assertEquals(120, candidates(session).size)
        assertEquals("qi", selectedChain(session))
        assertEquals("qi", session.view.findViewById<TextView>(R.id.composing_text).text.toString())
        lock(session, "si")
        assertEquals(60, candidates(session).size)
        assertTrue(candidates(session).all { it.pinyin == "si" })
        session.service.onKey(KeyDef(KeyType.DELETE))
        assertNull(selectedChain(session))
        assertEquals("7", raw(session))
        assertEquals(60, candidates(session).size)
    }

    @Test
    fun committingAWordPrefixKeepsRemainingPinyinAcrossEditorSelectionUpdates() {
        val session = session(listOf(
            DictEntry("nihao", "你好", 9000), DictEntry("ni", "你", 8000),
            DictEntry("hao", "好", 7000), DictEntry("ma", "吗", 6000)))
        type(session, "nihaoma")
        session.connection.reportSelectionInsideBatch = true
        select(session, "你好")
        assertEquals("ma", raw(session))
        assertEquals("你好ma", session.connection.toString())
        assertEquals(listOf("你好"), session.connection.commits)
        select(session, "吗")
        assertEquals("你好吗", session.connection.toString())
        assertEquals(listOf("你好", "吗"), session.connection.commits)
        assertEquals("", raw(session))
    }

    @Test
    fun lockedT9FallbackConsumesFirstSyllableAndPreservesTheRemainingLock() {
        val session = session(listOf(
            DictEntry("wo", "我", 9000), DictEntry("bao", "宝", 7000),
            DictEntry("bao", "包", 6000), DictEntry("cao", "草", 10000)), t9 = true)
        type(session, "96226")
        lock(session, "wo'bao")
        assertEquals(listOf("我"), candidates(session).map { it.word })
        assertEquals(2, candidates(session).single().matchedLength)
        select(session, "我")
        assertEquals("226", raw(session))
        assertEquals("bao", selectedChain(session))
        assertEquals("我bao", session.connection.toString())
        assertTrue(candidates(session).all { it.pinyin == "bao" })
        select(session, "宝")
        assertEquals("我宝", session.connection.toString())
        assertEquals("", raw(session))
    }

    @Test
    fun lockedSyllableBoundariesAlsoFilterActualSentenceComposerResults() {
        val session = session(listOf(
            DictEntry("xi", "西", 5000), DictEntry("an", "安", 5000),
            DictEntry("xian", "先", 90000), DictEntry("xian", "现", 80000)),
            t9 = true, wholeSentences = true)
        type(session, "9426")
        val sentences = ReflectionHelpers.getField<List<Candidate>>(session.service, "leadingCandidates")
        assertTrue("The real sentence layer must exercise the conflicting xian path",
            sentences.any { it.word == "先" || it.word == "现" })
        lock(session, "xi'an")
        assertFalse(candidates(session).any { it.word == "先" || it.word == "现" })
        assertTrue(candidates(session).any { it.word == "西" })
        select(session, "西")
        assertEquals("26", raw(session))
        assertEquals("an", selectedChain(session))
        select(session, "安")
        assertEquals("西安", session.connection.toString())
    }

    @Test
    fun lockedBoundariesFilterRememberedPhrasesWithTheSameFlattenedPinyinAndLength() {
        val session = session(listOf(
            DictEntry("wa", "哇", 5000), DictEntry("nan", "难", 5000),
            DictEntry("wan", "晚", 6000), DictEntry("an", "安", 6000),
            DictEntry("wanan", "晚安", 90000)),
            t9 = true, learning = true, wholeSentences = true)
        val digits = T9Map.toDigits("wanan")
        session.phrases.learn(digits, "wanan", "晚安")
        session.phrases.learn(digits, "wanan", "哇难")
        type(session, digits)
        assertTrue(candidates(session).any { it.word == "晚安" })
        lock(session, "wa'nan")
        assertFalse(candidates(session).any { it.word == "晚安" })
        assertEquals("哇难", candidates(session).first().word)
        select(session, "哇难")
        assertEquals("哇难", session.connection.toString())
    }

    @Test
    fun explicitFullPinyinDoesNotRecallADifferentLearnedT9Spelling() {
        val session = session(listOf(DictEntry("wo", "我", 9000), DictEntry("bao", "宝", 7000)), learning = true)
        session.phrases.learn("96226", "wocao", "卧槽")
        session.phrases.learn("96226", "wobao", "我宝")
        type(session, "wobao")
        assertEquals("我宝", candidates(session).first().word)
        assertFalse(candidates(session).any { it.word == "卧槽" })
        select(session, "我宝")
        assertEquals("我宝", session.connection.toString())
    }

    @Test
    fun aLockedChainStaysVisibleWhenItFallsOutsideTheSyllableOptionsCap() {
        val session = session(listOf(DictEntry("qi", "其", 9000), DictEntry("si", "四", 6000)), t9 = true)
        val chain = List(6) { "si" }.joinToString("'")
        val digits = T9Map.toDigits(chain)
        type(session, digits)
        assertFalse(session.engine.t9SyllableOptions(digits).contains(chain))
        lock(session, chain)
        val bar = session.view.findViewById<LinearLayout>(R.id.t9_syllable_bar)
        val selectedChip = (0 until bar.childCount).map { bar.getChildAt(it) as TextView }
            .firstOrNull { it.text.toString() == chain && it.isSelected }
        assertNotNull(selectedChip)
        selectedChip!!.performClick()
        assertNull(selectedChain(session))
    }

    @Test
    fun supplementarySingleCharacterIsNotLearnedAsAWholePhrase() {
        val word = String(Character.toChars(0x20000))
        val session = session(listOf(DictEntry("zhong", word, 9000)), learning = true)
        type(session, "zhong")
        select(session, word)
        assertEquals(word, session.connection.toString())
        assertTrue(session.phrases.lookup(T9Map.toDigits("zhong")).isEmpty())
    }
}
