package com.linthin.pinyinime

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.linthin.pinyinime.engine.Candidate
import com.linthin.pinyinime.engine.ClipboardCore
import com.linthin.pinyinime.engine.PinyinDictionary
import com.linthin.pinyinime.engine.PinyinEngine
import com.linthin.pinyinime.engine.SentenceComposer
import com.linthin.pinyinime.engine.T9Map
import com.linthin.pinyinime.engine.UserDictionary
import com.linthin.pinyinime.engine.UserPhraseCore
import com.linthin.pinyinime.engine.UserPhrases
import com.linthin.pinyinime.keyboard.CandidateAdapter
import com.linthin.pinyinime.keyboard.KeyDef
import com.linthin.pinyinime.keyboard.KeyType
import com.linthin.pinyinime.keyboard.KeyboardView
import com.linthin.pinyinime.prefs.ImePrefs

/**
 * Main InputMethodService implementing a full-pinyin Chinese IME.
 *
 * Features:
 * - Full pinyin composing + candidate bar
 * - CN/EN mode switch
 * - QWERTY letter board + symbol boards
 * - Shift / caps lock
 * - Space to commit first candidate
 * - Enter to commit raw pinyin or editor action
 * - User frequency learning
 * - Fuzzy pinyin (optional)
 */
class PinyinImeService : InputMethodService(),
    KeyboardView.Listener,
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: ImePrefs
    private lateinit var dictionary: PinyinDictionary
    private lateinit var userDictionary: UserDictionary
    private lateinit var engine: PinyinEngine

    private var inputView: View? = null
    private var composingView: TextView? = null
    private var candidateBar: View? = null
    private var candidateList: RecyclerView? = null
    private var candidateGrid: RecyclerView? = null
    private var expandBtn: ImageButton? = null
    private var keyboardView: KeyboardView? = null
    private var clipboardBar: LinearLayout? = null
    private var clipboardChip: TextView? = null
    private var dismissClipBtn: ImageButton? = null
    private var t9SyllableBar: LinearLayout? = null
    private var t9SyllableScroll: HorizontalScrollView? = null
    /** T9 chain the user picked (e.g. "wo'cao"); null = auto. */
    private var selectedT9Chain: String? = null

    // Clipboard suggestion/paste policy core (剪贴板建议 + 粘贴).
    private val clipboardCore = ClipboardCore()
    private var clipboardManager: ClipboardManager? = null
    private var currentClipText: String? = null

    private var stripAdapter: CandidateAdapter? = null
    private var gridAdapter: CandidateAdapter? = null

    /**
     * Current raw composing buffer: pinyin letters (a-z) on the letter
     * board, T9 digits (0-9) on the T9 keypad board.
     */
    private val composing = StringBuilder()

    // Whole-sentence composition (连打) + user phrase memory (长句/高频词).
    private var sentenceComposer: SentenceComposer? = null
    private var userPhrases: UserPhrases? = null

    private var candidates: List<Candidate> = emptyList()
    private var chineseMode: Boolean = true
    private var shiftOn: Boolean = false
    private var capsLock: Boolean = false
    private var gridExpanded: Boolean = false
    private var editorAction: Int = EditorInfo.IME_ACTION_NONE

    // ---- Per-session input field flags (parsed from EditorInfo) ----
    /** TYPE_NULL: legacy editors driven by raw key events. */
    private var legacyKeyMode: Boolean = false
    /** Password field: no raw composing, no learning. */
    private var sensitiveInput: Boolean = false
    /** User-frequency learning is allowed (not sensitive, no NO_PERSONALIZED_LEARNING). */
    private var learningAllowed: Boolean = true
    /** Chinese composing/candidates are allowed for this field type. */
    private var chineseComposingAllowed: Boolean = true

    /** KeyCode consumed on key-down that must also be consumed on key-up. */
    private var pendingHardKeyUp: Int = KeyEvent.KEYCODE_UNKNOWN

    companion object {
        /** Upper bound for the raw pinyin buffer to keep typing responsive. */
        private const val MAX_COMPOSING_LENGTH = 64

        /** Cap for whole-field copy snapshots (before/after cursor halves). */
        private const val MAX_FIELD_SNAPSHOT = 100_000
    }

    override fun onCreate() {
        super.onCreate()
        prefs = ImePrefs(this)
        dictionary = PinyinDictionary(this)
        userDictionary = UserDictionary.get(this)
        engine = PinyinEngine(dictionary, userDictionary)
        engine.fuzzyEnabled = prefs.fuzzyPinyin
        sentenceComposer = SentenceComposer(dictionary, userDictionary)
        userPhrases = UserPhrases.get(this)
        clipboardCore.loadPersistentDismiss(prefs.dismissedClipHash, prefs.dismissedClipAt)
        clipboardManager =
            getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        prefs.register(this)
    }

    override fun onDestroy() {
        prefs.unregister(this)
        userDictionary.flush()
        userPhrases?.flush()
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        super.onDestroy()
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        engine.fuzzyEnabled = prefs.fuzzyPinyin
        // Re-search with the new fuzzy setting if a pinyin buffer is active.
        refreshCandidates()
    }

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.input_view, null)
        inputView = view
        composingView = view.findViewById(R.id.composing_text)
        candidateBar = view.findViewById(R.id.candidate_bar)
        candidateList = view.findViewById(R.id.candidate_list)
        candidateGrid = view.findViewById(R.id.candidate_grid)
        expandBtn = view.findViewById(R.id.btn_expand_candidates)
        keyboardView = view.findViewById(R.id.keyboard_view)

        // Keep the whole panel above the system navigation bar: with a
        // 3-button nav bar (or gesture hint bar) the bottom key row would
        // otherwise sit underneath the bar and be untouchable.
        view.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(0, 0, 0, insets.systemWindowInsetBottom)
            insets
        }
        view.requestApplyInsets()

        stripAdapter = CandidateAdapter(grid = false) { commitCandidate(it) }
        gridAdapter = CandidateAdapter(grid = true) { commitCandidate(it) }

        candidateList?.apply {
            layoutManager = LinearLayoutManager(this@PinyinImeService, RecyclerView.HORIZONTAL, false)
            adapter = stripAdapter
        }
        candidateGrid?.apply {
            layoutManager = GridLayoutManager(this@PinyinImeService, 5)
            adapter = gridAdapter
        }

        expandBtn?.setOnClickListener { toggleGrid() }

        clipboardBar = view.findViewById(R.id.clipboard_bar)
        clipboardChip = view.findViewById(R.id.clipboard_chip)
        dismissClipBtn = view.findViewById(R.id.btn_dismiss_clip)
        t9SyllableBar = view.findViewById(R.id.t9_syllable_bar)
        t9SyllableScroll = view.findViewById(R.id.t9_syllable_scroll)
        clipboardChip?.setOnClickListener { pasteCurrentClip() }
        dismissClipBtn?.setOnClickListener { dismissClipboardSuggestion() }

        keyboardView?.listener = this
        keyboardView?.chineseMode = chineseMode
        keyboardView?.shiftOn = shiftOn
        keyboardView?.capsLock = capsLock

        return view
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        parseEditorInfo(attribute)
        // A held key must never leak into the next field (M09).
        keyboardView?.cancelPendingActions()
        if (!restarting) {
            clearComposing(updateIc = false)
            // Fresh session: reset board and shift/caps/mode state.
            keyboardView?.board = KeyboardView.Board.LETTERS
            shiftOn = false
            capsLock = false
            keyboardView?.shiftOn = false
            keyboardView?.capsLock = false
            chineseMode = true
            keyboardView?.chineseMode = true
            gridExpanded = false
            editorAction = attribute?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)
                ?: EditorInfo.IME_ACTION_NONE
        } else {
            // Restarting the same session keeps composing; refresh flags only.
            editorAction = attribute?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)
                ?: EditorInfo.IME_ACTION_NONE
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        parseEditorInfo(info)
        engine.fuzzyEnabled = prefs.fuzzyPinyin
        keyboardView?.chineseMode = chineseMode
        // New editor: a lock from the previous field must never survive
        // (privacy: stale pinyin chips over a fresh, possibly sensitive field).
        releaseT9Chain()
        updateT9SyllableUi()
        updateCandidatesUi()
        updateComposingUi()
        // Editor changed: re-evaluate the clipboard chip for this field
        // (password fields hide it, normal fields show it again).
        updateClipboardSuggestion()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        // Only cancel pending touch tasks and collapse the grid; do NOT
        // finalize raw pinyin here (C3 / D2).
        keyboardView?.cancelPendingActions()
        collapseGrid()
    }

    override fun onFinishInput() {
        cancelComposingInEditor()
        pendingHardKeyUp = KeyEvent.KEYCODE_UNKNOWN
        super.onFinishInput()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    /**
     * Parses the current editor's input type into per-session flags:
     * legacy key mode, sensitive (password) input, learning allowance and
     * whether Chinese composing is permitted.
     */
    @SuppressLint("InlinedApi")
    private fun parseEditorInfo(info: EditorInfo?) {
        val inputType = info?.inputType ?: 0
        val cls = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION

        legacyKeyMode = inputType == InputType.TYPE_NULL

        val isPassword =
            (cls == InputType.TYPE_CLASS_TEXT &&
                (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
                (cls == InputType.TYPE_CLASS_NUMBER &&
                    variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        sensitiveInput = isPassword

        val noPersonalizedLearning =
            info?.imeOptions?.and(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        learningAllowed = !sensitiveInput && !noPersonalizedLearning

        chineseComposingAllowed = when {
            sensitiveInput -> false
            cls == InputType.TYPE_CLASS_TEXT -> when (variation) {
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
                InputType.TYPE_TEXT_VARIATION_URI -> false
                else -> true
            }
            // number, phone, datetime fields: direct input only
            else -> false
        }
    }

    override fun onKey(key: KeyDef) {
        when (key.type) {
            KeyType.CHAR -> onCharKey(key)
            KeyType.DELETE -> onDelete()
            KeyType.SPACE -> onSpace()
            KeyType.ENTER -> onEnter()
            KeyType.SHIFT -> onShift()
            KeyType.MODE -> toggleMode()
            KeyType.SYMBOL -> onSymbolSwitch()
            KeyType.LETTER -> {
                // T9 digits in the buffer cannot be converted back to letters
                // unambiguously, so drop them the same way other paths end
                // composing (cancel span + clear state). Letter buffers are
                // kept: they are still valid on the letters board.
                if (composing.any { it in '0'..'9' }) {
                    clearComposing(updateIc = true)
                }
                keyboardView?.board = KeyboardView.Board.LETTERS
            }
            KeyType.COMMA, KeyType.PERIOD -> {
                // Commit pending raw pinyin once, then insert the punctuation.
                if (composing.isNotEmpty()) {
                    commitComposing(composing.toString())
                    clearInternalComposingState()
                }
                val raw = if (chineseMode) key.output else key.outputShift
                var out = filterForField(raw)
                // Number/phone/datetime fields must never receive Chinese
                // punctuation; fall back to the ASCII form when filtered out.
                if (out.isEmpty()) {
                    out = filterForField(key.outputShift)
                }
                if (out.isNotEmpty()) {
                    commitDirect(out)
                }
            }
            KeyType.T9_DIGIT -> {
                val ch = key.label.getOrNull(0)
                if (ch == '0') {
                    // Classic keypad: 0 acts as space.
                    onSpace()
                } else if (ch != null && ch in '1'..'9') {
                    if (chineseMode && chineseComposingAllowed) {
                        appendPinyin(ch)
                    } else {
                        // Non-Chinese-capable field: direct digit output.
                        if (composing.isNotEmpty()) {
                            commitComposing(composing.toString())
                            clearInternalComposingState()
                        }
                        commitDirect(filterForField(ch.toString()))
                    }
                }
            }
            KeyType.T9_SWITCH -> onT9Switch()
            KeyType.COPY -> onCopyKey()
            KeyType.PASTE -> onPasteKey()
        }
    }

    override fun onKeyLongPress(key: KeyDef) {
        if (key.type == KeyType.SHIFT) {
            capsLock = !capsLock
            shiftOn = capsLock
            keyboardView?.capsLock = capsLock
            keyboardView?.shiftOn = shiftOn
        }
    }

    private fun onCharKey(key: KeyDef) {
        // Symbol boards always commit directly
        if (keyboardView?.board != KeyboardView.Board.LETTERS) {
            if (composing.isNotEmpty()) {
                commitComposing(composing.toString())
                clearInternalComposingState()
            }
            commitDirect(filterForField(key.output))
            return
        }

        val upper = shiftOn || capsLock
        val ch = if (upper) key.outputShift else key.output

        if (chineseMode && chineseComposingAllowed && ch.length == 1 && ch[0] in 'a'..'z') {
            appendPinyin(ch[0])
            // shift is one-shot unless caps lock
            if (shiftOn && !capsLock) {
                shiftOn = false
                keyboardView?.shiftOn = false
            }
            return
        }

        // English mode, non-Chinese-capable field, or non-letter
        if (composing.isNotEmpty()) {
            // commit raw composing first
            commitComposing(composing.toString())
            clearInternalComposingState()
        }
        val out = filterForField(ch)
        if (out.isNotEmpty()) {
            commitDirect(out)
        }
        if (shiftOn && !capsLock) {
            shiftOn = false
            keyboardView?.shiftOn = false
        }
    }

    /** Appends a pinyin char to the composing buffer, bounding its length. */
    private fun appendPinyin(ch: Char) {
        if (composing.length >= MAX_COMPOSING_LENGTH) {
            // Commit the current raw composing before starting a new one.
            commitComposing(composing.toString())
            clearInternalComposingState()
        }
        composing.append(ch)
        releaseT9Chain()
        refreshCandidates()
    }

    /**
     * Strips characters that are not appropriate for the current field class
     * (number / phone / datetime). Chinese punctuation is never inserted into
     * such fields.
     */
    private fun filterForField(text: String): String {
        if (text.isEmpty()) return text
        val inputType = currentInputEditorInfo?.inputType ?: 0
        return when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER -> text.filter { it.isDigit() || it == '.' || it == '-' }
            InputType.TYPE_CLASS_PHONE -> text.filter { it.isDigit() || it in "+-()#*,. " }
            InputType.TYPE_CLASS_DATETIME -> text.filter { it.isDigit() || it in "/-:., " }
            else -> text
        }
    }

    private fun onDelete() {
        val ic = currentInputConnection ?: return
        if (composing.isNotEmpty()) {
            // Internal composing is pure ASCII: deleting the last Char is safe.
            composing.deleteCharAt(composing.length - 1)
            releaseT9Chain()
            refreshCandidates()
            return
        }
        // Legacy editors: raw key events only.
        if (legacyKeyMode) {
            sendDelKeyEvents(ic)
            return
        }
        // Delete selection by replacing it with empty text.
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            if (!ic.commitText("", 1)) {
                // The editor rejected the replacement; fall back to DEL keys.
                sendDelKeyEvents(ic)
            }
            return
        }
        // Delete one Unicode code point (surrogate-pair safe). Never fall back
        // to deleteSurroundingText(1,0) which can split a surrogate pair.
        if (!ic.deleteSurroundingTextInCodePoints(1, 0)) {
            sendDelKeyEvents(ic)
        }
    }

    private fun sendDelKeyEvents(ic: InputConnection) {
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
    }

    private fun onSpace() {
        if (chineseMode && composing.isNotEmpty()) {
            if (prefs.spaceCommit && candidates.isNotEmpty()) {
                commitCandidate(candidates.first())
            } else {
                commitComposing(composing.toString())
                clearInternalComposingState()
            }
            return
        }
        commitDirect(" ")
    }

    private fun onEnter() {
        if (composing.isNotEmpty()) {
            // commit raw pinyin
            commitComposing(composing.toString())
            clearInternalComposingState()
            return
        }
        val ic = currentInputConnection ?: return
        val action = editorAction
        if (action != EditorInfo.IME_ACTION_NONE &&
            action != EditorInfo.IME_ACTION_UNSPECIFIED &&
            (currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0)
        ) {
            ic.performEditorAction(action)
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    private fun onShift() {
        if (capsLock) {
            capsLock = false
            shiftOn = false
        } else {
            shiftOn = !shiftOn
        }
        keyboardView?.capsLock = capsLock
        keyboardView?.shiftOn = shiftOn
    }

    private fun toggleMode() {
        if (composing.isNotEmpty()) {
            commitComposing(composing.toString())
            clearInternalComposingState()
        }
        chineseMode = !chineseMode
        keyboardView?.chineseMode = chineseMode
        // reset shift visuals
        if (!chineseMode) {
            // keep shift state
        } else {
            shiftOn = false
            capsLock = false
            keyboardView?.shiftOn = false
            keyboardView?.capsLock = false
        }
    }

    private fun onSymbolSwitch() {
        val kv = keyboardView ?: return
        when (kv.board) {
            KeyboardView.Board.LETTERS -> kv.board = KeyboardView.Board.SYMBOLS1
            KeyboardView.Board.SYMBOLS1 -> kv.board = KeyboardView.Board.SYMBOLS2
            KeyboardView.Board.SYMBOLS2 -> {
                // "123" / "符" on page2 returns to page1
                kv.board = KeyboardView.Board.SYMBOLS1
            }
            // T9 has no symbol key; nothing to do.
            KeyboardView.Board.T9 -> Unit
        }
    }

    private fun onT9Switch() {
        val kv = keyboardView ?: return
        // Letters in the buffer map 1:1 onto their T9 digits, so convert
        // them instead of dropping (length is unchanged, so the
        // MAX_COMPOSING_LENGTH cap cannot overflow).
        releaseT9Chain()
        if (composing.isNotEmpty()) {
            val digits = T9Map.toDigits(composing.toString())
            composing.clear()
            composing.append(digits)
        }
        kv.board = KeyboardView.Board.T9
        // refreshCandidates() re-searches with engine.searchT9 on the digit
        // buffer and re-sets the editor composing span to the digit string.
        refreshCandidates()
    }

    // ------------------------------------------------------------------
    // Clipboard: copy / paste / suggestion chip (剪贴板)
    // ------------------------------------------------------------------

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        currentClipText = readClipText()
        updateClipboardSuggestion()
    }

    /**
     * Reads the current clip as plain text, already clamped to
     * [MAX_CLIP_CHARS] so a hostile/oversized clip can never bloat RAM or
     * stall the IME main thread. Null when absent/not text.
     */
    private fun readClipText(): String? = try {
        clipboardManager?.primaryClip?.let { clip ->
            if (clip.itemCount > 0) {
                clip.getItemAt(0)?.coerceToText(this)?.toString()
                    ?.takeIf { it.isNotEmpty() }
                    ?.take(ClipboardCore.MAX_CLIP_CHARS)
            } else {
                null
            }
        }
    } catch (_: Exception) {
        null
    }

    override fun onWindowShown() {
        super.onWindowShown()
        // Re-arm for this window: session state (self-sourced/dismissed)
        // resets so an old clip can be suggested again in a new context,
        // and the listener is attached for the visible period only —
        // a hidden keyboard has no reason to watch the clipboard.
        clipboardCore.reset()
        currentClipText = readClipText()
        clipboardManager?.addPrimaryClipChangedListener(clipListener)
        updateClipboardSuggestion()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        // Single hide-all invariant: no bar may stay visible while the
        // keyboard window is gone (next show re-runs every updater).
        clipboardBar?.visibility = View.GONE
        composingView?.visibility = View.GONE
        t9SyllableScroll?.visibility = View.GONE
    }

    /**
     * Refreshes the suggestion chip. Called on window show, clip change,
     * and editor change — the gate lives in [ClipboardCore].
     */
    private fun updateClipboardSuggestion() {
        val bar = clipboardBar ?: return
        val text = clipboardCore.suggestion(
            clip = currentClipText,
            enabled = prefs.clipboardSuggest,
            sensitiveInput = sensitiveInput,
            hashOf = ::clipHash
        )
        if (text == null) {
            // GONE: no chip means no bar — do not reserve 40dp of empty
            // space between the keyboard and the host app (ugly gap).
            bar.visibility = View.GONE
        } else {
            clipboardChip?.text = getString(R.string.clipboard_chip_preview, ClipboardCore.preview(text))
            bar.visibility = View.VISIBLE
        }
    }

    private fun dismissClipboardSuggestion() {
        currentClipText?.let { text ->
            clipboardCore.dismissPersistent(text, hashOf = ::clipHash)
            prefs.dismissedClipHash = clipHash(text)
            prefs.dismissedClipAt = System.currentTimeMillis()
        }
        clipboardBar?.visibility = View.GONE
    }

    /** Stable, privacy-safe hash for the persisted-dismiss record. */
    private fun clipHash(text: String): String =
        Integer.toHexString(text.hashCode())

    /** Copies the editor selection; with no selection, copies the whole field. */
    private fun onCopyKey() {
        if (sensitiveInput) {
            Toast.makeText(this, R.string.toast_copy_forbidden, Toast.LENGTH_SHORT).show()
            return
        }
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        val text: String = when {
            !selected.isNullOrEmpty() -> selected.toString()
            else -> {
                // Whole-field fallback. The cursor window (both halves come
                // from the SAME window) holds up to its cap on each side of
                // the cursor, so no duplication is possible; the cap just
                // bounds very large fields. Skipped chars at the window
                // boundary are accepted truncation for a copy fallback.
                val before = ic.getTextBeforeCursor(MAX_FIELD_SNAPSHOT, 0)?.toString().orEmpty()
                val after = ic.getTextAfterCursor(MAX_FIELD_SNAPSHOT, 0)?.toString().orEmpty()
                before + after
            }
        }
        if (text.isEmpty()) {
            Toast.makeText(this, R.string.toast_nothing_to_copy, Toast.LENGTH_SHORT).show()
            return
        }
        setClipboardText(text)
        clipboardCore.markSelfSourced(text)
        updateClipboardSuggestion()
        Toast.makeText(
            this,
            if (selected.isNullOrEmpty()) R.string.toast_copied_all else R.string.toast_copied_selection,
            Toast.LENGTH_SHORT
        ).show()
    }

    /** Paste key: finish composing, then commit the clipboard text. */
    private fun onPasteKey() {
        if (sensitiveInput) {
            Toast.makeText(this, R.string.toast_paste_forbidden, Toast.LENGTH_SHORT).show()
            return
        }
        val text = readClipText()
        if (text.isNullOrEmpty()) {
            Toast.makeText(this, R.string.toast_clipboard_empty, Toast.LENGTH_SHORT).show()
            return
        }
        if (composing.isNotEmpty()) {
            icFinishComposing()
            clearInternalComposingState()
        }
        // Same field-class filter as normal keys: never drop CJK into a
        // NUMBER/PHONE/DATETIME field via paste.
        val out = filterForField(text)
        if (out.isNotEmpty()) {
            commitDirect(out)
            clipboardCore.markSelfSourced(text)
            updateClipboardSuggestion()
            Toast.makeText(this, R.string.toast_pasted, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, R.string.toast_paste_filtered, Toast.LENGTH_SHORT).show()
        }
    }

    /** Chip tap: same paste path as the key. */
    private fun pasteCurrentClip() = onPasteKey()

    private fun setClipboardText(text: String) {
        clipboardManager?.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
    }

    private fun icFinishComposing() {
        val ic = currentInputConnection ?: return
        ic.finishComposingText()
    }

    /**
     * Renders the T9 syllable-choice chips for the current digit buffer:
     * every legal pinyin chain the keys can spell. Tap = lock that chain
     * (word candidates filter to it); tap again = unlock. GONE whenever
     * there is nothing useful to show (no stale empty strip above the
     * keyboard).
     */
    private fun updateT9SyllableUi() {
        val bar = t9SyllableBar ?: return
        val scroll = t9SyllableScroll
        val isT9 = keyboardView?.board == KeyboardView.Board.T9
        val raw = composing.toString()
        if (!isT9 || raw.isEmpty() || sensitiveInput) {
            bar.removeAllViews()
            scroll?.visibility = View.GONE
            return
        }
        val options = runCatching { engine.t9SyllableOptions(raw) }
            .getOrDefault(emptyList())
        if (options.isEmpty()) {
            bar.removeAllViews()
            scroll?.visibility = View.GONE
            return
        }
        bar.removeAllViews()
        for (chain in options) {
            val chip = TextView(this)
            chip.text = chain
            chip.textSize = 12f
            chip.setTextColor(getColor(R.color.composing_text))
            chip.setBackgroundResource(
                if (chain == selectedT9Chain) {
                    R.drawable.bg_chip_selected
                } else {
                    R.drawable.bg_chip
                }
            )
            if (chain == selectedT9Chain) {
                chip.setTextColor(getColor(R.color.white))
            }
            chip.setPadding(dp(10), dp(4), dp(10), dp(4))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) }
            chip.layoutParams = lp
            chip.setOnClickListener { onT9ChainSelected(chain) }
            bar.addView(chip)
        }
        scroll?.visibility = View.VISIBLE
    }

    /** Locks (or unlocks) the pinyin chain for the current digit buffer. */
    private fun onT9ChainSelected(chain: String) {
        selectedT9Chain = if (selectedT9Chain == chain) null else chain
        refreshCandidates()
    }

    /** Clears the chain lock when the buffer/board changes or a commit happens. */
    private fun releaseT9Chain() {
        selectedT9Chain = null
    }

    private fun dp(v: Int): Int =
        (v * resources.displayMetrics.density).toInt()

    private fun refreshCandidates() {
        if (composing.isEmpty()) {
            candidates = emptyList()
            releaseT9Chain()
            setComposingToIc("")
            updateComposingUi()
            updateT9SyllableUi()
            updateCandidatesUi()
            return
        }
        // Sensitive fields never expose raw composing or Chinese candidates.
        if (sensitiveInput) {
            releaseT9Chain()
            commitComposing(composing.toString())
            clearInternalComposingState()
            return
        }
        val raw = composing.toString()
        val isT9 = keyboardView?.board == KeyboardView.Board.T9

        // Layer 0 — remembered sentences: an exact previous match for this
        // very key sequence comes back first (长句/高频句记忆). The memory
        // key is always the digit mapping so both boards share it.
        var combined: List<Candidate> = emptyList()
        val phraseKey = phraseKeyFor(raw)
        var phrases = if (learningAllowed) {
            userPhrases?.lookup(phraseKey)
        } else {
            null
        }
        // A locked chain narrows remembered phrases too (wo'bao must not
        // recall 我草/wocao phrases).
        val chainPinyinEarly = selectedT9Chain?.replace("'", "")
        if (isT9 && chainPinyinEarly != null && !phrases.isNullOrEmpty()) {
            phrases = phrases.filter { p ->
                p.pinyin.replace("'", "") == chainPinyinEarly
            }
        }
        if (!phrases.isNullOrEmpty()) {
            combined = phrases.map { p ->
                Candidate(
                    word = p.text,
                    pinyin = p.pinyin,
                    frequency = p.weight,
                    matchedLength = raw.length
                )
            }
        }

        // Layer 1 — whole-sentence composition, Layer 2 — per-word search.
        val sentences = if (isT9) sentenceComposer?.composeT9(raw).orEmpty()
        else sentenceComposer?.composePinyin(raw).orEmpty()
        val sentenceCandidates = sentences.map { s ->
            Candidate(
                word = s.text,
                pinyin = s.pinyin,
                frequency = ((s.score + 100.0) * 1000.0).toInt(),
                matchedLength = s.matchedLength
            )
        }
        val allWordCandidates = if (isT9) engine.searchT9(raw) else engine.search(raw)
        // When the user locked a T9 pinyin chain (e.g. wo'bao), the word
        // list filters to that chain's pinyin. If the chain spells no
        // dictionary word, fall back to the per-syllable single-char words
        // (我 + 包/宝/报...) — never an empty candidate list.
        val chainPinyin = selectedT9Chain?.replace("'", "")
        val wordCandidates = if (isT9 && chainPinyin != null) {
            val filtered = allWordCandidates.filter {
                it.pinyin.replace("'", "") == chainPinyin
            }
            when {
                filtered.isNotEmpty() -> filtered
                else -> runCatching { engine.t9ChainFallbackWords(selectedT9Chain!!) }
                    .getOrDefault(emptyList())
                    .ifEmpty { allWordCandidates }
            }
        } else {
            allWordCandidates
        }
        // Sentence layer obeys the same lock: a locked chain hides
        // sentences spelling a different chain (wo'bao must not surface
        // 卧槽/我操).
        val filteredSentenceCandidates = if (isT9 && chainPinyin != null) {
            sentenceCandidates.filter { it.pinyin.replace("'", "") == chainPinyin }
        } else {
            sentenceCandidates
        }
        // Remembered first, then full-coverage sentence paths, then
        // word-level fallbacks — memory never hides dictionary candidates.
        combined = mergeCandidates(
            combined,
            filteredSentenceCandidates.filter { it.matchedLength >= raw.length } +
                filteredSentenceCandidates.filterNot { it.matchedLength >= raw.length },
            wordCandidates
        )
        candidates = combined

        val display = if (prefs.showComposing) {
            if (isT9 && selectedT9Chain != null) {
                // Locked chain: show the chosen pinyin, not raw digits.
                selectedT9Chain!!
            } else if (isT9) {
                raw
            } else {
                engine.formatComposing(raw)
            }
        } else {
            raw
        }
        setComposingToIc(display)
        updateComposingUi(display)
        updateT9SyllableUi()
        updateCandidatesUi()
    }

    /** Merges candidate layers, keeping the first (strongest) per text. */
    private fun mergeCandidates(
        remembered: List<Candidate>,
        sentences: List<Candidate>,
        words: List<Candidate>
    ): List<Candidate> {
        if (remembered.isEmpty() && sentences.isEmpty()) return words
        val out = LinkedHashMap<String, Candidate>()
        for (c in remembered) out[c.word] = c
        for (c in sentences) if (!out.containsKey(c.word)) out[c.word] = c
        for (c in words) if (!out.containsKey(c.word)) out[c.word] = c
        return out.values.toList()
    }

    /** Memory key for the current buffer: T9 digits on the T9 board, the
     *  buffer's digit mapping on the letter board (shared memory space). */
    private fun phraseKeyFor(buffer: String): String =
        if (keyboardView?.board == KeyboardView.Board.T9) buffer
        else T9Map.toDigits(buffer)

    private fun commitCandidate(candidate: Candidate) {
        val word = candidate.word
        val matched = candidate.matchedLength.coerceIn(1, composing.length)

        // Replace the entire active composing span with the chosen word.
        if (!commitComposing(word)) {
            // No input connection; do not learn, do not touch internal state.
            return
        }
        releaseT9Chain()
        // Only learn after a successful commit, and never for sensitive fields.
        if (learningAllowed) {
            userDictionary.boost(word, candidate.pinyin)
            // Whole-sentence/multi-char commits are memorized under their
            // digit sequence, so the same key sequence recalls the sentence
            // first next time (长句记忆). Both boards map to digits so the
            // memory is shared. Two gates:
            //  - word.length >= 2: single chars stay with the word engine
            //  - matched >= composing.length: only fully-consumed buffers
            //    align the key with the committed text — committing a
            //    prefix (e.g. 我想吃饭 from 我想吃饭了) leaves a remainder
            //    whose digits would otherwise be misattributed.
            val digits = phraseKeyFor(composing.toString())
            if (word.length >= 2 &&
                matched >= composing.length &&
                digits.length >= UserPhraseCore.MIN_KEY_DIGITS
            ) {
                val learnedPinyin = candidate.pinyin.replace("'", "")
                userPhrases?.learn(digits, learnedPinyin, word)
                userPhrases?.schedulePersist()
            }
        }

        if (matched >= composing.length) {
            // Nothing left: clear memory + UI only (the editor already holds the word).
            clearInternalComposingState()
        } else {
            // Consume the matched prefix and re-compose the remaining pinyin.
            composing.delete(0, matched)
            refreshCandidates()
        }
        collapseGrid()
    }

    /**
     * Commit text replacing the IME-managed active composing span.
     * Must be used whenever this IME owns a composing span at the cursor.
     */
    private fun commitComposing(text: String): Boolean {
        return currentInputConnection?.commitText(text, 1) == true
    }

    /**
     * Commit text when the caller guarantees there is no IME-managed
     * active composing span. Never calls finishComposingText() first.
     */
    private fun commitDirect(text: String): Boolean {
        return currentInputConnection?.commitText(text, 1) == true
    }

    private fun setComposingToIc(text: String) {
        val ic = currentInputConnection ?: return
        if (text.isEmpty()) {
            // Removing/cancelling: replace with empty composing first, then end it.
            ic.setComposingText("", 1)
            ic.finishComposingText()
        } else {
            ic.setComposingText(text, 1)
        }
    }

    /** Clears only in-memory composing state; never touches the editor. */
    private fun clearInternalComposingState() {
        composing.clear()
        candidates = emptyList()
        releaseT9Chain()
        updateComposingUi()
        updateT9SyllableUi()
        updateCandidatesUi()
        collapseGrid()
    }

    /** Cancels the editor composing span and clears internal state. */
    private fun cancelComposingInEditor() {
        if (composing.isNotEmpty()) {
            currentInputConnection?.setComposingText("", 1)
            currentInputConnection?.finishComposingText()
        }
        clearInternalComposingState()
    }

    private fun clearComposing(updateIc: Boolean = true) {
        if (updateIc) {
            cancelComposingInEditor()
        } else {
            clearInternalComposingState()
        }
    }

    private fun updateComposingUi(overrideText: String? = null) {
        val tv = composingView ?: return
        if (!prefs.showComposing || composing.isEmpty() || sensitiveInput) {
            tv.visibility = View.GONE
            tv.text = ""
        } else {
            tv.visibility = View.VISIBLE
            // A locked T9 chain shows as the chosen pinyin; otherwise the
            // raw buffer is formatted with syllable separators.
            tv.text = overrideText ?: engine.formatComposing(composing.toString())
        }
    }

    private fun updateCandidatesUi() {
        if (sensitiveInput) {
            candidates = emptyList()
        }
        // Keep the bar's layout space (INVISIBLE, not GONE) so the IME
        // window height never jumps while typing.
        if (candidates.isEmpty()) {
            candidateBar?.visibility = View.INVISIBLE
            candidateGrid?.visibility = View.GONE
            gridExpanded = false
            updateExpandButton()
            stripAdapter?.submit(emptyList())
            gridAdapter?.submit(emptyList())
            return
        }
        candidateBar?.visibility = View.VISIBLE
        stripAdapter?.submit(candidates)
        gridAdapter?.submit(candidates)
        if (gridExpanded) {
            candidateGrid?.visibility = View.VISIBLE
        } else {
            candidateGrid?.visibility = View.GONE
        }
        updateExpandButton()
    }

    /** Keeps chevron icon, content description and activated state in sync. */
    private fun updateExpandButton() {
        val btn = expandBtn ?: return
        btn.setImageResource(if (gridExpanded) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down)
        btn.contentDescription =
            getString(if (gridExpanded) R.string.collapse_candidates else R.string.expand_candidates)
        btn.isActivated = gridExpanded
    }

    private fun toggleGrid() {
        if (candidates.isEmpty()) return
        gridExpanded = !gridExpanded
        updateCandidatesUi()
    }

    private fun collapseGrid() {
        if (!gridExpanded) return
        gridExpanded = false
        candidateGrid?.visibility = View.GONE
        updateExpandButton()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val e = event ?: return super.onKeyDown(keyCode, event)

        // Ctrl/Alt/Meta shortcuts (e.g. Ctrl+A/C/V) go to the system.
        if (e.isCtrlPressed || e.isAltPressed || e.isMetaPressed) {
            return super.onKeyDown(keyCode, event)
        }

        when (keyCode) {
            KeyEvent.KEYCODE_DEL -> {
                if (composing.isNotEmpty()) {
                    pendingHardKeyUp = keyCode
                    onDelete()
                    return true
                }
                // No composing: keep the editor's native behavior.
                return super.onKeyDown(keyCode, event)
            }
            KeyEvent.KEYCODE_SPACE -> {
                if (composing.isNotEmpty()) {
                    pendingHardKeyUp = keyCode
                    onSpace()
                    return true
                }
                return super.onKeyDown(keyCode, event)
            }
            KeyEvent.KEYCODE_ENTER -> {
                if (composing.isNotEmpty()) {
                    pendingHardKeyUp = keyCode
                    onEnter()
                    return true
                }
                return super.onKeyDown(keyCode, event)
            }
        }

        val unicode = e.unicodeChar
        if (unicode != 0 && !e.isShiftPressed && !e.isAltPressed) {
            val ch = unicode.toChar()
            if (ch in '0'..'9') {
                if (chineseMode && chineseComposingAllowed &&
                    keyboardView?.board == KeyboardView.Board.T9
                ) {
                    if (ch == '0') {
                        // Classic keypad: 0 acts as space.
                        pendingHardKeyUp = keyCode
                        onSpace()
                    } else if (e.repeatCount == 0) {
                        pendingHardKeyUp = keyCode
                        appendPinyin(ch)
                    }
                    return true
                }
                return super.onKeyDown(keyCode, event)
            }
            if (ch in 'a'..'z' || ch in 'A'..'Z') {
                // Consume physical letters whenever Chinese composing is
                // allowed in this field, so the FIRST letter also starts a
                // pinyin buffer. Otherwise the system handles the key and
                // keeps layout / dead-key / repeat semantics intact.
                if (chineseMode && chineseComposingAllowed) {
                    if (keyboardView?.board == KeyboardView.Board.T9) {
                        // T9 buffer holds digits: a hardware letter maps to
                        // its keypad digit, i.e. behaves like that key press.
                        if (e.repeatCount == 0) {
                            pendingHardKeyUp = keyCode
                            appendPinyin(T9Map.digitOf(ch.lowercaseChar()))
                        }
                    } else if (e.repeatCount == 0) {
                        pendingHardKeyUp = keyCode
                        appendPinyin(ch.lowercaseChar())
                    }
                    return true
                }
                return super.onKeyDown(keyCode, event)
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (pendingHardKeyUp == keyCode) {
            pendingHardKeyUp = KeyEvent.KEYCODE_UNKNOWN
            return true
        }
        return super.onKeyUp(keyCode, event)
    }
}
