package com.shaurya.shopfront.owner.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import com.shaurya.shopfront.ui.kit.GradientTopBar
import com.shaurya.shopfront.ui.kit.PricePill
import com.shaurya.shopfront.ui.kit.Tag
import com.shaurya.shopfront.ui.kit.categoryIcon
import com.shaurya.shopfront.ui.theme.Brand
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import coil3.compose.AsyncImage
import com.shaurya.shopfront.R
import androidx.paging.LoadState
import com.shaurya.shopfront.ui.kit.EmptyOrLoading
import com.shaurya.shopfront.core.formatWhen
import com.shaurya.shopfront.core.model.Money
import com.shaurya.shopfront.core.model.SaleUnit
import com.shaurya.shopfront.core.photoModel
import com.shaurya.shopfront.data.db.ProductEntity
import com.shaurya.shopfront.data.db.ProductWithCover

@Composable
private fun isHindi() = LocalConfiguration.current.locales[0].language == "hi"

fun ProductEntity.unitOf() = SaleUnit.entries.firstOrNull { it.name == unit } ?: SaleUnit.PIECE

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(
    vm: CatalogViewModel,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onHistory: (String) -> Unit,
    onAttention: () -> Unit,
    onCategory: (String?) -> Unit,
    onAdmin: (() -> Unit)? = null,
) {
    val items = vm.products.collectAsLazyPagingItems()
    val query by vm.query.collectAsStateWithLifecycle()
    val selected by vm.category.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val badge by vm.attentionCount.collectAsStateWithLifecycle()
    var pricing by remember { mutableStateOf<ProductEntity?>(null) }
    LaunchedEffect(Unit) { vm.refreshForeign() }
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    LifecycleStartEffect(vm) { vm.refresh(); onStopOrDispose {} } // app open or back to the foreground
    val names = categories.associate { it.id to it.nameEn }

    Scaffold(
        topBar = {
            GradientTopBar(
                title = stringResource(R.string.owner_catalog_title),
                actions = {
                    if (onAdmin != null) TextButton(onClick = onAdmin, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(stringResource(R.string.admin_entry)) }
                    if (badge > 0) {
                        val desc = stringResource(R.string.owner_attention_badge_desc, badge)
                        Box(
                            Modifier.padding(end = 12.dp).heightIn(min = 48.dp).widthIn(min = 48.dp).clickable(onClick = onAttention)
                                .semantics { contentDescription = desc },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(28.dp).clip(CircleShape).background(Brand.CoralDeep), contentAlignment = Alignment.Center) {
                                Text(badge.toString(), color = Color.White, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAdd, containerColor = Brand.Blue, contentColor = Color.White) { Text(stringResource(R.string.owner_add_product)) }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(
                query, { vm.query.value = it }, singleLine = true,
                label = { Text(stringResource(R.string.owner_search)) },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White), // border: the theme's outline (3:1)
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            )
            LazyRow(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)) {
                item { FilterChip(selected = selected == null, onClick = { vm.category.value = null }, label = { Text(stringResource(R.string.owner_all)) }) }
                items(categories, key = { it.id }) { c ->
                    FilterChip(selected = selected == c.id, onClick = { vm.category.value = c.id }, label = { Text(c.nameEn) })
                }
                item { OutlinedButton(onClick = { onCategory(null) }) { Text(stringResource(R.string.owner_new_category)) } }
                if (selected != null) item { OutlinedButton(onClick = { onCategory(selected) }) { Text(stringResource(R.string.owner_edit_category)) } }
            }
            // 88 dp at the bottom: the last row's price stays clear of the Add product button.
            PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (items.itemCount == 0) item {
                        EmptyOrLoading(
                            loading = items.loadState.refresh is LoadState.Loading || refreshing,
                            emptyText = if (query.isNotBlank()) stringResource(R.string.owner_catalog_no_match, query) else stringResource(R.string.owner_catalog_empty),
                        )
                    }
                    items(items.itemCount, key = items.itemKey { it.product.id }) { i ->
                        items[i]?.let { row ->
                            ProductRow(row, names[row.product.categoryId], isHindi()) { pricing = row.product }
                        }
                    }
                }
            }
        }
    }

    pricing?.let { p ->
        PriceSheet(
            product = p,
            onSave = { vm.setPrice(p.id, it); pricing = null },
            onFullEdit = { pricing = null; onEdit(p.id) },
            onHistory = { pricing = null; onHistory(p.id) },
            onDismiss = { pricing = null },
        )
    }
}

@Composable
private fun ProductRow(row: ProductWithCover, category: String?, hindi: Boolean, onClick: () -> Unit) {
    val p = row.product
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(18.dp)).background(Color.White)
            .border(1.dp, Brand.Line, RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(13.dp)).background(Brand.Ice), contentAlignment = Alignment.Center) {
            if (row.coverThumb != null) AsyncImage(photoModel(context, row.coverThumb), contentDescription = null, modifier = Modifier.fillMaxSize())
            else Image(painterResource(categoryIcon(category ?: "")), contentDescription = null, modifier = Modifier.size(36.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(p.nameEn, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.W700)
            category?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Brand.Muted) }
            if (p.isHidden) Tag(stringResource(R.string.owner_hidden))
            p.updatedByName?.let {
                Text(stringResource(R.string.owner_changed_by, it, formatWhen(p.updatedAt)), style = MaterialTheme.typography.labelMedium, color = Brand.Muted)
            }
        }
        PricePill(Money.format(p.pricePaise, p.unitOf(), hindi))
    }
}

/** Row tap opens this: a large numeric field and Save. Invalid input (S8) keeps Save off and says why. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PriceSheet(product: ProductEntity, onSave: (Long) -> Unit, onFullEdit: () -> Unit, onHistory: () -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(Money.plain(product.pricePaise)) }
    val paise = Money.parse(text)
    ModalBottomSheet(onDismissRequest = onDismiss, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), containerColor = Color.White, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(product.nameEn, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                text, { text = it }, singleLine = true, isError = paise == null,
                label = { Text(stringResource(R.string.price_hint)) },
                supportingText = { if (paise == null) Text(stringResource(R.string.price_invalid)) },
                textStyle = MaterialTheme.typography.headlineMedium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { paise?.let(onSave) }, enabled = paise != null && paise != product.pricePaise, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.price_save))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onFullEdit, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.price_full_edit)) }
                OutlinedButton(onClick = onHistory, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.price_history)) }
            }
        }
    }
}
