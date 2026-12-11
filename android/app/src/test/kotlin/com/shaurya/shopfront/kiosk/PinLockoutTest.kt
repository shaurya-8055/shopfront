package com.shaurya.shopfront.kiosk

import org.junit.Assert.assertEquals
import org.junit.Test

class PinLockoutTest {
    private fun PinLockout.fail(n: Int, at: Long = 0) = repeat(n) { recordFailure(at) }

    @Test fun fourFailuresDoNotLock() {
        val l = PinLockout().apply { fail(4) }
        assertEquals(0L, l.remainingMs(0))
    }

    @Test fun fifthFailureLocksFor30s() {
        val l = PinLockout().apply { fail(5) }
        assertEquals(30_000L, l.remainingMs(0))
        assertEquals(10_000L, l.remainingMs(20_000))
        assertEquals(0L, l.remainingMs(30_000))
    }

    @Test fun furtherFailuresDoubleAndCapAtTenMinutes() {
        val l = PinLockout().apply { fail(5) }
        l.recordFailure(30_000)
        assertEquals(60_000L, l.remainingMs(30_000))
        l.fail(10, 1_000_000)
        assertEquals(600_000L, l.remainingMs(1_000_000))
    }

    @Test fun successResets() {
        val l = PinLockout().apply { fail(5) }
        l.recordSuccess()
        assertEquals(0L, l.remainingMs(0))
        l.fail(4)
        assertEquals(0L, l.remainingMs(0))
    }
}
