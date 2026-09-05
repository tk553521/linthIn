package com.linthin.pinyinime.keyboard

import com.linthin.pinyinime.engine.T9Map

enum class KeyType {
    CHAR,       // normal character
    SHIFT,      // shift / caps
    DELETE,     // backspace
    ENTER,      // enter / go
    SPACE,      // space
    SYMBOL,     // switch to symbol board
    LETTER,     // switch back to letter board
    MODE,       // CN / EN toggle
    COMMA,      // ，or ,
    PERIOD,     // 。or .
    T9_DIGIT,   // keypad digit key (1..9,0): pinyin input via digit sequence
    T9_SWITCH,  // switch to T9 keypad board
    COPY,       // copy selected text (or whole field) to clipboard
    PASTE       // commit clipboard text into the editor
}

data class KeyDef(
    val type: KeyType,
    /** Primary label shown on key (or code point char). */
    val label: String = "",
    /** Character(s) produced when pressed in lowercase. */
    val output: String = label,
    /** Character(s) when shift is on. */
    val outputShift: String = output.uppercase(),
    /** Relative width weight in the row. */
    val weight: Float = 1f,
    val isSpecial: Boolean = false,
    val isEnter: Boolean = false,
    /** Secondary caption on keypad digits (e.g. "abc" under "2"). */
    val subLabel: String = ""
)

object KeyboardLayouts {

    fun letters(): List<List<KeyDef>> {
        fun ch(c: String) = KeyDef(KeyType.CHAR, label = c, output = c, outputShift = c.uppercase())
        return listOf(
            listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").map { ch(it) },
            listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").map { ch(it) },
            listOf(
                KeyDef(KeyType.SHIFT, "", weight = 1.4f, isSpecial = true),
                ch("z"), ch("x"), ch("c"), ch("v"), ch("b"), ch("n"), ch("m"),
                KeyDef(KeyType.DELETE, "", weight = 1.4f, isSpecial = true)
            ),
            listOf(
                KeyDef(KeyType.SYMBOL, "?123", weight = 1.1f, isSpecial = true),
                KeyDef(KeyType.MODE, "中", weight = 1.1f, isSpecial = true),
                KeyDef(KeyType.COMMA, "，", output = "，", outputShift = ","),
                KeyDef(KeyType.SPACE, "空格", weight = 2.6f, isSpecial = true),
                KeyDef(KeyType.PERIOD, "。", output = "。", outputShift = "."),
                KeyDef(KeyType.COPY, "", weight = 1.0f, isSpecial = true),
                KeyDef(KeyType.PASTE, "", weight = 1.0f, isSpecial = true),
                KeyDef(KeyType.T9_SWITCH, "九宫", weight = 1.1f, isSpecial = true),
                KeyDef(KeyType.ENTER, "确认", weight = 1.4f, isEnter = true, isSpecial = true)
            )
        )
    }

    /**
     * Classic 3x4 T9 keypad for predictive pinyin input. Row 4: back to full
     * keyboard / 0 (acts as space) / delete; row 5 reuses the function row.
     */
    fun t9(): List<List<KeyDef>> {
        fun digit(d: Char) = KeyDef(
            KeyType.T9_DIGIT,
            label = d.toString(),
            output = d.toString(),
            outputShift = d.toString(),
            subLabel = T9Map.lettersOf(d)
        )
        return listOf(
            listOf(digit('1'), digit('2'), digit('3')),
            listOf(digit('4'), digit('5'), digit('6')),
            listOf(digit('7'), digit('8'), digit('9')),
            listOf(
                KeyDef(KeyType.LETTER, "ABC", weight = 1.4f, isSpecial = true),
                digit('0'),
                KeyDef(KeyType.DELETE, "", weight = 1.4f, isSpecial = true)
            ),
            listOf(
                KeyDef(KeyType.MODE, "中", weight = 1.1f, isSpecial = true),
                KeyDef(KeyType.COMMA, "，", output = "，", outputShift = ","),
                // 3.6 (not 3.7) so the switch-key prefix sums to 8.7:
                // the T9 row has one fewer gap than the QWERTY row, which
                // would otherwise push the 字母 key ~8px off the 九宫 key.
                KeyDef(KeyType.SPACE, "空格", weight = 3.6f, isSpecial = true),
                KeyDef(KeyType.PERIOD, "。", output = "。", outputShift = "."),
                KeyDef(KeyType.COPY, "", weight = 1.0f, isSpecial = true),
                KeyDef(KeyType.PASTE, "", weight = 1.0f, isSpecial = true),
                // Same slot as the QWERTY board's 九宫 key so the board
                // switch buttons never move between layouts (weights sum
                // 11.3 on both rows; 8.7 before the switch key on both).
                KeyDef(KeyType.LETTER, "字母", weight = 1.1f, isSpecial = true),
                KeyDef(KeyType.ENTER, "确认", weight = 1.5f, isEnter = true, isSpecial = true)
            )
        )
    }

    fun symbolsPage1(): List<List<KeyDef>> {
        fun s(c: String) = KeyDef(KeyType.CHAR, c, output = c, outputShift = c)
        return listOf(
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").map { s(it) },
            listOf("@", "#", "¥", "_", "&", "-", "+", "(", ")", "/").map { s(it) },
            listOf(
                KeyDef(KeyType.SYMBOL, "符", weight = 1.4f, isSpecial = true),
                s("*"), s("\""), s("'"), s(":"), s(";"), s("!"), s("?"),
                KeyDef(KeyType.DELETE, "", weight = 1.4f, isSpecial = true)
            ),
            listOf(
                KeyDef(KeyType.LETTER, "ABC", weight = 1.4f, isSpecial = true),
                KeyDef(KeyType.MODE, "中", weight = 1.2f, isSpecial = true),
                s("，"),
                KeyDef(KeyType.SPACE, "空格", weight = 4f, isSpecial = true),
                s("。"),
                KeyDef(KeyType.ENTER, "确认", weight = 1.6f, isEnter = true, isSpecial = true)
            )
        )
    }

    fun symbolsPage2(): List<List<KeyDef>> {
        fun s(c: String) = KeyDef(KeyType.CHAR, c, output = c, outputShift = c)
        return listOf(
            listOf("～", "·", "「", "」", "『", "』", "€", "£", "₩", "₹").map { s(it) },
            listOf("《", "》", "‹", "›", "§", "±", "×", "÷", "°", "□").map { s(it) },
            listOf(
                KeyDef(KeyType.SYMBOL, "123", weight = 1.4f, isSpecial = true),
                s("…"), s("、"), s("—"), s("·"), s("【"), s("】"), s("{"), s("}"),
                KeyDef(KeyType.DELETE, "", weight = 1.4f, isSpecial = true)
            ),
            listOf(
                KeyDef(KeyType.LETTER, "ABC", weight = 1.4f, isSpecial = true),
                KeyDef(KeyType.MODE, "中", weight = 1.2f, isSpecial = true),
                s("，"),
                KeyDef(KeyType.SPACE, "空格", weight = 4f, isSpecial = true),
                s("。"),
                KeyDef(KeyType.ENTER, "确认", weight = 1.6f, isEnter = true, isSpecial = true)
            )
        )
    }
}
