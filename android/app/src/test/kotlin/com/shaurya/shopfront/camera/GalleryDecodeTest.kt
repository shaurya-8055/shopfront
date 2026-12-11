package com.shaurya.shopfront.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryDecodeTest {
    @Test fun landscapeTwelveMpFitsLimit() {
        val s = sampleSizeFor(4000, 3000, 2048)
        assertEquals(2, s)
        assertTrue(4000 / s <= 2048)
    }

    @Test fun portraitUsesLongEdge() {
        val s = sampleSizeFor(3000, 4000, 2048)
        assertEquals(2, s)
        assertTrue(4000 / s <= 2048)
    }

    @Test fun smallImageUnchanged() {
        assertEquals(1, sampleSizeFor(800, 600, 2048))
        assertEquals(1, sampleSizeFor(2048, 2048, 2048))
    }

    @Test fun justOverLimitStillFits() {
        val s = sampleSizeFor(2049, 100, 2048)
        assertTrue(2049 / s <= 2048)
    }

    @Test fun degenerateSizesGiveOne() {
        assertEquals(1, sampleSizeFor(0, 0, 2048))
    }
}
