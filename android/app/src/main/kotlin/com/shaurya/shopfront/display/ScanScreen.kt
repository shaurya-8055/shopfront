package com.shaurya.shopfront.display

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.shaurya.shopfront.R
import com.shaurya.shopfront.camera.BarcodeScanView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** Front-camera scan: a known code opens its product; an unknown one shows "Ask at the counter" for 3 s. Closes itself after 20 s. */
@Composable
fun ScanScreen(lookup: suspend (String) -> String?, onFound: (String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val busy = remember { AtomicBoolean(false) } // frames arrive many times a second
    var unknown by remember { mutableStateOf(false) }
    val found by rememberUpdatedState(onFound)
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(Unit) { delay(CLOSE_MS); close() }

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            BarcodeScanView(
                onCode = { code ->
                    if (busy.compareAndSet(false, true)) scope.launch {
                        val id = lookup(code)
                        if (id != null) found(id) else { unknown = true; delay(UNKNOWN_MS); unknown = false; busy.set(false) }
                    }
                },
                front = true,
            )
            Text(
                stringResource(if (unknown) R.string.scan_unknown else R.string.scan_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.align(Alignment.TopCenter).padding(24.dp),
            )
            Button(onClose, Modifier.align(Alignment.BottomCenter).padding(24.dp).heightIn(min = 56.dp)) {
                Text(stringResource(R.string.scan_close))
            }
        }
    }
}

private const val CLOSE_MS = 20_000L
private const val UNKNOWN_MS = 3_000L
