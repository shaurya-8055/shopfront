package com.shaurya.shopfront.kiosk

import com.shaurya.shopfront.core.IST
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

class ShopHoursTest {
    private val hours = ShopHours()
    private fun at(h: Int, m: Int) = ZonedDateTime.of(LocalDate.of(2026, 12, 10), LocalTime.of(h, m), IST)

    @Test fun boundaries() {
        assertFalse(hours.isOpen(at(8, 59)))
        assertTrue(hours.isOpen(at(9, 0)))
        assertTrue(hours.isOpen(at(20, 59)))
        assertFalse(hours.isOpen(at(21, 0)))
    }

    @Test fun nextOpenAfterClose() = assertEquals(at(9, 0).plusDays(1), hours.nextOpen(at(22, 0)))
    @Test fun nextOpenBeforeOpen() = assertEquals(at(9, 0), hours.nextOpen(at(8, 0)))
    @Test fun nextOpenAtOpenIsTomorrow() = assertEquals(at(9, 0).plusDays(1), hours.nextOpen(at(9, 0)))

    @Test fun utcInputIsEvaluatedInIst() {
        // 03:30 UTC = 09:00 IST
        assertTrue(hours.isOpen(ZonedDateTime.of(2026, 12, 10, 3, 30, 0, 0, java.time.ZoneOffset.UTC)))
    }
}
