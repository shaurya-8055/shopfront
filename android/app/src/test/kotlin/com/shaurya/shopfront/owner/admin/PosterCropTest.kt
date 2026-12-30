package com.shaurya.shopfront.owner.admin

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterCropTest {
    private val start = CropState(1f, 0f, 0f)

    private fun assertRect(l: Float, t: Float, r: Float, b: Float, got: Rect) {
        assertEquals(l, got.left, 0.5f); assertEquals(t, got.top, 0.5f)
        assertEquals(r, got.right, 0.5f); assertEquals(b, got.bottom, 0.5f)
    }

    @Test fun aWidePosterAtTheStartIsTheWholeImage() {
        assertEquals(1f, PosterCrop.fitScale(2400, 1200), 1e-6f)
        assertRect(0f, 0f, 2400f, 1200f, PosterCrop.srcRect(start, 2400, 1200))
    }

    @Test fun aSquareStartsFilledAndCentred() {
        assertRect(0f, 250f, 1000f, 750f, PosterCrop.srcRect(start, 1000, 1000))
    }

    @Test fun aSquareAtFitShowsWhiteBandsAtTheSides() {
        val fit = PosterCrop.fitScale(1000, 1000)
        assertEquals(0.5f, fit, 1e-6f)
        assertRect(-500f, 0f, 1500f, 1000f, PosterCrop.srcRect(CropState(fit, 0f, 0f), 1000, 1000))
    }

    @Test fun aVeryWideImageAtFitHasBandsTopAndBottom() {
        val fit = PosterCrop.fitScale(4000, 1000) // fill crops the sides; fit shows it all
        assertEquals(0.5f, fit, 1e-6f)
        assertRect(0f, -500f, 4000f, 1500f, PosterCrop.srcRect(CropState(fit, 0f, 0f), 4000, 1000))
    }

    @Test fun clampKeepsTheScaleBetweenFitAndFourTimes() {
        assertEquals(0.5f, PosterCrop.clamp(CropState(0.1f, 0f, 0f), 1000, 1000).scale, 1e-6f)
        assertEquals(4f, PosterCrop.clamp(CropState(9f, 0f, 0f), 1000, 1000).scale, 1e-6f)
    }

    @Test fun clampStopsPanningPastTheEdges() {
        // Square at fill: 1200×1200 in a 1200×600 frame, so it can move 300 up or down and not sideways.
        val c = PosterCrop.clamp(CropState(1f, 500f, -900f), 1000, 1000)
        assertEquals(0f, c.offsetX, 1e-6f)
        assertEquals(-300f, c.offsetY, 1e-6f)
        assertRect(0f, 500f, 1000f, 1000f, PosterCrop.srcRect(c, 1000, 1000)) // bottom edge on the frame
    }

    @Test fun clampCentresAnAxisSmallerThanTheFrame() {
        val c = PosterCrop.clamp(CropState(0.5f, 80f, 40f), 1000, 1000)
        assertEquals(0f, c.offsetX, 1e-6f)
        assertEquals(0f, c.offsetY, 1e-6f)
    }

    @Test fun aHugeTallScreenshotGivesAValidRect() {
        for (s in listOf(start, CropState(0f, 1e9f, -1e9f), CropState(Float.NaN, Float.NaN, 3f))) {
            val c = PosterCrop.clamp(s, 4000, 12000)
            val r = PosterCrop.srcRect(c, 4000, 12000)
            for (v in listOf(c.scale, c.offsetX, c.offsetY, r.left, r.top, r.right, r.bottom)) assertTrue("$s -> $c $r", v.isFinite())
            assertEquals(2f, r.width / r.height, 1e-3f)
        }
        val fit = PosterCrop.srcRect(CropState(PosterCrop.fitScale(4000, 12000), 0f, 0f), 4000, 12000)
        assertRect(-10000f, 0f, 14000f, 12000f, fit)
    }
}
