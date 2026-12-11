package com.shaurya.shopfront.camera

import android.Manifest
import android.content.pm.PackageManager
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

/** Barcode formats for a shop's products (C15): the 1D retail codes. QR (pairing) passes `Barcode.FORMAT_QR_CODE` instead. */
val RETAIL_FORMATS = intArrayOf(
    Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
    Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39,
)

/** Saved barcodes must match this (server `store/catalog.go`), or the create/patch is refused with 422. */
val BARCODE_PATTERN = Regex("[0-9A-Za-z-]{4,64}")

/** Scans CameraX frames for [formats]; calls [onCode] on the main thread (ML Kit task listeners) with each decoded value. Reusable: QR, front camera. */
class BarcodeAnalyzer(formats: IntArray, private val onCode: (String) -> Unit) : ImageAnalysis.Analyzer {
    init { require(formats.isNotEmpty()) { "at least one barcode format" } }

    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(formats[0], *formats.drop(1).toIntArray()).build(),
    )

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(image: ImageProxy) {
        val media = image.image ?: return image.close()
        scanner.process(InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees))
            .addOnSuccessListener { codes -> codes.firstNotNullOfOrNull { it.rawValue }?.let(onCode) }
            .addOnCompleteListener { image.close() }
    }

    fun close() = scanner.close()
}

/** Camera preview that reports every decoded code. Asks for the camera permission itself; shows nothing while it is denied. */
@Composable
fun BarcodeScanView(
    onCode: (String) -> Unit,
    modifier: Modifier = Modifier.fillMaxSize(),
    formats: IntArray = RETAIL_FORMATS,
    front: Boolean = false,
) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    if (!granted) return

    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onCode)
    val previewView = remember { PreviewView(context) }
    val formatKey = formats.toList()
    // One effect owns everything it creates: on dispose it unbinds first, then closes the scanner and the executor.
    DisposableEffect(owner, formatKey, front) {
        val executor = Executors.newSingleThreadExecutor()
        val analyzer = BarcodeAnalyzer(formats) { latest(it) }
        val future = ProcessCameraProvider.getInstance(context)
        var disposed = false
        future.addListener({
            if (disposed) return@addListener
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                .also { it.setAnalyzer(executor, analyzer) }
            provider.unbindAll()
            provider.bindToLifecycle(
                owner, if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis,
            )
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed = true
            if (future.isDone) future.get().unbindAll()
            analyzer.close()
            executor.shutdown()
        }
    }
    AndroidView(factory = { previewView }, modifier = modifier)
}
