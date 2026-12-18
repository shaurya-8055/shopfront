package com.shaurya.shopfront.owner.edit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.shaurya.shopfront.ui.kit.GradientTopBar
import com.shaurya.shopfront.ui.theme.Brand
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.shaurya.shopfront.R
import com.shaurya.shopfront.camera.BarcodeScanView
import com.shaurya.shopfront.camera.CaptureScreen
import com.shaurya.shopfront.core.model.Money
import com.shaurya.shopfront.core.model.SaleUnit
import com.shaurya.shopfront.core.photoModel

private fun unitLabel(u: SaleUnit) = when (u) {
    SaleUnit.PIECE -> R.string.owner_unit_piece
    SaleUnit.METRE -> R.string.owner_unit_metre
    SaleUnit.SHEET -> R.string.owner_unit_sheet
    SaleUnit.PACK -> R.string.owner_unit_pack
    SaleUnit.DOZEN -> R.string.owner_unit_dozen
    SaleUnit.KG -> R.string.owner_unit_kg
}

/** [productId] null adds a product. Add photos reuses the shared [CaptureScreen]; Scan reuses [BarcodeScanView]. */
@Composable
fun ProductEditScreen(vm: ProductEditViewModel, productId: String?, onClose: () -> Unit, onOpenProduct: (String) -> Unit) {
    LaunchedEffect(productId) { vm.load(productId) }
    LaunchedEffect(vm.saved) { if (vm.saved) onClose() }
    var capturing by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    // Set while "Discard your changes?" shows: what to do on Discard (close, or open the scanned product).
    var discardThen by remember { mutableStateOf<(() -> Unit)?>(null) }
    // A scanned code that belongs to another product opens it, but typed edits are not dropped silently.
    LaunchedEffect(vm.openProduct) {
        vm.openProduct?.let { id -> if (vm.dirty) discardThen = { onOpenProduct(id) } else onOpenProduct(id) }
    }
    BackHandler(enabled = capturing || scanning) { capturing = false; scanning = false }
    // Cancel and Back ask first when there are edits: one tap used to drop them all.
    val leave = { if (vm.dirty) discardThen = onClose else onClose() }
    BackHandler(enabled = !capturing && !scanning && vm.dirty) { discardThen = onClose }
    discardThen?.let { then ->
        val stay = { discardThen = null; vm.stayHere() }
        AlertDialog(
            onDismissRequest = stay,
            title = { Text(stringResource(R.string.owner_discard_q)) },
            confirmButton = { Button(onClick = { discardThen = null; then() }) { Text(stringResource(R.string.owner_discard)) } },
            dismissButton = { TextButton(onClick = stay) { Text(stringResource(R.string.owner_keep_editing)) } },
        )
    }
    if (capturing) {
        CaptureScreen(onDone = { vm.onShots(it); capturing = false }, onCancel = { capturing = false })
        return
    }
    if (scanning) {
        Box(Modifier.fillMaxSize()) {
            BarcodeScanView(onCode = { vm.onBarcode(it); scanning = false })
            OutlinedButton(onClick = { scanning = false }, modifier = Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp)) {
                Text(stringResource(R.string.owner_cancel))
            }
        }
        return
    }

    val f = vm.form
    val categories by vm.categories.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Scaffold(
        topBar = { GradientTopBar(stringResource(if (vm.isNew) R.string.owner_edit_title_new else R.string.owner_edit_title)) },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().background(Color.White).drawBehind { drawLine(Brand.Line, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = leave, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.owner_cancel)) }
                Button(onClick = vm::save, enabled = vm.canSave, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.owner_save)) }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EditCard(R.string.owner_card_details) {
                Field(f.name, R.string.owner_name) { v -> vm.edit { it.copy(name = v) } }
                Field(f.nameHi, R.string.owner_name_hi) { v -> vm.edit { it.copy(nameHi = v) } }
                Text(stringResource(R.string.owner_category), style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(categories, key = { it.id }) { c ->
                        FilterChip(selected = f.categoryId == c.id, onClick = { vm.edit { it.copy(categoryId = c.id) } }, label = { Text(c.nameEn) })
                    }
                }
            }
            EditCard(R.string.owner_card_price) {
                val priceBad = f.price.isNotBlank() && Money.parse(f.price) == null
                Field(f.price, R.string.owner_price, KeyboardType.Decimal, if (priceBad) R.string.price_invalid else null) { v -> vm.edit { it.copy(price = v) } }
                Text(stringResource(R.string.owner_unit), style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SaleUnit.entries) { u ->
                        FilterChip(selected = f.unit == u, onClick = { vm.edit { it.copy(unit = u) } }, label = { Text(stringResource(unitLabel(u))) })
                    }
                }
                val mrpBad = f.mrp.isNotBlank() && Money.parse(f.mrp) == null
                Field(f.mrp, R.string.owner_mrp, KeyboardType.Decimal, if (mrpBad) R.string.price_invalid else null) { v -> vm.edit { it.copy(mrp = v) } }
                Field(f.packSize, R.string.owner_pack_size) { v -> vm.edit { it.copy(packSize = v) } }
                Field(f.stock, R.string.owner_stock, KeyboardType.Number) { v -> vm.edit { it.copy(stock = v) } }
            }
            EditCard(R.string.owner_card_display) {
                Field(f.aliases, R.string.owner_aliases) { v -> vm.edit { it.copy(aliases = v) } }
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        Field(f.barcode, R.string.owner_barcode, error = if (vm.barcodeOk) null else R.string.owner_barcode_invalid) { v -> vm.edit { it.copy(barcode = v) } }
                    }
                    OutlinedButton(onClick = { scanning = true }, modifier = Modifier.padding(top = 8.dp).heightIn(min = 56.dp)) { Text(stringResource(R.string.owner_scan)) }
                }
                ToggleRow(R.string.owner_featured, f.featured) { v -> vm.edit { it.copy(featured = v) } }
                ToggleRow(R.string.owner_hide, f.hidden) { v -> vm.edit { it.copy(hidden = v) } }
            }
            EditCard(R.string.owner_card_photos) {
                val have = if (vm.isNew) vm.pendingShots else vm.photos.size
                Text(stringResource(R.string.owner_photos_count, have), style = MaterialTheme.typography.labelLarge)
                if (vm.photos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(vm.photos, key = { _, ph -> ph.id }) { i, ph ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val n = i + 1
                            AsyncImage(photoModel(context, ph.shaThumb), stringResource(R.string.owner_photo_n, n, vm.photos.size), Modifier.size(72.dp).clip(RoundedCornerShape(13.dp)))
                            val removeDesc = stringResource(R.string.owner_photo_remove_n, n) // four plain "Remove"s told TalkBack users nothing
                            TextButton(onClick = { removing = ph.id }, Modifier.semantics { contentDescription = removeDesc }) { Text(stringResource(R.string.owner_photo_remove)) }
                        }
                    }
                }
                removing?.let { id ->
                    AlertDialog(
                        onDismissRequest = { removing = null },
                        title = { Text(stringResource(R.string.owner_photo_remove_q)) },
                        confirmButton = { Button(onClick = { vm.removePhoto(id); removing = null }) { Text(stringResource(R.string.owner_photo_remove)) } },
                        dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.owner_cancel)) } },
                    )
                }
                vm.error?.let { Text(stringResource(R.string.owner_photo_error), color = MaterialTheme.colorScheme.error) }
                OutlinedButton(onClick = { capturing = true }, enabled = vm.photoRoom > 0, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.owner_add_photos))
                }
            }
        }
    }
}

@Composable
private fun EditCard(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).border(1.dp, Brand.Line, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.W700)
        content()
    }
}

@Composable
internal fun ToggleRow(label: Int, value: Boolean, onChange: (Boolean) -> Unit) {
    // The whole row is the switch: the label is the big target, and TalkBack reads one node.
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(value, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(value, null)
    }
}

@Composable
private fun Field(value: String, label: Int, key: KeyboardType = KeyboardType.Text, error: Int? = null, change: (String) -> Unit) {
    OutlinedTextField(
        value, change, singleLine = true, label = { Text(stringResource(label)) }, isError = error != null,
        supportingText = { error?.let { Text(stringResource(it)) } },
        keyboardOptions = KeyboardOptions(keyboardType = key), modifier = Modifier.fillMaxWidth(),
    )
}
