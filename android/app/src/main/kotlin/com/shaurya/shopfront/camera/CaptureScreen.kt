package com.shaurya.shopfront.camera

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.DisposableEffect
import java.util.concurrent.Executors
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.shaurya.shopfront.ui.kit.DarkStatusBarIcons
import com.shaurya.shopfront.ui.theme.Brand
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import javax.inject.Inject

/** [mask] is the latest mask (cutout or last touch-up), so the next touch-up starts from it. */
class ShotUi(val session: PhotoPipeline.Session?, val shot: ProcessedShot?, val mask: ByteArray? = null, val error: Boolean = false)

@HiltViewModel
class CaptureViewModel @Inject constructor(private val pipeline: PhotoPipeline) : ViewModel() {
    /** null entries are shots being processed. */
    val shots: SnapshotStateList<ShotUi?> = mutableStateListOf()
    var touchUp by mutableStateOf<Int?>(null)
    var captureError by mutableStateOf(false)
    val model = pipeline.model

    /** Bumped when a session ends, so a shot still processing from the old session is not put into the next one. */
    private var generation = 0

    init { pipeline.prepareModel() }

    /** Done: hands the shots over (their files now belong to the product) and starts the next session empty. */
    fun take(): List<ProcessedShot> = result().also { shots.clear(); touchUp = null; captureError = false; generation++ }

    /** Cancel or back: deletes the unsaved shots' files and starts the next session empty. */
    fun discardAll() {
        shots.indices.forEach(::drop)
        shots.clear(); touchUp = null; captureError = false; generation++
    }

    /** Writes a finished shot only if its session is still open; otherwise deletes its files. */
    private suspend fun land(started: Int, i: Int, ui: ShotUi) {
        if (started == generation && i in shots.indices) shots[i] = ui else ui.shot?.let { pipeline.discard(it) }
    }

    /** [slot] replaces that shot (retake); otherwise appends. */
    fun add(bitmap: Bitmap, slot: Int?) {
        val i = if (slot != null && slot in shots.indices) { drop(slot); shots[slot] = null; slot } else { shots.add(null); shots.lastIndex }
        val started = generation
        viewModelScope.launch {
            val ui = try {
                val s = pipeline.start(bitmap)
                ShotUi(s, pipeline.render(s), s.mask)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { ShotUi(null, null, error = true) }
            land(started, i, ui)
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
        val started = generation
        viewModelScope.launch {
            val ui = try {
                val shot = pipeline.render(session, mask, touchedUp = true)
                cur.shot?.let { if (it.shas != shot.shas) pipeline.discard(it) }
                ShotUi(session, shot, mask)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { cur }
            land(started, i, ui)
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
    // The view model outlives this screen (it belongs to the owner graph), so every way out must end the session.
    val cancel = { vm.discardAll(); onCancel() }
    BackHandler { if (vm.touchUp != null) vm.touchUp = null else cancel() }
    DarkStatusBarIcons() // the screen's top is the plain window, not a blue header

    val tu = vm.touchUp
    val tuUi = tu?.let { vm.shots.getOrNull(it) }
    val tuShot = tuUi?.session
    if (tu != null && tuShot != null) {
        TouchUpScreen(tuShot.original, tuUi.mask ?: tuShot.mask, onApply = { vm.applyTouchUp(tu, it) }, onCancel = { vm.touchUp = null })
        return
    }

    var retakeSlot by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val free = MAX_SHOTS - vm.shots.size
    val onPicked: (List<Uri>) -> Unit = { uris ->
        scope.launch {
            uris.take(MAX_SHOTS - vm.shots.size).forEach { uri ->
                try { vm.captureError = false; vm.add(decodeGalleryImage(context, uri), null) }
                catch (e: CancellationException) { throw e } catch (e: Exception) { vm.captureError = true }
            }
        }
    }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { onPicked(listOfNotNull(it)) }
    // PickMultipleVisualMedia requires maxItems >= 2; the single picker covers free == 1 (the button is disabled at 0).
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(free.coerceAtLeast(2)), onPicked)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (granted) {
                val model by vm.model.collectAsStateWithLifecycle()
                CameraPreview(
                    onShot = { bmp -> vm.captureError = false; vm.add(bmp, retakeSlot); retakeSlot = null },
                    onFail = { vm.captureError = true },
                    canShoot = (vm.shots.size < MAX_SHOTS || retakeSlot != null) && model != PhotoPipeline.ModelState.Preparing,
                )
                when {
                    vm.captureError -> Text(stringResource(R.string.photo_error), color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                    model == PhotoPipeline.ModelState.Preparing -> Text(stringResource(R.string.photo_preparing), modifier = Modifier.align(Alignment.Center).padding(24.dp), color = Color.White)
                }
            } else {
                Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (asked) Text(stringResource(R.string.photo_camera_denied), color = MaterialTheme.colorScheme.error)
                    // After a denial with no rationale the system will not ask again: send the owner to app settings.
                    val activity = context.findActivity()
                    val permanent = asked && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
                    if (permanent) {
                        Button(onClick = {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                        }) { Text(stringResource(R.string.photo_open_settings)) }
                    } else {
                        Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text(stringResource(R.string.photo_allow_camera)) }
                    }
                }
            }
            // Labels, not buttons (tapping one did nothing): white on a dark pill so they read over any scene; the next slot is blue.
            Row(Modifier.align(Alignment.TopCenter).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val next = retakeSlot ?: vm.shots.size.coerceAtMost(MAX_SHOTS - 1)
                slotLabels.forEachIndexed { i, r ->
                    Surface(color = if (i == next) Brand.Blue else Color.Black.copy(alpha = 0.55f), contentColor = Color.White, shape = MaterialTheme.shapes.small) {
                        Text(stringResource(r), Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        // Scrolls sideways: four 96 dp columns are wider than a 360 dp phone.
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            vm.shots.forEachIndexed { i, s ->
                Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val file = s?.shot?.files?.get(320)
                    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                        when {
                            s == null -> {
                                val busy = stringResource(R.string.photo_processing)
                                CircularProgressIndicator(Modifier.size(32.dp).semantics { contentDescription = busy })
                            }
                            file != null -> AsyncImage(file, contentDescription = stringResource(slotLabels[i]), modifier = Modifier.size(72.dp))
                            else -> Text(stringResource(R.string.photo_error))
                        }
                    }
                    if (s?.shot?.failed == true) {
                        val msg = if (s.session?.modelUnavailable == true) R.string.photo_model_unavailable else R.string.photo_failed_note
                        Text(stringResource(msg), style = MaterialTheme.typography.labelSmall)
                    }
                    if (s != null) {
                        val slim = PaddingValues(horizontal = 4.dp) // the default 24 dp padding left the label ~48 dp and Hindi wrapped
                        if (s.session != null) TextButton(onClick = { vm.touchUp = i }, Modifier.heightIn(min = 48.dp), contentPadding = slim) {
                            Text(stringResource(R.string.photo_touch_up), style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = { retakeSlot = i }, Modifier.heightIn(min = 48.dp), contentPadding = slim) {
                            Text(stringResource(R.string.photo_retake), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        OutlinedButton(
            onClick = {
                val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                if (free == 1) pickOne.launch(req) else pickMany.launch(req)
            },
            enabled = free > 0 && vm.shots.none { it == null },
            modifier = Modifier.padding(horizontal = 8.dp),
        ) { Text(stringResource(R.string.photo_gallery)) }
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = cancel, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.photo_cancel)) }
            Button(onClick = { onDone(vm.take()) }, enabled = vm.result().isNotEmpty() && vm.shots.none { it == null }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.photo_done))
            }
        }
    }
}

@Composable
private fun CameraPreview(onShot: (Bitmap) -> Unit, onFail: () -> Unit, canShoot: Boolean) {
    val context = LocalContext.current
    val worker = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { worker.shutdown() } }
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
                // JPEG decode and rotation run on [worker]; only the hand-off happens on the main thread.
                val main = ContextCompat.getMainExecutor(context)
                capture.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        try {
                            val bmp = image.toBitmap().let { b ->
                                val deg = image.imageInfo.rotationDegrees
                                if (deg == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
                            }
                            main.execute { onShot(bmp) }
                        } catch (e: Exception) {
                            main.execute { onFail() }
                        } finally {
                            image.close()
                        }
                    }
                    override fun onError(exception: ImageCaptureException) { main.execute { onFail() } }
                })
            },
            enabled = canShoot && camera != null,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        ) { Text(stringResource(R.string.photo_capture)) }
    }
}

private tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
