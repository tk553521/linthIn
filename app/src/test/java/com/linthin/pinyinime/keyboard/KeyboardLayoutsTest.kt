package com.linthin.pinyinime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutsTest {
    @Test
    fun numberAndPhoneBoardsEnterAllDigitsWithoutPinyinDecoding() {
        for (phone in listOf(false, true)) {
            val keys = KeyboardLayouts.numbers(phone).flatten()
            val digitKeys = keys.filter { it.output.length == 1 && it.output[0].isDigit() }
            assertEquals(('0'..'9').toSet(), digitKeys.map { it.output[0] }.toSet())
            assertTrue(digitKeys.all { it.type == KeyType.CHAR })
            assertFalse(keys.any { it.type == KeyType.T9_DIGIT })
        }
        val phoneCharacters = KeyboardLayouts.numbers(phone = true).flatten()
            .filter { it.type == KeyType.CHAR }.map { it.output }
        assertTrue(phoneCharacters.containsAll(listOf("+", "#", "*")))
    }

    @Test
    fun t9OnlyPredictsMappedDigitsAndKeepsEssentialActionsReachable() {
        val rows = KeyboardLayouts.t9()
        val keys = rows.flatten()
        assertEquals(4, rows.size)
        assertEquals(('2'..'9').toSet(), keys.filter { it.type == KeyType.T9_DIGIT }.map { it.output[0] }.toSet())
        assertTrue(keys.map { it.type }.containsAll(listOf(
            KeyType.SPACE, KeyType.ENTER, KeyType.SYMBOL, KeyType.LETTER, KeyType.MODE, KeyType.DELETE
        )))
        assertEquals(('0'..'9').toSet(), keys.mapNotNull { it.longPressOutput.singleOrNull() }.toSet())
    }
}
