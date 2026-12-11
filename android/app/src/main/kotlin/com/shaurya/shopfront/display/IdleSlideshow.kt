package com.shaurya.shopfront.display

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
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
    Surface(modifier.fillMaxSize().testTag("slideshow")) {
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.display_slideshow_empty), style = MaterialTheme.typography.headlineMedium)
            }
            return@Surface
        }
        Crossfade(items[index.coerceIn(items.indices)], label = "slide") { item ->
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ProductImage(item.coverMedium, item.product.title(hindi), Modifier.weight(1f).fillMaxWidth())
                Text(item.product.title(hindi), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Text(Money.format(item.product.pricePaise, item.product.unitOf(), hindi), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.display_slideshow_touch), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

private const val SLIDE_MS = 6_000L
