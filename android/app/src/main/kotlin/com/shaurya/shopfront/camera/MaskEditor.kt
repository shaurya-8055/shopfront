package com.shaurya.shopfront.camera

import android.graphics.Bitmap

/**
 * Touch-up logic on a plain alpha mask (one byte per pixel, row-major). Erase zeroes pixels, restore puts back the
 * ORIGINAL value only. Strokes are the undo unit; at most [MAX_UNDO] are kept.
 */
class MaskEditor(val width: Int, val height: Int, original: ByteArray) {
    private val orig = original.copyOf()
    private val cur = original.copyOf()
    private val undoStack = ArrayDeque<Map<Int, Byte>>()
    private var open: LinkedHashMap<Int, Byte>? = null

    fun bytes(): ByteArray = cur.copyOf()

    fun beginStroke() { if (open == null) open = LinkedHashMap() }

    fun endStroke() {
        val s = open ?: return
        open = null
        if (s.isEmpty()) return
        undoStack.addLast(s)
        while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
    }

    fun erase(x: Int, y: Int, radius: Int) = dab(x, y, radius, erase = true)
    fun restore(x: Int, y: Int, radius: Int) = dab(x, y, radius, erase = false)

    private fun dab(cx: Int, cy: Int, r: Int, erase: Boolean) {
        val own = open == null
        if (own) beginStroke()
        val s = open!!
        val r2 = r.toLong() * r
        for (y in (cy - r).coerceAtLeast(0)..(cy + r).coerceAtMost(height - 1)) {
            for (x in (cx - r).coerceAtLeast(0)..(cx + r).coerceAtMost(width - 1)) {
                val dx = (x - cx).toLong(); val dy = (y - cy).toLong()
                if (dx * dx + dy * dy > r2) continue
                val i = y * width + x
                val v = if (erase) 0.toByte() else orig[i]
                if (cur[i] != v) {
                    if (!s.containsKey(i)) s[i] = cur[i]
                    cur[i] = v
                }
            }
        }
        if (own) endStroke()
    }

    fun undo(): Boolean {
        endStroke()
        val s = undoStack.removeLastOrNull() ?: return false
        for ((i, v) in s) cur[i] = v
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
        val px = IntArray(w * h) { (bytes[it].toInt() and 0xFF) shl 24 }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8).also { it.setPixels(px, 0, w, 0, 0, w, h) }
    }

    fun toBytes(mask: Bitmap): ByteArray {
        val w = mask.width; val h = mask.height
        val px = IntArray(w * h)
        mask.getPixels(px, 0, w, 0, 0, w, h)
        return ByteArray(w * h) { (px[it] ushr 24).toByte() }
    }

    fun resize(bytes: ByteArray, w: Int, h: Int, nw: Int, nh: Int): ByteArray {
        val src = toBitmap(bytes, w, h)
        val scaled = Bitmap.createScaledBitmap(src, nw, nh, true)
        return toBytes(scaled).also { src.recycle(); if (scaled !== src) scaled.recycle() }
    }
}
