package com.linthin.pinyinime.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Classic T9 keypad mapping: letters 2..9, used to translate pinyin strings
 * into digit sequences for predictive keypad input.
 */
class T9MapTest {

    @Test
    fun digitOfMapsLettersToClassicKeypad() {
        assertEquals('2', T9Map.digitOf('a'))
        assertEquals('2', T9Map.digitOf('b'))
        assertEquals('2', T9Map.digitOf('c'))
        assertEquals('3', T9Map.digitOf('d'))
        assertEquals('3', T9Map.digitOf('f'))
        assertEquals('4', T9Map.digitOf('g'))
        assertEquals('5', T9Map.digitOf('j'))
        assertEquals('6', T9Map.digitOf('n'))
        assertEquals('6', T9Map.digitOf('o'))
        assertEquals('7', T9Map.digitOf('p'))
        assertEquals('7', T9Map.digitOf('s'))
        assertEquals('8', T9Map.digitOf('t'))
        assertEquals('8', T9Map.digitOf('v'))
        assertEquals('9', T9Map.digitOf('w'))
        assertEquals('9', T9Map.digitOf('z'))
    }

    @Test
    fun digitOfNormalizesUppercase() {
        assertEquals('2', T9Map.digitOf('A'))
        assertEquals('6', T9Map.digitOf('N'))
        assertEquals('9', T9Map.digitOf('Z'))
    }

    @Test
    fun umlautAndKeyboardVUseTheSameDigit() {
        assertEquals('8', T9Map.digitOf('ü'))
        assertEquals('8', T9Map.digitOf('Ü'))
        assertEquals(T9Map.toDigits("lve"), T9Map.toDigits("lüe"))
        assertEquals(T9Map.toDigits("nv"), T9Map.toDigits("nü"))
    }

    @Test
    fun toDigitsMapsWholePinyinStrings() {
        assertEquals("94664486", T9Map.toDigits("zhongguo"))
        assertEquals("64426", T9Map.toDigits("nihao"))
        assertEquals("96636", T9Map.toDigits("women"))
        assertEquals("94", T9Map.toDigits("zh"))
    }

    @Test
    fun toDigitsLeavesNonLetterCharactersUnchanged() {
        assertEquals("6 4", T9Map.toDigits("n h"))
        assertEquals("6?4426", T9Map.toDigits("n?hhao"))
    }
}
