package com.shaurya.shopfront.display

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import java.util.UUID
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.common.Barcode
import com.shaurya.shopfront.R
import com.shaurya.shopfront.camera.BarcodeScanView

private val QR_ONLY = intArrayOf(Barcode.FORMAT_QR_CODE)

@Composable
fun PairScreen(
    onCancel: () -> Unit,
    onPaired: () -> Unit = {},
    // A new key per visit (kept over rotation): "Pair again" must not meet the previous visit's Done.
    visit: String = rememberSaveable { UUID.randomUUID().toString() },
    vm: PairViewModel = hiltViewModel(key = visit),
) {
    val stage by vm.stage.collectAsStateWithLifecycle()
    LaunchedEffect(stage) { if (stage == PairStage.Done) onPaired() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.pair_title), style = MaterialTheme.typography.headlineMedium)
            val (msg, isError) = when (stage) {
                PairStage.Scanning -> R.string.pair_hint to false
                PairStage.Working, PairStage.Done -> R.string.pair_working to false
                PairStage.Invalid -> R.string.pair_invalid to true
                PairStage.Rejected -> R.string.pair_rejected to true
                PairStage.Lost -> R.string.pair_lost to true
                PairStage.Busy -> R.string.pair_busy to true
            }
            Text(
                stringResource(msg),
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
            )
            BarcodeScanView(onCode = vm::onCode, modifier = Modifier.weight(1f).fillMaxWidth(), formats = QR_ONLY)
            OutlinedButton(onCancel, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.pair_cancel)) }
        }
    }
}
