package com.linthin.pinyinime.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.google.android.material.button.MaterialButton
import com.linthin.pinyinime.R
import com.linthin.pinyinime.keyboard.KeyboardView
import com.linthin.pinyinime.prefs.ImePrefs

/** The launcher is an actual setup and keyboard workbench, with live preferences. */
class HomeScreen(context: Context) : ScrollView(context) {
    var onEnable: (() -> Unit)? = null
    var onSelect: (() -> Unit)? = null
    var onTest: (() -> Unit)? = null
    var onOpenSettings: ((String) -> Unit)? = null

    val testInput = EditText(context)
    private val content = AppUi.column(context)
    private val statusTitle = label(R.string.home_setup_title, 20f, R.color.hero_text, true)
    private val statusDetail = label(R.string.home_setup_detail, 13f, R.color.hero_muted)
    private val setupActions = AppUi.row(context)
    private val enableButton = AppUi.button(context, R.string.home_enable)
    private val selectButton = AppUi.button(context, R.string.home_select)
    private val tryButton = AppUi.button(context, R.string.home_try)
    private val preview = KeyboardView(context)
    private val previewMode = label(R.string.ime_layout_qwerty, 12f, R.color.text_secondary)
    private val testModeButtons = mutableListOf<MaterialButton>()

    init {
        isFillViewport = true
        clipToPadding = false
        // Opening the launcher must leave the screen at its introduction,
        // without focusing the playground or opening a keyboard on its own.
        isFocusable = true
        isFocusableInTouchMode = true
        descendantFocusability = FOCUS_BEFORE_DESCENDANTS
        setBackgroundColor(context.getColor(R.color.app_bg))
        content.setPadding(d(24), d(16), d(24), d(32))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        buildHeader()
        buildIntroduction()
        buildSetup()
        buildPreview()
        buildShortcuts()
        buildPlayground()
        val footer = AppUi.row(context).apply {
            gravity = Gravity.CENTER
            addView(AppUi.icon(context, R.drawable.ic_shield, R.color.text_secondary), lp(14, 14))
            addView(label(R.string.home_footer, 11f, R.color.text_secondary), lp().apply { marginStart = d(6) })
        }
        add(footer, top = 32)
        requestFocus()
    }

    private fun buildHeader() {
        val header = AppUi.row(context)
        val brandIcon = AppUi.icon(context, R.drawable.ic_keyboard).apply {
            background = AppUi.background(context, R.color.primary_light, 15)
            setPadding(d(10), d(10), d(10), d(10))
        }
        header.addView(brandIcon, lp(46, 46))
        val wordmark = AppUi.column(context).apply {
            addView(label(R.string.home_wordmark, 10f, R.color.primary, true).apply { letterSpacing = 0.23f })
            addView(label(R.string.home_brand, 19f, medium = true), lp().apply { topMargin = d(3) })
        }
        header.addView(wordmark, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(12) })
        header.addView(AppUi.iconButton(context, R.drawable.ic_sliders, R.string.settings_title).apply {
            id = R.id.btn_settings
            setOnClickListener { onOpenSettings?.invoke("input") }
        }, lp(48, 48))
        add(header)
    }

    private fun buildIntroduction() {
        val headlineText = context.getString(R.string.home_headline)
        val headline = SpannableString(headlineText).apply {
            setSpan(ForegroundColorSpan(context.getColor(R.color.primary)),
                headlineText.indexOf('\n') + 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        add(AppUi.text(context, headline, 36f, medium = true).apply {
            letterSpacing = -0.035f
            setLineSpacing(d(3).toFloat(), 1f)
            accessibilityHeadingCompat()
        }, top = 27)
        add(label(R.string.home_subtitle, 14f, R.color.text_secondary).apply {
            setLineSpacing(d(4).toFloat(), 1f)
        }, top = 12)
    }

    private fun buildSetup() {
        val surface = AppUi.column(context).apply {
            background = AppUi.background(context, R.color.hero_bg, 24)
            setPadding(d(20), d(20), d(20), d(20))
        }
        val titleRow = AppUi.row(context)
        titleRow.addView(statusTitle.apply {
            id = R.id.home_status_title
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }, LinearLayout.LayoutParams(0, -2, 1f))
        titleRow.addView(AppUi.icon(context, R.drawable.ic_shield, R.color.hero_accent), lp(23, 23).apply { marginStart = d(10) })
        surface.addView(titleRow)
        surface.addView(statusDetail.apply {
            id = R.id.status_text
            setLineSpacing(d(3).toFloat(), 1f)
        }, lp(-1).apply { topMargin = d(9) })
        for (button in listOf(enableButton, selectButton, tryButton)) {
            button.backgroundTintList = ColorStateList.valueOf(context.getColor(R.color.hero_accent))
            button.setTextColor(context.getColor(R.color.hero_bg))
            button.textSize = 12f
            button.setPadding(d(8), 0, d(8), 0)
        }
        enableButton.id = R.id.btn_enable
        enableButton.setOnClickListener { onEnable?.invoke() }
        selectButton.id = R.id.btn_select
        selectButton.setOnClickListener { onSelect?.invoke() }
        setupActions.addView(enableButton, LinearLayout.LayoutParams(0, d(48), 1f))
        setupActions.addView(selectButton, LinearLayout.LayoutParams(0, d(48), 1f).apply { marginStart = d(8) })
        surface.addView(setupActions, lp(-1).apply { topMargin = d(20) })
        tryButton.apply {
            textSize = 14f
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_END
            AppUi.iconOnButton(this, R.drawable.ic_arrow_right, R.color.hero_bg)
            setOnClickListener { onTest?.invoke() }
            visibility = View.GONE
        }
        surface.addView(tryButton, lp(-1, 48).apply { topMargin = d(18) })
        add(surface, top = 24)
    }

    private fun buildPreview() {
        val title = AppUi.row(context)
        title.addView(label(R.string.home_preview_title, 20f, medium = true).apply { accessibilityHeadingCompat() },
            LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(AppUi.button(context, R.string.home_customize, false).apply {
            textSize = 12f
            backgroundTintList = ColorStateList.valueOf(context.getColor(R.color.app_bg))
            setTextColor(context.getColor(R.color.primary))
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_END
            AppUi.iconOnButton(this, R.drawable.ic_arrow_up_right, R.color.primary)
            setOnClickListener { onOpenSettings?.invoke("appearance") }
        }, lp(-2, 48))
        add(title, top = 22)
        val frame = AppUi.column(context).apply {
            background = AppUi.background(context, R.color.keyboard_bg, 20)
            clipToOutline = true
            setPadding(d(6), d(4), d(6), d(8))
        }
        val candidatePreview = AppUi.row(context).apply { setPadding(d(12), 0, d(10), 0) }
        listOf(R.string.home_sample_candidate, R.string.home_sample_candidate_2, R.string.home_sample_candidate_3)
            .forEachIndexed { index, candidate ->
                candidatePreview.addView(label(candidate, if (index == 0) 17f else 15f,
                    if (index == 0) R.color.primary else R.color.on_surface, index == 0).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (index > 0) marginStart = d(10) })
            }
        candidatePreview.addView(AppUi.icon(context, R.drawable.ic_chevron_down, R.color.text_secondary), lp(18, 18))
        frame.addView(candidatePreview, lp(-1, 42))
        val previewFrame = FrameLayout(context)
        preview.apply {
            id = R.id.home_preview
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            isEnabled = false
            hapticEnabled = false
            soundEnabled = false
            enterLabel = context.getString(R.string.ime_action_return)
        }
        previewFrame.addView(preview, FrameLayout.LayoutParams(-1, -1))
        previewFrame.addView(View(context).apply {
            contentDescription = context.getString(R.string.home_preview_label)
            isFocusable = true
            background = RippleDrawable(
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(context.getColor(R.color.primary), 28)),
                null, AppUi.background(context, R.color.surface, 16)
            )
            setOnClickListener { onOpenSettings?.invoke("appearance") }
        }, FrameLayout.LayoutParams(-1, -1))
        frame.addView(previewFrame, lp(-1, 182))
        add(frame, top = 1)
        val caption = AppUi.row(context).apply { gravity = Gravity.CENTER_VERTICAL }
        caption.addView(previewMode, LinearLayout.LayoutParams(0, -2, 1f))
        caption.addView(label(R.string.home_preview_hint, 10f, R.color.text_secondary), lp())
        add(caption, top = 10)
    }

    private fun buildShortcuts() {
        add(label(R.string.home_shortcuts_title, 20f, medium = true).apply { accessibilityHeadingCompat() }, top = 30)
        shortcut(R.drawable.ic_keyboard, R.string.home_input_title, R.string.home_input_detail, "input")
        shortcut(R.drawable.ic_book_open, R.string.home_phrases_title, R.string.home_phrases_detail, "phrases")
        shortcut(R.drawable.ic_shield, R.string.home_privacy_title, R.string.home_privacy_detail, "privacy")
    }

    private fun shortcut(icon: Int, title: Int, description: Int, section: String) {
        val row = AppUi.row(context).apply {
            background = AppUi.ripple(context, R.color.app_bg, 14)
            setPadding(0, d(15), 0, d(15))
            minimumHeight = d(76)
            isFocusable = true
            contentDescription = context.getString(title) + "，" + context.getString(description)
            setOnClickListener { onOpenSettings?.invoke(section) }
        }
        row.addView(AppUi.icon(context, icon).apply {
            background = AppUi.background(context, R.color.primary_light, 14)
            setPadding(d(11), d(11), d(11), d(11))
        }, lp(44, 44))
        val labels = AppUi.column(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(label(title, 15f, medium = true))
            addView(label(description, 12f, R.color.text_secondary), lp().apply { topMargin = d(5) })
        }
        row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(14); marginEnd = d(8) })
        row.addView(AppUi.icon(context, R.drawable.ic_chevron_right, R.color.text_secondary), lp(20, 20))
        add(row, top = 2)
        add(View(context).apply { setBackgroundColor(context.getColor(R.color.candidate_divider)) }, height = 1)
    }

    private fun buildPlayground() {
        add(label(R.string.home_playground_title, 22f, medium = true).apply {
            id = R.id.label_test_input
            labelFor = R.id.test_input
            accessibilityHeadingCompat()
        }, top = 30)
        val modeRow = AppUi.row(context).apply {
            id = R.id.home_test_modes
            background = AppUi.background(context, R.color.surface_muted, 16)
            setPadding(d(4), d(4), d(4), d(4))
        }
        val labels = listOf(R.string.home_mode_text, R.string.home_mode_number, R.string.home_mode_search, R.string.home_mode_password)
        labels.forEachIndexed { index, label ->
            val button = AppUi.button(context, label, false).apply {
                textSize = 12f
                minWidth = 0
                minimumWidth = 0
                setPadding(d(2), 0, d(2), 0)
                setOnClickListener { selectTestMode(index) }
            }
            modeRow.addView(button, LinearLayout.LayoutParams(0, d(48), 1f))
            testModeButtons += button
        }
        add(modeRow, top = 15)
        testInput.apply {
            id = R.id.test_input
            gravity = Gravity.TOP or Gravity.START
            textSize = 16f
            setTextColor(context.getColor(R.color.on_surface))
            setHintTextColor(context.getColor(R.color.text_secondary))
            background = AppUi.background(context, R.color.surface, 18, R.color.candidate_divider)
            setPadding(d(17), d(17), d(17), d(17))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            isSaveEnabled = false
            contentDescription = context.getString(R.string.test_input_label)
        }
        add(testInput, height = 122, top = 12)
        val actions = AppUi.row(context)
        actions.addView(AppUi.button(context, R.string.home_start_typing).apply {
            id = R.id.btn_test
            AppUi.iconOnButton(this, R.drawable.ic_keyboard, R.color.action_text)
            setOnClickListener { onTest?.invoke() }
        }, LinearLayout.LayoutParams(0, d(50), 1f))
        actions.addView(AppUi.button(context, R.string.home_clear, false).apply {
            setOnClickListener { testInput.text.clear() }
        }, lp(78, 50).apply { marginStart = d(10) })
        add(actions, top = 12)
        selectTestMode(0)
    }

    private fun selectTestMode(index: Int) {
        // Never reveal an earlier password by changing the field type.
        testInput.text.clear()
        testInput.inputType = when (index) {
            1 -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            2 -> InputType.TYPE_CLASS_TEXT
            3 -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        testInput.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        testInput.imeOptions = when (index) {
            1 -> EditorInfo.IME_ACTION_DONE
            3 -> EditorInfo.IME_ACTION_DONE or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0
            2 -> EditorInfo.IME_ACTION_SEARCH
            else -> EditorInfo.IME_ACTION_NONE
        }
        testInput.setHint(when (index) {
            1 -> R.string.home_playground_number
            2 -> R.string.home_playground_search
            3 -> R.string.home_playground_password
            else -> R.string.home_playground_hint
        })
        testModeButtons.forEachIndexed { i, button ->
            button.isSelected = index == i
            button.backgroundTintList = ColorStateList.valueOf(context.getColor(if (index == i) R.color.surface else R.color.surface_muted))
            button.setTextColor(context.getColor(if (index == i) R.color.primary else R.color.text_secondary))
            androidx.core.view.ViewCompat.setStateDescription(button,
                if (index == i) "已选择" else "未选择")
        }
        if (testInput.hasFocus()) {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).restartInput(testInput)
        }
    }

    fun refresh(enabled: Boolean, selected: Boolean, prefs: ImePrefs) {
        statusTitle.setText(when {
            selected -> R.string.home_ready_title
            enabled -> R.string.home_enabled_title
            else -> R.string.home_setup_title
        })
        statusDetail.setText(when {
            selected -> R.string.home_ready_detail
            enabled -> R.string.home_enabled_detail
            else -> R.string.home_setup_detail
        })
        setupActions.visibility = if (selected) View.GONE else View.VISIBLE
        tryButton.visibility = if (selected) View.VISIBLE else View.GONE
        enableButton.setText(if (enabled) R.string.home_enabled else R.string.home_enable)
        enableButton.isEnabled = !enabled
        enableButton.alpha = if (enabled) 0.6f else 1f
        selectButton.isEnabled = enabled
        selectButton.alpha = if (enabled) 1f else 0.5f
        preview.board = if (prefs.keyboardLayout == ImePrefs.LAYOUT_T9) KeyboardView.Board.T9 else KeyboardView.Board.LETTERS
        preview.numberRowEnabled = prefs.numberRow
        previewMode.setText(if (prefs.keyboardLayout == ImePrefs.LAYOUT_T9) R.string.ime_layout_t9 else R.string.ime_layout_qwerty)
    }

    fun revealTestInput() {
        testInput.requestFocus()
        post { testInput.requestRectangleOnScreen(android.graphics.Rect(0, 0, testInput.width, testInput.height), false) }
    }

    private fun TextView.accessibilityHeadingCompat() = androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
    private fun label(value: Int, size: Float = 14f, color: Int = R.color.on_surface, medium: Boolean = false) =
        AppUi.text(context, context.getString(value), size, color, medium)
    private fun d(value: Int) = AppUi.dp(context, value)
    private fun lp(width: Int = -2, height: Int = -2) =
        LinearLayout.LayoutParams(if (width < 0) width else d(width), if (height < 0) height else d(height))
    private fun add(view: View, height: Int = -2, top: Int = 0) {
        content.addView(view, lp(-1, height).apply { topMargin = d(top) })
    }
}
