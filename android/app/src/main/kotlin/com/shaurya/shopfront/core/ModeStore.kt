package com.shaurya.shopfront.core

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ModeStore @Inject constructor(private val store: DataStore<Preferences>) {
    private val key = stringPreferencesKey("mode")

    val mode: Flow<Mode> = store.data.map { prefs ->
        prefs[key]?.let { name -> Mode.entries.firstOrNull { it.name == name } } ?: Mode.UNSET
    }

    suspend fun set(mode: Mode) {
        store.edit { it[key] = mode.name }
    }
}
