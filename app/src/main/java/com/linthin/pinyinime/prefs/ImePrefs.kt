package com.linthin.pinyinime.prefs

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

class ImePrefs(context: Context) {

    private val sp: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var fuzzyPinyin: Boolean
        get() = sp.getBoolean(KEY_FUZZY, false)
        set(value) = sp.edit().putBoolean(KEY_FUZZY, value).apply()

    var spaceCommit: Boolean
        get() = sp.getBoolean(KEY_SPACE_COMMIT, true)
        set(value) = sp.edit().putBoolean(KEY_SPACE_COMMIT, value).apply()

    var showComposing: Boolean
        get() = sp.getBoolean(KEY_SHOW_COMPOSING, true)
        set(value) = sp.edit().putBoolean(KEY_SHOW_COMPOSING, value).apply()

    /** Clipboard suggestion chip on the keyboard (default on). */
    var clipboardSuggest: Boolean
        get() = sp.getBoolean(KEY_CLIPBOARD_SUGGEST, true)
        set(value) = sp.edit().putBoolean(KEY_CLIPBOARD_SUGGEST, value).apply()

    var themeMode: String
        get() = sp.getString(KEY_THEME_MODE, THEME_SYSTEM)
            .takeIf { it in THEME_MODES } ?: THEME_SYSTEM
        set(value) = sp.edit().putString(
            KEY_THEME_MODE, value.takeIf { it in THEME_MODES } ?: THEME_SYSTEM
        ).apply()

    var keyboardHeightPercent: Int
        get() = sp.getInt(KEY_KEYBOARD_HEIGHT_PERCENT, DEFAULT_KEYBOARD_HEIGHT_PERCENT)
            .coerceIn(MIN_KEYBOARD_HEIGHT_PERCENT, MAX_KEYBOARD_HEIGHT_PERCENT)
        set(value) = sp.edit().putInt(
            KEY_KEYBOARD_HEIGHT_PERCENT,
            value.coerceIn(MIN_KEYBOARD_HEIGHT_PERCENT, MAX_KEYBOARD_HEIGHT_PERCENT)
        ).apply()

    var numberRow: Boolean
        get() = sp.getBoolean(KEY_NUMBER_ROW, false)
        set(value) = sp.edit().putBoolean(KEY_NUMBER_ROW, value).apply()

    var keyboardLayout: String
        get() = sp.getString(KEY_KEYBOARD_LAYOUT, LAYOUT_QWERTY)
            .takeIf { it in KEYBOARD_LAYOUTS } ?: LAYOUT_QWERTY
        set(value) = sp.edit().putString(
            KEY_KEYBOARD_LAYOUT, value.takeIf { it in KEYBOARD_LAYOUTS } ?: LAYOUT_QWERTY
        ).apply()

    var hapticFeedback: Boolean
        get() = sp.getBoolean(KEY_HAPTIC_FEEDBACK, true)
        set(value) = sp.edit().putBoolean(KEY_HAPTIC_FEEDBACK, value).apply()

    var soundFeedback: Boolean
        get() = sp.getBoolean(KEY_SOUND_FEEDBACK, false)
        set(value) = sp.edit().putBoolean(KEY_SOUND_FEEDBACK, value).apply()

    /** Stops learning and suppresses clipboard suggestions without erasing either preference. */
    var incognito: Boolean
        get() = sp.getBoolean(KEY_INCOGNITO, false)
        set(value) = sp.edit().putBoolean(KEY_INCOGNITO, value).apply()

    /** User-authored quick phrases, separate from automatically learned words and sentences. */
    var customPhrases: List<String>
        get() = try {
            val json = JSONArray(sp.getString(KEY_CUSTOM_PHRASES, "[]") ?: "[]")
            normalizePhrases((0 until json.length()).mapNotNull { json.opt(it) as? String })
        } catch (_: org.json.JSONException) {
            emptyList()
        }
        set(value) = sp.edit().putString(
            KEY_CUSTOM_PHRASES, JSONArray(normalizePhrases(value)).toString()
        ).apply()

    /**
     * Last clip the user dismissed via the chip's ✕, remembered as a hash
     * with a timestamp. Persists across IME windows so "dismiss" means
     * "don't show me this clip again (for a day)", not just "hide it now".
     * null = nothing remembered.
     */
    var dismissedClipHash: String?
        get() = sp.getString(KEY_DISMISSED_CLIP_HASH, null)
        set(value) = sp.edit().putString(KEY_DISMISSED_CLIP_HASH, value).apply()

    var dismissedClipAt: Long
        get() = sp.getLong(KEY_DISMISSED_CLIP_AT, 0L)
        set(value) = sp.edit().putLong(KEY_DISMISSED_CLIP_AT, value).apply()

    fun register(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        sp.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregister(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        sp.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        const val PREFS_NAME = "ime_prefs"
        const val KEY_FUZZY = "fuzzy_pinyin"
        const val KEY_SPACE_COMMIT = "space_commit"
        const val KEY_SHOW_COMPOSING = "show_composing"
        const val KEY_CLIPBOARD_SUGGEST = "clipboard_suggest"
        const val KEY_DISMISSED_CLIP_HASH = "dismissed_clip_hash"
        const val KEY_DISMISSED_CLIP_AT = "dismissed_clip_at"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_KEYBOARD_HEIGHT_PERCENT = "keyboard_height_percent"
        const val KEY_NUMBER_ROW = "number_row"
        const val KEY_KEYBOARD_LAYOUT = "keyboard_layout"
        const val KEY_HAPTIC_FEEDBACK = "haptic_feedback"
        const val KEY_SOUND_FEEDBACK = "sound_feedback"
        const val KEY_INCOGNITO = "incognito"
        const val KEY_CUSTOM_PHRASES = "custom_phrases"

        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
        const val LAYOUT_QWERTY = "qwerty"
        const val LAYOUT_T9 = "t9"
        const val MIN_KEYBOARD_HEIGHT_PERCENT = 80
        const val MAX_KEYBOARD_HEIGHT_PERCENT = 120
        const val DEFAULT_KEYBOARD_HEIGHT_PERCENT = 100
        const val MAX_CUSTOM_PHRASES = 30
        const val MAX_CUSTOM_PHRASE_LENGTH = 200

        private val THEME_MODES = setOf(THEME_SYSTEM, THEME_LIGHT, THEME_DARK)
        private val KEYBOARD_LAYOUTS = setOf(LAYOUT_QWERTY, LAYOUT_T9)

        private fun normalizePhrases(phrases: List<String>): List<String> = phrases
            .asSequence()
            .map(String::trim)
            .filter { it.isNotEmpty() && it.length <= MAX_CUSTOM_PHRASE_LENGTH }
            .distinct()
            .take(MAX_CUSTOM_PHRASES)
            .toList()
    }
}
