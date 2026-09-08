package com.linthin.pinyinime.engine

/**
 * Classic T9 keypad: 2..9 hold letters; [toDigits] translates a pinyin
 * string into the digit sequence a user would type on a 3x4 keypad.
 */
object T9Map {

    /** Key label letters for each digit (2..9), e.g. '2' -> "abc". */
    fun lettersOf(digit: Char): String = when (digit) {
        '2' -> "abc"
        '3' -> "def"
        '4' -> "ghi"
        '5' -> "jkl"
        '6' -> "mno"
        '7' -> "pqrs"
        '8' -> "tuv"
        '9' -> "wxyz"
        else -> ""
    }

    private val CHAR_TO_DIGIT: Map<Char, Char> = buildMap {
        for (d in '2'..'9') {
            for (l in lettersOf(d)) put(l, d)
        }
    }

    /**
     * One letter -> the keypad digit that contains it. Non a-zA-Z input is
     * returned unchanged.
     */
    fun digitOf(ch: Char): Char {
        val lower = ch.lowercaseChar().let { if (it == 'ü') 'v' else it }
        return CHAR_TO_DIGIT[lower] ?: ch
    }

    /** Maps a pinyin string to its T9 digit string (non-letters unchanged). */
    fun toDigits(pinyin: String): String = buildString(pinyin.length) {
        for (c in pinyin) append(digitOf(c))
    }
}
