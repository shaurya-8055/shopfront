package com.shaurya.shopfront.kiosk

/** True on the 5th tap within 3 s inside the top-left [cornerPx] square. A tap outside resets. */
class HiddenExit(private val cornerPx: Float, private val taps: Int = 5, private val windowMs: Long = 3000) {
    private val times = ArrayDeque<Long>()

    fun onTap(x: Float, y: Float, now: Long): Boolean {
        if (x < 0 || y < 0 || x > cornerPx || y > cornerPx) {
            times.clear()
            return false
        }
        times.addLast(now)
        while (now - times.first() > windowMs) times.removeFirst()
        if (times.size < taps) return false
        times.clear()
        return true
    }
}
