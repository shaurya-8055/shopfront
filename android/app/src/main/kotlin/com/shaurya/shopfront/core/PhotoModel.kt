package com.shaurya.shopfront.core

import android.content.Context
import com.shaurya.shopfront.BuildConfig
import java.io.File

fun photosDir(context: Context): File = File(context.filesDir, "photos")

/** Coil model for a product photo: the local file when we have it, else the server URL. */
fun photoModel(context: Context, sha: String): Any {
    val local = File(photosDir(context), "$sha.webp")
    return if (local.exists()) local else "${BuildConfig.SERVER_URL.trimEnd('/')}/media/$sha.webp"
}
