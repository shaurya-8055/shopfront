package com.shaurya.shopfront.camera

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface CutoutResult {
    /** [mask] is ALPHA_8, same size as the input. */
    class Ok(val mask: Bitmap, val bounds: Rect) : CutoutResult
    data class Failed(val reason: String) : CutoutResult
}

object Cutout {
    const val MIN_COVERAGE = 0.05f

    private val segmenter by lazy {
        SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build(),
        )
    }

    /** True when the model is on the device; otherwise asks Play services to download it and waits (5 min max). */
    suspend fun ensureModel(context: Context): Boolean = try {
        val client = ModuleInstall.getClient(context)
        if (client.areModulesAvailable(segmenter).await().areModulesAvailable()) {
            true
        } else {
            val done = CompletableDeferred<Boolean>()
            val listener = object : InstallStatusListener {
                override fun onInstallStatusUpdated(update: ModuleInstallStatusUpdate) {
                    when (update.installState) {
                        ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED -> done.complete(true)
                        ModuleInstallStatusUpdate.InstallState.STATE_FAILED,
                        ModuleInstallStatusUpdate.InstallState.STATE_CANCELED -> done.complete(false)
                        else -> Unit
                    }
                    if (done.isCompleted) client.unregisterListener(this)
                }
            }
            val req = ModuleInstallRequest.newBuilder().addApi(segmenter).setListener(listener).build()
            val resp = client.installModules(req).await()
            resp.areModulesAlreadyInstalled() || withTimeoutOrNull(5 * 60_000L) { done.await() } == true
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }.addOnFailureListener { cont.resumeWithException(it) }
    }

    /** Throws if the model is unavailable (e.g. no Play services); a photo with no usable subject is [CutoutResult.Failed]. */
    suspend fun run(bitmap: Bitmap): CutoutResult {
        val result = segmenter.process(InputImage.fromBitmap(bitmap, 0)).await()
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
        return CutoutResult.Ok(MaskBitmaps.toBitmap(bytes, w, h), b.toRect())
    }
}
