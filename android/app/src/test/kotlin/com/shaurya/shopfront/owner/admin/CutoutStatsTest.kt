package com.shaurya.shopfront.owner.admin

import com.shaurya.shopfront.data.db.CutoutMetricEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class CutoutStatsTest {
    private fun m(ms: Long, touched: Boolean = false, failed: Boolean = false) = CutoutMetricEntity(0, ms, touched, failed, 0)

    @Test fun noRunsGivesNoStats(): Unit = assertNull(cutoutStats(emptyList()))

    @Test fun medianAndP90UseOnlyRunsThatFinished() {
        val s = cutoutStats((1..10).map { m(it * 100L) } + m(9999, failed = true))!!
        assertEquals(550L, s.medianMs) // average of 500 and 600
        assertEquals(900L, s.p90Ms)    // nearest rank: ceil(0.9 * 10) = 9th
        assertEquals(11, s.runs)
    }

    @Test fun percentagesAreOfAllRuns() {
        val s = cutoutStats(listOf(m(100, touched = true), m(200), m(300, failed = true), m(400)))!!
        assertEquals(25, s.touchedUpPct)
        assertEquals(25, s.failedPct)
    }

    @Test fun allFailedHasNoTimings() {
        val s = cutoutStats(listOf(m(100, failed = true)))!!
        assertNull(s.medianMs); assertNull(s.p90Ms); assertEquals(100, s.failedPct)
    }

    @Test fun singleRunIsItsOwnMedianAndP90() {
        val s = cutoutStats(listOf(m(321)))!!
        assertEquals(321L, s.medianMs); assertEquals(321L, s.p90Ms)
    }

    @Test fun countdownNeverGoesNegativeAndBadInputIsExpired() {
        val now = Instant.parse("2026-12-10T10:00:00Z")
        assertEquals(600L, secondsLeft("2026-12-10T10:10:00.5Z", now))
        assertEquals(0L, secondsLeft("2026-12-10T09:00:00Z", now))
        assertEquals(0L, secondsLeft("nope", now))
        assertEquals("9:05", mmss(545))
    }
}
