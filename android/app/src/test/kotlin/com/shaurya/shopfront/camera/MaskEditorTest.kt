package com.shaurya.shopfront.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MaskEditorTest {
    private val w = 20
    private val h = 20

    /** Left half opaque (255), right half 0. */
    private fun original() = ByteArray(w * h) { if (it % w < 10) 255.toByte() else 0 }

    private fun at(b: ByteArray, x: Int, y: Int) = b[y * w + x].toInt() and 0xFF

    @Test fun eraseThenUndoRestoresExactly() {
        val orig = original()
        val e = MaskEditor(w, h, orig)
        e.erase(5, 5, 3)
        assertEquals(0, at(e.bytes(), 5, 5))
        assertEquals(true, e.undo())
        assertArrayEquals(orig, e.bytes())
    }

    @Test fun restoreBringsBackOnlyOriginalPixels() {
        val orig = original()
        val e = MaskEditor(w, h, orig)
        e.erase(5, 5, 4)
        e.restore(8, 5, 6) // covers erased pixels (original 255) and right-half pixels (original 0)
        assertEquals(255, at(e.bytes(), 5, 5))
        assertEquals(0, at(e.bytes(), 13, 5)) // never in the original, stays out
        assertEquals(0, at(e.bytes(), 12, 5))
    }

    @Test fun undoIsCappedAtTwenty() {
        val e = MaskEditor(w, h, original())
        repeat(25) { e.erase(it % 10, it / 10, 0) } // each stroke clears a different opaque pixel
        var undone = 0
        while (e.undo()) undone++
        assertEquals(20, undone)
        assertFalse(e.undo())
    }

    @Test fun undoingTheCapLeavesTheStateAfterTheFifthStroke() {
        val e = MaskEditor(w, h, original())
        var afterFifth = ByteArray(0)
        repeat(25) { e.erase(it % 10, it / 10, 0); if (it == 4) afterFifth = e.bytes() }
        repeat(20) { assertEquals(true, e.undo()) }
        assertArrayEquals(afterFifth, e.bytes())
    }

    @Test fun strokeGroupsManyDabsIntoOneUndo() {
        val orig = original()
        val e = MaskEditor(w, h, orig)
        e.beginStroke(); e.erase(1, 1, 2); e.erase(3, 3, 2); e.endStroke()
        assertEquals(true, e.undo())
        assertArrayEquals(orig, e.bytes())
        assertFalse(e.undo())
    }

    @Test fun boundsCoverOpaquePixels() {
        val b = MaskEditor.bounds(original(), w, h)
        assertEquals(IRect(0, 0, 10, 20), b)
    }
}
