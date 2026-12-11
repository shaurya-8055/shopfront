package com.shaurya.shopfront.data.db

import java.text.Normalizer

object FtsQuery {
    // Format chars (ZWJ/ZWNJ) vanish so Hindi conjuncts stay one token; other non-word chars become spaces.
    // Letters, digits and combining marks survive: Devanagari vowel signs are marks (\p{M}).
    private val format = Regex("\\p{Cf}")
    private val notWord = Regex("[^\\p{L}\\p{N}\\p{M}]+")

    fun from(input: String): String? =
        notWord.replace(format.replace(Normalizer.normalize(input, Normalizer.Form.NFC), ""), " ").trim().split(' ')
            .filter { it.isNotEmpty() }
            .takeIf { it.isNotEmpty() }
            ?.joinToString(" ") { "$it*" }
}
