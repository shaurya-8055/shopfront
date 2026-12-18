package com.shaurya.shopfront.display

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import com.shaurya.shopfront.BuildConfig
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.formatWhen
import com.shaurya.shopfront.core.model.Money
import com.shaurya.shopfront.core.model.SaleUnit
import com.shaurya.shopfront.data.db.CategoryEntity
import com.shaurya.shopfront.data.db.ProductEntity
import com.shaurya.shopfront.data.db.ProductFilter
import com.shaurya.shopfront.data.db.ProductSort
import com.shaurya.shopfront.data.db.ProductWithCover
import com.shaurya.shopfront.owner.admin.qrBitmap
import com.shaurya.shopfront.owner.catalog.unitOf
import com.shaurya.shopfront.ui.kit.BrandMark
import com.shaurya.shopfront.ui.kit.BrandTitle
import com.shaurya.shopfront.ui.kit.CountBadge
import com.shaurya.shopfront.ui.kit.DarkStatusBarIcons
import com.shaurya.shopfront.ui.kit.Tag
import com.shaurya.shopfront.ui.kit.brandGradient
import com.shaurya.shopfront.ui.kit.categoryIcon
import com.shaurya.shopfront.ui.theme.Brand
import java.time.Instant

fun ProductEntity.title(hindi: Boolean) = if (hindi) nameHi?.takeIf { it.isNotBlank() } ?: nameEn else nameEn
fun CategoryEntity.title(hindi: Boolean) = if (hindi) nameHi?.takeIf { it.isNotBlank() } ?: nameEn else nameEn
private fun ProductEntity.price(hindi: Boolean) = Money.format(pricePaise, unitOf(), hindi)

/** The "Last updated" chip shows only when the last good sync is older than this. */
const val STALE_MS = 30 * 60_000L

/** Buttons and chips (12 dp). */
internal val ChipShape = RoundedCornerShape(12.dp)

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
    counts: Map<String, Int>,
    heroCount: Int,
    filter: ProductFilter,
    onFilter: (ProductFilter) -> Unit,
    sort: ProductSort,
    onSort: (ProductSort) -> Unit,
    /** Quantity of a product on the counter list, 0 when it is not on it. */
    qtyOf: (String) -> Int,
    onAdd: (ProductEntity) -> Unit,
    onSetQty: (String, Int) -> Unit,
    listCount: Int,
    listTotalPaise: Long,
    onShowList: () -> Unit,
    /** Opens the scan screen. Null hides the button. */
    onScan: (() -> Unit)? = null,
) {
    val cat = categories.firstOrNull { it.id == selected }
    val priceList = cat?.displayStyle == "PRICE_LIST"
    val iconOf = remember(categories) { categories.associate { it.id to categoryIcon(it.nameEn) } }
    val list = remember(qtyOf, onAdd, onSetQty) { ListActions(qtyOf, onAdd, onSetQty) }
    DarkStatusBarIcons() // the strip above the header is white
    Surface(Modifier.fillMaxSize(), color = Color.White) {
        Box(Modifier.safeDrawingPadding()) {
            Column(Modifier.fillMaxSize()) {
                if (disconnected) {
                    Text(
                        stringResource(R.string.display_disconnected),
                        Modifier.fillMaxWidth().padding(8.dp).background(Brand.Coral.copy(alpha = 0.16f), ChipShape).padding(12.dp),
                        color = Brand.Ink,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Header(query, onQuery, onScan, onToggleLanguage, listCount, onShowList)
                if (lastSuccessAt != null && nowMs - lastSuccessAt > STALE_MS) {
                    // A slim strip under the header, so it never squeezes the header row.
                    Text(
                        stringResource(R.string.display_updated, formatWhen(Instant.ofEpochMilli(lastSuccessAt).toString(), Instant.ofEpochMilli(nowMs))),
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).background(Brand.Ice, ChipShape).padding(horizontal = 12.dp, vertical = 6.dp),
                        color = Brand.Muted,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                Row(Modifier.weight(1f)) {
                    LazyColumn(
                        Modifier.width(200.dp).fillMaxHeight().testTag("chips"),
                        contentPadding = PaddingValues(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        item { RailItem(stringResource(R.string.display_all_items), R.drawable.fluent_backpack, selected == null) { onSelect(null) } }
                        items(categories, key = { it.id }) { c ->
                            RailItem(c.title(hindi), iconOf[c.id] ?: R.drawable.fluent_memo, selected == c.id) { onSelect(c.id) }
                        }
                    }
                    val showFeatured = query.isBlank() && selected == null && filter == ProductFilter.ALL && featured.isNotEmpty()
                    LazyVerticalGrid(
                        columns = if (priceList) GridCells.Fixed(2) else GridCells.Adaptive(180.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        // Room at the bottom so the floating counter bar never covers the last row.
                        contentPadding = PaddingValues(start = 6.dp, top = 14.dp, end = 16.dp, bottom = if (listCount > 0) 104.dp else 16.dp),
                        modifier = Modifier.weight(1f).fillMaxHeight().testTag("grid"),
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            val title = when {
                                query.isNotBlank() -> stringResource(R.string.display_results_for, query)
                                cat != null -> cat.title(hindi)
                                else -> stringResource(R.string.display_all_items)
                            }
                            Hero(title, pluralStringResource(R.plurals.display_items, heroCount, heroCount), cat?.let { iconOf[it.id] })
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            val all = if (cat == null) counts.values.sum() else counts[cat.id] ?: 0
                            Filters(all, filter, onFilter, sort, onSort)
                        }
                        if (showFeatured) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(stringResource(R.string.display_featured), color = Brand.Ink, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        items(featured, key = { it.product.id }) { f ->
                                            val icon = iconOf[f.product.categoryId] ?: R.drawable.fluent_memo
                                            ProductTile(f, icon, hindi, list, { onOpen(f.product.id) }, Modifier.width(200.dp).testTag("featured"))
                                        }
                                    }
                                }
                            }
                        }
                        if (products.loadState.refresh is LoadState.Loading && products.itemCount == 0) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            }
                        }
                        items(count = products.itemCount, key = products.itemKey { it.product.id }) { i ->
                            val row = products[i]
                            if (row != null) {
                                val p = row.product
                                if (priceList) PriceRow(p, hindi, list) { onOpen(p.id) }
                                else ProductTile(row, iconOf[p.categoryId] ?: R.drawable.fluent_memo, hindi, list, { onOpen(p.id) }, Modifier.testTag("tile"))
                            }
                        }
                        if (products.itemCount == 0 && products.loadState.refresh is LoadState.NotLoading) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(stringResource(R.string.display_no_results), style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            }
            if (listCount > 0) CounterBar(listCount, listTotalPaise, hindi, onShowList, Modifier.align(Alignment.BottomCenter))
        }
    }
}

private class ListActions(val qtyOf: (String) -> Int, val onAdd: (ProductEntity) -> Unit, val onSetQty: (String, Int) -> Unit)

@Composable
private fun Header(
    query: String,
    onQuery: (String) -> Unit,
    onScan: (() -> Unit)?,
    onToggleLanguage: () -> Unit,
    listCount: Int,
    onShowList: () -> Unit,
) {
    @Composable fun Search(modifier: Modifier) {
        TextField(
            value = query,
            onValueChange = onQuery,
            placeholder = { Text(stringResource(R.string.display_search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = Brand.Ink) },
            singleLine = true,
            shape = ChipShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = modifier.heightIn(min = 56.dp),
        )
    }

    // Scan and the language toggle.
    @Composable fun Controls() {
        if (onScan != null) {
            Button(
                onClick = onScan,
                modifier = Modifier.heightIn(min = 56.dp),
                shape = ChipShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.18f), contentColor = Color.White),
            ) { Text(stringResource(R.string.display_scan)) }
        }
        LanguageToggle(onToggleLanguage)
    }

    @Composable fun QrPill(showSub: Boolean) {
        Row(
            Modifier.background(Color.White, RoundedCornerShape(14.dp)).padding(start = 6.dp, top = 6.dp, bottom = 6.dp, end = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Public catalogue page lives at the server root. Rendered once; not clickable.
            val qr = remember { qrBitmap(BuildConfig.SERVER_URL).asImageBitmap() }
            Image(qr, null, Modifier.size(96.dp).testTag("browse-qr"), filterQuality = FilterQuality.None)
            Column {
                Text(stringResource(R.string.display_browse_home), color = Brand.Ink, fontWeight = FontWeight.W700, fontSize = 14.sp)
                if (showSub) Text(stringResource(R.string.display_browse_sub), color = Brand.Muted, fontSize = 12.sp)
            }
            Image(painterResource(R.drawable.ic_whatsapp), null, Modifier.size(24.dp))
        }
    }

    @Composable fun ListButton() {
        Box {
            val any = listCount > 0
            IconButton(onShowList, Modifier.size(56.dp), enabled = any) { // an empty list has nothing to show
                Icon(Icons.Default.ShoppingCart, stringResource(R.string.display_show_counter), Modifier.size(30.dp), tint = if (any) Color.White else Color.White.copy(alpha = 0.55f))
            }
            CountBadge(listCount, Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp))
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().brandGradient().padding(horizontal = 16.dp, vertical = 12.dp)) {
        val roomy = maxWidth >= 1400.dp // below this the QR pill drops its sub-line
        if (maxWidth >= 1200.dp) {
            // The cart sits outside the weighted part, so it is measured first and can never be squeezed or clipped.
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    BrandMark(46.dp)
                    BrandTitle(compact = true)
                    Search(Modifier.weight(1f)) // takes what the fixed-width children leave
                    Controls()
                    QrPill(showSub = roomy)
                }
                ListButton()
            }
        } else {
            // Phone-sized screens (CI's emulator): search gets its own row; QR and controls scroll sideways so all stay reachable.
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    BrandMark(40.dp)
                    Box(Modifier.weight(1f)) { BrandTitle(compact = true) }
                    ListButton()
                }
                Search(Modifier.fillMaxWidth())
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QrPill(showSub = roomy) // first, so "Browse from home" is always on screen
                    Controls()
                }
            }
        }
    }
}

@Composable
private fun RailItem(title: String, @DrawableRes icon: Int, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(ChipShape)
            .background(if (on) Brand.Ice else Color.Transparent)
            .drawBehind { if (on) drawRect(Brand.Blue, size = Size(3.dp.toPx(), size.height)) }
            .selectable(selected = on, onClick = onClick, role = Role.Tab) // TalkBack says which category is on
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(icon), null, Modifier.size(28.dp))
        Text(title, color = if (on) Brand.Blue else Brand.Ink, fontWeight = FontWeight.W700, fontSize = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Hero(title: String, subtitle: String, @DrawableRes icon: Int?) {
    val shape = RoundedCornerShape(20.dp)
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp) // grows at large font scales instead of clipping
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(Brand.Ice, Brand.Sky)))
            .drawBehind {
                // The gold ellipse peeking in at the bottom right (the mockup's .hero:after).
                drawOval(Brand.Gold, Offset(size.width - 310.dp.toPx(), size.height - 60.dp.toPx()), Size(330.dp.toPx(), 130.dp.toPx()), alpha = 0.4f)
            }
            .border(1.dp, Brand.Line, shape)
            .testTag("hero")
            .padding(horizontal = 24.dp),
    ) {
        val roomy = maxWidth >= 420.dp
        Row(Modifier.fillMaxWidth().heightIn(min = 120.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Brand.Royal, fontWeight = FontWeight.ExtraBold, fontSize = if (roomy) 30.sp else 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = Brand.Ink, fontSize = 15.sp)
            }
            when {
                icon != null -> Image(painterResource(icon), null, Modifier.size(if (roomy) 96.dp else 64.dp))
                roomy -> Box(Modifier.size(width = 180.dp, height = 104.dp)) {
                    Image(painterResource(R.drawable.fluent_pencil), null, Modifier.size(76.dp).align(Alignment.CenterStart).rotate(-8f))
                    Image(painterResource(R.drawable.fluent_gift), null, Modifier.size(62.dp).align(Alignment.BottomCenter))
                    Image(painterResource(R.drawable.fluent_notebook), null, Modifier.size(90.dp).align(Alignment.TopEnd))
                }
                else -> Image(painterResource(R.drawable.fluent_notebook), null, Modifier.size(64.dp))
            }
        }
    }
}

@Composable
private fun Filters(allCount: Int, filter: ProductFilter, onFilter: (ProductFilter) -> Unit, sort: ProductSort, onSort: (ProductSort) -> Unit) {
    val options = listOf(
        ProductFilter.ALL to "${stringResource(R.string.display_all)} ($allCount)",
        ProductFilter.OFFER to stringResource(R.string.display_filter_offer),
        ProductFilter.U10 to stringResource(R.string.display_filter_u10),
        ProductFilter.R10_50 to stringResource(R.string.display_filter_10_50),
        ProductFilter.O50 to stringResource(R.string.display_filter_o50),
    )
    val sorts = listOf(
        ProductSort.RECOMMENDED to stringResource(R.string.display_sort_rec),
        ProductSort.PRICE_ASC to stringResource(R.string.display_sort_asc),
        ProductSort.PRICE_DESC to stringResource(R.string.display_sort_desc),
    )
    // Scrolls sideways: on a narrow screen a plain Row would clip the last chips and the sort button.
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("filters"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (f, label) -> FilterChip(label, filter == f) { onFilter(f) } }
        Spacer(Modifier.width(8.dp))
        Box {
            var open by remember { mutableStateOf(false) }
            val current = sorts.first { it.first == sort }.second
            FilterChip("${stringResource(R.string.display_sort)}: $current", false, Modifier.testTag("sort"), trailing = Icons.Default.ArrowDropDown, opensMenu = true) { open = true }
            DropdownMenu(open, { open = false }) {
                sorts.forEach { (s, label) ->
                    DropdownMenuItem(
                        text = { Text(label, fontWeight = if (s == sort) FontWeight.W800 else FontWeight.Medium, color = if (s == sort) Brand.Blue else Brand.Ink) },
                        onClick = { onSort(s); open = false },
                        modifier = Modifier.heightIn(min = 56.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterChip(
    label: String,
    on: Boolean,
    modifier: Modifier = Modifier,
    trailing: androidx.compose.ui.graphics.vector.ImageVector? = null,
    /** True for the sort chip: it opens a menu, it is not one of the radio-style filters. */
    opensMenu: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp).semantics { if (opensMenu) role = Role.DropdownList else { selected = on; role = Role.RadioButton } },
        shape = ChipShape,
        color = if (on) Brand.Blue else Color.White,
        contentColor = if (on) Color.White else Brand.Ink,
        border = if (on) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline), // a control's edge needs 3:1
    ) {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontWeight = FontWeight.W700, fontSize = 15.sp, maxLines = 1)
            if (trailing != null) Icon(trailing, null)
        }
    }
}

@Composable
private fun ProductTile(item: ProductWithCover, @DrawableRes icon: Int, hindi: Boolean, list: ListActions, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = item.product
    Surface(onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.medium, color = Color.White, border = BorderStroke(1.dp, Brand.Line)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(13.dp)).background(Brand.Ice), contentAlignment = Alignment.Center) {
                if (item.coverThumb != null) ProductImage(item.coverThumb, null, Modifier.fillMaxSize(), ContentScale.Crop)
                else Image(painterResource(icon), null, Modifier.fillMaxSize(0.6f))
                val off = Money.offPercent(p.pricePaise, p.mrpPaise)
                if (off > 0) Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { Tag(stringResource(R.string.display_off, off)) }
            }
            Text(p.title(hindi), color = Brand.Ink, fontWeight = FontWeight.W700, fontSize = 15.sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // The price gets the full width: beside the stepper, "₹1,250 / dozen" wrapped onto two or three lines.
            Text(p.price(hindi), color = Brand.Ink, fontWeight = FontWeight.W800, fontSize = 19.sp) // its own Text: tests find "₹120"
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (Money.showMrp(p.pricePaise, p.mrpPaise)) {
                    Text(Money.format(p.mrpPaise!!, SaleUnit.PIECE, hindi), color = Brand.Muted, fontSize = 13.sp, textDecoration = TextDecoration.LineThrough)
                }
                Spacer(Modifier.weight(1f))
                ListControl(p, hindi, list)
            }
        }
    }
}

@Composable
private fun PriceRow(p: ProductEntity, hindi: Boolean, list: ListActions, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("row"),
        shape = MaterialTheme.shapes.medium,
        color = Color.White,
        border = BorderStroke(1.dp, Brand.Line),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(p.title(hindi), Modifier.weight(1f), color = Brand.Ink, fontWeight = FontWeight.W700, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(p.price(hindi), color = Brand.Ink, fontWeight = FontWeight.W800, fontSize = 18.sp)
            ListControl(p, hindi, list)
        }
    }
}

/** Add to the counter list, or a − qty + stepper once it is on it. Its own click target: it never opens the detail. */
@Composable
private fun ListControl(p: ProductEntity, hindi: Boolean, list: ListActions) {
    val qty = list.qtyOf(p.id)
    if (qty == 0) {
        OutlinedIconButton(
            onClick = { list.onAdd(p) },
            modifier = Modifier.size(48.dp),
            shape = ChipShape,
            border = BorderStroke(1.5.dp, Brand.Blue),
        ) {
            Icon(Icons.Default.ShoppingCart, stringResource(R.string.display_add_cd, p.title(hindi)), tint = Brand.Blue)
        }
    } else {
        Stepper(qty) { list.onSetQty(p.id, it) }
    }
}

/** Blue − qty + control; also used on the counter list. */
@Composable
internal fun Stepper(qty: Int, large: Boolean = false, onQty: (Int) -> Unit) {
    val h = if (large) 64.dp else 48.dp
    val w = if (large) 64.dp else 40.dp
    Row(Modifier.height(h).background(Brand.Blue, ChipShape), verticalAlignment = Alignment.CenterVertically) {
        StepButton("−", stringResource(R.string.display_less_cd), w, h) { onQty(qty - 1) }
        Text("$qty", Modifier.widthIn(min = if (large) 40.dp else 24.dp), color = Color.White, fontWeight = FontWeight.W800, fontSize = if (large) 24.sp else 17.sp, textAlign = TextAlign.Center)
        StepButton("+", stringResource(R.string.display_more_cd), w, h) { onQty(qty + 1) }
    }
}

@Composable
private fun StepButton(symbol: String, description: String, w: Dp, h: Dp, onClick: () -> Unit) {
    Box(
        Modifier.size(width = w, height = h).clip(ChipShape).semantics { contentDescription = description }.clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, Modifier.clearAndSetSemantics {}, color = Color.White, fontWeight = FontWeight.W800, fontSize = 22.sp)
    }
}

@Composable
private fun CounterBar(count: Int, totalPaise: Long, hindi: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp).widthIn(max = 720.dp).fillMaxWidth().testTag("counter-bar"),
        shape = RoundedCornerShape(16.dp),
        color = Brand.Blue,
        contentColor = Color.White,
        shadowElevation = 10.dp,
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.ShoppingCart, null)
            Text(
                stringResource(R.string.display_list_bar, pluralStringResource(R.plurals.display_items, count, count), Money.format(totalPaise, SaleUnit.PIECE, hindi)),
                Modifier.weight(1f),
                fontWeight = FontWeight.W800,
                fontSize = 17.sp,
            )
            Text(
                stringResource(R.string.display_show_counter),
                Modifier.background(Color.White, ChipShape).padding(horizontal = 14.dp, vertical = 8.dp),
                color = Brand.Blue,
                fontWeight = FontWeight.W800,
            )
        }
    }
}
