package com.shaurya.shopfront.display

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import com.shaurya.shopfront.core.photoModel

/** Tests swap the image loader (e.g. one whose network always fails). Null means the app's singleton. */
val LocalProductImageLoader = compositionLocalOf<ImageLoader?> { null }

/** A product photo by content hash, through the shared Coil loader and its 500 MB disk cache (works offline once cached). */
@Composable
fun ProductImage(
    sha: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    onSuccess: () -> Unit = {},
) {
    if (sha == null) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
        return
    }
    val ctx = LocalContext.current
    AsyncImage(
        model = remember(sha) { photoModel(ctx, sha) },
        contentDescription = contentDescription,
        imageLoader = LocalProductImageLoader.current ?: SingletonImageLoader.get(ctx),
        modifier = modifier,
        contentScale = contentScale,
        onSuccess = { onSuccess() },
    )
}
