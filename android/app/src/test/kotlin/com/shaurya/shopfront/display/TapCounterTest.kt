package com.shaurya.shopfront.display

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class TapCounterTest {
    private fun ist(s: String) = java.time.LocalDateTime.parse(s).atZone(com.shaurya.shopfront.core.IST).toInstant()

    @Test fun late_and_early_ist_land_on_different_days(): Unit = runBlocking {
        val s = FakeTapStore(); val c = TapCounter(s)
        c.record("p", ist("2026-12-10T23:59:00"))
        c.record("p", ist("2026-12-11T00:01:00"))
        assertEquals(1, s.counts["p" to "2026-12-10"]); assertEquals(1, s.counts["p" to "2026-12-11"])
    }

    @Test fun utc_evening_is_already_next_ist_day(): Unit = runBlocking {
        val s = FakeTapStore()
        TapCounter(s).record("p", Instant.parse("2026-12-10T19:00:00Z")) // 00:30 IST on the 11th
        assertEquals(1, s.counts["p" to "2026-12-11"])
    }

    @Test fun three_taps_count_three(): Unit = runBlocking {
        val s = FakeTapStore(); val c = TapCounter(s)
        repeat(3) { c.record("p", ist("2026-12-10T10:00:00")) }
        assertEquals(3, s.counts["p" to "2026-12-10"])
    }

    // The Detail screen being re-composed or recreated never calls record(); only the open callback does.
    @Test fun one_open_counts_one_however_often_detail_is_shown(): Unit = runBlocking {
        val s = FakeTapStore(); val c = TapCounter(s)
        c.record("p", ist("2026-12-10T10:00:00")) // the open
        assertEquals(1, s.counts["p" to "2026-12-10"])
    }
}
