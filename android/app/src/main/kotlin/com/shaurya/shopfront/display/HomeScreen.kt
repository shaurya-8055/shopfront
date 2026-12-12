package com.shaurya.shopfront.display

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.shaurya.shopfront.BuildConfig
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.formatWhen
import com.shaurya.shopfront.core.model.Money
import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.db.ProductEntity
import com.shaurya.shopfront.data.db.ProductWithCover
import com.shaurya.shopfront.owner.admin.qrBitmap
import com.shaurya.shopfront.owner.catalog.unitOf
import java.time.Instant

fun ProductEntity.title(hindi: Boolean) = if (hindi) nameHi?.takeIf { it.isNotBlank() } ?: nameEn else nameEn
fun CategoryEntity.title(hindi: Boolean) = if (hindi) nameHi?.takeIf { it.isNotBlank() } ?: nameEn else nameEn
private fun ProductEntity.price(hindi: Boolean) = Money.format(pricePaise, unitOf(), hindi)

/** The "Last updated" chip shows only when the last good sync is older than this. */
const val STALE_MS = 30 * 60_000L

@Composable
fun HomeScreen(
    query: String,
    onQuery: (String) -> Unit,
    categories: List<CategoryEntity>,
    selected: String?,
    onSelect: (String?) -> Unit,
    featured: List<ProductWithCover>,
    products: LazyPagingItems<ProductWithCover>,
    lastSuccessAt: Long?,
    nowMs: Long,
    hindi: Boolean,
    disconnected: Boolean,
    onOpen: (String) -> Unit,
    onToggleLanguage: () -> Unit,
    /** Opens the scan screen. Null hides the button. */
    onScan: (() -> Unit)? = null,
) {
    val priceList = categories.firstOrNull { it.id == selected }?.displayStyle == "PRICE_LIST"
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (disconnected) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.display_disconnected), Modifier.padding(8.dp))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQuery,
                    placeholder = { Text(stringResource(R.string.display_search_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                )
                if (lastSuccessAt != null && nowMs - lastSuccessAt > STALE_MS) {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
                        Text(
                            stringResource(R.string.display_updated, formatWhen(Instant.ofEpochMilli(lastSuccessAt).toString(), Instant.ofEpochMilli(nowMs))),
                            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                if (onScan != null) Button(onClick = onScan, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.display_scan)) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // Public catalogue page lives at the server root. Rendered once; not clickable.
                    val qr = remember { qrBitmap(BuildConfig.SERVER_URL).asImageBitmap() }
                    Image(qr, null, Modifier.size(96.dp).testTag("browse-qr"), filterQuality = FilterQuality.None)
                    Text(stringResource(R.string.display_browse_home), style = MaterialTheme.typography.labelSmall)
                }
                LanguageToggle(onToggleLanguage)
            }
            LazyRow(Modifier.testTag("chips"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(selected == null, { onSelect(null) }, { Text(stringResource(R.string.display_all)) }, Modifier.heightIn(min = 56.dp))
                }
                items(categories, key = { it.id }) { c ->
                    FilterChip(selected == c.id, { onSelect(c.id) }, { Text(c.title(hindi)) }, Modifier.heightIn(min = 56.dp))
                }
            }
            val showFeatured = query.isBlank() && selected == null && featured.isNotEmpty()
            LazyVerticalGrid(
                columns = if (priceList) GridCells.Fixed(2) else GridCells.Adaptive(200.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize().testTag("grid"),
            ) {
                if (showFeatured) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.display_featured), style = MaterialTheme.typography.titleMedium)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(featured, key = { it.product.id }) { f ->
                                    ProductTile(f, hindi, { onOpen(f.product.id) }, Modifier.width(180.dp).testTag("featured"))
                                }
                            }
                        }
                    }
                }
                items(count = products.itemCount) { i ->
                    val row = products[i]
                    if (row != null) {
                        if (priceList) PriceRow(row.product, hindi) { onOpen(row.product.id) }
                        else ProductTile(row, hindi, { onOpen(row.product.id) }, Modifier.testTag("tile"))
                    }
                }
                if (products.itemCount == 0 && products.loadState.refresh is LoadState.NotLoading && query.isNotBlank()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(stringResource(R.string.display_no_results), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductTile(item: ProductWithCover, hindi: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier.clickable(onClick = onClick)) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ProductImage(item.coverThumb, null, Modifier.fillMaxWidth().aspectRatio(1f), ContentScale.Crop)
            Text(item.product.title(hindi), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(item.product.price(hindi), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PriceRow(p: ProductEntity, hindi: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("row").clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(p.title(hindi), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        Text(p.price(hindi), fontWeight = FontWeight.Bold)
    }
}
