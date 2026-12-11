package com.shaurya.shopfront.camera

import android.graphics.BitmapFactory
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.shaurya.shopfront.data.db.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The view model outlives one photo session (it belongs to the owner graph): each session must start empty. */
class CaptureViewModelTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val vm = CaptureViewModel(PhotoPipeline(ctx, Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build().miscDao()))

    private fun addMugAndWait() {
        val mug = InstrumentationRegistry.getInstrumentation().context.assets.open("mug.jpg").use { BitmapFactory.decodeStream(it) }
        vm.add(mug, null)
        val until = System.currentTimeMillis() + 60_000
        while (vm.shots.any { it == null } && System.currentTimeMillis() < until) Thread.sleep(100)
        assertTrue("shot processed", vm.shots.single()?.shot != null)
    }

    @Test fun doneHandsOverTheShotsAndTheNextSessionStartsEmpty() {
        addMugAndWait()
        val taken = vm.take()
        assertEquals(1, taken.size)
        assertTrue(vm.shots.isEmpty())
        assertTrue("handed-over files are kept", taken.single().files.values.all { it.exists() })
        taken.single().files.values.forEach { it.delete() } // tidy: may run inside the real app on a phone
    }

    @Test fun cancelDeletesTheUnsavedShotsAndTheNextSessionStartsEmpty() {
        addMugAndWait()
        val files = vm.shots.single()!!.shot!!.files.values
        vm.discardAll()
        assertTrue(vm.shots.isEmpty())
        val until = System.currentTimeMillis() + 10_000
        while (files.any { it.exists() } && System.currentTimeMillis() < until) Thread.sleep(100)
        assertFalse("unsaved files deleted", files.any { it.exists() })
    }
}
