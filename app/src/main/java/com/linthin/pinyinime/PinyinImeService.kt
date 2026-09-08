package com.linthin.pinyinime

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.text.InputType
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.HorizontalScrollView
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.core.view.WindowCompat
import com.linthin.pinyinime.engine.Candidate
import com.linthin.pinyinime.engine.ClipboardCore
import com.linthin.pinyinime.engine.PinyinDictionary
import com.linthin.pinyinime.engine.PinyinEngine
import com.linthin.pinyinime.engine.PinyinNormalizer
import com.linthin.pinyinime.engine.SentenceComposer
import com.linthin.pinyinime.engine.T9Map
import com.linthin.pinyinime.engine.UserDictionary
import com.linthin.pinyinime.engine.UserPhraseCore
import com.linthin.pinyinime.engine.UserPhrases
import com.linthin.pinyinime.keyboard.CandidateAdapter
import com.linthin.pinyinime.keyboard.EditorFieldPolicy
import com.linthin.pinyinime.keyboard.ImeToolPanel
import com.linthin.pinyinime.keyboard.KeyDef
import com.linthin.pinyinime.keyboard.KeyType
import com.linthin.pinyinime.keyboard.KeyboardView
import com.linthin.pinyinime.prefs.ImePrefs
import com.linthin.pinyinime.ui.SettingsActivity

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
    ImeToolPanel.Listener,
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
    private var toolbar: View? = null
    private var modeLabel: TextView? = null
    private var toolPanelHost: FrameLayout? = null
    private var toolPanel: ImeToolPanel? = null
    private var activeTool: ImeToolPanel.Page? = null
    private var bodyHeight = 0
    private var lastInputType: Int? = null
    private var resetBoardOnStartView = true
    private var symbolReturnBoard = KeyboardView.Board.LETTERS
    private lateinit var inputUiContext: Context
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
    private var leadingCandidates: List<Candidate> = emptyList()
    private var candidateLimit = CANDIDATE_PAGE_SIZE
    private var hasMoreCandidates = false
    private var candidatePageScheduled = false
    private var candidateGeneration = 0L
    private var candidateCommitInProgress = false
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

        private const val CANDIDATE_PAGE_SIZE = 60
        private const val CANDIDATE_PREFETCH_DISTANCE = 8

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
        parseEditorInfo(currentInputEditorInfo)
        if (key == ImePrefs.KEY_THEME_MODE && inputView != null) {
            keyboardView?.cancelPendingActions()
            setInputView(onCreateInputView())
        }
        applyKeyboardPreferences()
        if (key == ImePrefs.KEY_KEYBOARD_LAYOUT && chineseComposingAllowed) {
            val preferred = preferredBoard()
            if (keyboardView?.board != preferred) {
                if (preferred == KeyboardView.Board.T9) onT9Switch() else {
                    if (finishCompositionForTool()) keyboardView?.board = preferred
                }
            }
        }
        if (key == ImePrefs.KEY_INCOGNITO || key == ImePrefs.KEY_CLIPBOARD_SUGGEST) {
            currentClipText = if (shouldReadClipboardAutomatically() && isInputViewShown) readClipText() else null
        }
        if (key == ImePrefs.KEY_FUZZY || key == ImePrefs.KEY_INCOGNITO) refreshCandidates()
        updateComposingUi()
        updateClipboardSuggestion()
        updateModeLabel()
        renderToolPanel()
    }

    override fun onCreateInputView(): View {
        val previousBoard = keyboardView?.board
        activeTool = null
        gridExpanded = false
        bodyHeight = 0
        inputUiContext = themedInputContext()
        val view = LayoutInflater.from(inputUiContext).inflate(R.layout.input_view, null)
        inputView = view
        composingView = view.findViewById(R.id.composing_text)
        candidateBar = view.findViewById(R.id.candidate_bar)
        candidateList = view.findViewById(R.id.candidate_list)
        candidateGrid = view.findViewById(R.id.candidate_grid)
        expandBtn = view.findViewById(R.id.btn_expand_candidates)
        keyboardView = view.findViewById(R.id.keyboard_view)
        toolbar = view.findViewById(R.id.ime_toolbar)
        modeLabel = view.findViewById(R.id.input_mode_label)
        toolPanelHost = view.findViewById(R.id.tool_panel_host)
        toolPanel = ImeToolPanel(inputUiContext, this).also {
            toolPanelHost?.addView(it, FrameLayout.LayoutParams(-1, -1))
        }
        view.findViewById<View>(R.id.btn_tools).setOnClickListener { showToolPanel(ImeToolPanel.Page.TOOLS) }
        view.findViewById<View>(R.id.btn_clipboard).setOnClickListener { showToolPanel(ImeToolPanel.Page.CLIPBOARD) }
        view.findViewById<View>(R.id.btn_phrases).setOnClickListener { showToolPanel(ImeToolPanel.Page.PHRASES) }
        view.findViewById<View>(R.id.btn_edit).setOnClickListener { showToolPanel(ImeToolPanel.Page.EDIT) }
        view.findViewById<View>(R.id.btn_hide).setOnClickListener { requestHideSelf(0) }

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
            addOnScrollListener(candidatePagingListener())
        }
        candidateGrid?.apply {
            layoutManager = GridLayoutManager(inputUiContext, 4).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int {
                        val word = gridAdapter?.currentList?.getOrNull(position)?.word.orEmpty()
                        return when {
                            word.length > 8 -> 4
                            word.length > 3 -> 2
                            else -> 1
                        }
                    }
                }
            }
            adapter = gridAdapter
            addOnScrollListener(candidatePagingListener())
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
        val policy = fieldPolicy()
        keyboardView?.board = previousBoard ?: policy.board
        keyboardView?.phoneMode = policy.phone
        applyKeyboardPreferences()
        window?.window?.let { imeWindow ->
            imeWindow.navigationBarColor = inputUiContext.getColor(
                if (Build.VERSION.SDK_INT >= 26) R.color.keyboard_bg else R.color.hero_bg
            )
            WindowCompat.getInsetsController(imeWindow, imeWindow.decorView).isAppearanceLightNavigationBars =
                inputUiContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
        }
        updateModeLabel()
        updateComposingUi()
        updateCandidatesUi()
        updateT9SyllableUi()
        renderToolPanel()
        return view
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        val inputType = attribute?.inputType ?: InputType.TYPE_NULL
        val fieldChanged = inputType != lastInputType
        lastInputType = inputType
        resetBoardOnStartView = !restarting || fieldChanged
        parseEditorInfo(attribute)
        // A held key must never leak into the next field (M09).
        keyboardView?.cancelPendingActions()
        if (resetBoardOnStartView) {
            clearComposing(updateIc = restarting)
            activeTool = null
            // Respect the user's layout in text fields and the editor's field type.
            keyboardView?.board = fieldPolicy().board
            shiftOn = false
            capsLock = false
            keyboardView?.shiftOn = false
            keyboardView?.capsLock = false
            chineseMode = chineseComposingAllowed
            keyboardView?.chineseMode = chineseMode
            gridExpanded = false
        }
        applyKeyboardPreferences()
        updateModeLabel()
        updateBodyVisibility()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        parseEditorInfo(info)
        engine.fuzzyEnabled = prefs.fuzzyPinyin
        if (resetBoardOnStartView) {
            keyboardView?.board = fieldPolicy().board
            chineseMode = chineseComposingAllowed
        }
        resetBoardOnStartView = false
        keyboardView?.phoneMode = fieldPolicy().phone
        applyKeyboardPreferences()
        keyboardView?.chineseMode = chineseMode
        // onStartInput clears state for a new editor. Reopening this same
        // composition must retain its selected syllables and candidate pages.
        updateT9SyllableUi()
        updateCandidatesUi()
        updateComposingUi()
        // Editor changed: re-evaluate the clipboard chip for this field
        // (password fields hide it, normal fields show it again).
        updateClipboardSuggestion()
        updateModeLabel()
        renderToolPanel()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        // Only cancel pending touch tasks and collapse the grid; do NOT
        // finalize raw pinyin here (C3 / D2).
        keyboardView?.cancelPendingActions()
        activeTool = null
        collapseGrid()
        updateBodyVisibility()
    }

    override fun onFinishInput() {
        cancelComposingInEditor()
        pendingHardKeyUp = KeyEvent.KEYCODE_UNKNOWN
        super.onFinishInput()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
                                   candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // Some editors report selection changes synchronously even inside a batch edit.
        // Replacing a prefix and installing its remainder is one IME operation.
        if (candidateCommitInProgress) return
        // Editors can clear their text or move the caret without sending a key to the IME.
        if (composing.isNotEmpty() &&
            (newSelStart != candidatesEnd || newSelEnd != candidatesEnd || candidatesStart < 0)) {
            currentInputConnection?.finishComposingText()
            clearInternalComposingState()
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    /**
     * Parses the current editor's input type into per-session flags:
     * legacy key mode, sensitive (password) input, learning allowance and
     * whether Chinese composing is permitted.
     */
    @SuppressLint("InlinedApi")
    private fun parseEditorInfo(info: EditorInfo?) {
        val policy = EditorFieldPolicy.from(info, prefs.keyboardLayout == ImePrefs.LAYOUT_T9, prefs.incognito)
        legacyKeyMode = policy.legacy
        sensitiveInput = policy.sensitive
        learningAllowed = policy.learningAllowed
        chineseComposingAllowed = policy.chineseAllowed
        editorAction = policy.action
        keyboardView?.enterLabel = getString(policy.enterLabel)
    }

    private fun fieldPolicy() = EditorFieldPolicy.from(
        currentInputEditorInfo, prefs.keyboardLayout == ImePrefs.LAYOUT_T9, prefs.incognito
    )

    private fun preferredBoard() = if (prefs.keyboardLayout == ImePrefs.LAYOUT_T9)
        KeyboardView.Board.T9 else KeyboardView.Board.LETTERS

    private fun themedInputContext(): Context {
        val configuration = Configuration(resources.configuration)
        val nightMode = when (prefs.themeMode) {
            ImePrefs.THEME_LIGHT -> Configuration.UI_MODE_NIGHT_NO
            ImePrefs.THEME_DARK -> Configuration.UI_MODE_NIGHT_YES
            else -> configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        }
        configuration.uiMode = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
        return ContextThemeWrapper(createConfigurationContext(configuration), R.style.Theme_LinthPinyinIME)
    }

    private fun applyKeyboardPreferences() {
        keyboardView?.apply {
            numberRowEnabled = prefs.numberRow
            keyboardHeightPercent = prefs.keyboardHeightPercent
            hapticEnabled = prefs.hapticFeedback
            soundEnabled = prefs.soundFeedback
            enterLabel = getString(fieldPolicy().enterLabel)
        }
    }

    private fun updateModeLabel() {
        keyboardView?.returnLabel = when {
            keyboardView?.board == KeyboardView.Board.NUMBER && fieldPolicy().board == KeyboardView.Board.NUMBER -> getString(R.string.ime_mode_symbols)
            keyboardView?.board == KeyboardView.Board.SYMBOLS1 || keyboardView?.board == KeyboardView.Board.SYMBOLS2 -> when (symbolReturnBoard) {
                KeyboardView.Board.NUMBER -> "123"
                KeyboardView.Board.T9 -> "拼音"
                else -> "ABC"
            }
            else -> "ABC"
        }
        val label = when {
            sensitiveInput -> R.string.ime_mode_password
            prefs.incognito -> R.string.ime_mode_private
            keyboardView?.board == KeyboardView.Board.NUMBER ->
                if (fieldPolicy().phone) R.string.ime_layout_phone else R.string.ime_layout_number
            keyboardView?.board == KeyboardView.Board.SYMBOLS1 || keyboardView?.board == KeyboardView.Board.SYMBOLS2 -> R.string.ime_mode_symbols
            !chineseMode -> R.string.ime_mode_english
            keyboardView?.board == KeyboardView.Board.T9 -> R.string.ime_layout_t9
            else -> R.string.ime_layout_qwerty
        }
        modeLabel?.setText(label)
    }

    /** Keep the tool/candidate surface as tall as the keyboard it replaces. */
    private fun prepareReplacementHeight(view: View?) {
        val keyboard = keyboardView
        if (keyboard?.visibility == View.VISIBLE && keyboard.height > 0) bodyHeight = keyboard.height
        val height = if (bodyHeight > 0) bodyHeight else dp(240)
        view?.layoutParams = view?.layoutParams?.apply { this.height = height }
    }

    private fun updateBodyVisibility() {
        keyboardView?.visibility = if (gridExpanded || activeTool != null) View.GONE else View.VISIBLE
        candidateGrid?.visibility = if (gridExpanded && activeTool == null) View.VISIBLE else View.GONE
        toolPanelHost?.visibility = if (activeTool != null) View.VISIBLE else View.GONE
    }

    private fun showToolPanel(page: ImeToolPanel.Page) {
        if (activeTool == page) {
            onCloseTools()
            return
        }
        prepareReplacementHeight(toolPanelHost)
        keyboardView?.cancelPendingActions()
        gridExpanded = false
        activeTool = page
        if (page == ImeToolPanel.Page.CLIPBOARD) {
            // Reading a clipboard panel is an explicit user action, including in incognito mode.
            currentClipText = if (sensitiveInput) null else readClipText()
        }
        renderToolPanel()
        updateCandidatesUi()
        updateBodyVisibility()
    }

    private fun renderToolPanel() {
        val page = activeTool ?: return
        toolPanel?.render(page, prefs, keyboardView?.board ?: preferredBoard(), currentClipText, sensitiveInput)
    }

    override fun onCloseTools() {
        activeTool = null
        updateCandidatesUi()
        updateBodyVisibility()
    }

    override fun onChooseLayout(board: KeyboardView.Board) {
        if (board == KeyboardView.Board.T9) {
            chineseMode = chineseComposingAllowed
            onT9Switch()
        } else {
            if (!finishCompositionForTool()) return
            keyboardView?.board = board
            if (board == KeyboardView.Board.LETTERS) {
                chineseMode = chineseComposingAllowed
                prefs.keyboardLayout = ImePrefs.LAYOUT_QWERTY
            }
        }
        keyboardView?.chineseMode = chineseMode
        updateModeLabel()
        onCloseTools()
    }

    override fun onOpenSettings(section: String) {
        startActivity(Intent(this, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_SECTION, section)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        requestHideSelf(0)
    }

    override fun onToggleIncognito() {
        prefs.incognito = !prefs.incognito
        Toast.makeText(this, if (prefs.incognito) R.string.ime_incognito_on else R.string.ime_incognito_off,
            Toast.LENGTH_SHORT).show()
    }

    override fun onPasteClip(text: String) = pasteText(text)

    override fun onInsertPhrase(text: String) {
        if (sensitiveInput) return
        if (!finishCompositionForTool()) return
        val filtered = filterForField(text)
        if (filtered.isNotEmpty()) {
            commitDirect(filtered)
            onCloseTools()
        } else Toast.makeText(this, R.string.toast_paste_filtered, Toast.LENGTH_SHORT).show()
    }

    override fun onEditText(action: ImeToolPanel.EditAction) {
        when (action) {
            ImeToolPanel.EditAction.COPY -> onCopyKey()
            ImeToolPanel.EditAction.PASTE -> onPasteKey()
            ImeToolPanel.EditAction.LEFT -> onMoveCursor(-1)
            ImeToolPanel.EditAction.RIGHT -> onMoveCursor(1)
            ImeToolPanel.EditAction.SELECT_ALL -> {
                if (finishCompositionForTool()) currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
            }
            ImeToolPanel.EditAction.CUT -> {
                if (sensitiveInput) {
                    Toast.makeText(this, R.string.toast_copy_forbidden, Toast.LENGTH_SHORT).show()
                } else if (finishCompositionForTool()) {
                    currentInputConnection?.performContextMenuAction(android.R.id.cut)
                }
            }
        }
    }

    override fun onMoveCursor(delta: Int) {
        if (delta == 0 || !finishCompositionForTool()) return
        val ic = currentInputConnection ?: return
        val key = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(delta).coerceAtMost(40)) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
    }

    /** A layout/tool operation must never discard an unfinished input buffer. */
    private fun finishCompositionForTool(): Boolean {
        if (composing.isEmpty()) return true
        val first = candidates.firstOrNull()?.takeIf { it.matchedLength >= composing.length }
        if (first != null) {
            commitCandidate(first)
            return composing.isEmpty()
        }
        if (!commitComposing(composing.toString())) return false
        clearInternalComposingState()
        return true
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
                val board = keyboardView?.board
                val fromSymbols = board == KeyboardView.Board.SYMBOLS1 || board == KeyboardView.Board.SYMBOLS2
                if (board == KeyboardView.Board.NUMBER && fieldPolicy().board == KeyboardView.Board.NUMBER) {
                    onSymbolSwitch()
                } else if (finishCompositionForTool()) {
                    // ABC on the nine-key board gives direct English typing.
                    if (board == KeyboardView.Board.T9) chineseMode = false
                    keyboardView?.board = when {
                        fromSymbols -> symbolReturnBoard
                        chineseMode && chineseComposingAllowed -> preferredBoard()
                        else -> KeyboardView.Board.LETTERS
                    }
                    keyboardView?.chineseMode = chineseMode
                }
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
        updateModeLabel()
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
        filterForField(" ").takeIf { it.isNotEmpty() }?.let { commitDirect(it) }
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
        if (keyboardView?.board == KeyboardView.Board.T9 && !chineseMode) {
            keyboardView?.board = KeyboardView.Board.LETTERS
        } else if (chineseMode && chineseComposingAllowed && keyboardView?.board == KeyboardView.Board.LETTERS) {
            keyboardView?.board = preferredBoard()
        }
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
        if (!finishCompositionForTool()) return
        when (kv.board) {
            KeyboardView.Board.LETTERS, KeyboardView.Board.T9, KeyboardView.Board.NUMBER -> {
                symbolReturnBoard = kv.board
                kv.board = KeyboardView.Board.SYMBOLS1
            }
            KeyboardView.Board.SYMBOLS1 -> kv.board = KeyboardView.Board.SYMBOLS2
            KeyboardView.Board.SYMBOLS2 -> {
                // "123" / "符" on page2 returns to page1
                kv.board = KeyboardView.Board.SYMBOLS1
            }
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
        if (chineseComposingAllowed && prefs.keyboardLayout != ImePrefs.LAYOUT_T9) {
            prefs.keyboardLayout = ImePrefs.LAYOUT_T9
        }
        // refreshCandidates() re-searches with engine.searchT9 on the digit
        // buffer and re-sets the editor composing span to the digit string.
        refreshCandidates()
    }

    // ------------------------------------------------------------------
    // Clipboard: copy / paste / suggestion chip (剪贴板)
    // ------------------------------------------------------------------

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        currentClipText = if (shouldReadClipboardAutomatically() ||
            (activeTool == ImeToolPanel.Page.CLIPBOARD && !sensitiveInput)) readClipText() else null
        updateClipboardSuggestion()
        if (activeTool == ImeToolPanel.Page.CLIPBOARD) renderToolPanel()
    }

    private fun shouldReadClipboardAutomatically() =
        prefs.clipboardSuggest && !prefs.incognito && !sensitiveInput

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
        currentClipText = if (shouldReadClipboardAutomatically()) readClipText() else null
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
        currentClipText = null
        activeTool = null
        updateBodyVisibility()
    }

    /**
     * Refreshes the suggestion chip. Called on window show, clip change,
     * and editor change — the gate lives in [ClipboardCore].
     */
    private fun updateClipboardSuggestion() {
        val bar = clipboardBar ?: return
        val text = clipboardCore.suggestion(
            clip = currentClipText,
            enabled = prefs.clipboardSuggest && !prefs.incognito && composing.isEmpty() && activeTool == null,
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
        pasteText(text)
    }

    /** Paste the displayed snapshot when a clipboard preview is tapped. */
    private fun pasteText(text: String) {
        if (sensitiveInput) {
            Toast.makeText(this, R.string.toast_paste_forbidden, Toast.LENGTH_SHORT).show()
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
        val options = (listOfNotNull(selectedT9Chain) +
            runCatching { engine.t9SyllableOptions(raw) }.getOrDefault(emptyList())).distinct()
        if (options.isEmpty()) {
            bar.removeAllViews()
            scroll?.visibility = View.GONE
            return
        }
        bar.removeAllViews()
        for (chain in options) {
            val chip = TextView(inputUiContext)
            chip.text = chain
            chip.textSize = 12f
            chip.setTextColor(inputUiContext.getColor(R.color.composing_text))
            chip.setBackgroundResource(
                if (chain == selectedT9Chain) {
                    R.drawable.bg_chip_selected
                } else {
                    R.drawable.bg_chip
                }
            )
            if (chain == selectedT9Chain) {
                chip.setTextColor(inputUiContext.getColor(R.color.action_text))
            }
            chip.setPadding(dp(12), dp(8), dp(12), dp(8))
            chip.gravity = android.view.Gravity.CENTER
            chip.minHeight = dp(40)
            chip.isSelected = chain == selectedT9Chain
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
        resetCandidatePages()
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
        val lockedChain = selectedT9Chain?.takeIf { isT9 }

        // Layer 0 — remembered sentences: an exact previous match for this
        // very key sequence comes back first (长句/高频句记忆). The memory
        // key is always the digit mapping so both boards share it.
        var combined: List<Candidate> = emptyList()
        val phraseKey = phraseKeyFor(raw)
        var phrases = if (learningAllowed) {
            // Filter before paging: the first few T9 collisions may all spell
            // something different from the explicitly typed pinyin.
            userPhrases?.lookup(phraseKey, Int.MAX_VALUE)
        } else {
            null
        }
        // A locked chain narrows remembered phrases too (wo'bao must not
        // recall 我草/wocao phrases).
        val requestedPinyin = if (isT9) lockedChain?.let(PinyinNormalizer::normalizeLetters)
            else PinyinNormalizer.normalizeLetters(raw)
        if (requestedPinyin != null && !phrases.isNullOrEmpty()) {
            phrases = phrases.filter { p ->
                PinyinNormalizer.normalizeLetters(p.pinyin) == requestedPinyin &&
                    (lockedChain == null || engine.matchesSyllableChain(p.text, lockedChain))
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
        val chainPinyin = lockedChain?.let(PinyinNormalizer::normalizeLetters)
        // Sentence layer obeys the same lock: a locked chain hides
        // sentences spelling a different chain (wo'bao must not surface
        // 卧槽/我操).
        val filteredSentenceCandidates = if (lockedChain != null && chainPinyin != null) {
            sentenceCandidates.filter {
                PinyinNormalizer.normalizeLetters(it.pinyin) == chainPinyin &&
                    engine.matchesSyllableChain(it.word, lockedChain)
            }
        } else {
            sentenceCandidates
        }
        // Remembered first, then full-coverage sentence paths, then
        // word-level fallbacks — memory never hides dictionary candidates.
        leadingCandidates = mergeCandidates(
            combined,
            filteredSentenceCandidates.filter { it.matchedLength >= raw.length } +
                filteredSentenceCandidates.filterNot { it.matchedLength >= raw.length },
            emptyList()
        )
        updateCandidatePage()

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
        candidateList?.scrollToPosition(0)
        candidateGrid?.scrollToPosition(0)
    }

    private fun resetCandidatePages() {
        candidateGeneration++
        candidatePageScheduled = false
        candidateLimit = CANDIDATE_PAGE_SIZE
        hasMoreCandidates = false
        leadingCandidates = emptyList()
    }

    /** Fetch the locked pinyin before applying a limit, so rare homophones remain reachable. */
    private fun updateCandidatePage() {
        val raw = composing.toString()
        val chain = selectedT9Chain
        val queryLimit = candidateLimit + 1
        val words = when {
            keyboardView?.board != KeyboardView.Board.T9 -> engine.search(raw, queryLimit)
            chain != null -> engine.searchT9Chain(raw, chain, queryLimit)
            else -> engine.searchT9(raw, queryLimit)
        }
        val available = mergeCandidates(leadingCandidates, emptyList(), words)
        hasMoreCandidates = available.size > candidateLimit
        candidates = available.take(candidateLimit)
    }

    /** Paging changes the visible list only; it must not reset the editor's composing span. */
    private fun loadMoreCandidates() {
        if (!hasMoreCandidates || composing.isEmpty() || sensitiveInput) return
        candidateLimit += CANDIDATE_PAGE_SIZE
        updateCandidatePage()
        updateCandidatesUi(preserveScroll = true)
    }

    private fun candidatePagingListener() = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            scheduleCandidatePage(recyclerView)
        }

        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (newState == RecyclerView.SCROLL_STATE_IDLE) scheduleCandidatePage(recyclerView)
        }
    }

    private fun scheduleCandidatePage(recyclerView: RecyclerView) {
        if (!hasMoreCandidates || candidatePageScheduled) return
        val layout = recyclerView.layoutManager as? LinearLayoutManager ?: return
        val count = recyclerView.adapter?.itemCount ?: return
        // A pending ListAdapter diff still displays the previous query's items.
        if (count == 0 || count != candidates.size ||
            layout.findLastVisibleItemPosition() < count - CANDIDATE_PREFETCH_DISTANCE) return
        candidatePageScheduled = true
        val generation = candidateGeneration
        // RecyclerView may invoke onScrolled during layout; submit the next list afterwards.
        recyclerView.post {
            if (generation != candidateGeneration) return@post
            candidatePageScheduled = false
            loadMoreCandidates()
        }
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
        else T9Map.toDigits(PinyinNormalizer.normalizeLetters(buffer))

    private fun commitCandidate(candidate: Candidate) {
        // A DiffUtil update may finish after the editor or composing buffer changed.
        if (composing.isEmpty() || sensitiveInput || candidate !in candidates) return
        val ic = currentInputConnection ?: return
        val word = candidate.word
        val raw = composing.toString()
        val matched = candidate.matchedLength.coerceIn(1, raw.length)
        val remainingChain = remainingT9Chain(selectedT9Chain, matched)

        candidateCommitInProgress = true
        ic.beginBatchEdit()
        try {
            // Replace the active composing span and install the unconsumed suffix
            // atomically; an intermediate selection callback must not clear it.
            if (!ic.commitText(word, 1)) return
            if (learningAllowed) {
                userDictionary.boost(word, candidate.pinyin)
                val digits = phraseKeyFor(raw)
                // A prefix selection must not teach the whole sequence as that prefix.
                if (word.codePointCount(0, word.length) >= 2 && matched >= raw.length &&
                    digits.length >= UserPhraseCore.MIN_KEY_DIGITS) {
                    val learnedPinyin = PinyinNormalizer.normalizeLetters(candidate.pinyin)
                    userPhrases?.learn(digits, learnedPinyin, word)
                    userPhrases?.schedulePersist()
                }
            }

            if (matched >= raw.length) {
                clearInternalComposingState()
            } else {
                composing.delete(0, matched)
                selectedT9Chain = remainingChain
                refreshCandidates()
            }
            collapseGrid()
        } finally {
            candidateCommitInProgress = false
            ic.endBatchEdit()
        }
    }

    /** Keep the unconsumed syllables of a lock after selecting its prefix. */
    private fun remainingT9Chain(chain: String?, consumed: Int): String? {
        val syllables = chain?.split('\'') ?: return null
        var length = 0
        for ((index, syllable) in syllables.withIndex()) {
            length += T9Map.toDigits(PinyinNormalizer.normalizeLetters(syllable)).length
            if (length == consumed) {
                return syllables.drop(index + 1).joinToString("'").takeIf { it.isNotEmpty() }
            }
            if (length > consumed) return null
        }
        return null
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
        resetCandidatePages()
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
            tv.text = overrideText
                ?: selectedT9Chain?.takeIf { keyboardView?.board == KeyboardView.Board.T9 }
                ?: engine.formatComposing(composing.toString())
        }
    }

    private fun updateCandidatesUi(preserveScroll: Boolean = false) {
        if (sensitiveInput) {
            candidates = emptyList()
        }
        if (candidates.isEmpty()) {
            candidateBar?.visibility = View.GONE
            toolbar?.visibility = View.VISIBLE
            candidateGrid?.visibility = View.GONE
            gridExpanded = false
            updateExpandButton()
            stripAdapter?.submit(emptyList())
            gridAdapter?.submit(emptyList())
            updateBodyVisibility()
            updateClipboardSuggestion()
            return
        }
        candidateBar?.visibility = if (activeTool == null) View.VISIBLE else View.GONE
        toolbar?.visibility = if (activeTool == null) View.GONE else View.VISIBLE
        submitCandidateList(stripAdapter, candidateList, preserveScroll)
        submitCandidateList(gridAdapter, candidateGrid, preserveScroll)
        updateBodyVisibility()
        updateClipboardSuggestion()
        updateExpandButton()
    }

    private fun submitCandidateList(adapter: CandidateAdapter?, view: RecyclerView?, preserveScroll: Boolean) {
        if (adapter == null) return
        if (!preserveScroll || view == null) {
            adapter.submit(candidates)
            return
        }
        val generation = candidateGeneration
        adapter.submit(candidates) {
            if (generation != candidateGeneration) return@submit
            val layout = view.layoutManager as? LinearLayoutManager ?: return@submit
            val anchor = layout.findViewByPosition(layout.findFirstVisibleItemPosition()) ?: return@submit
            val word = (view.getChildViewHolder(anchor) as? CandidateAdapter.VH)?.tv?.text?.toString()
            val position = adapter.currentList.indexOfFirst { it.word == word }
            if (position < 0) return@submit
            val offset = if (layout.orientation == RecyclerView.HORIZONTAL) {
                layout.getDecoratedLeft(anchor) - view.paddingLeft
            } else {
                layout.getDecoratedTop(anchor) - view.paddingTop
            }
            // Capture at diff commit, after any intervening user scroll. GridLayoutManager
            // can otherwise move an existing row when new rows are appended at its end.
            layout.scrollToPositionWithOffset(position, offset)
        }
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
        if (!gridExpanded) prepareReplacementHeight(candidateGrid)
        keyboardView?.cancelPendingActions()
        gridExpanded = !gridExpanded
        updateCandidatesUi()
    }

    private fun collapseGrid() {
        if (!gridExpanded) return
        gridExpanded = false
        candidateGrid?.visibility = View.GONE
        updateBodyVisibility()
        updateExpandButton()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val e = event ?: return super.onKeyDown(keyCode, event)

        // Ctrl/Alt/Meta shortcuts (e.g. Ctrl+A/C/V) go to the system.
        if (e.isCtrlPressed || e.isAltPressed || e.isMetaPressed) {
            return super.onKeyDown(keyCode, event)
        }

        when (keyCode) {
            KeyEvent.KEYCODE_BACK -> {
                if (activeTool != null || gridExpanded) {
                    pendingHardKeyUp = keyCode
                    onCloseTools()
                    collapseGrid()
                    return true
                }
            }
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
