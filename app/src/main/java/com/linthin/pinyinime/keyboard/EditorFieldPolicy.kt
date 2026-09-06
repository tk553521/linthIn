package com.linthin.pinyinime.keyboard

import android.annotation.SuppressLint

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.linthin.pinyinime.R

/** One field policy drives the layout, enter label, composing and privacy gates. */
data class EditorFieldPolicy(
    val legacy: Boolean,
    val sensitive: Boolean,
    val learningAllowed: Boolean,
    val chineseAllowed: Boolean,
    val board: KeyboardView.Board,
    val phone: Boolean,
    val action: Int,
    val enterLabel: Int
) {
    companion object {
        // This privacy bit is an inlined constant, safe to inspect on older Android releases too.
        @SuppressLint("InlinedApi")
        fun from(info: EditorInfo?, preferT9: Boolean, incognito: Boolean): EditorFieldPolicy {
            val type = info?.inputType ?: InputType.TYPE_NULL
            val cls = type and InputType.TYPE_MASK_CLASS
            val variation = type and InputType.TYPE_MASK_VARIATION
            val options = info?.imeOptions ?: 0
            val sensitive = (cls == InputType.TYPE_CLASS_TEXT && variation in setOf(
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )) || (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
            val chineseAllowed = !sensitive && cls == InputType.TYPE_CLASS_TEXT && variation !in setOf(
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_URI
            )
            val numeric = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE ||
                cls == InputType.TYPE_CLASS_DATETIME
            val action = if (options and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) EditorInfo.IME_ACTION_NONE
                else options and EditorInfo.IME_MASK_ACTION
            return EditorFieldPolicy(
                legacy = type == InputType.TYPE_NULL,
                sensitive = sensitive,
                learningAllowed = !sensitive && !incognito && options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0,
                chineseAllowed = chineseAllowed,
                board = when {
                    numeric -> KeyboardView.Board.NUMBER
                    chineseAllowed && preferT9 -> KeyboardView.Board.T9
                    else -> KeyboardView.Board.LETTERS
                },
                phone = cls == InputType.TYPE_CLASS_PHONE,
                action = action,
                enterLabel = when (action) {
                    EditorInfo.IME_ACTION_SEARCH -> R.string.ime_action_search
                    EditorInfo.IME_ACTION_SEND -> R.string.ime_action_send
                    EditorInfo.IME_ACTION_NEXT -> R.string.ime_action_next
                    EditorInfo.IME_ACTION_DONE -> R.string.ime_action_done
                    EditorInfo.IME_ACTION_GO -> R.string.ime_action_go
                    EditorInfo.IME_ACTION_PREVIOUS -> R.string.ime_action_previous
                    else -> R.string.ime_action_return
                }
            )
        }
    }
}
