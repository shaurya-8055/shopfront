package com.shaurya.shopfront.data.db

object FtsQuery {
    // Letters, digits and combining marks survive: Devanagari vowel signs are marks (\p{M}).
    private val notWord = Regex("[^\\p{L}\\p{N}\\p{M}]+")

    fun from(input: String): String? =
        notWord.replace(input, " ").trim().split(' ')
            .filter { it.isNotEmpty() }
            .takeIf { it.isNotEmpty() }
            ?.joinToString(" ") { "$it*" }
}
