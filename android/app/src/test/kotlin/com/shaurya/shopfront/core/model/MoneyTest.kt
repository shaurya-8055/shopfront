package com.shaurya.shopfront.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyTest {
    @Test fun wholeRupees() = assertEquals("₹12", Money.format(1200, SaleUnit.PIECE, false))
    @Test fun withPaise() = assertEquals("₹12.50", Money.format(1250, SaleUnit.PIECE, false))
    @Test fun unitEnglish() = assertEquals("₹2 / metre", Money.format(200, SaleUnit.METRE, false))
    @Test fun unitHindi() = assertEquals("₹2 / मीटर", Money.format(200, SaleUnit.METRE, true))
    @Test fun zero() = assertEquals("₹0", Money.format(0, SaleUnit.PIECE, false))
    @Test fun indianGrouping() = assertEquals("₹1,00,000", Money.format(10_000_000, SaleUnit.PIECE, false))
    @Test fun groupingWithPaise() = assertEquals("₹12,345.05", Money.format(1_234_505, SaleUnit.PIECE, false))
    @Test fun mrp() {
        assertTrue(Money.showMrp(4900, 5500))
        assertFalse(Money.showMrp(4900, 4900))
        assertFalse(Money.showMrp(4900, null))
    }

    @Test fun parseAcceptsUpToTwoDecimalsAndTheCap() {
        assertEquals(4950L, Money.parse("49.50"))
        assertEquals(4900L, Money.parse("49"))
        assertEquals(1250L, Money.parse("12.5"))
        assertEquals(100_000_000L, Money.parse("1000000"))
    }

    @Test fun parseRejectsBadInput() {
        for (bad in listOf("", "abc", "1.234", "1000000.01", "-5", "1.", ".5", "1,5", "0", "0.00")) assertNull(bad, Money.parse(bad))
    }

    @Test fun offPercentMatchesTheWebsite() {
        assertEquals(16, Money.offPercent(5000, 6000)); assertEquals(4, Money.offPercent(12000, 12500))
        assertEquals(0, Money.offPercent(5000, null)); assertEquals(0, Money.offPercent(5000, 5000))
        assertEquals(0, Money.offPercent(6000, 5000)); assertEquals(0, Money.offPercent(0, 5000))
    }
}
