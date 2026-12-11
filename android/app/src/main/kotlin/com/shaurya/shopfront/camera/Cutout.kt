package com.shaurya.shopfront.camera

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface CutoutResult {
    /** [mask] is ALPHA_8, same size as the input. */
    class Ok(val foreground: Bitmap, val mask: Bitmap, val bounds: Rect) : CutoutResult
    data class Failed(val reason: String) : CutoutResult
}

object Cutout {
    const val MIN_COVERAGE = 0.05f

    private val segmenter by lazy {
        SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundBitmap().enableForegroundConfidenceMask().build(),
        )
    }

    /** Throws if the model is unavailable (e.g. no Play services); a photo with no usable subject is [CutoutResult.Failed]. */
    suspend fun run(bitmap: Bitmap): CutoutResult {
        val result = suspendCancellableCoroutine { cont ->
            segmenter.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { cont.resume(it) }
                .addOnFailureListener { cont.resumeWithException(it) }
        }
        val conf = result.foregroundConfidenceMask ?: return CutoutResult.Failed("no subject")
        val w = bitmap.width; val h = bitmap.height
        if (conf.capacity() < w * h) return CutoutResult.Failed("mask size mismatch")
        val bytes = ByteArray(w * h)
        var on = 0
        for (i in 0 until w * h) {
            val c = conf.get(i)
            if (c > 0.5f) on++
            bytes[i] = (c.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
        }
        if (on.toFloat() / (w * h) < MIN_COVERAGE) return CutoutResult.Failed("subject too small")
        val b = MaskEditor.bounds(bytes, w, h) ?: return CutoutResult.Failed("no subject")
        val fg = result.foregroundBitmap ?: bitmap
        return CutoutResult.Ok(fg, MaskBitmaps.toBitmap(bytes, w, h), b.toRect())
    }
}
