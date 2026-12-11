package com.shaurya.shopfront.camera

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.model.ProcessedShot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

class ShotUi(val session: PhotoPipeline.Session?, val shot: ProcessedShot?, val error: Boolean = false)

@HiltViewModel
class CaptureViewModel @Inject constructor(private val pipeline: PhotoPipeline) : ViewModel() {
    /** null entries are shots being processed. */
    val shots: SnapshotStateList<ShotUi?> = mutableStateListOf()
    var touchUp by mutableStateOf<Int?>(null)

    /** [slot] replaces that shot (retake); otherwise appends. */
    fun add(bitmap: Bitmap, slot: Int?) {
        val i = if (slot != null && slot in shots.indices) { drop(slot); shots[slot] = null; slot } else { shots.add(null); shots.lastIndex }
        viewModelScope.launch {
            val ui = try {
                val s = pipeline.start(bitmap)
                ShotUi(s, pipeline.render(s))
            } catch (e: CancellationException) { throw e } catch (e: Exception) { ShotUi(null, null, error = true) }
            if (i in shots.indices) shots[i] = ui
        }
    }

    private fun drop(i: Int) {
        shots[i]?.shot?.let { s -> viewModelScope.launch { pipeline.discard(s) } }
    }

    fun applyTouchUp(i: Int, mask: ByteArray) {
        val cur = shots.getOrNull(i) ?: return
        val session = cur.session ?: return
        touchUp = null
        shots[i] = null
        viewModelScope.launch {
            val ui = try {
                val shot = pipeline.render(session, mask, touchedUp = true)
                cur.shot?.let { if (it.shas != shot.shas) pipeline.discard(it) }
                ShotUi(session, shot)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { cur }
            if (i in shots.indices) shots[i] = ui
        }
    }

    fun result(): List<ProcessedShot> = shots.mapNotNull { it?.shot }
}

private val slotLabels = listOf(R.string.photo_front, R.string.photo_back, R.string.photo_side, R.string.photo_detail)
const val MAX_SHOTS = 4

@Composable
fun CaptureScreen(onDone: (List<ProcessedShot>) -> Unit, onCancel: () -> Unit, vm: CaptureViewModel = hiltViewModel()) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; asked = true }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

    val tu = vm.touchUp
    val tuShot = tu?.let { vm.shots.getOrNull(it) }?.session
    if (tu != null && tuShot != null) {
        TouchUpScreen(tuShot.original, tuShot.mask, onApply = { vm.applyTouchUp(tu, it) }, onCancel = { vm.touchUp = null })
        return
    }

    var retakeSlot by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (granted) {
                CameraPreview(onShot = { bmp -> vm.add(bmp, retakeSlot); retakeSlot = null }, canShoot = vm.shots.size < MAX_SHOTS || retakeSlot != null)
            } else {
                Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (asked) Text(stringResource(R.string.photo_camera_denied), color = MaterialTheme.colorScheme.error)
                    Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text(stringResource(R.string.photo_allow_camera)) }
                }
            }
            Row(Modifier.align(Alignment.TopCenter).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val next = retakeSlot ?: vm.shots.size.coerceAtMost(MAX_SHOTS - 1)
                slotLabels.forEachIndexed { i, r -> FilterChip(selected = i == next, onClick = {}, label = { Text(stringResource(r)) }) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            vm.shots.forEachIndexed { i, s ->
                Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val file = s?.shot?.files?.get(320)
                    Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                        when {
                            s == null -> CircularProgressIndicator(Modifier.size(32.dp))
                            file != null -> AsyncImage(file, contentDescription = stringResource(slotLabels[i]), modifier = Modifier.size(96.dp))
                            else -> Text(stringResource(R.string.photo_error))
                        }
                    }
                    if (s?.shot?.failed == true) Text(stringResource(R.string.photo_failed_note), style = MaterialTheme.typography.labelSmall)
                    if (s != null) {
                        if (s.session != null) OutlinedButton(onClick = { vm.touchUp = i }) { Text(stringResource(R.string.photo_touch_up), style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(onClick = { retakeSlot = i }) { Text(stringResource(R.string.photo_retake), style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.photo_cancel)) }
            Button(onClick = { onDone(vm.result()) }, enabled = vm.result().isNotEmpty() && vm.shots.none { it == null }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.photo_done))
            }
        }
    }
}

@Composable
private fun CameraPreview(onShot: (Bitmap) -> Unit, canShoot: Boolean) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    val capture = remember {
        ImageCapture.Builder()
            .setFlashMode(ImageCapture.FLASH_MODE_OFF)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(Size(2048, 1536), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                    .build(),
            ).build()
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    LaunchedEffect(owner) {
        val provider = ProcessCameraProvider.getInstance(context)
        provider.addListener({
            val p = provider.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            p.unbindAll()
            camera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
        }, ContextCompat.getMainExecutor(context))
    }
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize().pointerInput(camera) {
                detectTapGestures { pos ->
                    val c = camera ?: return@detectTapGestures
                    val point = previewView.meteringPointFactory.createPoint(pos.x, pos.y)
                    c.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
                }
            },
        )
        Button(
            onClick = {
                capture.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val bmp = image.toBitmap().let { b ->
                            val deg = image.imageInfo.rotationDegrees
                            if (deg == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
                        }
                        image.close()
                        onShot(bmp)
                    }
                    override fun onError(exception: ImageCaptureException) = Unit
                })
            },
            enabled = canShoot && camera != null,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        ) { Text(stringResource(R.string.photo_capture)) }
    }
}
