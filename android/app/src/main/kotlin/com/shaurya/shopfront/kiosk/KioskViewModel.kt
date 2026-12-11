package com.shaurya.shopfront.kiosk

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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
import java.time.LocalTime
import javax.inject.Inject

@HiltViewModel
class KioskViewModel @Inject constructor(
    private val store: DataStore<Preferences>,
    private val creds: CredentialStore,
) : ViewModel() {
    private val openKey = intPreferencesKey("kiosk_open") // minutes since midnight
    private val closeKey = intPreferencesKey("kiosk_close")
    private val default = ShopHours()

    val hours: StateFlow<ShopHours> = store.data.map {
        ShopHours(
            it[openKey]?.let { m -> LocalTime.ofSecondOfDay(m * 60L) } ?: default.open,
            it[closeKey]?.let { m -> LocalTime.ofSecondOfDay(m * 60L) } ?: default.close,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, default)

    fun setHours(h: ShopHours) {
        viewModelScope.launch {
            store.edit {
                it[openKey] = h.open.hour * 60 + h.open.minute
                it[closeKey] = h.close.hour * 60 + h.close.minute
            }
        }
    }

    /** PBKDF2 takes a moment, so it runs off the main thread. */
    fun checkPin(pin: String, result: (Boolean) -> Unit) {
        viewModelScope.launch {
            creds.ready()
            val hash = creds.state.value?.pinHash
            result(hash != null && withContext(Dispatchers.Default) { PinHash.verify(pin, hash) })
        }
    }
}
