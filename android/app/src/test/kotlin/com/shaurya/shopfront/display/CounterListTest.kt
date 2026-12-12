package com.shaurya.shopfront.display

import com.shaurya.shopfront.data.db.ProductEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CounterListTest {
    private fun p(id: String, price: Long, name: String = id) =
        ProductEntity(id, "c1", name, null, null, price, "PIECE", null, null, null, null, false, false, 1, false, "t", null, null)
    @Test fun addTwiceIsOneLineQtyTwo() { val c = CounterList(); c.add(p("a", 500)); c.add(p("a", 500))
        assertEquals(1, c.lines.value.size); assertEquals(2, c.qtyOf("a")); assertEquals(2, c.count.value); assertEquals(1000, c.totalPaise.value) }
    @Test fun reAddRefreshesPrice() { val c = CounterList(); c.add(p("a", 500)); c.add(p("a", 700, "A new"))
        assertEquals(700, c.lines.value.single().pricePaise); assertEquals("A new", c.lines.value.single().nameEn); assertEquals(1400, c.totalPaise.value) }
    @Test fun qtyClampsAndZeroRemoves() { val c = CounterList(); c.add(p("a", 500)); c.setQty("a", 150); assertEquals(99, c.qtyOf("a"))
        repeat(3) { c.add(p("a", 500)) }; assertEquals(99, c.qtyOf("a")); c.setQty("a", 0); assertTrue(c.lines.value.isEmpty()); assertEquals(0, c.count.value) }
    @Test fun keepsInsertionOrderAndClears() { val c = CounterList(); c.add(p("b", 1)); c.add(p("a", 1))
        assertEquals(listOf("b", "a"), c.lines.value.map { it.id }); c.clear(); assertTrue(c.lines.value.isEmpty()); assertEquals(0L, c.totalPaise.value) }
}
