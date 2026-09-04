package com.linthin.pinyinime.engine

data class DictEntry(
    val pinyin: String,
    val word: String,
    var frequency: Int
)

data class Candidate(
    val word: String,
    val pinyin: String,
    val frequency: Int,
    val matchedLength: Int
)
