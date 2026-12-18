package com.shaurya.shopfront.owner.admin

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.shaurya.shopfront.R
import com.shaurya.shopfront.ui.kit.EmptyOrLoading
import com.shaurya.shopfront.core.formatWhen
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.DeviceDto
import com.shaurya.shopfront.data.net.PairingBody
import com.shaurya.shopfront.data.net.PairingCodeDto
import com.shaurya.shopfront.data.net.call
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

@HiltViewModel
class DevicesViewModel @Inject constructor(private val api: Api) : ViewModel() {
    var name by mutableStateOf(""); private set
    // The PIN lives only in this view model's memory (never persisted) and is cleared once the code is made.
    var pin by mutableStateOf(""); private set
    var pin2 by mutableStateOf(""); private set
    var code by mutableStateOf<PairingCodeDto?>(null); private set
    var devices by mutableStateOf<List<DeviceDto>?>(null); private set
    var error by mutableStateOf<AdminErr?>(null); private set
    /** True while a code is being made: the button waits, so repeated taps send one request. */
    var busy by mutableStateOf(false); private set
    private val keys = IntentKeys()
    private var last: (() -> Unit)? = null

    val mismatch get() = pin2.isNotEmpty() && pin != pin2
    val canMake get() = name.isNotBlank() && name.length <= 60 && pin.length == 6 && pin == pin2

    fun onName(v: String) { name = v.take(60) }
    fun onPin(v: String) { pin = v.filter(Char::isDigit).take(6) }
    fun onPin2(v: String) { pin2 = v.filter(Char::isDigit).take(6) }

    fun load() {
        last = ::load
        viewModelScope.launch {
            val r = call { api.devices() }
            error = r.err()
            if (r is ApiResult.Ok) devices = r.value
        }
    }

    fun retry() { last?.invoke() }

    fun makeCode() {
        if (!canMake || busy) return
        last = ::makeCode
        val intent = "pair|$name|$pin" // editing the name or PIN is a new intent, so a new key
        busy = true
        viewModelScope.launch {
            val r = try { call { api.createPairingCode(keys.keyFor(intent), PairingBody(name.trim(), pin)) } } finally { busy = false }
            error = r.err()
            if (r !is ApiResult.Network) keys.done(intent)
            if (r is ApiResult.Ok) { code = r.value; pin = ""; pin2 = "" }
        }
    }

    fun newCode() { code = null; name = "" }

    fun revoke(id: String) {
        last = { revoke(id) }
        val intent = "revoke|$id"
        viewModelScope.launch {
            val r = call { api.revokeDevice(id, keys.keyFor(intent)) }
            error = r.err()
            if (r !is ApiResult.Network) keys.done(intent)
            if (r is ApiResult.Ok) load()
        }
    }
}

fun qrBitmap(text: String, size: Int = 512): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val px = IntArray(size * size) { if (m[it % size, it / size]) Color.BLACK else Color.WHITE }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

@Composable
fun DevicesScreen(vm: DevicesViewModel, onBack: () -> Unit) {
    LaunchedEffect(Unit) { vm.load() }
    var confirming by remember { mutableStateOf<DeviceDto?>(null) }
    confirming?.let { d ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(stringResource(R.string.admin_pair_revoke_q, d.name)) },
            confirmButton = { Button(onClick = { vm.revoke(d.id); confirming = null }) { Text(stringResource(R.string.admin_pair_revoke)) } },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text(stringResource(R.string.admin_cancel)) } },
        )
    }
    AdminScaffold(stringResource(R.string.admin_devices), onBack) {
        LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { vm.error?.let { AdminErrorBox(it, vm::retry) } }
            item {
                val c = vm.code
                if (c == null) PairForm(vm) else PairCode(c, vm::newCode)
            }
            item { Text(stringResource(R.string.admin_pair_devices), style = MaterialTheme.typography.titleMedium) }
            val devices = vm.devices
            if (devices.isNullOrEmpty() && vm.error == null) item {
                EmptyOrLoading(loading = devices == null, emptyText = stringResource(R.string.admin_pair_none))
            }
            items(devices.orEmpty(), key = { it.id }) { d ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(d.name)
                        Text(
                            if (d.revokedAt != null) stringResource(R.string.admin_pair_revoked)
                            else d.lastSeenAt?.let { stringResource(R.string.admin_pair_seen, formatWhen(it)) } ?: stringResource(R.string.admin_pair_never),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (d.revokedAt == null) OutlinedButton(onClick = { confirming = d }) { Text(stringResource(R.string.admin_pair_revoke)) }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun PairForm(vm: DevicesViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.admin_pair_title), style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(vm.name, vm::onName, label = { Text(stringResource(R.string.admin_pair_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val num = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
        OutlinedTextField(vm.pin, vm::onPin, label = { Text(stringResource(R.string.admin_pair_pin)) }, singleLine = true,
            keyboardOptions = num, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(vm.pin2, vm::onPin2, label = { Text(stringResource(R.string.admin_pair_pin2)) }, singleLine = true,
            keyboardOptions = num, visualTransformation = PasswordVisualTransformation(), isError = vm.mismatch,
            supportingText = { if (vm.mismatch) Text(stringResource(R.string.admin_pair_mismatch)) }, modifier = Modifier.fillMaxWidth())
        Button(onClick = vm::makeCode, enabled = vm.canMake && !vm.busy) {
            if (vm.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.admin_pair_make))
        }
    }
}

@Composable
private fun PairCode(c: PairingCodeDto, onNew: () -> Unit) {
    var left by remember(c) { mutableLongStateOf(secondsLeft(c.expiresAt, Instant.now())) }
    LaunchedEffect(c) { while (left > 0) { delay(1000); left = secondsLeft(c.expiresAt, Instant.now()) } }
    val bmp = remember(c) { qrBitmap(c.qrPayload).asImageBitmap() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (left > 0) {
            // Sharp module edges (no smoothing) scan more reliably on the tablet's camera.
            Image(bmp, stringResource(R.string.admin_pair_qr_desc), Modifier.size(280.dp), filterQuality = FilterQuality.None)
            Text(stringResource(R.string.admin_pair_scan, mmss(left)))
        } else {
            Text(stringResource(R.string.admin_pair_expired), color = MaterialTheme.colorScheme.error)
        }
        OutlinedButton(onClick = onNew) { Text(stringResource(R.string.admin_pair_make)) }
    }
}
