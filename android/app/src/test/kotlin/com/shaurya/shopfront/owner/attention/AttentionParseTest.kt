package com.shaurya.shopfront.owner.attention

import com.shaurya.shopfront.core.formatWhen
import com.shaurya.shopfront.data.db.AttentionEntity
import com.shaurya.shopfront.sync.SetPrice
import com.shaurya.shopfront.sync.encode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class AttentionParseTest {
    private fun row(reason: String, details: String) =
        AttentionEntity("op", "SetPrice", "P", "P", reason, details, SetPrice("P", 6000, 5000).encode(), 0, "A")

    @Test fun priceConflictIsReadFromTheExtras() {
        val c = priceConflict(row("price_conflict", """{"current_price_paise":5500,"changed_by":"Papa","changed_at":"2026-12-10T04:30:00.123Z"}"""))
        assertEquals(PriceConflict(5500, "Papa", "2026-12-10T04:30:00.123Z", 6000), c)
    }

    @Test fun otherReasonsAndBrokenExtrasGiveNoConflict() {
        assertNull(priceConflict(row("duplicate_barcode", "{}")))
        assertNull(priceConflict(row("price_conflict", "not json")))
        assertNull(priceConflict(row("price_conflict", """{"changed_by":"Papa"}""")))
    }

    @Test fun serverFieldNamesMapToFormLabelsAndUnknownOnesToNone() {
        assertEquals(com.shaurya.shopfront.R.string.owner_price, fieldLabel("price_paise"))
        assertEquals(com.shaurya.shopfront.R.string.owner_barcode, fieldLabel("barcode"))
        assertNull(fieldLabel("sha_thumb")) // never shown raw: the screen says "a value" instead
    }

    @Test fun validationFieldIsReadWhenPresent() {
        assertEquals("barcode", validationField(row("validation", """{"field":"barcode"}""")))
        assertNull(validationField(row("validation", "bad request")))
    }

    @Test fun timesShowInIstNotInTheDeviceZone() {
        val now = Instant.parse("2026-12-10T08:00:00Z") // 13:30 IST on the 10th
        assertEquals("10:00", formatWhen("2026-12-10T04:30:00Z", now))
        assertEquals("9 Dec 10:00", formatWhen("2026-12-09T04:30:00.5Z", now))
        assertEquals("11 Dec 00:30", formatWhen("2026-12-10T19:00:00Z", now)) // past midnight in IST
        assertEquals("garbage", formatWhen("garbage", now))
    }
}
