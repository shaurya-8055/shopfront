package com.shaurya.shopfront.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerGeometryTest {
    @Test fun wideSubjectFitsWidthAndIsCentred() {
        // position of the subject on the source image must not matter
        for ((l, t) in listOf(0 to 0, 700 to 90, 1234 to 2000)) {
            val r = Composer.fitRect(IRect(l, t, l + 400, t + 200), 1600)
            assertEquals(1344, r.width)
            assertEquals(672, r.height)
            assertEquals(128, r.left)
            assertEquals(464, r.top)
        }
    }

    @Test fun tallSubjectFitsHeight() {
        val r = Composer.fitRect(IRect(10, 20, 110, 1020), 1600)
        assertEquals(1344, r.height)
        assertEquals(134, r.width)
        assertEquals(733, r.left)
        assertEquals(128, r.top)
    }

    @Test fun paddingIsConfigurable() {
        val r = Composer.fitRect(IRect(0, 0, 100, 100), 1000, padding = 0.1f)
        assertEquals(800, r.width)
        assertEquals(100, r.left)
    }
}
