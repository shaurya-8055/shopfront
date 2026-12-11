package com.shaurya.shopfront.display

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shaurya.shopfront.data.db.MiscDao
import com.shaurya.shopfront.sync.AuthBlock
import com.shaurya.shopfront.sync.PullOutcome
import com.shaurya.shopfront.sync.PullSync
import com.shaurya.shopfront.sync.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface FirstSync {
    data class Running(val items: Int) : FirstSync
    data object Failed : FirstSync
    data object Unauthorized : FirstSync
    data object Done : FirstSync
}

/** First full pull after pairing (progress via PullSync's onPage, C13), then the periodic and foreground syncs. */
@HiltViewModel
class DisplaySyncViewModel @Inject constructor(
    private val pull: PullSync,
    private val misc: MiscDao,
    private val scheduler: SyncScheduler,
    private val store: DataStore<Preferences>,
    block: AuthBlock,
) : ViewModel() {
    private val _state = MutableStateFlow<FirstSync>(FirstSync.Running(0))
    val state: StateFlow<FirstSync> = _state
    val blocked: Flow<Boolean> = block.blocked

    init {
        run()
        // A background sync (loop, worker, re-sync) may succeed while the Failed screen is up: move on.
        viewModelScope.launch {
            misc.syncStateFlow().collect { if (it?.lastSuccessAt != null) _state.value = FirstSync.Done }
        }
    }

    /** Also the retry button, and the re-run after re-pairing. A tablet that has synced once is `Done` straight away (offline start). */
    fun run() {
        viewModelScope.launch {
            if (misc.syncState()?.lastSuccessAt != null) { _state.value = FirstSync.Done; return@launch }
            var items = 0
            _state.value = FirstSync.Running(0)
            val t0 = System.nanoTime()
            _state.value = when (pull.pullAll { items += it; _state.value = FirstSync.Running(items) }) {
                is PullOutcome.Ok -> {
                    val ms = (System.nanoTime() - t0) / 1_000_000
                    Log.i("FullSync", "full sync took $ms ms for $items rows") // for the README
                    store.edit { it[FULL_SYNC_MS] = ms }
                    FirstSync.Done
                }
                PullOutcome.Failed -> FirstSync.Failed
                PullOutcome.Unauthorized -> FirstSync.Unauthorized
            }
        }
    }

    fun schedulePeriodic() = scheduler.schedulePeriodic()
    fun startLoop(scope: CoroutineScope) = scheduler.startForegroundLoop(scope)
    fun resync() { viewModelScope.launch { scheduler.pullNow() } }

    private companion object { val FULL_SYNC_MS = longPreferencesKey("full_sync_millis") }
}
