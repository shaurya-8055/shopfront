package com.shaurya.shopfront.core

import java.time.ZoneId

/** The shop's clock. Shop hours and the nightly update window are both evaluated here, whatever the device zone says. */
val IST: ZoneId = ZoneId.of("Asia/Kolkata")

private val DAY_TIME = java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH)
private val TIME_ONLY = java.time.format.DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.ENGLISH)

/** A server timestamp for the owner, in IST: "10:00" for today, "9 Dec 10:00" otherwise. Unreadable input comes back as-is. */
fun formatWhen(iso: String, now: java.time.Instant = java.time.Instant.now()): String {
    val t = runCatching { java.time.Instant.parse(iso).atZone(IST) }.getOrNull() ?: return iso
    return t.format(if (t.toLocalDate() == now.atZone(IST).toLocalDate()) TIME_ONLY else DAY_TIME)
}
