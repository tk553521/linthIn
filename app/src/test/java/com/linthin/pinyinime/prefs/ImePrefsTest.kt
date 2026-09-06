package com.linthin.pinyinime.prefs

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class ImePrefsTest {
    private lateinit var context: Context
    private lateinit var storage: SharedPreferences
    private lateinit var prefs: ImePrefs

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        storage = context.getSharedPreferences(ImePrefs.PREFS_NAME, Context.MODE_PRIVATE)
        storage.edit().clear().commit()
        prefs = ImePrefs(context)
    }

    @After
    fun tearDown() {
        // These tests own only ime_prefs; learned dictionary and sentence stores are untouched.
        storage.edit().clear().commit()
    }

    @Test
    fun newSettingsSurviveAnotherInstanceWithoutReplacingLegacyChoices() {
        storage.edit()
            .putBoolean("fuzzy_pinyin", true)
            .putBoolean("space_commit", false)
            .putBoolean("show_composing", false)
            .putBoolean("clipboard_suggest", false)
            .apply()
        prefs.themeMode = ImePrefs.THEME_DARK
        prefs.keyboardLayout = ImePrefs.LAYOUT_T9
        prefs.keyboardHeightPercent = 115
        prefs.numberRow = true
        prefs.hapticFeedback = false
        prefs.soundFeedback = true
        prefs.incognito = true

        val restored = ImePrefs(context)
        assertEquals(ImePrefs.THEME_DARK, restored.themeMode)
        assertEquals(ImePrefs.LAYOUT_T9, restored.keyboardLayout)
        assertEquals(115, restored.keyboardHeightPercent)
        assertTrue(restored.numberRow)
        assertFalse(restored.hapticFeedback)
        assertTrue(restored.soundFeedback)
        assertTrue(restored.incognito)
        assertTrue(restored.fuzzyPinyin)
        assertFalse(restored.spaceCommit)
        assertFalse(restored.showComposing)
        assertFalse(restored.clipboardSuggest)
    }

    @Test
    fun unsupportedAppearanceValuesFallBackAndHeightsRemainUsable() {
        storage.edit()
            .putString(ImePrefs.KEY_THEME_MODE, "unknown-theme")
            .putString(ImePrefs.KEY_KEYBOARD_LAYOUT, "unknown-layout")
            .putInt(ImePrefs.KEY_KEYBOARD_HEIGHT_PERCENT, 500)
            .apply()
        assertEquals(ImePrefs.THEME_SYSTEM, prefs.themeMode)
        assertEquals(ImePrefs.LAYOUT_QWERTY, prefs.keyboardLayout)
        assertEquals(120, prefs.keyboardHeightPercent)

        storage.edit().putInt(ImePrefs.KEY_KEYBOARD_HEIGHT_PERCENT, -10).apply()
        assertEquals(80, prefs.keyboardHeightPercent)
        prefs.keyboardHeightPercent = 1000
        assertEquals(120, storage.getInt(ImePrefs.KEY_KEYBOARD_HEIGHT_PERCENT, 0))
        prefs.keyboardHeightPercent = 0
        assertEquals(80, storage.getInt(ImePrefs.KEY_KEYBOARD_HEIGHT_PERCENT, 0))
        prefs.themeMode = "invalid"
        prefs.keyboardLayout = "invalid"
        assertEquals(ImePrefs.THEME_SYSTEM, ImePrefs(context).themeMode)
        assertEquals(ImePrefs.LAYOUT_QWERTY, ImePrefs(context).keyboardLayout)
    }

    @Test
    fun phrasesRoundTripUserTextWhileRemovingBlankAndDuplicateEntries() {
        val multiline = "地址：中山路 18 号\n请到前台"
        val quoted = "他说：\"收到\""
        prefs.customPhrases = listOf("  你好  ", "", "\n\t ", "你好", multiline, quoted)

        assertEquals(listOf("你好", multiline, quoted), ImePrefs(context).customPhrases)
        val saved = JSONArray(storage.getString(ImePrefs.KEY_CUSTOM_PHRASES, "[]"))
        assertEquals(3, saved.length())
        assertEquals(multiline, saved.getString(1))
        assertEquals(quoted, saved.getString(2))
    }

    @Test
    fun phraseLimitsApplyAfterCleaningAndDoNotTruncateIndividualPhrases() {
        val boundary = "字".repeat(200)
        val overLimit = "字".repeat(201)
        val remaining = (1..35).map { "常用语 $it" }
        prefs.customPhrases = listOf(" ", overLimit, boundary, boundary) + remaining

        val restored = ImePrefs(context).customPhrases
        assertEquals(30, restored.size)
        assertEquals(listOf(boundary) + remaining.take(29), restored)
        assertEquals(200, restored.first().length)
        assertFalse(restored.contains(overLimit))
    }

    @Test
    fun malformedOrMixedStoredPhraseDataCannotBreakSettings() {
        storage.edit().putString(ImePrefs.KEY_CUSTOM_PHRASES, "not valid JSON").apply()
        assertTrue(prefs.customPhrases.isEmpty())

        val mixed = JSONArray()
            .put(42)
            .put(JSONObject.NULL)
            .put("  保存的文字  ")
            .put(true)
            .put("保存的文字")
        storage.edit().putString(ImePrefs.KEY_CUSTOM_PHRASES, mixed.toString()).apply()
        assertEquals(listOf("保存的文字"), prefs.customPhrases)
    }
}
