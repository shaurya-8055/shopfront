package com.shaurya.shopfront.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.shaurya.shopfront.kiosk.KioskController
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shaurya.shopfront.R
import com.shaurya.shopfront.ui.kit.DarkStatusBarIcons
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UpdateViewModel @Inject constructor(private val checker: UpdateChecker, private val store: UpdateStore) : ViewModel() {
    /** Decided from the last feed we saw, so a Required screen survives restarts inside the 6 h window. */
    val decision: StateFlow<Decision> = store.lastFeed.map(checker::decide).stateIn(viewModelScope, SharingStarted.Eagerly, Decision.None)

    init {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (!UpdateGate.ownerCheckDue(store.lastCheckMs(), now)) return@launch
            // 429 / network failure: keep the old state and leave lastCheck alone; the next launch tries again.
            (checker.fetch() as? Fetch.Feed)?.let { store.setChecked(now, it.feed) }
        }
    }
}

/** Owner mode: an optional banner above [content], or a blocking screen when the version is no longer supported. */
@Composable
fun UpdateHost(vm: UpdateViewModel = hiltViewModel(), content: @Composable () -> Unit) {
    val decision by vm.decision.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val wm = remember { WorkManager.getInstance(ctx) }
    val infos by wm.getWorkInfosForUniqueWorkFlow(UpdateWorker.NOW).collectAsStateWithLifecycle(emptyList())
    val busy = infos.any { !it.state.isFinished }
    var tapped by remember { mutableStateOf(false) } // only show an outcome for a run started in this session
    var message by remember { mutableStateOf<Int?>(null) }
    var detail by remember { mutableStateOf<String?>(null) }

    // The install status arrives from a receiver; the confirmation is launched here, from the visible Activity.
    // repeatOnLifecycle(STARTED) means "at once if visible, otherwise on the next resume".
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            InstallEvents.latest.collect { e ->
                when (e) {
                    is InstallEvent.Confirm -> { InstallEvents.latest.value = null; ctx.startActivity(e.intent) }
                    is InstallEvent.Failed -> { InstallEvents.latest.value = null; message = R.string.update_install_failed; detail = e.message ?: "code ${e.status}" }
                    null -> Unit
                }
            }
        }
    }
    LaunchedEffect(infos, busy) {
        if (!tapped || busy) return@LaunchedEffect
        when (infos.lastOrNull()?.state) {
            WorkInfo.State.SUCCEEDED -> message = R.string.update_done
            WorkInfo.State.FAILED -> message = R.string.update_failed
            WorkInfo.State.CANCELLED -> message = R.string.update_cancelled
            else -> Unit
        }
    }

    val onUpdate = {
        message = null; detail = null; tapped = true
        // Checked here (an Activity context), never in the worker: the worker must not show UI.
        if (!KioskController.isDeviceOwner(ctx) && !ctx.packageManager.canRequestPackageInstalls()) {
            message = R.string.update_allow_unknown
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } else UpdateWorker.checkNow(ctx)
    }
    val note: @Composable () -> Unit = {
        message?.let {
            val failed = it == R.string.update_install_failed || it == R.string.update_failed
            Text(
                stringResource(it) + (detail?.let { d -> ": $d" } ?: ""),
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                color = if (failed) MaterialTheme.colorScheme.error else Color.Unspecified,
            )
        }
    }
    when (decision) {
        Decision.Required -> UpdateRequiredScreen(busy, onUpdate, note)
        Decision.Optional -> Column {
            UpdateBanner(busy, onUpdate)
            note()
            // The banner already covers the status bar: the screen below must not pad for it again.
            Box(Modifier.consumeWindowInsets(WindowInsets.statusBars)) { content() }
        }
        Decision.None -> content()
    }
}

@Composable
fun UpdateBanner(busy: Boolean, onUpdate: () -> Unit) {
    DarkStatusBarIcons() // the light banner sits behind the status bar
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            // Top and sides only: the bottom inset belongs to the screen below, not to a banner at the top.
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.update_available), Modifier.weight(1f))
            UpdateButton(busy, onUpdate)
        }
    }
}

@Composable
fun UpdateRequiredScreen(busy: Boolean, onUpdate: () -> Unit, note: @Composable () -> Unit = {}) {
    DarkStatusBarIcons()
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.update_required_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.update_required_body), Modifier.padding(vertical = 16.dp))
        UpdateButton(busy, onUpdate)
        note()
    }
}

@Composable
private fun UpdateButton(busy: Boolean, onUpdate: () -> Unit) {
    Button(onClick = onUpdate, enabled = !busy) {
        Text(stringResource(if (busy) R.string.update_downloading else R.string.update_button))
    }
}
