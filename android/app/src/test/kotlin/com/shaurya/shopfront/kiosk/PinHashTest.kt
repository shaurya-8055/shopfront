package com.shaurya.shopfront.kiosk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinHashTest {
    private val fixture = "pbkdf2-sha256\$100000\$c2hvcGZyb250LXRlc3QtMQ\$ZY/ufcTChXZ1RqlZ5l7xEukhWboguSihTusqBHchGUc"

    @Test fun correctPin() = assertTrue(PinHash.verify("123456", fixture))
    @Test fun wrongPin() = assertFalse(PinHash.verify("123457", fixture))
    @Test fun paddedInputAccepted() =
        assertTrue(PinHash.verify("123456", "pbkdf2-sha256\$100000\$c2hvcGZyb250LXRlc3QtMQ==\$ZY/ufcTChXZ1RqlZ5l7xEukhWboguSihTusqBHchGUc="))

    @Test fun iterationsOverCapIsFalse() = assertFalse(
        PinHash.verify("123456", "pbkdf2-sha256\$2000000\$c2hvcGZyb250LXRlc3QtMQ\$ZY/ufcTChXZ1RqlZ5l7xEukhWboguSihTusqBHchGUc"),
    )

    @Test fun malformedIsFalse() {
        listOf(
            "", "garbage", "a\$b\$c\$d", "pbkdf2-sha256\$x\$c2hv\$ZZ", "pbkdf2-sha256\$100000\$!!!\$!!!",
            "pbkdf2-sha256\$99999999999\$c2hvcGZyb250LXRlc3QtMQ\$ZY/ufcTChXZ1RqlZ5l7xEukhWboguSihTusqBHchGUc",
            "pbkdf2-sha256\$0\$c2hvcGZyb250LXRlc3QtMQ\$ZY/ufcTChXZ1RqlZ5l7xEukhWboguSihTusqBHchGUc",
        ).forEach { assertFalse(it, PinHash.verify("123456", it)) }
    }
}
