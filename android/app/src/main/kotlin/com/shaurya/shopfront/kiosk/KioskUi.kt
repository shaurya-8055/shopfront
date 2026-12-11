package com.shaurya.shopfront.kiosk

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.runtime.collectAsState
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.IST
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.ZonedDateTime

private tailrec fun Context.activity(): Activity? =
    this as? Activity ?: (this as? ContextWrapper)?.baseContext?.activity()

/** Transparent 100 dp top-left tap target. [onTriggered] fires on the 5th tap within 3 s. */
@Composable
fun HiddenExitCorner(onTriggered: () -> Unit, modifier: Modifier = Modifier) {
    val cornerPx = with(LocalDensity.current) { 100.dp.toPx() }
    val exit = remember(cornerPx) { HiddenExit(cornerPx) }
    Box(
        modifier.size(100.dp).pointerInput(exit) {
            detectTapGestures { if (exit.onTap(it.x, it.y, SystemClock.elapsedRealtime())) onTriggered() }
        },
    )
}

/** Screen on only while the shop is open; schedules the wake-up for the next opening. */
@Composable
fun ShopHoursEffect(hours: ShopHours) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(hours.isOpen(ZonedDateTime.now(IST))) }
    LaunchedEffect(hours) {
        while (true) {
            open = hours.isOpen(ZonedDateTime.now(IST))
            delay(30_000)
        }
    }
    LaunchedEffect(hours) { WakeAlarm.schedule(context, hours) }
    DisposableEffect(open) {
        val window = context.activity()?.window
        if (open) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

/**
 * Everything the display screen needs for kiosk mode: lock task, shop-hours screen/alarm,
 * and the hidden corner that leads to PIN -> settings. Place it over the screen content.
 */
@Composable
fun KioskChrome(onResync: () -> Unit, onCheckUpdate: () -> Unit, vm: KioskViewModel = hiltViewModel()) {
    val activity = LocalContext.current.activity()
    val hours by vm.hours.collectAsState()
    var step by remember { mutableStateOf(0) } // 0 idle, 1 PIN, 2 settings
    LaunchedEffect(Unit) { activity?.let(KioskController::enter) }
    ShopHoursEffect(hours)
    HiddenExitCorner(onTriggered = { step = 1 })
    if (step == 1) PinDialog(check = vm::checkPin, onDismiss = { step = 0 }, onOk = { step = 2 })
    if (step == 2) {
        KioskSettingsScreen(
            hours = hours,
            onHours = vm::setHours,
            onResync = onResync,
            onCheckUpdate = onCheckUpdate,
            onExitKiosk = { activity?.let(KioskController::exit); step = 0 },
            onRemoveOwner = { activity?.let { KioskController.exit(it); KioskController.removeDeviceOwner(it) }; step = 0 },
            onClose = { step = 0 },
        )
    }
}

@Composable
fun PinDialog(check: (String, (Boolean) -> Unit) -> Unit, onDismiss: () -> Unit, onOk: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.kiosk_pin_title)) },
        text = {
            OutlinedTextField(
                value = pin,
                onValueChange = { v -> pin = v.filter(Char::isDigit).take(6); wrong = false },
                singleLine = true,
                isError = wrong,
                supportingText = { if (wrong) Text(stringResource(R.string.kiosk_pin_wrong)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            )
        },
        confirmButton = {
            TextButton(
                enabled = pin.length == 6,
                onClick = { check(pin) { ok -> if (ok) onOk() else { wrong = true; pin = "" } } },
                modifier = Modifier.heightIn(min = 56.dp),
            ) { Text(stringResource(R.string.kiosk_pin_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.kiosk_cancel))
            }
        },
    )
}

@Composable
fun KioskSettingsScreen(
    hours: ShopHours,
    onHours: (ShopHours) -> Unit,
    onResync: () -> Unit,
    onCheckUpdate: () -> Unit,
    onExitKiosk: () -> Unit,
    onRemoveOwner: () -> Unit,
    onClose: () -> Unit,
) {
    var picking by remember { mutableStateOf<Boolean?>(null) } // true = open, false = close
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.kiosk_settings_title), style = MaterialTheme.typography.headlineMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.kiosk_hours_label))
                OutlinedButton(onClick = { picking = true }, Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.kiosk_opens, hours.open.toString()))
                }
                OutlinedButton(onClick = { picking = false }, Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.kiosk_closes, hours.close.toString()))
                }
            }
            Button(onClick = onResync, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.kiosk_resync)) }
            Button(onClick = onCheckUpdate, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.kiosk_check_update)) }
            Button(onClick = onExitKiosk, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.kiosk_exit)) }
            OutlinedButton(onClick = onRemoveOwner, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.kiosk_remove_owner)) }
            TextButton(onClick = onClose, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.kiosk_back)) }
        }
    }
    picking?.let { isOpen ->
        TimeDialog(
            initial = if (isOpen) hours.open else hours.close,
            onDismiss = { picking = null },
            onPick = { t ->
                onHours(if (isOpen) hours.copy(open = t) else hours.copy(close = t))
                picking = null
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { TimePicker(state) },
        confirmButton = {
            TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }, Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.kiosk_pin_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.kiosk_cancel)) }
        },
    )
}
