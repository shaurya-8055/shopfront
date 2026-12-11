package com.shaurya.shopfront.baselineprofile

import android.content.Intent
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TARGET = "com.shaurya.shopfront.benchmark"

/** startup -> scroll -> open detail -> back, on the seeded 1,000-product catalogue. */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Before fun seed() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(inst)
        inst.context.startActivity(
            inst.context.packageManager.getLaunchIntentForPackage(TARGET)!!
                .putExtra("seed", 1000).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        check(device.wait(Until.hasObject(By.res("grid")), 60_000)) { "seeded grid never appeared" }
        device.executeShellCommand("am force-stop $TARGET")
    }

    @Test fun generate() = rule.collect(packageName = TARGET, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        val grid = device.wait(Until.findObject(By.res("grid")), 10_000)
        grid.setGestureMargin(device.displayWidth / 10)
        grid.fling(Direction.DOWN); device.waitForIdle()
        grid.fling(Direction.UP); device.waitForIdle()
        device.wait(Until.findObject(By.res("tile")), 5_000).click()
        check(device.wait(Until.hasObject(By.res("detail")), 5_000)) { "detail never opened" }
        device.pressBack()
        device.wait(Until.hasObject(By.res("grid")), 5_000)
    }
}
