package com.shaurya.shopfront.display

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.shaurya.shopfront.ui.kit.BrandHeader
import com.shaurya.shopfront.ui.theme.Brand
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.model.Money
import com.shaurya.shopfront.data.db.ProductWithCover
import com.shaurya.shopfront.owner.catalog.unitOf
import kotlinx.coroutines.delay

/** Full-screen photo loop shown after 90 s idle. Any touch is caught by [DisplayNav], which dismisses it. */
@Composable
fun IdleSlideshow(items: List<ProductWithCover>, hindi: Boolean, modifier: Modifier = Modifier) {
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(items.size) {
        while (items.size > 1) {
            delay(SLIDE_MS)
            index = (index + 1) % items.size
        }
    }
    Surface(modifier.fillMaxSize().testTag("slideshow"), color = Color.White) {
      Column(Modifier.fillMaxSize()) {
        BrandHeader()
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.display_slideshow_empty), style = MaterialTheme.typography.headlineMedium)
            }
        } else Crossfade(items[index.coerceIn(items.indices)], Modifier.weight(1f), label = "slide") { item ->
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brand.Ice)) {
                    ProductImage(item.coverMedium, item.product.title(hindi), Modifier.fillMaxSize())
                }
                Text(item.product.title(hindi), color = Brand.Ink, fontWeight = FontWeight.W800, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Text(Money.format(item.product.pricePaise, item.product.unitOf(), hindi), color = Brand.Blue, fontWeight = FontWeight.W800, style = MaterialTheme.typography.headlineMedium)
                Text(
                    stringResource(R.string.display_slideshow_touch),
                    Modifier.background(Brand.Blue, RoundedCornerShape(50)).padding(horizontal = 24.dp, vertical = 10.dp),
                    color = Color.White,
                    fontWeight = FontWeight.W700,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
      }
    }
}

private const val SLIDE_MS = 6_000L
