package com.shaurya.shopfront.owner.admin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.shaurya.shopfront.R
import com.shaurya.shopfront.camera.EncodedImage
import com.shaurya.shopfront.camera.WebpEncoder
import com.shaurya.shopfront.camera.decodeGalleryImage
import com.shaurya.shopfront.core.photoModel
import com.shaurya.shopfront.data.db.CatalogDao
import com.shaurya.shopfront.data.db.FtsQuery
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.BannerDto
import com.shaurya.shopfront.data.net.CreateBannerBody
import com.shaurya.shopfront.data.net.call
import com.shaurya.shopfront.data.net.patchOf
import com.shaurya.shopfront.display.title
import com.shaurya.shopfront.display.isHindi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Provider
import kotlin.math.ceil
import kotlin.math.floor

private const val MAX_TITLE = 80
/** Gallery pictures decode to at most this long side (Review Focus 5: a 4000×12000 screenshot must not run out of memory). */
private const val MAX_DECODE = 4096

/**
 * Adds a poster ([load] with null) or edits one. A new poster's picture is framed with [crop] and rendered at save;
 * editing changes the title, link and on/off only (a new picture means a new poster).
 */
@HiltViewModel
class PosterEditViewModel @Inject constructor(private val api: Api, private val dao: Provider<CatalogDao>) : ViewModel() {
    var bannerId: String? = null; private set
    private var original by mutableStateOf<BannerDto?>(null)
    private var started = false

    /** The picked picture (create only), long side ≤ 4096. Only one is held: picking another drops it first. */
    var source by mutableStateOf<Bitmap?>(null); private set
    var crop by mutableStateOf(CropState()); private set
    var decoding by mutableStateOf(false); private set
    var unreadable by mutableStateOf(false); private set
    var tooLarge by mutableStateOf(false); private set

    var title by mutableStateOf(""); private set
    var linkKind by mutableStateOf("NONE"); private set
    var linkId by mutableStateOf<String?>(null); private set
    var linkLabel by mutableStateOf<String?>(null); private set
    var active by mutableStateOf(true); private set
    var query by mutableStateOf("")

    var error by mutableStateOf<AdminErr?>(null); private set
    var busy by mutableStateOf(false); private set
    var saved by mutableStateOf(false); private set
    var askDiscard by mutableStateOf(false); private set
    var closed by mutableStateOf(false); private set
    private val keys = IntentKeys()
    private var decodeJob: Job? = null

    val isEdit get() = bannerId != null
    val originalSha get() = original?.sha
    /** Edit mode waits for the poster to load before it shows the form. */
    val ready get() = !isEdit || original != null
    val linkReady get() = linkKind == "NONE" || linkId != null
    val dirty: Boolean get() = original?.let { o ->
        title.trim() != o.title || linkChanged(o) || active != o.active
    } ?: (source != null || title.isNotBlank() || linkKind != "NONE")

    private fun linkChanged(o: BannerDto) = linkKind != o.linkKind || (linkKind != "NONE" && linkId != o.linkId)

    val categories by lazy { dao.get().categories(false) }
    fun products(q: String) = FtsQuery.from(q)?.let { dao.get().search(it, false) } ?: flowOf(emptyList())

    fun load(id: String?) {
        if (started) return // the screen calls this again after rotation; edits in progress stay
        started = true
        bannerId = id
        if (id != null) fetch(id)
    }

    private fun fetch(id: String) {
        viewModelScope.launch {
            val r = call { api.banners() }
            error = r.err()
            if (r !is ApiResult.Ok) return@launch
            val b = r.value.firstOrNull { it.id == id } ?: run { error = AdminErr.Server(404, "not_found"); return@launch }
            title = b.title; linkKind = b.linkKind; linkId = b.linkId; linkLabel = b.linkLabel; active = b.active
            original = b
        }
    }

    fun pickImage(decode: suspend () -> Bitmap) {
        source = null // let the old picture go before the new one decodes
        unreadable = false; tooLarge = false; decoding = true
        decodeJob?.cancel()
        decodeJob = viewModelScope.launch {
            try {
                val b = decode()
                crop = CropState()
                source = b
            } catch (e: CancellationException) {
                throw e // a newer pick or release() took over; it owns [decoding]
            } catch (e: Exception) {
                unreadable = true
            } catch (e: OutOfMemoryError) {
                unreadable = true
            }
            decoding = false
        }
    }

    fun moveCrop(c: CropState) { source?.let { crop = PosterCrop.clamp(c, it.width, it.height) } }
    fun fit() { source?.let { moveCrop(CropState(PosterCrop.fitScale(it.width, it.height))) } }
    fun fill() = moveCrop(CropState())

    fun editTitle(t: String) { title = t.take(MAX_TITLE) }
    fun switchActive(on: Boolean) { active = on }

    /** NONE, CATEGORY or PRODUCT. Switching kind forgets the chosen item. */
    fun setKind(k: String) {
        if (k == linkKind) return
        linkKind = k; linkId = null; linkLabel = null
    }

    fun linkCategory(id: String, name: String) { linkKind = "CATEGORY"; linkId = id; linkLabel = name }
    fun linkProduct(id: String, name: String) { linkKind = "PRODUCT"; linkId = id; linkLabel = name }

    /** Back waits while a save is running: closing would not stop it, so a discarded poster could still appear. */
    fun back() {
        if (busy) return
        if (dirty) askDiscard = true else close()
    }

    fun keepEditing() { askDiscard = false }
    fun discard() { if (!busy) { askDiscard = false; close() } }

    private fun close() { release(); closed = true }

    /**
     * Drops the picture (up to 4096×4096, ~67 MB). The view model outlives the screen in the activity's store
     * (its key is unique per visit), so this runs when the screen closes, saves, or leaves composition.
     */
    fun release() {
        decodeJob?.cancel()
        decoding = false
        source = null
    }

    /** Retry after an error: reload an edit that never loaded, else save again. */
    fun retry(render: suspend () -> EncodedImage?) { val id = bannerId; if (id != null && original == null) fetch(id) else save(render) }

    /** [render] gives the framed picture as WebP (null: over 2 MB even at quality 60); only a new poster calls it. */
    fun save(render: suspend () -> EncodedImage?) {
        if (busy || !linkReady) return
        busy = true; error = null; tooLarge = false
        viewModelScope.launch {
            try {
                val o = original
                if (o == null) create(render) else patch(o)
            } finally {
                busy = false
            }
        }
    }

    private suspend fun create(render: suspend () -> EncodedImage?) {
        // Review Focus 5: running out of memory or a failed encode says "Image too large" instead of crashing.
        val img = try {
            render()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        } ?: run { tooLarge = true; return }
        val bytes = img.bytes
        val sha = img.sha256
        val media = "media|$sha"
        val up = call { api.putMedia(sha, keys.keyFor(media), bytes.toRequestBody("image/webp".toMediaType())) }
        if (up !is ApiResult.Network) keys.done(media)
        error = up.err()
        if (up !is ApiResult.Ok) return
        val body = CreateBannerBody(sha, title.trim(), linkKind, linkId.takeIf { linkKind != "NONE" })
        send(body.toString()) { api.createBanner(it, body) }
    }

    private suspend fun patch(o: BannerDto) {
        val fields = buildList {
            if (title.trim() != o.title) add("title" to title.trim())
            if (linkChanged(o)) {
                // The server ignores a bare link_id:null; NONE is how a link is cleared.
                add("link_kind" to linkKind)
                if (linkKind != "NONE") add("link_id" to linkId)
            }
            if (active != o.active) add("active" to active)
        }
        if (fields.isEmpty()) { release(); saved = true; return }
        val body = patchOf(*fields.toTypedArray())
        send("${o.id}|$body") { api.patchBanner(o.id, it, body) }
    }

    /** The key is kept only after a network failure; any server answer (a 409 is stored under its key) drops it. */
    private suspend fun send(intent: String, request: suspend (String) -> retrofit2.Response<BannerDto>) {
        keys.dropOthers(intent)
        val r = call { request(keys.keyFor(intent)) }
        if (r !is ApiResult.Network) keys.done(intent)
        error = r.err()
        if (r is ApiResult.Ok) { release(); saved = true }
    }
}

/**
 * Draws what the frame shows onto a white 1200×600 picture and encodes it as WebP at quality 80, then 70, then 60,
 * with its sha256; null when it is still over 2 MB. Call off the main thread.
 */
fun renderPoster(src: Bitmap, crop: CropState): EncodedImage? {
    val r = PosterCrop.srcRect(crop, src.width, src.height)
    val k = PosterCrop.OUT_W / r.width
    val v = r.intersect(Rect(0f, 0f, src.width.toFloat(), src.height.toFloat()))
    val out = createBitmap(PosterCrop.OUT_W, PosterCrop.OUT_H)
    try {
        val canvas = Canvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)
        if (v.width > 0 && v.height > 0) {
            val s = android.graphics.Rect(floor(v.left).toInt(), floor(v.top).toInt(), ceil(v.right).toInt(), ceil(v.bottom).toInt())
            val d = RectF((s.left - r.left) * k, (s.top - r.top) * k, (s.right - r.left) * k, (s.bottom - r.top) * k)
            // ponytail: one bilinear pass; a 4096 px source shrunk 3× can shimmer on fine text. Downscale in halves if it shows.
            canvas.drawBitmap(src, s, d, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        for (q in listOf(80, 70, 60)) WebpEncoder.encode(out, q).let {
            if (it.size <= WebpEncoder.MAX_BYTES) return EncodedImage(PosterCrop.OUT_W, it, WebpEncoder.sha256Hex(it))
        }
        return null
    } finally {
        out.recycle()
    }
}

@Composable
fun PosterEditScreen(vm: PosterEditViewModel, bannerId: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(bannerId) { vm.load(bannerId) }
    LaunchedEffect(vm.saved, vm.closed) { if (vm.saved || vm.closed) onClose() }
    BackHandler { vm.back() }
    if (vm.askDiscard) AlertDialog(
        onDismissRequest = vm::keepEditing,
        title = { Text(stringResource(R.string.owner_discard_q)) },
        confirmButton = { Button(onClick = vm::discard, enabled = !vm.busy) { Text(stringResource(R.string.owner_discard)) } },
        dismissButton = { TextButton(onClick = vm::keepEditing) { Text(stringResource(R.string.owner_keep_editing)) } },
    )
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.pickImage { decodeGalleryImage(context, uri, MAX_DECODE) }
    }
    val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val render: suspend () -> EncodedImage? = { vm.source?.let { b -> withContext(Dispatchers.Default) { renderPoster(b, vm.crop) } } }
    // Leaving the screen frees the picture; a rotation keeps it (the view model and its edits survive that).
    val activity = LocalActivity.current
    DisposableEffect(vm) { onDispose { if (activity?.isChangingConfigurations != true) vm.release() } }

    AdminScaffold(stringResource(if (bannerId == null) R.string.admin_poster_new else R.string.admin_poster_edit), vm::back) {
        vm.error?.let { AdminErrorBox(it) { vm.retry(render) } }
        if (!vm.ready) {
            if (vm.error == null) Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@AdminScaffold
        }
        val hindi = isHindi()
        val cats by remember { vm.categories }.collectAsStateWithLifecycle(emptyList())
        val found by remember(vm.query) { vm.products(vm.query) }.collectAsStateWithLifecycle(emptyList())
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { if (vm.isEdit) ExistingImage(vm) else Picker(vm, choose) }
            item {
                OutlinedTextField(
                    vm.title, vm::editTitle, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.admin_poster_title)) },
                    supportingText = { Text(stringResource(R.string.admin_poster_title_count, vm.title.length, MAX_TITLE)) },
                )
            }
            if (vm.isEdit) item {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(vm.active, role = Role.Switch, onValueChange = vm::switchActive),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Switch(vm.active, null)
                    Text(stringResource(R.string.admin_poster_show))
                }
            }
            item { Column {
                Text(stringResource(R.string.admin_poster_link), style = MaterialTheme.typography.titleSmall)
                val kinds = listOf("NONE" to R.string.admin_poster_no_link, "CATEGORY" to R.string.admin_poster_link_category, "PRODUCT" to R.string.admin_poster_link_product)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    kinds.forEachIndexed { i, (k, label) ->
                        SegmentedButton(vm.linkKind == k, { vm.setKind(k) }, SegmentedButtonDefaults.itemShape(i, kinds.size)) { Text(stringResource(label)) }
                    }
                }
                vm.linkLabel?.let { Text(stringResource(R.string.admin_poster_opens, it), Modifier.padding(top = 8.dp)) }
            } }
            when (vm.linkKind) {
                "CATEGORY" -> items(cats, key = { it.id }) { c ->
                    val name = c.title(hindi)
                    Choice(name, vm.linkId == c.id) { vm.linkCategory(c.id, name) }
                }
                "PRODUCT" -> {
                    item {
                        OutlinedTextField(vm.query, { vm.query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.admin_poster_search)) })
                    }
                    items(found.take(30), key = { it.product.id }) { p ->
                        val name = p.product.title(hindi)
                        Choice(name, vm.linkId == p.product.id) { vm.linkProduct(p.product.id, name) }
                    }
                }
            }
            item {
                Button(
                    onClick = { vm.save(render) },
                    enabled = !vm.busy && vm.linkReady && (vm.isEdit || vm.source != null),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.owner_save)) }
            }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(selected, null)
        Text(label)
    }
}

@Composable
private fun ExistingImage(vm: PosterEditViewModel) {
    val sha = vm.originalSha
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val desc = vm.title.ifBlank { stringResource(R.string.admin_poster_image) }
        if (sha != null) AsyncImage(photoModel(LocalContext.current, sha), desc, Modifier.fillMaxWidth().aspectRatio(2f).clip(RoundedCornerShape(8.dp)))
        Text(stringResource(R.string.admin_poster_new_image_note), style = MaterialTheme.typography.bodySmall)
    }
}

/** The 2:1 frame: pinch to zoom, drag to move; Fit and Fill do the same without gestures. */
@Composable
private fun Picker(vm: PosterEditViewModel, choose: () -> Unit) {
    val frameDesc = stringResource(R.string.admin_poster_frame_desc)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val src = vm.source
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f).clip(RoundedCornerShape(8.dp)).background(Color.White)
                .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            when {
                src != null -> Frame(vm, src, frameDesc)
                vm.decoding -> CircularProgressIndicator()
                else -> OutlinedButton(onClick = choose) { Text(stringResource(R.string.admin_poster_pick)) }
            }
        }
        Text(stringResource(R.string.admin_poster_hint), style = MaterialTheme.typography.bodySmall)
        if (vm.unreadable) Text(stringResource(R.string.photo_error), color = MaterialTheme.colorScheme.error)
        if (vm.tooLarge) Text(stringResource(R.string.admin_poster_too_large), color = MaterialTheme.colorScheme.error)
        if (src != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = vm::fit) { Text(stringResource(R.string.admin_poster_fit)) }
            OutlinedButton(onClick = vm::fill) { Text(stringResource(R.string.admin_poster_fill)) }
            TextButton(onClick = choose) { Text(stringResource(R.string.admin_poster_change)) }
        }
    }
}

@Composable
private fun Frame(vm: PosterEditViewModel, src: Bitmap, desc: String) {
    val image = remember(src) { src.asImageBitmap() }
    val crop by rememberUpdatedState(vm.crop)
    Canvas(
        Modifier.fillMaxSize().clipToBounds().semantics { contentDescription = desc }
            .pointerInput(src) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val u = PosterCrop.OUT_W / size.width.toFloat() // output pixels per screen pixel
                    val c = crop
                    val next = PosterCrop.clamp(c.copy(scale = c.scale * zoom), src.width, src.height)
                    val z = next.scale / c.scale // zoom about the fingers, as far as the clamp allowed
                    val cx = (centroid.x - size.width / 2f) * u
                    val cy = (centroid.y - size.height / 2f) * u
                    vm.moveCrop(CropState(next.scale, (c.offsetX - cx) * z + cx + pan.x * u, (c.offsetY - cy) * z + cy + pan.y * u))
                }
            },
    ) {
        val r = PosterCrop.srcRect(vm.crop, src.width, src.height)
        val k = size.width / r.width // screen pixels per source pixel
        drawImage(
            image,
            dstOffset = IntOffset((-r.left * k).toInt(), (-r.top * k).toInt()),
            dstSize = IntSize((src.width * k).toInt().coerceAtLeast(1), (src.height * k).toInt().coerceAtLeast(1)),
            filterQuality = FilterQuality.Medium,
        )
    }
}
