package com.shaurya.shopfront.kiosk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HiddenExitTest {
    private fun HiddenExit.taps(n: Int, spanMs: Long, x: Float = 10f, y: Float = 10f, start: Long = 0): Boolean {
        var r = false
        for (i in 0 until n) r = onTap(x, y, start + spanMs * i / (n - 1))
        return r
    }

    @Test fun fiveTapsIn2900ms() = assertTrue(HiddenExit(100f).taps(5, 2900))
    @Test fun fiveTapsOver3100ms() = assertFalse(HiddenExit(100f).taps(5, 3100))
    @Test fun fourTapsNotEnough() = assertFalse(HiddenExit(100f).taps(4, 1000))

    @Test fun outsideTapResets() {
        val h = HiddenExit(100f)
        repeat(4) { assertFalse(h.onTap(10f, 10f, it * 100L)) }
        assertFalse(h.onTap(500f, 500f, 500))
        assertFalse(h.onTap(10f, 10f, 600)) // would be the 5th without the reset
    }

    @Test fun triggersAgainAfterFiring() {
        val h = HiddenExit(100f)
        assertTrue(h.taps(5, 1000))
        assertFalse(h.onTap(10f, 10f, 1100))
    }
}
