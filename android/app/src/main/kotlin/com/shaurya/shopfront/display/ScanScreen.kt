package com.shaurya.shopfront.display

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.shaurya.shopfront.ui.kit.BrandHeader
import com.shaurya.shopfront.ui.theme.Brand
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
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; asked = true }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            if (granted) BarcodeScanView(
                onCode = { code ->
                    if (busy.compareAndSet(false, true)) scope.launch {
                        var matched = false
                        try {
                            val id = lookup(code)
                            if (id != null) { matched = true; found(id) } else { unknown = true; delay(UNKNOWN_MS) }
                        } finally {
                            unknown = false
                            if (!matched) busy.set(false) // a failed or unknown lookup must not freeze scanning; after a match stay busy so frames can't count a second tap
                        }
                    }
                },
                front = true,
            )
            Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                BrandHeader()
                Surface(Modifier.padding(24.dp), shape = MaterialTheme.shapes.medium, color = Color.White, border = BorderStroke(1.dp, Brand.Line)) {
                    Text(
                        stringResource(if (!granted && asked) R.string.scan_no_camera else if (unknown) R.string.scan_unknown else R.string.scan_title),
                        Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        color = Brand.Ink,
                        fontWeight = FontWeight.W800,
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }
            }
            Button(onClose, Modifier.align(Alignment.BottomCenter).padding(24.dp).heightIn(min = 56.dp)) {
                Text(stringResource(R.string.scan_close))
            }
        }
    }
}

private const val CLOSE_MS = 20_000L
private const val UNKNOWN_MS = 3_000L
