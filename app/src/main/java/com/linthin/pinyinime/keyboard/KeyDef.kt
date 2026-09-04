package com.linthin.pinyinime.keyboard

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
    PERIOD      // 。or .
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
    val isEnter: Boolean = false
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
                KeyDef(KeyType.SYMBOL, "?123", weight = 1.4f, isSpecial = true),
                KeyDef(KeyType.MODE, "中", weight = 1.2f, isSpecial = true),
                KeyDef(KeyType.COMMA, "，", output = "，", outputShift = ","),
                KeyDef(KeyType.SPACE, "空格", weight = 4f, isSpecial = true),
                KeyDef(KeyType.PERIOD, "。", output = "。", outputShift = "."),
                KeyDef(KeyType.ENTER, "确认", weight = 1.6f, isEnter = true, isSpecial = true)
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
