package com.shaurya.shopfront.camera

import android.graphics.BitmapFactory
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.shaurya.shopfront.data.db.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** The view model outlives one photo session (it belongs to the owner graph): each session must start empty. */
class CaptureViewModelTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val pipeline = PhotoPipeline(ctx, Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build().miscDao())
    private val vm = CaptureViewModel(pipeline)

    private fun addMugAndWait() {
        val mug = InstrumentationRegistry.getInstrumentation().context.assets.open("mug.jpg").use { BitmapFactory.decodeStream(it) }
        runBlocking { pipeline.awaitModel() } // a fresh emulator may still be downloading the cutout model: no time limit, as in PhotoPipelineTest
        vm.add(mug, null)
        val until = System.currentTimeMillis() + 60_000
        while (vm.shots.any { it == null } && System.currentTimeMillis() < until) Thread.sleep(100)
        assertTrue("shot processed: ${vm.shots.map { if (it == null) "processing" else if (it.error) "error" else "ok" }}", vm.shots.singleOrNull()?.shot != null)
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
