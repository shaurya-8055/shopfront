package com.shaurya.shopfront.kiosk

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

/** Shop hours and the "kiosk exited" flag, in the settings DataStore. */
@Singleton
class ShopHoursStore @Inject constructor(private val store: DataStore<Preferences>) {
    private val default = ShopHours()

    val hours: Flow<ShopHours> = store.data.map {
        ShopHours(
            it[OPEN]?.let { m -> LocalTime.ofSecondOfDay(m * 60L) } ?: default.open,
            it[CLOSE]?.let { m -> LocalTime.ofSecondOfDay(m * 60L) } ?: default.close,
        )
    }

    val exited: Flow<Boolean> = store.data.map { it[EXITED] == true }

    suspend fun setHours(h: ShopHours) {
        store.edit {
            it[OPEN] = h.open.hour * 60 + h.open.minute
            it[CLOSE] = h.close.hour * 60 + h.close.minute
        }
    }

    suspend fun setExited(v: Boolean) {
        store.edit { it[EXITED] = v }
    }

    companion object {
        private val OPEN = intPreferencesKey("kiosk_open") // minutes since midnight
        private val CLOSE = intPreferencesKey("kiosk_close")
        val EXITED = booleanPreferencesKey("kiosk_exited")
    }
}
