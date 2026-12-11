package com.shaurya.shopfront.core

import android.content.Context
import coil3.map.Mapper
import coil3.request.Options
import com.shaurya.shopfront.BuildConfig
import java.io.File

fun photosDir(context: Context): File = File(context.filesDir, "photos")

/** What to show for a photo. Pure: no disk access here; [PhotoModelMapper] decides file or URL on Coil's thread. */
data class PhotoModel(val dir: File, val sha: String, val baseUrl: String)

/** Coil model for a product photo (local file if present, else `<server>/media/<sha>.webp`). Safe to call in composition. */
fun photoModel(context: Context, sha: String): Any =
    PhotoModel(photosDir(context), sha, BuildConfig.SERVER_URL.trimEnd('/'))

/** Register with the app's Coil ImageLoader (see ShopfrontApp). Runs off the main thread. */
class PhotoModelMapper : Mapper<PhotoModel, Any> {
    override fun map(data: PhotoModel, options: Options): Any {
        val local = File(data.dir, "${data.sha}.webp")
        return if (local.exists()) local else "${data.baseUrl}/media/${data.sha}.webp"
    }
}
