package com.shaurya.shopfront.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Uuid7Test {
    private val v7 = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

    @Test
    fun thousandIdsAreUniqueAndWellFormed() {
        val ids = List(1000) { Uuid7.next() }
        assertEquals(1000, ids.toSet().size)
        ids.forEach { assertTrue("bad uuid $it", v7.matches(it)) }
    }

    @Test
    fun idsFromDifferentMillisecondsSortInCreationOrder() {
        val ids = (0L until 100L).map { Uuid7.next(nowMillis = 1_700_000_000_000L + it) }
        assertEquals(ids.sorted(), ids)
    }

    @Test
    fun timestampIsEncodedInFirst48Bits() {
        val id = Uuid7.next(nowMillis = 0x0123456789ABL)
        assertTrue(id, id.startsWith("01234567-89ab-7"))
    }
}
