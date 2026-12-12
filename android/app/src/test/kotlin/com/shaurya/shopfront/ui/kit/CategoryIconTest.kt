package com.shaurya.shopfront.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryIconTest {
    @Test fun table() {
        val cases = mapOf(
            "Pens and Pencils" to "pencil", "Pen" to "pencil", "Notebooks" to "notebook", "Registers" to "notebook",
            "Copy" to "notebook", "Books" to "books", "School Books" to "books", // "school" is checked after "book"
            "Office and School supplies" to "paperclip", "Staplers & Glue" to "paperclip", "Gift Items" to "gift",
            "Art & Craft" to "palette", "Colours" to "palette", "Rates" to "memo", "Openers" to "memo", "" to "memo",
            "NOTEBOOK" to "notebook", "Spiral-Notebook" to "notebook",
        )
        cases.forEach { (name, icon) -> assertEquals(name, icon, categoryIconName(name)) }
    }
}
