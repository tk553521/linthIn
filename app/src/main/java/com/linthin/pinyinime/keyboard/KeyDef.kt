package com.linthin.pinyinime.keyboard

import com.linthin.pinyinime.engine.T9Map

enum class KeyType {
    CHAR,
    SHIFT,
    DELETE,
    ENTER,
    SPACE,
    SYMBOL,
    LETTER,
    MODE,
    COMMA,
    PERIOD,
    T9_DIGIT,
    T9_SWITCH,
    COPY,
    PASTE
}

data class KeyDef(
    val type: KeyType,
    val label: String = "",
    val output: String = label,
    val outputShift: String = output.uppercase(),
    val weight: Float = 1f,
    val isSpecial: Boolean = false,
    val isEnter: Boolean = false,
    val subLabel: String = "",
    /** A real alternate character; keys without one keep their normal release action. */
    val longPressOutput: String = ""
)

object KeyboardLayouts {

    /** Clipboard and layout tools live above the keys, leaving a generous space bar. */
    fun letters(numberRow: Boolean = false): List<List<KeyDef>> {
        fun ch(c: Char, digit: Char? = null) = KeyDef(
            KeyType.CHAR,
            label = c.toString(),
            subLabel = if (!numberRow) digit?.toString().orEmpty() else "",
            longPressOutput = digit?.toString().orEmpty()
        )
        val rows = listOf(
            "qwertyuiop".mapIndexed { index, c -> ch(c, "1234567890"[index]) },
            "asdfghjkl".map { ch(it) },
            listOf(KeyDef(KeyType.SHIFT, weight = 1.45f, isSpecial = true)) +
                "zxcvbnm".map { ch(it) } +
                KeyDef(KeyType.DELETE, weight = 1.45f, isSpecial = true),
            listOf(
                KeyDef(KeyType.SYMBOL, "123", weight = 1.25f, isSpecial = true),
                KeyDef(KeyType.MODE, "中 / 英", weight = 1.15f, isSpecial = true),
                comma(weight = 0.8f),
                KeyDef(KeyType.SPACE, "空格", weight = 3.9f),
                period(weight = 0.8f),
                enter(weight = 1.5f)
            )
        )
        return if (numberRow) listOf("1234567890".map { symbol(it.toString()) }) + rows else rows
    }

    /**
     * Four compact rows. Only 2–9 enter the pinyin decoder; the old "1"
     * pinyin key could never produce a legal syllable, so it now holds comma.
     * Holding a keypad key enters its digit directly (space holds zero).
     */
    fun t9(): List<List<KeyDef>> {
        fun digit(d: Char) = KeyDef(
            KeyType.T9_DIGIT,
            label = d.toString(),
            outputShift = d.toString(),
            subLabel = T9Map.lettersOf(d).uppercase(),
            longPressOutput = d.toString()
        )
        return listOf(
            listOf(
                comma().copy(subLabel = "1", longPressOutput = "1"),
                digit('2'), digit('3'),
                KeyDef(KeyType.DELETE, weight = 0.8f, isSpecial = true)
            ),
            listOf(
                digit('4'), digit('5'), digit('6'),
                KeyDef(KeyType.SYMBOL, "123", weight = 0.8f, isSpecial = true)
            ),
            listOf(
                digit('7'), digit('8'), digit('9'),
                KeyDef(KeyType.LETTER, "ABC", weight = 0.8f, isSpecial = true)
            ),
            listOf(
                KeyDef(KeyType.MODE, "中 / 英", weight = 0.8f, isSpecial = true),
                period(weight = 0.65f),
                KeyDef(KeyType.SPACE, "空格", weight = 1.55f, longPressOutput = "0"),
                enter(weight = 0.8f)
            )
        )
    }

    /** Number/phone input always commits CHAR values, never T9 composition. */
    fun numbers(phone: Boolean = false): List<List<KeyDef>> = listOf(
        listOf(symbol("1"), symbol("2"), symbol("3"),
            KeyDef(KeyType.DELETE, weight = 0.8f, isSpecial = true)),
        listOf(symbol("4"), symbol("5"), symbol("6"),
            symbol(if (phone) "+" else "-").copy(weight = 0.8f, isSpecial = true)),
        listOf(symbol("7"), symbol("8"), symbol("9"),
            symbol(if (phone) "#" else ".").copy(weight = 0.8f, isSpecial = true)),
        listOf(
            KeyDef(KeyType.LETTER, "ABC", isSpecial = true),
            symbol("0"),
            if (phone) symbol("*") else KeyDef(KeyType.SYMBOL, "#+=", isSpecial = true),
            enter(weight = 0.8f)
        )
    )

    fun symbolsPage1(): List<List<KeyDef>> = listOf(
        "1234567890".map { symbol(it.toString()) },
        listOf("@", "#", "¥", "_", "&", "-", "+", "(", ")", "/").map(::symbol),
        listOf(KeyDef(KeyType.SYMBOL, "#+=", weight = 1.45f, isSpecial = true)) +
            listOf("*", "\"", "'", ":", ";", "!", "?").map(::symbol) +
            KeyDef(KeyType.DELETE, weight = 1.45f, isSpecial = true),
        symbolBottomRow()
    )

    fun symbolsPage2(): List<List<KeyDef>> = listOf(
        listOf("～", "·", "「", "」", "『", "』", "€", "£", "₩", "₹").map(::symbol),
        listOf("《", "》", "‹", "›", "§", "±", "×", "÷", "°", "=").map(::symbol),
        listOf(KeyDef(KeyType.SYMBOL, "123", weight = 1.45f, isSpecial = true)) +
            listOf("…", "、", "—", "【", "】", "{", "}").map(::symbol) +
            KeyDef(KeyType.DELETE, weight = 1.45f, isSpecial = true),
        symbolBottomRow()
    )

    private fun symbolBottomRow() = listOf(
        KeyDef(KeyType.LETTER, "ABC", weight = 1.25f, isSpecial = true),
        KeyDef(KeyType.MODE, "中 / 英", weight = 1.15f, isSpecial = true),
        comma(weight = 0.8f),
        KeyDef(KeyType.SPACE, "空格", weight = 3.9f),
        period(weight = 0.8f),
        enter(weight = 1.5f)
    )

    private fun symbol(value: String) = KeyDef(
        KeyType.CHAR, label = value, outputShift = value
    )

    private fun comma(weight: Float = 1f) = KeyDef(
        KeyType.COMMA, "，", outputShift = ",", weight = weight
    )

    private fun period(weight: Float = 1f) = KeyDef(
        KeyType.PERIOD, "。", outputShift = ".", weight = weight
    )

    private fun enter(weight: Float = 1f) = KeyDef(
        KeyType.ENTER, "换行", weight = weight, isEnter = true, isSpecial = true
    )
}
