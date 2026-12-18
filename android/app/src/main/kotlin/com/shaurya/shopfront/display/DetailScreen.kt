package com.shaurya.shopfront.display

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import com.shaurya.shopfront.ui.kit.DarkStatusBarIcons
import com.shaurya.shopfront.ui.kit.Tag
import com.shaurya.shopfront.ui.theme.Brand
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
fun DetailScreen(
    item: ProductWithPhotos,
    hindi: Boolean,
    onBack: () -> Unit,
    qty: Int = 0,
    onAdd: () -> Unit = {},
    onSetQty: (Int) -> Unit = {},
    /** Shown when the product has no photo, as on its grid tile. */
    @DrawableRes icon: Int = R.drawable.fluent_memo,
) {
    val p = item.product
    val pager = rememberPagerState(pageCount = { item.photos.size })
    DarkStatusBarIcons()
    Surface(Modifier.fillMaxSize().testTag("detail"), color = Color.White) {
        Row(Modifier.safeDrawingPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1.3f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brand.Ice)) {
                    if (item.photos.isEmpty()) {
                        Image(painterResource(icon), null, Modifier.fillMaxSize(0.5f).align(Alignment.Center))
                    } else {
                        HorizontalPager(pager, Modifier.fillMaxSize()) { page -> ZoomableImage(item.photos[page], p.title(hindi)) }
                    }
                }
                if (item.photos.size > 1) {
                    Text(stringResource(R.string.display_photo_count, pager.currentPage + 1, item.photos.size), color = Brand.Muted)
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onBack, Modifier.heightIn(min = 56.dp), border = BorderStroke(1.5.dp, Brand.Blue)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.display_back))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(p.title(hindi), color = Brand.Ink, fontWeight = FontWeight.W800, style = MaterialTheme.typography.headlineMedium)
                    Text(Money.format(p.pricePaise, p.unitOf(), hindi), color = Brand.Blue, fontWeight = FontWeight.W800, style = MaterialTheme.typography.headlineMedium)
                    if (Money.showMrp(p.pricePaise, p.mrpPaise)) {
                        Text(
                            stringResource(R.string.display_mrp, Money.format(p.mrpPaise!!, p.unitOf(), hindi)),
                            color = Brand.Muted,
                            textDecoration = TextDecoration.LineThrough,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    val off = Money.offPercent(p.pricePaise, p.mrpPaise)
                    if (off > 0) Tag(stringResource(R.string.display_off, off))
                    p.packSize?.let { Text(it, color = Brand.Muted, style = MaterialTheme.typography.titleMedium) }
                }
                if (qty == 0) {
                    Button(onAdd, Modifier.fillMaxWidth().height(64.dp), shape = ChipShape) {
                        Icon(Icons.Default.ShoppingCart, null)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.display_add_to_list), fontWeight = FontWeight.W800, fontSize = 20.sp)
                    }
                } else {
                    Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) { Stepper(qty, large = true, onQty = onSetQty) }
                }
                Text(
                    stringResource(R.string.display_ask_counter),
                    Modifier.fillMaxWidth().background(Brand.Ice, MaterialTheme.shapes.medium).padding(16.dp),
                    color = Brand.Ink,
                    style = MaterialTheme.typography.titleMedium,
                )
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
