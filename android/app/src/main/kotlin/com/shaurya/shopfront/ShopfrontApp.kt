package com.shaurya.shopfront

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.shaurya.shopfront.core.PhotoModelMapper
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class ShopfrontApp : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context).components { add(PhotoModelMapper()) }.build()
}
