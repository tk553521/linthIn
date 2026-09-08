package com.linthin.pinyinime.engine

import java.util.Locale

/** Shared spelling rules for dictionary keys, decoding and learned phrases. */
object PinyinNormalizer {
    /**
     * A keyboard uses v for ü. Accept both common spellings of lüe/nüe;
     * these substitutions preserve the length of the ASCII composing buffer.
     */
    fun normalizeLetters(raw: String): String = raw.lowercase(Locale.ROOT)
        .replace('ü', 'v')
        .filter { it in 'a'..'z' }
        .replace("lue", "lve")
        .replace("nue", "nve")
}
