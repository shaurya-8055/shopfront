package com.shaurya.shopfront.update

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shaurya.shopfront.R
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
    when (decision) {
        Decision.Required -> UpdateRequiredScreen(onUpdate = { UpdateWorker.checkNow(ctx) })
        Decision.Optional -> Column {
            UpdateBanner(onUpdate = { UpdateWorker.checkNow(ctx) })
            content()
        }
        Decision.None -> content()
    }
}

@Composable
fun UpdateBanner(onUpdate: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.update_available), Modifier.weight(1f))
            UpdateButton(onUpdate)
        }
    }
}

@Composable
fun UpdateRequiredScreen(onUpdate: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.update_required_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.update_required_body), Modifier.padding(vertical = 16.dp))
        UpdateButton(onUpdate)
    }
}

@Composable
private fun UpdateButton(onUpdate: () -> Unit) {
    var started by remember { mutableStateOf(false) }
    Button(onClick = { started = true; onUpdate() }, enabled = !started) {
        Text(stringResource(if (started) R.string.update_downloading else R.string.update_button))
    }
}
