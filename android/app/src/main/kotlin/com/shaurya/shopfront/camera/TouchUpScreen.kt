package com.shaurya.shopfront.camera

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.shaurya.shopfront.R
import com.shaurya.shopfront.ui.theme.Brand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val WORK_SIDE = 768

private class Work(
    val ww: Int, val wh: Int, val rgb: IntArray, val lowOrig: ByteArray, val editor: MaskEditor,
    val preview: Bitmap, val px: IntArray,
) {
    /** Rebuild the display pixels of one rectangle (erased parts stay faintly visible so they can be restored). */
    fun refresh(x0: Int, y0: Int, x1: Int, y1: Int) {
        val l = x0.coerceIn(0, ww - 1); val t = y0.coerceIn(0, wh - 1)
        val r = x1.coerceIn(0, ww - 1); val b = y1.coerceIn(0, wh - 1)
        for (y in t..b) for (x in l..r) {
            val i = y * ww + x
            px[i] = ((70 + editor.alphaAt(i) * 185 / 255) shl 24) or (rgb[i] and 0xFFFFFF)
        }
        preview.setPixels(px, t * ww + l, ww, l, t, r - l + 1, b - t + 1)
    }
}

/**
 * Drag to erase or restore. Edits run on a <=768 px working copy (fast); on Apply only the edited areas are scaled
 * back up to [mask]'s size, so untouched edges stay sharp. Undo keeps the last 20 strokes. Heavy work runs off the main thread.
 */
@Composable
fun TouchUpScreen(original: Bitmap, mask: ByteArray, onApply: (ByteArray) -> Unit, onCancel: () -> Unit) {
    val k = min(1f, WORK_SIDE.toFloat() / max(original.width, original.height))
    val ww = max(1, (original.width * k).roundToInt()); val wh = max(1, (original.height * k).roundToInt())
    var work by remember(original, mask) { mutableStateOf<Work?>(null) }
    LaunchedEffect(original, mask) {
        work = withContext(Dispatchers.Default) {
            val small = if (k < 1f) Bitmap.createScaledBitmap(original, ww, wh, true) else original
            val rgb = IntArray(ww * wh).also { small.getPixels(it, 0, ww, 0, 0, ww, wh) }
            if (small !== original) small.recycle()
            val low = if (k < 1f) MaskBitmaps.resize(mask, original.width, original.height, ww, wh) else mask
            Work(ww, wh, rgb, low, MaskEditor(ww, wh, low), Bitmap.createBitmap(ww, wh, Bitmap.Config.ARGB_8888), IntArray(ww * wh))
                .also { it.refresh(0, 0, ww - 1, wh - 1) }
        }
    }
    val w = work
    if (w == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val scope = rememberCoroutineScope()
    var redraw by remember { mutableIntStateOf(0) }
    var erase by remember { mutableStateOf(true) }
    var brush by remember { mutableFloatStateOf(0.05f) } // fraction of the long side
    var box by remember { mutableStateOf(IntSize.Zero) }
    var applying by remember { mutableStateOf(false) }

    // Letterbox: where the image sits inside the canvas.
    val scale = if (box.width == 0) 1f else min(box.width.toFloat() / ww, box.height.toFloat() / wh)
    val offX = (box.width - ww * scale) / 2f
    val offY = (box.height - wh * scale) / 2f
    val radius = max(1, (brush * max(ww, wh)).roundToInt())

    fun dab(p: Offset) {
        val x = ((p.x - offX) / scale).roundToInt(); val y = ((p.y - offY) / scale).roundToInt()
        if (erase) w.editor.erase(x, y, radius) else w.editor.restore(x, y, radius)
        w.refresh(x - radius, y - radius, x + radius, y + radius)
        redraw++
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) {
        Box(
            Modifier.weight(1f).fillMaxWidth().background(Brand.Line).onSizeChanged { box = it }
                .pointerInput(erase, radius, scale) {
                    detectDragGestures(
                        onDragStart = { w.editor.beginStroke(); dab(it) },
                        onDragEnd = { w.editor.endStroke(); redraw++ },
                        onDragCancel = { w.editor.endStroke(); redraw++ },
                    ) { change, _ -> change.consume(); dab(change.position) }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                redraw.hashCode() // read the counter in the draw phase so a stroke only redraws
                drawImage(
                    w.preview.asImageBitmap(),
                    dstOffset = IntOffset(offX.roundToInt(), offY.roundToInt()),
                    dstSize = IntSize((ww * scale).roundToInt(), (wh * scale).roundToInt()),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = erase, onClick = { erase = true }, label = { Text(stringResource(R.string.photo_erase)) })
            FilterChip(selected = !erase, onClick = { erase = false }, label = { Text(stringResource(R.string.photo_restore)) })
            OutlinedButton(
                onClick = { if (w.editor.undo()) { w.refresh(0, 0, ww - 1, wh - 1); redraw++ } },
                enabled = redraw >= 0 && w.editor.canUndo(),
            ) { Text(stringResource(R.string.photo_undo)) }
        }
        val brushLabel = stringResource(R.string.photo_brush_size)
        Text(brushLabel)
        Slider(value = brush, onValueChange = { brush = it }, valueRange = 0.01f..0.15f, modifier = Modifier.semantics { contentDescription = brushLabel })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.photo_cancel)) }
            Button(
                enabled = !applying,
                onClick = {
                    applying = true
                    scope.launch {
                        val out = withContext(Dispatchers.Default) {
                            val edited = w.editor.bytes()
                            if (k < 1f) MaskBitmaps.mergeEdited(mask, original.width, original.height, w.lowOrig, edited, ww, wh) else edited
                        }
                        onApply(out)
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                if (applying) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.photo_apply))
            }
        }
    }
}
