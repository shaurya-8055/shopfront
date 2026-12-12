package com.shaurya.shopfront.ui.kit

import androidx.annotation.DrawableRes
import com.shaurya.shopfront.R

// Same rules, in the same order, as Go's categoryIcon: a word matches a keyword it starts with; first rule wins.
private val ICON_RULES = listOf(
    "pencil" to listOf("pen", "pencil"),
    "notebook" to listOf("notebook", "register", "copy"),
    "books" to listOf("book"),
    "paperclip" to listOf("office", "school", "stapler", "glue"),
    "gift" to listOf("gift"),
    "palette" to listOf("art", "craft", "colour", "color", "paint"),
)

fun categoryIconName(nameEn: String): String {
    val words = nameEn.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
    return ICON_RULES.firstOrNull { (_, keys) -> words.any { w -> keys.any { w.startsWith(it) } } }?.first ?: "memo"
}

@DrawableRes
fun categoryIcon(nameEn: String): Int = when (categoryIconName(nameEn)) {
    "pencil" -> R.drawable.fluent_pencil
    "notebook" -> R.drawable.fluent_notebook
    "books" -> R.drawable.fluent_books
    "paperclip" -> R.drawable.fluent_paperclip
    "gift" -> R.drawable.fluent_gift
    "palette" -> R.drawable.fluent_palette
    else -> R.drawable.fluent_memo
}
