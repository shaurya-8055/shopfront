package com.shaurya.shopfront.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScrollBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Before fun seed() = seedCatalogue()

    /** Fling the 1,000-item grid down and back up. */
    @Test fun flingGrid(): Unit = scroll { flingGrid() }

    /** Type a query matching every product, then fling the result list. */
    @Test fun flingSearchResults(): Unit = scroll {
        device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5_000).text = "sample"
        device.waitForIdle()
        flingGrid()
    }

    private fun MacrobenchmarkScope.flingGrid() {
        val grid = device.wait(Until.findObject(By.res("grid")), 5_000)
        grid.setGestureMargin(device.displayWidth / 10) // keep clear of the system gesture edges
        repeat(3) { grid.fling(Direction.DOWN); device.waitForIdle() }
        repeat(3) { grid.fling(Direction.UP); device.waitForIdle() }
    }

    private fun scroll(body: MacrobenchmarkScope.() -> Unit) = rule.measureRepeated(
        packageName = TARGET,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
        startupMode = StartupMode.WARM,
        iterations = 10,
        setupBlock = {
            pressHome()
            startActivityAndWait()
            device.wait(Until.hasObject(By.res("grid")), 10_000)
        },
        measureBlock = body,
    )
}
