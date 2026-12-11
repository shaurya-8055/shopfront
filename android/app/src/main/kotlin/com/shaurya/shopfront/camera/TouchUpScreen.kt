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
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.shaurya.shopfront.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val WORK_SIDE = 768

/**
 * Drag to erase or restore. Edits run on a <=768 px working copy (fast); on Apply the mask is scaled back up to
 * [mask]'s size. Undo keeps the last 20 strokes.
 */
@Composable
fun TouchUpScreen(original: Bitmap, mask: ByteArray, onApply: (ByteArray) -> Unit, onCancel: () -> Unit) {
    val k = min(1f, WORK_SIDE.toFloat() / max(original.width, original.height))
    val ww = max(1, (original.width * k).roundToInt()); val wh = max(1, (original.height * k).roundToInt())
    val work = remember(original) { if (k < 1f) Bitmap.createScaledBitmap(original, ww, wh, true) else original }
    val rgb = remember(work) { IntArray(ww * wh).also { work.getPixels(it, 0, ww, 0, 0, ww, wh) } }
    val editor = remember(mask) {
        val m = if (k < 1f) MaskBitmaps.resize(mask, original.width, original.height, ww, wh) else mask
        MaskEditor(ww, wh, m)
    }
    val preview = remember(work) { Bitmap.createBitmap(ww, wh, Bitmap.Config.ARGB_8888) }
    var version by remember { mutableIntStateOf(0) }
    var erase by remember { mutableStateOf(true) }
    var brush by remember { mutableFloatStateOf(0.05f) } // fraction of the long side
    var box by remember { mutableStateOf(IntSize.Zero) }

    // Erased parts stay faintly visible so they can be restored.
    val shown = remember(version) {
        val m = editor.bytes()
        val px = IntArray(ww * wh) { i ->
            val a = 70 + (m[i].toInt() and 0xFF) * 185 / 255
            (a shl 24) or (rgb[i] and 0xFFFFFF)
        }
        preview.setPixels(px, 0, ww, 0, 0, ww, wh)
        version
    }

    // Letterbox: where the image sits inside the canvas.
    val scale = if (box.width == 0) 1f else min(box.width.toFloat() / ww, box.height.toFloat() / wh)
    val offX = (box.width - ww * scale) / 2f
    val offY = (box.height - wh * scale) / 2f
    val radius = max(1, (brush * max(ww, wh)).roundToInt())

    fun dab(p: Offset) {
        val x = ((p.x - offX) / scale).roundToInt(); val y = ((p.y - offY) / scale).roundToInt()
        if (erase) editor.erase(x, y, radius) else editor.restore(x, y, radius)
        version++
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) {
        Box(
            Modifier.weight(1f).fillMaxWidth().background(Color(0xFFE0E0E0)).onSizeChanged { box = it }
                .pointerInput(erase, radius, scale) {
                    detectDragGestures(
                        onDragStart = { editor.beginStroke(); dab(it) },
                        onDragEnd = { editor.endStroke(); version++ },
                        onDragCancel = { editor.endStroke(); version++ },
                    ) { change, _ -> change.consume(); dab(change.position) }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                shown.hashCode()
                drawImage(
                    preview.asImageBitmap(),
                    dstOffset = IntOffset(offX.roundToInt(), offY.roundToInt()),
                    dstSize = IntSize((ww * scale).roundToInt(), (wh * scale).roundToInt()),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = erase, onClick = { erase = true }, label = { Text(stringResource(R.string.photo_erase)) })
            FilterChip(selected = !erase, onClick = { erase = false }, label = { Text(stringResource(R.string.photo_restore)) })
            OutlinedButton(onClick = { editor.undo(); version++ }, enabled = version >= 0 && editor.canUndo()) { Text(stringResource(R.string.photo_undo)) }
        }
        Text(stringResource(R.string.photo_brush_size))
        Slider(value = brush, onValueChange = { brush = it }, valueRange = 0.01f..0.15f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.photo_cancel)) }
            Button(
                onClick = {
                    val m = editor.bytes()
                    onApply(if (k < 1f) MaskBitmaps.resize(m, ww, wh, original.width, original.height) else m)
                },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.photo_apply)) }
        }
    }
}
