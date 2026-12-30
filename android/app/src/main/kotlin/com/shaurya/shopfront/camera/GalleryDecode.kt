package com.shaurya.shopfront.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Smallest sample size that brings the longer edge to at most [maxEdge]; 1 when it already fits. */
fun sampleSizeFor(width: Int, height: Int, maxEdge: Int): Int {
    val longest = maxOf(width, height)
    return if (longest <= maxEdge) 1 else (longest + maxEdge - 1) / maxEdge
}

/** Decodes [uri] off the main thread, EXIF-rotated and downsampled so the longer edge is at most [maxEdge]. Throws on failure. */
suspend fun decodeGalleryImage(context: Context, uri: Uri, maxEdge: Int = PhotoPipeline.MAX_SIDE): Bitmap = withContext(Dispatchers.IO) {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSampleSize(sampleSizeFor(info.size.width, info.size.height, maxEdge))
    }.let { b -> // HDR/10-bit sources decode as F16 or 1010102; the cut-out pipeline expects ARGB_8888 like camera shots
        if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false).also { b.recycle() }
    }
}
