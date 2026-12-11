package com.shaurya.shopfront

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.ExistingWorkPolicy
import com.shaurya.shopfront.sync.OutboxWorker
import coil3.ImageLoader
import com.shaurya.shopfront.core.Mode
import com.shaurya.shopfront.core.ModeStore
import com.shaurya.shopfront.display.PrefetchWorker
import com.shaurya.shopfront.sync.PullSync
import kotlinx.coroutines.flow.first
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import okio.Path.Companion.toOkioPath
import com.shaurya.shopfront.core.PhotoModelMapper
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class ShopfrontApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var pull: PullSync
    @Inject lateinit var modes: ModeStore

    override fun onCreate() {
        super.onCreate()
        // Owner phones never prefetch photos: only a paired display tablet does.
        pull.onChanged = { if (modes.mode.first() == Mode.DISPLAY) PrefetchWorker.enqueue(this) }
        // Leftover ops (e.g. after a process death) drain even with no new edit. KEEP: don't disturb queued or running work.
        OutboxWorker.enqueue(this, policy = ExistingWorkPolicy.KEEP)
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(PhotoModelMapper()) }
            // 500 MB, in filesDir (not cacheDir) so the OS never clears it: the tablet must show images offline.
            .diskCache {
                DiskCache.Builder()
                    .directory(context.filesDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(500L * 1024 * 1024)
                    .build()
            }
            .build()
}
