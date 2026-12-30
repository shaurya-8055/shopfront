package com.shaurya.shopfront.owner.admin

import androidx.compose.ui.geometry.Rect

/**
 * Where the picture sits in the 2:1 poster frame. [scale] is relative to "fill" (1 = the picture just covers the
 * frame); the offsets move the picture's centre from the frame's centre, in output pixels (of [PosterCrop.OUT_W]).
 */
data class CropState(val scale: Float = 1f, val offsetX: Float = 0f, val offsetY: Float = 0f)

/** Pure maths for the poster frame, shared by the on-screen preview and the 1200×600 render. */
object PosterCrop {
    const val OUT_W = 1200
    const val OUT_H = 600
    const val MAX_SCALE = 4f

    /** Output pixels per source pixel at "fill". */
    private fun fill(w: Int, h: Int) = maxOf(OUT_W.toFloat() / w, OUT_H.toFloat() / h)

    /** The scale (relative to fill) at which the whole picture shows: < 1 when the source isn't 2:1, 1 for exactly 2:1. */
    fun fitScale(srcW: Int, srcH: Int): Float {
        val w = srcW.coerceAtLeast(1); val h = srcH.coerceAtLeast(1)
        return minOf(OUT_W.toFloat() / w, OUT_H.toFloat() / h) / fill(w, h)
    }

    /** Scale in [fitScale, 4]; on each axis the picture covers the frame if it is larger than it, else is centred. */
    fun clamp(s: CropState, srcW: Int, srcH: Int): CropState {
        val w = srcW.coerceAtLeast(1); val h = srcH.coerceAtLeast(1)
        val scale = (if (s.scale.isFinite()) s.scale else 1f).coerceIn(fitScale(w, h), MAX_SCALE)
        val k = fill(w, h) * scale
        fun axis(off: Float, shown: Float, frame: Int): Float {
            val room = (shown - frame) / 2
            return if (room <= 0f || !off.isFinite()) 0f else off.coerceIn(-room, room)
        }
        return CropState(scale, axis(s.offsetX, w * k, OUT_W), axis(s.offsetY, h * k, OUT_H))
    }

    /** The source-pixel rectangle that maps onto the 1200×600 output; it may extend past the source (white bands). */
    fun srcRect(s: CropState, srcW: Int, srcH: Int): Rect {
        val w = srcW.coerceAtLeast(1); val h = srcH.coerceAtLeast(1)
        val k = fill(w, h) * s.scale
        val left = OUT_W / 2f + s.offsetX - w * k / 2 // the picture's left edge, in output pixels
        val top = OUT_H / 2f + s.offsetY - h * k / 2
        return Rect(-left / k, -top / k, (OUT_W - left) / k, (OUT_H - top) / k)
    }
}
