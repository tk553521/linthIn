package com.linthin.pinyinime.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.linthin.pinyinime.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = android.app.Application::class)
class EditorFieldPolicyTest {
    private fun policy(type: Int, options: Int = EditorInfo.IME_ACTION_NONE, t9: Boolean = true, incognito: Boolean = false) =
        EditorFieldPolicy.from(EditorInfo().apply { inputType = type; imeOptions = options }, t9, incognito)

    @Test fun normalTextRemembersThePreferredLayout() {
        val state = policy(InputType.TYPE_CLASS_TEXT)
        assertEquals(KeyboardView.Board.T9, state.board)
        assertTrue(state.chineseAllowed)
        assertTrue(state.learningAllowed)
        assertEquals(KeyboardView.Board.LETTERS, policy(InputType.TYPE_CLASS_TEXT, t9 = false).board)
    }

    @Test fun numberAndPhoneFieldsBypassThePinyinLayout() {
        assertEquals(KeyboardView.Board.NUMBER, policy(InputType.TYPE_CLASS_NUMBER).board)
        val phone = policy(InputType.TYPE_CLASS_PHONE)
        assertEquals(KeyboardView.Board.NUMBER, phone.board)
        assertTrue(phone.phone)
        assertFalse(phone.chineseAllowed)
    }

    @Test fun allPasswordVariationsDisableLearningAndComposition() {
        for (variation in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            val state = policy(InputType.TYPE_CLASS_TEXT or variation)
            assertTrue(state.sensitive)
            assertFalse(state.learningAllowed)
            assertFalse(state.chineseAllowed)
            assertEquals(KeyboardView.Board.LETTERS, state.board)
        }
        val pin = policy(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        assertTrue(pin.sensitive)
        assertFalse(pin.learningAllowed)
        assertEquals(KeyboardView.Board.NUMBER, pin.board)
    }

    @Test fun addressesAndWebEmailAlwaysStartWithLetters() {
        for (variation in listOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI)) {
            val state = policy(InputType.TYPE_CLASS_TEXT or variation)
            assertEquals(KeyboardView.Board.LETTERS, state.board)
            assertFalse(state.chineseAllowed)
        }
    }

    @Test fun emailSubjectsAllowChineseWithEitherPreferredLayout() {
        val type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT
        for (preferT9 in listOf(true, false)) {
            val state = policy(type, t9 = preferT9)
            assertTrue(state.chineseAllowed)
            assertTrue(state.learningAllowed)
            assertFalse(state.sensitive)
            assertEquals(if (preferT9) KeyboardView.Board.T9 else KeyboardView.Board.LETTERS, state.board)
        }
    }

    @Test fun incognitoAndEditorPrivacyFlagsIndependentlyDisableLearning() {
        val incognito = policy(InputType.TYPE_CLASS_TEXT, incognito = true)
        assertFalse(incognito.learningAllowed)
        assertTrue(incognito.chineseAllowed)
        val optedOut = policy(InputType.TYPE_CLASS_TEXT,
            EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertFalse(optedOut.learningAllowed)
        assertEquals(R.string.ime_action_done, optedOut.enterLabel)
    }

    @Test fun editorActionsHaveMatchingLabels() {
        for ((action, label) in listOf(
            EditorInfo.IME_ACTION_SEARCH to R.string.ime_action_search,
            EditorInfo.IME_ACTION_SEND to R.string.ime_action_send,
            EditorInfo.IME_ACTION_NEXT to R.string.ime_action_next,
            EditorInfo.IME_ACTION_DONE to R.string.ime_action_done,
            EditorInfo.IME_ACTION_GO to R.string.ime_action_go)) {
            val state = policy(InputType.TYPE_CLASS_TEXT, action)
            assertEquals(action, state.action)
            assertEquals(label, state.enterLabel)
        }
    }

    @Test fun multilineNoEnterActionShowsReturnInsteadOfAnActionLabel() {
        val state = policy(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION)
        assertEquals(EditorInfo.IME_ACTION_NONE, state.action)
        assertEquals(R.string.ime_action_return, state.enterLabel)
    }
}
