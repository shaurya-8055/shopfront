package com.shaurya.shopfront.kiosk

import com.shaurya.shopfront.core.IST
import java.time.LocalTime
import java.time.ZonedDateTime

/** Opening hours in IST: open from [open] (inclusive) to [close] (exclusive). */
data class ShopHours(val open: LocalTime = LocalTime.of(9, 0), val close: LocalTime = LocalTime.of(21, 0)) {
    fun isOpen(now: ZonedDateTime): Boolean {
        val t = now.withZoneSameInstant(IST).toLocalTime()
        return if (open < close) t >= open && t < close else t >= open || t < close
    }

    /** The next opening strictly after [now]. */
    fun nextOpen(now: ZonedDateTime): ZonedDateTime {
        val t = now.withZoneSameInstant(IST)
        val today = t.toLocalDate().atTime(open).atZone(IST)
        return if (t.isBefore(today)) today else today.plusDays(1)
    }
}
