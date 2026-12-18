package com.shaurya.shopfront.owner.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.formatWhen
import com.shaurya.shopfront.core.model.Money
import com.shaurya.shopfront.core.model.SaleUnit

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BulkPriceScreen(vm: BulkPriceViewModel, onBack: () -> Unit) {
    val categories by vm.categories.collectAsStateWithLifecycle(emptyList())
    val recent by vm.recent.collectAsStateWithLifecycle(emptyList())
    AdminScaffold(stringResource(R.string.admin_bulk), onBack) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text(stringResource(R.string.admin_bulk_category), style = MaterialTheme.typography.titleSmall) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    categories.forEach { c -> FilterChip(vm.categoryId == c.id, { vm.pickCategory(c.id) }, { Text(c.nameEn) }) }
                }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { // wraps at large font scales instead of running off screen
                    FilterChip(vm.mode == ADD_RUPEES, { vm.pickMode(ADD_RUPEES) }, { Text(stringResource(R.string.admin_bulk_mode_rupees)) })
                    FilterChip(vm.mode == ADD_PERCENT, { vm.pickMode(ADD_PERCENT) }, { Text(stringResource(R.string.admin_bulk_mode_percent)) })
                }
            }
            item {
                OutlinedTextField(
                    vm.amountText, vm::setAmount, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(if (vm.mode == ADD_RUPEES) R.string.admin_bulk_amount_rupees else R.string.admin_bulk_amount_percent)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            item { Text(stringResource(R.string.admin_bulk_round), style = MaterialTheme.typography.titleSmall) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(100, 500, 1000).forEach { r ->
                        FilterChip(vm.roundTo == r, { vm.pickRound(r) }, { Text(stringResource(R.string.admin_bulk_round_n, r / 100)) })
                    }
                }
            }
            item { Button(onClick = vm::loadPreview, enabled = vm.canPreview) { Text(stringResource(R.string.admin_bulk_preview)) } }
            item { vm.error?.let { AdminErrorBox(it, vm::retry) } }
            item {
                when (val o = vm.outcome) {
                    is BulkOutcome.Applied -> Text(
                        if (o.changed == o.previewed) stringResource(R.string.admin_bulk_done, o.changed)
                        else stringResource(R.string.admin_bulk_done_diff, o.changed, o.previewed),
                    )
                    is BulkOutcome.Undone -> Text(stringResource(R.string.admin_undo_done, o.result.reverted))
                    null -> Unit
                }
            }
            vm.preview?.let { lines ->
                item {
                    Text(
                        if (lines.isEmpty()) stringResource(R.string.admin_bulk_none) else stringResource(R.string.admin_bulk_lines, lines.size),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                items(lines, key = { it.productId }) {
                    Text(stringResource(R.string.admin_bulk_line, it.name, Money.format(it.oldPaise, SaleUnit.PIECE, false), Money.format(it.newPaise, SaleUnit.PIECE, false)))
                }
                item { Button(onClick = vm::confirm, enabled = vm.canConfirm && lines.isNotEmpty()) { Text(stringResource(R.string.admin_bulk_confirm)) } }
            }
            item { HorizontalDivider(Modifier.padding(top = 8.dp)) }
            item { Text(stringResource(R.string.admin_bulk_recent), style = MaterialTheme.typography.titleMedium) }
            if (recent.isEmpty()) item { Text(stringResource(R.string.admin_bulk_recent_none)) }
            items(recent, key = { it.bulkId }) { b ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(b.categoryName)
                        Text(summaryText(b.summary), style = MaterialTheme.typography.bodySmall)
                        Text(formatWhen(java.time.Instant.ofEpochMilli(b.createdAt).toString()), style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = { vm.showUndo(b.bulkId) }, enabled = !vm.busy) { Text(stringResource(R.string.admin_bulk_undo)) }
                }
            }
        }
    }
    vm.undo?.let { u ->
        AlertDialog(
            onDismissRequest = vm::cancelUndo,
            title = { Text(stringResource(R.string.admin_undo_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.admin_undo_reverts, u.preview.reverted))
                    u.preview.kept.forEach { Text(stringResource(R.string.admin_undo_kept, it.changedBy, it.name)) }
                    vm.error?.let { AdminErrorBox(it, vm::retry) } // a failed undo stays visible in front of the page
                }
            },
            confirmButton = { Button(onClick = vm::confirmUndo, enabled = !vm.busy) { Text(stringResource(R.string.admin_undo_confirm)) } },
            dismissButton = { TextButton(onClick = vm::cancelUndo) { Text(stringResource(R.string.admin_cancel)) } },
        )
    }
}

@Composable
private fun summaryText(stored: String): String {
    val s = decodeSummary(stored) ?: return stored
    val amount = Money.plain(s.amount * 100)
    return if (s.mode == ADD_RUPEES) stringResource(R.string.admin_bulk_summary_rupees, amount, Money.plain(s.roundRupees * 100), s.count)
    else stringResource(R.string.admin_bulk_summary_percent, s.amount.toString(), Money.plain(s.roundRupees * 100), s.count)
}
