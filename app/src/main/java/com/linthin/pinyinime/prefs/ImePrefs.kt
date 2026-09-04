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
    }
}
