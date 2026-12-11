package com.shaurya.shopfront.core

import java.security.SecureRandom

/** UUIDv7 (RFC 9562): 48-bit unix-ms timestamp, version 7, variant 10, 74 random bits. Lowercase. */
object Uuid7 {
    private val random = SecureRandom()

    // ponytail: ids made in the same millisecond are unique but not ordered; add a counter if that ever matters.
    fun next(nowMillis: Long = System.currentTimeMillis()): String {
        val rand = ByteArray(10).also(random::nextBytes)
        val msb = ((nowMillis and 0xFFFF_FFFF_FFFFL) shl 16) or
            0x7000L or (((rand[0].toLong() shl 8) or (rand[1].toLong() and 0xFF)) and 0x0FFFL)
        var lsb = 0L
        for (i in 2 until 10) lsb = (lsb shl 8) or (rand[i].toLong() and 0xFF)
        lsb = (lsb and 0x3FFF_FFFF_FFFF_FFFFL) or (0x8000_0000_0000_0000UL.toLong())
        return "%08x-%04x-%04x-%04x-%012x".format(
            msb ushr 32, (msb ushr 16) and 0xFFFF, msb and 0xFFFF,
            lsb ushr 48, lsb and 0xFFFF_FFFF_FFFFL,
        )
    }
}
