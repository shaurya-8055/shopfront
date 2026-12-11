package com.shaurya.shopfront.camera

import android.content.Context
import android.graphics.Bitmap
import com.shaurya.shopfront.core.model.ProcessedShot
import com.shaurya.shopfront.core.photosDir
import com.shaurya.shopfront.data.db.CutoutMetricEntity
import com.shaurya.shopfront.data.db.MiscDao
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

@Singleton
class PhotoPipeline @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: MiscDao,
) {
    /** One captured photo: kept so touch-up can re-render with an edited [mask] (same size as [original]). */
    class Session internal constructor(
        val original: Bitmap,
        val mask: ByteArray,
        val failed: Boolean,
        internal val startedAt: Long,
    ) {
        internal var metricId = 0L
    }

    suspend fun process(captured: Bitmap): ProcessedShot = render(start(captured))

    suspend fun start(captured: Bitmap): Session = withContext(Dispatchers.Default) {
        val t0 = System.currentTimeMillis()
        val src = downscale(captured)
        val w = src.width; val h = src.height
        val result = try {
            Cutout.run(src)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CutoutResult.Failed("segmentation unavailable: ${e.message}")
        }
        when (result) {
            is CutoutResult.Ok -> Session(src, MaskBitmaps.toBytes(result.mask), false, t0)
            is CutoutResult.Failed -> Session(src, centreSquareMask(w, h), true, t0)
        }
    }

    /** Compose, encode and save. [mask] defaults to the cutout; pass an edited one (and [touchedUp]) after touch-up. */
    suspend fun render(s: Session, mask: ByteArray = s.mask, touchedUp: Boolean = false): ProcessedShot {
        val w = s.original.width; val h = s.original.height
        val encoded = withContext(Dispatchers.Default) {
            // An edit that erased everything falls back to the centre square rather than crashing.
            val b = MaskEditor.bounds(mask, w, h)
            val (m, bounds) = if (b != null) mask to b else centreSquareMask(w, h).let { it to MaskEditor.bounds(it, w, h)!! }
            val maskBmp = MaskBitmaps.toBitmap(m, w, h)
            val square = Composer.compose(s.original, maskBmp, bounds.toRect(), shadow = !s.failed, size = 1600)
            maskBmp.recycle()
            try { WebpEncoder.encodeAll(square) } finally { square.recycle() }
        }
        val files = withContext(Dispatchers.IO) {
            val dir = photosDir(context).also { it.mkdirs() }
            encoded.associate { e ->
                val f = File(dir, "${e.sha256}.webp")
                if (!f.exists()) {
                    val tmp = File(dir, "${e.sha256}.webp.tmp")
                    tmp.writeBytes(e.bytes)
                    check(tmp.renameTo(f)) { "rename failed for ${f.name}" }
                }
                e.size to f
            }
        }
        val millis = System.currentTimeMillis() - s.startedAt
        if (s.metricId == 0L) {
            s.metricId = dao.insertCutout(CutoutMetricEntity(millis = millis, touchedUp = touchedUp, failed = s.failed, at = System.currentTimeMillis()))
        } else if (touchedUp) {
            dao.markCutoutTouchedUp(s.metricId)
        }
        return ProcessedShot(files, encoded.associate { it.size to it.sha256 }, 1600, 1600, s.failed, millis)
    }

    /** Delete the files of a shot that was replaced or retaken. Not for shots already attached to a product. */
    suspend fun discard(shot: ProcessedShot) = withContext(Dispatchers.IO) { shot.files.values.forEach { it.delete() } }

    private fun downscale(b: Bitmap): Bitmap {
        val m = max(b.width, b.height)
        if (m <= MAX_SIDE) return b
        val k = MAX_SIDE.toFloat() / m
        return Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
    }

    private fun centreSquareMask(w: Int, h: Int): ByteArray {
        val side = minOf(w, h)
        val x0 = (w - side) / 2; val y0 = (h - side) / 2
        return ByteArray(w * h).also { m ->
            for (y in y0 until y0 + side) for (x in x0 until x0 + side) m[y * w + x] = -1
        }
    }

    private companion object { const val MAX_SIDE = 2048 }
}
