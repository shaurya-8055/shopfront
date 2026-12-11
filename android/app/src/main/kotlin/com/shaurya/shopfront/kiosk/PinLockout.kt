package com.shaurya.shopfront.kiosk

/** After 5 wrong PINs: locked 30 s, doubling per further failure, capped at 10 min. Pure; the caller supplies the clock. */
class PinLockout {
    private var failures = 0
    private var lockedUntil = 0L

    fun remainingMs(now: Long): Long = (lockedUntil - now).coerceAtLeast(0)

    fun recordFailure(now: Long) {
        failures++
        if (failures >= FREE_TRIES) {
            val shift = (failures - FREE_TRIES).coerceAtMost(10)
            lockedUntil = now + (BASE_MS shl shift).coerceAtMost(MAX_MS)
        }
    }

    fun recordSuccess() {
        failures = 0
        lockedUntil = 0
    }

    private companion object {
        const val FREE_TRIES = 5
        const val BASE_MS = 30_000L
        const val MAX_MS = 600_000L
    }
}
