package com.shaurya.shopfront.owner.admin

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.core.graphics.createBitmap
import com.shaurya.shopfront.camera.WebpEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Review Focus 5: a 4000×12000 screenshot decodes (sample size 3) to 1334×4000; it must still make a 1200×600 WebP ≤ 2 MB. */
class RenderPosterTest {
    private fun tallScreenshot(): Bitmap = createBitmap(1334, 4000).apply {
        // Noisy colour so the encoder has real work, not a flat fill that compresses to nothing.
        val row = IntArray(width)
        for (y in 0 until height) {
            for (x in row.indices) row[x] = Color.rgb((x * 7 + y) and 255, (y * 3) and 255, (x xor y) and 255)
            setPixels(row, 0, width, 0, y, width, 1)
        }
    }

    private fun render(src: Bitmap, crop: CropState): Bitmap {
        val img = renderPoster(src, crop)
        assertNotNull("render gave up", img)
        assertTrue("${img!!.bytes.size} bytes", img.bytes.size <= WebpEncoder.MAX_BYTES)
        assertEquals(WebpEncoder.sha256Hex(img.bytes), img.sha256)
        val out = BitmapFactory.decodeByteArray(img.bytes, 0, img.bytes.size)
        assertEquals(PosterCrop.OUT_W, out.width)
        assertEquals(PosterCrop.OUT_H, out.height)
        return out
    }

    @Test fun fillMakesA1200By600Poster() {
        val src = tallScreenshot()
        render(src, CropState()).recycle()
        src.recycle()
    }

    @Test fun fitLeavesWhiteBandsAtTheSides() {
        val src = tallScreenshot()
        val out = render(src, CropState(PosterCrop.fitScale(src.width, src.height)))
        for ((x, y) in listOf(0 to 0, out.width - 1 to out.height - 1)) {
            val p = out.getPixel(x, y) // lossy WebP: near white, not exactly
            assertTrue("pixel $x,$y = ${Integer.toHexString(p)}", Color.red(p) > 245 && Color.green(p) > 245 && Color.blue(p) > 245)
        }
        out.recycle(); src.recycle()
    }
}
