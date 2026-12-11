package com.shaurya.shopfront.update

import com.shaurya.shopfront.data.net.AppLatestDto
import com.shaurya.shopfront.core.IST
import com.shaurya.shopfront.kiosk.ShopHours
import java.time.LocalDate
import java.time.ZonedDateTime

enum class Decision { None, Optional, Required }

object UpdateDecision {
    /** [latest] null (nothing published, or never fetched) means nothing to do. */
    fun decide(installed: Long, latest: AppLatestDto?): Decision = when {
        latest == null -> Decision.None
        // First: a malformed feed (old version, huge min) can never downgrade or block the app.
        latest.versionCode <= installed -> Decision.None
        installed < latest.minSupportedVersionCode -> Decision.Required
        else -> Decision.Optional
    }
}

/** When a check may run. Pure, so the schedule is testable with a clock value. */
object UpdateGate {
    const val OWNER_INTERVAL_MS = 6 * 3_600_000L

    fun ownerCheckDue(lastCheckMs: Long, nowMs: Long) = nowMs - lastCheckMs >= OWNER_INTERVAL_MS

    /** A night is named by the evening it starts on, so 02:00 belongs to yesterday's night. */
    fun nightKey(now: ZonedDateTime, hours: ShopHours): LocalDate {
        val t = now.withZoneSameInstant(IST)
        return if (t.toLocalTime() < hours.open) t.toLocalDate().minusDays(1) else t.toLocalDate()
    }

    /** Display tablet: once per night, and never while the shop is open. */
    fun nightlyDue(now: ZonedDateTime, hours: ShopHours, lastActed: LocalDate?) =
        !hours.isOpen(now) && lastActed != nightKey(now, hours)
}
