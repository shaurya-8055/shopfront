package com.shaurya.shopfront.kiosk

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shaurya.shopfront.data.CredentialStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class KioskViewModel @Inject constructor(
    private val prefs: ShopHoursStore,
    private val creds: CredentialStore,
) : ViewModel() {
    private val lockout = PinLockout()

    val hours: StateFlow<ShopHours> = prefs.hours.stateIn(viewModelScope, SharingStarted.Eagerly, ShopHours())

    /** null until loaded. */
    val exited: StateFlow<Boolean?> = prefs.exited.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** null until loaded; false means there is no PIN, so the kiosk must not lock. */
    val paired: StateFlow<Boolean?> =
        creds.state.map { c -> c?.let { it.pinHash != null } }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setHours(h: ShopHours) { viewModelScope.launch { prefs.setHours(h) } }

    fun setExited(v: Boolean) { viewModelScope.launch { prefs.setExited(v) } }

    fun lockedSeconds(): Int = ((lockout.remainingMs(SystemClock.elapsedRealtime()) + 999) / 1000).toInt()

    /** PBKDF2 takes a moment, so it runs off the main thread. A locked-out attempt is refused unchecked. */
    fun checkPin(pin: String, result: (Boolean) -> Unit) {
        if (lockedSeconds() > 0) return result(false)
        viewModelScope.launch {
            creds.ready()
            val hash = creds.state.value?.pinHash
            val ok = hash != null && withContext(Dispatchers.Default) { PinHash.verify(pin, hash) }
            if (ok) lockout.recordSuccess() else lockout.recordFailure(SystemClock.elapsedRealtime())
            result(ok)
        }
    }
}
