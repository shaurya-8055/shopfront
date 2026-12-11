package com.shaurya.shopfront.camera

import android.graphics.Bitmap
import java.nio.ByteBuffer

/**
 * Touch-up logic on a plain alpha mask (one byte per pixel, row-major). Erase zeroes pixels, restore puts back the
 * ORIGINAL value only. Strokes are the undo unit; at most [MAX_UNDO] are kept.
 */
class MaskEditor(val width: Int, val height: Int, original: ByteArray) {
    private val orig = original.copyOf()
    private val cur = original.copyOf()

    /** One whole-mask snapshot per stroke (w*h bytes each, at most [MAX_UNDO]). */
    private val undoStack = ArrayDeque<ByteArray>()
    private var open: ByteArray? = null
    private var dirty = false

    fun bytes(): ByteArray = cur.copyOf()

    /** Current alpha at flat index [i], without copying the mask. */
    fun alphaAt(i: Int): Int = cur[i].toInt() and 0xFF

    fun beginStroke() {
        if (open == null) { open = cur.copyOf(); dirty = false }
    }

    fun endStroke() {
        val snap = open ?: return
        open = null
        if (!dirty) return
        undoStack.addLast(snap)
        while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
    }

    fun erase(x: Int, y: Int, radius: Int) = dab(x, y, radius, erase = true)
    fun restore(x: Int, y: Int, radius: Int) = dab(x, y, radius, erase = false)

    private fun dab(cx: Int, cy: Int, r: Int, erase: Boolean) {
        val own = open == null
        if (own) beginStroke()
        val r2 = r.toLong() * r
        for (y in (cy - r).coerceAtLeast(0)..(cy + r).coerceAtMost(height - 1)) {
            for (x in (cx - r).coerceAtLeast(0)..(cx + r).coerceAtMost(width - 1)) {
                val dx = (x - cx).toLong(); val dy = (y - cy).toLong()
                if (dx * dx + dy * dy > r2) continue
                val i = y * width + x
                val v = if (erase) 0.toByte() else orig[i]
                if (cur[i] != v) { cur[i] = v; dirty = true }
            }
        }
        if (own) endStroke()
    }

    fun undo(): Boolean {
        endStroke()
        val snap = undoStack.removeLastOrNull() ?: return false
        snap.copyInto(cur)
        return true
    }

    fun canUndo() = undoStack.isNotEmpty()

    /** Thin Bitmap adapter. */
    fun mask(): Bitmap = MaskBitmaps.toBitmap(cur, width, height)

    companion object {
        const val MAX_UNDO = 20

        /** Bounding box of pixels with alpha above [threshold], or null when nothing is opaque. */
        fun bounds(mask: ByteArray, w: Int, h: Int, threshold: Int = 127): IRect? {
            var minX = w; var minY = h; var maxX = -1; var maxY = -1
            for (y in 0 until h) for (x in 0 until w) {
                if ((mask[y * w + x].toInt() and 0xFF) > threshold) {
                    if (x < minX) minX = x; if (x > maxX) maxX = x
                    if (y < minY) minY = y; if (y > maxY) maxY = y
                }
            }
            return if (maxX < 0) null else IRect(minX, minY, maxX + 1, maxY + 1)
        }
    }
}

object MaskBitmaps {
    fun toBitmap(bytes: ByteArray, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val rb = bmp.rowBytes
        val src = if (rb == w) bytes else ByteArray(rb * h).also { for (y in 0 until h) System.arraycopy(bytes, y * w, it, y * rb, w) }
        bmp.copyPixelsFromBuffer(ByteBuffer.wrap(src))
        return bmp
    }

    fun toBytes(mask: Bitmap): ByteArray {
        val w = mask.width; val h = mask.height
        val rb = mask.rowBytes
        val buf = ByteBuffer.allocate(rb * h)
        mask.copyPixelsToBuffer(buf)
        val raw = buf.array()
        if (rb == w) return raw
        return ByteArray(w * h).also { for (y in 0 until h) System.arraycopy(raw, y * rb, it, y * w, w) }
    }

    fun resize(bytes: ByteArray, w: Int, h: Int, nw: Int, nh: Int): ByteArray {
        val src = toBitmap(bytes, w, h)
        val scaled = Bitmap.createScaledBitmap(src, nw, nh, true)
        return toBytes(scaled).also { src.recycle(); if (scaled !== src) scaled.recycle() }
    }

    /**
     * Bring a mask edited at low resolution back to full size. Pixels whose low-res value did not change keep their
     * full-res value (edges outside the edit stay sharp); only edited areas take the upscaled low-res result.
     */
    fun mergeEdited(full: ByteArray, w: Int, h: Int, lowOrig: ByteArray, lowEdited: ByteArray, lw: Int, lh: Int): ByteArray {
        val up = resize(lowEdited, lw, lh, w, h)
        for (y in 0 until h) {
            val ly = (y * lh / h) * lw
            for (x in 0 until w) {
                val li = ly + x * lw / w
                if (lowOrig[li] == lowEdited[li]) up[y * w + x] = full[y * w + x]
            }
        }
        return up
    }
}
