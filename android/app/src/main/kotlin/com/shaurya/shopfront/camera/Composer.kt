package com.shaurya.shopfront.camera

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import kotlin.math.min
import kotlin.math.roundToInt

/** Plain rect so geometry runs in JVM unit tests. [right]/[bottom] are exclusive. */
data class IRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    fun toRect() = Rect(left, top, right, bottom)
}

fun Rect.toIRect() = IRect(left, top, right, bottom)

object Composer {
    /** Scale [subject] to fit inside [canvas] minus [padding] on every side, centred, aspect kept. */
    fun fitRect(subject: IRect, canvas: Int, padding: Float = 0.08f): IRect {
        val avail = canvas * (1f - 2 * padding)
        val scale = min(avail / subject.width, avail / subject.height)
        val w = subject.width * scale
        val h = subject.height * scale
        val left = ((canvas - w) / 2f).roundToInt()
        val top = ((canvas - h) / 2f).roundToInt()
        return IRect(left, top, left + w.roundToInt().coerceAtLeast(1), top + h.roundToInt().coerceAtLeast(1))
    }

    /**
     * Pure white [size] square with the masked subject centred on it. [mask] is ALPHA_8 and the same size as [original].
     * The shadow is the mask itself, blurred, low alpha, nudged down; it stays inside the 8% padding so corners remain white.
     */
    fun compose(original: Bitmap, mask: Bitmap, bounds: Rect, shadow: Boolean = true, size: Int = 1600): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val dst = fitRect(bounds.toIRect(), size).toRect()
        if (shadow) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(90, 0, 0, 0)
                maskFilter = BlurMaskFilter(size * 0.018f, BlurMaskFilter.Blur.NORMAL)
            }
            val shifted = Rect(dst).apply { offset(0, (size * 0.01f).roundToInt()) }
            canvas.drawBitmap(mask, bounds, shifted, p)
        }
        val layer = Bitmap.createBitmap(dst.width(), dst.height(), Bitmap.Config.ARGB_8888)
        val lc = Canvas(layer)
        val local = Rect(0, 0, layer.width, layer.height)
        val filter = Paint(Paint.FILTER_BITMAP_FLAG)
        lc.drawBitmap(original, bounds, local, filter)
        lc.drawBitmap(mask, bounds, local, Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        canvas.drawBitmap(layer, dst.left.toFloat(), dst.top.toFloat(), null)
        layer.recycle()
        return out
    }
}
