package com.shaurya.shopfront.benchmark

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

/** The benchmark build installs as <appId>.benchmark, beside the live app. */
const val TARGET = "com.shaurya.shopfront.benchmark"

/**
 * One launch with `seed=1000` makes the app fill Room with 1,000 products and enter display mode (src/benchmark
 * BenchmarkSeed; idempotent), then force-stops it so the measured launches are plain cold starts of a seeded app.
 */
fun seedCatalogue() {
    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    val ctx = InstrumentationRegistry.getInstrumentation().context
    val intent = ctx.packageManager.getLaunchIntentForPackage(TARGET)!!
        .putExtra("seed", 1000)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
    ctx.startActivity(intent)
    check(device.wait(Until.hasObject(By.res("grid")), 60_000)) { "seeded grid never appeared" }
    device.executeShellCommand("am force-stop $TARGET")
}
