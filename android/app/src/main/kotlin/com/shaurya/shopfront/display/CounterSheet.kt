package com.shaurya.shopfront.display

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.model.Money
import com.shaurya.shopfront.core.model.SaleUnit
import com.shaurya.shopfront.ui.kit.DarkStatusBarIcons
import com.shaurya.shopfront.ui.theme.Brand

private fun CounterLine.unitOf() = SaleUnit.entries.firstOrNull { it.name == unit } ?: SaleUnit.PIECE

/** The customer's list, full screen and in large type, to show at the counter. Nothing here is sent or saved. */
@Composable
fun CounterSheet(lines: List<CounterLine>, totalPaise: Long, hindi: Boolean, onSetQty: (String, Int) -> Unit, onClear: () -> Unit, onClose: () -> Unit) {
    var confirmClear by remember { mutableStateOf(false) } // one stray tap must not wipe a customer's whole list
    DarkStatusBarIcons()
    Surface(Modifier.fillMaxSize().testTag("counter-list"), color = Color.White, contentColor = Brand.Ink) {
        Column(Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.display_list_title), color = Brand.Royal, style = MaterialTheme.typography.headlineMedium)
            LazyColumn(Modifier.weight(1f)) {
                items(lines, key = { it.id }) { l ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val name = if (hindi) l.nameHi?.takeIf { it.isNotBlank() } ?: l.nameEn else l.nameEn
                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(Money.format(l.pricePaise, l.unitOf(), hindi), color = Brand.Muted, style = MaterialTheme.typography.bodyLarge)
                        Stepper(l.qty, large = true) { onSetQty(l.id, it) }
                        Text(
                            Money.format(l.pricePaise * l.qty, SaleUnit.PIECE, hindi),
                            Modifier.widthIn(min = 96.dp),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.End,
                        )
                    }
                    HorizontalDivider(color = Brand.Line)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.display_list_total), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(Money.format(totalPaise, SaleUnit.PIECE, hindi), color = Brand.Royal, style = MaterialTheme.typography.headlineMedium)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End)) {
                OutlinedButton(
                    onClick = { confirmClear = true },
                    modifier = Modifier.heightIn(min = 56.dp),
                    shape = ChipShape,
                    border = BorderStroke(1.5.dp, Brand.Coral),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Brand.Ink),
                ) { Text(stringResource(R.string.display_clear_list)) }
                Button(onClick = onClose, modifier = Modifier.heightIn(min = 56.dp), shape = ChipShape) {
                    Text(stringResource(R.string.display_close))
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.display_clear_q)) },
            confirmButton = {
                Button(onClick = { confirmClear = false; onClear(); onClose() }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.display_clear_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.display_clear_no)) }
            },
        )
    }
}
