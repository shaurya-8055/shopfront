package com.shaurya.shopfront.data.net

import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApiErrorTest {
    @Test
    fun priceConflictKeepsExtras() {
        val e = parseApiError(
            """{"error":{"code":"price_conflict","message":"Price changed.","current_price_paise":5500,"changed_by":"Papa","changed_at":"2026-12-10T10:00:00Z"}}"""
        )!!
        assertEquals("price_conflict", e.code)
        assertEquals("Price changed.", e.message)
        assertEquals(5500, e.extra["current_price_paise"]!!.jsonPrimitive.int)
        assertEquals("Papa", e.extra["changed_by"]!!.jsonPrimitive.content)
        assertEquals(setOf("current_price_paise", "changed_by", "changed_at"), e.extra.keys)
    }

    @Test
    fun validationKeepsField() {
        val e = parseApiError("""{"error":{"code":"validation","message":"bad","field":"name_en"}}""")!!
        assertEquals("name_en", e.extra["field"]!!.jsonPrimitive.content)
    }

    @Test
    fun nonJsonBodyGivesNull() {
        assertNull(parseApiError("<html>502 Bad Gateway</html>"))
        assertNull(parseApiError(""))
        assertNull(parseApiError(null))
        assertNull(parseApiError("""{"ok":false,"db":false}"""))
    }
}
