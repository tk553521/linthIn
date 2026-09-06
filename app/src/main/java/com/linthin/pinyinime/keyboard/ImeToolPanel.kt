package com.linthin.pinyinime.keyboard

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.linthin.pinyinime.R
import com.linthin.pinyinime.prefs.ImePrefs
import com.linthin.pinyinime.ui.AppUi

/** Replaces the keys at the same height; tools never grow the IME over the editor. */
class ImeToolPanel(context: Context, private val listener: Listener) : LinearLayout(context) {
    constructor(context: Context) : this(context, EMPTY_LISTENER)

    companion object {
        private val EMPTY_LISTENER = object : Listener {
            override fun onCloseTools() {}
            override fun onChooseLayout(board: KeyboardView.Board) {}
            override fun onOpenSettings(section: String) {}
            override fun onToggleIncognito() {}
            override fun onPasteClip(text: String) {}
            override fun onInsertPhrase(text: String) {}
            override fun onEditText(action: EditAction) {}
        }
    }
    enum class Page { TOOLS, CLIPBOARD, PHRASES, EDIT }
    enum class EditAction { SELECT_ALL, COPY, CUT, PASTE, LEFT, RIGHT }

    interface Listener {
        fun onCloseTools()
        fun onChooseLayout(board: KeyboardView.Board)
        fun onOpenSettings(section: String)
        fun onToggleIncognito()
        fun onPasteClip(text: String)
        fun onInsertPhrase(text: String)
        fun onEditText(action: EditAction)
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(context.getColor(R.color.keyboard_bg))
        setPadding(d(12), 0, d(12), d(8))
    }

    fun render(page: Page, prefs: ImePrefs, board: KeyboardView.Board, clip: String?, sensitive: Boolean) {
        removeAllViews()
        val header = AppUi.row(context)
        val title = when (page) {
            Page.TOOLS -> R.string.ime_tools
            Page.CLIPBOARD -> R.string.ime_clipboard
            Page.PHRASES -> R.string.ime_phrases
            Page.EDIT -> R.string.ime_edit
        }
        header.addView(label(title, 17f, medium = true).apply {
            ViewCompat.setAccessibilityHeading(this, true)
        }, LayoutParams(0, -2, 1f))
        if (page == Page.PHRASES) {
            header.addView(AppUi.iconButton(context, R.drawable.ic_plus, R.string.ime_phrases_manage,
                R.color.keyboard_bg, R.color.primary).apply {
                setOnClickListener { listener.onOpenSettings("phrases") }
            }, LayoutParams(d(48), d(48)))
        }
        header.addView(AppUi.iconButton(context, R.drawable.ic_x, R.string.ime_back_keyboard,
            R.color.keyboard_bg).apply { setOnClickListener { listener.onCloseTools() } }, LayoutParams(d(48), d(48)))
        addView(header, LayoutParams(-1, d(48)))
        val scroll = ScrollView(context).apply { isFillViewport = true }
        val body = AppUi.column(context)
        scroll.addView(body, FrameLayout.LayoutParams(-1, -2))
        addView(scroll, LayoutParams(-1, 0, 1f))
        when (page) {
            Page.TOOLS -> {
                addGrid(body, listOf(
                    Tool(R.drawable.ic_keyboard, R.string.ime_layout_qwerty, board == KeyboardView.Board.LETTERS) { listener.onChooseLayout(KeyboardView.Board.LETTERS) },
                    Tool(R.drawable.ic_grid, R.string.ime_layout_t9, board == KeyboardView.Board.T9) { listener.onChooseLayout(KeyboardView.Board.T9) },
                    Tool(R.drawable.ic_type, R.string.ime_layout_number, board == KeyboardView.Board.NUMBER) { listener.onChooseLayout(KeyboardView.Board.NUMBER) },
                    Tool(R.drawable.ic_shield, R.string.ime_incognito, prefs.incognito) { listener.onToggleIncognito() },
                    Tool(R.drawable.ic_palette, R.string.ime_appearance) { listener.onOpenSettings("appearance") },
                    Tool(R.drawable.ic_sliders, R.string.ime_input_settings) { listener.onOpenSettings("input") }
                ))
            }
            Page.CLIPBOARD -> {
                when {
                    sensitive -> empty(body, R.drawable.ic_shield, R.string.ime_clipboard_password)
                    clip.isNullOrEmpty() -> empty(body, R.drawable.ic_clipboard, R.string.ime_clipboard_empty, R.string.ime_clipboard_detail)
                    else -> {
                        body.addView(label(R.string.ime_clipboard_current, 12f, R.color.text_secondary), full().apply { bottomMargin = d(8) })
                        body.addView(AppUi.text(context, clip.take(600), 16f).apply {
                            maxLines = 4
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            background = AppUi.ripple(context)
                            setPadding(d(16), d(14), d(16), d(14))
                            minimumHeight = d(72)
                            isFocusable = true
                            setOnClickListener { listener.onPasteClip(clip) }
                        }, full())
                    }
                }
                body.addView(label(R.string.ime_clipboard_footer, 11f, R.color.text_secondary).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, d(14), 0, d(6))
                }, full())
            }
            Page.PHRASES -> {
                when {
                    sensitive -> empty(body, R.drawable.ic_shield, R.string.ime_phrases_password)
                    prefs.customPhrases.isEmpty() -> {
                        empty(body, R.drawable.ic_book_open, R.string.ime_phrases_empty, R.string.ime_phrases_detail)
                        body.addView(AppUi.button(context, R.string.ime_phrases_manage, false).apply {
                            setOnClickListener { listener.onOpenSettings("phrases") }
                        }, full().apply { topMargin = d(12) })
                    }
                    else -> prefs.customPhrases.forEach { phrase ->
                        body.addView(AppUi.text(context, phrase, 15f).apply {
                            background = AppUi.ripple(context)
                            setPadding(d(15), d(14), d(15), d(14))
                            minimumHeight = d(48)
                            isFocusable = true
                            maxLines = 3
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setOnClickListener { listener.onInsertPhrase(phrase) }
                        }, full().apply { bottomMargin = d(7) })
                    }
                }
            }
            Page.EDIT -> {
                addGrid(body, listOf(
                    Tool(R.drawable.ic_select_all, R.string.ime_select_all) { listener.onEditText(EditAction.SELECT_ALL) },
                    Tool(R.drawable.ic_copy, R.string.key_copy) { listener.onEditText(EditAction.COPY) },
                    Tool(R.drawable.ic_cut, R.string.ime_cut) { listener.onEditText(EditAction.CUT) },
                    Tool(R.drawable.ic_cursor_left, R.string.ime_move_left) { listener.onEditText(EditAction.LEFT) },
                    Tool(R.drawable.ic_paste, R.string.key_paste) { listener.onEditText(EditAction.PASTE) },
                    Tool(R.drawable.ic_cursor_right, R.string.ime_move_right) { listener.onEditText(EditAction.RIGHT) }
                ))
                body.addView(label(R.string.ime_edit_hint, 11f, R.color.text_secondary).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, d(8), 0, 0)
                }, full())
            }
        }
    }

    private data class Tool(val icon: Int, val title: Int, val selected: Boolean = false, val click: () -> Unit)

    private fun addGrid(parent: LinearLayout, tools: List<Tool>) {
        tools.chunked(3).forEach { group ->
            val row = AppUi.row(context)
            group.forEach { tool ->
                val cell = AppUi.column(context).apply {
                    gravity = Gravity.CENTER
                    background = AppUi.ripple(context, if (tool.selected) R.color.primary_light else R.color.surface, 14)
                    isSelected = tool.selected
                    isFocusable = true
                    contentDescription = context.getString(tool.title)
                    setOnClickListener { tool.click() }
                    addView(AppUi.icon(context, tool.icon, if (tool.selected) R.color.primary else R.color.on_surface),
                        LayoutParams(d(24), d(24)))
                    addView(label(tool.title, 12f, if (tool.selected) R.color.primary else R.color.on_surface).apply {
                        gravity = Gravity.CENTER
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LayoutParams(-1, -2).apply { topMargin = d(8) })
                }
                row.addView(cell, LayoutParams(0, d(76), 1f).apply { setMargins(d(3), d(3), d(3), d(3)) })
            }
            parent.addView(row, full())
        }
    }

    private fun empty(parent: LinearLayout, icon: Int, title: Int, detail: Int? = null) {
        val box = AppUi.column(context).apply {
            gravity = Gravity.CENTER
            setPadding(d(12), d(14), d(12), d(8))
            addView(AppUi.icon(context, icon, R.color.primary), LayoutParams(d(32), d(32)))
            addView(label(title, 16f, medium = true).apply { gravity = Gravity.CENTER },
                full().apply { topMargin = d(12) })
            if (detail != null) addView(label(detail, 12f, R.color.text_secondary).apply { gravity = Gravity.CENTER },
                full().apply { topMargin = d(8) })
        }
        parent.addView(box, full())
    }

    private fun label(value: Int, size: Float, color: Int = R.color.on_surface, medium: Boolean = false): TextView =
        AppUi.text(context, context.getString(value), size, color, medium)
    private fun d(value: Int) = AppUi.dp(context, value)
    private fun full() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
}
