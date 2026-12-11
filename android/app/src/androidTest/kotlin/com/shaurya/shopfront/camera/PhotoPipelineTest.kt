package com.shaurya.shopfront.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.shaurya.shopfront.core.model.ProcessedShot
import com.shaurya.shopfront.data.db.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class PhotoPipelineTest {
    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var pipeline: PhotoPipeline

    @Before fun setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().targetContext
        File(ctx.filesDir, "photos").deleteRecursively()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        pipeline = PhotoPipeline(ctx, db.miscDao())
    }

    @After fun tearDown() { db.close() }

    private fun mug(): Bitmap =
        InstrumentationRegistry.getInstrumentation().context.assets.open("mug.jpg").use { BitmapFactory.decodeStream(it) }

    private fun assertWhite(c: Int) {
        assertTrue("corner not white: #%08x".format(c), Color.red(c) >= 254 && Color.green(c) >= 254 && Color.blue(c) >= 254)
    }

    /** Files exist, are WebP, are 320/800/1600 squares with white corners, named by SHA-256, each <= 2 MiB. */
    private fun assertValid(shot: ProcessedShot) {
        assertEquals(setOf(320, 800, 1600), shot.files.keys)
        for ((size, f) in shot.files) {
            assertTrue(f.exists())
            val bytes = f.readBytes()
            assertTrue("<= 2 MiB", bytes.size <= 2 * 1024 * 1024)
            assertEquals("RIFF", String(bytes, 0, 4)); assertEquals("WEBP", String(bytes, 8, 4))
            assertEquals(WebpEncoder.sha256Hex(bytes), f.nameWithoutExtension)
            assertEquals(shot.shas[size], f.nameWithoutExtension)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertEquals(size, bmp.width); assertEquals(size, bmp.height)
            for ((x, y) in listOf(0 to 0, size - 1 to 0, 0 to size - 1, size - 1 to size - 1)) assertWhite(bmp.getPixel(x, y))
        }
    }

    /** A metric is logged only when the cutout model actually ran (CI emulators often lack it). */
    private suspend fun metrics(s: PhotoPipeline.Session, expectIfRan: Int) =
        db.miscDao().cutoutMetrics().also { assertEquals(if (s.modelUnavailable) 0 else expectIfRan, it.size) }

    @Test fun mugProducesThreeValidWebpFiles(): Unit = runBlocking {
        val s = pipeline.start(mug())
        val shot = pipeline.render(s)
        assertValid(shot) // holds on the cutout path and on the centre-crop fallback
        val rows = metrics(s, 1)
        if (!s.modelUnavailable) { assertEquals(shot.failed, rows[0].failed); assertFalse(rows[0].touchedUp) }
    }

    @Test fun mugIsCutOutWhenModelAvailable(): Unit = runBlocking {
        val r = runCatching { Cutout.run(mug()) }
        assumeTrue("ML Kit subject segmentation model unavailable: ${r.exceptionOrNull()}", r.isSuccess)
        val shot = pipeline.process(mug())
        assertFalse("cutout should find the mug", shot.failed)
        assertValid(shot)
    }

    @Test fun blankGreyFailsAndIsCentreCropped(): Unit = runBlocking {
        val grey = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.rgb(128, 128, 128)) }
        val s = pipeline.start(grey)
        val shot = pipeline.render(s)
        assertTrue(shot.failed)
        assertValid(shot)
        val big = BitmapFactory.decodeFile(shot.files.getValue(1600).path)
        val c = big.getPixel(800, 800)
        assertTrue("centre should be the original grey, was #%08x".format(c), Color.red(c) in 110..146)
        metrics(s, 1).forEach { assertTrue(it.failed) }
    }

    @Test fun touchUpRerendersAndMarksMetric(): Unit = runBlocking {
        val s = pipeline.start(mug())
        val first = pipeline.render(s)
        val edited = s.mask.copyOf().also { java.util.Arrays.fill(it, 0, it.size / 4, 0) }
        val second = pipeline.render(s, edited, touchedUp = true)
        assertValid(second)
        metrics(s, 1).forEach { assertTrue(it.touchedUp) }
        assertEquals(first.failed, second.failed)
    }

    @Test fun shadowIsSoftAndCornersStayWhite() {
        val orig = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.rgb(200, 30, 30)) }
        val mask = MaskBitmaps.toBitmap(ByteArray(400 * 400) { -1 }, 400, 400)
        val out = Composer.compose(orig, mask, Rect(0, 0, 400, 400), shadow = true, size = 1600)
        assertWhite(out.getPixel(0, 0)); assertWhite(out.getPixel(1599, 1599))
        val below = Color.red(out.getPixel(800, 1480)) // just under the subject (bottom edge at 1472)
        assertTrue("shadow below subject, was $below", below in 1..250)
        assertWhite(out.getPixel(800, 1599))
        // The hard (unblurred) shadow would end at about y=1488; a blurred one still darkens y=1505.
        val soft = Color.red(out.getPixel(800, 1505))
        assertTrue("blur should reach past the hard edge, was $soft", soft < 254)
        val on = out.getPixel(800, 800)
        assertEquals(200.0, Color.red(on).toDouble(), 3.0)
        val noShadow = Composer.compose(orig, mask, Rect(0, 0, 400, 400), shadow = false)
        assertWhite(noShadow.getPixel(800, 1480))
    }
}
