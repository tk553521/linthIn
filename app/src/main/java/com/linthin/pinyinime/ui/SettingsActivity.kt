package com.linthin.pinyinime.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.slider.LabelFormatter
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.linthin.pinyinime.R
import com.linthin.pinyinime.engine.UserDictionary
import com.linthin.pinyinime.engine.UserPhrases
import com.linthin.pinyinime.prefs.ImePrefs
import com.linthin.pinyinime.ui.settings.KeyboardAppearancePreview
import com.linthin.pinyinime.ui.settings.SettingsComponents

class SettingsActivity : AppCompatActivity() {
    private lateinit var prefs: ImePrefs
    private lateinit var ui: SettingsComponents
    private lateinit var content: LinearLayout
    private lateinit var scroll: NestedScrollView
    private val tabs = linkedMapOf<String, TextView>()
    private var section = SECTION_APPEARANCE
    private var phraseEditor: AlertDialog? = null
    private var editorOriginal: String? = null
    private var editorDraft: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_settings)
        supportActionBar?.hide()
        prefs = ImePrefs(this)
        ui = SettingsComponents(this)
        content = findViewById(R.id.settings_content)
        scroll = findViewById(R.id.settings_scroll)
        findViewById<View>(R.id.settings_back).setOnClickListener { finish() }
        configureSystemBars()
        section = validSection(savedInstanceState?.getString(STATE_SECTION)
            ?: intent.getStringExtra(EXTRA_SECTION))
        createTabs()
        renderSection()
        val oldScroll = savedInstanceState?.getInt(STATE_SCROLL, 0) ?: 0
        if (oldScroll > 0) scroll.post { scroll.scrollTo(0, oldScroll) }
        if (savedInstanceState?.containsKey(STATE_DRAFT) == true) {
            showPhraseEditor(savedInstanceState.getString(STATE_ORIGINAL),
                savedInstanceState.getString(STATE_DRAFT).orEmpty())
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        selectSection(validSection(intent.getStringExtra(EXTRA_SECTION)))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_SECTION, section)
        outState.putInt(STATE_SCROLL, scroll.scrollY)
        if (phraseEditor?.isShowing == true) {
            outState.putString(STATE_ORIGINAL, editorOriginal)
            outState.putString(STATE_DRAFT, editorDraft.orEmpty())
        }
    }

    override fun onDestroy() {
        phraseEditor?.dismiss()
        super.onDestroy()
    }

    private fun configureSystemBars() {
        val root = findViewById<View>(R.id.settings_root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
        window.statusBarColor = ui.color(R.color.app_bg)
        window.navigationBarColor = ui.color(if (Build.VERSION.SDK_INT >= 26) R.color.app_bg else R.color.hero_bg)
        val light = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
    }

    private fun createTabs() {
        val container = findViewById<LinearLayout>(R.id.settings_tabs)
        container.background = ui.rounded(R.color.surface_muted, 18)
        SECTIONS.forEach { (key, label) ->
            val tab = ui.text(label, 14f, medium = true).apply {
                gravity = Gravity.CENTER
                minHeight = ui.dp(48)
                setPadding(ui.dp(2), ui.dp(12), ui.dp(2), ui.dp(12))
                isFocusable = true
                accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = "android.widget.Button"
                        info.isSelected = host.isSelected
                    }
                }
                setOnClickListener { selectSection(key) }
            }
            tabs[key] = tab
            container.addView(tab, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        updateTabs()
    }

    private fun updateTabs() {
        tabs.forEach { (key, tab) ->
            tab.isSelected = key == section
            tab.background = ui.ripple(if (tab.isSelected) R.color.action_bg else R.color.surface_muted, 14)
            tab.setTextColor(ui.color(if (tab.isSelected) R.color.action_text else R.color.text_secondary))
        }
    }

    private fun selectSection(next: String) {
        if (section == next) return
        section = next
        updateTabs()
        renderSection()
        scroll.scrollTo(0, 0)
        val animationScale = android.provider.Settings.Global.getFloat(
            contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        if (animationScale > 0f) {
            content.animate().cancel()
            content.alpha = 0f
            content.translationY = ui.dp(8).toFloat()
            content.animate().alpha(1f).translationY(0f).setDuration(210)
                .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f)).start()
        }
    }

    private fun renderSection(keepScroll: Boolean = false) {
        val oldScroll = if (keepScroll) scroll.scrollY else 0
        content.removeAllViews()
        when (section) {
            SECTION_INPUT -> renderInput()
            SECTION_PHRASES -> renderPhrases()
            SECTION_PRIVACY -> renderPrivacy()
            else -> renderAppearance()
        }
        if (keepScroll) scroll.post { scroll.scrollTo(0, oldScroll) }
    }

    private fun renderAppearance() {
        ui.intro(content, R.string.settings_appearance_eyebrow, R.string.settings_appearance_title,
            R.string.settings_appearance_intro)
        val preview = KeyboardAppearancePreview(this).apply { update(prefs) }
        ui.add(content, preview, bottom = 26)
        ui.label(content, R.string.settings_theme_title, R.string.settings_theme_summary)
        ui.add(content, ui.choices(listOf(
            ImePrefs.THEME_SYSTEM to R.string.settings_theme_system,
            ImePrefs.THEME_LIGHT to R.string.settings_theme_light,
            ImePrefs.THEME_DARK to R.string.settings_theme_dark
        ), prefs.themeMode) { mode ->
            prefs.themeMode = mode
            AppCompatDelegate.setDefaultNightMode(when (mode) {
                ImePrefs.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                ImePrefs.THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            })
        }, top = 14, bottom = 26)
        ui.divider(content, bottom = 24)
        val heightHeader = ui.horizontal()
        heightHeader.addView(ui.text(R.string.settings_height_title, 16f, medium = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val heightValue = ui.text(getString(R.string.settings_height_value, prefs.keyboardHeightPercent),
            13f, R.color.primary, true).apply {
            background = ui.rounded(R.color.primary_light, 8)
            setPadding(ui.dp(9), ui.dp(5), ui.dp(9), ui.dp(5))
        }
        heightHeader.addView(heightValue)
        ui.add(content, heightHeader)
        ui.add(content, ui.text(R.string.settings_height_summary, 13f, R.color.text_secondary), top = 8)
        val slider = Slider(this).apply {
            valueFrom = ImePrefs.MIN_KEYBOARD_HEIGHT_PERCENT.toFloat()
            valueTo = ImePrefs.MAX_KEYBOARD_HEIGHT_PERCENT.toFloat()
            stepSize = 1f
            value = prefs.keyboardHeightPercent.toFloat()
            labelBehavior = LabelFormatter.LABEL_GONE
            thumbTintList = ColorStateList.valueOf(ui.color(R.color.primary))
            trackActiveTintList = ColorStateList.valueOf(ui.color(R.color.primary))
            trackInactiveTintList = ColorStateList.valueOf(ui.color(R.color.candidate_divider))
            haloTintList = ColorStateList.valueOf(ui.color(R.color.primary_light))
            contentDescription = getString(R.string.settings_height_title)
            setLabelFormatter { getString(R.string.settings_height_value, it.toInt()) }
            addOnChangeListener { _, value, fromUser ->
                if (fromUser) {
                    prefs.keyboardHeightPercent = value.toInt()
                    heightValue.text = getString(R.string.settings_height_value, value.toInt())
                    preview.update(prefs)
                }
            }
        }
        ui.add(content, slider, top = 8)
        val heightFooter = ui.horizontal()
        heightFooter.addView(ui.text(R.string.settings_height_compact, 11f, R.color.text_secondary),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        heightFooter.addView(ui.text(R.string.settings_height_spacious, 11f, R.color.text_secondary))
        ui.add(content, heightFooter)
        val reset = ui.text(R.string.settings_height_reset, 13f, R.color.primary, true).apply {
            minHeight = ui.dp(48)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            background = ui.ripple()
            isFocusable = true
            setOnClickListener {
                prefs.keyboardHeightPercent = ImePrefs.DEFAULT_KEYBOARD_HEIGHT_PERCENT
                slider.value = prefs.keyboardHeightPercent.toFloat()
                heightValue.text = getString(R.string.settings_height_value, prefs.keyboardHeightPercent)
                preview.update(prefs)
            }
        }
        ui.add(content, reset, top = 6, bottom = 8)
        ui.divider(content)
        ui.add(content, ui.toggle(R.string.settings_number_row, R.string.settings_number_row_summary,
            prefs.numberRow) { prefs.numberRow = it; preview.update(prefs) })
    }

    private fun renderInput() {
        ui.intro(content, R.string.settings_input_eyebrow, R.string.settings_input_title,
            R.string.settings_input_intro)
        ui.label(content, R.string.settings_layout_title, R.string.settings_layout_summary)
        ui.add(content, ui.choices(listOf(
            ImePrefs.LAYOUT_QWERTY to R.string.settings_layout_qwerty,
            ImePrefs.LAYOUT_T9 to R.string.settings_layout_t9
        ), prefs.keyboardLayout) { prefs.keyboardLayout = it }, top = 14)
        ui.heading(content, R.string.settings_feedback_heading, top = 30)
        ui.add(content, ui.toggle(R.string.settings_haptic, R.string.settings_haptic_summary,
            prefs.hapticFeedback) { prefs.hapticFeedback = it })
        ui.divider(content)
        ui.add(content, ui.toggle(R.string.settings_sound, R.string.settings_sound_summary,
            prefs.soundFeedback) { prefs.soundFeedback = it })
        ui.heading(content, R.string.settings_pinyin_heading, top = 24)
        ui.add(content, ui.toggle(R.string.settings_space_commit, R.string.settings_space_commit_summary,
            prefs.spaceCommit) { prefs.spaceCommit = it })
        ui.divider(content)
        ui.add(content, ui.toggle(R.string.settings_composing, R.string.settings_composing_summary,
            prefs.showComposing) { prefs.showComposing = it })
        ui.divider(content)
        ui.add(content, ui.toggle(R.string.settings_fuzzy, R.string.settings_fuzzy_summary,
            prefs.fuzzyPinyin) { prefs.fuzzyPinyin = it })
    }

    private fun renderPhrases() {
        ui.intro(content, R.string.settings_phrases_eyebrow, R.string.settings_phrases_title,
            R.string.settings_phrases_intro)
        val phrases = prefs.customPhrases
        val header = ui.horizontal()
        val titles = ui.column()
        ui.add(titles, ui.text(R.string.settings_phrases_heading, 17f, medium = true))
        ui.add(titles, ui.text(getString(R.string.settings_phrases_count, phrases.size, ImePrefs.MAX_CUSTOM_PHRASES),
            12f, R.color.text_secondary), top = 5)
        header.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val add = ui.text(R.string.settings_phrases_add, 14f, R.color.action_text, true).apply {
            gravity = Gravity.CENTER
            minHeight = ui.dp(48)
            minWidth = ui.dp(90)
            setPadding(ui.dp(15), ui.dp(12), ui.dp(15), ui.dp(12))
            background = ui.ripple(R.color.action_bg, 14)
            isFocusable = true
            isEnabled = phrases.size < ImePrefs.MAX_CUSTOM_PHRASES
            alpha = if (isEnabled) 1f else 0.45f
            val plus = androidx.core.content.ContextCompat.getDrawable(this@SettingsActivity, R.drawable.ic_plus)?.mutate()
            plus?.setTint(ui.color(R.color.action_text))
            plus?.setBounds(0, 0, ui.dp(17), ui.dp(17))
            setCompoundDrawablesRelative(plus, null, null, null)
            compoundDrawablePadding = ui.dp(7)
            setOnClickListener { showPhraseEditor() }
        }
        header.addView(add)
        ui.add(content, header, bottom = 18)
        if (phrases.isEmpty()) {
            ui.add(content, ui.notice(R.string.settings_phrases_empty_title,
                R.string.settings_phrases_empty_summary, R.drawable.ic_book_open, tinted = false))
        } else {
            phrases.forEachIndexed { index, phrase ->
                if (index > 0) ui.divider(content)
                val row = ui.horizontal().apply { setPadding(0, ui.dp(4), 0, ui.dp(4)) }
                val phraseText = ui.text(phrase, 15f, medium = true).apply {
                    minHeight = ui.dp(76)
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ui.dp(2), ui.dp(16), ui.dp(14), ui.dp(16))
                    maxLines = 3
                    ellipsize = TextUtils.TruncateAt.END
                    background = ui.ripple()
                    isFocusable = true
                    contentDescription = getString(R.string.settings_phrases_edit_description, phrase)
                    setOnClickListener { showPhraseEditor(phrase) }
                }
                row.addView(phraseText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(ui.iconButton(R.drawable.ic_trash,
                    getString(R.string.settings_phrases_delete_description, phrase)) {
                    confirmDeletePhrase(phrase)
                }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
                ui.add(content, row)
            }
        }
        ui.add(content, ui.text(getString(R.string.settings_phrases_limit,
            ImePrefs.MAX_CUSTOM_PHRASES, ImePrefs.MAX_CUSTOM_PHRASE_LENGTH),
            12f, R.color.text_secondary), top = 12)
        ui.heading(content, R.string.settings_learning_heading, top = 34)
        ui.label(content, R.string.settings_learning_title, R.string.settings_learning_summary, top = 10)
        ui.divider(content, top = 22)
        val clear = ui.horizontal().apply {
            minimumHeight = ui.dp(88)
            setPadding(0, ui.dp(16), 0, ui.dp(16))
            background = ui.ripple()
            isFocusable = true
            contentDescription = getString(R.string.settings_clear_learning) + ". " + getString(R.string.settings_clear_learning_summary)
            setOnClickListener { confirmClearLearning() }
        }
        val labels = ui.column().apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        ui.add(labels, ui.text(R.string.settings_clear_learning, 15f, R.color.settings_danger, true))
        ui.add(labels, ui.text(R.string.settings_clear_learning_summary, 13f, R.color.text_secondary), top = 6)
        clear.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        clear.addView(ui.icon(R.drawable.ic_chevron_right, R.color.text_secondary),
            LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { marginStart = ui.dp(14) })
        ui.add(content, clear)
    }

    private fun renderPrivacy() {
        ui.intro(content, R.string.settings_privacy_eyebrow, R.string.settings_privacy_title,
            R.string.settings_privacy_intro)
        ui.add(content, ui.notice(R.string.settings_local_title, R.string.settings_local_summary), bottom = 18)
        val clipboardContainer = ui.column()
        val incognitoNotice = ui.notice(R.string.settings_incognito_active,
            R.string.settings_incognito_active_summary, R.drawable.ic_shield)
        fun updatePrivacyState() {
            clipboardContainer.removeAllViews()
            ui.add(clipboardContainer, ui.toggle(R.string.settings_clipboard,
                if (prefs.incognito) R.string.settings_clipboard_paused else R.string.settings_clipboard_summary,
                prefs.clipboardSuggest, enabled = !prefs.incognito) { prefs.clipboardSuggest = it })
            incognitoNotice.visibility = if (prefs.incognito) View.VISIBLE else View.GONE
        }
        ui.add(content, ui.toggle(R.string.settings_incognito, R.string.settings_incognito_summary,
            prefs.incognito) {
            prefs.incognito = it
            updatePrivacyState()
        })
        ui.divider(content)
        ui.add(content, clipboardContainer)
        ui.add(content, incognitoNotice, top = 12)
        updatePrivacyState()
        ui.add(content, ui.notice(R.string.settings_password_title,
            R.string.settings_password_summary, R.drawable.ic_shield, tinted = false), top = 22)
    }

    private fun showPhraseEditor(original: String? = null, restoredDraft: String? = null) {
        if (original == null && prefs.customPhrases.size >= ImePrefs.MAX_CUSTOM_PHRASES) {
            Toast.makeText(this, getString(R.string.settings_phrase_capacity_error,
                ImePrefs.MAX_CUSTOM_PHRASES), Toast.LENGTH_LONG).show()
            return
        }
        editorOriginal = original
        editorDraft = restoredDraft ?: original.orEmpty()
        val outer = ui.column().apply { setPadding(ui.dp(24), ui.dp(12), ui.dp(24), ui.dp(4)) }
        val field = TextInputLayout(this).apply {
            hint = getString(R.string.settings_phrase_input_label)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            boxStrokeColor = ui.color(R.color.primary)
            defaultHintTextColor = ColorStateList.valueOf(ui.color(R.color.text_secondary))
            setBoxCornerRadii(ui.dp(14).toFloat(), ui.dp(14).toFloat(), ui.dp(14).toFloat(), ui.dp(14).toFloat())
            isCounterEnabled = true
            counterMaxLength = ImePrefs.MAX_CUSTOM_PHRASE_LENGTH
            helperText = getString(R.string.settings_phrase_input_hint)
        }
        val edit = TextInputEditText(field.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 3
            maxLines = 6
            gravity = Gravity.TOP or Gravity.START
            textSize = 16f
            setTextColor(ui.color(R.color.on_surface))
            setPadding(ui.dp(14), ui.dp(18), ui.dp(14), ui.dp(18))
            setText(editorDraft)
            setSelection(text?.length ?: 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            doAfterTextChanged {
                editorDraft = it?.toString().orEmpty()
                field.error = null
            }
        }
        field.addView(edit, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ui.add(outer, field)
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (original == null) R.string.settings_phrase_add_title else R.string.settings_phrase_edit_title)
            .setView(outer)
            .setNegativeButton(R.string.settings_cancel, null)
            .setPositiveButton(R.string.settings_save, null)
            .create()
        phraseEditor = dialog
        dialog.setOnDismissListener {
            if (phraseEditor === dialog) {
                phraseEditor = null
                editorDraft = null
                editorOriginal = null
            }
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = edit.text?.toString().orEmpty().trim()
                val phrases = prefs.customPhrases.toMutableList()
                val index = original?.let(phrases::indexOf) ?: -1
                val error = when {
                    value.isEmpty() -> getString(R.string.settings_phrase_empty_error)
                    value.length > ImePrefs.MAX_CUSTOM_PHRASE_LENGTH ->
                        getString(R.string.settings_phrase_length_error, ImePrefs.MAX_CUSTOM_PHRASE_LENGTH)
                    phrases.any { it == value && it != original } -> getString(R.string.settings_phrase_duplicate_error)
                    index < 0 && phrases.size >= ImePrefs.MAX_CUSTOM_PHRASES ->
                        getString(R.string.settings_phrase_capacity_error, ImePrefs.MAX_CUSTOM_PHRASES)
                    else -> null
                }
                if (error != null) {
                    field.error = error
                    edit.requestFocus()
                    return@setOnClickListener
                }
                if (index >= 0) phrases[index] = value else phrases.add(value)
                prefs.customPhrases = phrases
                dialog.dismiss()
                renderSection(keepScroll = true)
                Toast.makeText(this, R.string.settings_phrase_saved, Toast.LENGTH_SHORT).show()
            }
            edit.requestFocus()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
    }

    private fun confirmDeletePhrase(phrase: String) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.settings_phrase_delete_title)
            .setMessage(getString(R.string.settings_phrase_delete_message, phrase))
            .setNegativeButton(R.string.settings_cancel, null)
            .setPositiveButton(R.string.settings_delete) { _, _ ->
                prefs.customPhrases = prefs.customPhrases.filterNot { it == phrase }
                renderSection(keepScroll = true)
                Toast.makeText(this, R.string.settings_phrase_deleted, Toast.LENGTH_SHORT).show()
            }.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ui.color(R.color.settings_danger))
    }

    private fun confirmClearLearning() {
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.settings_clear_learning_title)
            .setMessage(R.string.settings_clear_learning_message)
            .setNegativeButton(R.string.settings_cancel, null)
            .setPositiveButton(R.string.settings_clear_learning_confirm) { _, _ ->
                UserDictionary.get(this).clear()
                UserPhrases.get(this).clear()
                Toast.makeText(this, R.string.settings_learning_cleared, Toast.LENGTH_SHORT).show()
            }.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ui.color(R.color.settings_danger))
    }

    private fun validSection(value: String?): String = value?.takeIf { it in SECTIONS } ?: SECTION_APPEARANCE

    companion object {
        const val EXTRA_SECTION = "section"
        const val SECTION_APPEARANCE = "appearance"
        const val SECTION_INPUT = "input"
        const val SECTION_PHRASES = "phrases"
        const val SECTION_PRIVACY = "privacy"
        private const val STATE_SECTION = "settings.section"
        private const val STATE_SCROLL = "settings.scroll"
        private const val STATE_ORIGINAL = "settings.phrase.original"
        private const val STATE_DRAFT = "settings.phrase.draft"
        private val SECTIONS = linkedMapOf(
            SECTION_APPEARANCE to R.string.settings_tab_appearance,
            SECTION_INPUT to R.string.settings_tab_input,
            SECTION_PHRASES to R.string.settings_tab_phrases,
            SECTION_PRIVACY to R.string.settings_tab_privacy
        )
    }
}
