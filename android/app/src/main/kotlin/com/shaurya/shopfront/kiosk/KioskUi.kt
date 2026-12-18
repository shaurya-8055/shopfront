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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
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
import com.shaurya.shopfront.ui.kit.DarkStatusBarIcons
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
    LaunchedEffect(hours, open) { WakeAlarm.schedule(context, hours) }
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
 * Never locks while there is no PIN (unpaired) or after "Exit kiosk" (persisted).
 */
@Composable
fun KioskChrome(
    onResync: () -> Unit,
    onCheckUpdate: () -> Unit,
    onRepair: (() -> Unit)? = null,
    vm: KioskViewModel = hiltViewModel(),
) {
    val activity = LocalContext.current.activity()
    val hours by vm.hours.collectAsState()
    val paired by vm.paired.collectAsState()
    val exited by vm.exited.collectAsState()
    var step by remember { mutableIntStateOf(0) } // 0 idle, 1 PIN, 2 settings
    LaunchedEffect(paired, exited) {
        if (paired == true && exited == false) activity?.let(KioskController::enter)
    }
    ShopHoursEffect(hours)
    if (paired == false) {
        Box(Modifier.fillMaxWidth().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.kiosk_not_paired), Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            }
        }
    }
    HiddenExitCorner(onTriggered = { step = 1 })
    if (step == 1) {
        PinDialog(check = vm::checkPin, lockedSeconds = vm::lockedSeconds, onDismiss = { step = 0 }, onOk = { step = 2 })
    }
    if (step == 2) {
        KioskSettingsScreen(
            hours = hours,
            onHours = vm::setHours,
            onResync = onResync,
            onCheckUpdate = onCheckUpdate,
            onRepair = onRepair?.let { r -> { step = 0; r() } },
            isDeviceOwner = activity?.let(KioskController::isDeviceOwner) == true,
            onEnterKiosk = {
                vm.setExited(false)
                if (paired == true) activity?.let(KioskController::enter)
                step = 0
            },
            onExitKiosk = { activity?.let(KioskController::exit); vm.setExited(true); step = 0 },
            onRemoveOwner = {
                activity?.let { KioskController.exit(it); KioskController.removeDeviceOwner(it) }
                vm.setExited(true)
                step = 0
            },
            onClose = { step = 0 },
        )
    }
}

@Composable
fun PinDialog(
    check: (String, (Boolean) -> Unit) -> Unit,
    lockedSeconds: () -> Int,
    onDismiss: () -> Unit,
    onOk: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var wait by remember { mutableIntStateOf(lockedSeconds()) }
    LaunchedEffect(wait) {
        if (wait > 0) {
            delay(1000)
            wait = lockedSeconds()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.kiosk_pin_title)) },
        text = {
            OutlinedTextField(
                value = pin,
                onValueChange = { v -> pin = v.filter(Char::isDigit).take(6); wrong = false },
                singleLine = true,
                isError = wrong || wait > 0,
                supportingText = {
                    if (wait > 0) Text(stringResource(R.string.kiosk_pin_locked, wait))
                    else if (wrong) Text(stringResource(R.string.kiosk_pin_wrong))
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            )
        },
        confirmButton = {
            TextButton(
                enabled = pin.length == 6 && !checking && wait == 0,
                onClick = {
                    checking = true
                    check(pin) { ok ->
                        checking = false
                        if (ok) onOk() else { wrong = true; pin = ""; wait = lockedSeconds() }
                    }
                },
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
    onRepair: (() -> Unit)? = null,
    isDeviceOwner: Boolean,
    onEnterKiosk: () -> Unit,
    onExitKiosk: () -> Unit,
    onRemoveOwner: () -> Unit,
    onClose: () -> Unit,
) {
    var picking by remember { mutableStateOf<Boolean?>(null) } // true = open, false = close
    var confirmRemove by remember { mutableStateOf(false) }
    var touches by remember { mutableIntStateOf(0) }
    LaunchedEffect(touches) { // close after 60 s without a touch
        delay(60_000)
        onClose()
    }
    DarkStatusBarIcons()
    Surface(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    touches++
                }
            }
        },
    ) {
        // Scrolls: eight buttons do not fit an 8-inch tablet in landscape, least of all at a large font scale.
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
            if (isDeviceOwner) {
                Button(onClick = onCheckUpdate, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.kiosk_check_update)) }
            } else {
                Text(stringResource(R.string.update_needs_device_owner))
            }
            if (onRepair != null) {
                OutlinedButton(onClick = onRepair, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.kiosk_repair)) }
            }
            Button(onClick = onEnterKiosk, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.kiosk_enter)) }
            OutlinedButton(onClick = onExitKiosk, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.kiosk_exit)) }
            OutlinedButton(onClick = { confirmRemove = true }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.kiosk_remove_owner)) }
            TextButton(onClick = onClose, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.kiosk_back)) }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.kiosk_remove_title)) },
            text = { Text(stringResource(R.string.kiosk_remove_body)) },
            confirmButton = {
                TextButton(onClick = { confirmRemove = false; onRemoveOwner() }, Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.kiosk_remove_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }, Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.kiosk_cancel))
                }
            },
        )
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
