package com.shaurya.shopfront.display

import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.model.Money
import com.shaurya.shopfront.data.db.PhotoEntity
import com.shaurya.shopfront.data.db.ProductWithPhotos
import com.shaurya.shopfront.owner.catalog.unitOf

@Composable
fun DetailScreen(item: ProductWithPhotos, hindi: Boolean, onBack: () -> Unit) {
    val p = item.product
    val pager = rememberPagerState(pageCount = { item.photos.size })
    Surface(Modifier.fillMaxSize().testTag("detail")) {
        Row(Modifier.safeDrawingPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1.3f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item.photos.isEmpty()) {
                    ProductImage(null, null, Modifier.weight(1f).fillMaxSize())
                } else {
                    HorizontalPager(pager, Modifier.weight(1f)) { page -> ZoomableImage(item.photos[page], p.title(hindi)) }
                    if (item.photos.size > 1) {
                        Text(stringResource(R.string.display_photo_count, pager.currentPage + 1, item.photos.size))
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onBack, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.display_back)) }
                Text(p.title(hindi), style = MaterialTheme.typography.headlineMedium)
                Text(Money.format(p.pricePaise, p.unitOf(), hindi), style = MaterialTheme.typography.headlineMedium)
                if (Money.showMrp(p.pricePaise, p.mrpPaise)) {
                    Text(
                        stringResource(R.string.display_mrp, Money.format(p.mrpPaise!!, p.unitOf(), hindi)),
                        textDecoration = TextDecoration.LineThrough,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                p.packSize?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                Box(Modifier.weight(1f))
                Text(stringResource(R.string.display_ask_counter), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** Medium photo; once the customer pinches in, the full-size one takes over. */
@Composable
private fun ZoomableImage(photo: PhotoEntity, name: String) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 4f)
        offset = if (scale == 1f) Offset.Zero else offset + pan
    }
    // The medium photo stays underneath: if the full one is not cached and the network is off, zoom never goes blank.
    Box(
        Modifier.fillMaxSize()
            .transformable(state, canPan = { scale > 1f })
            .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
    ) {
        ProductImage(photo.shaMedium, name, Modifier.fillMaxSize())
        if (scale > 1.05f) ProductImage(photo.shaFull, name, Modifier.fillMaxSize())
    }
}
