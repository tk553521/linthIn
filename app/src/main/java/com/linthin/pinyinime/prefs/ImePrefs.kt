package com.linthin.pinyinime.prefs

import android.content.Context
import android.content.SharedPreferences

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
    }
}
