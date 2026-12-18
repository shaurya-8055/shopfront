package com.shaurya.shopfront.display

import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.shaurya.shopfront.ui.kit.BrandHeader
import com.shaurya.shopfront.ui.theme.Brand
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.shaurya.shopfront.R
import com.shaurya.shopfront.kiosk.KioskChrome
import com.shaurya.shopfront.update.UpdateWorker

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun DisplayGraph(sync: DisplaySyncViewModel = hiltViewModel(), vm: DisplayViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    val activity = LocalActivity.current
    var repairing by rememberSaveable { mutableStateOf(false) }
    val state by sync.state.collectAsStateWithLifecycle()
    val blocked by sync.blocked.collectAsStateWithLifecycle(false)

    LaunchedEffect(Unit) {
        UpdateWorker.scheduleNightly(ctx) // T14: nightly self-update (device owner only, see UpdateWorker)
        sync.schedulePeriodic()
        TapUploadWorker.schedule(ctx)
    }
    if (state == FirstSync.Done) {
        val owner = LocalLifecycleOwner.current
        LaunchedEffect(owner) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { sync.startLoop(this) } // 2-min pull while visible
        }
    }

    // testTagsAsResourceId: lets UiAutomator (macrobenchmarks, profile generator) find the grid/tile/detail test tags.
    Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
        when (val s = state) {
            is FirstSync.Running -> StatusScreen {
                Text(stringResource(R.string.display_sync_title), style = MaterialTheme.typography.headlineMedium)
                // No total is known (C13): an indeterminate bar and a running count.
                LinearProgressIndicator(Modifier.padding(vertical = 8.dp))
                Text(stringResource(R.string.display_sync_count, s.items), style = MaterialTheme.typography.titleMedium)
            }
            FirstSync.Failed, FirstSync.Unauthorized -> StatusScreen {
                val dead = s == FirstSync.Unauthorized
                Text(
                    stringResource(if (dead) R.string.display_disconnected else R.string.display_sync_failed),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (dead) Button({ repairing = true }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.display_pair_again)) }
                else Button(sync::run, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.display_sync_retry)) }
            }
            FirstSync.Done -> DisplayNav(
                vm = vm,
                now = System::currentTimeMillis,
                elapsed = SystemClock::elapsedRealtime,
                onToggleLanguage = { activity?.let(AppLocale::toggle) },
                disconnected = blocked,
            )
        }
        if (repairing) PairScreen(onCancel = { repairing = false }, onPaired = { repairing = false; sync.run() })
        // Always last: the hidden corner, PIN and settings sit above everything, including the pairing screen.
        KioskChrome(onResync = sync::resync, onCheckUpdate = { UpdateWorker.checkNow(ctx) }, onRepair = { repairing = true })
    }
}

@Composable
private fun StatusScreen(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BrandHeader()
            Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(32.dp), contentAlignment = Alignment.Center) {
                Surface(shape = MaterialTheme.shapes.medium, color = Color.White, border = BorderStroke(1.dp, Brand.Line)) {
                    Column(
                        Modifier.padding(32.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) { content() }
                }
            }
        }
    }
}
