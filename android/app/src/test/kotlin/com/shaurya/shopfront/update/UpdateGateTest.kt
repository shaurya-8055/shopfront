package com.shaurya.shopfront.update

import com.shaurya.shopfront.core.IST
import com.shaurya.shopfront.kiosk.ShopHours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

class UpdateGateTest {
    private val hours = ShopHours() // 09:00-21:00
    private fun at(d: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, d, h, m, 0, 0, IST)

    @Test fun neverWhileShopIsOpen() = assertFalse(UpdateGate.nightlyDue(at(11, 12), hours, null))
    @Test fun dueAtNightIfNeverActed() = assertTrue(UpdateGate.nightlyDue(at(11, 23), hours, null))
    @Test fun onceDoneNotDueAgainSameNight() {
        val key = UpdateGate.nightKey(at(11, 23), hours)
        assertFalse(UpdateGate.nightlyDue(at(12, 2), hours, key)) // after midnight is still the same night
        assertFalse(UpdateGate.nightlyDue(at(11, 23, 59), hours, key))
    }
    @Test fun dueAgainNextNight() {
        val key = UpdateGate.nightKey(at(11, 23), hours)
        assertTrue(UpdateGate.nightlyDue(at(12, 22), hours, key))
    }
    @Test fun nightKeyIsTheEveningDate() {
        assertEquals(LocalDate.of(2026, 12, 11), UpdateGate.nightKey(at(12, 3), hours))
        assertEquals(LocalDate.of(2026, 12, 11), UpdateGate.nightKey(at(11, 22), hours))
    }
    @Test fun ownerChecksAtMostEverySixHours() {
        val h = 3_600_000L
        assertTrue(UpdateGate.ownerCheckDue(0L, 1_000_000_000L))
        assertFalse(UpdateGate.ownerCheckDue(100 * h, 100 * h + 5 * h + 59 * 60_000))
        assertTrue(UpdateGate.ownerCheckDue(100 * h, 106 * h))
    }
}
