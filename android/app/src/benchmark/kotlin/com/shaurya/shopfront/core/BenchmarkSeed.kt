package com.shaurya.shopfront.core

import android.app.Activity
import android.util.Log
import androidx.annotation.Keep
import com.shaurya.shopfront.data.db.AppDatabase
import com.shaurya.shopfront.data.db.SyncStateEntity
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking

@EntryPoint @InstallIn(SingletonComponent::class)
interface BenchmarkSeedDeps { fun db(): AppDatabase; fun modes(): ModeStore }

/**
 * Benchmark build type only. Launching MainActivity with extra `seed=N` fills Room with N fake products,
 * copies the bundled sample webps to filesDir/photos/<sha>.webp (so photoModel serves them, no network),
 * sets Mode.DISPLAY and marks a sync as done so pairing is skipped. Idempotent: a second launch with the same N does nothing.
 */
@Keep // called by reflection from MainActivity; R8 must not drop it
object BenchmarkSeed {
    private val SHAS = listOf("bench-a", "bench-b", "bench-c", "bench-d")

    @Keep @JvmStatic
    fun maybeSeed(activity: Activity) {
        val n = activity.intent?.getIntExtra("seed", 0) ?: 0
        if (n <= 0) return
        if (!activity.packageName.endsWith(".benchmark")) { Log.e("BenchmarkSeed", "refusing to seed ${activity.packageName}"); return }
        val deps = EntryPointAccessors.fromApplication(activity.applicationContext, BenchmarkSeedDeps::class.java)
        runBlocking {
            val db = deps.db()
            val have = db.openHelper.writableDatabase.query("SELECT COUNT(*) FROM product").use { it.moveToFirst(); it.getInt(0) }
            if (have != n) {
                val dir = photosDir(activity).also { it.mkdirs() }
                for (sha in SHAS) activity.assets.open("seed/$sha.webp").use { i -> dir.resolve("$sha.webp").outputStream().use { i.copyTo(it) } }
                val plan = planSeed(n, SHAS)
                db.clearAllTables()
                db.catalogDao().upsertCategories(plan.categories)
                db.catalogDao().upsertProducts(plan.products)
                db.catalogDao().upsertPhotos(plan.photos)
            }
            db.miscDao().setSyncState(SyncStateEntity(0, 1, System.currentTimeMillis())) // refreshed on every seed launch
            deps.modes().set(Mode.DISPLAY)
        }
    }
}
